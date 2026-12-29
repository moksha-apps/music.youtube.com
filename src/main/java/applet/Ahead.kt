@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package applet

import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * A page's list that readies the next screen of rows while nothing moves. By itself a list starts on the next row only once the finger
 * moves, and a shelf of covers is too much for one frame. The rows are made one at a time, with time for a touch between them.
 */
internal class Ahead(private val plain: LazyListPrefetchStrategy = LazyListPrefetchStrategy()) : LazyListPrefetchStrategy by plain {
    val list = LazyListState(prefetchStrategy = this)
    private var scope: LazyListPrefetchScope? = null

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        scope = this
        with(plain) { onVisibleItemsUpdated(layoutInfo) }
    }

    /** Runs for as long as the page is on screen. It ends every row that is not finished as soon as something moves. */
    suspend fun fill() {
        val made = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()
        val sizes = HashMap<Int, Int>()
        fun end(index: Int) { made.remove(index)?.cancel(); sizes.remove(index) }
        try {
            snapshotFlow { if (list.isScrollInProgress) null else list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: -1) to totalItemsCount } }.collectLatest { still ->
                made.keys.filter { it !in sizes }.forEach(::end)
                val (last, count) = still ?: return@collectLatest
                if (last < 0) return@collectLatest
                delay(QUIET)
                val reach = last + 1..minOf(last + MOST, count - 1)
                made.keys.filter { it !in reach }.forEach(::end)
                val view = list.layoutInfo.viewportSize.height
                var filled = 0
                for (index in reach) {
                    if (filled >= view) break
                    // The next row starts only when this one is measured, so what is ready is known and never more than one screen.
                    val size = sizes[index] ?: CompletableDeferred<Int>().let { measured ->
                        made[index] = scope?.schedulePrefetch(index) { sizes[index] = mainAxisSize; measured.complete(mainAxisSize) } ?: return@collectLatest
                        measured.await().also { delay(PAUSE) }
                    }
                    filled += size
                }
            }
        } finally { made.keys.toList().forEach(::end) }
    }

    private companion object {
        /** Longer than a page takes to slide in. */
        const val QUIET = 400L
        const val PAUSE = 50L
        const val MOST = 8
    }
}

/** The row at the top of a list, by its key, and how far it was scrolled past the edge. */
internal data class ListSpot(val row: Any? = null, val down: Int = 0)

internal fun LazyListState.spot() = layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstVisibleItemIndex }?.let { ListSpot(it.key, firstVisibleItemScrollOffset) }

/** Knows where each row of a page's list is, also the rows that are not on the screen. A list itself tells only the visible ones. */
@Stable internal class Keys {
    var rows by mutableStateOf<(LazyListScope.() -> Unit)?>(null)
    fun find(row: Any): Int? = rows?.let { Order().apply(it).keys.indexOf(row) }?.takeIf { it >= 0 }

    private class Order : LazyListScope {
        val keys = ArrayList<Any?>()
        override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) { keys += key }
        override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
            repeat(count) { keys += key?.invoke(it) }
        }
        override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.(Int) -> Unit) { keys += key }
    }
}

internal val LocalKeys = staticCompositionLocalOf<Keys?> { null }

/** The list of a page. Back finds the row it was left at through [LocalKeys]. */
@Composable internal fun Rows(modifier: Modifier, list: LazyListState, padding: PaddingValues = PaddingValues(), content: LazyListScope.() -> Unit) {
    val keys = LocalKeys.current
    val shown by rememberUpdatedState(content)
    SideEffect { keys?.rows = content }
    DisposableEffect(keys) { onDispose { if (keys?.rows === shown) keys.rows = null } }
    LazyColumn(modifier, list, padding, content = content)
}
