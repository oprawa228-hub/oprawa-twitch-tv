package com.oprawa.twitchhome.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal fun nextPosterRow(images: List<String>, last: Int, columns: Int): List<String> {
    if (last !in images.indices || columns <= 0) return emptyList()
    val start = last + 1
    return images.subList(start, minOf(images.size, start + columns.coerceAtMost(5)))
        .filter { it.startsWith("https://", ignoreCase = true) }.distinct()
}

/** At most one nearby row and two requests at a time. Reuse Coil's normal application
 * cache. Scrolling, switching routes and backgrounding cancel obsolete work. */
@Composable
internal fun CatalogPrefetch(grid: LazyGridState, keys: List<String>, images: List<String>,
    columns: Int, width: Int, height: Int, enabled: Boolean) {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(grid, owner, keys, images, columns, width, height, enabled) {
        if (!enabled || keys.size <= columns || width <= 0 || height <= 0) return@LaunchedEffect
        val indices = keys.withIndex().associate { it.value to it.index }
        val loader = SingletonImageLoader.get(context)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow {
                grid.layoutInfo.visibleItemsInfo.lastOrNull { it.key in indices }?.key
            }.collectLatest { last ->
                val row = nextPosterRow(images, indices[last] ?: return@collectLatest, columns)
                if (row.isEmpty()) return@collectLatest
                delay(120)
                for (pair in row.chunked(2)) coroutineScope {
                    for (url in pair) launch {
                        loader.execute(ImageRequest.Builder(context).data(url).size(width, height)
                            .scale(Scale.FIT).precision(Precision.INEXACT).build())
                    }
                }
            }
        }
    }
}

/** Exactly one pending DOWN from the last row, including a partial row. */
internal fun pendingRowTarget(origin: Int, count: Int, columns: Int): Int? {
    if (columns <= 0 || origin !in 0 until count) return null
    val start = (origin / columns + 1) * columns
    return if (start >= count) null else minOf(start + origin % columns, count - 1)
}
