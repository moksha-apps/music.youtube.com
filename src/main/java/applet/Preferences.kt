package applet

// The display order must never determine which browser is opened. Resolve
// the saved index against the original slots before discarding stale entries.
internal class ProfileChoices(private val values: Map<String, *>) {
    private val handle = Regex("[0-9a-f]{32}")
    private fun validSet(key: String) = (values[key] as? Set<*>).orEmpty()
        .filterIsInstance<String>().filter(handle::matches).toSet()

    val classic = values["classic"] == true
    val deleting = validSet("deleting")
    private val stored = Records.entries(values["slots"] as? String)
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

/** What the stored records allow when the app opens. Only [OPEN] leads to a browser by itself. */
internal enum class Start { OPEN, FIRST, CHOOSE, UNREADABLE }

/**
 * Reads the profile records of this build and of earlier ones. It writes nothing.
 *
 * Only a profile that a sound record names as selected opens by itself. When that record is missing, when the profile still waits for
 * its sign-in, when part of the records is damaged or when an earlier build wrote them, the person chooses. Only a store with nothing
 * in it at all belongs to a new app.
 *
 * A removed profile is named only in [REMOVED]. It is in no other list, so it can't be selected, continued, opened or erased, and
 * no screen mentions it. Earlier builds kept three records of removals, and all of them end up there.
 *
 * A profile named by the order, the pending set or a sign-in must also be in the list or among the removed ones. Otherwise the list
 * lost it, and that name may be the last trace of an account. A name of another shape, or a sign-in with more or fewer parts than
 * any build has written, can't be told from such a trace either. Neither can an empty or a repeated place in the list, which no build
 * has written. Such records are damaged. The sound profiles beside them can still be chosen, at the places they had, and the damaged
 * ones stay stored exactly as they are: until they are read again, no record of any profile is written, converted or tidied. A damaged
 * removal that can only mean one profile keeps just that one away. When nobody can tell which profiles were removed, none is offered.
 */
internal object Records {
    const val SIGN_IN = "signin.2"
    const val REMOVED = "removed"
    private val earlier = listOf("deleting", "erase.2", "kept.2")
    private val single = setOf("selected", "pending", "order", "attempt", SIGN_IN, REMOVED) + earlier
    private val handle = Regex("[0-9a-f]{32}")
    /** The parts of a stored sign-in. Every build that kept one wrote four. */
    private const val PARTS = 4

    /** The places of a stored list, also the empty and the repeated ones. The selection counts all of them. An empty text has none. */
    fun entries(list: String?) = if (list.isNullOrEmpty()) emptyList() else list.split(',')

    /**
     * [changes] brings the records of an earlier build into today's form. It is stored together with the person's choice, never before
     * it. Null takes a name away. With [damaged] there are no changes, and nothing may be written either. [places] is the list as it
     * was numbered on screen, with the entries that can't be read.
     */
    class Found(val start: Start, val choices: ProfileChoices, val changes: Map<String, Any?> = emptyMap(), val damaged: Boolean = false,
                val places: List<String> = emptyList())

    fun read(stored: Map<String, *>): Found {
        val values = stored.filterValues { it != null }
        val list = values["slots"]
        val sets = (earlier + REMOVED).filter { it in values }.map { values[it] as? Set<*> }
        val unreadable = Found(Start.UNREADABLE, ProfileChoices(emptyMap<String, Any>()), damaged = true)
        val entries = entries(list as? String)
        // A removal that names nothing in particular could mean any profile in the list.
        val gone = sets.flatMap { it ?: return unreadable }.map { it to meant(it, entries) }
        if (gone.any { it.second == null }) return unreadable
        if (values.isEmpty()) return Found(Start.FIRST, ProfileChoices(emptyMap<String, Any>()))
        if (list == null) {
            val used = values.keys.any { it in single || it.startsWith("library.") || it.startsWith(Resume.PREFIX) || Ledger.holds(it) }
            return if (used) unreadable else Found(Start.CHOOSE, ProfileChoices(emptyMap<String, Any>()))
        }
        if (list !is String) return unreadable
        val removed = gone.mapNotNull { it.second }.toSet()
        val known = entries.filter(::handled).toSet() + removed
        val changes = HashMap<String, Any?>()
        var sign = values[SIGN_IN]
        if ("attempt" in values) {
            // Nobody wrote down whether the site was shown there, so it counts as shown.
            val old = (values["attempt"] as? String).orEmpty().split(',')
            if (sign == null && old.size == PARTS) sign = SignIn(old[0], old[1], old[2] == "new", true).stored()
            changes["attempt"] = null
            changes[SIGN_IN] = sign
        }
        val choices = ProfileChoices(values + mapOf("deleting" to removed, "attempt" to sign?.takeIf { signs(it, known) }))
        val damaged = !entries.all(::handled) || entries.distinct() != entries || gone.any { it.first != it.second } || !explained(values, known)
        if (damaged) return Found(if (choices.slots.isEmpty()) Start.UNREADABLE else Start.CHOOSE, choices, damaged = true,
            places = entries.filter { it !in removed })
        if (earlier.any { it in values }) {
            changes[REMOVED] = removed
            changes["slots"] = choices.slots.joinToString(",")
            changes["order"] = choices.order.joinToString(",")
            changes["pending"] = choices.pending
            changes["selected"] = choices.chosen
            earlier.forEach { changes[it] = null }
        }
        val ready = choices.chosen?.let(choices.slots::get)?.let { it !in choices.pending } == true
        return Found(if (ready && changes.isEmpty()) Start.OPEN else Start.CHOOSE, choices, changes)
    }

    /** Whether the other records have their own type and name only profiles that are [known]. A missing record names none. */
    private fun explained(values: Map<String, *>, known: Set<String>): Boolean {
        val order = values["order"] ?: ""
        val pending = values["pending"] ?: emptySet<String>()
        return order is String && order.split(',').all { it.isEmpty() || it in known } && pending is Set<*> && pending.all { it in known } &&
            listOf("attempt", SIGN_IN).all { signs(values[it] ?: "", known) }
    }

    /** A sign-in names the profile it is for and the one it was begun from, and then two words this app writes itself. An empty one names none. */
    private fun signs(text: Any, known: Set<String>): Boolean {
        val parts = (text as? String ?: return false).ifEmpty { return true }.split(',')
        return parts.size == PARTS && parts[0] in known && parts[1] in known && parts[2] in setOf("new", "old") && parts[3] in setOf("opened", "")
    }

    /** The entry that a removal means: a profile, also with other capitals or spaces around it, or the very damaged entry it repeats. */
    private fun meant(name: Any?, entries: List<String>): String? {
        val text = name as? String ?: return null
        return text.trim().lowercase().takeIf(::handled) ?: text.takeIf { it.isNotEmpty() && it in entries }
    }

    private fun handled(name: Any?) = name is String && handle.matches(name)
}

internal class LibraryChoices(value: Any?, allowed: Set<String>) {
    private val parts = (value as? String)?.split('|')?.takeIf { it.size == 3 && (it[0] == "/library" || it[0] in allowed) && it[1] in orders && it[2] in layouts }.orEmpty()
    /** False for a value that is there and that this app did not write like this. It says nothing about what the person chose. */
    val readable = value == null || parts.isNotEmpty()
    val collection = parts.getOrNull(0) ?: "/library"
    val order = parts.getOrNull(1) ?: "Site order"
    val grid = parts.getOrNull(2) == "grid"

    companion object {
        private val orders = setOf("Site order", "A to Z", "Z to A")
        private val layouts = setOf("grid", "list")
    }
}
