package applet

internal data class EpisodeEntry(val id: String, val state: String, val date: String)

// Row IDs distinguish repeated episodes. A missing progress label never
// implies unplayed. Dates are validated calendar days in ISO order.
internal class EpisodePage(private val entries: List<EpisodeEntry>) {
    val states = listOf("Unplayed", "In progress", "Played").filter { state -> entries.any { it.state == state } }
    val dated = entries.count { it.date.isNotEmpty() } >= 2

    fun orderedIds(state: String, newest: Boolean): List<String> {
        val matches = if (state.isEmpty()) entries else entries.filter { it.state == state }
        val ordered = if (newest) matches.sortedByDescending { it.date } else matches
        return ordered.map { it.id }
    }
}
