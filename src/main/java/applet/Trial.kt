package applet

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Whether the one song that was pressed and checked may be heard. While it is false that song plays for a moment in silence, and goes
 * through every step that sound would need. It decides nothing else: the rest follows [ALONE], and the website itself is always mute.
 */
internal const val AUDIBLE = false

/**
 * This version plays one song that a person pressed, and nothing after it. Next, Previous, the site's queue, headsets, the notification
 * and everything that would start by itself stay off. Pause always works.
 */
internal const val ALONE = true

/** How long a song may play once it is let out. */
internal const val TRY = 1_500L
/** How long the browser may take to say what became of its sound. After that the answer counts as lost. */
internal const val CUT = 250L
/** How long the page may take to pause, and Android to stop hearing it. */
internal const val LULL = 1_000L
/** The same for a page that may still load, while nothing can be heard. */
internal const val SETTLE = 2_200L
/** How long closing the player may take. */
internal const val SHUT = 1_000L
/** How long the page may take to answer a start. The site loads the song before it does. */
internal const val REPLY = 12_000L
/** How often everything is looked at while the song is out. */
internal const val LOOK = 100L

/** Said when something else is asked for while the player could still be heard. */
internal const val UNSURE = "The last song may still be playing. Press Stop first."

/** Why a song that was out, or on its way, ended. The [word] is all that the log says. */
enum class End(val word: String, val text: String = "") {
    STOP("stop pressed"),
    TIME("time over", if (AUDIBLE) "The song played for a moment. This version stops it after that." else "The song played for a moment without sound. This version keeps the sound off."),
    AWAY("app not in front"),
    WINDOW("window not in front", "Something came in front, so the song was stopped."),
    CALL("call", "A call came in, so the song was stopped."),
    PROOF("account not certain", "The account wasn’t certain, so the song was stopped."),
    OTHER("other song or place", "The song changed, so it was stopped."),
    ASKED("site asks", "YouTube Music asked if you’re still listening, so the song was stopped."),
    REPLY("no answer", "Playback couldn’t be confirmed, so it was stopped."),
    PAGE("page ended it", "The song didn’t play on, so it was stopped."),
    NOISE("another player heard", "Another sound started, so the song was stopped."),
    CONTROL("stop control not shown", "The song was stopped."),
    REPLACED("replaced or closed"),
}

/** Says which control met which state. Never a song, a page or a person. */
internal fun note(control: String, state: String) { Log.i("MusicTrial", "$control: $state") }

/** What Android itself knows about sound and calls. It reads and never changes the volume. */
internal open class Ears(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    /** True while a phone rings or somebody talks. */
    open val call get() = audio != null && audio.mode != AudioManager.MODE_NORMAL
    /** How many players make music right now, in any app. Android doesn't say whose they are. */
    open val players get() = audio?.activePlaybackConfigurations?.count { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == AudioAttributes.USAGE_UNKNOWN } ?: 0
}

/**
 * Stop, for as long as the song could be heard. It needs no account. It has a place of its own in the page, so it covers no other control,
 * and only its painted row takes touches. [found] gets that place once the whole row is on the screen. Only the row in [front] reports it.
 */
@Composable internal fun StopRow(front: Boolean, found: (Rect?) -> Unit, modifier: Modifier = Modifier, stop: () -> Unit) {
    var at by remember { mutableStateOf<Rect?>(null) }
    // Read here, not in the effect: a new place has to run the effect again.
    val spot = at
    SideEffect { if (front) found(spot) }
    DisposableEffect(Unit) { onDispose { found(null) } }
    Row(modifier.fillMaxWidth().onGloballyPositioned { row -> at = row.boundsInRoot().takeIf { it.height > 0f && it.height >= row.size.height - 1f } }
        .background(Night).pointerInput(Unit) { detectTapGestures { } }.heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Label(if (AUDIBLE) "Playing for a moment" else "Playing without sound", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, 14, Cream)
        Action("Stop", tone = Tone.GOLD, action = stop)
    }
}
