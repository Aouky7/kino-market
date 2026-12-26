package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException

internal data class ShelfBatch<T>(val items: List<T>, val hasMore: Boolean, val nextPage: Int? = null)

/** A failed page never consumes its cursor. Empty/duplicate pages are not an end signal. */
internal class ShelfPager<T>(
    private val keyOf: (T) -> String,
    private val fetch: suspend (Int) -> ShelfBatch<T>?,
) {
    var items by mutableStateOf(emptyList<T>())
        private set
    var hasMore by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var initialized by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    var needsContinue by mutableStateOf(false)
        private set
    var nextPage = 0
        private set

    suspend fun load(manual: Boolean = false) {
        if (loading || !hasMore || (!manual && (error || needsContinue))) return
        loading = true
        error = false
        needsContinue = false
        try {
            repeat(3) {
                val batch = fetch(nextPage)
                if (batch == null) {
                    error = true
                    return
                }
                val next = batch.nextPage ?: (nextPage + 1)
                if (batch.hasMore && next <= nextPage) {
                    error = true
                    return
                }
                val seen = items.map(keyOf).toHashSet()
                val fresh = batch.items.filter { seen.add(keyOf(it)) }
                items = items + fresh
                nextPage = next
                hasMore = batch.hasMore
                if (fresh.isNotEmpty() || !hasMore) return
            }
            // Bound one automatic scan, but keep the cursor and offer an explicit continuation.
            needsContinue = hasMore
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        } finally {
            initialized = true
            loading = false
        }
    }
}
