package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** The first screen of an account that has not signed in yet. */
@Composable internal fun Welcome(status: String, ready: Boolean, other: Boolean, signIn: () -> Unit, listen: (() -> Unit)?, accounts: () -> Unit, settings: () -> Unit) =
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box {
                Illustration(Art.Orbit, Modifier.fillMaxWidth().height(330.dp))
                Tool(Symbol.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(4.dp).background(Night.copy(.55f), androidx.compose.foundation.shape.CircleShape), Cream, press = settings)
            }
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 24.dp)) {
                Eyebrow("Moksha · music.youtube.com")
                val tint = accent
                BasicText(remember(tint) { buildAnnotatedString { append("Your library,\n"); withStyle(SpanStyle(tint)) { append("and a little more.") } } },
                    Modifier.padding(top = 10.dp, bottom = 12.dp).semantics { heading() },
                    TextStyle(ink, 32.sp, FontWeight.Bold, fontFamily = Display, letterSpacing = (-.02).em, lineHeight = 34.sp))
                Label("You sign in on music.youtube.com itself. Your password goes only to them, and the session stays on this phone.", size = 15, color = soft)
                if (status.isNotEmpty()) Label(status, Modifier.padding(top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, 13, muted)
            }
        }
        Divider()
        Column(Modifier.background(card).navigationBarsPadding().padding(start = Gutter, end = Gutter, top = 12.dp, bottom = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Action("Sign in with Google", Modifier.fillMaxWidth(), Tone.MAIN, ready, action = signIn)
            if (listen != null) Action("Listen without an account", Modifier.fillMaxWidth(), Tone.PLAIN, ready, action = listen)
            if (other) Action("Use another account", Modifier.fillMaxWidth(), Tone.PLAIN, action = accounts)
        }
    }

/** What keeps an account from opening. */
internal enum class Trouble { FAILED, SLOW, UNLOADED }

/** Stands in while the browser of an account opens, and says so when it doesn't. It never asks for a new sign-in. [empty] means that
 * nobody has signed in to this account yet. */
@Composable internal fun Opening(trouble: Trouble?, empty: Boolean, other: Boolean, retry: () -> Unit, accounts: () -> Unit, settings: () -> Unit) =
    Box(Modifier.fillMaxSize().background(paper).statusBarsPadding().navigationBarsPadding()) {
        if (trouble == null) Label("Opening your account", Modifier.align(Alignment.Center).semantics { liveRegion = LiveRegionMode.Polite }, color = muted)
        else Blank(when (trouble) {
            Trouble.FAILED -> "This account didn’t open"
            Trouble.SLOW -> "This account is slow to open"
            Trouble.UNLOADED -> "music.youtube.com didn’t load"
        }, when (trouble) {
            Trouble.FAILED -> if (empty) "Nothing was changed." else "Its sign-in is still on this phone. Nothing was changed."
            Trouble.SLOW -> "It is still opening, and it appears here as soon as it is ready. You can also start again."
            Trouble.UNLOADED -> "Check your connection, then try again."
        }, Art.Hills, Modifier.align(Alignment.Center).verticalScroll(rememberScrollState())) {
            Action("Try again", tone = Tone.MAIN, action = retry)
            if (other) Action("Use another account", action = accounts)
            Action("Moksha Settings", action = settings)
        }
    }
