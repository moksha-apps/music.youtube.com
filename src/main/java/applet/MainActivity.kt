package applet

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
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

private val Night = Palette(true, 0xff0d0d10, 0xff1c1b20, 0xff29282e, 0xfffaf9fc, 0xffb6b3be, 0xff39383e, 0xffff8797)
private object Empty : Codec<Unit> {
    override fun encode(value: Unit) = "{}"
    override fun decode(json: String) = Unit
}

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("browsers", MODE_PRIVATE) }
    private var slots by mutableStateOf(listOf<String>())
    private var selected by mutableIntStateOf(0)
    private var client: Session? = null
    private var status by mutableStateOf("Connecting…")
    private var mounted by mutableStateOf(false)
    private var foreground = false
    private var visiting = false
    private var proof: Job? = null
    private var accounts by mutableStateOf(false)
    private var path by mutableStateOf("/")
    private val history = ArrayDeque<String>()
    private var navigation: Job? = null
    private var owner by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        DebugControls.install(this)
        slots = prefs.getString("slots", "")!!.split(',').filter { it.matches(Regex("[0-9a-f]{32}")) }
        if (slots.isEmpty()) addSlot()
        selected = prefs.getInt("selected", 0).coerceIn(slots.indices)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    accounts -> accounts = false
                    history.isNotEmpty() && owner != null -> move(history.removeLast(), false)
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
        fun content() = ComposeView(this).apply { setContent { Themed(Night) { Dashboard() } } }
        val screen = content()
        root.addView(screen)
        fun failed() {
            if (isDestroyed || isFinishing) return
            invalidateOwner()
            mounted = false
            client?.close()
            client = null
            status = "Could not open this browser profile."
            root.removeAllViews()
            root.addView(content())
        }
        scope.launch {
            try {
                val session = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = slots[selected])
                client = session
                session.onSignal { event ->
                    when (event) {
                        is SessionSignal.Website -> {
                            visiting = event.visible
                            invalidateOwner()
                            if (!visiting) checkOwner()
                        }
                        is SessionSignal.Account -> if (!event.verified && event.context == "main") {
                            invalidateOwner()
                            if (!visiting && foreground) checkOwner()
                        }
                        else -> Unit
                    }
                }
                root.removeAllViews()
                session.mount("main", root, screen, Night.paper.toArgb()) { status = "Check your connection." }
                mounted = true
                checkOwner()
                session.failure.collect { if (it != null && client === session) failed() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed() }
        }
    }

    private fun addSlot() {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        slots = slots + bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("slots", slots.joinToString(",")).apply()
    }

    private fun switchTo(index: Int) {
        invalidateOwner()
        navigation?.cancel()
        request?.cancel()
        mounted = false
        client?.close()
        client = null
        prefs.edit().putInt("selected", index).apply()
        recreate()
    }

    private fun invalidateOwner() {
        proof?.cancel()
        owner = null
        status = "Open YouTube Music to sign in or choose a channel."
    }

    private fun checkOwner() {
        val session = client ?: return
        if (!mounted || visiting || !foreground) return
        proof?.cancel()
        proof = scope.launch {
            status = "Checking sign-in…"
            repeat(10) {
                val key = runCatching { session.accountScope("main") }.getOrNull()
                ensureActive()
                if (key != null) {
                    val flushed = runCatching { session.flushProfile() }.getOrDefault(false)
                    ensureActive()
                    owner = key
                    status = if (flushed) "Signed in" else "Signed in for this session"
                    return@launch
                }
                delay(650)
            }
            status = "Open YouTube Music to sign in or choose a channel."
        }
    }

    private fun move(destination: String, remember: Boolean = true) {
        if (!destination.startsWith("/") || destination.startsWith("//") || destination.contains('\\')) return
        val session = client ?: return
        if (remember && path != destination) history.addLast(path)
        path = destination
        navigation?.cancel()
        invalidateOwner()
        navigation = scope.launch {
            try {
                if (session.loadPath("main", destination)) {
                    delay(850)
                    checkOwner()
                } else status = "Couldn't open this page."
            } catch (error: ClientFailure) { status = "Could not load music." }
        }
    }

    private lateinit var playerRoot: FrameLayout
    private var playerReady = false
    private var playing by mutableStateOf(false)
    private var request: Job? = null

    private fun play(destination: String) {
        val session = client ?: return
        val expected = owner ?: return
        if (!destination.startsWith("/watch?") || request?.isActive == true) return
        request = scope.launch {
            try {
                if (!playerReady) {
                    val cover = android.view.View(this@MainActivity)
                    cover.setBackgroundColor(Night.paper.toArgb())
                    session.mount("player", playerRoot, cover, Night.paper.toArgb(), SiteOptions(autoplay = true)) {}
                    playerReady = true
                }
                if (!session.loadPath("player", destination)) return@launch
                repeat(16) {
                    delay(500)
                    if (!foreground || expected != owner) return@launch
                    if (session.accountScope("player") == expected && session.accountScope("main") == expected) {
                        if (session.showWebsite("player")) playing = true
                        return@launch
                    }
                }
            } catch (_: ClientFailure) { playing = false }
        }
    }

    private fun visit() {
        val session = client ?: return
        invalidateOwner()
        scope.launch {
            if (!runCatching { session.showWebsite("main") }.getOrDefault(false))
                status = "Could not open the site. Try again."
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        checkOwner()
    }

    override fun onStop() {
        foreground = false
        invalidateOwner()
        val session = client
        request?.cancel()
        if (session != null) scope.launch {
            if (playerReady) runCatching { session.control("player", "pause", Unit, Empty) { it == "true" } }
            runCatching { session.control("main", "pause", Unit, Empty) { it == "true" } }
        }
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        client?.close()
        super.onDestroy()
    }

    @Composable private fun Dashboard() {
        val current = client
        if (current != null && owner != null && !accounts) {
            key(owner) { Catalog(current, path, { move(it) }, { play(it) }, ::visit, { accounts = true }) }
            return
        }
        Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(28.dp))
            Label("YouTube Music", size = 32, weight = FontWeight.Bold)
            Group("Profile ${selected + 1}") {
                Label(status, Modifier.padding(16.dp), color = muted)
                Action(if (owner == null) "Open YouTube Music" else "Browse music", Modifier.fillMaxWidth(),
                    Tone.MAIN, mounted) { visit() }
            }
            if (owner != null) Action("Return to music") { accounts = false }
            Heading("Accounts")
            slots.indices.forEach { index ->
                Action("Profile ${index + 1}" + if (index == selected) "   •   Current" else "",
                    Modifier.fillMaxWidth(), enabled = index != selected) { switchTo(index) }
            }
            Action("Add account", Modifier.fillMaxWidth()) { addSlot(); switchTo(slots.lastIndex) }
            Label("Each profile keeps its own Google sign-in. Choose a YouTube channel from the site's account menu.",
                color = muted, size = 14)
            Action(if (mounted) "Check sign-in" else "Reconnect", tone = Tone.PLAIN) {
                if (mounted) checkOwner() else recreate()
            }
        }
    }
}
