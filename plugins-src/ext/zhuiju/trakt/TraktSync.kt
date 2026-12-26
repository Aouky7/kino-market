package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import android.util.Log
import com.github.tvbox.osc.mobile.ext.zhuiju.data.mergeZhuijuAirings
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuAiring
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuNormalizeTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuEpisodeTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuScheduleWindow
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private typealias Op = TraktOp

/** Trakt 有没有收录这部剧：Missing 不能追更；Unknown（连不上 Trakt、没配 Client ID）不拦 */
enum class TraktAvailability { Available, Missing, Unknown }

/** 同步状态，账号页和周历顶栏显示 */
data class TraktSyncStatus(
    val running: Boolean = false,
    val lastSyncAt: Long? = null,
    /** 待推给 Trakt 的操作数 */
    val pending: Int = 0,
    /** 卡住、需要用户处理的操作（如待看列表满了） */
    val blocked: Int = 0,
    val error: String? = null,
    /** Trakt 待看列表里的剧集 + 电影数 */
    val watchlistCount: Int? = null,
    /** 本机有、Trakt 上还没有的追更 */
    val localOnly: Int = 0,
    /** 还在待同步队列里的追更 key（追更卡显示「待同步」） */
    val pendingKeys: Set<String> = emptySet(),
    val blockedKeys: Set<String> = emptySet(),
    val managedKeys: Set<String> = emptySet(),
    /** Trakt 没收录的剧（TMDB 有、Trakt 查不到）：不能追更，追更卡里给出说明 */
    val untrackedKeys: Set<String> = emptySet(),
)

/**
 * 追更 ⇄ Trakt 双向同步。本机 [ZhuijuFollowStore] 是 Trakt 的离线缓存，界面只读它。
 *
 * 推送：本地每次操作先生效，再进待同步队列（持久化），联网后按序推：
 *   追更 = 加进待看 + 解除日历隐藏；取消 = 移出待看 + 从日历隐藏（看过的剧不再出现在 Trakt 日历）；
 *   标记看过 / 取消看过 = /sync/history（/remove）。
 *   同一部剧保留最后一次追更意图；旧请求在途时也必须补发反向操作。420（账号上限）不自动重试，等用户处理。
 * 拉取：先比 /sync/last_activities，变了才取对应数据：
 *   待看、已看、日历隐藏分开对账，不把开始观看误判为取消追更；
 *   看过变了 → 每部剧的 progress/watched（已看集、已播集数、下一集）；
 *   日历每 3 小时或跨天取一次，范围以 zhuijuScheduleWindow 为准，只提供正向发现和排期。
 * 没连接 Trakt 时什么都不做，追更照常存在本机（本地模式）。
 */
object TraktSync {

    private const val TAG = "TraktSync"
    private const val KEY_OUTBOX = "trakt_outbox"
    private const val KEY_REMOTE = "trakt_remote_keys"
    /** 「我的日历」带进来的剧（Trakt 上看过、不在待看里），不算「本机独有」 */
    private const val KEY_CALENDAR_KEYS = "trakt_calendar_keys"
    /** TV shows explicitly followed on this device or known to have started. Separate from the watchlist. */
    private const val KEY_CONTINUING = "trakt_continuing_shows"
    private const val KEY_SCHEMA = "trakt_typed_follow_keys_v1"
    private const val KEY_RESET_ON_CONNECT = "trakt_reset_after_disconnect"
    private const val KEY_OWNER = "trakt_sync_owner"
    private const val KEY_RESTORED = "trakt_restored_remote_first"
    private const val KEY_MERGE_LOCAL = "trakt_merge_on_connect"
    private const val KEY_ACTIVITIES = "trakt_last_activities"
    private const val KEY_WATCHED_ACTIVITY = "trakt_watched_activity"
    private const val KEY_PULL_INCOMPLETE = "trakt_pull_incomplete"
    private const val KEY_LAST_SYNC = "trakt_last_sync"
    private const val KEY_CALENDAR_AT = "trakt_calendar_at"
    private const val KEY_WATCHLIST_COUNT = "trakt_watchlist_count"
    private const val KEY_RECONCILE_AFTER_RESTORE = "trakt_reconcile_after_restore"
    /** Trakt 未收录的剧：key → 上次确认的时间。Trakt 会陆续从 TMDB 补剧，过 [UNTRACKED_RECHECK] 再查一次 */
    private const val KEY_UNTRACKED = "trakt_untracked"
    private const val UNTRACKED_RECHECK = 3 * 24 * 3600_000L
    private const val MIN_INTERVAL = 5 * 60_000L
    private const val CALENDAR_TTL = 3 * 3600_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val outbox = TraktOutbox(
        load = { Hawk.get(KEY_OUTBOX, "[]") },
        save = { value -> if (value == null) Hawk.delete(KEY_OUTBOX) else Hawk.put(KEY_OUTBOX, value) },
    )
    /** 还没开始的同步（防抖用，可以取消）；已经在跑的同步不取消，跑完再补一次 */
    private var pendingJob: Job? = null
    private var pendingForce = false
    @Volatile private var activeJob: Job? = null

    private val _status = MutableStateFlow(TraktSyncStatus())
    val status: StateFlow<TraktSyncStatus> = _status.asStateFlow()

    /** 插件注册时调用：读回上次的同步状态 */
    fun init() {
        if (!Hawk.get(KEY_SCHEMA, false)) {
            // Legacy movie keys collide with TV. The watchlist cache can be rebuilt; local rows
            // and queued mutations migrate using their stored isMovie, not by guessing from a number.
            ZhuijuFollowStore.migrateCancelledKeys()
            val legacyRemote = loadRemote()
            saveRemote(ZhuijuFollowStore.all().filter {
                it.key in legacyRemote || (it.isMovie && "tmdb:${it.tmdbId}" in legacyRemote)
            }.map { it.key }.toSet())
            Hawk.delete(KEY_UNTRACKED)
            clearSyncCheckpoints()
            Hawk.put(KEY_SCHEMA, true)
        }
        if (Hawk.get(KEY_RECONCILE_AFTER_RESTORE, false)) {
            clearSyncCheckpoints()
            Hawk.delete(KEY_MERGE_LOCAL)
            // Do not replay a months-old UNFOLLOW/UNWATCH against today's account.
            // Keep the original intent available for review; readback can retire episodes
            // already matching the cloud without issuing any POST.
            Hawk.put(KEY_RESTORED, true)
            if (localQueueEdit { ops -> ops.map(TraktOp::afterRestore) }) Hawk.delete(KEY_RECONCILE_AFTER_RESTORE)
        }
        if (!Hawk.contains(KEY_OWNER)) TraktAuth.user?.username?.takeIf { it.isNotBlank() }?.let { Hawk.put(KEY_OWNER, it) }
        recheckUntracked()
        // A crash between saving an intent and updating the UI cache must not undo the tap.
        if (TraktAuth.isConnected) try {
            for (op in loadOutbox()) when {
                op.action == Op.UNFOLLOW -> ZhuijuFollowStore.restoreCancellation(op.key, op.tmdbId, op.isMovie, op.at)
                op.isEpisode -> {
                    val target = ZhuijuFollowStore.byKey(op.canonicalKey) ?: ZhuijuFollowStore.byKey(op.key)
                    if (target != null) ZhuijuFollowStore.setWatched(target.key, op.season, op.episodes, op.action == Op.WATCH, fromSync = true)
                }
            }
        } catch (e: TraktException) {
            _status.value = _status.value.copy(error = e.message)
        }
        publish()
    }

    /** 这部剧 Trakt 上没有 */
    fun isUntracked(key: String): Boolean = loadUntracked()[key]?.let { System.currentTimeMillis() - it < UNTRACKED_RECHECK } == true

    private val availabilityCache = java.util.concurrent.ConcurrentHashMap<String, TraktAvailability>()

    /**
     * 查 Trakt 有没有收录这部剧（不用登录）。没收录的记 3 天，之后再查；
     * 查到了顺手把 trakt id 记到追更条目上。网络错误等返回 Unknown，调用方不要因此拦用户。
     */
    suspend fun availability(tmdb: Int, isMovie: Boolean): TraktAvailability {
        if (tmdb <= 0) return TraktAvailability.Unknown
        val key = traktKey(tmdb, isMovie)
        if (availabilityCache[key] == TraktAvailability.Available) return TraktAvailability.Available
        loadUntracked()[key]?.let { at ->
            if (System.currentTimeMillis() - at < UNTRACKED_RECHECK) return TraktAvailability.Missing
        }
        return try {
            val ids = TraktApi.lookupByTmdb(tmdb, isMovie, auth = false)
            if (ids == null) {
                markUntracked(key)
                availabilityCache[key] = TraktAvailability.Missing
                TraktAvailability.Missing
            } else {
                clearUntracked(key)
                ids.trakt?.let { id ->
                    if (ZhuijuFollowStore.byKey(key)?.traktId == null) ZhuijuFollowStore.update(key) { it.copy(traktId = id) }
                }
                availabilityCache[key] = TraktAvailability.Available
                TraktAvailability.Available
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TraktAvailability.Unknown
        }
    }

    /** Trakt 搜索结果里出现过的剧：肯定收录了，省一次查询 */
    internal fun markAvailable(tmdb: Int, movie: Boolean) {
        val key = traktKey(tmdb, movie)
        availabilityCache[key] = TraktAvailability.Available
        clearUntracked(key)
    }

    private fun loadUntracked(): Map<String, Long> = runCatching {
        val obj = JSONObject(Hawk.get(KEY_UNTRACKED, "{}"))
        obj.keys().asSequence().associateWith { obj.optLong(it) }
    }.getOrDefault(emptyMap())

    private fun saveUntracked(map: Map<String, Long>) {
        if (map.isEmpty()) Hawk.delete(KEY_UNTRACKED)
        else Hawk.put(KEY_UNTRACKED, JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }.toString())
    }

    @Synchronized private fun markUntracked(key: String) = saveUntracked(loadUntracked() + (key to System.currentTimeMillis()))
    @Synchronized private fun clearUntracked(key: String) {
        val map = loadUntracked()
        if (key in map) saveUntracked(map - key)
    }

    // ------------------------------------------------------------ 本地变更 → 队列

    /** 本机新加了一部追更 */
    internal fun onLocalFollow(follow: ZhuijuFollow) {
        if (!TraktAuth.isConnected) return
        enqueue(Op.FOLLOW, follow)
    }

    /** 本机取消了一部追更 */
    internal fun onLocalUnfollow(follow: ZhuijuFollow): Boolean =
        !TraktAuth.isConnected || enqueue(Op.UNFOLLOW, follow)

    /** 本机标记 / 取消标记了几集 */
    internal fun onLocalWatch(follow: ZhuijuFollow, season: Int, episodes: List<Int>, watched: Boolean, at: Long): Boolean {
        if (!TraktAuth.isConnected || follow.isMovie || episodes.isEmpty()) return true
        val action = if (watched) Op.WATCH else Op.UNWATCH
        val op = Op(
            id = UUID.randomUUID().toString(), action = action, key = follow.key,
            tmdbId = follow.tmdbInt, traktId = follow.traktId, isMovie = false, title = follow.title,
            year = follow.year, at = at, season = season, episodes = episodes.distinct().sorted(),
        )
        if (!localQueueEdit { enqueueEpisodeIntent(it, op) }) return false
        requestSync(delayMs = 1500)
        return true
    }

    private fun enqueue(action: String, follow: ZhuijuFollow): Boolean {
        val saved = localQueueEdit { ops ->
            val previous = ops.lastOrNull { it.matches(follow.key) && it.isMovie == follow.isMovie }
            // 旧操作可能已经发出，不能只把正反操作抵消。用新 ID 保留最终意图，
            // 旧请求完成时只能清理自己的 ID，不能删掉用户刚做的更改。
            ops.filterNot { it.isMovie == follow.isMovie && it.matches(follow.key) && it.action in FOLLOW_OPS } + Op(
                id = UUID.randomUUID().toString(),
                action = action,
                key = follow.key,
                tmdbId = follow.tmdbId?.toIntOrNull() ?: previous?.tmdbId,
                traktId = follow.traktId ?: previous?.traktId,
                isMovie = follow.isMovie,
                title = follow.title,
                year = follow.year,
                at = System.currentTimeMillis(),
            )
        }
        if (saved) requestSync(force = true, delayMs = 800)
        return saved
    }

    /** 把本机还不在 Trakt 上的追更（连同本机标过的已看集）全部推上去（首次连接后由用户确认） */
    fun uploadLocalOnly() {
        val remote = managedKeys()
        val queued = _status.value.pendingKeys
        val untracked = loadUntracked().keys
        ZhuijuFollowStore.all()
            .filter { it.key !in remote && it.key !in queued && it.key !in untracked }
            .forEach { follow ->
                enqueue(Op.FOLLOW, follow)
                follow.progress.seasons.filter { it.number > 0 && it.watched.isNotEmpty() }.forEach { s ->
                    onLocalWatch(follow, s.number, s.watched.sorted(), true, follow.progress.lastWatchedAt ?: System.currentTimeMillis())
                }
            }
    }

    /** 这部剧还有没推出去的操作 */
    fun isPending(key: String): Boolean = key in _status.value.pendingKeys

    /** 重试卡住的操作（用户在 Trakt 上腾出空间后） */
    fun retryBlocked() {
        localQueueEdit { ops -> ops.map { if (it.blocked) it.copy(blocked = false, verify = false, error = null, attempts = it.attempts + 1) else it } }
        requestSync(force = true)
    }

    /** 丢掉卡住的操作，本机保留 */
    fun discardBlocked() {
        localQueueEdit { ops -> ops.filterNot { it.blocked } }
        requestSync(force = true)
    }

    // ------------------------------------------------------------ 触发

    internal suspend fun awaitPreviousSync() { mutex.withLock { } }

    internal fun onConnected(owner: String) {
        val previous = Hawk.get(KEY_OWNER, "")
        // Never merge an old account's local history or send its queue to another account.
        val sameOwner = owner.isNotBlank() && previous.equals(owner, ignoreCase = true)
        if (!sameOwner || Hawk.get(KEY_RESET_ON_CONNECT, false)) {
            clearRemoteState()
            Hawk.delete(KEY_RESET_ON_CONNECT)
            if (!sameOwner && previous.isNotBlank()) ZhuijuFollowStore.clearAccountCancellations()
        }
        Hawk.put(KEY_MERGE_LOCAL, owner.isNotBlank() && previous.isBlank() && !Hawk.get(KEY_RESTORED, false))
        Hawk.delete(KEY_RESTORED)
        if (owner.isNotBlank()) Hawk.put(KEY_OWNER, owner)
        clearSyncCheckpoints()
    }

    /** 备份复制了另一台设备的同步水位；恢复后必须重新对齐远端数据。 */
    fun markBackupRestoreForReconciliation() {
        Hawk.put(KEY_RECONCILE_AFTER_RESTORE, true)
    }

    private fun clearSyncCheckpoints() {
        listOf(KEY_LAST_SYNC, KEY_ACTIVITIES, KEY_WATCHED_ACTIVITY, KEY_CALENDAR_AT, KEY_WATCHLIST_COUNT, KEY_PULL_INCOMPLETE)
            .forEach(Hawk::delete)
    }

    private fun clearRemoteState() {
        outbox.clear()
        listOf(KEY_REMOTE, KEY_CONTINUING, KEY_CALENDAR_KEYS, KEY_MERGE_LOCAL).forEach { Hawk.delete(it) }
        clearSyncCheckpoints()
    }

    internal fun onDisconnected(preserveForReauth: Boolean = false) {
        synchronized(this) {
            pendingJob?.cancel()
            pendingJob = null
            pendingForce = false
            activeJob?.cancel()
        }
        try {
            if (preserveForReauth) clearSyncCheckpoints() else {
                Hawk.put(KEY_RESET_ON_CONNECT, true)
                clearRemoteState()
            }
            _status.value = TraktSyncStatus()
        } catch (e: TraktException) {
            // Sign-out is immediate, but a new login must retry cleanup before sending any writes.
            _status.value = TraktSyncStatus(error = e.message)
        }
        ZhuijuMeta.requestRefresh(force = true)
    }

    /** At most one running sync and one debounced/queued pass. A weaker request cannot downgrade a forced one. */
    @Synchronized
    fun requestSync(force: Boolean = false, delayMs: Long = 0) {
        if (!TraktAuth.readyForSync) return
        if (!force && !pendingForce && !Hawk.get(KEY_PULL_INCOMPLETE, false) && _status.value.error == null && _status.value.pendingKeys.isEmpty() &&
            System.currentTimeMillis() - Hawk.get(KEY_LAST_SYNC, 0L) < MIN_INTERVAL) return
        pendingForce = pendingForce || force
        pendingJob?.cancel() // cleared before network I/O starts
        val session = TraktAuth.sessionId
        pendingJob = scope.launch(TraktSession(session)) {
            delay(delayMs)
            mutex.withLock {
                val context = currentCoroutineContext()
                val runForced = synchronized(this@TraktSync) {
                    context.ensureActive()
                    pendingJob = null
                    pendingForce.also { pendingForce = false }
                }
                sync(runForced, session)
            }
        }
    }

    suspend fun syncNow(): String? {
        if (!TraktAuth.readyForSync) return "还没有连接 Trakt"
        val session = TraktAuth.sessionId
        return withContext(Dispatchers.IO + TraktSession(session)) {
            mutex.withLock {
                synchronized(this@TraktSync) {
                    pendingJob?.cancel()
                    pendingJob = null
                    pendingForce = false
                }
                sync(true, session)
            }
            _status.value.let { it.error ?: "仍有 ${it.pending} 项等待 Trakt 确认".takeIf { _ -> it.pending > 0 } }
        }
    }

    private suspend fun <T> commit(block: () -> T): T {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        return TraktAuth.inSession(checkNotNull(ctx[TraktSession]).id, block)
    }

    private suspend fun sync(force: Boolean, session: Long) {
        val job = currentCoroutineContext()[Job]
        commit {
            activeJob = job
            _status.value = _status.value.copy(running = true)
        }
        var error: String? = null
        var canVerifyAgain = false
        try {
            recheckUntracked()
            val retryPull = commit {
                val interrupted = Hawk.get(KEY_PULL_INCOMPLETE, false)
                if (!Hawk.put(KEY_PULL_INCOMPLETE, true)) throw TraktException(0, "无法保存 Trakt 同步状态")
                interrupted
            }
            val result = flush()
            error = result.error
            TraktAuth.checkSession(session)
            pull(force || retryPull, result.watchedKeys, result.followedKeys)
            commit {
                Hawk.delete(KEY_PULL_INCOMPLETE)
                val outstanding = loadOutbox()
                // A lost POST response is no longer an error once its readback really matched.
                if (outstanding.isEmpty()) {
                    error = null
                    Hawk.put(KEY_LAST_SYNC, System.currentTimeMillis())
                }
                canVerifyAgain = error == null || outstanding.all { it.verify || it.blocked }
            }
        } catch (e: TraktException) {
            error = e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "同步异常", e)
            error = e.message ?: "同步失败"
        } finally {
            activeJob = null
            synchronized(TraktAuth) { if (session == TraktAuth.sessionId) publish(running = false, error = error) }
        }
        if (session != TraktAuth.sessionId) return
        // Stale read after an acknowledged write: re-read with bounded backoff, never POST again.
        if (canVerifyAgain) scheduleConfirmation(session)
        ZhuijuMeta.requestRefresh()
    }

    @Synchronized private fun scheduleConfirmation(session: Long) {
        if (session != TraktAuth.sessionId || !TraktAuth.readyForSync || pendingJob != null) return
        val oldest = loadOutbox().filter { it.verify && !it.blocked }.minOfOrNull { it.submittedAt } ?: return
        val age = System.currentTimeMillis() - oldest
        requestSync(delayMs = when {
            age < 5_000 -> 2_000
            age < 30_000 -> 8_000
            else -> 30_000
        })
    }

    // ------------------------------------------------------------ 推送

    private class FlushResult(val error: String?, val watchedKeys: Set<String>, val followedKeys: Set<String>)

    /** 按序推队列；网络错误时停下，下次再推 */
    private suspend fun flush(): FlushResult {
        var firstError: String? = null
        val watchedKeys = HashSet<String>()
        val followedKeys = HashSet<String>()
        for (id in loadOutbox().map { it.id }) {
            val op = loadOutbox().firstOrNull { it.id == id } ?: continue
            if (op.blocked || op.verify) continue
            var dispatched: Op? = null
            try {
                val ids = resolveIds(op)
                if (!isCurrentOp(op)) continue
                if (ids == null) {
                    updateOp(op.copy(blocked = true, error = "无法识别「${op.title}」的 Trakt 条目；请核对匹配后重试"))
                    continue
                }
                val key = ids.tmdb?.let { traktKey(it, op.isMovie) } ?: op.key
                commit { rememberResolvedTmdb(op.key, ids.tmdb, op.isMovie) }
                when (op.action) {
                    Op.FOLLOW -> {
                        if (TraktApi.addToWatchlist(ids, op.isMovie) > 0) {
                            updateOp(op.copy(blocked = true, error = "Trakt 未匹配「${op.title}」，已保留本机追更"))
                            continue
                        }
                        clearUntracked(key)
                        if (!op.isMovie) TraktApi.unhideFromCalendar(ids)
                        commit {
                            ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, op.isMovie, System.currentTimeMillis())
                            if (op.key != key) ZhuijuFollowStore.rekey(op.key, key, ids.tmdb.toString())
                            followedKeys += key
                            saveRemote(loadRemote() + key)
                            if (!op.isMovie) saveKeys(KEY_CONTINUING, loadKeys(KEY_CONTINUING) + key)
                        }
                    }
                    Op.UNFOLLOW -> {
                        commit { ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, op.isMovie, op.at) }
                        TraktApi.removeFromWatchlist(ids, op.isMovie)
                        if (!op.isMovie) TraktApi.hideFromCalendar(ids)
                        commit {
                            ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, op.isMovie, System.currentTimeMillis())
                            saveRemote(loadRemote() - key - op.key)
                            saveKeys(KEY_CALENDAR_KEYS, loadKeys(KEY_CALENDAR_KEYS) - key - op.key)
                            saveKeys(KEY_CONTINUING, loadKeys(KEY_CONTINUING) - key - op.key)
                        }
                    }
                    Op.WATCH, Op.UNWATCH -> {
                        // A retry/restore may have already reached Trakt. Never replay the successful
                        // part of a batch. Ordinary new toggles are always delivered in order.
                        val before = if (op.attempts > 0) TraktApi.progressSnapshot(ids) else null
                        dispatched = commit { outbox.claimEpisode(id, ids, before, System.currentTimeMillis()) }
                        watchedKeys += key
                        val send = dispatched ?: continue
                        val missing = if (send.action == Op.WATCH) TraktApi.addHistory(ids, send.season, send.episodes, send.at)
                                      else TraktApi.removeHistory(ids, send.season, send.episodes)
                        // 2xx is not a readback. Leave the intent in the durable queue; pull()
                        // retires only the episodes the server actually confirms.
                        if (missing > 0) updateOp(send.copy(blocked = true, error = "Trakt 未匹配「${op.title}」的部分集数；请核对第 ${op.season} 季"))
                        continue
                    }
                    else -> {
                        updateOp(op.copy(blocked = true, error = "无法识别的 Trakt 待同步操作"))
                        continue
                    }
                }
                commit { removeOp(id) }
            } catch (e: TraktException) {
                val attempted = dispatched
                // Timeout/5xx/malformed success: the write may have committed. Verify first,
                // rather than posting a duplicate viewing on the next automatic sync.
                val uncertain = attempted != null && (e.code == 0 || e.code == 408 || e.code >= 500)
                val rejected = (attempted ?: op).copy(
                    attempts = op.attempts + 1, verify = uncertain,
                    blocked = e.code == 420 || e.code == 422, error = e.message,
                )
                commit { updateOp(rejected) }
                firstError = firstError ?: e.message
                if (!rejected.blocked) break
            }
        }
        return FlushResult(firstError, watchedKeys, followedKeys)
    }

    /** 「未收录」记录过期就删掉，下次打开追更卡会重新查（Trakt 会陆续从 TMDB 补剧） */
    @Synchronized private fun recheckUntracked() {
        val now = System.currentTimeMillis()
        val map = loadUntracked()
        val fresh = map.filter { now - it.value < UNTRACKED_RECHECK }
        if (fresh.size != map.size) {
            (map.keys - fresh.keys).forEach { availabilityCache.remove(it) }
            saveUntracked(fresh)
        }
    }

    /** tmdb id 不知道时用 TMDB 按「片名 + 年份」查一次 */
    private suspend fun resolveIds(op: Op): TraktIds? {
        val follow = ZhuijuFollowStore.byKey(op.key)
        val tmdbId = op.tmdbId ?: follow?.tmdbInt
        val traktId = op.traktId ?: follow?.traktId
        if (tmdbId != null || traktId != null) return TraktIds(tmdb = tmdbId, trakt = traktId)
        if (!TmdbApi.isConfigured || op.title.isBlank()) return null
        val name = zhuijuCleanTitle(op.title)
        val wanted = zhuijuNormalizeTitle(name)
        val results = if (op.isMovie) TmdbApi.searchMovie(name).results else TmdbApi.searchTv(name).results
        val year = op.year.take(4)
        val match = results.singleOrNull { item ->
            val title = item.name ?: item.title ?: ""
            zhuijuNormalizeTitle(title) == wanted && (year.isEmpty() || (item.firstAirDate ?: item.releaseDate).orEmpty().take(4) == year)
        }
        return match?.let { TraktIds(tmdb = it.id, trakt = traktId) }
    }

    // ------------------------------------------------------------ 拉取

    private suspend fun pull(force: Boolean, pushedWatchKeys: Set<String>, followedKeys: Set<String>) {
        val activities = TraktApi.lastActivities()
        val fingerprint = listOf(
            activities.optJSONObject("watchlist")?.optString("updated_at"),
            activities.optJSONObject("shows")?.optString("watchlisted_at"),
            activities.optJSONObject("movies")?.optString("watchlisted_at"),
            activities.optJSONObject("shows")?.optString("hidden_at"),
        ).joinToString("|")
        val stamp = activities.optJSONObject("episodes")?.optString("watched_at").orEmpty()
        val listsChanged = force || pushedWatchKeys.isNotEmpty() || !Hawk.contains(KEY_ACTIVITIES) || fingerprint != Hawk.get(KEY_ACTIVITIES, "")
        val progressChanged = !Hawk.contains(KEY_WATCHED_ACTIVITY) || stamp != Hawk.get(KEY_WATCHED_ACTIVITY, "")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val calendarAt = Hawk.get(KEY_CALENDAR_AT, 0L)
        val calendarStale = listsChanged || System.currentTimeMillis() - calendarAt > CALENDAR_TTL ||
            Instant.ofEpochMilli(calendarAt).atZone(zone).toLocalDate() != today
        val (from, through) = zhuijuScheduleWindow(today)

        val previous = loadRemote()
        val oldManaged = managedKeys()
        val before = ZhuijuFollowStore.all()
        val (watchlist, watchKeys, hidden, items, calendarShows, calendar, continuing, preloaded) = TraktApi.readLibrary(
            before, previous, oldManaged, loadKeys(KEY_CONTINUING),
            pushedWatchKeys + loadOutbox().filter { it.isEpisode && it.verify }.map { it.canonicalKey },
            listsChanged, calendarStale, from, through, zone,
        )
        if (listsChanged) {
            commit {
                val queue = loadOutbox()
                val pending = queue.flatMap { listOf(it.key, it.canonicalKey) }.toSet() + followedKeys
                val followIntents = queue.filter { it.action == Op.FOLLOW }.flatMap { listOf(it.key, it.canonicalKey) }.toSet() + followedKeys
                TraktMembership.removals(previous, watchKeys, oldManaged, continuing, calendar, hidden, pending, followIntents)
                    .forEach { ZhuijuFollowStore.removeImported(it, explicitlyHidden = it in hidden) }
            }
            addMissing(watchlist)
            commit {
                rememberTraktIds(watchlist)
                saveRemote(watchKeys + followedKeys.intersect(previous))
                Hawk.put(KEY_WATCHLIST_COUNT, watchlist.size)
            }
        }
        if (calendarStale) {
            addMissing(calendarShows)
            commit {
                rememberTraktIds(calendarShows)
                applyCalendar(items, zone, from)
            }
        }
        val current = ZhuijuFollowStore.all()
        val live = current.filterNot { it.isMovie }.map { it.key }.toSet()
        commit {
            saveKeys(KEY_CONTINUING, continuing intersect live)
            saveKeys(KEY_CALENDAR_KEYS, (loadKeys(KEY_CALENDAR_KEYS) + calendar) intersect live)
        }
        val managed = managedKeys()
        val sent = loadOutbox().filter { it.isEpisode && it.verify }
        val verifyKeys = sent.map { it.canonicalKey }.toSet() + pushedWatchKeys
        val mergeLocal = Hawk.get(KEY_MERGE_LOCAL, false)
        val full = force || progressChanged || mergeLocal
        val discovered = ((watchKeys + calendar) - oldManaged) + (current.map { it.key }.toSet() - before.map { it.key }.toSet())
        val targets = traktProgressTargets(current, managed, discovered, verifyKeys + followedKeys, sent, full)
        val gate = Semaphore(4)
        coroutineScope {
            targets.map { (key, ids) -> async { gate.withPermit { pullProgress(key, ids, mergeLocal, preloaded[key]) } } }.awaitAll()
        }
        // Advance checkpoints only after the corresponding imports AND progress refresh succeeded.
        commit {
            if (listsChanged) Hawk.put(KEY_ACTIVITIES, fingerprint)
            if (calendarStale) Hawk.put(KEY_CALENDAR_AT, System.currentTimeMillis())
            if (full) Hawk.put(KEY_WATCHED_ACTIVITY, stamp)
            if (mergeLocal) Hawk.delete(KEY_MERGE_LOCAL)
        }
    }

    private suspend fun pullProgress(key: String, ids: TraktIds, merge: Boolean, preloaded: TraktProgressSnapshot?) {
        val snapshot = preloaded ?: TraktApi.progressSnapshot(ids)
        // Local setWatched takes this same lock before writing the outbox. Never apply a stale
        // pending snapshot after a newer tap. Network I/O must stay outside the lock.
        commit {
            synchronized(ZhuijuFollowStore) {
                mutateOutbox { ops ->
                    reconcileEpisodeWrites(ops, key, snapshot).map { op ->
                        if (op.verify && op.matches(key) && !op.blocked && System.currentTimeMillis() - op.submittedAt > 120_000)
                            op.copy(blocked = true, error = "Trakt 尚未确认「${op.title}」第 ${op.season} 季的部分集数；已保留标记，可重试")
                        else op
                    }
                }
                val pending = loadOutbox().filter { it.isEpisode && it.matches(key) }
                val local = ZhuijuFollowStore.byKey(key) ?: return@synchronized
                if (merge) {
                    for (season in local.progress.seasons) {
                        val extra = season.watched.filter { e -> snapshot.state(season.number, e) == false &&
                            pending.none { it.season == season.number && e in it.episodes } }
                        if (extra.isNotEmpty()) onLocalWatch(local, season.number, extra, true, local.progress.lastWatchedAt ?: System.currentTimeMillis())
                    }
                }
                ZhuijuFollowStore.update(key) { it.copy(traktId = it.traktId ?: snapshot.traktId, progress = snapshot.apply(it.progress, pending, merge)) }
            }
        }
    }

    /** Trakt 列表里带着 trakt id，记到本机条目上（查进度要用） */
    private fun rememberTraktIds(media: List<TraktMedia>) {
        val byKey = media.filter { it.followKey != null && it.ids.trakt != null }.associate { it.followKey!! to it.ids.trakt!! }
        if (byKey.isEmpty()) return
        ZhuijuFollowStore.all().filter { it.traktId == null && it.key in byKey }.forEach { follow ->
            ZhuijuFollowStore.update(follow.key) { it.copy(traktId = byKey[follow.key]) }
        }
    }

    /** 把 Trakt 有、本机没有的剧加到本机；剧名、海报等中文资料由 [ZhuijuMeta] 随后补上 */
    private suspend fun addMissing(media: List<TraktMedia>) {
        val existing = ZhuijuFollowStore.all().map { it.key }.toSet()
        val missing = media.filter { it.followKey != null && it.followKey !in existing }.distinctBy { it.followKey }
        if (missing.isEmpty()) return
        val gate = Semaphore(4)
        val built = coroutineScope {
            missing.map { item -> async { gate.withPermit { buildFollow(item) to item.listedAt } } }.awaitAll()
        }
        // 元数据请求期间也可能取消追更。提交时在 Store 的同一把锁内检查
        // 持久化取消记录，旧待看/日历结果不能重新创建用户刚删掉的条目。
        commit { built.forEach { (follow, listedAt) -> ZhuijuFollowStore.importFollow(follow, listedAt) } }
    }

    private suspend fun buildFollow(item: TraktMedia): ZhuijuFollow {
        val tmdb = item.ids.tmdb!!
        val now = System.currentTimeMillis()
        var title = item.title
        var poster = ""
        var backdrop = ""
        var year = item.year?.toString().orEmpty()
        if (TmdbApi.isConfigured) {
            runCatching {
                if (item.isMovie) {
                    val detail = TmdbApi.getMovieDetail(tmdb)
                    detail.title?.takeIf { it.isNotBlank() }?.let { title = it }
                    poster = TmdbApi.getImageUrl(detail.posterPath, "w342")
                    backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280")
                    detail.releaseDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                } else {
                    val detail = ZhuijuMeta.tv(tmdb) ?: return@runCatching
                    detail.name?.takeIf { it.isNotBlank() }?.let { title = it }
                    poster = TmdbApi.getImageUrl(detail.posterPath, "w342")
                    backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280")
                    detail.firstAirDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                }
            }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "TMDB 资料取不到 $tmdb: ${it.message}") }
        }
        return ZhuijuFollow(
            key = traktKey(tmdb, item.isMovie),
            title = title,
            year = year,
            poster = poster,
            backdrop = backdrop,
            tmdbId = tmdb.toString(),
            traktId = item.ids.trakt,
            isMovie = item.isMovie,
            addedAt = now,
            updatedAt = now,
        )
    }

    /**
     * Trakt 日历（UTC）→ 每部剧的播出时刻；Trakt 这段时间没有排期的剧保留 TMDB 兜底的排期。
     * 本地正好 00:00 的多半是 Trakt 不知道几点播（国产剧常见），按「只知道日期」处理。
     */
    private fun applyCalendar(items: List<TraktCalendarItem>, zone: ZoneId, from: LocalDate) {
        val shows = ZhuijuFollowStore.all().filterNot { it.isMovie }
        val byTraktId = shows.filter { it.traktId != null }.associateBy { it.traktId }
        val byShow = items.groupBy { it.show.followKey ?: byTraktId[it.show.ids.trakt]?.key }
        val now = System.currentTimeMillis()
        val windowStart = from.atStartOfDay(zone).toInstant().toEpochMilli()
        for (follow in shows) {
            val trakt = byShow[follow.key].orEmpty().map { episode ->
                val local = Instant.ofEpochMilli(episode.firstAired).atZone(zone)
                val timeKnown = !(local.hour == 0 && local.minute == 0)
                ZhuijuAiring(episode.season, episode.number,
                    if (timeKnown) episode.firstAired else local.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(),
                    timeKnown, zhuijuEpisodeTitle(episode.episodeTitle), ZhuijuAiring.SOURCE_TRAKT)
            }
            ZhuijuFollowStore.update(follow.key) { item ->
                val fallback = item.airs.filter { it.source == ZhuijuAiring.SOURCE_TMDB && it.airsAt >= windowStart }
                val airs = mergeZhuijuAirings(trakt, fallback)
                val lostRemoteSlot = item.airs.any { old -> old.source == ZhuijuAiring.SOURCE_TRAKT &&
                    old.airsAt >= windowStart && airs.none { it.season == old.season && it.number == old.number } }
                item.copy(airs = airs, scheduleFetchedAt = now,
                    metaFetchedAt = item.metaFetchedAt.takeUnless { lostRemoteSlot })
            }
        }
    }

    // ------------------------------------------------------------ 存取

    private val FOLLOW_OPS = setOf(Op.FOLLOW, Op.UNFOLLOW)

    private fun loadOutbox() = outbox.read()

    private fun mutateOutbox(transform: (List<Op>) -> List<Op>) {
        // Publish outside the queue lock: Store.setWatched enters the locks in Store -> queue order.
        if (outbox.edit(transform)) publish()
    }

    private fun localQueueEdit(transform: (List<Op>) -> List<Op>): Boolean = try {
        mutateOutbox(transform)
        true
    } catch (e: TraktException) {
        _status.value = _status.value.copy(error = e.message)
        false
    }

    private fun updateOp(op: Op) = mutateOutbox { ops ->
        ops.map { if (it.id == op.id) it.copy(attempts = op.attempts, error = op.error, blocked = op.blocked, verify = op.verify, submittedAt = op.submittedAt) else it }
    }
    private fun removeOp(id: String) = mutateOutbox { ops -> ops.filterNot { it.id == id } }
    private fun isCurrentOp(op: Op): Boolean = loadOutbox().any { it.id == op.id }
    internal fun hasPendingChange(key: String) = try { loadOutbox().any { it.matches(key) } } catch (_: TraktException) { true }
    internal fun hasPendingFollow(key: String) = try { loadOutbox().any { it.action == Op.FOLLOW && it.matches(key) } } catch (_: TraktException) { true }
    internal fun hasPendingUnfollow(key: String) = try { loadOutbox().any { it.action == Op.UNFOLLOW && it.matches(key) } } catch (_: TraktException) { true }

    internal fun onRekey(oldKey: String, newKey: String, tmdb: Int?, movie: Boolean) {
        localQueueEdit { ops -> ops.map { if (it.key == oldKey && it.isMovie == movie) it.copy(key = newKey, tmdbId = tmdb ?: it.tmdbId) else it } }
    }
    private fun rememberResolvedTmdb(key: String, tmdbId: Int?, movie: Boolean) {
        if (tmdbId == null) return
        mutateOutbox { ops -> ops.map { if (it.key == key && it.isMovie == movie && it.tmdbId == null) it.copy(tmdbId = tmdbId) else it } }
    }

    private fun managedKeys() = loadRemote() + loadKeys(KEY_CONTINUING) + loadKeys(KEY_CALENDAR_KEYS)

    private fun loadRemote(): Set<String> = loadKeys(KEY_REMOTE)
    private fun saveRemote(keys: Set<String>) = saveKeys(KEY_REMOTE, keys)

    private fun loadKeys(name: String): Set<String> = runCatching {
        val arr = JSONArray(Hawk.get(name, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    private fun saveKeys(name: String, keys: Set<String>) {
        Hawk.put(name, JSONArray(keys.toList()).toString())
    }

    private fun publish(running: Boolean = _status.value.running, error: String? = _status.value.error) {
        val ops = try { loadOutbox() } catch (e: TraktException) {
            _status.value = _status.value.copy(running = running, error = e.message)
            return
        }
        val remote = managedKeys()
        val queued = ops.flatMap { listOf(it.key, it.canonicalKey) }.toSet()
        val untracked = loadUntracked().keys
        val connected = TraktAuth.isConnected
        _status.value = TraktSyncStatus(
            running = running,
            lastSyncAt = Hawk.get(KEY_LAST_SYNC, 0L).takeIf { it > 0 && connected },
            pending = ops.count { !it.blocked },
            blocked = ops.count { it.blocked },
            error = error ?: ops.firstOrNull { it.blocked }?.error,
            watchlistCount = if (connected) Hawk.get(KEY_WATCHLIST_COUNT, -1).takeIf { it >= 0 } else null,
            localOnly = if (connected && Hawk.contains(KEY_ACTIVITIES)) {
                ZhuijuFollowStore.all().count { it.key !in remote && it.key !in queued && it.key !in untracked }
            } else 0,
            pendingKeys = queued,
            blockedKeys = ops.filter { it.blocked }.map { it.canonicalKey }.toSet(),
            managedKeys = remote,
            untrackedKeys = if (connected) untracked else emptySet(),
        )
    }

}
