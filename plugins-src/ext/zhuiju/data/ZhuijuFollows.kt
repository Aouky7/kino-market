package com.github.tvbox.osc.mobile.ext.zhuiju.data

import android.util.Log
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.migrateTraktKey
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.traktKey
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 站源快照，够重新打开这部剧 */
data class ZhuijuSourceSnapshot(
    val sourceName: String? = null,
    val sourceKey: String? = null,
) {
    fun toJson(): JSONObject {
        val obj = JSONObject()
        sourceName?.let { obj.put("sourceName", it) }
        sourceKey?.let { obj.put("sourceKey", it) }
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuSourceSnapshot(
            sourceName = json.optString("sourceName").takeIf { it.isNotEmpty() },
            sourceKey = json.optString("sourceKey").takeIf { it.isNotEmpty() },
        )
    }
}

/** 最后一次在壳子里播放的位置，用来「接着看」 */
data class ZhuijuPlayRecord(
    val vodId: String,
    val vodName: String,
    val vodPic: String = "",
    val episodeName: String? = null,
    val episodeIndex: Int? = null,
    val playPosition: Long? = null,
    val totalDuration: Long? = null,
    val source: ZhuijuSourceSnapshot = ZhuijuSourceSnapshot(),
    val playedAt: Long,
) {
    /** 0~1，没进度时为 null */
    val progress: Double?
        get() {
            val position = playPosition ?: return null
            val duration = totalDuration ?: return null
            if (duration <= 0) return null
            return (position.toDouble() / duration).coerceIn(0.0, 1.0)
        }

    val episodeText: String
        get() = when {
            !episodeName.isNullOrEmpty() -> episodeName
            episodeIndex != null -> "第${episodeIndex + 1}集"
            else -> ""
        }

    fun toJson(): JSONObject {
        val obj = JSONObject()
            .put("vodId", vodId)
            .put("vodName", vodName)
            .put("vodPic", vodPic)
        episodeName?.let { obj.put("episodeName", it) }
        episodeIndex?.let { obj.put("episodeIndex", it) }
        playPosition?.let { obj.put("playPosition", it) }
        totalDuration?.let { obj.put("totalDuration", it) }
        obj.put("source", source.toJson())
        obj.put("playedAt", playedAt)
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject): ZhuijuPlayRecord {
            val playedAt = json.optLong("playedAt", 0L)
            fun longOf(name: String): Long? = if (json.has(name) && !json.isNull(name)) json.getLong(name) else null
            return ZhuijuPlayRecord(
                vodId = json.optString("vodId"),
                vodName = json.optString("vodName"),
                vodPic = json.optString("vodPic"),
                episodeName = json.optString("episodeName").takeIf { it.isNotEmpty() },
                episodeIndex = if (json.has("episodeIndex") && !json.isNull("episodeIndex")) json.getInt("episodeIndex") else null,
                playPosition = longOf("playPosition"),
                totalDuration = longOf("totalDuration"),
                source = json.optJSONObject("source")?.let(ZhuijuSourceSnapshot::fromJson) ?: ZhuijuSourceSnapshot(),
                playedAt = if (playedAt > 0) playedAt else System.currentTimeMillis(),
            )
        }
    }
}

/** 这部剧在某个站源里的绑定 */
data class ZhuijuBinding(
    val sourceKey: String,
    val vodId: String,
    val vodName: String = "",
    val source: ZhuijuSourceSnapshot = ZhuijuSourceSnapshot(),
    val lastSeenAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("sourceKey", sourceKey)
        .put("vodId", vodId)
        .put("vodName", vodName)
        .put("source", source.toJson())
        .put("lastSeenAt", lastSeenAt)

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuBinding(
            sourceKey = json.optString("sourceKey"),
            vodId = json.optString("vodId"),
            vodName = json.optString("vodName"),
            source = json.optJSONObject("source")?.let(ZhuijuSourceSnapshot::fromJson) ?: ZhuijuSourceSnapshot(),
            lastSeenAt = json.optLong("lastSeenAt", 0L),
        )
    }
}

/**
 * 追更条目：按内容身份（tmdb）保存，站源只是绑定。
 * 关系与进度（追了什么、看到哪）来自 Trakt 或本机；剧名、海报、剧照来自 TMDB 中文资料。
 */
data class ZhuijuFollow(
    val key: String,
    val title: String,
    val year: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val tmdbId: String? = null,
    val traktId: Long? = null,
    val isMovie: Boolean = false,
    val genres: String = "",
    /** 播出平台，最多两个 */
    val platforms: List<ZhuijuPlatform> = emptyList(),
    /** 未来约一个月的播出（含最近 7 天），按时间排好 */
    val airs: List<ZhuijuAiring> = emptyList(),
    val scheduleFetchedAt: Long? = null,
    val progress: ZhuijuProgress = ZhuijuProgress(),
    val metaFetchedAt: Long? = null,
    val addedAt: Long,
    val updatedAt: Long,
    val lastPlay: ZhuijuPlayRecord? = null,
    val bindings: List<ZhuijuBinding> = emptyList(),
) {
    val tmdbInt: Int? get() = tmdbId?.toIntOrNull()

    /** 某一刻之后最近的一次播出 */
    fun nextAiring(after: Long): ZhuijuAiring? = airs.filter { it.airsAt >= after }.minByOrNull { it.airsAt }

    fun toJson(): JSONObject {
        val obj = JSONObject()
            .put("key", key)
            .put("title", title)
            .put("year", year)
            .put("poster", poster)
            .put("backdrop", backdrop)
        tmdbId?.let { obj.put("tmdbId", it) }
        traktId?.let { obj.put("traktId", it) }
        obj.put("isMovie", isMovie).put("genres", genres)
        obj.put("platforms", JSONArray().apply { platforms.forEach { put(it.toJson()) } })
        obj.put("airs", JSONArray().apply { airs.forEach { put(it.toJson()) } })
        scheduleFetchedAt?.let { obj.put("scheduleFetchedAt", it) }
        obj.put("progress", progress.toJson())
        metaFetchedAt?.let { obj.put("metaFetchedAt", it) }
        obj.put("addedAt", addedAt).put("updatedAt", updatedAt)
        lastPlay?.let { obj.put("lastPlay", it.toJson()) }
        obj.put("bindings", JSONArray().apply { bindings.forEach { put(it.toJson()) } })
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject): ZhuijuFollow {
            val now = System.currentTimeMillis()
            fun longOrNull(name: String): Long? = json.optLong(name, 0L).takeIf { it > 0 }
            return ZhuijuFollow(
                key = migrateTraktKey(json.optString("key"), json.optBoolean("isMovie")),
                title = json.optString("title"),
                year = json.optString("year"),
                poster = json.optString("poster"),
                backdrop = json.optString("backdrop"),
                tmdbId = json.optString("tmdbId").takeIf { it.isNotEmpty() },
                traktId = longOrNull("traktId"),
                isMovie = json.optBoolean("isMovie", false),
                genres = json.optString("genres"),
                platforms = json.optJSONArray("platforms")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuPlatform::fromJson) } }
                    .orEmpty(),
                // 旧版的 upcoming（老追更服务按天给的排期）不再读取，下次同步重新生成
                airs = json.optJSONArray("airs")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuAiring::fromJson) } }
                    .orEmpty()
                    .sortedBy { it.airsAt },
                scheduleFetchedAt = longOrNull("scheduleFetchedAt"),
                progress = ZhuijuProgress.fromJson(json.optJSONObject("progress")),
                metaFetchedAt = longOrNull("metaFetchedAt"),
                addedAt = longOrNull("addedAt") ?: now,
                updatedAt = longOrNull("updatedAt") ?: now,
                lastPlay = json.optJSONObject("lastPlay")?.let(ZhuijuPlayRecord::fromJson),
                bindings = json.optJSONArray("bindings")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuBinding::fromJson) } }
                    .orEmpty(),
            )
        }
    }
}

/** 追更身份键：tmdb > 标题+年份 */
fun zhuijuFollowKey(tmdbId: String?, title: String, year: String?): String {
    val tmdb = tmdbId?.trim().orEmpty()
    if (tmdb.isNotEmpty()) return "tmdb:$tmdb"
    val name = zhuijuNormalizeTitle(title)
    val yearText = year?.trim().orEmpty()
    return if (yearText.isEmpty()) "title:$name" else "title:$name:$yearText"
}

/** 标题归一，用于身份比较 */
fun zhuijuNormalizeTitle(raw: String): String =
    zhuijuCleanTitle(raw).lowercase().replace(Regex("""[^0-9a-z一-龥]"""), "")

/**
 * 追更列表，全局一份。连了 Trakt 时它是 Trakt 的离线缓存（界面只读它，写操作先落这里再进待同步队列）；
 * 没连时就是本机追更（本地模式）。
 */
object ZhuijuFollowStore {

    private const val TAG = "Zhuiju"
    private const val STORAGE_KEY = "zhuiju_follows"
    private const val CANCELLED_KEY = "zhuiju_cancelled_follows"

    /** 已经删掉的老追更服务留下的数据 */
    private val LEGACY_KEYS = listOf("zhuiju_service_base", "zhuiju_saved_matches")

    @Volatile private var cache: List<ZhuijuFollow>? = null
    private val _follows = MutableStateFlow<List<ZhuijuFollow>>(emptyList())

    /** 列表变更通知 */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> get() = _revision

    /** 当前全部追更（界面直接收集它） */
    val follows: StateFlow<List<ZhuijuFollow>>
        get() {
            if (cache == null) all()
            return _follows.asStateFlow()
        }

    /** 插件注册时调用：清掉老追更服务的配置和匹配记录 */
    fun cleanupLegacy() {
        LEGACY_KEYS.forEach { key -> runCatching { if (Hawk.contains(key)) Hawk.delete(key) } }
    }

    @Synchronized
    fun all(): List<ZhuijuFollow> {
        cache?.let { return it }
        val loaded = try {
            val arr = JSONArray(Hawk.get(STORAGE_KEY, "[]"))
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { obj -> runCatching { ZhuijuFollow.fromJson(obj) }.getOrNull() }
            }.filter { it.key.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "读取追更列表失败: ${e.message}")
            emptyList()
        }
        cache = loaded
        _follows.value = loaded
        return loaded
    }

    private fun saveAll(follows: List<ZhuijuFollow>) {
        try {
            val arr = JSONArray()
            follows.forEach { arr.put(it.toJson()) }
            Hawk.put(STORAGE_KEY, arr.toString())
        } catch (e: Exception) {
            Log.w(TAG, "保存追更列表失败: ${e.message}")
        }
        cache = follows
        _follows.value = follows
        _revision.value = _revision.value + 1
    }

    /** 本机取消意图独立保存，断线、重启和远端旧日历都不能把它抹掉。只在 Store 锁内读写。 */
    private fun loadCancelled(): Map<String, Long> = runCatching {
        val obj = JSONObject(Hawk.get(CANCELLED_KEY, "{}"))
        obj.keys().asSequence().associateWith { obj.optLong(it) }.filterValues { it > 0 }
    }.getOrDefault(emptyMap())

    private fun saveCancelled(cancelled: Map<String, Long>) {
        if (cancelled.isEmpty()) Hawk.delete(CANCELLED_KEY)
        else Hawk.put(CANCELLED_KEY, JSONObject().apply { cancelled.forEach { (key, at) -> put(key, at) } }.toString())
    }

    /** Old cancelled entries have no media type once the local row is gone. Preserve their
     * original protection for both namespaces until a newer explicit follow supersedes it. */
    @Synchronized
    internal fun migrateCancelledKeys() {
        val original = loadCancelled()
        val updated = original.toMutableMap()
        for ((key, at) in original) {
            val movieKey = migrateTraktKey(key, true)
            if (movieKey != key) updated.putIfAbsent(movieKey, at)
        }
        if (updated != original) saveCancelled(updated)
    }

    @Synchronized internal fun clearAccountCancellations() { Hawk.delete(CANCELLED_KEY) }

    private fun identityKeys(follow: ZhuijuFollow): Set<String> =
        setOfNotNull(follow.key, follow.tmdbInt?.let { traktKey(it, follow.isMovie) })

    /** 同步导入只能由晚于本机取消的显式待看添加恢复；普通日历没有这个权限。 */
    @Synchronized
    internal fun importFollow(follow: ZhuijuFollow, listedAt: Long? = null): Boolean {
        val cancelled = loadCancelled()
        val keys = identityKeys(follow)
        if (keys.any(TraktSync::hasPendingUnfollow)) return false
        val cancelledAt = keys.mapNotNull(cancelled::get).maxOrNull()
        if (cancelledAt != null) {
            if (listedAt == null || listedAt <= cancelledAt) return false
            saveCancelled(cancelled - keys)
        }
        if (byKey(follow.key) != null) return true
        upsert(follow, fromSync = true)
        return true
    }

    /** 隐藏完成后确认取消时间，同时把旧标题身份下的取消记录补到已解析的 TMDB 身份。 */
    @Synchronized
    internal fun confirmUnfollow(key: String, tmdbId: Int?, isMovie: Boolean, at: Long) {
        val cancelled = loadCancelled()
        val cancelledAt = cancelled[key] ?: return
        val canonical = tmdbId?.takeIf { it > 0 }?.let { traktKey(it, isMovie) } ?: key
        if (all().any { it.key == canonical || (tmdbId != null && it.isMovie == isMovie && it.tmdbInt == tmdbId) }) return
        val confirmedAt = maxOf(cancelledAt, cancelled[canonical] ?: 0L, at)
        saveCancelled(cancelled + (key to confirmedAt) + (canonical to confirmedAt))
    }

    /** 检查与删除共用 Store 锁，旧待看快照不能删除刚重新追更的条目。 */
    @Synchronized
    internal fun removeImported(key: String, explicitlyHidden: Boolean) {
        val protected = if (explicitlyHidden) TraktSync.hasPendingFollow(key) else TraktSync.hasPendingChange(key)
        if (protected) return
        remove(key, fromSync = true)
    }

    fun byKey(key: String): ZhuijuFollow? = all().firstOrNull { it.key == key }

    /** 按身份或站源绑定找 */
    fun find(
        tmdbId: String? = null,
        title: String? = null,
        year: String? = null,
        sourceKey: String? = null,
        vodId: String? = null,
        isMovie: Boolean? = null,
    ): ZhuijuFollow? {
        val tmdb = tmdbId?.trim().orEmpty()
        // A source ID is scoped to its source. Never pick the first of two equally plausible titles or TV/movie IDs.
        val list = all().filter { (isMovie == null || it.isMovie == isMovie) &&
            (tmdb.isEmpty() || it.tmdbId.isNullOrEmpty() || it.tmdbId == tmdb) }
        if (!vodId.isNullOrEmpty() && !sourceKey.isNullOrEmpty()) {
            list.singleOrNull { item ->
                item.bindings.any { it.vodId == vodId && it.sourceKey == sourceKey } ||
                    (item.lastPlay?.vodId == vodId && item.lastPlay.source.sourceKey == sourceKey)
            }?.let { return it }
        }
        if (tmdb.isNotEmpty()) return list.singleOrNull { it.tmdbId == tmdb }
        if (!title.isNullOrBlank()) {
            val name = zhuijuNormalizeTitle(title)
            if (name.isNotEmpty()) return list.singleOrNull {
                zhuijuNormalizeTitle(it.title) == name && (year.isNullOrBlank() || it.year.isBlank() || it.year == year)
            }
        }
        return null
    }

    fun isFollowed(tmdbId: String? = null, title: String? = null, year: String? = null, sourceKey: String? = null, vodId: String? = null): Boolean =
        find(tmdbId, title, year, sourceKey, vodId) != null

    /**
     * 新增或按身份合并更新。新增时同步给 Trakt（已连接时）；
     * [fromSync] 为 true 表示这条本来就来自 Trakt，不再推回去。
     */
    @Synchronized
    fun upsert(follow: ZhuijuFollow, fromSync: Boolean = false): ZhuijuFollow {
        val cancelled = loadCancelled()
        val keys = identityKeys(follow)
        if (fromSync && keys.any { it in cancelled }) return byKey(follow.key) ?: follow
        if (!fromSync && keys.any { it in cancelled }) saveCancelled(cancelled - keys)
        val list = all().toMutableList()
        val now = System.currentTimeMillis()
        val next = follow.copy(updatedAt = now)
        val index = list.indexOfFirst { it.key == follow.key }
        val saved: ZhuijuFollow
        if (index == -1) {
            saved = next
            list.add(0, saved)
        } else {
            val old = list[index]
            saved = next.copy(
                addedAt = old.addedAt,
                poster = next.poster.ifEmpty { old.poster },
                backdrop = next.backdrop.ifEmpty { old.backdrop },
                traktId = next.traktId ?: old.traktId,
                platforms = next.platforms.ifEmpty { old.platforms },
                airs = next.airs.ifEmpty { old.airs },
                scheduleFetchedAt = next.scheduleFetchedAt ?: old.scheduleFetchedAt,
                // A detail card can still hold a "not followed" snapshot while a cloud
                // import has just completed. Seed counts must not replace hydrated episode flags.
                progress = old.progress.withSeasonCounts(next.progress.seasons),
                metaFetchedAt = next.metaFetchedAt ?: old.metaFetchedAt,
                lastPlay = next.lastPlay ?: old.lastPlay,
                bindings = (next.bindings + old.bindings).distinctBy { it.sourceKey + ":" + it.vodId },
            )
            list[index] = saved
        }
        saveAll(list)
        if (index == -1 && !fromSync) TraktSync.onLocalFollow(saved)
        return saved
    }

    /** 就地改一条 */
    @Synchronized
    fun update(key: String, transform: (ZhuijuFollow) -> ZhuijuFollow) {
        val list = all().toMutableList()
        val index = list.indexOfFirst { it.key == key }
        if (index == -1) return
        val next = transform(list[index])
        if (next == list[index]) return
        list[index] = next.copy(updatedAt = System.currentTimeMillis())
        saveAll(list)
    }

    /** 取消追更；同步给 Trakt（已连接时）。[fromSync] 见 [upsert] */
    @Synchronized
    fun remove(key: String, fromSync: Boolean = false) {
        if (fromSync) saveWithout(key) else tryRemoveLocal(key)
    }

    private fun saveWithout(key: String) {
        val list = all()
        if (list.any { it.key == key }) saveAll(list.filterNot { it.key == key })
    }

    @Synchronized
    internal fun tryRemoveLocal(key: String): Boolean {
        val removed = byKey(key) ?: return false
        if (!TraktSync.onLocalUnfollow(removed)) return false
        restoreCancellation(key, removed.tmdbInt, removed.isMovie, System.currentTimeMillis())
        return true
    }

    @Synchronized
    internal fun restoreCancellation(key: String, tmdb: Int?, movie: Boolean, at: Long) {
        val keys = setOfNotNull(key, tmdb?.let { traktKey(it, movie) })
        val prior = loadCancelled()
        saveCancelled(prior + keys.associateWith { maxOf(at, prior[it] ?: 0L) })
        keys.forEach(::saveWithout)
    }

    /**
     * 换身份键：找到了 tmdb id，按标题建的条目改用 tmdb:<id> 作 key。
     * 新 key 已经有一条时两条合并（保留新的，补上旧条目的播放记录、站源绑定和已看记录）。
     */
    @Synchronized
    fun rekey(oldKey: String, newKey: String, tmdbId: String) {
        if (oldKey == newKey) return
        val list = all().toMutableList()
        val index = list.indexOfFirst { it.key == oldKey }
        if (index == -1) return
        val old = list.removeAt(index)
        val target = list.indexOfFirst { it.key == newKey }
        if (target == -1) {
            list.add(index.coerceAtMost(list.size), old.copy(key = newKey, tmdbId = tmdbId))
        } else {
            val kept = list[target]
            var progress = kept.progress
            old.progress.seasons.forEach { s -> progress = progress.withWatched(s.number, s.watched, true, old.progress.lastWatchedAt ?: 0L) }
            list[target] = kept.copy(
                lastPlay = kept.lastPlay ?: old.lastPlay,
                bindings = (kept.bindings + old.bindings).distinctBy { it.sourceKey + ":" + it.vodId },
                progress = progress.copy(lastWatchedAt = listOfNotNull(kept.progress.lastWatchedAt, old.progress.lastWatchedAt).maxOrNull()),
            )
        }
        saveAll(list)
        TraktSync.onRekey(oldKey, newKey, tmdbId.toIntOrNull(), old.isMovie)
    }

    /** 记一次播放：写入「接着看」的位置，同时更新站源绑定 */
    @Synchronized
    fun recordPlay(key: String, record: ZhuijuPlayRecord) {
        update(key) { follow ->
            val sourceKey = record.source.sourceKey
            val bindings = follow.bindings.toMutableList()
            if (!sourceKey.isNullOrEmpty() && record.vodId.isNotEmpty()) {
                bindings.removeAll { it.sourceKey == sourceKey }
                bindings.add(
                    0,
                    ZhuijuBinding(sourceKey = sourceKey, vodId = record.vodId, vodName = record.vodName, source = record.source, lastSeenAt = record.playedAt),
                )
            }
            follow.copy(lastPlay = record, bindings = bindings)
        }
    }

    /**
     * 标记 / 取消标记看过：本机立刻生效，再进待同步队列推给 Trakt。
     * [fromSync] 为 true 时只改本机（Trakt 拉下来的结果）。
     */
    @Synchronized
    fun setWatched(key: String, season: Int, episodes: Collection<Int>, watched: Boolean, fromSync: Boolean = false) {
        val target = byKey(key) ?: return
        val changed = episodes.filter { target.progress.isWatched(season, it) != watched }
        if (changed.isEmpty()) return
        val at = System.currentTimeMillis()
        if (!fromSync && !TraktSync.onLocalWatch(target, season, changed, watched, at)) return
        update(key) { it.copy(progress = it.progress.withWatched(season, changed, watched, at)) }
    }

    /** Two taps may arrive before Compose recomposes; toggle the live value, not the rendered one. */
    @Synchronized
    internal fun toggleEpisode(key: String, season: Int, episode: Int): Boolean? {
        val current = byKey(key) ?: return null
        val next = !current.progress.isWatched(season, episode)
        setWatched(key, season, listOf(episode), next)
        return next.takeIf { byKey(key)?.progress?.isWatched(season, episode) == next }
    }

    /** 看到这一集为止：之前没标的全部标为看过 */
    @Synchronized fun markUpTo(key: String, season: Int, episode: Int) {
        val target = byKey(key) ?: return
        target.progress.episodesUpTo(season, episode).forEach { (s, eps) -> setWatched(key, s, eps, true) }
    }
}

/**
 * 用户在追更卡里手动选定的 TMDB 条目（按站源影片记，key 为 sourceKey:vodId）。
 * 只给追更用，不改界面插件自己的 TMDB 匹配；优先级高于一切自动匹配。
 */
object ZhuijuMatchStore {

    data class Match(val tmdbId: Int, val isMovie: Boolean, val title: String)

    private const val STORAGE_KEY = "zhuiju_tmdb_matches"

    private fun keyOf(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

    // Playback consults the same manual match as the detail card on every progress callback.
    // Keep one snapshot, invalidated on edits (a backup restore restarts the application).
    private var cached: JSONObject? = null
    private fun readAll(): JSONObject = cached ?: runCatching { JSONObject(Hawk.get(STORAGE_KEY, "{}")) }
        .getOrDefault(JSONObject()).also { cached = it }

    @Synchronized fun get(sourceKey: String?, vodId: String?): Match? {
        if (vodId.isNullOrEmpty()) return null
        val obj = readAll().optJSONObject(keyOf(sourceKey, vodId)) ?: return null
        val id = obj.optInt("tmdb", 0).takeIf { it > 0 } ?: return null
        return Match(id, obj.optBoolean("movie"), obj.optString("title"))
    }

    @Synchronized fun save(sourceKey: String?, vodId: String?, match: Match) {
        if (vodId.isNullOrEmpty()) return
        val all = readAll()
        all.put(keyOf(sourceKey, vodId), JSONObject().put("tmdb", match.tmdbId).put("movie", match.isMovie).put("title", match.title).put("at", System.currentTimeMillis()))
        // 只留最近 400 条
        if (all.length() > 400) {
            val keys = all.keys().asSequence().toList().sortedBy { all.optJSONObject(it)?.optLong("at") ?: 0L }
            keys.take(all.length() - 400).forEach { all.remove(it) }
        }
        Hawk.put(STORAGE_KEY, all.toString())
    }

    @Synchronized fun clear(sourceKey: String?, vodId: String?) {
        if (vodId.isNullOrEmpty()) return
        val all = readAll()
        all.remove(keyOf(sourceKey, vodId))
        Hawk.put(STORAGE_KEY, all.toString())
    }
}
