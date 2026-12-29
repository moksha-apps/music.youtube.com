@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package applet

import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.runtime.snapshotFlow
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

    suspend fun fill() {
        val made = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()
        val sizes = HashMap<Int, Int>()
        snapshotFlow { if (list.isScrollInProgress) null else list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: -1) to totalItemsCount } }.collectLatest { still ->
            val (last, count) = still ?: return@collectLatest
            if (last < 0) return@collectLatest
            delay(QUIET)
            val reach = last + 1..minOf(last + MOST, count - 1)
            made.keys.filter { it !in reach }.forEach { made.remove(it)?.cancel(); sizes.remove(it) }
            val view = list.layoutInfo.viewportSize.height
            var filled = 0
            for (index in reach) {
                if (filled >= view) break
                if (index !in made) {
                    made[index] = scope?.schedulePrefetch(index) { sizes[index] = mainAxisSize } ?: return@collectLatest
                    delay(PAUSE)
                }
                filled += sizes[index] ?: 0
            }
        }
    }

    private companion object {
        /** Longer than a page takes to slide in. */
        const val QUIET = 400L
        const val PAUSE = 50L
        const val MOST = 8
    }
}
