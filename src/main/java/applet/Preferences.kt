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
    /** The profile that was really selected. Null when the record is missing, mistyped or names none of [slots], so that nothing is guessed. */
    val chosen = (values["selected"] as? Int)?.let(stored::getOrNull)?.takeIf { it in slots }?.let(slots::indexOf)
}

/** Signing in with [handle], begun while [from] was in use. [created] says the slot was made for it, [opened] that the site's page was shown in it. */
internal class SignIn(val handle: String, val from: String, val created: Boolean, val opened: Boolean = false) {
    fun stored() = "$handle,$from,${if (created) "new" else "old"},${if (opened) "opened" else ""}"
}

/** What the stored records allow when the app opens. Only [OPEN] and [FIRST] lead to a browser. */
internal enum class Start { OPEN, FIRST, CHOOSE, UNREADABLE }

/**
 * Reads the profile records of this build and of earlier ones.
 *
 * A removed profile is named only in [REMOVED]. It is in no other list, so it can't be selected, continued, opened or erased, and
 * no screen mentions it. Earlier builds kept three records of removals, and all of them end up there.
 *
 * A profile named by the order, the pending set or a sign-in must also be in the list or among the removed ones. Otherwise the list
 * lost it, and that name may be the last trace of an account. A name of another shape, or a sign-in with more or fewer parts than
 * any build has written, can't be told from such a trace either. Then nothing is opened and nothing is written.
 */
internal object Records {
    const val SIGN_IN = "signin.2"
    const val REMOVED = "removed"
    private val earlier = listOf("deleting", "erase.2", "kept.2")
    private val single = setOf("selected", "pending", "order", "attempt", SIGN_IN, REMOVED) + earlier
    private val handle = Regex("[0-9a-f]{32}")
    /** The parts of a stored sign-in. Every build that kept one wrote four. */
    private const val PARTS = 4

    /** [changes] has to be stored before anything of [choices] is used. Null takes a name away. */
    class Found(val start: Start, val choices: ProfileChoices, val changes: Map<String, Any?> = emptyMap())

    fun read(stored: Map<String, *>): Found {
        val values = stored.filterValues { it != null }
        val list = values["slots"]
        val sets = (earlier + REMOVED).filter { it in values }.map { values[it] as? Set<*> }
        val unreadable = Found(Start.UNREADABLE, ProfileChoices(emptyMap<String, Any>()))
        // Without this record nobody can tell which profiles were removed.
        if (sets.any { it == null || !it.all(::handled) }) return unreadable
        if (list == null) {
            val used = values.keys.any { it in single || it.startsWith("library.") || it.startsWith(Resume.PREFIX) || Ledger.holds(it) }
            return if (used) unreadable else Found(Start.FIRST, ProfileChoices(emptyMap<String, Any>()))
        }
        val entries = (list as? String ?: return unreadable).split(',').filter(String::isNotEmpty)
        if (!entries.all(::handled)) return unreadable

        val removed = sets.flatMap { it.orEmpty() }.filterIsInstance<String>().toSet()
        if (!explained(values, entries, removed)) return unreadable
        val changes = HashMap<String, Any?>()
        var sign = values[SIGN_IN] as? String
        if ("attempt" in values) {
            // Nobody wrote down whether the site was shown there, so it counts as shown.
            val old = (values["attempt"] as? String).orEmpty().split(',')
            if (sign == null && old.size == PARTS) sign = SignIn(old[0], old[1], old[2] == "new", true).stored()
            changes["attempt"] = null
            changes[SIGN_IN] = sign
        }
        val choices = ProfileChoices(values + mapOf("deleting" to removed, "attempt" to sign))
        if (earlier.any { it in values }) {
            changes[REMOVED] = removed
            changes["slots"] = choices.slots.joinToString(",")
            changes["order"] = choices.order.joinToString(",")
            changes["pending"] = choices.pending
            changes["selected"] = choices.chosen
            earlier.forEach { changes[it] = null }
        }
        return Found(when {
            choices.slots.isEmpty() -> Start.FIRST
            choices.chosen == null -> Start.CHOOSE
            else -> Start.OPEN
        }, choices, changes)
    }

    /** Whether the other records have their own type and name only profiles that [entries] or [removed] know. A missing record names none. */
    private fun explained(values: Map<String, *>, entries: List<String>, removed: Set<String>): Boolean {
        val names = ArrayList<String>()
        for (key in listOf("order", "attempt", SIGN_IN)) {
            val text = (values[key] ?: continue) as? String ?: return false
            if (text.isEmpty()) continue
            val parts = text.split(',')
            if (key == "order") names += parts.filter(String::isNotEmpty)
            // A sign-in names the profile it is for and the one it was begun from, and then two words this app writes itself.
            else if (parts.size != PARTS || parts[2] !in setOf("new", "old") || parts[3] !in setOf("opened", "")) return false
            else names += parts.take(2)
        }
        val pending = values["pending"]
        if (pending != null) (pending as? Set<*> ?: return false).forEach { names += it as? String ?: return false }
        return names.all { it in entries || it in removed }
    }

    private fun handled(name: Any?) = name is String && handle.matches(name)
}

internal class LibraryChoices(value: Any?, allowed: Set<String>) {
    private val parts = (value as? String)?.split('|')?.takeIf { it.size == 3 }.orEmpty()
    val collection = parts.getOrNull(0)?.takeIf { it in allowed } ?: "/library"
    val order = parts.getOrNull(1)?.takeIf { it == "A to Z" || it == "Z to A" } ?: "Site order"
    val grid = parts.getOrNull(2) == "grid"
}
