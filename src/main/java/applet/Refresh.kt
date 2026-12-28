package applet

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

@Composable
internal fun rememberPullRefresh(path: String, refresh: () -> Unit): Modifier {
    val threshold = with(LocalDensity.current) { 84.dp.toPx() }
    val reload by rememberUpdatedState(refresh)
    var distance by remember(path) { mutableFloatStateOf(0f) }
    val connection = remember(path, threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || distance <= 0 || available.y >= 0) return Offset.Zero
                val consumed = available.y.coerceAtLeast(-distance)
                distance += consumed
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                distance = (distance + available.y).coerceAtMost(threshold * 1.5f)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val armed = distance >= threshold
                distance = 0f
                if (armed) reload()
                return Velocity.Zero
            }
        }
    }
    val state by remember(path, threshold) {
        derivedStateOf { when {
            distance >= threshold -> "Release to refresh"
            distance > threshold / 4 -> "Pull to refresh"
            else -> ""
        } }
    }
    if (state.isNotEmpty()) Label(state, Modifier.fillMaxWidth().padding(Gutter), color = accent)
    return Modifier.nestedScroll(connection)
}
