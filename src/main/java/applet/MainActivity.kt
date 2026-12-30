package applet

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import computer.nirvana.moksha.client.*
import computer.nirvana.moksha.runtime.*
import computer.nirvana.moksha.sdk.*
import java.security.SecureRandom
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query


/** Holds the player's page. While its picture shows inside the native player, touches pass through it. */
private class Picture(context: android.content.Context) : FrameLayout(context) {
    var through = false
    override fun dispatchTouchEvent(event: android.view.MotionEvent) = !through && super.dispatchTouchEvent(event)
}

/** How long an account may take to open before the screen says something. */
private const val OPENING_LIMIT = 15_000L
/** How long the site has to stand at a page that a person asked to see there, from the first look at the old one. */
private const val ARRIVAL = 20_000L

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("browsers", MODE_PRIVATE) }
    /** Every change without a result yet. It belongs to the app, not to a screen. */
    private val resume by lazy { Resume(prefs) }
    internal val ledger by lazy { Ledger(prefs) { then, next -> change(then) { if (changingProfile) null else next() } } }
    internal var classic by mutableStateOf(false)
    private val palette get() = if (classic) Classic else Moksha
    private fun applyAppearance() {
        val style = if (classic) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(style, style)
    }

    internal var slots by mutableStateOf(listOf<String>())
    private var displayOrder by mutableStateOf(emptyList<String>())
    internal var selected by mutableIntStateOf(0)
    /** The screens are built on it, so they have to learn when it opens or closes. */
    internal var client by mutableStateOf<Session?>(null)
    /** Whether the browser of this account could not be opened. */
    internal var broken by mutableStateOf(false)
        private set
    /** Whether the browser has been opening for longer than anyone should wait without a word. It may still open. */
    internal var late by mutableStateOf(false)
        private set
    private var opening: Job? = null
    internal var status by mutableStateOf("Connecting…")
    internal var mounted by mutableStateOf(false)
    internal var foreground = false
        private set
    private var visibleSite by mutableStateOf<String?>(null)
    internal val visiting get() = visibleSite != null
    private var interruptedPlayer = false
    private var returnToCatalog = false
    private var soundDialog: android.app.AlertDialog? = null
    private var siteExposed = false
    private var verifyPlayerReturn = false
    private var proof: Job? = null
    internal var checking by mutableStateOf(false)
    internal var pending by mutableStateOf(setOf<String>())
    private var attempt by mutableStateOf<SignIn?>(null)
    internal var changingProfile by mutableStateOf(false)
    /** Profiles removed earlier. They only stay on record here, so that none of them returns. Nothing shows, opens or erases them. */
    private var removed = setOf<String>()
    /** Why no browser was opened. Null in ordinary use. */
    internal var hold by mutableStateOf<Hold?>(null)
        private set
    /** Part of the account records can't be read. The sound accounts work, and no record of any account is written until all can be read. */
    internal var damaged by mutableStateOf(false)
        private set
    /** What would bring the records of an earlier build into today's form. It waits for the person's choice. */
    private var conversion = emptyMap<String, Any?>()
    private val seat by viewModels<Visit>()
    /** The numbers the accounts had before that. */
    private var places = emptyList<String>()
    /** The browser profile in use. Empty while [hold] is set. */
    internal val current get() = slots.getOrNull(selected).orEmpty()
    internal var signedOut by mutableStateOf(false)
    /** Browsing without an account, or after the site ended the session. */
    internal var touring by mutableStateOf(false)
        private set
    internal var openingSite by mutableStateOf(false)
    internal var path by mutableStateOf("/")
    /** What is on screen. [path] is the address the site itself is on, which can lag behind or serve several places. */
    internal var place by mutableStateOf(Place("/"))
    /** Counts the arrivals. The same page has the same [place] when the person comes back to it, but it is another visit. */
    internal var visits by mutableIntStateOf(0)
        private set
    internal val history = mutableStateListOf<Place>()
    /** Which way the last change went: 1 deeper, -1 back, 0 sideways. */
    internal var way = 0
        private set
    /** Counts requests to scroll the current page to its top. */
    internal var top by mutableIntStateOf(0)
    internal var tab = Tab.HOME
        private set
    private var serial = 0L
    /** Whether the page with this number still has its rows, so that Back needs nothing from the site. */
    internal var keeps: (Long) -> Boolean = { false }
    /** Whether a mood is chosen on a visited page. */
    internal var mooded: (Long) -> Boolean = { false }
    /** True while the site opens a page again because the person asked for it. Otherwise its rows never move the ones on screen. */
    internal var renewing = false
        private set
    internal var stage by mutableStateOf<Stage?>(null)
    private var navigation: Job? = null
    internal var owner by mutableStateOf<String?>(null)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android can end this app while its own screen for speech is open.
        speechOwner = savedInstanceState?.getString("listening")
        carried = Spot.of(savedInstanceState?.getStringArray("spot"))
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // The store is read once. Nothing is written before the person has chosen, unless a sound record already says which account it is.
        val stored = runCatching { prefs.all.toMap() }.getOrNull()
        val found = Records.read(stored.orEmpty())
        val choices = found.choices
        classic = stored?.get("classic") == true
        applyAppearance()
        DebugControls.install(this)
        scope.launch(Dispatchers.IO) { sweepShared() }
        val noisy = android.content.IntentFilter("android.media.AUDIO_BECOMING_NOISY")
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, noisy)
        slots = choices.slots
        removed = choices.deleting
        pending = choices.pending
        displayOrder = choices.order
        damaged = found.damaged
        places = found.places
        conversion = found.changes
        // A choice made on this screen counts for as long as the records still agree with it.
        val choice = seat.choice?.takeIf { it.first in slots && (damaged || conversion.isEmpty() && choices.chosen == slots.indexOf(it.first)) }
        hold = when {
            stored == null || found.start == Start.UNREADABLE || lostFile(stored) -> Hold.UNREADABLE
            choice != null || found.start == Start.OPEN -> null
            found.start == Start.FIRST -> Hold.NEW
            else -> Hold.CHOOSE
        }
        selected = if (hold != null) -1 else if (choice != null) slots.indexOf(choice.first) else choices.chosen ?: -1
        attempt = (if (damaged) choice?.second else choices.attempt)?.takeIf { it.handle == current }
        val gesture = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackStarted(backEvent: androidx.activity.BackEventCompat) { stage?.grab(place.serial) }
            override fun handleOnBackProgressed(backEvent: androidx.activity.BackEventCompat) { stage?.drag(backEvent.progress) }
            override fun handleOnBackCancelled() { stage?.rest() }
            override fun handleOnBackPressed() { if (stage?.letGo(place.serial) != false) back() else stage?.rest() }
        }
        onBackPressedDispatcher.addCallback(this, gesture)
        // With nothing left to close, Android plays its own way out of the app.
        scope.launch { snapshotFlow { stage?.busy == true || history.isNotEmpty() || touring && current in pending || unfinished != null }.collect { gesture.isEnabled = it } }
        val root = FrameLayout(this)
        playerRoot = Picture(this)
        setContentView(FrameLayout(this).apply {
            addView(playerRoot)
            addView(root)
        })
        fun content() = ComposeView(this).apply {
            setBackgroundColor(palette.paper.toArgb())
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                androidx.compose.ui.platform.InterceptPlatformTextInput(
                    interceptor = { request, next ->
                        next.startInputMethod { editor ->
                            val connection = request.createInputConnection(editor)
                            editor.imeOptions = editor.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                            connection
                        }
                    }
                ) {
                    val colors = palette
                    SideEffect { setBackgroundColor(colors.paper.toArgb()) }
                    Themed(colors) { Dashboard() }
                }
            }
        }
        val screen = content()
        root.addView(screen)
        fun failed() {
            if (isDestroyed || isFinishing) return
            invalidateOwner()
            mounted = false
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(palette.paper.toArgb()))
            screen.disposeComposition()
            client?.close()
            client = null
            late = false
            broken = true
            status = "Could not open this browser profile."
            root.removeAllViews()
            root.addView(content())
        }
        if (hold == null) opening = scope.launch {
            try {
                // A slow opening goes on behind the page that says so, and takes that page away when it is done.
                val clock = launch { delay(OPENING_LIMIT); late = !broken }
                val session = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = current)
                val made = Transport(this@MainActivity, session, scope, { stopPlayer() },
                    { if (starting) request?.cancel() }, { hushPlayer(session) }, { restorePlayerSound(session) },
                    { shutPlayer(session) }, { playerDocument }, ::hindrance) { owner }
                made.proven = { owner?.let { who -> Holder(current, who) } }
                made.playWaiting = { entry -> play(entry.path, true) }
                made.say = { text, action, run -> stage?.messages?.show(text, action, run = run) }
                transport = made
                client = session
                // The position is noted for as long as this player exists.
                launch { snapshotFlow { if (made.coming || made.stall != null) null else made.track }.collect(::mark) }
                session.onSignal { event ->
                    when (event) {
                        is SessionSignal.Website -> {
                            visibleSite = event.context.takeIf { event.visible }
                            soundDialog?.dismiss()
                            if (event.visible && !AUDIBLE) android.widget.Toast.makeText(this@MainActivity, "The website is silent in this version.", android.widget.Toast.LENGTH_LONG).show()
                            if (!event.visible && event.context == "player") interruptedPlayer = false
                            if (visiting && event.context == "main") { siteExposed = true; scope.launch { expose() } }
                            if (visiting) {
                                stage?.closePlayer()
                                catalogMemory = CatalogMemory()
                            }
                            if (event.context == "player") {
                                if (visiting) {
                                    // The person can choose another song or position there, and that one counts.
                                    wandered = true
                                    transport?.dropMove()
                                    dropTimer()
                                    verifyPlayerReturn = true
                                    placeVideo(null)
                                    playerRoot.bringToFront()
                                } else root.bringToFront()
                            }
                            invalidateOwner()
                            if (!visiting) {
                                tellTimer()
                                if (event.context == "player") {
                                    if (!playing && !restorePaused) stopPlayer()
                                    checkOwner()
                                } else {
                                    checking = true
                                    returnToCatalog = true
                                    scope.launch {
                                        if (!session.silence("main")) {
                                            session.changeSiteMute(true)
                                            problem = "Could not confirm the website paused."
                                        }
                                        resumeCatalog()
                                    }
                                }
                            }
                        }
                        is SessionSignal.Account -> if (!event.verified && event.context == "player") {
                            if (browseGuard?.isActive == true) {
                                // A same-document advance also retires proof. Wake the bounded check.
                                desk?.playerLost()
                                transport?.pauseOnly()
                                recheck.trySend(Unit)
                            } else guardPlayback()
                            owner?.let { bindPlayer(it) }
                        } else if (!event.verified && event.context == "main") {
                            val expected = owner ?: movingOwner
                            if (expected != null && playing && !starting && playerReady && foreground && !visiting)
                                monitorPlayer(session, expected)
                            // The document that a step replaces gives up its proof once on the way. That one is expected.
                            val step = replacing && loading && heading != 0L
                            // So is the one the site causes when it writes its own address over the one that was asked for. Until then
                            // only what the person tapped is on the screen, and that may stay for the check. Every other loss is real.
                            val rewrite = !step && rewriting && heading == place.serial && desk?.browser?.page == null
                            if (step) replacing = false else rewriting = false
                            invalidateOwner(browsing = browseGuard?.isActive == true, moving = step, named = step || rewrite)
                            if (!visiting && foreground && !loading && !openingSite) checkOwner()
                        } else if (event.context == "main") replacing = false
                        else -> Unit
                    }
                }
                root.removeAllViews()
                session.mount("main", root, screen, palette.paper.toArgb()) {
                    status = "Check your connection."
                    if (owner == null) pageFailed = true
                }
                // From its first page on. Before the site is shown this is asked again, and without it the site stays closed.
                if (!AUDIBLE) session.browserMute("main", true)
                window.setBackgroundDrawable(null)
                clock.cancel()
                late = false
                mounted = true
                checkOwner()
                if (Kept.first == First.SIGN_IN) visit()
                session.failure.collect { if (it != null && client === session) failed() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed() }
        }
    }

    private var binding: Job? = null
    internal var document by mutableStateOf("")
    internal var playerDocument = ""
    internal var loading by mutableStateOf(false)
    internal var pageFailed by mutableStateOf(false)
    internal var problem by mutableStateOf("")
    private var stop: Job? = null

    private suspend fun Session.documentKey(context: String, previous: String? = null): String? = try {
        val feed = if (context == "main") "browseDocument" else "playerDocument"
        val query = Query(context, feed, emptyMap(), "memory", listOf("value"), "memory")
        withTimeoutOrNull(2300) {
            observeObjects(query, Bounds(0, 1)).use { watch ->
                val reply = watch.states.first { state ->
                    when (state) {
                        is FeedState.Rows -> !state.cached && state.items.firstOrNull()?.value
                            ?.optString("value")?.let { it.length == 36 && it != previous } == true
                        FeedState.Loading -> false
                        else -> true
                    }
                }
                if (reply is FeedState.Rows && !reply.cached)
                    reply.items.firstOrNull()?.value?.optString("value")?.takeIf { it.length == 36 }
                else null
            }
        }
    } catch (_: ClientFailure) { null }

    /** [known] is the document that is there now, when its proof says so. It then needs no question of its own. */
    private suspend fun Session.replacePage(context: String, target: String, known: String? = null): Boolean {
        val before = known ?: withTimeoutOrNull(6000) {
            var key = documentKey(context)
            while (key == null) { delay(200); key = documentKey(context) }
            key
        } ?: return false
        // Until here the old page is untouched, so a proof it loses before this line is really lost.
        if (context == "main") replacing = true
        if (!loadPath(context, target)) return false
        return withTimeoutOrNull(15000) {
            var key = documentKey(context, before)
            while (key == null) { delay(80); key = documentKey(context, before) }
            if (context == "main") document = key else playerDocument = key
            true
        } == true
    }

    /**
     * Asks the site for [target] and waits until it stands there, in a document of its own and for [who], where null is a guest. False when
     * the site shows anything else, or when [wanted] ended. The new document and the page in it share one deadline.
     */
    private suspend fun Session.stands(target: String, who: String?, wanted: () -> Boolean): Boolean = try {
        withTimeoutOrNull(ARRIVAL) {
            if (!wanted() || !replacePage("main", target, document.takeIf { it.length == 36 })) return@withTimeoutOrNull false
            val arrived = document
            val args = org.json.JSONObject().put("document", arrived).put("path", target)
            while (wanted()) {
                try { if ((if (who == null) isGuest(arrived) else accountScope("main") == who) && tell("main", "stands", args)) return@withTimeoutOrNull wanted() } catch (_: ClientFailure) { }
                delay(150)
            }
            false
        } == true
    } catch (_: ClientFailure) { false } finally { if (!loading) replacing = false }

    private suspend fun Session.silence(context: String): Boolean = withTimeoutOrNull(2200) {
        while (isActive) {
            try {
                if (tell(context, "pause")) return@withTimeoutOrNull true
            } catch (_: ClientFailure) { }
            delay(160)
        }
        false
    } == true

    private var restorePaused = false
    private var pausedOwner: String? = null
    private var proofDeadline: Job? = null

    // Main-page transitions, including website route changes, leave the player
    // mounted. No metadata or commands other than Pause survive the move.
    private var browseGuard: Job? = null
    private var movingOwner: String? = null
    private val recheck = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private suspend fun Session.readPlayerOwner(): String? {
        val current = try { accountScope("player") } catch (_: ClientFailure) { null }
        if (current != null) return current
        // A closed private watch can miss a new address in the same document.
        // Observe the public document before retrying proof on that turn.
        if (documentKey("player") == null) return null
        return try { accountScope("player") } catch (_: ClientFailure) { null }
    }


    private fun monitorPlayer(session: Session, expected: String) {
        // Repeated loss signals cannot extend the same verification deadline.
        if (browseGuard?.isActive == true) return
        proofDeadline?.cancel()
        binding?.cancel()
        desk?.playerLost()
        transport?.pauseOnly()
        movingOwner = expected
        browseGuard = scope.launch {
            // Allow one page replacement plus a bounded check of its owner.
            // Never let player proof go unchecked for more than 4.5 seconds.
            withTimeoutOrNull(25_500) {
                var lastMatch = android.os.SystemClock.elapsedRealtime()
                while (isActive && foreground && !visiting && playing) {
                    val remaining = 4500 - (android.os.SystemClock.elapsedRealtime() - lastMatch)
                    val key = withTimeoutOrNull(remaining) {
                        var verified = session.readPlayerOwner()
                        while (verified == null) {
                            delay(200)
                            verified = session.readPlayerOwner()
                        }
                        verified
                    }
                    if (key != expected) break
                    lastMatch = android.os.SystemClock.elapsedRealtime()
                    withTimeoutOrNull(900) { recheck.receive() }
                }
            }
            ensureActive()
            if (playing && client === session) {
                problem = "Playback stopped while checking your account."
                stopPlayer()
            }
        }
    }

    private fun endBrowseGuard() {
        browseGuard?.cancel()
        browseGuard = null
        movingOwner = null
    }

    private fun guardPlayback() {
        desk?.playerLost()
        if (!playing || visiting || !foreground) {
            proofDeadline?.cancel()
            proofDeadline = null
            transport?.clear()
            return
        }
        transport?.pauseOnly()
        if (proofDeadline?.isActive == true) return
        proofDeadline = scope.launch {
            delay(4500)
            transport?.giveUp()
            val session = client ?: return@launch
            if (!session.silence("player")) {
                stopPlayer()
                problem = "Couldn’t confirm playback. Open the player to retry."
            } else problem = "Playback paused while checking the account."
        }
    }

    private var mutedPlayer = false
    // A failed confirmation may still have changed the policy for a future page.
    private var mutedSite = false
    private var siteMuteConfirmed = false

    private suspend fun Session.browserMute(context: String, muted: Boolean): Boolean =
        try { setAudioMuted(context, muted || !AUDIBLE) } catch (_: ClientFailure) { false }

    private var soundChange = 0L
    private suspend fun Session.changeSiteMute(mute: Boolean): Boolean {
        val change = ++soundChange
        if (mute) mutedSite = true
        siteMuteConfirmed = false
        val confirmed = browserMute("main", mute)
        if (change != soundChange || client !== this) return false
        siteMuteConfirmed = mute && confirmed
        if (!mute && confirmed) mutedSite = false
        return confirmed
    }

    /** Mutes the player before a song is asked for. It stays so until the page has heard that very song. */
    private suspend fun hushPlayer(session: Session): Boolean {
        if (client !== session || !playerReady) return false
        mutedPlayer = true
        return session.browserMute("player", true)
    }

    private suspend fun restorePlayerSound(session: Session): Boolean {
        if (!foreground || visiting || client !== session) return false
        if (!mutedPlayer) return true
        if (!session.browserMute("player", false)) return false
        mutedPlayer = !AUDIBLE
        return foreground && !visiting && client === session
    }

    /** Closes the player's browser, so nothing in it can be heard. True only when it is certainly gone. */
    private suspend fun shutPlayer(session: Session): Boolean {
        if (client !== session || !playerReady) return true
        val gone = try { session.unmount("player") } catch (_: ClientFailure) { false }
        if (gone) { playerReady = false; mutedPlayer = false }
        return gone || !playerReady
    }

    /** What stands in the way of a song right now. Stop is in this window, so this window has to be the one in front. */
    private fun hindrance(): End? = when {
        !foreground || !resumed || isFinishing -> End.AWAY
        visiting || !window.decorView.hasWindowFocus() -> End.WINDOW
        // The site's own picture is drawn over the page.
        playerRoot.through && transport?.stopAt?.let { it.top < playerRoot.bottom && it.bottom > playerRoot.top } == true -> End.CONTROL
        else -> null
    }
    private var resumed = false

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (!focus && transport?.loud == true) transport?.leave(End.WINDOW)
    }

    private fun interruptSite() {
        val session = client ?: return
        if (!mounted) return
        scope.launch {
            if (siteExposed) {
                session.changeSiteMute(true)
                if (visibleSite == "main") recoverVisit()
            }
            if (!session.silence("main") && siteExposed && !siteMuteConfirmed)
                problem = "Could not confirm the website paused. Check the site."
        }
    }

    /** [keep] is for a song that takes over from the one before, so the player stays open. With [timer] the sleep timer runs on. */
    private fun stopPlayer(keep: Boolean = false, arranged: Boolean = false, timer: Boolean = keep) {
        desk?.playerLost()
        after?.cancel()
        returning?.cancel()
        returning = null
        if (!timer) transport?.setSleepTimer(0)
        if (!keep) stage?.closePlayer()
        endBrowseGuard()
        restorePaused = false
        proofDeadline?.cancel()
        proofDeadline = null
        binding?.cancel()
        transport?.clear(arranged)
        playing = false
        val session = client ?: return
        if (!playerReady || stop?.isActive == true) return
        stop = scope.launch {
            try {
                mutedPlayer = true
                val muted = withTimeoutOrNull(CUT) { session.browserMute("player", true) } == true
                val paused = muted && session.silence("player")
                if (paused) session.place("player", PagePlace.COVERED)
                else if (playerReady) {
                    if (session.unmount("player")) {
                        playerReady = false
                        mutedPlayer = false
                    } else problem = "Could not confirm playback stopped. Check the player."
                }
            } catch (_: ClientFailure) { problem = "Player disconnected. Reopen the app." }
        }
    }

    private fun bindPlayer(expected: String) {
        val session = client ?: return
        binding?.cancel()
        if (!playing || !foreground || visiting || owner != expected) return
        binding = scope.launch {
            repeat(8) {
                val confirmed = session.readPlayerOwner()
                if (!foreground || visiting || owner != expected) return@launch
                if (confirmed == expected) {
                    // Both pages now prove the same owner. A delayed first row is a
                    // separate failure from a lost account and gets its own deadline.
                    proofDeadline?.cancel()
                    // play() owns the initial row deadline and says when it has passed.
                    proofDeadline = if (starting) null else scope.launch {
                        delay(3500)
                        problem = "Player status unavailable. Try the website."
                        stopPlayer()
                    }
                    transport?.observe(expected) {
                        proofDeadline?.cancel()
                        proofDeadline = null
                        if (transport?.track?.playing == true && problem == "Playback paused while checking the account.") problem = ""
                    }
                    return@launch
                }
                if (confirmed != null) { stopPlayer(); return@launch }
                delay(280)
            }
            stopPlayer()
        }
    }

    private val unplugged = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            request?.cancel()
            val resume = when {
                visibleSite == "player" -> lastOwner
                !visiting && playing && !starting && playerReady -> owner ?: movingOwner
                else -> null
            }
            stopPlayer()
            if (resume != null) {
                interruptedPlayer = visibleSite == "player"
                pausedOwner = resume
                restorePaused = true
                if (interruptedPlayer) recoverVisit() else checkOwner()
            }
            interruptSite()
        }
    }

    /** The profile lists as they are stored. They always go together, so that the selected place fits the list it was stored with. */
    private fun lists(slots: List<String> = this.slots, order: List<String> = displayOrder, pending: Set<String> = this.pending,
        removed: Set<String> = this.removed, selected: Int = this.selected) = mapOf("slots" to slots.joinToString(","),
        "order" to order.joinToString(","), "pending" to pending, Records.REMOVED to removed, "selected" to selected)

    private fun android.content.SharedPreferences.Editor.put(next: Map<String, Any?>) = apply {
        next.forEach { (name, value) ->
            when (value) {
                is Set<*> -> putStringSet(name, value.filterIsInstance<String>().toSet())
                is Int -> putInt(name, value)
                is Long -> putLong(name, value)
                is Float -> putFloat(name, value)
                is Boolean -> putBoolean(name, value)
                is String -> putString(name, value)
                else -> remove(name)
            }
        }
    }

    /** Stores all of [next] in one step. Null takes a name away. A failed write can still change what this process reads, and nobody
     * knows what the phone kept. So each of these names gets back exactly what it had. Until the phone confirms that too, no other
     * change of the accounts is stored. */
    private fun replace(next: Map<String, Any?>): Boolean = synchronized(Kept) {
        if (!settled()) return false
        val before = runCatching { prefs.all.toMap() }.getOrNull() ?: return false
        if (runCatching { prefs.edit().put(next).commit() }.getOrDefault(false)) return true
        Kept.unsettled = !runCatching { prefs.edit().put(next.mapValues { before[it.key] }).commit() }.getOrDefault(false)
        return false
    }

    /** Stores one change of the accounts after the other, away from the screen. [next] is asked once its turn comes, and says with null
     * that it no longer applies. [then] follows from a stored change before the next one begins. */
    private suspend fun change(then: () -> Unit = {}, next: () -> Map<String, Any?>?): Boolean = withContext(NonCancellable) {
        records.withLock {
            val values = next() ?: return@withLock false
            withContext(Dispatchers.IO) { replace(values) }.also { if (it) then() }
        }
    }
    private val records = Mutex()

    /** Whether the phone's storage holds what this process reads. After a failed write that is asked again, and what was stored since
     * then counts too, so nothing newer is taken back. */
    private fun settled(): Boolean {
        if (Kept.unsettled) Kept.unsettled = !runCatching { prefs.edit().commit() }.getOrDefault(false)
        return !Kept.unsettled
    }

    /** Android answers with nothing when it can't read the file. A new app has no file at all, or one that is a whole empty list. */
    private fun lostFile(stored: Map<String, *>): Boolean {
        if (stored.isNotEmpty()) return false
        return runCatching {
            val file = java.io.File(dataDir, "shared_prefs/browsers.xml")
            file.exists() && !Regex("\\s*(<\\?xml[^<>]*\\?>)?\\s*<map\\s*/>\\s*").matches(file.readText())
        }.getOrDefault(true)
    }

    /** Names a new, empty browser profile. It is stored in the same step as its selection, by whoever asked for it. */
    private fun addSlot(): String {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val handle = bytes.joinToString("") { "%02x".format(it) }
        slots = slots + handle
        Kept.made += handle
        displayOrder = displayOrder + handle
        pending = pending + handle
        return handle
    }

    /** Takes back a profile that [addSlot] made for a choice that could not be stored. No browser was ever opened in it. */
    private fun dropSlot(handle: String) {
        slots = slots - handle
        displayOrder = displayOrder - handle
        pending = pending - handle
        Kept.made -= handle
    }

    /** Opens the account that was chosen while none was in use. Null makes a new one. What an earlier build left is converted in the
     * same step. Until that is stored nothing else can be chosen. [first] is what follows once it is open. */
    internal fun pick(handle: String?, first: First? = null) {
        if (hold != Hold.CHOOSE && hold != Hold.NEW || changingProfile || damaged && handle !in slots) return
        if ((handle == null || handle in pending) && oneAtATime(handle)) return
        val made = if (handle == null) addSlot() else null
        val index = slots.indexOf(handle ?: made)
        if (index < 0) return
        changingProfile = true
        scope.launch {
            if (!damaged && !change { conversion + lists(selected = index) }) {
                made?.let(::dropSlot)
                changingProfile = false
                problemSaving()
                return@launch
            }
            ensureActive()
            seat.choice = slots[index] to null
            // Only the choice that was stored has something that follows it.
            Kept.first = first
            recreate()
        }
    }

    /** What was pressed on the first page of a new app. Its browser profile is made now, and [first] goes on once that is open. */
    internal fun begin(first: First) = pick(null, first)
    private fun problemSaving() { stage?.messages?.show("Could not save this. Check the phone’s storage and try again.", plain = true) }

    private val unfinished get() = attempt?.takeIf { it.handle == current && it.handle in pending && it.from in slots }

    /** The account in use is signed in for good. Its unfinished sign-in ends in the same write, and one that belongs to another account
     * stays. If the phone can't store that, both stay as they were, and the next check of this account tries again. */
    private suspend fun finishSignIn() {
        val account = current
        fun ended() { unstored = false; pending = pending - account; attempt = null }
        if (damaged) return ended()
        val saved = change(::ended) {
            val ended = attempt?.handle ?: account
            val sign = prefs.getString(Records.SIGN_IN, null)?.takeIf { it.substringBefore(',') != ended }
            mapOf("pending" to pending - account, Records.SIGN_IN to sign)
        }
        if (!saved) { if (!unstored) problemSaving(); unstored = true }
    }
    /** Whether the person was told already that a finished sign-in could not be stored. */
    private var unstored = false
    /** Writes down that a person is about to use this browser profile. False when that could not be stored, and then no page is shown. */
    private suspend fun expose(): Boolean {
        Kept.used += current
        val open = unfinished?.takeIf { !it.opened } ?: return true
        val next = SignIn(open.handle, open.from, open.created, true)
        if (damaged) { attempt = next; return true }
        // Another change can have ended this sign-in meanwhile, written the same, or removed its account.
        return change({ attempt = next }) {
            if (attempt === open && open.handle !in prefs.getStringSet(Records.REMOVED, null).orEmpty()) mapOf(Records.SIGN_IN to next.stored()) else null
        } || attempt !== open
    }

    /** The sign-in the phone has on record, unless it is the one for [handle]. */
    private fun started(handle: String?) = recorded()?.takeIf { it.handle != handle && it.handle in pending && it.handle in slots }
    private fun recorded() = if (damaged) null else Records.read(prefs.all).choices.attempt

    /** One sign-in at a time. A second one would take the place of the first in the records, so it isn't begun, and the first can go on. */
    private fun oneAtATime(handle: String?): Boolean {
        val first = started(handle) ?: return false
        val name = accountList().firstOrNull { it.handle == first.handle }?.name ?: "another account"
        stage?.question = Question("Finish the other sign-in first?", "You began to sign in to $name. No other sign-in can start before that one is finished or you leave it with Back.",
            "Continue it", "Not now", plain = true) {
            if (hold != null) pick(first.handle) else if (first.handle != current) switchAccount(slots.indexOf(first.handle))
        }
        return true
    }

    /** Leaves an unfinished sign-in for [handle], by default the account it was begun from. A slot made for it goes too, once nothing can be signed in there. */
    private fun abandon(sign: SignIn, handle: String = sign.from) {
        if (changingProfile || !mounted && !broken && !late) return
        // Only a profile made for this attempt, in this run of the app, that nobody has used may be erased. Any other one stays in the list,
        // and so does one whose browser is opening right now.
        val unused = !late && !damaged && sign.created && !sign.opened && owner == null && sign.handle in Kept.made && sign.handle !in Kept.used
        // The sign-in ends in the same write as the change, so it goes on if that write fails.
        if (unused) forgetCurrent(handle) else switchTo(slots.indexOf(handle), null)
    }

    /**
     * Whether a removal may still go on that was asked about just now. The answer counts only for the account that was proven when the
     * question opened, in the same browser profile, while the app is in front. Without a proven account the answer is always no.
     */
    internal fun asker(): suspend () -> Boolean {
        val who = owner
        val at = current
        fun same() = foreground && !visiting && !changingProfile && owner == who && current == at
        return {
            same() && who != null && try { client?.accountScope("main") == who } catch (_: ClientFailure) { false } && same()
        }
    }

    /** Removes the account in use, once [asked] says that the question still holds. */
    internal fun remove(handle: String, asked: suspend () -> Boolean) {
        scope.launch {
            if (asked() && handle == current) forgetCurrent(asked = true)
            else stage?.messages?.show("The account changed, so nothing was removed.", plain = true)
        }
    }

    /** Takes the browser profile in use out of every list and goes on with [next]. Without one, the person chooses among those left.
     * [asked] says that a person removed an account and is told how it ended. */
    private fun forgetCurrent(next: String? = null, asked: Boolean = false) {
        if (damaged) return
        val handle = current
        val remaining = slots - handle
        navigation?.cancel()
        loading = false
        request?.cancel()
        changingProfile = true
        stopPlayer()
        invalidateOwner()
        mounted = false
        scope.launch {
            request?.join()
            stop?.join()
            val saved = records.withLock { withContext(Dispatchers.IO) {
                val names = prefs.all.keys.filter { it.startsWith("library.$handle.") || it.startsWith("${Resume.PREFIX}$handle.") } + Ledger.names(handle)
                // A sign-in that names this profile ends with it. Otherwise its name would outlast every other record.
                val sign = prefs.getString(Records.SIGN_IN, null)?.takeIf { handle in it.split(',') }
                replace((names + listOfNotNull(sign?.let { Records.SIGN_IN })).associateWith { null } +
                    lists(remaining, displayOrder - handle, pending - handle, removed + handle, remaining.indexOf(next)))
            } }
            if (!saved) {
                // Nothing was erased, so the account goes on where it was. Removing it again is up to the person.
                resumeProfile()
                problem = "The account wasn’t removed, because the phone couldn’t save that. Check its storage and try again."
                return@launch
            }
            ledger.forget(handle)
            Kept.forget(handle)
            carried = null
            client?.close()
            client = null
            // This is the process that was asked, so it may erase now. Nothing tries again later.
            val done = erase(handle) && withContext(Dispatchers.IO) { replace(mapOf(Records.REMOVED to removed)) }
            if (asked) Kept.erased = done
            seat.choice = next?.let { it to null }
            recreate()
        }
    }

    /** Goes on with the account in use after a change of accounts that could not be stored. Without its browser the page offers to open it again. */
    private fun resumeProfile() {
        changingProfile = false
        mounted = client != null
        if (!mounted) { late = false; broken = true }
        checkOwner()
    }

    private suspend fun erase(handle: String) = withContext(Dispatchers.IO) {
        runCatching { Session.removeProfile(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, handle) }.getOrDefault(false)
    }

    /** [name] is the account that opens next, or null for a new one. */
    private fun confirmSwitch(name: String?, proceed: () -> Unit) {
        if (!playing && !starting) {
            proceed()
            return
        }
        stage?.question = Question(name?.let { "Switch to $it?" } ?: "Add an account?", "The music stops and its queue is cleared.", if (name != null) "Switch" else "Add account", "Keep listening") {
            if (mounted && foreground && !visiting) proceed()
        }
    }

    internal fun accountList() = (displayOrder.filter { it in slots } + slots.filter { it !in displayOrder })
        .map { Account(it, slots.indexOf(it), slots.indexOf(it) == selected, it in pending, (places.indexOf(it).takeIf { at -> at >= 0 } ?: slots.indexOf(it)) + 1) }

    /** True while a new order of the accounts is being stored. Until then no row can be moved again. */
    internal var ordering by mutableStateOf(false)
        private set

    /** Says false to [done] when the new order could not be stored. Then the old one stays. */
    internal fun reorder(handle: String, to: Int, done: (Boolean) -> Unit = {}) {
        if (damaged || changingProfile || ordering) return done(false)
        val order = accountList().map { it.handle }.toMutableList()
        if (!order.remove(handle)) return done(false)
        order.add(to.coerceIn(0, order.size), handle)
        ordering = true
        scope.launch {
            // An account that was added or left meanwhile keeps its own place in the list.
            val saved = change({ displayOrder = order.filter { it in displayOrder } + (displayOrder - order.toSet()) }) { mapOf("order" to order.joinToString(",")) }
            ordering = false
            if (!saved) problemSaving()
            done(saved)
        }
    }

    /** Null adds an account. */
    internal fun switchAccount(slot: Int?) {
        if (changingProfile || damaged && slot == null) return
        val open = unfinished
        val target = slot?.let { slots.getOrNull(it) ?: return }
        // The slot in use is still free, so signing in goes on there.
        if (target == null && current in pending) {
            touring = false
            if (!mounted) stage?.messages?.show("The account you’re adding hasn’t opened yet. Try that one again first.", plain = true)
            return
        }
        if ((target == null || target in pending) && oneAtATime(target)) return
        if (open != null && target != null && target != open.handle) return abandon(open, target)
        confirmSwitch(target?.let { handle -> accountList().firstOrNull { it.handle == handle }?.name }) {
            val from = current
            val made = if (target == null) addSlot() else null
            val handle = target ?: made ?: return@confirmSwitch
            val known = recorded()
            // Going on with a sign-in keeps what is written about it.
            val sign = if (handle in pending && known?.handle == handle) known
                else if (handle in pending && from !in pending) SignIn(handle, from, made != null) else null
            switchTo(slots.indexOf(handle), sign, made)
        }
    }

    internal fun appearance(dark: Boolean) {
        classic = dark
        prefs.edit().putBoolean("classic", dark).apply()
        applyAppearance()
    }

    internal fun stopAll() {
        wish = null
        unreached = null
        if (carried?.owner == (owner ?: lastOwner)) carried = null
        resume.retire(current, owner ?: lastOwner)
        transport?.forgetWaiting()
        request?.cancel()
        stopPlayer()
    }

    /** Closes a player whose song could not start. The last position, the songs added here and the account stay as they are. */
    internal fun stopFailed() { wish = null; request?.cancel(); stopPlayer() }

    /** The song to come back to while no player is open. It waits, paused, and only Play starts it. An earlier build kept no name for it,
     * and a song without one has nothing to show. */
    internal val resting get() = if (playing || starting || visiting) null else resume.of(current, owner)?.takeIf { it.title.isNotEmpty() }
    /** Set while the player goes back to a spot. Until it is there, what it shows does not replace that spot. */
    private var returning: Job? = null
    private var wandered = false

    /** A position an earlier build left in Android's saved state. It waits there until the account it names proves itself. */
    private var carried: Spot? = null

    /** Takes that position over for [key]. One that this build wrote itself is always newer. */
    private fun carry(key: String) {
        val old = carried?.takeIf { it.owner == key } ?: return
        carried = null
        if (resume.of(current, key) == null) resume.keep(current, old, true)
    }

    /** The song that was asked for and has not been heard yet. The last position stays until it is. */
    private var wish: Spot? = null
    /** A position the player did not get back to. What plays before it does not replace it. */
    private var unreached: Spot? = null

    /** Notes the song and position the player shows. Ads and unread songs change nothing. */
    private fun mark(track: Track?) {
        val who = owner ?: return
        if (track == null || track.pauseOnly || !playing || visiting || returning?.isActive == true) return
        val before = resume.of(current, who)
        // Another song counts once it plays. One that the person left paused on the site was their choice.
        val wished = wish?.takeIf { it.owner == who && it.id == track.id }
        if ((before?.id != track.id || wished != null) && (!track.playing || track.buffering) && !wandered) return
        if (unreached.let { it != null && it.owner == who && it.id == track.id && track.position < it.second }) return
        unreached = null
        wandered = false
        // The next song of the same playlist keeps that playlist.
        val from = (wish?.takeIf { it.owner == who } ?: before)?.path
        val list = from?.let { android.net.Uri.parse(it).sole("list") }.orEmpty()
        val path = if (wished != null) wished.path else if (before?.id == track.id) before.path
            else "/watch?v=" + track.id + if (list.isEmpty()) "" else "&list=" + android.net.Uri.encode(list)
        wish = null
        resume.keep(current, Spot(who, track.id, path, track.position, track.duration, track.title, track.artist, track.image), !track.playing)
    }

    /** Brings the player to [spot]. A [paused] player with another song in it is closed, and the spot waits for Play instead. */
    private fun returnTo(spot: Spot, paused: Boolean) {
        returning?.cancel()
        returning = scope.launch {
            // An ad can come first.
            val there = withTimeoutOrNull(120_000) { snapshotFlow { transport?.track.takeIf { transport?.coming == false && transport?.stall == null } }.first { it != null && !it.pauseOnly && (it.id != spot.id || it.duration > 0) } }
            fun near(second: Long?) = second != null && kotlin.math.abs(second - spot.second) <= 4
            if (there == null) {
                unreached = spot
                if (!paused) stage?.messages?.show("YouTube Music didn’t go back to ${timestamp(spot.second)}.", player = true)
                return@launch
            }
            if (there.id != spot.id) { if (paused) stopPlayer(); return@launch }
            if (near(there.position)) return@launch
            transport?.command("seek", seconds = spot.second)
            val back = withTimeoutOrNull(4_000) { snapshotFlow { transport?.track }.first { it != null && (it.id != spot.id || near(it.position)) } }
            // Another song or position by now was chosen by the person, or the account is being checked again.
            val now = transport?.track
            if (back != null || now?.id != spot.id || kotlin.math.abs(now.position - there.position) > 8) return@launch
            unreached = spot
            // The old position is worth more than a wrong one, so a paused player gives way to it.
            if (paused) stopPlayer() else stage?.messages?.show("YouTube Music didn’t go back to ${timestamp(spot.second)}.")
        }
    }

    /** Opens the player again for the song that waits, at its position. */
    internal fun goOn(spot: Spot) {
        if (spot != resting) return
        if (play(spot.path, second = spot.second)) {
            if (spot.second > 0) returnTo(spot, false)
        }
    }

    /** Shows the site's own picture in [spot], above the page. Touches still go to the controls under it. */
    internal fun placeVideo(spot: androidx.compose.ui.geometry.Rect?) {
        if (visibleSite == "player" || !::playerRoot.isInitialized) return
        val parent = playerRoot.parent as? FrameLayout ?: return
        playerRoot.through = spot != null
        playerRoot.layoutParams = if (spot == null) FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            else FrameLayout.LayoutParams(spot.width.toInt(), spot.height.toInt()).apply { leftMargin = spot.left.toInt(); topMargin = spot.top.toInt() }
        if (spot != null) playerRoot.bringToFront() else parent.getChildAt(0).takeIf { it !== playerRoot }?.bringToFront()
    }

    internal fun fullVideo(on: Boolean) {
        if (on) placeVideo(androidx.compose.ui.geometry.Rect(0f, 0f, 0f, 0f)).also {
            playerRoot.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        fullScreen.show(on, foreground)
    }
    private val fullScreen by lazy { FullScreen(this) }

    /**
     * Selects the profile at [index]. [sign] is the sign-in that goes on there, or null when none does, and [made] the profile that
     * was added for this very switch. All of it is stored in one write. If that fails, the sign-in and the selection from before are
     * still there, and only [made] is taken back.
     */
    private fun switchTo(index: Int, sign: SignIn?, made: String? = null) {
        invalidateOwner()
        navigation?.cancel()
        loading = false
        request?.cancel()
        changingProfile = true
        stopPlayer()
        mounted = false
        val previous = client
        // A browser that is still opening for the account that is left would arrive in the middle of this.
        if (previous == null) opening?.cancel()
        scope.launch {
            request?.join()
            stop?.join()
            try {
                withTimeoutOrNull(2000) { previous?.flushProfile() }
            } catch (_: ClientFailure) {
                // A disconnected session may not be able to persist cookies.
            }
            ensureActive()
            if (client !== previous) {
                changingProfile = false
                made?.let(::dropSlot)
                return@launch
            }
            // Damaged records are never written, and one of them may not even be a text.
            val saved = damaged || change {
                // One that belongs to another account stays. What is on record is read when this change has its turn.
                val after = sign?.stored() ?: prefs.getString(Records.SIGN_IN, null)?.takeIf { it.substringBefore(',') != (attempt?.handle ?: current) }
                lists(selected = index) + (Records.SIGN_IN to after)
            }
            if (!saved) {
                made?.let(::dropSlot)
                resumeProfile()
                problem = "The account didn’t change, because the phone couldn’t save that. Check its storage and try again."
                return@launch
            }
            seat.choice = slots.getOrNull(index)?.let { it to sign }
            previous?.close()
            client = null
            recreate()
        }
    }

    /** True from a tap on a page of this account until the next page is proven. What the person tapped stays in sight that long. */
    internal val carrying get() = heading != 0L && heading == place.serial && lastOwner != null && !visiting && (loading || checking)
    private var heading by mutableLongStateOf(0L)
    /** True from the moment the site is told to replace the page until the old page has given up its proof. */
    private var replacing = false
    /** True while the page that was asked for can still get the site's own address, as an album does. */
    private var rewriting = false
    internal val changingPage get() = navigation?.isActive == true

    /**
     * Only a step to another page may pass [moving]. The page before then slides away as its shapes and what is public about it. Leaving
     * the app, or losing the account in any other way, clears the screen at once. With [named], the title and cover the person tapped
     * stay while the account is checked.
     */
    private fun invalidateOwner(browsing: Boolean = false, moving: Boolean = false, named: Boolean = moving) {
        if (!visiting) soundDialog?.dismiss()
        proof?.cancel()
        checking = false
        binding?.cancel()
        if (!browsing) endBrowseGuard()
        if (browseGuard?.isActive != true) guardPlayback()
        val had = owner != null || signedOut
        owner = null
        signedOut = false
        // Private words, sheets and unfinished requests go with the proof, before the next frame.
        desk?.lost(moving, had)
        if (!named) heading = 0L
        status = "Open YouTube Music to sign in or choose a channel."
    }

    private suspend fun Session.isGuest(key: String): Boolean = try {
        val args = org.json.JSONObject().put("document", key)
        tell("main", "guest", args)
    } catch (_: ClientFailure) { false }

    internal fun checkOwner(arrival: String? = null) {
        val session = client ?: return
        if (!mounted || visiting || !foreground || loading || returnToCatalog) return
        proof?.cancel()
        checking = true
        proof = scope.launch {
            status = "Checking sign-in…"
            repeat(18) { attempt ->
                if (attempt > 3 && current in pending) {
                    status = "Still checking. You can open YouTube Music to finish signing in."
                }
                val arrived = arrival?.takeIf { attempt == 0 } ?: session.documentKey("main")
                if (arrived == null) {
                    delay(150)
                    return@repeat
                }
                val key = runCatching { session.accountScope("main") }.getOrNull()
                ensureActive()
                // Somebody who was here a moment ago is rarely gone. The first answers only wait for the new page to say who it is.
                if (key == null && (lastOwner == null || attempt > 1) && session.isGuest(arrived)) {
                    ensureActive()
                    if (!foreground || visiting || client !== session) return@launch
                    if (touring && lastOwner == null) {
                        document = arrived
                        checking = false
                        pageFailed = false
                        signedOut = true
                        return@launch
                    }
                    stopPlayer()
                    pausedOwner = null
                    wish = null
                    transport?.forgetWaiting()
                    catalogMemory = CatalogMemory()
                    history.clear()
                    speechResult = null
                    speechOwner = null
                    owner = null
                    lastOwner = null
                    verifyPlayerReturn = false
                    document = arrived
                    checking = false
                    signedOut = true
                    pageFailed = false
                    // The person closed the site's page without signing in. They go back to the account they came from.
                    unfinished?.takeIf { it.opened }?.let { return@launch abandon(it) }
                    // An ended session goes on as a guest. A new account starts at the welcome page.
                    touring = current !in pending || Kept.first == First.LISTEN
                    Kept.first = null
                    if (place.path != "/") show(Place("/", serial = ++serial), 0)
                    status = if (current in pending) ""
                        else "Your session ended. Sign in again to open your library."
                    return@launch
                }
                if (key != null) {
                    signedOut = false
                    touring = false
                    if (verifyPlayerReturn) {
                        val activePlayer = session.readPlayerOwner()
                        ensureActive()
                        if (activePlayer == null) {
                            delay(500)
                            return@repeat
                        }
                        if (activePlayer != key || key != lastOwner) {
                            reloadHome()
                            return@launch
                        }
                        verifyPlayerReturn = false
                    }
                    if (lastOwner != null && lastOwner != key) {
                        speechOwner = null
                        speechResult = null
                        catalogMemory = CatalogMemory()
                        transport?.forgetWaiting()
                        lastOwner = null
                        reloadHome()
                        return@launch
                    }
                    val needsFlush = lastOwner == null || current in pending
                    lastOwner = key
                    ensureActive()
                    document = arrived
                    carry(key)
                    if (restorePaused && pausedOwner == key) {
                        stop?.join()
                        ensureActive()
                        val paused = playerReady && session.silence("player")
                        val matches = paused && runCatching { session.accountScope("player") }.getOrNull() == key
                        ensureActive()
                        if (restorePaused && matches && foreground && !visiting &&
                            runCatching { session.place("player", PagePlace.PICTURE) }.getOrDefault(false)) {
                            ensureActive()
                            playing = true
                            val spot = resume.of(current, key)
                            if (spot != null && wish == null && !wandered) returnTo(spot, true)
                        }
                    }
                    restorePaused = false
                    pausedOwner = null
                    checking = false
                    pageFailed = false
                    endBrowseGuard()
                    catalogMemory.restoreLibrary(prefs, current, key)
                    transport?.waitFor(Holder(current, key))
                    owner = key
                    // A profile with an account in it is in use, even if the sign-in could not be finished.
                    expose()
                    ensureActive()
                    presentSpeech()
                    if (playing && playerReady) {
                        guardPlayback()
                        bindPlayer(key)
                    }
                    val flushed = !needsFlush || try {
                        withTimeoutOrNull(2000) { session.flushProfile() } == true
                    } catch (_: ClientFailure) { false }
                    ensureActive()
                    if (flushed && current in pending) {
                        finishSignIn()
                        ensureActive()
                    }
                    status = if (flushed) "Signed in" else "Signed in for this session"
                    return@launch
                }
                // A freshly created document can still be finishing its first owner digest.
                delay(if (attempt < 4) 50 else if (attempt < 9) 170 else 650)
            }
            if (verifyPlayerReturn) {
                reloadHome()
                problem = "Playback stopped because the player account could not be verified."
                return@launch
            }
            stopPlayer()
            checking = false
            status = if (current in pending) "Open YouTube Music to sign in or choose a channel."
                else "Could not verify this profile. Reload Home or check the account on YouTube Music."
        }
    }

    internal fun reloadHome() {
        history.clear()
        verifyPlayerReturn = false
        stopPlayer()
        way = 0
        visits++
        place = Place("/", serial = ++serial)
        load("/")
    }

    private fun valid(address: String) = address.startsWith("/") && !address.startsWith("//") && '\\' !in address

    private fun contradicted() { stage?.messages?.show("This link names two different things, so it wasn’t opened.", plain = true) }

    /** Goes to a new place and remembers the current one, unless it only stood in for the next. */
    internal fun go(address: String, hint: Entry? = null, replace: Boolean = false, way: Int = 1) {
        if (!valid(address) && address != "#search" && address != "#typing") return
        if (unclear(address)) return contradicted()
        @Suppress("NAME_SHADOWING") val address = written(address)
        if (address == place.path) return
        var goal = Place(address, hint, ++serial)
        if (!replace) {
            // A tab goes back to the very page it showed before.
            if (way == 0) { history.lastOrNull { it.path == address }?.let { goal = it }; history.removeAll { it.path == address } }
            history.add(place)
            if (history.size > 24) history.removeAt(0)
        }
        show(goal, way)
    }

    internal fun back() {
        if (stage?.back() == true) return
        retreat()
    }

    /** Leaves the current place, whatever is open above it. */
    internal fun retreat() {
        val before = history.removeLastOrNull()
        if (before != null) show(before, -1)
        else if (touring && current in pending) { touring = false; if (place.path != "/") show(Place("/", serial = ++serial), -1) }
        else unfinished?.let { abandon(it) } ?: moveTaskToBack(true)
    }

    private fun show(goal: Place, direction: Int) {
        // A page with its rows needs only a proof, also one that is on its way for the page the person just left.
        val kept = !pageFailed && keeps(goal.serial) && (owner != null || signedOut || loading || checking)
        // A mood that never got an address can't be opened again. The list it was chosen from can.
        // Coming back to Home clears its mood, and only the site can show Home without it.
        val mood = goal.path == "/" && goal.serial != place.serial && mooded(goal.serial)
        val next = if (mood) Place("/", serial = ++serial) else if (goal.path.startsWith("#mood") && !kept) Place(MOODS, serial = ++serial) else goal
        way = direction
        visits++
        place = next
        when (next.path) { "/" -> tab = Tab.HOME; "/explore" -> tab = Tab.EXPLORE; "#search" -> tab = Tab.SEARCH; "/library", catalogMemory.collection -> tab = Tab.LIBRARY }
        // Search has no address of its own, and a page the site is still on needs no reload.
        if (next.path.startsWith("#search") || next.path == "#typing") return
        if (mood) return load(next.path)
        if (kept) { if (heading != 0L) heading = next.serial; return }
        if (next.path == path && !loading && !pageFailed && (owner != null || signedOut)) return
        load(next.path)
    }

    /** Opens the page in front again, wherever the site is now. With [renew] its rows take the place of the ones on screen. */
    internal fun reload(renew: Boolean = true) {
        if (place.path.startsWith("#mood")) { place = Place(MOODS, serial = ++serial); way = 0 }
        load(if (valid(place.path)) place.path else if (valid(path)) path else "/", renew)
    }

    /** Loads the page in front again under what it shows. False when that is on its way already, or when the site is in front. */
    internal fun renew(): Boolean = (mounted && foreground && !visiting && !openingSite && !loading).also { if (it) reload(renew = false) }

    internal fun tour() { if (signedOut) touring = true }

    /**
     * Presses a mood or filter on the site. A mood becomes a page of its own. [on] is what a filter has to become, and the site presses
     * nothing when it is that already. [still] says whether the person is still on the page it was chosen on. [done] hears false when the
     * site refused, null when nobody knows, and nothing at all once the person left.
     */
    internal fun choose(token: String, title: String, page: Boolean, on: Boolean?, still: () -> Boolean, done: (Boolean?) -> Unit) {
        val session = client ?: return done(null)
        val expected = owner ?: return done(null)
        val source = document
        val from = path
        if (navigation?.isActive == true) return done(null)
        navigation = scope.launch {
            var asked = false
            val accepted = try {
                if (session.accountScope("main") != expected || owner != expected || document != source) null
                else {
                    if (!still()) return@launch
                    val args = org.json.JSONObject().put("token", token).put("title", title).put("document", source)
                    if (on != null) args.put("on", on)
                    asked = true
                    session.tell("main", "mood", args)
                }
            } catch (_: ClientFailure) { null }
            // The site may have opened the mood behind a page the person went back to. Then it is read again before anything is pressed there.
            if (page && asked && accepted != false && (accepted == null || !still()) && path == from) path = "#left"
            if (!still()) return@launch
            if (accepted == true && page) {
                visits++
                history.add(place)
                way = 1
                path = "#mood"
                place = Place("#mood:$title", Entry("", title), ++serial)
            }
            done(accepted)
        }
    }

    /** The site opened the chosen mood. From now on it has an address to come back to. */
    internal fun arrived(at: Long, source: String, route: String) {
        // Only the page that was asked for gets an address, and only once.
        if (place.serial != at || document != source || !place.path.startsWith("#mood") || !valid(route) || unclear(route)) return
        path = route
        place = place.copy(path = route)
    }

    /** When the album that was asked for has to show a song. Only another request moves it. */
    internal var limit by mutableLongStateOf(0L)
        private set

    private fun load(destination: String, renew: Boolean = false) {
        val session = client ?: return
        limit = if (opensAlbum(destination)) android.os.SystemClock.elapsedRealtime() + ALBUM_LIMIT else 0L
        renewing = renew
        returnToCatalog = false
        if (starting) problem = "Playback start cancelled by navigation."
        path = destination
        request?.cancel()
        navigation?.cancel()
        val expected = owner
        if (playing && playerReady && !starting && expected != null && foreground && !visiting) {
            monitorPlayer(session, expected)
        }
        val known = document.takeIf { expected != null && it.length == 36 }
        val moving = expected != null || loading && heading != 0L
        invalidateOwner(browsing = true, moving = moving)
        heading = if (moving) place.serial else 0L
        replacing = false
        rewriting = moving && (isAlbum(destination) || destination.startsWith("/browse/VL") || destination.startsWith("/channel/"))
        pageFailed = false
        loading = true
        navigation = scope.launch {
            try {
                if (!session.replacePage("main", destination, known)) {
                    stopPlayer()
                    pageFailed = true
                    status = "This page took too long to load."
                    return@launch
                }
                siteExposed = false
                loading = false
                checkOwner(document)
            } catch (_: ClientFailure) { stopPlayer(); pageFailed = true; status = "Could not load music." }
            finally { if (isActive) loading = false }
        }
    }

    private lateinit var playerRoot: Picture
    internal var transport by mutableStateOf<Transport?>(null)
    internal var desk: Desk? = null
    internal var lastOwner by mutableStateOf<String?>(null)
    internal var catalogMemory by mutableStateOf(CatalogMemory())
    private var speechOwner: String? = null
    private var speechResult: String? = null
    private val voice = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (speechOwner == null) return@registerForActivityResult
        speechResult = if (result.resultCode == RESULT_OK) result.data
            ?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()?.take(180).orEmpty()
            else ""
        presentSpeech()
    }

    internal fun voiceSearch() {
        speechOwner = owner ?: return
        speechResult = null
        // The listener covers this app, and its search page is made again afterwards.
        Kept.phrase = catalogMemory.phrase
        catalogMemory.voiceNotice = ""
        try {
            voice.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        } catch (_: android.content.ActivityNotFoundException) {
            speechOwner = null
            noVoice("This phone has no app for voice typing", "Install or turn one on to search by voice.")
        } catch (_: SecurityException) {
            speechOwner = null
            noVoice("Voice typing is blocked", "Android didn’t let this app open the phone’s voice typing. This app doesn’t use the microphone itself, so there is no permission to turn on.")
        }
    }

    private fun noVoice(title: String, detail: String) {
        stage?.question = Question(title, detail, "Type instead", "Not now", plain = true) { if (place.path != "#typing") go("#typing") }
    }

    private fun presentSpeech() {
        val result = speechResult ?: return
        val expected = speechOwner ?: return
        if (!foreground || owner == null || visiting) return
        speechOwner = null
        speechResult = null
        if (owner != expected) return
        if (place.path != "#typing") go("#typing")
        val before = catalogMemory.phrase.ifBlank { Kept.phrase }
        Kept.phrase = ""
        if (before.isNotBlank()) catalogMemory.phrase = before
        if (result.isNotEmpty()) {
            if (before.isBlank() || before.trim() == result) catalogMemory.phrase = result
            else stage?.question = Question("Replace your search?", "You typed “$before”. The phone heard “$result”.", "Use what it heard", "Keep mine") { catalogMemory.phrase = result }
        }
        else catalogMemory.voiceNotice = "No speech received. Try again or type a search."
    }
    private var playerReady = false
    internal var playing by mutableStateOf(false)
    private var request: Job? = null
    /** The start that waits until the page shows the song. */
    private var after: Job? = null
    internal var starting by mutableStateOf(false)

    /** False when nothing was started, for example because another start is still under way. */
    internal fun play(destination: String, keep: Boolean = false, second: Long = 0): Boolean {
        val session = client ?: return false
        val expected = owner ?: return false
        if (!destination.startsWith("/watch?") || request?.isActive == true) return false
        if (unclear(destination)) { contradicted(); return false }
        val id = android.net.Uri.parse(destination).sole("v") ?: return false
        if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return false
        transport?.otherChosen()
        // Another song is no reason to forget the timer.
        stopPlayer(keep, timer = true)
        wish = Spot(expected, id, destination)
        unreached = null
        wandered = false
        starting = true
        // Pause works from this moment on, also outside the app. It cancels the request below.
        transport?.pauseOnly()
        // From here on it counts how long the song takes.
        transport?.begin(id)
        val since = transport?.mark
        fun wanted() = foreground && !visiting && owner == expected && since != null && transport?.goesOn(since) == true
        // A start that was cancelled may still be on its way out.
        val before = request
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var opened = false
            try {
                before?.join()
                stop?.join()
                transport?.calmed()
                if (!session.silence("main") && siteExposed && !siteMuteConfirmed) return@launch
                if (!playerReady) {
                    val cover = android.view.View(this@MainActivity)
                    cover.setBackgroundColor(palette.paper.toArgb())
                    session.mount("player", playerRoot, cover, palette.paper.toArgb(), SiteOptions(autoplay = true)) { problem = "Player unavailable. Try again."; stopPlayer() }
                    playerReady = true
                }
                if (!wanted() || session.accountScope("main") != expected || !wanted()) return@launch
                if (!session.place("player", PagePlace.PICTURE)) return@launch
                // The page can play as soon as it loads, so it loads mute.
                if (!hushPlayer(session)) {
                    transport?.say?.invoke("The player couldn’t be kept quiet, so nothing was started.", "") {}
                    return@launch
                }
                if (!wanted()) return@launch
                if (!session.replacePage("player", destination)) return@launch
                repeat(16) {
                    delay(500)
                    if (!wanted()) return@launch
                    if (session.accountScope("player") == expected && session.accountScope("main") == expected) {
                        if (!wanted()) return@launch
                        playing = true
                        problem = ""
                        guardPlayback()
                        bindPlayer(expected)
                        // The first row has this long. A slow one isn't a lost account.
                        withTimeoutOrNull(3200) { snapshotFlow { transport?.track }.first { it != null } }
                        if (!playing || !wanted()) return@launch
                        // The player stays open from here on and says what it waits for. The press goes on by itself until it ends,
                        // so another song can be chosen meanwhile.
                        opened = true
                        after?.cancel()
                        after = scope.launch { transport?.start(playerDocument, second) }
                        return@launch
                    }
                }
            } catch (_: ClientFailure) { playing = false }
            finally {
                // Only the latest start speaks for the player.
                if (request === coroutineContext[Job]) starting = false
                if (!opened && request === coroutineContext[Job]) {
                    stopPlayer()
                    if (isActive) problem = "Could not start playback. Try the site."
                }
            }
        }
        request = job
        // Cancelled before it could run, it has nothing to clean up but this.
        job.invokeOnCompletion { if (request === job) starting = false }
        job.start()
        return true
    }

    // A sleep timer that ended because the site or another app came first. The person hears of it when they are back.
    private var timerLost = false
    private fun dropTimer() {
        if (transport?.timed == true) timerLost = true
        transport?.setSleepTimer(0)
    }
    private fun tellTimer() {
        if (!timerLost) return
        timerLost = false
        stage?.messages?.show("Your sleep timer is off.", plain = true)
    }
    internal val timed get() = transport?.timed == true
    /** Set while something runs that already said what happens to the timer. */
    private var warned = false
    internal fun warned(go: () -> Unit) { val before = warned; warned = true; try { go() } finally { warned = before } }
    /** Asks before a page of the site takes the sleep timer away. Nothing here can stop the music there. */
    private fun aware(go: () -> Unit) {
        if (!timed || warned) return go()
        stage?.question = Question("Turn off the sleep timer?", "It can’t stop the music on YouTube Music’s own page, so it ends when the page opens.", "Open page") { warned(go) }
    }

    internal fun openPlayer() = aware {
        val session = client ?: return@aware
        val expected = owner ?: return@aware
        // The site's player shows what is there now. A song that is still on its way doesn't come after it.
        if (transport?.coming == true || transport?.stall != null) transport?.command("pause")
        fun open(restore: Boolean) {
            scope.launch {
                try {
                    fun current() = foreground && !visiting && playing && owner == expected && session === client
                    if (!current() || session.accountScope("main") != expected || !current() ||
                        session.accountScope("player") != expected || !current()) return@launch
                    if (if (AUDIBLE) mutedPlayer && (!restore || !restorePlayerSound(session)) else !hushPlayer(session)) {
                        problem = "Could not restore player sound. Try again."
                        return@launch
                    }
                    if (playing && foreground && !visiting && owner == expected && !session.showWebsite("player"))
                        problem = "Could not open the player. Try again."
                } catch (_: ClientFailure) { stopPlayer() }
            }
        }
        if (!mutedPlayer || !AUDIBLE) open(false)
        else stage?.question = Question("Turn the sound back on?", "The player is muted. Opening the original page restores its sound.", "Restore and open") { open(true) }
    }

    internal fun visit() = visitDestination(null)

    /**
     * Opens the visible site at one playlist, album or artist of this account, for a person to finish something there. Without a certain
     * account it opens nothing, because the site would show another page than the one that was named.
     */
    internal fun visitPlace(path: String) = aware {
        if (path.isEmpty() || path.startsWith("#")) return@aware visit()
        val who = owner ?: return@aware if (signedOut) visitDestination(path) else unsure()
        if (unclear(path)) return@aware contradicted()
        if (mutedSite && AUDIBLE) {
            stage?.question = Question("Restore website sound?", "Something on the site may still be playing.", "Restore and open", "Keep muted",
                refuse = { openSite(false, null, path, who) }) { openSite(true, null, path, who) }
        } else openSite(false, null, path, who)
    }

    private fun unsure() { stage?.messages?.show("Your account isn’t confirmed right now, so that page wasn’t opened. Try again in a moment.") }

    internal fun visitDestination(guestPath: String?) = aware {
        if (openingSite || !mounted || visiting || (guestPath != null && !signedOut)) return@aware
        if (guestPath != null && unclear(guestPath)) return@aware contradicted()
        if (mutedSite && AUDIBLE) {
            stage?.question = Question("Restore website sound?", "Something on the site may still be playing.", "Restore and open", "Keep muted",
                refuse = { openSite(false, guestPath) }) { openSite(true, guestPath) }
        } else openSite(false, guestPath)
    }

    private fun openSite(restore: Boolean, guestPath: String?, place: String = "", who: String? = null) {
        val session = client ?: return
        val expected = owner
        val source = document
        if (openingSite || !mounted || visiting || (guestPath != null && !signedOut)) return
        // The question before this can stay open for longer than the account does.
        if (place.isNotEmpty() && (who == null || who != expected)) return unsure()
        openingSite = true
        Kept.first = null
        val turn = visits
        val target = guestPath ?: place
        invalidateOwner()
        scope.launch {
            request?.cancelAndJoin()
            dropTimer()
            stopPlayer()
            stop?.join()
            if (!foreground || client !== session) return@launch
            if (restore) {
                if (!session.changeSiteMute(false)) {
                    problem = "Could not restore website sound. Try again."
                    checkOwner()
                    return@launch
                }
            }
            if (!foreground || client !== session) return@launch
            // Whatever happens next, this profile counts as used from here on.
            if (!expose()) {
                problem = "Could not save this step. Try again."
                checkOwner()
                return@launch
            }
            ensureActive()
            if (!foreground || client !== session) return@launch
            if (target.isNotEmpty()) {
                val from = path
                fun wanted() = turn == visits && mounted && foreground && client === session && !visiting
                val mine = try { if (guestPath != null) session.isGuest(source) else session.accountScope("main") == expected } catch (_: ClientFailure) { false }
                val opened = mine && session.stands(target, if (guestPath != null) null else expected, ::wanted)
                ensureActive()
                if (!opened || !wanted()) {
                    // The site may be on its way to that page. What the person sees here is read from its own page again.
                    if (mine && path == from) path = "#left"
                    if (client !== session || !mounted || !foreground || visiting || loading) return@launch
                    if (turn == visits) stage?.messages?.show("YouTube Music didn’t open that page. Try again.")
                    if (keeps(this@MainActivity.place.serial)) checkOwner() else reload(renew = false)
                    return@launch
                }
            }
            if (!AUDIBLE && !session.browserMute("main", true)) {
                note("site", "mute not confirmed")
                problem = "The website couldn’t be kept silent, so it stays closed."
                checkOwner()
                return@launch
            }
            siteExposed = true
            if (!runCatching { session.showWebsite("main") }.getOrDefault(false)) {
                ensureActive()
                checkOwner()
                status = "Could not open the site. Try again."
            }
        }.invokeOnCompletion {
            openingSite = false
        }
    }

    private fun resumeCatalog() {
        if (!returnToCatalog || !foreground || visiting || !mounted) return
        returnToCatalog = false
        // The person may have changed one of their own lists on the site.
        reload(renew = place.path.startsWith("/library") || place.path.startsWith("/playlist") || place.path.startsWith("/history"))
    }

    private fun recoverVisit() {
        val session = client ?: return
        if (!foreground || !visiting || soundDialog?.isShowing == true) return
        if (visibleSite == "player" && interruptedPlayer) {
            scope.launch {
                stop?.join()
                if (foreground && visibleSite == "player" && interruptedPlayer) {
                    // Return under fresh proof. Never unmute an interrupted website automatically.
                    if (!runCatching { session.showWebsite("player", false) }.getOrDefault(false) &&
                        foreground && visibleSite == "player") {
                        soundDialog = android.app.AlertDialog.Builder(this@MainActivity)
                            .setMessage("Playback interrupted. Close the player to check your account and sound.")
                            .setPositiveButton("Close player") { _, _ -> window.decorView.post { recoverVisit() } }
                            .setNegativeButton("Stay muted", null).show()
                    }
                }
            }
        } else if (visibleSite == "main" && mutedSite && AUDIBLE) {
            // Do not dismiss sign-in, drafts or other website interactions on interruption.
            soundDialog = android.app.AlertDialog.Builder(this)
                .setMessage("Playback interrupted. Restore website sound?")
                .setNegativeButton("Keep muted", null)
                .setPositiveButton("Restore sound") { _, _ ->
                    scope.launch {
                        if (!foreground || visibleSite != "main") return@launch
                        if (!session.changeSiteMute(false)) android.widget.Toast.makeText(this@MainActivity, "Sound could not be restored.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }.show()
        }
    }

    /**
     * Back counts on release, so it has to mean the same thing then as it did when the key went down. Nothing is handled here: the key always
     * goes on to the registered callbacks, only cancelled when the page changed in between.
     */
    @android.annotation.SuppressLint("RestrictedApi", "GestureBackNavigation")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) { Began.key(event, null); if (event.repeatCount == 0) stage?.keyDown(place.serial) }
            // Both are asked, because each of them forgets the press with its answer.
            else if (!Began.fits(null) or (stage?.keyUp(place.serial) == false))
                return super.dispatchKeyEvent(android.view.KeyEvent.changeFlags(event, event.flags or android.view.KeyEvent.FLAG_CANCELED))
        }
        return super.dispatchKeyEvent(event)
    }

    /** A gesture can begin on the page and end on a question that came up meanwhile. */
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        Began.touch(event, null, window.decorView)
        return super.dispatchTouchEvent(event)
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        if (!visiting) tellTimer()
        if (visiting) recoverVisit() else if (returnToCatalog) resumeCatalog() else checkOwner()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        fullScreen.front(true)
    }

    override fun onPause() {
        fullScreen.front(false)
        resumed = false
        transport?.leave(End.AWAY)
        super.onPause()
    }

    override fun onStop() {
        fullScreen.free()
        soundDialog?.dismiss()
        if (visibleSite == "player") {
            interruptedPlayer = true
            pausedOwner = lastOwner
        } else pausedOwner = if (playing && playerReady && !visiting && request?.isActive != true) owner ?: movingOwner else null
        val retain = pausedOwner != null && playerReady && (interruptedPlayer || !visiting)
        foreground = false
        // A question about removing something is not answered later.
        if (stage?.question?.danger == true) stage?.question = null
        catalogMemory = CatalogMemory()
        invalidateOwner()
        request?.cancel()
        dropTimer()
        // The site sells playing in the background, so the music pauses here. The song and its order wait for the return.
        stopPlayer(arranged = retain)
        restorePaused = retain
        interruptSite()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        speechOwner?.let { outState.putString("listening", it) }
        carried?.let { outState.putStringArray("spot", arrayOf(it.owner, it.id, it.path, "${it.second}", "${it.length}")) }
    }

    override fun onDestroy() {
        transport?.clear()
        soundDialog?.dismiss()
        unregisterReceiver(unplugged)
        scope.cancel()
        client?.close()
        super.onDestroy()
    }
}
