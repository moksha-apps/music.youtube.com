package applet

// Only the opaque page revision and source positions survive closing Up next.
// Never retain a title, browser button or command as part of a plan.
internal class QueuePlan private constructor(
    val revision: String,
    val page: Int,
    val order: List<Int>,
    /** Where the plan began. Songs before it have already played. */
    private val first: Int,
    /** Nothing follows this order, not even the site's next page. */
    val closed: Boolean,
    private val before: QueuePlan?
) {
    companion object {
        fun start(revision: String, page: Int, positions: List<Int>): QueuePlan? {
            if (revision.isBlank() || page < 0 || positions.isEmpty() ||
                positions.any { it < 0 || it / 25 != page } ||
                positions.zipWithNext().any { (a, b) -> a >= b }) return null
            return QueuePlan(revision, page, positions.toList(), positions.first(), false, null)
        }
    }

    val canUndo get() = before != null

    private fun with(result: List<Int>, last: Boolean = closed) =
        QueuePlan(revision, page, result, first, last, QueuePlan(revision, page, order, first, closed, null))

    /** Whether [current] belongs to this order or comes before it. After any other song, [next] could repeat what has played. */
    fun leads(current: Int) = current in order || current in 0 until first

    /** What follows [current]. A song outside the order leads into its start, so ask [leads] first. */
    fun next(current: Int): Int? = order.getOrNull(order.indexOf(current) + 1)

    fun move(source: Int, destination: Int): QueuePlan {
        val from = order.indexOf(source)
        if (from < 0 || destination !in order.indices || from == destination) return this
        return with(order.toMutableList().apply { add(destination, removeAt(from)) })
    }

    fun remove(source: Int) = if (source !in order) this else with(order - source)

    /** Mixes what follows [current]; everything up to it stays put. */
    fun shuffle(current: Int): QueuePlan {
        val at = order.indexOf(current) + 1
        val rest = order.drop(at)
        if (rest.size < 2) return this
        return with(order.take(at) + rest.shuffled())
    }

    /** Ends the queue with [current]. */
    fun end(current: Int) = with(order.take(order.indexOf(current) + 1), true)

    fun clear() = if (order.isEmpty()) this else with(emptyList(), true)

    fun undo() = before ?: this
}

internal class QueueRequest(val revision: String, val index: Int, val token: String) {
    fun confirmedBy(liveRevision: String, selected: Int) = liveRevision == revision && selected == index
}
