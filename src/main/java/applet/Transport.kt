package applet

import android.content.*
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal object Arguments : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

data class Advertisement(val sponsor: String, val sequence: String, val countdown: String, val token: String)

data class Track(val id: String, val title: String, val artist: String, val playing: Boolean,
                 val position: Long, val duration: Long, val ad: Boolean, val buffering: Boolean,
                 val controls: Set<String>, val mode: String, val tabs: List<String>,
                 val volume: Int, val muted: Boolean, val repeatLabel: String, val shuffleLabel: String, val image: String,
                 val speed: Float, val videoWidth: Int, val videoHeight: Int, val promo: Advertisement?, val failed: Boolean,
                 val videoMenu: String, val songMenu: String) {
    val episode get() = "rewind" in controls || "forward" in controls
    val pauseOnly get() = failed || ad || id.isBlank()
}

private val watchKey = Regex("[A-Za-z0-9_-]{11}")

internal fun Track.shareLink(): String? =
    if (!pauseOnly && watchKey.matches(id)) "https://music.youtube.com/watch?v=$id" else null

class Transport(private val context: Context, private val browser: Session,
                private val scope: CoroutineScope, private val interrupt: () -> Unit,
                private val cancelStart: () -> Unit,
                private val restoreSound: suspend () -> Boolean,
                private val currentOwner: () -> String?) {
    var track by mutableStateOf<Track?>(null)
        private set
    internal var rating by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    private var media: MediaSession? = null
    private val notice = PlaybackNotice(context)
    private var queueOwner: String? = null
    internal var queuePlan by mutableStateOf<QueuePlan?>(null)
    internal var queueRequest by mutableStateOf<QueueRequest?>(null)
        private set
    internal var queueNotice by mutableStateOf("")
        private set
    private var queueDeadline: Job? = null

    /** Links to the song's artist and album, and how far the site has loaded ahead. */
    internal var links by mutableStateOf<List<Link>>(emptyList())
        private set
    internal var ahead by mutableIntStateOf(0)
    /** Set while the site asks if anyone is still listening. */
    internal var still by mutableStateOf("")
        private set

    internal val queue = QueueFeed(browser, this)
    private var queueJob: Job? = null
    private var queueKey: String? = null
    private var queueShown = false
    // Each song may hand over to the next one only once.
    private var handed = ""

    /** Songs added here with Play next and Add to queue. They play before the site's own queue. */
    internal var waiting by mutableStateOf<List<Entry>>(emptyList())
    private var waitingOwner: String? = null
    internal var playWaiting: (Entry) -> Unit = {}

    internal fun enqueue(entry: Entry, next: Boolean) {
        val rest = waiting.filter { it.path != entry.path }
        waiting = (if (next) listOf(entry) + rest else rest + entry).take(100)
    }

    private fun takeWaiting(): Boolean {
        val entry = waiting.firstOrNull() ?: return false
        waiting = waiting.drop(1)
        playWaiting(entry)
        return true
    }

    internal fun showQueue(shown: Boolean) { queueShown = shown; followQueue() }

    // The site's queue is read only while it is on screen, or when a changed order must decide what plays next.
    private fun followQueue() {
        val live = track
        val ending = live != null && live.duration > 0 && live.duration - live.position < 20
        val key = if (live != null && !live.pauseOnly && "Up next" in live.tabs && (queueShown || queuePlan != null && ending)) live.id else null
        if (key == queueKey) return
        queueJob?.cancel()
        queueKey = key
        if (key == null) queue.reset()
        else queueJob = scope.launch { queue.follow(key) }
    }

    /** Skips to what this screen says comes next. */
    internal fun next() {
        if (track?.pauseOnly != false) return
        if (takeWaiting()) return
        val plan = queuePlan ?: return command("next")
        val id = track?.id ?: return
        scope.launch {
            val shown = queueShown
            showQueue(true)
            withTimeoutOrNull(3_000) { while (!queue.ready) delay(80) }
            if (!shown) queueShown = false
            val row = plan.next(queue.current)?.let(queue::row)
            if (track?.id != id) return@launch
            if (queuePlan === plan && queue.ready && row != null) playEntry(row) else command("next")
            followQueue()
        }
    }

    private fun handOver(live: Track) {
        val left = live.duration - live.position
        if (live.duration <= 0 || !live.playing || live.pauseOnly || handed == live.id && left <= 2) return
        if (left > 2) { if (handed == live.id && left > 5) handed = ""; return }
        if (sleepAtEnd == live.id) {
            if (left <= 1) { handed = live.id; sleepAtEnd = ""; command("pause") }
            return
        }
        if (waiting.isNotEmpty()) {
            if (left <= 1) { handed = live.id; takeWaiting() }
            return
        }
        val plan = queuePlan ?: return
        if (!queue.ready || queue.current < 0) return
        val target = plan.next(queue.current)
        if (target == queue.current + 1) return
        handed = live.id
        if (target == null) { command("pause"); queueNotice = "That was the last song in your order." }
        else queue.row(target)?.let(::playEntry)
    }

    internal fun playEntry(row: JSONObject) {
        val live = track ?: return
        if (owner == null || owner != currentOwner() || live.pauseOnly || row.optString("id") != live.id || !row.optBoolean("playable") ||
            row.optBoolean("selected") || queueRequest != null) return
        if (starting?.isActive == true || pauseRequest?.isActive == true) {
            finishQueueRequest("Wait for the player to finish the previous request.")
            return
        }
        val request = QueueRequest(row.getString("revision"), row.getInt("index"), row.getString("token"))
        queueDeadline?.cancel()
        queueRequest = request
        queueNotice = "Checking selection of item ${request.index + 1}…"
        queueDeadline = scope.launch {
            delay(5500)
            if (queueRequest === request) finishQueueRequest("Selection unconfirmed. Check the website queue.")
        }
        command("queuePlay", entry = row)
    }

    internal fun checkQueue(revision: String, current: Int) {
        val request = queueRequest
        if (queuePlan != null && (queuePlan?.revision != revision || current == -2)) {
            queuePlan = null
            finishQueueRequest("The queue changed. The local plan was discarded.")
        } else if (request != null && request.revision != revision) {
            finishQueueRequest("The queue changed. Selection unconfirmed.")
        } else if (request?.confirmedBy(revision, current) == true) {
            finishQueueRequest("Item ${current + 1} selected on YouTube Music.")
        }
    }

    private fun finishQueueRequest(message: String) {
        queueDeadline?.cancel()
        queueDeadline = null
        queueRequest = null
        queueNotice = message
        if (message.isNotEmpty()) queueDeadline = scope.launch {
            delay(4500)
            queueNotice = ""
        }
    }

    private var watch: Job? = null
    // A queue selection or skip can start audio, even while the current item is paused.
    private var starting: Job? = null
    private var pauseRequest: Job? = null
    private var startCheck: Job? = null
    private var generation = 0
    private var owner: String? = null

    // A catalog move temporarily clears private metadata. Keep the deadline
    // through that move, cancelling it when the listening session ends.
    private var timer: Job? = null
    /** When the timer stops the music, on the elapsed clock. */
    var sleepAt by mutableLongStateOf(0)
        private set
    /** The song after which the music stops. */
    var sleepAtEnd by mutableStateOf("")
        private set

    fun sleepAfterSong() {
        setSleepTimer(0)
        val live = track ?: return
        if (!live.pauseOnly) sleepAtEnd = live.id
    }
    var sleepMinutes by mutableIntStateOf(0)
        private set

    fun setSleepTimer(minutes: Int) {
        timer?.cancel()
        timer = null
        sleepMinutes = 0
        sleepAt = 0
        sleepAtEnd = ""
        if (minutes !in 1..60 || track?.pauseOnly != false) return
        val deadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        sleepAt = deadline
        timer = scope.launch {
            while (isActive) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) break
                sleepMinutes = ((remaining + 59_999L) / 60_000L).toInt()
                delay(remaining.coerceAtMost(60_000L))
            }
            sleepMinutes = 0
            sleepAt = 0
            command("pause")
        }
    }

    /** Drops the songs added here. Used when the listener stops the music or the account changes. */
    internal fun forgetWaiting() { waiting = emptyList(); waitingOwner = null }

    fun clear() {
        queueOwner = null
        queuePlan = null
        finishQueueRequest("")
        resetPlayback()
    }

    private fun resetPlayback() {
        generation++
        error = ""
        starting?.cancel()
        starting = null
        startCheck?.cancel()
        startCheck = null
        watch?.cancel()
        watch = null
        owner = null
        rating = ""
        links = emptyList()
        ahead = 0
        still = ""
        track = null
        followQueue()
        releaseMedia()
    }

    private fun releaseMedia() {
        notice.clear()
        media?.let {
            it.setMetadata(null)
            it.isActive = false
            it.setCallback(null)
            it.release()
        }
        media = null
    }

    fun pauseOnly() {
        // Navigation, owner verification and feed binding can request the same
        // metadata-free session in succession. Keep Stop available between them.
        if (owner == null && watch == null && track == null && media != null) return
        // Only opaque queue positions may survive this proof check. A fresh
        // private feed must supply the same revision and new live controls.
        resetPlayback()
        val token = generation
        media = MediaSession(context, "Music").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPause() { if (generation == token) command("pause") }
                override fun onStop() = onPause()
            })
            setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_CONNECTING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f).build())
            isActive = true
        }
    }

    fun observe(expected: String, bound: () -> Unit) {
        pauseOnly()
        if (queueOwner != expected) {
            queuePlan = null
            finishQueueRequest("")
        }
        queueOwner = expected
        if (waitingOwner != null && waitingOwner != expected) waiting = emptyList()
        waitingOwner = expected
        val token = generation
        owner = expected
        watch = scope.launch {
            try {
                // bindPlayer has just verified this scope. The private feed enforces its epoch.
                if (currentOwner() != expected) return@launch
                val query = Query("player", "playback", emptyMap(), "account", emptyList(), "private")
                browser.observeObjects(query, Bounds(0, 1)).use { subscription ->
                    subscription.states.collect { state ->
                        if (token != generation || currentOwner() != expected) return@collect
                        if (state is FeedState.Rows && !state.cached) {
                            val data = state.items.firstOrNull()?.value
                            if (data == null) {
                                interrupt()
                                return@collect
                            }
                            val buttons = data.optJSONArray("controls")
                            val controls = if (buttons == null) emptySet() else
                                (0 until buttons.length()).map { buttons.optString(it) }.toSet()
                            val labels = data.optJSONArray("tabs")
                            val tabs = if (labels == null) emptyList() else
                                (0 until labels.length()).map { labels.optString(it) }
                            val next = Track(data.getString("id"), data.optString("title"), data.optString("artist"),
                                data.optBoolean("playing"), data.optLong("position"), data.optLong("duration"), data.optBoolean("ad"),
                                data.optBoolean("buffering"), controls, data.optString("mode"), tabs,
                                data.optInt("volume", 100).coerceIn(0, 100), data.optBoolean("muted"),
                                data.optString("repeat"), data.optString("shuffle"), data.optString("image"),
                                data.optDouble("speed", 1.0).toFloat(), data.optInt("videoWidth"), data.optInt("videoHeight"),
                                data.optJSONObject("promo")?.let { promo ->
                                    Advertisement(promo.optString("sponsor"), promo.optString("sequence"),
                                        promo.optString("countdown"), promo.optString("token"))
                                }, data.optBoolean("failed"), data.optString("videoMenu"), data.optString("songMenu"))
                            rating = if (next.pauseOnly) "" else data.optString("rating")
                            links = if (next.pauseOnly) emptyList() else data.optJSONArray("links")?.let { found ->
                                (0 until found.length()).mapNotNull { found.optJSONObject(it) }.map { Link(it.optString("title"), it.optString("path")) }
                            }.orEmpty()
                            ahead = data.optInt("ahead")
                            still = if (next.pauseOnly) "" else data.optString("still")
                            if (next != track) update(next, token)
                            bound()
                        } else if (state is FeedState.Closed || state is FeedState.Failed) interrupt()
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (token == generation) interrupt() }
        }
    }

    internal suspend fun canShare(id: String): Boolean {
        val expected = owner ?: return false
        val token = generation
        fun current() = currentOwner() == expected && generation == token && track?.id == id && track?.pauseOnly == false
        return try {
            val args = JSONObject().put("action", "checkItem").put("id", id)
            current() && browser.accountScope("main") == expected && current() &&
                browser.accountScope("player") == expected && current() &&
                browser.control("player", "transport", args, Arguments) { it == "true" } && current()
        } catch (_: ClientFailure) { false }
    }

    fun command(action: String, seconds: Long = 0, percent: Int? = null,
                tab: String? = null, entry: JSONObject? = null, rate: Float? = null, menu: String? = null,
                from: String? = null, press: String? = null, onRefused: (() -> Unit)? = null, onAccepted: (() -> Unit)? = null) {
        if (action == "pause") {
            cancelStart()
            if (queueRequest != null) finishQueueRequest("Pause requested. Check the current item.")
            starting?.cancel()
            startCheck?.cancel()
            val token = generation
            if (pauseRequest?.isActive == true) return
            pauseRequest = scope.launch {
                val paused = withTimeoutOrNull(1200) {
                    try {
                        browser.control("player", "transport", JSONObject().put("action", "pause"), Arguments) { it == "true" }
                    } catch (_: ClientFailure) { false }
                }
                if (token == generation && paused != true) interrupt()
            }
            return
        }
        val expected = owner ?: return
        val item = track ?: return
        val token = generation
        if (currentOwner() != expected) return
        val skip = action == "skipAd" && item.ad && item.id.isNotBlank() && !item.promo?.token.isNullOrEmpty()
        if (item.pauseOnly && !skip) return
        val startsPlayback = action == "play" || action == "queuePlay" || action == "next" || action == "previous" || action == "still"
        if (action == "play" && item.playing) return
        if (startsPlayback && (starting?.isActive == true || pauseRequest?.isActive == true)) return
        if (startsPlayback) startCheck?.cancel()
        val selection = if (action == "queuePlay") queueRequest ?: return else null
        if (selection != null && selection.token != entry?.optString("token")) return
        val operation = scope.launch {
            try {
                fun current() = token == generation && currentOwner() == expected &&
                    (selection == null || queueRequest === selection) &&
                    track?.id == item.id && track?.pauseOnly == item.pauseOnly
                if (browser.accountScope("main") != expected || !current() ||
                    browser.accountScope("player") != expected || !current()) return@launch
                val args = JSONObject().put("id", item.id).put("action", action).put("seconds", seconds)
                if (skip) {
                    if (track?.promo?.token != item.promo.token) return@launch
                    args.put("token", item.promo.token)
                }
                if (rate != null) args.put("rate", rate.toDouble())
                if (percent != null) args.put("percent", percent)
                if (tab != null) args.put("tab", tab)
                if (menu != null) args.put("menu", menu)
                if (from != null) args.put("from", from)
                if (press != null) args.put("token", press)
                if (action == "repeat") args.put("label", item.repeatLabel)
                if (action == "shuffle") args.put("label", item.shuffleLabel)
                if (entry != null) {
                    if (entry.optString("id") != item.id) return@launch
                    args.put("token", entry.getString("token")).put("index", entry.getInt("index"))
                        .put("revision", entry.getString("revision"))
                }
                if (startsPlayback) {
                    if (!restoreSound()) { error = "Could not restore sound. Check the player."; return@launch }
                    if (!current()) return@launch
                }
                ensureActive()
                val accepted = browser.control("player", "transport", args, Arguments) { it == "true" }
                if (!current()) return@launch
                if (selection != null && !accepted) {
                    finishQueueRequest("Item unavailable or changed. Check Up next.")
                    return@launch
                }
                error = if (accepted) "" else "Use the site player for this control."
                if (accepted) onAccepted?.invoke() else onRefused?.invoke()
                if (action == "play" && accepted) startCheck = scope.launch {
                    delay(2500)
                    val live = track
                    if (token == generation && live?.id == item.id && !live.playing && !live.ad)
                        error = "Playback has not started. Open the player to continue."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (token == generation) error = "Could not confirm playback." }
        }
        if (startsPlayback) starting = operation
    }

    private fun update(next: Track, token: Int) {
        val before = track
        if (before?.id != next.id || next.playing && !before.playing) error = ""
        // A controller holding the previous session token cannot issue
        // commands after the site advances or playback fails.
        if (before != null && before.id != next.id) {
            // The site moved on by itself. Added songs still come first.
            if (sleepAtEnd == before.id) { sleepAtEnd = ""; track = next; command("pause") }
            else if (waiting.isNotEmpty() && !before.pauseOnly && !next.pauseOnly && queueRequest == null && before.duration > 0 &&
                before.position >= before.duration - 4 && handed != before.id) { handed = before.id; scope.launch { takeWaiting() } }
        }
        if (before != null && (before.id != next.id || before.pauseOnly != next.pauseOnly)) releaseMedia()
        track = next
        followQueue()
        handOver(next)
        val session = media ?: MediaSession(context, "Music").also { created ->
            media = created
        }
        val buttons = next.mediaButtons()
        if (buttons == null) {
            queuePlan = null
            finishQueueRequest("")
            notice.clear()
            session.setMetadata(null)
            session.setCallback(object : MediaSession.Callback() {
                override fun onPause() { if (generation == token) command("pause") }
                override fun onStop() = onPause()
            })
            session.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                .setState(when {
                    next.failed -> PlaybackState.STATE_ERROR
                    next.playing -> PlaybackState.STATE_PLAYING
                    else -> PlaybackState.STATE_PAUSED
                },
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f).build())
            session.isActive = true
            return
        }
        fun send(action: String, seconds: Long = 0) {
            val live = track ?: return
            if (generation != token || session !== media || live.id != next.id || live.pauseOnly) return
            val jump = live.episodeJump(action)
            when {
                jump != null -> command("seek", jump)
                action == "next" -> next()
                action == "seek" && live.duration > 0 -> command("seek", seconds.coerceIn(0, live.duration))
                action == "pause" || action == "play" || action in live.controls -> command(action)
            }
        }
        if (before?.id != next.id || before.artist != next.artist || before.title != next.title ||
            before.duration != next.duration || before.pauseOnly) {
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, next.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, next.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, next.duration * 1000).build())
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onStop() {
                    if (generation == token && session === media) {
                        cancelStart()
                        interrupt()
                    }
                }
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("previous")
                override fun onRewind() = send("rewind")
                override fun onFastForward() = send("forward")
                override fun onSeekTo(pos: Long) = send("seek", pos / 1000)
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == "rewind" || action == "forward") send(action)
                }
            })
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP
        if (next.duration > 0) actions = actions or PlaybackState.ACTION_SEEK_TO
        if ("next" in buttons.actions) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if ("previous" in buttons.actions) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if ("rewind" in buttons.actions) actions = actions or PlaybackState.ACTION_REWIND
        if ("forward" in buttons.actions) actions = actions or PlaybackState.ACTION_FAST_FORWARD
        val state = when {
            next.buffering -> PlaybackState.STATE_BUFFERING
            next.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val playback = PlaybackState.Builder().setActions(actions)
            .setState(state, next.position * 1000, if (state == PlaybackState.STATE_PLAYING) next.speed else 0f,
                SystemClock.elapsedRealtime())
        if (Build.VERSION.SDK_INT >= 33) {
            // System media controls have skip slots but no built-in slots for
            // episode jumps. The headset actions remain available separately.
            if ("rewind" in buttons.actions)
                playback.addCustomAction("rewind", "Rewind", android.R.drawable.ic_media_rew)
            if ("forward" in buttons.actions)
                playback.addCustomAction("forward", "Fast forward", android.R.drawable.ic_media_ff)
        }
        session.setPlaybackState(playback.build())
        session.isActive = true
        notice.show(session, buttons) { send(it) }
    }
}
