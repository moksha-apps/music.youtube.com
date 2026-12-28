package applet

// The display order must never determine which browser is opened. Resolve
// the saved index against the original slots before discarding stale entries.
internal class ProfileChoices(private val values: Map<String, *>) {
    private val handle = Regex("[0-9a-f]{32}")
    private fun validSet(key: String) = (values[key] as? Set<*>).orEmpty()
        .filterIsInstance<String>().filter(handle::matches).toSet()

    val classic = values["classic"] == true
    val deleting = validSet("deleting")
    private val stored = (values["slots"] as? String).orEmpty().split(',')
    val slots = stored.filter { handle.matches(it) && it !in deleting }.distinct()
    val pending = validSet("pending").intersect(slots.toSet())
    val order = ((values["order"] as? String).orEmpty().split(',').filter { it in slots } + slots).distinct()
    /** The unfinished sign-in, if one was under way. */
    val attempt = (values["attempt"] as? String).orEmpty().split(',').takeIf { it.size == 4 && it[0] in pending && it[1] in slots && it[0] != it[1] }
        ?.let { SignIn(it[0], it[1], it[2] == "new", it[3] == "opened") }
    val selected = stored.getOrNull(values["selected"] as? Int ?: 0)?.let(slots::indexOf)?.coerceAtLeast(0) ?: 0
}

/** Signing in with [handle], begun while [from] was in use. [created] says the slot was made for it, [opened] that the site's page was shown in it. */
internal class SignIn(val handle: String, val from: String, val created: Boolean, val opened: Boolean = false) {
    fun stored() = "$handle,$from,${if (created) "new" else "old"},${if (opened) "opened" else ""}"
}

internal class LibraryChoices(value: Any?, allowed: Set<String>) {
    private val parts = (value as? String)?.split('|')?.takeIf { it.size == 3 }.orEmpty()
    val collection = parts.getOrNull(0)?.takeIf { it in allowed } ?: "/library"
    val order = parts.getOrNull(1)?.takeIf { it == "A to Z" || it == "Z to A" } ?: "Site order"
    val grid = parts.getOrNull(2) == "grid"
}
