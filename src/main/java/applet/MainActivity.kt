package applet

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.*
import computer.nirvana.moksha.runtime.*
import computer.nirvana.moksha.sdk.*
import java.security.SecureRandom
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query

private object Empty : Codec<Unit> {
    override fun encode(value: Unit) = "{}"
    override fun decode(json: String) = Unit
}

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("browsers", MODE_PRIVATE) }
    private var classic by mutableStateOf(false)
    private val palette get() = if (classic) Classic else Moksha
    private fun applyAppearance() {
        val style = if (classic) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(style, style)
    }

    private var slots by mutableStateOf(listOf<String>())
    private var displayOrder by mutableStateOf(emptyList<String>())
    private var selected by mutableIntStateOf(0)
    private var client: Session? = null
    private var status by mutableStateOf("Connecting…")
    private var mounted by mutableStateOf(false)
    private var foreground = false
    private var visibleSite: String? = null
    private val visiting get() = visibleSite != null
    private var interruptedPlayer = false
    private var returnToCatalog = false
    private var soundDialog: android.app.AlertDialog? = null
    private var siteExposed = false
    private var verifyPlayerReturn = false
    private var proof: Job? = null
    private var checking by mutableStateOf(false)
    private var pending by mutableStateOf(setOf<String>())
    private var confirmingRemoval by mutableStateOf(false)
    private var changingProfile by mutableStateOf(false)
    private var deleting by mutableStateOf(setOf<String>())
    private var signedOut by mutableStateOf(false)
    private var guestBrowse by mutableStateOf(false)
    private var openingSite by mutableStateOf(false)
    private var accounts by mutableStateOf(false)
    private var path by mutableStateOf("/")
    private val history = ArrayDeque<String>()
    private var navigation: Job? = null
    private var owner by mutableStateOf<String?>(null)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val choices = ProfileChoices(prefs.all)
        classic = choices.classic
        applyAppearance()
        DebugControls.install(this)
        val noisy = android.content.IntentFilter("android.media.AUDIO_BECOMING_NOISY")
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, noisy)
        slots = choices.slots
        deleting = choices.deleting
        pending = choices.pending
        displayOrder = choices.order
        if (slots.isEmpty()) addSlot()
        selected = choices.selected
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    guestBrowse -> guestBrowse = false
                    confirmingRemoval -> confirmingRemoval = false
                    accounts -> accounts = false
                    history.isNotEmpty() && (owner != null || loading || checking || pageFailed) -> move(history.removeLast(), false)
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
                }
            }
        })
        val root = FrameLayout(this)
        playerRoot = FrameLayout(this)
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
            status = "Could not open this browser profile."
            root.removeAllViews()
            root.addView(content())
        }
        scope.launch {
            try {
                for (handle in deleting) {
                    if (runCatching { Session.removeProfile(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, handle) }.getOrDefault(false)) {
                        deleting = deleting - handle
                        prefs.edit().putStringSet("deleting", deleting).apply()
                    }
                    ensureActive()
                }
                val session = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = slots[selected])
                client = session
                transport = Transport(this@MainActivity, session, scope, ::stopPlayer,
                    { if (starting) request?.cancel() }, { restorePlayerSound(session) }) { owner }
                session.onSignal { event ->
                    when (event) {
                        is SessionSignal.Website -> {
                            visibleSite = event.context.takeIf { event.visible }
                            soundDialog?.dismiss()
                            if (!event.visible && event.context == "player") interruptedPlayer = false
                            if (visiting && event.context == "main") siteExposed = true
                            if (visiting) {
                                playerUi.close()
                                catalogMemory = CatalogMemory()
                            }
                            if (event.context == "player") {
                                if (visiting) {
                                    transport?.setSleepTimer(0)
                                    verifyPlayerReturn = true
                                    playerRoot.bringToFront()
                                } else root.bringToFront()
                            }
                            invalidateOwner()
                            if (!visiting) {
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
                                recheck.trySend(Unit)
                            } else guardPlayback()
                            owner?.let { bindPlayer(it) }
                        } else if (!event.verified && event.context == "main") {
                            val expected = owner ?: movingOwner
                            if (expected != null && playing && !starting && playerReady && foreground && !visiting)
                                monitorPlayer(session, expected)
                            invalidateOwner(browsing = browseGuard?.isActive == true)
                            if (!visiting && foreground && !loading && !openingSite) checkOwner()
                        }
                        else -> Unit
                    }
                }
                root.removeAllViews()
                session.mount("main", root, screen, palette.paper.toArgb()) { status = "Check your connection." }
                window.setBackgroundDrawable(null)
                mounted = true
                checkOwner()
                session.failure.collect { if (it != null && client === session) failed() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed() }
        }
    }

    private var binding: Job? = null
    private var document by mutableStateOf("")
    private var playerDocument = ""
    private var loading by mutableStateOf(false)
    private var pageFailed by mutableStateOf(false)
    private var problem by mutableStateOf("")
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

    private suspend fun Session.replacePage(context: String, target: String): Boolean {
        val before = withTimeoutOrNull(6000) {
            var key = documentKey(context)
            while (key == null) { delay(200); key = documentKey(context) }
            key
        } ?: return false
        if (!loadPath(context, target)) return false
        return withTimeoutOrNull(15000) {
            var key = documentKey(context, before)
            while (key == null) { delay(250); key = documentKey(context, before) }
            if (context == "main") document = key else playerDocument = key
            true
        } == true
    }

    private suspend fun Session.silence(context: String): Boolean = withTimeoutOrNull(2200) {
        while (isActive) {
            try {
                if (control(context, "pause", Unit, Empty) { it == "true" }) return@withTimeoutOrNull true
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
    private val playerUi = PlayerUi()

    private suspend fun Session.browserMute(context: String, muted: Boolean): Boolean =
        try { setAudioMuted(context, muted) } catch (_: ClientFailure) { false }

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

    private suspend fun restorePlayerSound(session: Session): Boolean {
        if (!foreground || visiting || client !== session) return false
        if (!mutedPlayer) return true
        if (!session.browserMute("player", false)) return false
        mutedPlayer = false
        return foreground && !visiting && client === session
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

    private fun stopPlayer() {
        transport?.setSleepTimer(0)
        playerUi.close()
        endBrowseGuard()
        restorePaused = false
        proofDeadline?.cancel()
        proofDeadline = null
        binding?.cancel()
        transport?.clear()
        playing = false
        val session = client ?: return
        if (!playerReady || stop?.isActive == true) return
        stop = scope.launch {
            try {
                mutedPlayer = true
                session.browserMute("player", true)
                val paused = session.silence("player")
                session.place("player", PagePlace.COVERED)
                if (!paused) {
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
                    // play() owns the initial row deadline and ad handoff.
                    proofDeadline = if (starting) null else scope.launch {
                        delay(3500)
                        problem = "Player status unavailable. Try the website."
                        stopPlayer()
                    }
                    transport?.observe(expected) {
                        proofDeadline?.cancel()
                        proofDeadline = null
                        if (transport?.track?.playing == true && problem.startsWith("Waiting for the player.")) problem = ""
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

    private fun addSlot() {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        slots = slots + bytes.joinToString("") { "%02x".format(it) }
        displayOrder = displayOrder + slots.last()
        pending = pending + slots.last()
        prefs.edit().putString("slots", slots.joinToString(",")).putInt("selected", selected)
            .putStringSet("pending", pending).apply()
    }

    private fun forgetCurrent() {
        val handle = slots[selected]
        val remaining = slots - handle
        val blocked = deleting + handle
        val waiting = pending - handle
        confirmingRemoval = false
        request?.cancel()
        changingProfile = true
        stopPlayer()
        invalidateOwner()
        mounted = false
        scope.launch {
            request?.join()
            stop?.join()
            val saved = withContext(Dispatchers.IO) {
                val library = prefs.all.filterKeys { it.startsWith("library.$handle.") }
                val edit = prefs.edit()
                library.keys.forEach { edit.remove(it) }
                val ok = edit.putString("order", (displayOrder - handle).joinToString(","))
                    .putStringSet("deleting", blocked).putStringSet("pending", waiting)
                    .putString("slots", remaining.joinToString(",")).putInt("selected", 0).commit()
                // A failed commit can still change the in-memory preferences.
                // Do not let a later Reconnect start an unsaved deletion.
                if (!ok) {
                    val rollback = prefs.edit().putString("order", displayOrder.joinToString(","))
                        .putStringSet("deleting", deleting).putStringSet("pending", pending)
                        .putString("slots", slots.joinToString(",")).putInt("selected", selected)
                    library.forEach { (key, value) -> if (value is String) rollback.putString(key, value) }
                    rollback.apply()
                }
                ok
            }
            if (!saved) {
                changingProfile = false
                status = "Could not save the removal. Reconnect to check the profile."
                return@launch
            }
            client?.close()
            client = null
            recreate()
        }
    }

    private fun confirmSwitch(proceed: () -> Unit) {
        if (!playing && !starting) {
            proceed()
            return
        }
        soundDialog = android.app.AlertDialog.Builder(this)
            .setMessage("Switch profiles and stop playback?")
            .setNegativeButton("Keep listening", null)
            .setPositiveButton("Stop and switch") { _, _ -> if (mounted && foreground && !visiting) proceed() }
            .show()
    }

    private fun switchTo(index: Int) {
        invalidateOwner()
        navigation?.cancel()
        loading = false
        request?.cancel()
        changingProfile = true
        stopPlayer()
        mounted = false
        val previous = client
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
                return@launch
            }
            val saved = withContext(Dispatchers.IO) {
                val ok = prefs.edit().putString("slots", slots.joinToString(",")).putInt("selected", index).commit()
                if (!ok) prefs.edit().putInt("selected", selected).apply()
                ok
            }
            if (!saved) {
                changingProfile = false
                mounted = previous != null
                checkOwner()
                status = "Could not save this selection. Check device storage and retry."
                return@launch
            }
            previous?.close()
            client = null
            recreate()
        }
    }

    private fun invalidateOwner(browsing: Boolean = false) {
        if (!visiting) soundDialog?.dismiss()
        proof?.cancel()
        checking = false
        binding?.cancel()
        if (!browsing) endBrowseGuard()
        if (browseGuard?.isActive != true) guardPlayback()
        owner = null
        signedOut = false
        guestBrowse = false
        status = "Open YouTube Music to sign in or choose a channel."
    }

    private suspend fun Session.isGuest(key: String): Boolean = try {
        val args = org.json.JSONObject().put("document", key)
        control("main", "guest", args, Arguments) { it == "true" }
    } catch (_: ClientFailure) { false }

    private fun checkOwner(arrival: String? = null) {
        val session = client ?: return
        if (!mounted || visiting || !foreground || loading || returnToCatalog) return
        proof?.cancel()
        checking = true
        proof = scope.launch {
            status = "Checking sign-in…"
            repeat(10) { attempt ->
                if (attempt > 0 && slots[selected] in pending) {
                    status = "Still checking. You can open YouTube Music to finish signing in."
                }
                val arrived = arrival?.takeIf { attempt == 0 } ?: session.documentKey("main")
                if (arrived == null) {
                    delay(200)
                    return@repeat
                }
                val key = runCatching { session.accountScope("main") }.getOrNull()
                ensureActive()
                if (key == null && session.isGuest(arrived)) {
                    ensureActive()
                    if (!foreground || visiting || client !== session) return@launch
                    stopPlayer()
                    pausedOwner = null
                    catalogMemory = CatalogMemory()
                    history.clear()
                    speechResult = null
                    speechOwner = null
                    owner = null
                    lastOwner = null
                    path = "/"
                    verifyPlayerReturn = false
                    document = arrived
                    checking = false
                    signedOut = true
                    status = if (slots[selected] in pending) "Sign in for your library or listen on the website."
                        else "Your session ended. Sign in again to open your library."
                    return@launch
                }
                if (key != null) {
                    signedOut = false
                    guestBrowse = false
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
                        lastOwner = null
                        reloadHome()
                        return@launch
                    }
                    val needsFlush = lastOwner == null || slots[selected] in pending
                    lastOwner = key
                    ensureActive()
                    document = arrived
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
                        }
                    }
                    restorePaused = false
                    pausedOwner = null
                    checking = false
                    pageFailed = false
                    endBrowseGuard()
                    catalogMemory.restoreLibrary(prefs, slots[selected], key)
                    owner = key
                    presentSpeech()
                    if (playing && playerReady) {
                        guardPlayback()
                        bindPlayer(key)
                    }
                    val flushed = !needsFlush || try {
                        withTimeoutOrNull(2000) { session.flushProfile() } == true
                    } catch (_: ClientFailure) { false }
                    ensureActive()
                    if (flushed && slots[selected] in pending) {
                        pending = pending - slots[selected]
                        prefs.edit().putStringSet("pending", pending).apply()
                    }
                    status = if (flushed) "Signed in" else "Signed in for this session"
                    return@launch
                }
                // A freshly created document can still be finishing its first owner digest.
                delay(if (attempt == 0) 200 else 650)
            }
            if (verifyPlayerReturn) {
                reloadHome()
                problem = "Playback stopped because the player account could not be verified."
                return@launch
            }
            stopPlayer()
            checking = false
            status = if (slots[selected] in pending) "Open YouTube Music to sign in or choose a channel."
                else "Could not verify this profile. Reload Home or check the account on YouTube Music."
        }
    }

    private fun reloadHome() {
        history.clear()
        verifyPlayerReturn = false
        accounts = false
        stopPlayer()
        move("/", false)
    }

    private var moodSelected = false

    private fun chooseMood(token: String, title: String) {
        val session = client ?: return
        val expected = owner ?: return
        val source = document
        if ((path != "/moods_and_genres" && path != "/") || navigation?.isActive == true) return
        navigation = scope.launch {
            try {
                if (session.accountScope("main") != expected || owner != expected || document != source) return@launch
                val args = org.json.JSONObject().put("token", token).put("title", title).put("document", source)
                val accepted = session.control("main", "mood", args, Arguments) { it == "true" }
                if (expected != lastOwner || !foreground || visiting) return@launch
                if (accepted) moodSelected = true
                if (accepted && history.lastOrNull() != path) history.addLast(path)
                problem = if (accepted) "" else "This category changed. Refresh the page and try again."
            } catch (_: ClientFailure) { problem = "Could not confirm the category. Check the website." }
        }
    }

    private fun move(destination: String, remember: Boolean = true) {
        if (!destination.startsWith("/") || destination.startsWith("//") || destination.contains('\\')) return
        val session = client ?: return
        returnToCatalog = false
        if (remember && path != destination && history.lastOrNull() != path) {
            if (history.size == 24) history.removeFirst()
            history.addLast(path)
        }
        problem = if (starting) "Playback start cancelled by navigation." else ""
        moodSelected = false
        path = destination
        request?.cancel()
        navigation?.cancel()
        val expected = owner
        if (playing && playerReady && !starting && expected != null && foreground && !visiting) {
            monitorPlayer(session, expected)
        }
        invalidateOwner(browsing = true)
        pageFailed = false
        loading = true
        navigation = scope.launch {
            try {
                if (!session.replacePage("main", destination)) {
                    stopPlayer()
                    pageFailed = true
                    status = "This page took too long to load. Reload Home or open the website."
                    return@launch
                }
                siteExposed = false
                loading = false
                checkOwner(document)
            } catch (_: ClientFailure) { stopPlayer(); status = "Could not load music." }
            finally { if (isActive) loading = false }
        }
    }

    private lateinit var playerRoot: FrameLayout
    private var transport: Transport? = null
    private var lastOwner: String? = null
    private var catalogMemory by mutableStateOf(CatalogMemory())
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
        catalogMemory.voiceNotice = ""
        try {
            voice.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        } catch (_: android.content.ActivityNotFoundException) {
            speechOwner = null
            catalogMemory.voiceNotice = "Voice input is unavailable. Type your search instead."
        } catch (_: SecurityException) {
            speechOwner = null
            catalogMemory.voiceNotice = "Voice input is blocked. Type your search instead."
        }
    }

    private fun presentSpeech() {
        val result = speechResult ?: return
        val expected = speechOwner ?: return
        if (!foreground || owner == null || visiting) return
        speechOwner = null
        speechResult = null
        if (owner != expected) return
        catalogMemory.searching = true
        if (result.isNotEmpty()) catalogMemory.phrase = result
        else catalogMemory.voiceNotice = "No speech received. Try again or type a search."
    }
    private var playerReady = false
    private var playing by mutableStateOf(false)
    private var request: Job? = null
    private var starting by mutableStateOf(false)

    private fun play(destination: String) {
        val session = client ?: return
        val expected = owner ?: return
        if (!destination.startsWith("/watch?") || request?.isActive == true) return
        val id = android.net.Uri.parse(destination).getQueryParameter("v") ?: return
        if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        stopPlayer()
        starting = true
        request = scope.launch {
            var opened = false
            try {
                stop?.join()
                if (!session.silence("main") && siteExposed && !siteMuteConfirmed) return@launch
                if (!playerReady) {
                    val cover = android.view.View(this@MainActivity)
                    cover.setBackgroundColor(palette.paper.toArgb())
                    session.mount("player", playerRoot, cover, palette.paper.toArgb(), SiteOptions(autoplay = true)) { problem = "Player unavailable. Try again."; stopPlayer() }
                    playerReady = true
                }
                if (!foreground || owner != expected || session.accountScope("main") != expected) return@launch
                if (!foreground || visiting || owner != expected) return@launch
                if (!session.place("player", PagePlace.PICTURE)) return@launch
                if (!session.replacePage("player", destination)) return@launch
                repeat(16) {
                    delay(500)
                    if (!foreground || expected != owner) return@launch
                    if (session.accountScope("player") == expected && session.accountScope("main") == expected) {
                        if (!foreground || visiting || owner != expected) return@launch
                        if (!restorePlayerSound(session) || owner != expected) return@launch
                        playing = true
                        problem = ""
                        guardPlayback()
                        bindPlayer(expected)
                        val ready = withTimeoutOrNull(3200) {
                            snapshotFlow { transport?.track }.first {
                                it?.ad == true || it?.id == id && (it.duration > 0 || it.failed)
                            }
                        }
                        if (!foreground || visiting || !playing || owner != expected) return@launch
                        if (ready?.failed == true) {
                            opened = true
                            return@launch
                        }
                        if (ready != null && !ready.ad && !ready.playing) {
                            val args = org.json.JSONObject().put("id", id).put("document", playerDocument)
                            withTimeoutOrNull(2500) {
                                session.control("player", "startItem", args, Arguments) { it == "true" }
                            }
                        }
                        val running = withTimeoutOrNull(1800) {
                            snapshotFlow { transport?.track }.first { it?.playing == true || it?.failed == true }
                        }
                        if (!foreground || visiting || !playing || owner != expected) return@launch
                        // A slow clock is not consent to leave the app. Keep the guarded
                        // player mounted and offer the website explicitly if interaction is needed.
                        opened = if (running?.ad == true || transport?.track?.ad == true)
                            session.showWebsite("player") else true
                        if (running == null) problem = "Waiting for the player. You can stop or open the website."
                        return@launch
                    }
                }
            } catch (_: ClientFailure) { playing = false }
            finally {
                starting = false
                if (!opened) {
                    stopPlayer()
                    if (isActive) problem = "Could not start playback. Try the site."
                }
            }
        }
    }

    private fun openPlayer(session: Session, expected: String) {
        fun open(restore: Boolean) {
            scope.launch {
                try {
                    fun current() = foreground && !visiting && playing && owner == expected && session === client
                    if (!current() || session.accountScope("main") != expected || !current() ||
                        session.accountScope("player") != expected || !current()) return@launch
                    if (mutedPlayer && (!restore || !restorePlayerSound(session))) {
                        problem = "Could not restore player sound. Try again."
                        return@launch
                    }
                    if (playing && foreground && !visiting && owner == expected && !session.showWebsite("player"))
                        problem = "Could not open the player. Try again."
                } catch (_: ClientFailure) { stopPlayer() }
            }
        }
        if (!mutedPlayer) open(false)
        else soundDialog = android.app.AlertDialog.Builder(this)
            .setMessage("Restore browser sound and open the player?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Restore and open") { _, _ -> open(true) }.show()
    }

    private var openingMenu by mutableStateOf(false)

    private fun accountMenu(settings: Boolean) {
        val session = client ?: return
        val expected = owner ?: return
        val source = document
        fun current() = accounts && mounted && foreground && !visiting && client === session &&
            owner == expected && source == document
        if (!current() || openingMenu) return
        openingMenu = true
        scope.launch {
            suspend fun open(section: String): Boolean {
                if (!current() || session.accountScope("main") != expected || !current()) return false
                val args = org.json.JSONObject().put("document", source).put("section", section)
                return session.control("main", "accountMenu", args, Arguments) { it == "true" }
            }
            try {
                // Leave channel choice, preference changes and every confirmation
                // to the site. If the menu is unavailable, show the original page.
                withTimeoutOrNull(1800) {
                    if (open("profile") && settings) {
                        delay(300)
                        open("settings")
                    }
                }
                if (current() && session.accountScope("main") == expected && current()) visit()
                else if (current()) checkOwner()
            } catch (_: ClientFailure) {
                if (current()) checkOwner()
            } finally {
                openingMenu = false
            }
        }
    }

    private fun visit() = visitDestination(null)

    private fun visitDestination(guestPath: String?) {
        if (openingSite || !mounted || visiting || (guestPath != null && !signedOut)) return
        if (mutedSite) {
            soundDialog = android.app.AlertDialog.Builder(this)
                .setMessage("Restore website sound? Media on the site may still be playing.")
                .setNegativeButton("Keep muted") { _, _ -> openSite(false, guestPath) }
                .setPositiveButton("Restore and open") { _, _ -> openSite(true, guestPath) }.show()
        } else openSite(false, guestPath)
    }

    private fun openSite(restore: Boolean, guestPath: String?) {
        val session = client ?: return
        val source = document
        if (openingSite || !mounted || visiting || (guestPath != null && !signedOut)) return
        openingSite = true
        invalidateOwner()
        scope.launch {
            request?.cancelAndJoin()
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
            if (guestPath != null) {
                val opened = try {
                    session.isGuest(source) && mounted && foreground && !visiting && client === session &&
                        session.loadPath("main", guestPath)
                } catch (_: ClientFailure) { false }
                ensureActive()
                if (!opened || !mounted || !foreground || client !== session || visiting) {
                    checkOwner()
                    return@launch
                }
            }
            siteExposed = true
            if (!runCatching { session.showWebsite("main") }.getOrDefault(false)) {
                ensureActive()
                checkOwner()
                status = "Could not open the site. Try again."
            }
        }.invokeOnCompletion { openingSite = false }
    }

    private fun resumeCatalog() {
        if (!returnToCatalog || !foreground || visiting || !mounted) return
        returnToCatalog = false
        val showDirectory = moodSelected && path == "/moods_and_genres"
        move(path, false)
        if (showDirectory) problem = "Back in Moods. Choose a category again."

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
        } else if (visibleSite == "main" && mutedSite) {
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

    override fun onStart() {
        super.onStart()
        foreground = true
        if (visiting) recoverVisit() else if (returnToCatalog) resumeCatalog() else checkOwner()
    }

    override fun onPause() {
        pausedOwner = if (playing && playerReady && !visiting && request?.isActive != true) owner ?: movingOwner else null
        super.onPause()
    }

    override fun onStop() {
        soundDialog?.dismiss()
        if (visibleSite == "player") {
            interruptedPlayer = true
            pausedOwner = lastOwner
        }
        val retain = pausedOwner != null && playerReady && (interruptedPlayer || !visiting)
        foreground = false
        catalogMemory = CatalogMemory()
        invalidateOwner()
        request?.cancel()
        stopPlayer()
        restorePaused = retain
        interruptSite()
        super.onStop()
    }

    override fun onDestroy() {
        transport?.clear()
        soundDialog?.dismiss()
        unregisterReceiver(unplugged)
        scope.cancel()
        client?.close()
        super.onDestroy()
    }

    @Composable private fun Header(size: Int) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("YouTube Music", Modifier.weight(1f), size, weight = FontWeight.Bold)
            Tool(Symbol.Settings, "Moksha Settings") { MokshaSettings.show(this@MainActivity) }
        }
    }

    @Composable private fun Dashboard() {
        val current = client
        val waiting = loading || (checking && owner == null && !accounts && slots[selected] !in pending)
        val available = !waiting && current != null && owner != null && !accounts
        if (waiting || available) {
            // Only the public tab bar survives a move. Rebuild the catalog under fresh proof.
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (waiting) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(horizontal = 16.dp)) { Header(22) }
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                Column(Modifier.fillMaxSize().padding(16.dp)) {
                                    Label(if (checking) "Checking your profile…" else "Loading music…",color=muted)
                                    if (checking && !loading && mounted && !playing && !starting &&
                                        !visiting && !returnToCatalog && !openingSite && !openingMenu) {
                                        Action("Sign in on YouTube Music", Modifier.fillMaxWidth(), action = ::visit)
                                    }
                                    PendingRows()
                                }
                            }
                            if (playing && playerUi.open) CheckingPlayer(playerUi) { transport?.command("pause") }
                            else if (playing) Action("Pause", Modifier.fillMaxWidth(), tone = Tone.MAIN) { transport?.command("pause") }
                        }
                    } else if (current != null) {
                        key(owner) {
                            val source = document
                            val expected = owner
                            Catalog(current, { proof ->
                                proof != null && expected == proof && owner == proof && document == source &&
                                    foreground && !visiting && !accounts && client === current
                            }, catalogMemory, path, document, problem, { move(it) }, ::chooseMood,
                                { play(it) }, ::visit, { accounts = true }, transport, playing, starting, playerUi,
                                { request?.cancel(); stopPlayer() }) {
                                val expected = owner ?: return@Catalog
                                openPlayer(current, expected)
                            }
                        }
                    }
                }
                if (available || (mounted && foreground && !visiting && lastOwner != null)) {
                    val searchOpen = available && catalogMemory.searching
                    MusicTabs(if (searchOpen) "search" else path) { target ->
                        if (target == "search") {
                            // The panel stays hidden until proof for this catalog returns.
                            catalogMemory.searching = true
                        } else {
                            catalogMemory.searching = false
                            val destination = if (target == "/library") catalogMemory.collection else target
                            if (destination != path) move(destination)
                        }
                    }
                }
            }
            return
        }
        if (guestBrowse && signedOut) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GuestBrowser(::visitDestination) { guestBrowse = false }
            }
            return
        }
        // A signed-out visitor with a single profile meets the full welcome; management keeps the plain view.
        if (owner == null && !confirmingRemoval && !changingProfile && displayOrder.size <= 1) {
            WelcomeScreen()
            return
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Header(28)
            Group("Profile ${selected + 1}") {
                Label(status, Modifier.padding(16.dp), color = muted)
                if (confirmingRemoval || changingProfile) return@Group
                if (owner == null) {
                    Action("Sign in on YouTube Music", Modifier.fillMaxWidth(), Tone.MAIN, mounted && !openingSite) { visit() }
                    if (signedOut) Action("Listen without an account", Modifier.fillMaxWidth(), Tone.PLAIN,
                        mounted && !openingSite) { guestBrowse = true }
                    if (openingSite) Label("Opening the website…", Modifier.padding(16.dp), color = muted)
                } else {
                    Action("Open YouTube Music", Modifier.fillMaxWidth(), Tone.MAIN, mounted && !openingMenu && !openingSite) { visit() }
                }
            }
            ManagementControls()
        }
    }

    // The signed-out hero: a full-bleed welcome wash, a reassuring word, and the two next steps
    // anchored in a cream footer. Every other control still scrolls below the headline.
    @Composable private fun WelcomeScreen() {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Box(Modifier.fillMaxWidth()) {
                        Banner(Modifier.height(330.dp))
                        Box(Modifier.align(Alignment.TopEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                            .padding(4.dp)) {
                            Tool(Symbol.Settings, "Moksha Settings") { MokshaSettings.show(this@MainActivity) }
                        }
                    }
                    Column(Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 20.dp)) {
                        Eyebrow("Moksha · music.youtube.com")
                        Spacer(Modifier.height(10.dp))
                        Label("Your library,", size = 32, weight = FontWeight.Bold)
                        Label("and a little more.", size = 32, color = accent, weight = FontWeight.Bold)
                        Spacer(Modifier.height(20.dp))
                        Label("You sign in on music.youtube.com itself. Your password goes only to them, and the session stays on this phone.",
                            color = muted)
                    }
                    Column(Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ManagementControls()
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(card)) {
                Divider()
                Column(Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (status.isNotEmpty()) Label(status, color = muted, size = 13)
                    Action("Sign in on YouTube Music", Modifier.fillMaxWidth(), Tone.MAIN, mounted && !openingSite) { visit() }
                    if (signedOut) Action("Listen without an account", Modifier.fillMaxWidth(), Tone.PLAIN,
                        mounted && !openingSite) { guestBrowse = true }
                    if (openingSite) Label("Opening the website…", color = muted, size = 13)
                }
            }
        }
    }

    // The management controls shared by the welcome scroll and the multi-profile view: appearance,
    // accounts, website settings and reconnect. Each emits straight into the calling column.
    @Composable private fun ManagementControls() {
        if (mounted && !openingSite && !confirmingRemoval && owner == null && slots[selected] !in pending)
            Action("Reload Home", Modifier.fillMaxWidth()) { reloadHome() }
        if (owner != null) Action("Return to music") { accounts = false }
        if (playing) Action("Stop playback", action = ::stopPlayer)
        Group("Appearance") {
            for (dark in listOf(false, true)) {
                val name = if (dark) "Classic dark" else "Moksha theme"
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = dark == classic, role = Role.RadioButton, onClick = {
                        classic = dark
                        prefs.edit().putBoolean("classic", dark).apply()
                        applyAppearance()
                    }).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f), weight = FontWeight.Medium)
                    if (dark == classic) Label("Selected", color = accent, size = 13)
                }
            }
        }
        val canEditProfiles = mounted && !confirmingRemoval && !openingMenu && !openingSite
        Heading("Accounts")
        displayOrder.forEachIndexed { position, handle ->
            val index = slots.indexOf(handle)
            val detail = if (handle in pending) " · Finish sign-in" else ""
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action("Profile ${index + 1}$detail" + if (index == selected) " · Current" else "",
                    Modifier.weight(1f), enabled = canEditProfiles && index != selected) {
                    confirmSwitch { switchTo(index) }
                }
                if (position > 0) Action("Move up", tone = Tone.PLAIN, enabled = canEditProfiles) {
                    displayOrder = displayOrder.toMutableList().apply { add(position - 1, removeAt(position)) }
                    prefs.edit().putString("order", displayOrder.joinToString(",")).apply()
                }
            }
        }
        Action("Add account", Modifier.fillMaxWidth(), enabled = canEditProfiles) {
            confirmSwitch { addSlot(); switchTo(slots.lastIndex) }
        }
        if (deleting.isNotEmpty()) Label("Local profile cleanup pending. It will retry on launch.", color = muted)
        if (confirmingRemoval) {
            Label("Remove Profile ${selected + 1} from this device? This erases its local sign-in and site data. Your Google account and online library stay intact.")
            Action("Cancel") { confirmingRemoval = false }
            Action("Remove local profile", enabled = mounted) { forgetCurrent() }
        } else Action("Remove this profile", tone = Tone.PLAIN, enabled = canEditProfiles) { confirmingRemoval = true }
        Label("Each profile keeps its own Google sign-in. Choose a YouTube channel from the site's account menu.",
            color = muted, size = 14)
        Group("YouTube Music settings") {
            Label("On the website, open your profile and choose Settings for playback quality, history, recommendations, downloads, language and location. Some changes also affect YouTube.", Modifier.padding(16.dp))
            if (playing) Label("Opening the website stops playback.", Modifier.padding(16.dp), color = accent)
            if (owner != null) {
                Action("Settings on website", Modifier.fillMaxWidth(), enabled = mounted && !openingMenu && !confirmingRemoval) { accountMenu(true) }
                Action("Channel and account menu on website", Modifier.fillMaxWidth(), Tone.PLAIN,
                    mounted && !openingMenu && !confirmingRemoval) { accountMenu(false) }
            } else Action("Open website", Modifier.fillMaxWidth(), Tone.PLAIN, mounted && !openingSite && !confirmingRemoval) { visit() }
        }
        DevicePreferences(this@MainActivity)
        if (changingProfile) Label("Updating profiles…", color = muted)
        else Action(if (!mounted) "Reconnect" else if (pageFailed) "Check page again" else "Check sign-in",
            tone = Tone.PLAIN, enabled = !openingMenu && !openingSite && !confirmingRemoval) {
            if (mounted) checkOwner() else recreate()
        }
    }
}
