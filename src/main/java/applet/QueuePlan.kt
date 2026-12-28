package applet

// Only the opaque page revision and source positions survive closing Up next.
// Never retain a title, browser button or command as part of a plan.
internal class QueuePlan private constructor(
    val revision: String,
    val page: Int,
    val order: List<Int>,
    private val previous: List<Int>?,
    val notice: String
) {
    companion object {
        fun start(revision: String, page: Int, positions: List<Int>): QueuePlan? {
            if (revision.isBlank() || page < 0 || positions.isEmpty() ||
                positions.any { it < 0 || it / 25 != page } ||
                positions.zipWithNext().any { (a, b) -> a >= b }) return null
            return QueuePlan(revision, page, positions.toList(), null, "")
        }
    }

    val canUndo get() = previous != null

    fun next(current: Int): Int? = order.getOrNull(order.indexOf(current) + 1)

    fun move(source: Int, destination: Int): QueuePlan {
        val from = order.indexOf(source)
        if (from < 0 || destination !in order.indices || from == destination) return this
        val result = order.toMutableList().apply { add(destination, removeAt(from)) }
        return QueuePlan(revision, page, result, order,
            "Moved item ${source + 1} to position ${destination + 1}.")
    }

    fun remove(source: Int): QueuePlan {
        if (source !in order) return this
        return QueuePlan(revision, page, order - source, order, "Removed item ${source + 1} from this plan.")
    }

    /** Mixes what follows [current]; everything up to it stays put. */
    fun shuffle(current: Int): QueuePlan {
        val at = order.indexOf(current) + 1
        val rest = order.drop(at)
        if (rest.size < 2) return this
        return QueuePlan(revision, page, order.take(at) + rest.shuffled(), order, "Shuffled what’s next.")
    }

    fun clear() = if (order.isEmpty()) this else QueuePlan(revision, page, emptyList(), order, "Plan cleared.")

    fun undo() = if (previous == null) this else QueuePlan(revision, page, previous, null, "Plan restored.")
}

internal class QueueRequest(val revision: String, val index: Int, val token: String) {
    fun confirmedBy(liveRevision: String, selected: Int) = liveRevision == revision && selected == index
}
