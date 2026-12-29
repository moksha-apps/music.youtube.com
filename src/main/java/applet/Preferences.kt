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
    /** Profiles whose removal an earlier build left unfinished. They stay until the person decides again. */
    val kept = validSet(Records.KEPT).intersect(slots.toSet())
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

/**
 * How this build stores the two records that can lead to an erased profile. Earlier builds used other names and wrote them without
 * the checks of today, so what they stored never erases anything: a removal they left unfinished becomes an ordinary profile that
 * waits for a new decision, and a sign-in they began counts as one whose page was shown.
 */
internal object Records {
    const val ERASE = "erase.2"
    const val SIGN_IN = "signin.2"
    const val KEPT = "kept.2"
    private val handle = Regex("[0-9a-f]{32}")
    private fun set(value: Any?) = (value as? Set<*>).orEmpty().filterIsInstance<String>().filter(handle::matches).toSet()

    /** What to write so that nothing of an earlier build is left. Null takes a name away. Empty when there is nothing to change. */
    fun upgrade(values: Map<String, *>): Map<String, Any?> = buildMap {
        if ("deleting" in values) {
            val old = set(values["deleting"])
            // Added at the end, so the stored index of the selected profile stays right.
            val stored = (values["slots"] as? String).orEmpty().split(',').filter(String::isNotEmpty)
            put("slots", (stored + (old - stored.toSet())).joinToString(","))
            put(KEPT, set(values[KEPT]) + old)
            put(ERASE, set(values[ERASE]) - old)
            put("deleting", null)
        }
        if ("attempt" in values) {
            val old = (values["attempt"] as? String).orEmpty().split(',')
            if (values[SIGN_IN] == null && old.size >= 3) put(SIGN_IN, SignIn(old[0], old[1], old[2] == "new", true).stored())
            put("attempt", null)
        }
    }

    /** The choices as [ProfileChoices] reads them, from the records of this build alone. */
    fun choices(values: Map<String, *>) = ProfileChoices(values + mapOf("deleting" to values[ERASE], "attempt" to values[SIGN_IN]))
}

internal class LibraryChoices(value: Any?, allowed: Set<String>) {
    private val parts = (value as? String)?.split('|')?.takeIf { it.size == 3 }.orEmpty()
    val collection = parts.getOrNull(0)?.takeIf { it in allowed } ?: "/library"
    val order = parts.getOrNull(1)?.takeIf { it == "A to Z" || it == "Z to A" } ?: "Site order"
    val grid = parts.getOrNull(2) == "grid"
}
