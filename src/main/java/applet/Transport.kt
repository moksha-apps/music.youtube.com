package applet

import android.content.*
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject


data class Advertisement(val sponsor: String, val sequence: String, val countdown: String, val token: String)

data class Track @JvmOverloads constructor(val id: String, val title: String, val artist: String, val playing: Boolean,
                 val position: Long, val duration: Long, val ad: Boolean, val buffering: Boolean,
                 val controls: Set<String>, val mode: String, val tabs: List<String>,
                 val volume: Int, val muted: Boolean, val repeatLabel: String, val shuffleLabel: String, val image: String,
                 val speed: Float, val videoWidth: Int, val videoHeight: Int, val promo: Advertisement?, val failed: Boolean,
                 val videoMenu: String, val songMenu: String, val dim: List<String> = emptyList()) {
    val episode get() = "rewind" in controls || "forward" in controls
    val pauseOnly get() = failed || ad || id.isBlank()
}

private val watchKey = Regex("[A-Za-z0-9_-]{11}")

internal fun Track.shareLink(): String? =
    if (!pauseOnly && watchKey.matches(id)) "https://music.youtube.com/watch?v=$id" else null

/** Whose songs are waiting: a browser profile and the account that was proven in it. */
internal data class Holder(val handle: String, val owner: String)

/** One song added here. The same song can be added twice, so each has a [key]. [tried] means that it had its turn and didn't play. */
@Immutable internal class Added(val entry: Entry, val key: Int = ++count, val tried: Boolean = false) {
    private companion object { var count = 0 }
}

/** One start that failed: the song, the account it was asked for and the player it was asked from. */
@Immutable internal data class Failure(val id: String, val owner: String, val run: Int)

/** How many added songs can wait. */
internal const val MOST = 100

/** How long one press, or one gap in the music, may take in all. Nothing makes it longer, also not an ad. */
private const val LIMIT = 90_000L
/** From when on the person is told that it takes long. */
private const val SLOW = 20_000L
/** How long the song from before may play on after Next before the press is over. */
private const val SAME_LIMIT = 8_000L
/** How long an ad, or a song, may stand still. */
private const val AD_REST = 3_000L
private const val SONG_REST = 6_000L
/** How long a page may leave its song without a name before the press ends. */
private const val NAMELESS = 15_000L

class Transport(private val context: Context, private val browser: Session,
                private val scope: CoroutineScope, private val interrupt: () -> Unit,
                private val cancelStart: () -> Unit,
                /** Mutes the player in the browser. False when that isn't certain. */
                private val hush: suspend () -> Boolean,
                private val restoreSound: suspend () -> Boolean,
                /** Closes the player's browser. Nothing can be heard from it after that. */
                private val shut: suspend () -> Boolean,
                /** The document that the player's browser shows. */
                private val document: () -> String,
                /** Why no song may be out right now, or null. */
                private val hindrance: () -> End?,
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
        private set
    // The queue the plan was made for. It stays the same from page to page, unlike the revision of one page.
    private var planQueue = ""

    /** Takes over an order for the queue on screen, or goes back to the site's own with null. */
    internal fun arrange(plan: QueuePlan?) {
        val turn = due
        stopGuide()
        if (queuePlan == null) planQueue = queue.order
        queuePlan = plan
        // An order can't change during a move, so this is a return to the site's own. That leads on from the song that ended, unless
        // another one was already pressed.
        if (plan == null && turn != null && turn.ended && !turn.own && !turn.sent) command("next")
    }
    /** The chosen order while its own page of the same songs is loaded. */
    internal val planned get() = queuePlan?.takeIf { it.page == queue.page && queue.order == planQueue }
    internal var queueRequest by mutableStateOf<QueueRequest?>(null)
        private set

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
    // The page that is being looked for to go on. It stays the goal when the site moves to another song meanwhile.
    private var aim: Int? = null
    // A queue that gave up is read again by itself only once, until it has worked.
    private var revived = false
    // Each song may hand over to the next one only once.
    private var handed = ""
    // The song the listener chose to leave, so leaving it doesn't count as its end.
    private var left = ""
    // Where the site's queue last showed a song. It must survive the song's own end.
    private var playedAt: Pair<String, Int>? = null
    private var guide: Job? = null

    /**
     * A move to the next song that has begun. It holds places in the queue and nothing of the account, so it can wait while the same
     * account proves itself again. [own] means that the site makes the move by itself and it only has to be checked.
     */
    private inner class Due(val plan: QueuePlan, var from: Int?, val ended: Boolean, val own: Boolean) {
        var page = plan.page
        /** The place to go to, once it is known. It never changes after that. */
        var target: Int? = null
        /** Whether [page] is already the one after the plan's own. */
        var turned = false
        /** Whether the page was asked to press the button for [target] and didn't refuse, how often it was tried, and when it was asked last. */
        var sent = false
        var tries = 0
        var sentAt = 0L
        val since = SystemClock.elapsedRealtime()
        /** How long ads may still hold it up, all of them together. */
        var patience = LIMIT
        /** The Pauses there had been when this move began. One more ends it. */
        val mark = pauses
    }
    private var due: Due? = null
    private fun stopGuide() { due = null; guide?.cancel() }
    // The song that played when the account check began, without its name. It can end during the check.
    // The same holds for an ad and for a row without a name, until it is clear what came after the song.
    private var gap: Track? = null
    /** Keeps the last song that was really followed, not one after it that never played. */
    private fun keep(song: Track) { if (!stopped && gap == null) gap = song.copy(title = "", artist = "", image = "") }
    private val Track.over get() = duration > 0 && position >= duration - 3
    // Set by Pause and by everything that stops the music for good. Until Play, Next or a song is pressed here, nothing starts by
    // itself, even when the site turns to its next song.
    private var stopped by mutableStateOf(false)
    /** How often that has happened. Everything that starts by itself keeps the count it began with and ends when it has changed. */
    private var pauses by mutableIntStateOf(0)
    /** Why music that was asked for didn't come. It is paused and muted by then, and only a new press starts anything. */
    internal enum class Stall { START, /** The page never said whether it started. */ LOST, AD, /** The song from before played on. */ SAME, /** Another song than the chosen one came. */ OTHER }
    internal var stall by mutableStateOf<Stall?>(null)
        private set

    /**
     * Music that is on its way. One press makes one of these, and it is over once: when the page has heard the song go on for a whole
     * second, or with anything else that happens first. Until then the browser keeps the player mute. [from] is the song that was there
     * at the press, because its own rows say nothing about the next one. [wanted] is the chosen song, if it is known.
     *
     * A gap in music that already plays is one too, without a [token]. Nobody pressed anything, so it only watches and changes no sound.
     */
    private class Wait(val token: String, val from: String, val wanted: String) {
        val since = SystemClock.elapsedRealtime()
        val until = since + LIMIT
        val pressed get() = token.isNotEmpty()
        /** When the page was asked to play. Before that a song that rests is no news. */
        var asked = 0L
        /** The page took the start. Without that nothing here lets the song out. */
        var answered = false
        /** The page has heard the song, and the sound is coming on. */
        var opening = false
        /** The song is out. The same press owns it until it is certainly quiet again. */
        var open = false
        /** Which piece of sound of the page the press belongs to, and the document it was asked in. */
        var piece = 0
        var page = ""
        /** The proof of the account that the page was asked with. */
        var proof = ""
        /** How it ended is in the log. */
        var told = false
        /** The music only loads, so a rest needs no words. */
        var loads = false
        /** Since when nothing moves. */
        var rests = 0L
        /** Since when the page names no song. */
        var nameless = 0L
        // The site says "playing" while it still loads. In a gap a second that has gone by shows that the song is heard.
        private var id = ""
        private var second = 0L
        fun heard(row: Track): Boolean {
            if (!row.playing || row.buffering) return false
            if (row.id != id || row.position < second) { id = row.id; second = row.position; return false }
            return row.position > second
        }
        /** Whether [row] is still the song that was to be left. */
        fun stays(row: Track) = from.isNotEmpty() && row.id == from && wanted != from
        /** Whether [row] still is this song, and plays. */
        fun goes(row: Track) = row.id == wanted && row.playing && !row.buffering && !row.pauseOnly
        fun strays(row: Track) = wanted.isNotEmpty() && row.id != wanted && !stays(row)
    }
    private var wait by mutableStateOf<Wait?>(null)
    private var patience: Job? = null
    /** Whether music is on its way. Every control offers Pause until then, because the site can start it at any moment. */
    internal val coming get() = wait != null
    /** Whether that takes long. */
    internal var slow by mutableStateOf(false)
        private set

    private fun expect(wanted: String = "", from: String = "", pressed: Boolean = true): Wait {
        settle()
        return Wait(if (pressed) java.util.UUID.randomUUID().toString() else "", from, wanted).also { wait = it; watch(it); present() }
    }
    /** The song [id] was pressed and its player opens. A timer for the end of the song goes with it. */
    internal fun begin(id: String) {
        if (sleepAtEnd.isNotEmpty()) sleepAtEnd = id
        expect(id)
        note("press", "taken")
    }

    /** Asks the new page for the song that was pressed, from [second] on, once the page shows it. An ad can come first. */
    internal suspend fun start(document: String, second: Long) {
        val turn = wait?.takeIf { it.pressed } ?: return
        while (wait === turn && turn.asked == 0L) {
            val row = snapshotFlow { wait to track }.first { (now, row) -> now !== turn || row != null && !row.ad && row.id == turn.wanted && (row.duration > 0 || row.failed) }.second
            if (row?.failed != false) return
            val who = owner
            val token = generation
            fun mine() = wait === turn && token == generation && who != null && owner == who && currentOwner() == who
            try {
                // The song can take seconds to appear, so both pages prove the account again. The page compares it once more.
                if (mine() && browser.accountScope("main") == who && mine() && browser.accountScope("player") == who && mine()) {
                    turn.asked = SystemClock.elapsedRealtime()
                    turn.page = document
                    turn.proof = proof
                    answer(turn, withTimeoutOrNull(REPLY) {
                        browser.tell("player", "startItem", turn.order(JSONObject().put("id", turn.wanted).put("document", document).put("seconds", second).put("proof", proof)))
                    })
                }
            } catch (_: ClientFailure) { if (turn.asked > 0) answer(turn, null) }
            // The account is being checked. The same press goes on after that, within its own time.
            if (turn.asked == 0L) delay(250)
        }
    }
    /** What the page said to a start. No answer is not asked for again: nobody knows what plays, so it ends. */
    private fun answer(turn: Wait, taken: Boolean?) {
        if (taken == true) turn.answered = true else if (taken == null) end(turn, Stall.LOST, End.REPLY) else end(turn, reason(turn, track))
    }
    private fun Wait.order(args: JSONObject) = args.put("press", token).put("wanted", wanted).put("left", until - SystemClock.elapsedRealtime())

    /** Ends the wait with nothing left to say. With [only], just that one. */
    private fun settle(only: Wait? = null, why: String = End.REPLACED.word) {
        if (only != null && only !== wait) return
        patience?.cancel()
        patience = null
        stall = null
        slow = false
        cleared = false
        left = ""
        val turn = wait ?: return
        wait = null
        // Whoever takes the place of a song that is out leaves it quiet first.
        if (turn.pressed && !turn.told) note("run", why)
        if (loud) calm()
        present()
    }

    // Whether the player certainly rests after a press that failed. Until then another start could only add to it.
    private var cleared by mutableStateOf(false)
    /** Whether the song on screen can be started now without a second start on its heels. */
    internal val startable get() = cleared && stall != null && track?.let { !it.pauseOnly && !it.playing } == true

    private fun reason(turn: Wait, live: Track?) = when {
        live?.ad == true -> Stall.AD
        live == null || live.pauseOnly -> Stall.START
        turn.stays(live) -> Stall.SAME
        turn.strays(live) -> Stall.OTHER
        else -> Stall.START
    }

    /** Ends a press that brought no music. The player is muted and paused, and nothing that would have followed comes any more. */
    private fun end(turn: Wait, why: Stall, end: End? = null) {
        if (wait !== turn) return
        val out = turn.open || loud
        turn.open = false
        if (turn.pressed) note("run", end?.word ?: if (turn.nameless > 0) "song not named" else "not started, $why")
        turn.told = true
        settle()
        launching = null
        stopGuide()
        gap = null
        stopped = true
        pauses++
        // A song that was out did start, so nothing is in its way.
        if (!out) stall = why
        val missing = track == null
        cancelStart()
        val token = generation
        val quiet = calm()
        present()
        if (end?.text?.isNotEmpty() == true) say(end.text, "") {} else if (missing && end == null) say("The song didn’t start.", "") {}
        if (out) return retire(quiet)
        scope.launch {
            quiet.join()
            if (stall == why && wait == null && token == generation) cleared = true
        }
    }
    /** Once the song that was out is quiet, nothing is left for its player to do. While that isn't certain, Stop stays. */
    private fun retire(quiet: Job) {
        val song = heard
        if (ALONE) scope.launch { quiet.join(); if (!loud && wait == null) retired(song) }
    }
    /** Closes the player of the song with this ID, which was out, and leaves the song itself behind, to be pressed again. */
    internal var retired: (String) -> Unit = {}
    // The song that was let out last. It stays known after its press has ended.
    private var heard = ""

    /** Whether the song could be heard. Stop stays in front of everything until it certainly can't. */
    internal var loud by mutableStateOf(false)
        private set
    /** Where Stop stands, once it is on the screen. */
    internal var stopAt by mutableStateOf<Rect?>(null)
    internal var ears = Ears(context)
    // How many players Android heard before the song was let out.
    private var before = 0

    /** Something outside the player ends what is on its way or out, at once. */
    internal fun leave(why: End) { wait?.takeIf { it.pressed }?.let { end(it, Stall.START, why) } }

    /**
     * The one way to silence. It mutes and pauses the player at the same time and makes sure of both, then of Android's own word. An order
     * that let the song out and was never answered can still come, so only a mute after it counts. In doubt the player's browser closes.
     * If that isn't certain either, the song counts as loud: Stop stays and tries all of it again, and nothing new starts.
     */
    private fun calm(): Job {
        endRequest()
        starting?.cancel()
        pauseRequest?.takeIf { it.isActive }?.let { return it }
        val out = loud
        val job = scope.launch {
            // A page that still loads takes a while to answer. While the song may be out there is no time for that.
            val rest = async { withTimeoutOrNull(if (out) LULL else SETTLE) { while (!pause()) delay(160); true } == true }
            val late = release?.takeIf { it.isActive }
            var mute = withTimeoutOrNull(CUT) { hush() } == true
            if (late != null) mute = withTimeoutOrNull(LULL) { late.join() } != null && withTimeoutOrNull(CUT) { hush() } == true
            val doubt = when {
                closing?.isActive == true -> "player still closing"
                !mute -> "mute not confirmed"
                !rest.await() -> "pause not confirmed"
                out && withTimeoutOrNull(LULL) { while (ears.players > before) delay(LOOK / 2); true } == null -> "player still heard"
                else -> null
            }
            if (doubt != null) {
                rest.cancel()
                note("silence", doubt)
                val close = closing?.takeIf { it.isActive } ?: scope.async { shut() }.also { closing = it }
                val closed = withTimeoutOrNull(SHUT) { close.await() } == true
                note("silence", if (closed) "player closed" else "not confirmed")
                loud = !closed
                // A close that takes longer still counts once it is certain.
                if (!closed) scope.launch { if (close.await()) loud = false }
                // A song that was pressed meanwhile opens the player again.
                if (wait == null) interrupt()
            } else loud = false
        }
        pauseRequest = job
        return job
    }
    private suspend fun pause() = try { browser.tell("player", "transport", JSONObject().put("action", "pause")) } catch (_: ClientFailure) { false }
    // The order that let the song out, and the player's browser on its way out.
    private var release: Deferred<Boolean>? = null
    private var closing: Deferred<Boolean>? = null
    /** Silences the player for whoever closes it, and waits for that. False when it isn't certain. */
    internal suspend fun silenced(): Boolean { calm().join(); return !loud }
    /** Waits until the song before is quiet. */
    internal suspend fun calmed() { pauseRequest?.join() }

    /** Looks at the clock while something is on its way. A row can end the wait sooner, and none makes it longer. */
    private fun watch(turn: Wait) {
        patience?.cancel()
        patience = scope.launch {
            while (wait === turn) {
                delay(500)
                val now = SystemClock.elapsedRealtime()
                val row = track
                slow = now - turn.since > SLOW
                val still = row != null && !row.playing && !row.buffering && (row.ad || turn.asked > 0 || !turn.pressed || !row.pauseOnly && turn.strays(row))
                if (!still) turn.rests = 0 else if (turn.rests == 0L) turn.rests = now
                // The page shows no song at all, or can't tell which of two it is.
                if (!turn.pressed || turn.asked > 0 || row == null || !row.id.isBlank()) turn.nameless = 0 else if (turn.nameless == 0L) turn.nameless = now
                val over = now >= turn.until || turn.nameless > 0 && now - turn.nameless >= NAMELESS || still && now - turn.rests >= (if (row.ad) AD_REST else SONG_REST) ||
                    row != null && !row.pauseOnly && row.playing && turn.asked > 0 && turn.stays(row) && now - turn.asked > SAME_LIMIT
                // Without the page's answer nobody knows whether the song started.
                val lost = turn.asked > 0 && !turn.answered
                if (over) return@launch if (lost) end(turn, Stall.LOST, End.REPLY) else end(turn, reason(turn, row))
            }
        }
    }

    /** Follows what holds the music up. */
    private fun attend(next: Track, before: Track?) {
        if (next.failed) return settle(why = "song not available")
        val silent = next.ad || next.id.isBlank()
        // Somebody chose this song on the site itself after a press had failed here.
        if (stall != null && cleared && !silent && next.playing) settle()
        val turn = wait ?: run {
            // Music that was playing stops for an ad, for a row without a name or for a song that doesn't start.
            val loads = !silent && next.playing && next.buffering
            val broken = !stopped && still.isEmpty() && (silent && (before?.playing == true || gap?.playing == true || next.playing) || loads ||
                !silent && !next.playing && before?.playing == true && before.id != next.id)
            if (broken) expect(pressed = false).also { it.loads = loads } else return
        }
        if (turn.open) {
            if (!turn.goes(next)) end(turn, Stall.OTHER, if (next.id == turn.wanted) End.PAGE else End.OTHER)
            return
        }
        if (turn.pressed) {
            if (!silent && next.playing && turn.strays(next)) end(turn, Stall.OTHER)
            return
        }
        if (still.isNotEmpty() || turn.loads && !silent && !next.playing || !silent && turn.heard(next)) settle()
    }

    /**
     * The page has heard the song of [turn]. Stop comes to the front, everything is looked at once more, and the song is let out. The same is
     * looked at again with the answer and for as long as the song is out. Nothing here is asked twice.
     */
    private fun sound(turn: Wait, song: Track) {
        if (turn.opening || !turn.answered || wait !== turn || song.id != turn.wanted) return
        turn.opening = true
        val who = owner
        val token = generation
        val count = pauses
        val sign = turn.proof
        val piece = turn.piece
        /** What no longer is as it was at the press, or null. */
        fun off() = when {
            wait !== turn || count != pauses -> End.REPLACED
            token != generation || proof != sign || owner != who || currentOwner() != who -> End.PROOF
            document() != turn.page || turn.piece != piece || track?.let { turn.goes(it) } != true -> End.OTHER
            still.isNotEmpty() -> End.ASKED
            SystemClock.elapsedRealtime() >= turn.until -> End.TIME
            else -> hindrance() ?: if (ears.call) End.CALL else null
        }
        fun over(why: End) = end(turn, if (why == End.REPLY) Stall.LOST else Stall.START, why)
        suspend fun proves() = try { browser.accountScope("main") == who && browser.accountScope("player") == who } catch (_: ClientFailure) { false }
        heard = song.id
        loud = true
        scope.launch {
            if (withTimeoutOrNull(LULL) { snapshotFlow { stopAt }.first { it != null } } == null) return@launch over(End.CONTROL)
            if (withTimeoutOrNull(LULL) { proves() } != true) return@launch over(End.PROOF)
            off()?.let { return@launch over(it) }
            before = ears.players
            val began = SystemClock.elapsedRealtime()
            val last = minOf(began + TRY, turn.until)
            val taken = try {
                withTimeoutOrNull(CUT) {
                    browser.tell("player", "transport", JSONObject().put("action", "confirm").put("id", song.id).put("press", turn.token).put("proof", sign)
                        .put("piece", piece).put("document", turn.page).put("left", last - began))
                }
            } catch (_: ClientFailure) { null }
            if (taken != true) return@launch over(if (taken == null) End.REPLY else End.PAGE)
            off()?.let { return@launch over(it) }
            turn.open = true
            // The answer can come after its time, or after the run has ended. Whoever ends the run waits for it.
            val reply = scope.async { restoreSound() }
            release = reply
            val open = withTimeoutOrNull(CUT) { reply.await() }
            if (open != true || wait !== turn) return@launch over(End.REPLY)
            note("run", "out")
            endRequest()
            // Only now does an added song leave the list.
            launching?.let { added -> if (added.entry.video == song.id) waiting = waiting.filter { it !== added } }
            launching = null
            val sure = scope.launch { if (!proves()) over(End.PROOF) }
            while (wait === turn) {
                val left = last - SystemClock.elapsedRealtime()
                val why = if (left <= 0) End.TIME else off() ?: if (ears.players > before) End.NOISE else null
                if (why != null) over(why) else delay(minOf(left, LOOK))
            }
            sure.cancel()
        }
    }
    /** The count that something starting by itself has to keep. Null while the listener wants quiet. */
    internal val mark: Int? get() = pauses.takeIf { !stopped }
    /** Ends every start that would have come by itself. */
    private fun rest() {
        stopGuide()
        failure?.let(::stay)
        gap = null
        stopped = true
        pauses++
        settle()
        // Nothing is about to play any more, so Android's own controls say the same.
        if (track == null) media?.let { notice.clear(); it.setPlaybackState(quiet(PlaybackState.STATE_PAUSED)) }
    }
    /** Tells the listener something, with a button when the second text isn't empty. */
    internal var say: (String, String, () -> Unit) -> Unit = { _, _, _ -> }

    /** Songs added here with Play next and Add to queue. They play before the site's own queue. */
    internal var waiting: List<Added>
        get() = if (held()) songs else emptyList()
        private set(value) { if (held()) songs = value }
    private var songs by mutableStateOf<List<Added>>(emptyList())
    // Set before the first song comes in. The songs are neither shown nor played while anybody else, or nobody, is proven.
    private var holder by mutableStateOf<Holder?>(null)
    /** The profile and account proven right now. */
    internal var proven: () -> Holder? = { null }
    private fun held() = holder.let { it != null && it == proven() }

    /** Drops songs that belong to anyone but [who]. */
    internal fun waitFor(who: Holder) { if (holder != null && holder != who) forgetWaiting() }
    internal var playWaiting: (Entry) -> Boolean = { false }

    /** Adds as many of [songs] as fit and says how many that were. The same song may wait more than once. Null while no account is proven. */
    internal fun enqueue(songs: List<Entry>, next: Boolean): Int? {
        val who = proven() ?: return null
        waitFor(who)
        holder = who
        val fit = songs.take((MOST - waiting.size).coerceAtLeast(0)).map { Added(it) }
        waiting = if (next) fit + waiting else waiting + fit
        return fit.size
    }

    // Which list of songs an Undo belongs to. Stop and another account begin a new one.
    private var batch = Any()

    /** The order that the page on screen can change. Null while it can't: another page, another account, or a move under way. */
    private fun base(): QueuePlan? {
        if (owner == null || owner != currentOwner() || track?.pauseOnly != false || !queue.ready || due != null) return null
        if (queuePlan != null) return planned
        // It starts at the current song, which the site itself never marks as playable. Without that song there is nothing to follow from.
        if (queue.row(queue.current) == null) return null
        return QueuePlan.start(queue.revision, queue.page,
            listOf(queue.current) + queue.rows.filter { it.optBoolean("playable") }.map { it.optInt("index") }.filter { it > queue.current })
    }

    /** The places of the site's queue that can be moved or removed now. Null when this page can't change the order at all. */
    internal val movable get() = base()?.let { plan -> plan.order.drop(plan.order.indexOf(queue.current) + 1).toSet() }

    /** Changes the order on screen. Null when this page can't. Otherwise the number of songs that really left it, and whether it changed. */
    internal fun alter(change: QueuePlan.() -> QueuePlan): Pair<Int, Boolean>? {
        val start = base() ?: return null
        val made = start.change()
        if (made === start) return 0 to false
        arrange(made)
        return start.order.size - made.order.size to true
    }

    /** Puts one added song where [target] is. False when either has left the list. */
    internal fun move(song: Added, target: Added): Boolean {
        val to = waiting.indexOf(target)
        if (to < 0 || song !in waiting || song === target) return false
        waiting = waiting.toMutableList().apply { remove(song); add(to.coerceAtMost(size), song) }
        return true
    }
    internal fun mixWaiting() { waiting = waiting.shuffled() }

    /** What one removal really took out, and the queue it was taken from. [site] counts the songs of the site's queue. */
    internal class Taken(val batch: Any, val before: List<Added>, val gone: List<Added>, val site: Int, val old: QueuePlan?, val made: QueuePlan?) {
        val all get() = gone.size + site
        val changed get() = old !== made
    }

    /** Takes [gone] out of the songs added here and lets [change] do the same with the site's queue. */
    internal fun take(gone: List<Added>, change: (QueuePlan.() -> QueuePlan)?): Taken {
        val before = waiting
        val old = queuePlan
        val out = before.filter { it in gone }
        waiting = before - out.toSet()
        val site = change?.let(::alter)?.first ?: 0
        return Taken(batch, before, out, site, old, queuePlan)
    }

    /**
     * Puts back what still fits and returns how many songs that were. Songs added since then keep their places, and the site's songs
     * return only while nothing else has changed that order.
     */
    internal fun giveBack(taken: Taken): Int {
        if (taken.batch !== batch || holder != null && !held()) return 0
        val now = waiting.toMutableList()
        val back = taken.gone.filter { song -> now.none { it.key == song.key } }.take((MOST - now.size).coerceAtLeast(0))
        back.forEach { song ->
            val at = taken.before.indexOf(song)
            val ahead = taken.before.take(at).asReversed().firstNotNullOfOrNull { old -> now.indexOfFirst { it.key == old.key }.takeIf { it >= 0 } }
            val behind = taken.before.drop(at + 1).firstNotNullOfOrNull { old -> now.indexOfFirst { it.key == old.key }.takeIf { it >= 0 } }
            now.add(if (ahead != null) ahead + 1 else behind ?: now.size, song)
        }
        waiting = now
        val same = taken.changed && queuePlan === taken.made && due == null
        if (same) arrange(taken.old)
        return back.size + if (same) taken.site else 0
    }

    // An added song that was asked for but has not been heard yet. It stays in the list until it plays, so a failed start or another
    // song doesn't lose it. The player that was open before it is closed by then, and its rows are no longer read.
    private var launching by mutableStateOf<Added?>(null)

    internal fun playAdded(song: Added) {
        launching = null
        if (waiting.none { it === song } || !playWaiting(song.entry)) return
        // It gets one turn by itself. If something else plays instead, the queue goes on and the song waits to be pressed.
        val tried = if (song.tried) song else Added(song.entry, song.key, true).also { now -> waiting = waiting.map { if (it === song) now else it } }
        launching = tried
    }

    /** Whether [song] was asked for and can still start. */
    internal fun launches(song: Added) = launching === song

    private fun takeWaiting(): Boolean {
        playAdded(waiting.firstOrNull { !it.tried } ?: return false)
        return true
    }

    /** The failed start on screen. Null while anything else plays or the account isn't certain. */
    internal val failure get() = track?.takeIf { it.failed }?.let { song -> owner?.takeIf { it == currentOwner() }?.let { Failure(song.id, it, generation) } }

    // The failure the listener chose to stay with. It outlives a check of the account and ends with the song or the player.
    private var stayed by mutableStateOf<Pair<String, String>?>(null)
    internal val stays get() = failure.let { it != null && it.owner to it.id == stayed }
    internal fun stay(shown: Failure) { if (shown == failure) stayed = shown.owner to shown.id }

    /**
     * Leaves a song the site can't play where it is and goes on with the next one added here. False when nothing was started. Alone, that
     * song is only offered, and pressing it is a press like any other.
     */
    internal fun skipFailed(): Boolean {
        if (!ALONE) return takeWaiting()
        track?.let(::offer)
        return false
    }

    /** Whether something that began by itself at [since] may still go on. */
    internal fun goesOn(since: Int) = mark == since

    /** The person can move on in the site's own player, so a move that began here no longer counts. */
    internal fun dropMove() { stopGuide(); gap = null; settle() }

    /** The player is paused because its account could not be checked in time. Nothing starts by itself after that. */
    internal fun giveUp() = rest()

    /** The listener chose another song, so the one before no longer counts as about to start. */
    internal fun otherChosen() {
        launching = null
        dropMove()
        stopped = false
    }

    /** Reads the queue again after it gave up. */
    internal fun retryQueue() { queueJob?.cancel(); queueKey = null; followQueue() }

    /** The connection or the player is back. A queue that gave up gets one more try. */
    internal fun wake() {
        if (!queue.stuck || revived) return
        revived = true
        retryQueue()
    }

    internal fun showQueue(shown: Boolean) { queueShown = shown; followQueue() }

    // The site's queue is read only while it is on screen, or when a changed order must decide what plays next.
    private fun followQueue() {
        val live = track
        val ending = live != null && live.duration > 0 && live.duration - live.position < 20
        val key = if (live != null && !live.pauseOnly && "Up next" in live.tabs && (queueShown || guide != null || queuePlan != null && ending)) live.id else null
        if (key == queueKey) return
        queueJob?.cancel()
        queueKey = key
        // The lines of the song before are gone at once, so nothing can act on them.
        queue.reset(if (key == null) -1 else aim ?: queuePlan?.page ?: -1)
        if (key != null) queueJob = scope.launch { queue.follow(key) }
    }

    /** This build tries one song and starts no other. */
    private fun refuse(control: String) {
        note(control, "not in this build")
        say("This version only plays a song you press in a list.", "") {}
    }

    /** Skips to what this screen says comes next. */
    internal fun next() {
        if (ALONE) return refuse("next")
        stopGuide()
        val live = track ?: return
        if (live.pauseOnly) return
        left = live.id
        if (takeWaiting()) return
        // The site's queue names the next song only while it is on screen.
        val follows = queue.takeIf { it.ready && it.row(it.current)?.optString("video") == live.id }?.let { it.row(it.current + 1) }?.takeIf { it.optBoolean("playable") }
        val plan = queuePlan ?: return command("next", wanted = follows?.optString("video").orEmpty())
        guide(Due(plan, null, false, false))
    }

    /**
     * A song played to its end, or the site moved past it. What the listener arranged decides what follows.
     * The song that just played is still named here, because the site can load its own next one at any moment.
     */
    private fun finished(done: Track) {
        // Quiet that was asked for comes before everything that could follow.
        if (rests(done)) return
        if (handed == done.id || done.pauseOnly || queueRequest != null || guide?.isActive == true) return
        handed = done.id
        // A song is tried alone. What waits after it is offered and never starts by itself.
        if (stopped || ALONE) return offer(done)
        if (one(done.repeatLabel) || takeWaiting()) return
        val plan = queuePlan ?: return
        val at = playedAt?.takeIf { it.first == done.id }?.second
        guide(Due(plan, at, true, natural(plan, at)))
    }

    /** The site's own next song is the right one, so it goes on without a gap. The same holds from the last place of this page to the
     *  first of the next. */
    private fun natural(plan: QueuePlan, at: Int?) =
        at != null && (plan.next(at) == at + 1 || plan.next(at) == null && plan.leads(at) && !plan.closed && (at + 1) / 25 > plan.page)

    /** Something waits after [done], and it isn't certain that the listener wants it now. It starts only when they press the button. */
    private fun offer(done: Track) {
        if (one(done.repeatLabel)) return
        waiting.firstOrNull { !it.tried }?.let { song -> return say("Your added song is still waiting.", "Play it") { playAdded(song) } }
        if (ALONE) return
        val plan = queuePlan ?: return
        val at = playedAt?.takeIf { it.first == done.id }?.second ?: return
        if (natural(plan, at) || plan.next(at) == null) return
        val live = track?.id
        say("Your own queue order is still waiting.", "Go on") {
            if (queuePlan === plan && track?.id == live && guide?.isActive != true) { left = live.orEmpty(); guide(Due(plan, at, false, false)) }
        }
    }

    /** Plays what follows in the listener's order. It selects the song on the site and waits until the site shows it. */
    private fun guide(turn: Due, again: Boolean = false) {
        guide?.cancel()
        due = turn
        val plan = turn.plan
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (turn.ended && !turn.own && !again) calm()
                pauseRequest?.join()
                aim = turn.page
                followQueue()
                if (queue.requested != turn.page) queue.turn(turn.page)
                if (!settled(plan, turn.page)) return@launch lost()
                if (turn.target == null && !turn.turned) {
                    // Without the place of the song that ended, the site's current one may already be the next.
                    val at = turn.from ?: queue.current.takeIf { !turn.ended } ?: return@launch lost()
                    turn.from = at
                    if (!plan.leads(at)) return@launch lost()
                    turn.target = plan.next(at)
                    // The site loads more of a long queue by itself, a little later.
                    if (turn.target == null && !plan.closed && (queue.last > turn.page || turn.own && within(6_000) { queue.ready && queue.last > turn.page })) {
                        turn.turned = true
                        turn.page += 1
                        aim = turn.page
                        queue.turn(turn.page)
                        if (!settled(plan, turn.page)) return@launch lost()
                    }
                }
                // The site may have moved to the next page by itself. The song it selected has no button to start it, but it is the one.
                if (turn.target == null && turn.turned)
                    turn.target = queue.rows.firstOrNull { it.optBoolean("playable") || it.optBoolean("selected") }?.optInt("index")
                val target = turn.target
                if (target == null) {
                    // Something plays, and nothing shows that it is the right song.
                    if (turn.own && track?.playing == true) return@launch lost()
                    val last = track?.id
                    say("That was the last song in your queue.", "Play on") {
                        if (queuePlan === plan && track?.id == last && guide?.isActive != true) { queuePlan = null; command("next") }
                    }
                    return@launch
                }
                if (turn.own) within(6_000) { queue.current == target }
                while (true) {
                    // The answer to a press can be lost. Only the page's own refusal shows that it failed, so without one it isn't repeated.
                    if (turn.sent && queue.current != target) {
                        within((turn.sentAt + 6_000 - SystemClock.elapsedRealtime()).coerceAtLeast(0)) { queue.current == target }
                        if (!settled(plan, turn.page)) return@launch lost()
                        if (queue.current != target) return@launch unsure(turn, target)
                    }
                    if (queue.current == target) {
                        if (!plays(target)) return@launch lost()
                        if (turn.page != plan.page) queuePlan = null
                        if (turn.mark != pauses) return@launch
                        // Nothing here knows why it rests, so it is the listener's turn.
                        if (!within(3_000) { wait != null || stall != null || track?.playing == true }) track?.let { song ->
                            say("The next song is ready, but it isn’t playing.", "Play") { if (track?.id == song.id) command("play") }
                        }
                        return@launch
                    }
                    if (turn.mark != pauses) return@launch
                    if (++turn.tries > 2) return@launch lost()
                    select(queue.row(target) ?: return@launch lost())
                    while (queueRequest != null) delay(80)
                    if (!settled(plan, turn.page)) return@launch lost()
                }
            } finally {
                if (guide === coroutineContext[Job]) { guide = null; aim = null; due = null; if (wait == null) left = ""; followQueue() }
            }
        }
        guide = job
        job.start()
    }

    /** Goes on with a move that the account check interrupted. The queue has to show the same songs again first. */
    private fun resume() {
        val turn = due ?: return
        if (guide != null || track?.pauseOnly != false) return
        if (turn.plan !== queuePlan || turn.mark != pauses) { due = null; return }
        if (SystemClock.elapsedRealtime() - turn.since > 60_000) { due = null; return astray() }
        guide(turn, true)
    }

    /** Waits for something. The time of an ad counts separately, and a move waits for ads only so long in all. */
    private suspend fun within(limit: Long, ready: () -> Boolean): Boolean {
        var left = limit
        var last = SystemClock.elapsedRealtime()
        while (!ready()) {
            if (left <= 0) return false
            delay(80)
            val now = SystemClock.elapsedRealtime()
            val turn = due
            if (track?.ad != true || turn == null) left -= now - last
            else {
                turn.patience -= now - last
                if (turn.patience <= 0) return false
            }
            last = now
        }
        return true
    }

    /** Waits for a page of the very songs [plan] was made for. */
    private suspend fun settled(plan: QueuePlan, page: Int) = within(8_000) { queue.ready && queue.page == page && queue.order == planQueue }

    /** Waits until the player itself names the song in this place of the queue. */
    private suspend fun plays(index: Int) = within(4_000) {
        val song = queue.row(index)?.optString("video").orEmpty()
        queue.current == index && song.isNotEmpty() && song == track?.id
    }

    /** The song was pressed, and nothing shows whether that worked. Only the listener can decide to press again. */
    private fun unsure(turn: Due, target: Int) {
        val song = track?.id
        val at = queue.current
        say("YouTube Music hasn’t shown the next song yet.", "Play it") {
            if (guide?.isActive == true || queuePlan !== turn.plan || track?.id != song || queue.current != at)
                say("The queue has moved on, so nothing was done.", "") {}
            else {
                left = song.orEmpty()
                guide(Due(turn.plan, turn.from, false, false).also {
                    it.page = turn.page
                    it.turned = turn.turned
                    it.target = target
                })
            }
        }
    }

    /** The move can't go on. An ad says nothing about the order, so the order stays for the songs after it. */
    private fun lost() {
        // A row without a name after an ad doesn't say that the ad is over.
        if (track?.ad == true || track?.id.isNullOrBlank()) say("An ad is holding up your queue. Your order is kept.", "") {} else astray()
    }

    private fun astray() {
        queuePlan = null
        say("Your queue order was lost. YouTube Music’s own order is back.", "") {}
    }

    internal fun playEntry(row: JSONObject) {
        stopGuide()
        left = track?.id.orEmpty()
        select(row)
    }

    /** False when nothing was asked of the site. */
    private fun select(row: JSONObject): Boolean {
        if (ALONE) { refuse("queuePlay"); return false }
        val live = track ?: return false
        if (owner == null || owner != currentOwner() || live.pauseOnly || row.optString("id") != live.id || !row.optBoolean("playable") ||
            row.optBoolean("selected") || queueRequest != null) return false
        if (starting?.isActive == true || pauseRequest?.isActive == true) { failed("The player is busy. Try that song again."); return false }
        val request = QueueRequest(row.getString("revision"), row.getInt("index"), row.getString("token"))
        queueRequest = request
        command("queuePlay", entry = row)
        return true
    }

    internal fun checkQueue(revision: String, current: Int) {
        val request = queueRequest
        val id = queueKey
        revived = false
        // The site can select the next song while the player still names this one.
        if (current >= 0 && id != null && (playedAt?.first != id || queue.row(current)?.optString("video") == id)) playedAt = id to current
        // A page can be built again with new revisions. The order holds as long as the songs are the same.
        if (queuePlan != null && (current == -2 && guide?.isActive != true || queue.order != planQueue)) {
            stopGuide()
            endRequest()
            astray()
        } else if (request != null && request.revision != revision) {
            // Once the page has pressed the song, the song itself shows what came of it.
            if (wait?.let { it.pressed && it.asked > 0 } == true) endRequest() else failed("The queue changed. Try that song again.")
        }
        else if (request?.confirmedBy(revision, current) == true) endRequest()
    }

    private fun endRequest() {
        queueRequest = null
    }

    private fun failed(message: String) {
        endRequest()
        // An order that is being followed tries again, and says so itself if it fails.
        if (guide?.isActive != true) say(message, "") {}
    }

    private var refusal = ""
    private val condition = Regex("[A-Za-z]{2,12}: [a-z ]{2,16}")
    private var watch: Job? = null
    // A queue selection or skip can start audio, even while the current item is paused.
    private var starting: Job? = null
    private var pauseRequest: Job? = null
    private var generation = 0
    private var owner: String? = null
    /** The page's mark for the account proof that the current song was read under. It names nobody. */
    internal var proof = ""
        private set

    // A catalog move temporarily clears private metadata. Keep the deadline
    // through that move, cancelling it when the listening session ends.
    private var timer: Job? = null
    /** When the timer stops the music, on the elapsed clock. */
    var sleepAt by mutableLongStateOf(0)
        private set
    /** The song after which the music stops. */
    var sleepAtEnd by mutableStateOf("")
        private set

    /** Whether any timer runs. */
    internal val timed get() = sleepAt > 0 || sleepAtEnd.isNotEmpty()
    /** Whether the page has taken over the stop after this song. Before that no screen calls the timer set. */
    internal val sleepsAfter get() = sleepAtEnd.isNotEmpty() && armed == sleepAtEnd

    /** The player as it is now. Another one, or the same one after an account check, has another number. */
    internal val run get() = generation
    /** Whether the song [id] is still the one in the player of [run]. */
    private fun holds(id: String, run: Int) = run == generation && track?.let { !it.pauseOnly && it.id == id } == true && owner != null && owner == currentOwner()
    // Each choice in the sheet replaces the one before it, also one that still waits for the page.
    private var choices = 0

    /** Stops the music after the song [id]. Only the page can do that in time, so the timer that runs is replaced once it agrees. */
    internal suspend fun sleepAfterSong(id: String, run: Int): Boolean {
        val choice = ++choices
        arming?.join()
        if (choice != choices || !holds(id, run)) return false
        val taken = tellRest(id, true)
        if (taken != true || choice != choices || !holds(id, run)) {
            // The page may have it all the same. The next row takes it back.
            if (sleepAtEnd != id) armed = null
            return false
        }
        endTimer()
        sleepAtEnd = id
        armed = id
        return true
    }

    /** Null when no answer came. */
    private suspend fun tellRest(id: String, on: Boolean): Boolean? = try {
        browser.tell("player", "transport", JSONObject().put("action", "restAt").put("id", id).put("menu", if (on) "on" else "off").put("proof", proof))
    } catch (_: ClientFailure) { null }

    // What the page was last told about the song to stop after. Null when that isn't certain.
    private var armed by mutableStateOf<String?>("")
    // How often in a row the page refused to take it over.
    private var refusals = 0
    private var arming: Job? = null
    /** Tells the page after which song it has to stop. Only the page can do that before the site starts the next one. */
    private fun armRest(live: Track) {
        val want = sleepAtEnd.takeIf { it == live.id }.orEmpty()
        val who = owner ?: return
        if (live.pauseOnly || armed == want || arming?.isActive == true || currentOwner() != who || proof.isEmpty()) return
        val token = generation
        arming = scope.launch {
            val taken = tellRest(live.id, want.isNotEmpty())
            if (token != generation) return@launch
            armed = if (taken == true) want else null
            refusals = if (taken == false && want.isNotEmpty()) refusals + 1 else 0
            // A timer that nothing keeps must not look as if it did.
            if (refusals > 5 && sleepAtEnd == want) {
                refusals = 0
                sleepAtEnd = ""
                say("The timer for the end of the song is off. It couldn’t follow to this song.", "") {}
            }
        }
    }

    /** Ends the music for the timer when [done] is the song it was set for. */
    private fun rests(done: Track): Boolean {
        if (sleepAtEnd.isEmpty() || sleepAtEnd != done.id) return false
        sleepAtEnd = ""
        rest()
        calm()
        return true
    }
    var sleepMinutes by mutableIntStateOf(0)
        private set

    private fun endTimer() {
        timer?.cancel()
        timer = null
        sleepMinutes = 0
        sleepAt = 0
        sleepAtEnd = ""
    }

    /** Sets the timer over the song [id] in the player of [run], or turns it off with 0. False when it could not be set. */
    internal fun setSleepTimer(minutes: Int, id: String = "", run: Int = 0): Boolean {
        choices++
        if (minutes != 0 && (minutes !in 1..60 || !holds(id, run))) return false
        endTimer()
        track?.let(::armRest)
        if (minutes == 0) return true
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
        return true
    }

    /** Drops the songs added here. Used when the listener stops the music or the account changes. */
    internal fun forgetWaiting() { batch = Any(); launching = null; songs = emptyList(); holder = null }

    /** [arranged] keeps an order chosen here for the same account. It holds only positions, and the queue must prove itself again. */
    fun clear(arranged: Boolean = false) {
        stopGuide()
        if (!arranged) {
            queueOwner = null
            queuePlan = null
        }
        endRequest()
        resetPlayback()
        settle(why = "player closed")
        forgetGap()
        stayed = null
    }

    /** Forgets the song before an account check, and where it was in the queue. */
    private fun forgetGap() {
        gap = null
        playedAt = null
        handed = ""
        left = ""
    }

    private fun resetPlayback() {
        track?.takeIf { !it.pauseOnly }?.let(::keep)
        generation++
        if (armed != "") armed = null
        error = ""
        guide?.cancel()
        guide = null
        aim = null
        starting?.cancel()
        starting = null
        watch?.cancel()
        watch = null
        owner = null
        proof = ""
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
        told = null
    }

    fun pauseOnly() {
        // Navigation, owner verification and feed binding can request the same
        // metadata-free session in succession. Keep Stop available between them.
        if (owner == null && watch == null && track == null && media != null) return
        // Without a certain account nothing that was asked for goes on.
        wait?.takeIf { it.pressed && it.asked > 0 }?.let { end(it, Stall.START, End.PROOF) }
        // Only opaque queue positions may survive this proof check. A fresh
        // private feed must name the same queue and supply new live controls.
        resetPlayback()
        val token = generation
        val session = MediaSession(context, "Music")
        media = session
        // Something plays or is about to. Android offers its Pause button only in this state.
        onlyPause(session, token, if (stopped) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING, "Getting ready")
    }

    private fun quiet(state: Int) = PlaybackState.Builder().setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
        .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f).build()

    /** Gives Android a session that names nothing and can only pause, also while the next song is still on its way. */
    private fun onlyPause(session: MediaSession, token: Int, state: Int, status: String) {
        told = null
        fun press() { if (generation == token && session === media) command("pause") }
        session.setMetadata(null)
        session.setCallback(object : MediaSession.Callback() {
            override fun onPause() = press()
            override fun onStop() = press()
            // Many headsets have one key for Play and Pause. Nothing can be played here, so it always means Pause.
            override fun onMediaButtonEvent(intent: Intent): Boolean {
                @Suppress("DEPRECATION")
                val key = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                if (key?.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && key?.keyCode != KeyEvent.KEYCODE_HEADSETHOOK) return super.onMediaButtonEvent(intent)
                if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) press()
                return true
            }
        })
        session.setPlaybackState(quiet(state))
        session.isActive = true
        if (state == PlaybackState.STATE_PLAYING) notice.show(session, MediaButtons("", status, listOf("pause"))) { press() } else notice.clear()
    }

    fun observe(expected: String, bound: () -> Unit) {
        pauseOnly()
        if (queueOwner != expected) {
            stopGuide()
            queuePlan = null
            forgetGap()
            endRequest()
        }
        queueOwner = expected
        if (holder != null && holder?.owner != expected) forgetWaiting()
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
                                broken("player page empty")
                                return@collect
                            }
                            proof = data.optString("proof")
                            val buttons = data.optJSONArray("controls")
                            val controls = if (buttons == null) emptySet() else
                                (0 until buttons.length()).map { buttons.optString(it) }.filter { !ALONE || it != "next" && it != "previous" }.toSet()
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
                                }, data.optBoolean("failed"), data.optString("videoMenu"), data.optString("songMenu"),
                                data.optJSONArray("dim")?.let { names -> (0 until names.length()).map { names.optString(it) } }.orEmpty())
                            rating = if (next.pauseOnly) "" else data.optString("rating")
                            links = if (next.pauseOnly) emptyList() else data.optJSONArray("links")?.let { found ->
                                (0 until found.length()).mapNotNull { found.optJSONObject(it) }.map { Link(it.optString("title"), it.optString("path")) }
                            }.orEmpty()
                            ahead = data.optInt("ahead")
                            still = if (next.pauseOnly) "" else data.optString("still")
                            // The page's own word counts. Without it the next step asks again.
                            if (!next.pauseOnly && armed == next.id && !data.optBoolean("rests")) armed = null
                            // Either step can stop this player or open the next one. Then this row says nothing about what is there now.
                            if (next != track) update(next, token)
                            if (token != generation) return@collect
                            // The page names the control and the state that turned it down, and nothing else gets into the log.
                            data.optString("refused").let { if (it != refusal) { refusal = it; if (it.matches(condition)) note("page", it) } }
                            wait?.takeIf { it.pressed }?.let { turn ->
                                if (data.has("piece")) turn.piece = data.optInt("piece")
                                if (still.isNotEmpty() && turn.asked > 0 && ALONE) end(turn, Stall.START, End.ASKED)
                                else if (data.optString("heard") == turn.token) sound(turn, next)
                                // The page ended it: the song was paused, or the time was up.
                                else if (data.optString("lost") == turn.token)
                                    end(turn, reason(turn, next), if (!turn.open) null else if (data.optString("refused") == "run: time") End.TIME else if (still.isNotEmpty()) End.ASKED else End.PAGE)
                            }
                            if (token != generation) return@collect
                            if (data.optBoolean("ended") && track?.id == next.id) finished(next)
                            if (token != generation) return@collect
                            bound()
                        } else if (state is FeedState.Closed || state is FeedState.Failed) broken("player page closed")
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (token == generation) broken("player page unread") }
        }
    }
    /** The player's page is gone. Whoever pressed a song hears that it won't come. */
    private fun broken(why: String) {
        val turn = wait?.takeIf { it.pressed }
        turn?.let { note("run", why); it.told = true }
        interrupt()
        if (turn != null) say("The song didn’t start. Press it again.", "") {}
    }

    internal suspend fun canShare(id: String): Boolean {
        val expected = owner ?: return false
        val token = generation
        fun current() = currentOwner() == expected && generation == token && track?.id == id && track?.pauseOnly == false
        return try {
            val args = JSONObject().put("action", "checkItem").put("id", id).put("proof", proof)
            current() && browser.accountScope("main") == expected && current() &&
                browser.accountScope("player") == expected && current() &&
                browser.tell("player", "transport", args) && current()
        } catch (_: ClientFailure) { false }
    }

    fun command(action: String, seconds: Long = 0, percent: Int? = null,
                tab: String? = null, entry: JSONObject? = null, rate: Float? = null, menu: String? = null,
                press: String? = null, wanted: String = "", onRefused: (() -> Unit)? = null, onAccepted: (() -> Unit)? = null) {
        if (action == "pause") {
            wait?.takeIf { it.pressed }?.let { note("run", End.STOP.word); it.told = true }
            val out = wait?.open == true || loud
            wait?.open = false
            rest()
            cancelStart()
            val quiet = calm()
            if (out) retire(quiet)
            return
        }
        if (action == "previous") { stopGuide(); left = track?.id.orEmpty() }
        val expected = owner ?: return
        val item = track ?: return
        val token = generation
        if (currentOwner() != expected) return
        val skip = action == "skipAd" && item.ad && item.id.isNotBlank() && !item.promo?.token.isNullOrEmpty()
        if (item.pauseOnly && !skip) return
        val startsPlayback = action == "play" || action == "queuePlay" || action == "next" || action == "previous" || action == "still"
        // Only the very song that was pressed can be tried. What the site would choose is not known before.
        if (startsPlayback && action != "play" && ALONE) return refuse(action)
        if (action == "play" && item.playing) return
        if (startsPlayback && loud && pauseRequest?.isActive != true && wait == null) return say(UNSURE, "") {}
        if (startsPlayback && (starting?.isActive == true || pauseRequest?.isActive == true)) return
        val turn = when {
            !startsPlayback -> null
            action == "play" || action == "still" -> expect(item.id)
            else -> expect(entry?.optString("video") ?: wanted, item.id)
        }
        // The page forgets the song to stop after when it is told to leave it.
        if (startsPlayback && armed != "") armed = null
        // The person wants this very song, so how the one before it ended no longer matters.
        if (action == "play") gap = null
        val selection = if (action == "queuePlay") queueRequest ?: return else null
        if (selection != null && selection.token != entry?.optString("token")) return
        // Until the page was asked, nothing can start.
        var asked = false
        var muted = false
        val operation = scope.launch {
            try {
                fun current() = token == generation && currentOwner() == expected &&
                    (selection == null || queueRequest === selection) &&
                    track?.id == item.id && track?.pauseOnly == item.pauseOnly
                if (browser.accountScope("main") != expected || !current() ||
                    browser.accountScope("player") != expected || !current()) return@launch
                val args = JSONObject().put("id", item.id).put("action", action).put("seconds", seconds).put("proof", proof)
                if (skip) {
                    if (track?.promo?.token != item.promo.token) return@launch
                    args.put("token", item.promo.token)
                }
                if (rate != null) args.put("rate", rate.toDouble())
                if (percent != null) args.put("percent", percent)
                if (tab != null) args.put("tab", tab)
                if (menu != null) args.put("menu", menu)
                if (action in Gate.menus) args.put("opens", true)
                if (press != null) args.put("token", press)
                if (action == "repeat") args.put("label", item.repeatLabel)
                if (action == "shuffle") args.put("label", item.shuffleLabel)
                if (entry != null) {
                    if (entry.optString("id") != item.id) return@launch
                    args.put("token", entry.getString("token")).put("index", entry.getInt("index"))
                        .put("revision", entry.getString("revision"))
                }
                if (startsPlayback) {
                    // Nothing moves before the player is certainly mute.
                    muted = true
                    if (!hush()) {
                        if (wait === turn) say("The player couldn’t be kept quiet, so nothing was started.", "") {}
                        return@launch
                    }
                    if (!current() || wait !== turn) return@launch
                    turn?.order(args)
                }
                ensureActive()
                if (selection != null) due?.apply { sent = true; sentAt = SystemClock.elapsedRealtime() }
                asked = true
                turn?.asked = SystemClock.elapsedRealtime()
                val accepted = if (turn == null) browser.tell("player", "transport", args) else {
                    turn.page = document()
                    turn.proof = args.getString("proof")
                    withTimeoutOrNull(REPLY) { browser.tell("player", "transport", args) } ?: return@launch answer(turn, null)
                }
                if (accepted) turn?.answered = true
                if (!accepted && turn != null) {
                    if (wait !== turn) return@launch
                    if (selection != null) say("That song isn’t available any more.", "") {}
                    onRefused?.invoke()
                    return@launch end(turn, reason(turn, track))
                }
                // A Pause since then has cancelled this job.
                ensureActive()
                if (startsPlayback && accepted) stopped = false
                if (!current()) return@launch
                error = if (accepted) "" else "Use the site player for this control."
                if (accepted) onAccepted?.invoke() else onRefused?.invoke()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (turn != null && asked) answer(turn, null)
                else if (token == generation) error = "Could not confirm playback."
            }
        }
        if (turn != null) operation.invokeOnCompletion { if (!asked) if (muted) end(turn, reason(turn, track)) else settle(turn) }
        if (startsPlayback) starting = operation
    }

    private fun update(next: Track, token: Int) {
        val before = track
        if (before?.id != next.id || next.playing && !before.playing) error = ""
        // A controller holding the previous session token cannot issue
        // commands after the site advances or playback fails.
        val known = before?.takeIf { !it.pauseOnly }
        // A row without a name and an ad say nothing about what follows, so the song before them stays known. It stays so as well while
        // the song after them hasn't played yet: only what is heard, or an end that was seen, shows how the one before was left.
        val past = gap ?: known
        if (next.id.isBlank() || next.ad) {
            if (known != null) keep(known)
            // An ad or a row without a name can hide the end of the song, and the next one could sound before anything here knows it.
            if (past != null && past.over && left.isEmpty()) rests(past)
        } else if (past?.id == next.id) {
            // A gap inside the song that already played.
            gap = null
            // The page stops the song a moment before its end.
            if (past.playing && !next.playing && !next.buffering && next.over && !next.failed) rests(next)
        } else if (past != null) {
            val unseen = gap != null || known == null
            // Next, Previous or a song in the queue was pressed here, so leaving it was a choice and not an end.
            val chosen = known?.id != next.id && left.isNotEmpty() && (left == past.id || left == known?.id)
            // The site can move on before it reports the end. That counts as the end only when the song was seen to be over and the next
            // one is heard from its start. A song that only stands there proves nothing.
            val ended = past.over && next.playing && next.position <= 10
            if (known?.id != next.id) left = ""
            if (chosen) {
                gap = null
                // The listener went on by themselves, and the timer goes with them.
                if (sleepAtEnd == past.id) sleepAtEnd = next.id
            }
            // The song with the timer is over, however that happened. The next one doesn't have to be heard first.
            else if (rests(past)) gap = null
            else if (ended) { gap = null; track = next; finished(past) }
            // Something else plays, and how much time went by proves nothing.
            else if (next.playing) {
                gap = null
                if (past.playing && (unseen || past.duration > 0 && past.duration - past.position < 15)) { track = next; offer(past) }
            }
            else keep(past)
        }
        // The song that follows may already be on its way in a new player. This row belongs to the old one.
        if (generation != token) return
        if (handed == next.id && next.playing && next.position < next.duration - 5) handed = ""
        if (before != null && (before.id != next.id || before.pauseOnly != next.pauseOnly)) releaseMedia()
        track = next
        attend(next, before)
        armRest(next)
        if (next.id.isNotBlank() && !next.failed) stayed = null
        followQueue()
        resume()
        if (before != null && before.buffering && !next.buffering || next.playing && before?.playing != true) wake()
        if (generation != token) return
        if (next.pauseOnly) endRequest()
        present()
    }

    // The song that Android's own controls name. Null while they name nothing and can only pause.
    private var told: Track? = null

    /** Gives Android's own controls what the player shows. While music is on its way they can only pause, like those in the app. */
    private fun present() {
        val next = track ?: return
        val token = generation
        val session = media ?: MediaSession(context, "Music").also { media = it }
        // A press outside the app can only stop here.
        val buttons = if (coming || stall != null || ALONE) null else next.mediaButtons()
        if (buttons == null) {
            onlyPause(session, token, when {
                next.failed -> PlaybackState.STATE_ERROR
                stall == null && next.playing || coming -> PlaybackState.STATE_PLAYING
                else -> PlaybackState.STATE_PAUSED
            }, if (next.ad) "Advertisement" else "Getting ready")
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
        val before = told
        told = next
        if (before?.id != next.id || before.artist != next.artist || before.title != next.title ||
            before.duration != next.duration) {
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, next.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, next.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, next.duration * 1000).build())
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onStop() {
                    if (generation == token && session === media) {
                        rest()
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
