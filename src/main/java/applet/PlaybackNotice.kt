package applet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.UUID

// This notice never owns playback. The Activity retires it with the
// verified media session, including while rechecking either account.
internal class PlaybackNotice(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val channel = "playback"
    private val noticeId = 1
    private var shown: MediaButtons? = null
    private var receiver: BroadcastReceiver? = null
    private val pending = mutableListOf<PendingIntent>()

    init {
        // A process exit may have prevented the previous Activity's cleanup.
        runCatching { manager?.cancel(noticeId) }
    }

    private fun retireButtons() {
        receiver?.let { context.unregisterReceiver(it) }
        receiver = null
        pending.forEach { it.cancel() }
        pending.clear()
    }

    fun clear() {
        retireButtons()
        if (shown != null) runCatching { manager?.cancel(noticeId) }
        shown = null
    }

    fun show(session: MediaSession, buttons: MediaButtons, send: (String) -> Unit) {
        val notifications = manager ?: return
        if (shown == buttons) return
        try {
            retireButtons()
            if (shown == null) notifications.createNotificationChannel(
                NotificationChannel(channel, "Playback", NotificationManager.IMPORTANCE_LOW))
            val builder = Notification.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("YouTube Music")
                .setContentText(buttons.status)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_TRANSPORT)
            // Android 13 and later derive the buttons from PlaybackState.
            if (Build.VERSION.SDK_INT < 33) attachActions(builder, buttons, send)
            postMedia(notifications, builder, session)
            shown = buttons
        } catch (_: RuntimeException) {
            // A blocked channel must not take down the foreground controls.
            clear()
        }
    }

    // Only a MediaStyle notice tied to the current session is exempt.
    // https://developer.android.com/develop/ui/compose/notifications/notification-permission#media-sessions
    @android.annotation.SuppressLint("NotificationPermission", "MissingPermission")
    private fun postMedia(notifications: NotificationManager, builder: Notification.Builder, session: MediaSession) {
        val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
        if (pending.isNotEmpty()) style.setShowActionsInCompactView(*IntArray(pending.size) { it })
        notifications.notify(noticeId, builder.setStyle(style).build())
    }

    private fun attachActions(builder: Notification.Builder, buttons: MediaButtons, send: (String) -> Unit) {
        // Retire the whole set on a track or state change. A delayed Play
        // must not toggle the next item or restart a newly paused player.
        val name = context.packageName + ".playback." + UUID.randomUUID()
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (receiver !== this || shown != buttons || intent.action != name) return
                val action = intent.getStringExtra("action") ?: return
                if (action in buttons.actions) send(action)
            }
        }
        ContextCompat.registerReceiver(context, listener, IntentFilter(name), ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = listener
        buttons.actions.forEachIndexed { index, action ->
            val (icon, label) = when (action) {
                "previous" -> android.R.drawable.ic_media_previous to "Previous"
                "next" -> android.R.drawable.ic_media_next to "Next"
                "rewind" -> android.R.drawable.ic_media_rew to "Rewind"
                "forward" -> android.R.drawable.ic_media_ff to "Fast forward"
                "pause" -> android.R.drawable.ic_media_pause to "Pause"
                "play" -> android.R.drawable.ic_media_play to "Play"
                else -> return@forEachIndexed
            }
            val intent = Intent(name).setPackage(context.packageName).putExtra("action", action)
            val tap = PendingIntent.getBroadcast(context, index, intent, PendingIntent.FLAG_IMMUTABLE)
            pending.add(tap)
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, icon), label, tap).build())
        }
    }
}
