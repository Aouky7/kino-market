package com.github.tvbox.osc.mobile.ext.zhuiju.ui.follow

import android.widget.Toast
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuAiring
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuBinding
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMatchStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuSeasonHint
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuTitleVariants
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCandidate
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlatforms
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuNowPlaying
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuProgress
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSeasonProgress
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSourceSnapshot
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuAirPhrase
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCountdown
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.traktKey
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAvailability
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuImage
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPill
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPlatformBadge
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuStyle
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.zhuijuClickable
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbMovieDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.tmdb.TmdbTvDetail
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private sealed interface Resolve {
    data object Loading : Resolve
    data class Matched(val tmdbId: Int, val isMovie: Boolean) : Resolve
    data object NotMatched : Resolve
    data object NoTmdb : Resolve
}

/**
 * 追更卡：详情页「追更」页签和 TMDB 页「追更」面板共用。
 * 身份按可信度依次取：用户在这里手动选过的 → 已知 tmdbId → 本机追更 → TMDB 页已确认的匹配 →
 * 自动匹配（清洗标题、去结尾数字、主标题、原标题依次试）→ 都不行让用户手动搜。
 * 从站源进来的（有 vodId）随时能点「不是这部？」重新搜，选定的结果只给追更用。
 */
@Composable
fun ZhuijuFollowCard(
    title: String,
    year: String,
    vodId: String?,
    sourceKey: String?,
    isMovieHint: Boolean?,
    knownTmdbId: Int?,
    style: ZhuijuStyle,
    showKey: String,
    onConnectTrakt: (() -> Unit)?,
    allowSearch: Boolean = !vodId.isNullOrEmpty(),
) {
    var resolve by remember(showKey, knownTmdbId) { mutableStateOf<Resolve>(Resolve.Loading) }
    var searching by remember(showKey) { mutableStateOf(false) }

    LaunchedEffect(showKey, knownTmdbId) {
        ZhuijuMatchStore.get(sourceKey, vodId)?.let { resolve = Resolve.Matched(it.tmdbId, it.isMovie); return@LaunchedEffect }
        if (knownTmdbId != null && knownTmdbId > 0) {
            resolve = Resolve.Matched(knownTmdbId, isMovieHint ?: false)
            return@LaunchedEffect
        }
        val local = ZhuijuFollowStore.find(title = title, year = year, sourceKey = sourceKey, vodId = vodId, isMovie = isMovieHint)
        local?.tmdbInt?.let { resolve = Resolve.Matched(it, local.isMovie); return@LaunchedEffect }
        if (!TmdbApi.isConfigured) {
            resolve = Resolve.NoTmdb
            return@LaunchedEffect
        }
        if (!vodId.isNullOrEmpty()) {
            TmdbStore.getSavedMatch(sourceKey, vodId)?.let { resolve = Resolve.Matched(it.tmdbId, it.isMovie); return@LaunchedEffect }
        }
        val matched = ZhuijuMeta.autoMatch(title, year, isMovieHint)
        resolve = if (matched != null) Resolve.Matched(matched.first, matched.second) else Resolve.NotMatched
    }

    val current = resolve
    if (searching || current == Resolve.NotMatched) {
        SearchBlock(
            style = style,
            title = title,
            hint = if (current == Resolve.NotMatched) "没自动匹配到「$title」，在 Trakt 上搜一下" else "在 Trakt 上搜，选对应的剧",
            isMovieHint = isMovieHint,
            onCancel = if (current is Resolve.Matched) ({ searching = false }) else null,
            onPick = { picked ->
                ZhuijuMatchStore.save(sourceKey, vodId, ZhuijuMatchStore.Match(picked.tmdbId, picked.isMovie, picked.title))
                resolve = Resolve.Matched(picked.tmdbId, picked.isMovie)
                searching = false
            },
        )
        return
    }
    when (current) {
        Resolve.Loading -> LoadingBlock(style)
        Resolve.NoTmdb -> Notice(style, "追更资料来自 TMDB", "先在设置里配置 TMDB，才能匹配剧集、查看分季集数和排期。")
        Resolve.NotMatched -> Unit
        is Resolve.Matched -> key(showKey, current.tmdbId, current.isMovie) {
            FollowBody(
                tmdbId = current.tmdbId,
                isMovie = current.isMovie,
                fallbackTitle = title,
                year = year,
                vodId = vodId,
                sourceKey = sourceKey,
                style = style,
                showKey = showKey,
                canChange = allowSearch,
                onChange = { searching = true },
                onConnectTrakt = onConnectTrakt,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FollowBody(
    tmdbId: Int,
    isMovie: Boolean,
    fallbackTitle: String,
    year: String,
    vodId: String?,
    sourceKey: String?,
    style: ZhuijuStyle,
    showKey: String,
    canChange: Boolean,
    onChange: () -> Unit,
    onConnectTrakt: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val follows by ZhuijuFollowStore.follows.collectAsStateWithLifecycle()
    val sync by TraktSync.status.collectAsStateWithLifecycle()
    val auth by TraktAuth.state.collectAsStateWithLifecycle()
    val nowPlaying by ZhuijuNowPlaying.state.collectAsStateWithLifecycle()
    val connected = auth is TraktAuthState.Connected || TraktAuth.isConnected

    val follow = follows.firstOrNull { it.isMovie == isMovie && it.tmdbId == tmdbId.toString() }
        ?: follows.firstOrNull { f -> f.isMovie == isMovie && f.tmdbId == null && !vodId.isNullOrEmpty() && !sourceKey.isNullOrEmpty() && f.bindings.any { it.vodId == vodId && it.sourceKey == sourceKey } }

    // 本机按标题建的老条目：认出 tmdb 后换成 tmdb key
    LaunchedEffect(follow?.key, tmdbId) {
        if (follow != null && follow.tmdbId == null) ZhuijuFollowStore.rekey(follow.key, traktKey(tmdbId, isMovie), tmdbId.toString())
    }

    val tv by produceState<TmdbTvDetail?>(if (isMovie) null else ZhuijuMeta.cachedTv(tmdbId), tmdbId, isMovie) {
        if (!isMovie) value = ZhuijuMeta.tv(tmdbId)
    }
    val movie by produceState<TmdbMovieDetail?>(null, tmdbId, isMovie) {
        if (isMovie) value = runCatching { TmdbApi.getMovieDetail(tmdbId) }.getOrNull()
    }

    val displayTitle = follow?.title?.takeIf { it.isNotBlank() } ?: tv?.name ?: movie?.title ?: fallbackTitle
    val poster = follow?.poster?.takeIf { it.isNotEmpty() }
        ?: TmdbApi.getImageUrl(tv?.posterPath ?: movie?.posterPath, "w342")
    val seasons = tv?.seasons.orEmpty().filter { it.seasonNumber > 0 }.sortedBy { it.seasonNumber }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)

    // 季：下一集所在季 > TMDB 页选过的季 > 最新已开播的季
    var season by remember(showKey, tmdbId) { mutableIntStateOf(0) }
    LaunchedEffect(seasons.size, follow?.key) {
        if (season == 0 && seasons.isNotEmpty()) {
            val latestStarted = seasons.lastOrNull { s -> s.airDate?.let { runCatching { !LocalDate.parse(it.take(10)).isAfter(today) }.getOrNull() } == true }
            season = zhuijuSeasonHint(fallbackTitle)?.takeIf { n -> seasons.any { it.seasonNumber == n } }
                ?: follow?.progress?.next?.first?.takeIf { n -> seasons.any { it.seasonNumber == n } }
                ?: TmdbStore.selectedSeasonFor(tmdbId)?.takeIf { n -> seasons.any { it.seasonNumber == n } }
                ?: latestStarted?.seasonNumber
                ?: seasons.first().seasonNumber
        }
    }
    val seasonDetail by key(tmdbId, season) {
        produceState<TmdbSeasonDetail?>(ZhuijuMeta.cachedSeason(tmdbId, season)) {
            if (!isMovie && season > 0) value = ZhuijuMeta.season(tmdbId, season)
        }
    }

    fun binding(now: Long): List<ZhuijuBinding> =
        if (!vodId.isNullOrEmpty() && !sourceKey.isNullOrEmpty()) {
            listOf(ZhuijuBinding(sourceKey = sourceKey, vodId = vodId, vodName = fallbackTitle, source = ZhuijuSourceSnapshot(sourceKey = sourceKey), lastSeenAt = now))
        } else emptyList()

    fun ensureFollow(): ZhuijuFollow {
        follow?.let { return it }
        val now = System.currentTimeMillis()
        val counts = seasons.map { ZhuijuSeasonProgress(number = it.seasonNumber, aired = 0, total = it.episodeCount ?: 0) }
        val saved = ZhuijuFollowStore.upsert(
            ZhuijuFollow(
                key = traktKey(tmdbId, isMovie),
                title = displayTitle,
                year = (tv?.firstAirDate ?: movie?.releaseDate)?.take(4)?.takeIf { it.length == 4 } ?: year,
                poster = poster,
                backdrop = TmdbApi.getImageUrl(tv?.backdropPath ?: movie?.backdropPath, "w1280"),
                tmdbId = tmdbId.toString(),
                isMovie = isMovie,
                genres = (tv?.genres ?: movie?.genres).orEmpty().take(3).joinToString("/") { it.name },
                progress = ZhuijuProgress(seasons = counts),
                addedAt = now,
                updatedAt = now,
                bindings = binding(now),
            ),
        )
        ZhuijuMeta.refreshSoon(saved.key)
        return saved
    }

    fun toggleFollow() {
        if (follow != null) {
            val removed = ZhuijuFollowStore.tryRemoveLocal(follow.key)
            Toast.makeText(context, if (!removed) "未能保存取消操作" else if (connected) "本机已取消，等待 Trakt 确认" else "已取消追更", Toast.LENGTH_SHORT).show()
        } else {
            ensureFollow()
            Toast.makeText(context, if (connected) "已追更，会同步到 Trakt" else "已加入追更周历", Toast.LENGTH_SHORT).show()
        }
    }

    val progress = follow?.progress ?: ZhuijuProgress()
    val pending = follow != null && follow.key in sync.pendingKeys
    // 追更以 Trakt 为准：Trakt 没收录的剧拿不到可靠排期，不让追（连不上 Trakt 时不拦）
    val availability by produceState(TraktAvailability.Unknown, tmdbId, isMovie, connected, follow?.traktId) {
        value = when {
            !connected -> TraktAvailability.Unknown
            follow?.traktId != null -> TraktAvailability.Available
            else -> TraktSync.availability(tmdbId, isMovie)
        }
    }
    val untracked = connected && when (availability) {
        TraktAvailability.Missing -> true
        TraktAvailability.Available -> false
        TraktAvailability.Unknown -> traktKey(tmdbId, isMovie) in sync.untrackedKeys
    }

    Column(Modifier.fillMaxWidth()) {
        // ---------------------------------------------------------------- 剧目 + 追更按钮
        Row(verticalAlignment = Alignment.Top) {
            ZhuijuImage(poster, width = 68.dp, height = 100.dp, radius = 12.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    displayTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 18.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = style.textPrimary,
                )
                Spacer(Modifier.height(5.dp))
                val meta = listOfNotNull(
                    (tv?.firstAirDate ?: movie?.releaseDate)?.take(4)?.takeIf { it.length == 4 },
                    if (isMovie) "电影" else seasons.size.takeIf { it > 0 }?.let { "共 $it 季" },
                    tv?.numberOfEpisodes?.let { "$it 集" },
                    (tv?.genres ?: movie?.genres)?.take(2)?.joinToString("/") { it.name }?.takeIf { it.isNotEmpty() },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = style.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val platforms by produceState(follow?.platforms.orEmpty().ifEmpty { ZhuijuPlatforms.cached(tmdbId).orEmpty() }, tmdbId, isMovie) {
                    if (!isMovie && value.isEmpty()) value = ZhuijuPlatforms.get(tmdbId)
                }
                if (platforms.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        platforms.sortedBy { if (ZhuijuPlatforms.isStreaming(it.name)) 0 else 1 }.take(2).forEach { ZhuijuPlatformBadge(it, style.textSecondary, style.panelStrong, height = 20.dp) }
                    }
                }
                follow?.nextAiring(System.currentTimeMillis() - 3 * 3600_000L)?.let { next ->
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "${zhuijuAirPhrase(next, zone)} 更新 ${next.label(progress.seasonCount <= 1)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = style.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (untracked && follow == null) {
                        Text(
                            "无法追更",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = style.textMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(0.8.dp, style.hairline, RoundedCornerShape(50))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    } else {
                        ZhuijuPill(
                            text = if (follow != null) "已追更" else "追更",
                            style = style,
                            icon = if (follow != null) Icons.Rounded.Check else Icons.Rounded.Add,
                            filled = follow == null,
                            compact = true,
                            onClick = { toggleFollow() },
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            untracked -> "Trakt 未收录"
                            follow == null -> if (connected) "追更后同步到 Trakt" else ""
                            !connected -> "仅保存在本机"
                            follow.key in sync.blockedKeys -> "同步需处理"
                            pending -> "待同步"
                            sync.running -> "同步中"
                            sync.error != null -> "同步未确认"
                            follow.key !in sync.managedKeys -> "仅保存在本机"
                            else -> "已同步到 Trakt"
                        },
                        fontSize = 11.sp,
                        color = if (pending) style.accent else style.textMuted,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (canChange) {
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onChange).padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(14.dp), tint = style.textMuted)
                            Spacer(Modifier.width(3.dp))
                            Text("不是这部？", fontSize = 11.sp, color = style.textMuted)
                        }
                    }
                }
            }
        }

        if (untracked) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(style.panel)
                    .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Text("Trakt 没有收录这部剧", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = style.textPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "追更的排期和看到哪一集都以 Trakt 为准，没收录就拿不到可靠的播出时间，所以暂时不能追更。" +
                        if (canChange) "如果是匹配错了，点上面的「不是这部？」换一部。" else "",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = style.textSecondary,
                )
            }
        } else if (!isMovie) {
            // ---------------------------------------------------------------- 正在看
            val playing = nowPlaying?.takeIf { follow != null && it.followKey == follow.key && System.currentTimeMillis() - it.at < 10 * 60_000L }
            if (playing != null) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(style.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, modifier = Modifier.size(16.dp), tint = style.accent)
                    Spacer(Modifier.width(8.dp))
                    val label = if (playing.season != null && playing.episode != null) {
                        if (progress.seasonCount <= 1) "第 ${playing.episode} 集" else "第 ${playing.season} 季第 ${playing.episode} 集"
                    } else playing.episodeText
                    Text("正在看 $label · ${(playing.fraction * 100).toInt()}%", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = style.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            playing.marked -> "已标记看过"
                            playing.season == null || playing.episode == null -> "对不上集号，不会自动标记"
                            else -> "看到 85% 自动标记"
                        },
                        fontSize = 11.sp,
                        color = style.textMuted,
                    )
                }
            }

            // ---------------------------------------------------------------- 进度
            if (follow != null && progress.aired > 0) {
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(style.panelStrong)
                        .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("已看", fontSize = 12.sp, color = style.textMuted)
                        Spacer(Modifier.width(6.dp))
                        Text("${progress.completed}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = style.textPrimary)
                        Text(" / ${progress.aired} 集", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = style.textSecondary, modifier = Modifier.padding(bottom = 3.dp))
                        Spacer(Modifier.weight(1f))
                        progress.fraction?.let { Text("${(it * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = style.accent) }
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress.fraction ?: 0f },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = style.accent,
                        trackColor = style.hairline,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(10.dp))
                    val next = progress.next
                    val nextText = when {
                        progress.isCaughtUp -> {
                            val upcoming = follow.nextAiring(System.currentTimeMillis())
                            if (upcoming != null) "已追平 · 下一集 ${zhuijuAirPhrase(upcoming, zone)} 播出" else "已追平最新一集"
                        }
                        next == null -> "暂无下一集资料"
                        else -> {
                            val (s, e) = next
                            val air = follow.airs.firstOrNull { it.season == s && it.number == e }
                            val label = if (progress.seasonCount <= 1) "第 $e 集" else "第 $s 季第 $e 集"
                            when {
                                progress.isAired(s, e) -> "下一集：$label · 已播出，可以接着看"
                                air != null -> "下一集：$label · ${zhuijuAirPhrase(air, zone)} 播出"
                                else -> "下一集：$label"
                            }
                        }
                    }
                    Text(nextText, fontSize = 12.5.sp, color = style.textPrimary.copy(alpha = 0.86f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            // ---------------------------------------------------------------- 分季集格
            if (seasons.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons, key = { it.seasonNumber }) { s ->
                        val selected = s.seasonNumber == season
                        val sp = progress.season(s.seasonNumber)
                        val done = sp != null && sp.aired > 0 && sp.watched.count { it <= sp.aired } >= sp.aired
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .then(if (selected) Modifier.background(style.ink) else Modifier.border(0.8.dp, style.hairline, RoundedCornerShape(50)))
                                .clickable { season = s.seasonNumber }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (done) {
                                Icon(Icons.Rounded.Check, null, modifier = Modifier.size(13.dp), tint = if (selected) style.onInk else style.accent)
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                "第 ${s.seasonNumber} 季",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) style.onInk else style.textPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                val episodes = seasonDetail?.episodes.orEmpty().filter { (it.episodeNumber ?: 0) > 0 }
                val numbers = if (episodes.isNotEmpty()) episodes.mapNotNull { it.episodeNumber } else {
                    val count = progress.season(season)?.episodeCount ?: seasons.firstOrNull { it.seasonNumber == season }?.episodeCount ?: 0
                    (1..count).toList()
                }
                val airDates = episodes.associate { (it.episodeNumber ?: 0) to it.airDate?.let { d -> runCatching { LocalDate.parse(d.take(10)) }.getOrNull() } }
                fun isAired(n: Int): Boolean {
                    if (progress.isAired(season, n)) return true
                    val date = airDates[n] ?: return episodes.isEmpty() && (progress.season(season)?.aired ?: 0) >= n
                    return !date.isAfter(today)
                }

                if (numbers.isEmpty()) {
                    Text("这一季还没有分集信息", fontSize = 12.sp, color = style.textMuted)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        numbers.forEach { n ->
                            val watched = progress.isWatched(season, n)
                            val aired = isAired(n)
                            val isToday = airDates[n] == today
                            EpisodeCell(
                                number = n,
                                watched = watched,
                                aired = aired,
                                today = isToday,
                                style = style,
                                onClick = {
                                    if (!aired && !watched) {
                                        Toast.makeText(context, "第 $n 集还没播出", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val target = ensureFollow()
                                        ZhuijuFollowStore.toggleEpisode(target.key, season, n)
                                    }
                                },
                                onLongClick = {
                                    if (!aired) {
                                        Toast.makeText(context, "第 $n 集还没播出", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val target = ensureFollow()
                                        val tappedSeason = season
                                        val incomplete = seasons.any { it.seasonNumber < tappedSeason &&
                                            (target.progress.season(it.seasonNumber)?.aired ?: 0) == 0 }
                                        scope.launch {
                                            if (target.progress.aired == 0 || incomplete) ZhuijuMeta.refresh(target)
                                            // The user can switch seasons or cancel/re-follow while TMDB loads.
                                            if (ZhuijuFollowStore.byKey(target.key)?.addedAt != target.addedAt) return@launch
                                            ZhuijuFollowStore.markUpTo(target.key, tappedSeason, n)
                                            Toast.makeText(context, "已标记看到第 $n 集", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("点一下标记看过，长按标记看到这一集为止", fontSize = 11.sp, color = style.textMuted)
                }
            }

            // ---------------------------------------------------------------- 接下来 4 期
            val now = System.currentTimeMillis()
            val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val upcoming: List<ZhuijuAiring> = follow?.airs?.filter { it.airsAt >= startOfToday && (it.timeKnown.not() || it.airsAt >= now - 3 * 3600_000L) }?.take(4)
                ?.takeIf { it.isNotEmpty() }
                ?: seasonDetail?.episodes.orEmpty().mapNotNull { e ->
                    val date = e.airDate?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
                    if (date.isBefore(today)) return@mapNotNull null
                    ZhuijuAiring(season, e.episodeNumber ?: return@mapNotNull null, date.atStartOfDay(zone).toInstant().toEpochMilli(), false, e.name, ZhuijuAiring.SOURCE_TMDB)
                }.take(4)
            if (upcoming.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text("接下来", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = style.textMuted)
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(style.panel)
                        .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp),
                ) {
                    upcoming.forEachIndexed { index, air ->
                        if (index > 0) androidx.compose.material3.HorizontalDivider(thickness = 0.8.dp, color = style.divider)
                        val countdown = zhuijuCountdown(air, zone)
                        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                zhuijuAirPhrase(air, zone),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = style.textPrimary,
                                modifier = Modifier.width(96.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(air.code, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = style.textSecondary)
                                air.title?.let { Text(it, fontSize = 11.sp, color = style.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            Text(countdown, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = if (countdown == "今天") style.accent else style.textMuted)
                        }
                    }
                }
            }
        } else if (follow != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                if (connected) "电影追更会加到 Trakt 待看列表" else "电影追更保存在本机，连接 Trakt 后会加到待看列表",
                fontSize = 12.sp,
                color = style.textMuted,
            )
        }

        // ---------------------------------------------------------------- 连接 Trakt
        if (!connected && onConnectTrakt != null) {
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .border(0.8.dp, style.hairline, RoundedCornerShape(14.dp))
                    .clickable(onClick = onConnectTrakt)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CloudSync, null, modifier = Modifier.size(18.dp), tint = style.textSecondary)
                Spacer(Modifier.width(10.dp))
                Text("连接 Trakt，追更进度多设备同步", fontSize = 12.5.sp, color = style.textPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(18.dp), tint = style.textMuted)
            }
        }
    }
}

/** 集格：已看实心 / 未看描边 / 未播灰色 / 今天播出强调描边 */
@Composable
private fun EpisodeCell(
    number: Int,
    watched: Boolean,
    aired: Boolean,
    today: Boolean,
    style: ZhuijuStyle,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val background = when {
        watched -> style.accent
        aired -> Color.Transparent
        else -> style.panel
    }
    val border = when {
        today -> style.accent
        watched -> style.accent
        aired -> style.textMuted.copy(alpha = 0.6f)
        else -> style.hairline
    }
    val text = when {
        watched -> if (style.dark) Color(0xFF07131B) else Color.White
        aired -> style.textPrimary
        else -> style.textMuted.copy(alpha = 0.7f)
    }
    Box(
        Modifier
            .size(40.dp)
            .clip(shape)
            .background(background)
            .border(if (today) 1.6.dp else 0.9.dp, border, shape)
            .zhuijuClickable(onClick, onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("$number", fontSize = 13.sp, fontWeight = if (watched || today) FontWeight.ExtraBold else FontWeight.SemiBold, color = text)
    }
}

@Composable
private fun LoadingBlock(style: ZhuijuStyle) {
    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = style.textMuted)
    }
}

@Composable
private fun Notice(style: ZhuijuStyle, title: String, message: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = style.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 12.5.sp, lineHeight = 19.sp, color = style.textMuted, textAlign = TextAlign.Center)
    }
}

/**
 * 手动搜索，以 Trakt 为准：Trakt 搜得到的才列出来（追更的排期和进度都靠它），剧名、海报取 TMDB 中文资料。
 * 先用清洗过的标题搜，没结果自动换下一个候选名；候选名做成一排快捷词。连不上 Trakt 时退回 TMDB 搜索并提示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchBlock(
    style: ZhuijuStyle,
    title: String,
    hint: String,
    isMovieHint: Boolean?,
    onCancel: (() -> Unit)?,
    onPick: (ZhuijuCandidate) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val variants = remember(title) { zhuijuTitleVariants(title) }
    var query by remember(title) { mutableStateOf(variants.firstOrNull() ?: title) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<ZhuijuCandidate>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var fromTmdb by remember { mutableStateOf(false) }

    suspend fun fetch(text: String): List<ZhuijuCandidate> {
        val trakt = ZhuijuMeta.traktSearch(text, isMovieHint)
        fromTmdb = trakt == null
        return trakt ?: ZhuijuMeta.tmdbSearch(text, isMovieHint)
    }

    fun run(text: String = query) {
        val keyword = text.trim()
        if (keyword.isEmpty() || searching) return
        query = keyword
        searching = true
        scope.launch {
            results = fetch(keyword)
            searching = false
            searched = true
        }
    }

    LaunchedEffect(title) {
        searching = true
        // 第一个名字没结果就自动试下一个
        for (name in variants) {
            val found = fetch(name)
            if (found.isNotEmpty()) {
                query = name
                results = found
                break
            }
        }
        searching = false
        searched = true
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hint, fontSize = 12.5.sp, lineHeight = 18.sp, color = style.textMuted, modifier = Modifier.weight(1f))
            if (onCancel != null) {
                Text(
                    "取消",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = style.textPrimary,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onCancel).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            placeholder = { Text("剧名", fontSize = 13.sp) },
            trailingIcon = {
                if (searching) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = style.textMuted)
                else Icon(Icons.Rounded.Search, "搜索", tint = style.textSecondary, modifier = Modifier.clip(CircleShape).clickable { run() }.padding(6.dp))
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { run() }),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = style.textPrimary),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = style.textSecondary,
                unfocusedBorderColor = style.hairline,
                cursorColor = style.accent,
            ),
        )
        if (variants.size > 1) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                variants.forEach { name ->
                    val active = name == query
                    Text(
                        name,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) style.textPrimary else style.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .border(0.8.dp, if (active) style.textSecondary else style.hairline, RoundedCornerShape(50))
                            .clickable { run(name) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
        if (fromTmdb && searched) {
            Spacer(Modifier.height(10.dp))
            Text(
                "连不上 Trakt，下面是 TMDB 的结果。Trakt 没收录的剧选了也不能追更。",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = style.accent,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (searched && results.isEmpty() && !searching) {
            Text(
                if (fromTmdb) "没有搜到，换个名字试试（去掉后缀、季号或副标题）"
                else "Trakt 上没搜到。换个名字试试（去掉后缀、季号或副标题）；Trakt 没收录的剧暂时不能追更。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = style.textMuted,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        results.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPick(item) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZhuijuImage(item.poster, width = 44.dp, height = 64.dp, radius = 8.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = style.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        listOfNotNull(item.year.takeIf { it.isNotBlank() }, if (item.isMovie) "电影" else "剧集", item.subtitle).joinToString(" · "),
                        fontSize = 11.5.sp,
                        color = style.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = style.textMuted)
            }
        }
    }
}
