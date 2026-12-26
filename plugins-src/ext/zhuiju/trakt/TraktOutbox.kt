package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import org.json.JSONArray
import org.json.JSONException

/** All state transitions read the newest durable value under the same lock. Never replace an
 * unreadable queue with an empty queue, or send history if recording the claim failed. */
internal class TraktOutbox(
    private val load: () -> String,
    private val save: (String?) -> Boolean,
) {
    @Synchronized fun read(): List<TraktOp> {
        try {
            val rows = JSONArray(load())
            val ids = HashSet<String>()
            return (0 until rows.length()).map { index ->
                val op = TraktOp.fromJson(rows.getJSONObject(index))
                if (op.key.isBlank() || op.id.isBlank() || !ids.add(op.id) ||
                    (op.isEpisode && (op.season <= 0 || op.episodes.isEmpty())))
                    throw JSONException("invalid operation")
                op
            }
        } catch (_: JSONException) {
            throw TraktException(0, "本机 Trakt 同步队列无法读取，已停止同步并保留原数据")
        }
    }

    /** Explicit sign-out or account change. Serialize with local edits. */
    @Synchronized fun clear() {
        if (load() != "[]" && !save(null)) throw TraktException(0, "无法清理旧账号的待同步队列；请检查设备存储后重试")
    }

    @Synchronized fun edit(transform: (List<TraktOp>) -> List<TraktOp>): Boolean {
        val old = read()
        val next = transform(old)
        if (next == old) return false
        val encoded = if (next.isEmpty()) null else JSONArray().apply { next.forEach { put(it.toJson()) } }.toString()
        if (!save(encoded)) throw TraktException(0, "无法保存本机 Trakt 同步队列，请检查设备存储")
        return true
    }

    /** Returns only after verify=true is on disk. An interrupted request is verified after restart,
     * not sent twice. New taps never borrow this ID, including while the HTTP request is in flight. */
    @Synchronized fun claimEpisode(
        id: String, ids: TraktIds, beforeRetry: TraktProgressSnapshot?, now: Long,
    ): TraktOp? {
        var claim: TraktOp? = null
        edit { ops -> ops.mapNotNull { op ->
            if (op.id != id || !op.isEpisode || op.verify || op.blocked) op
            else {
                val remaining = op.episodes.filterNot { beforeRetry?.state(op.season, it) == (op.action == TraktOp.WATCH) }
                if (remaining.isEmpty()) null else op.copy(
                    episodes = remaining, verify = true, submittedAt = now,
                    tmdbId = ids.tmdb ?: op.tmdbId, traktId = ids.trakt ?: op.traktId,
                ).also { claim = it }
            }
        } }
        return claim
    }
}
