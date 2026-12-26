package com.github.tvbox.osc.mobile.ext.zhuiju.review

/** Offset arithmetic must use raw upstream rows, never rows left after media/artwork filtering. */
internal data class OffsetPageChunk<T>(val items: List<T>, val total: Int? = null)
internal data class OffsetPageRange<T>(val items: List<T>, val total: Int?, val hasMore: Boolean)

internal fun parsePaginationInt(value: String, fallback: Int? = null): Int? =
    Regex("""^-?[0-9]+""").find(value.trim())?.value?.toIntOrNull() ?: fallback

/**
 * Fill one logical raw range even when an endpoint silently caps `count`.
 * A short non-empty response is not EOF: only an explicit total or an empty response is.
 * Any failed chunk fails the whole range, so retrying the same logical page cannot skip rows.
 */
internal suspend fun <T> loadOffsetRange(
    start: Int,
    count: Int,
    fetch: suspend (offset: Int, limit: Int) -> OffsetPageChunk<T>,
): OffsetPageRange<T> {
    require(start >= 0 && count > 0)
    val items = ArrayList<T>(count)
    var total: Int? = null
    var ended = false
    while (items.size < count) {
        val offset = Math.addExact(start, items.size)
        val chunk = fetch(offset, count - items.size)
        chunk.total?.takeIf { it >= 0 }?.let { total = it }
        if (chunk.items.isEmpty()) {
            check(total == null || offset >= total!!) { "Upstream returned an empty page before its total" }
            ended = true
            break
        }
        items += chunk.items.take(count - items.size)
        val next = start.toLong() + items.size
        if (total != null && next >= total!!) {
            ended = true
            break
        }
    }
    return OffsetPageRange(items, total, !ended && (total == null || start.toLong() + items.size < total!!))
}
