package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class ShelfRows<T>(val items: List<T>, val hasMore: Boolean)

/** One gallery owns one instance. A failed/cancelled batch commits no cursor, dedup or end state. */
internal class AtomicShelfPager<T : Any>(
    private val sources: List<suspend (Int) -> ShelfRows<T>?>,
    private val keyOf: (T) -> String?,
    startPage: Int = 0,
    private val aliasesOf: (T) -> List<String> = { emptyList() },
) {
    private val exhausted = HashSet<Int>()
    private var seen = HashSet<String>()
    private val gate = Semaphore(4)
    var nextPage = startPage
        private set

    suspend fun load(page: Int = nextPage, prepare: suspend (List<T>) -> List<T> = { it }): ShelfRows<T>? = coroutineScope {
        require(page == nextPage) { "Mixed shelf page must be retried before advancing" }
        val pages = sources.mapIndexed { index, fetch ->
            async {
                if (index in exhausted) ShelfRows<T>(emptyList(), false)
                else gate.withPermit { fetch(page) }
            }
        }.awaitAll()
        if (pages.any { it == null }) return@coroutineScope null
        val complete = pages.filterNotNull()
        val nextSeen = HashSet(seen)
        val items = mergeShelfRows(complete.map { it.items }) { item ->
            val key = keyOf(item)
            if (key == null) null else {
                val keys = listOf(key) + aliasesOf(item)
                val repeated = keys.any { it in nextSeen }
                nextSeen.addAll(keys)
                key.takeUnless { repeated }
            }
        }
        val prepared = prepare(items)
        currentCoroutineContext().ensureActive()
        // No suspension after this point: commit only a complete, still-active batch.
        complete.forEachIndexed { index, rows -> if (!rows.hasMore) exhausted += index }
        seen = nextSeen
        nextPage = page + 1
        ShelfRows(prepared, complete.any { it.hasMore })
    }
}

/** Interleave every source row; a gallery batch must never truncate successful upstream pages. */
internal fun <T : Any> mergeShelfRows(rows: List<List<T>>, keyOf: (T) -> String?): List<T> {
    val seen = HashSet<String>()
    return buildList {
        for (index in 0 until (rows.maxOfOrNull { it.size } ?: 0)) {
            for (row in rows) {
                val item = row.getOrNull(index) ?: continue
                if (seen.add(keyOf(item) ?: continue)) add(item)
            }
        }
    }
}
