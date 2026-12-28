package applet

// Keep time and titles out of the notification identity. A position tick
// updates the media session without reposting the same notification.
internal data class MediaButtons(val item: String, val status: String, val actions: List<String>)

internal fun Track.mediaButtons(): MediaButtons? {
    if (pauseOnly) return null
    val status = when {
        buffering -> "Buffering"
        playing -> "Playing"
        else -> "Paused"
    }
    val actions = buildList {
        if (episode && duration > 0 || "rewind" in controls) add("rewind")
        else if ("previous" in controls) add("previous")
        add(if (playing || buffering) "pause" else "play")
        if (episode && duration > 0 || "forward" in controls) add("forward")
        else if ("next" in controls) add("next")
    }
    return MediaButtons(id, status, actions)
}

internal fun Track.episodeJump(action: String): Long? {
    if (pauseOnly || !episode || duration <= 0) return null
    return when (action) {
        "rewind" -> (position - 15).coerceAtLeast(0)
        "forward" -> (position + 15).coerceAtMost(duration)
        else -> null
    }
}
