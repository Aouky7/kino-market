package com.github.tvbox.osc.mobile.ext.zhuiju

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Recommend
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.data.EpisodeMapper
import com.github.tvbox.osc.mobile.ext.zhuiju.data.PlaybackMarkGate
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMatchStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuNowPlaying
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlayRecord
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSourceSnapshot
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.RecommendScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.review.ui.DoubanReviewDetailScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.review.ui.DoubanReviewTab
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.RecommendSettingScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.RecommendStore
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPages
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.ZhuijuSettingsScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.follow.ZhuijuFollowTab
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.follow.ZhuijuTmdbPanel
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.week.ZhuijuWeekScreen
import com.github.tvbox.osc.mobile.extension.DeepLinkHandler
import com.github.tvbox.osc.mobile.extension.DetailTab
import com.github.tvbox.osc.mobile.extension.DoubanDataSource
import com.github.tvbox.osc.mobile.extension.ExtensionNavigator
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.ExtensionSettingsSearchLink
import com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.PlaySourcePreference
import com.github.tvbox.osc.mobile.extension.PlaybackListener
import com.github.tvbox.osc.mobile.extension.PlaybackProgress
import com.github.tvbox.osc.mobile.extension.SettingsEntry
import com.github.tvbox.osc.mobile.extension.TmdbAction
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.SettingsSearchFallbacks

/**
 * 追剧扩展：追更与剧评设置（Trakt 账号、剧评服务）、追剧推荐设置、推荐页、追更周历、详情页追更/剧评页签、TMDB 页追更/剧评面板。
 * 追更以 Trakt 账号为准（本机是离线缓存），没连 Trakt 时在本机照常使用；剧名海报剧照与兜底排期来自 TMDB。
 * 没装这个插件，界面插件里一个入口都没有。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        ZhuijuFollowStore.cleanupLegacy()
        TraktAuth.init()
        TraktSync.init()
        registry.doubanDataSource(object : DoubanDataSource {
            override val userAgent: String get() = DoubanLocal.USER_AGENT
            override suspend fun search(keyword: String, year: String?, isMovie: Boolean?, limit: Int) =
                DoubanLocal.search(keyword, year, isMovie, limit)
            override suspend fun subject(id: String, type: String?) = DoubanLocal.subject(id, type)
            override suspend fun trailers(id: String, type: String?) = DoubanLocal.trailers(id, type)
        })

        registry.page(ExtensionPage(ZhuijuPages.SETTINGS) { onBack ->
            val auth by TraktAuth.state.collectAsStateWithLifecycle()
            val sync by TraktSync.status.collectAsStateWithLifecycle()
            val available = when (auth) {
                is com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState.Connected ->
                    setOf("立即同步", "断开连接") + if (sync.localOnly > 0 && !sync.running) setOf("上传本机追更") else emptySet()
                is com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState.AwaitingBrowser -> setOf("粘贴授权链接")
                com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState.Disconnected,
                is com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState.Failed -> setOf("用设备码连接")
                else -> emptySet()
            }
            val fallbacks = (listOf("用设备码连接", "粘贴授权链接", "立即同步", "上传本机追更", "断开连接", "连接 Trakt") - available)
                .associateWith { "Trakt" }
            SettingsSearchFallbacks(fallbacks) { ZhuijuSettingsScreen(onBack = onBack) }
        })
        // 外部浏览器授权跳回：koreplay://trakt/callback?code=…&state=…
        registry.deepLink(DeepLinkHandler("trakt") { uri -> TraktAuth.handleCallback(uri) })
        registry.onAppStart {
            TraktSync.requestSync()
            ZhuijuMeta.requestRefresh()
        }

        registry.settingsEntry(
            SettingsEntry(
                id = "zhuiju.recommend",
                group = "个性化",
                title = "追剧推荐",
                icon = Icons.Rounded.Recommend,
                iconColor = SettingsTint.Amber,
                value = { if (RecommendStore.enabled) "已启用" else "未启用" },
                onClick = { it.openPage(ZhuijuPages.RECOMMEND_SETTING) },
            ).apply {
                searchLinks = listOf("启用剧集推荐", "绑定站源", "启动时显示推荐页", "布局风格")
                    .map { ExtensionSettingsSearchLink(it, "需先启用剧集推荐") }
            },
        )
        registry.settingsEntry(
            SettingsEntry(
                id = "zhuiju.settings",
                group = "服务与存储",
                title = "追更与剧评",
                icon = Icons.Rounded.EventAvailable,
                iconColor = SettingsTint.Red,
                order = -20,
                value = {
                    if (TraktAuth.isConnected) TraktAuth.user?.username?.takeIf { it.isNotBlank() } ?: "已连接 Trakt" else "未连接 Trakt"
                },
                onClick = { it.openPage(ZhuijuPages.SETTINGS) },
            ).apply {
                searchLinks = listOf("用设备码连接", "粘贴授权链接", "立即同步", "上传本机追更", "断开连接", "Trakt 中转地址")
                    .map { ExtensionSettingsSearchLink(it) } +
                    ExtensionSettingsSearchLink("连接 Trakt", "追更同步 登录授权", anchor = "Trakt")
            },
        )
        registry.page(ExtensionPage(ZhuijuPages.RECOMMEND_SETTING) { onBack ->
            val fallbacks = if (RecommendStore.enabled) emptyMap() else
                listOf("绑定站源", "启动时显示推荐页", "布局风格").associateWith { "启用剧集推荐" }
            SettingsSearchFallbacks(fallbacks) { RecommendSettingScreen(onBack = onBack) }
        })

        registry.navTab(
            NavTab(
                id = "zhuiju.recommend",
                label = "推荐",
                icon = Icons.Outlined.Recommend,
                activeIcon = Icons.Rounded.Recommend,
                order = 10,
                visible = { RecommendStore.enabled },
                openAtStartup = { RecommendStore.startupTab },
            ) { bottom ->
                val navigator = LocalExtensionNavigator.current
                RecommendScreen(
                    onOpenTmdbDetail = { tmdbId, isMovie -> navigator.openTmdbDetail(tmdbId, isMovie) },
                    onOpenSearch = navigator::openSearch,
                    bottomInset = PaddingValues(bottom = bottom),
                )
            },
        )
        registry.navTab(
            NavTab(
                id = "zhuiju.weekly",
                label = "周历",
                icon = Icons.Outlined.CalendarMonth,
                activeIcon = Icons.Rounded.CalendarMonth,
                order = 20,
                // 连了 Trakt，或者本机已有追更，就显示周历
                visible = { TraktAuth.isConnected || ZhuijuFollowStore.all().isNotEmpty() },
            ) { bottom ->
                val navigator = LocalExtensionNavigator.current
                ZhuijuWeekScreen(
                    onResume = { resume(navigator, it) },
                    onOpenTrakt = { navigator.openPage(ZhuijuPages.TRAKT) },
                    onOpenSearch = navigator::openSearch,
                    onOpenTmdb = { follow -> follow.tmdbInt?.let { navigator.openTmdbDetail(it, follow.isMovie) } ?: navigator.openSearch(follow.title) },
                    contentPadding = PaddingValues(bottom = bottom),
                )
            },
        )

        registry.detailTab(
            DetailTab(id = "zhuiju.follow", title = "追更", order = 10) { ctx -> ZhuijuFollowTab(ctx) },
        )
        registry.detailTab(
            DetailTab(id = "zhuiju.review", title = "剧评", order = 20) { ctx ->
                DoubanReviewTab(
                    title = ctx.title,
                    vodId = ctx.vodId,
                    year = ctx.year,
                    sourceKey = ctx.sourceKey,
                    isMovieHint = ctx.isMovieHint,
                    showKey = ctx.showKey,
                    onOpenReview = { review ->
                        ctx.showOverlay { dismiss ->
                            DoubanReviewDetailScreen(reviewId = review.id, preview = review, onBack = dismiss)
                        }
                    },
                )
            },
        )

        registry.tmdbAction(
            TmdbAction(id = "zhuiju.follow", label = "追更", icon = Icons.Rounded.EventAvailable, order = 10) { ctx -> ZhuijuTmdbPanel(ctx) }
                .apply { supportsSheetHeader = true },
        )
        registry.tmdbAction(
            TmdbAction(id = "zhuiju.review", label = "剧评", icon = Icons.Rounded.RateReview, order = 20) { ctx ->
                ReviewPanel(ctx)
            }.apply { supportsSheetHeader = true },
        )

        registry.playbackListener(PlaybackSync())

        // 追剧推荐绑定站源：TMDB 影片无关联站源时先在这个源里搜
        registry.playSource {
            RecommendStore.boundSourceKey.takeIf { it.isNotEmpty() }
                ?.let { PlaySourcePreference(it, RecommendStore.boundSourceName) }
        }
    }

    /** 追更周历「接着看」：绑定的源还在就直接开详情，否则跳搜索自动搜 */
    private fun resume(navigator: ExtensionNavigator, follow: ZhuijuFollow) {
        val target = follow.lastPlay ?: follow.bindings.firstOrNull()?.let {
            ZhuijuPlayRecord(
                vodId = it.vodId,
                vodName = it.vodName,
                vodPic = follow.poster,
                episodeIndex = null,
                playedAt = it.lastSeenAt,
                source = it.source,
            )
        }
        val sourceKey = target?.source?.sourceKey
        val sourceMissing = target == null || sourceKey.isNullOrEmpty() || target.vodId.isEmpty() ||
            com.github.tvbox.osc.api.ApiConfig.get().getSource(sourceKey) == null
        if (sourceMissing) {
            navigator.openSearch(follow.title)
        } else {
            navigator.openVod(sourceKey, target.vodId, target.vodName.ifEmpty { follow.title }, follow.poster)
        }
    }
}

/**
 * 播放 → 追更：已追更的剧把播放位置写进追更条目（周历里能接着看），
 * 对得上季/集号时播放达到 85% 或确认播完会自动标记看过（同步到 Trakt），对不上就不报（见 [EpisodeMapper]）。
 */
private class PlaybackSync : PlaybackListener {
    private var lastRecordAt = 0L
    private var lastRecordIdentity: String? = null
    private val markGate = PlaybackMarkGate()

    private fun shouldRecord(identity: String, now: Long, completed: Boolean): Boolean =
        synchronized(this) {
            if (!completed && identity == lastRecordIdentity &&
                now - lastRecordAt in 0 until 10_000L
            ) {
                return@synchronized false
            }
            lastRecordIdentity = identity
            lastRecordAt = now
            true
        }

    override fun onProgress(progress: PlaybackProgress) {
        if (progress.position <= 0) return
        val match = ZhuijuMatchStore.get(progress.sourceKey, progress.vodId)
        val follow = ZhuijuFollowStore.find(
            tmdbId = match?.tmdbId?.toString() ?: progress.tmdbId,
            isMovie = match?.isMovie,
            title = progress.title,
            sourceKey = progress.sourceKey,
            vodId = progress.vodId,
        ) ?: return
        val now = System.currentTimeMillis()
        val fraction = if (progress.duration > 0) (progress.position.toFloat() / progress.duration).coerceIn(0f, 1f) else 0f
        val tmdb = follow.tmdbInt
        // A progress response containing only season 3 is not evidence of a single-season show.
        val knownSeasons = tmdb?.let { ZhuijuMeta.cachedTv(it) }?.seasons.orEmpty()
            .map { it.seasonNumber }.filter { it > 0 }.toSet()
        val mapped = if (follow.isMovie) null else EpisodeMapper.map(
            episodeName = progress.episodeName,
            episodeIndex = progress.episodeIndex,
            selectedSeason = com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuSeasonHint(progress.title) ?: tmdb?.let { TmdbStore.selectedSeasonFor(it) },
            seasonCount = knownSeasons.maxOrNull(),
        )?.takeIf { knownSeasons.isEmpty() || it.season in knownSeasons }
        var isMarked = mapped != null && follow.progress.isWatched(mapped.season, mapped.episode)
        val crossed = markGate.crossed(
            mapped?.let { "${progress.sourceKey}:${progress.vodId}:${follow.key}:${it.season}:${it.episode}" },
            (progress.completed || fraction >= 0.85f) && progress.duration >= 60_000,
        )
        if (mapped != null && !isMarked && crossed) {
            ZhuijuFollowStore.setWatched(follow.key, mapped.season, listOf(mapped.episode), true)
            isMarked = true
        }
        ZhuijuNowPlaying.update(
            ZhuijuNowPlaying.State(
                followKey = follow.key,
                vodId = progress.vodId,
                sourceKey = progress.sourceKey,
                episodeText = progress.episodeName ?: progress.episodeIndex?.let { "第${it + 1}集" }.orEmpty(),
                season = mapped?.season,
                episode = mapped?.episode,
                fraction = fraction,
                marked = isMarked,
                at = now,
            ),
        )
        // 同一集进度最多每 10 秒记一次；换集和播完立即更新，避免连续追剧停在上一集。
        val recordIdentity = listOf(
            follow.key, progress.sourceKey, progress.vodId,
            progress.episodeName.orEmpty(), progress.episodeIndex?.toString().orEmpty(),
        ).joinToString("\u0000")
        if (!shouldRecord(recordIdentity, now, progress.completed)) return
        ZhuijuFollowStore.recordPlay(
            follow.key,
            ZhuijuPlayRecord(
                vodId = progress.vodId,
                vodName = progress.title,
                vodPic = progress.pic,
                episodeName = progress.episodeName,
                episodeIndex = progress.episodeIndex,
                playPosition = progress.position,
                totalDuration = progress.duration,
                source = ZhuijuSourceSnapshot(sourceName = progress.sourceName, sourceKey = progress.sourceKey),
                playedAt = now,
            ),
        )
    }
}

/** TMDB 页剧评面板：内容复用详情页剧评 tab，深色透明配色配玻璃面板 */
@Composable
private fun ReviewPanel(ctx: com.github.tvbox.osc.mobile.extension.TmdbPanelContext) {
    Column(Modifier.fillMaxSize()) {
        if (!ctx.hasSheetHeader) Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("剧评", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xEBFFFFFF))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = ctx.dismiss) {
                Icon(Icons.Rounded.Close, "关闭", tint = Color(0x8AFFFFFF), modifier = Modifier.size(20.dp))
            }
        }
        MaterialTheme(
            colorScheme = if (ctx.hasSheetHeader) MaterialTheme.colorScheme else darkColorScheme(
                background = Color.Transparent,
                surface = Color.Transparent,
                surfaceContainer = Color.Black.copy(alpha = 0.18f),
                surfaceContainerHighest = Color.Black.copy(alpha = 0.24f),
                surfaceContainerLow = Color.Black.copy(alpha = 0.12f),
                onSurface = Color.White,
                onSurfaceVariant = Color.White.copy(alpha = 0.66f),
                outlineVariant = Color.White.copy(alpha = 0.18f),
                primary = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current.dark,
            ),
        ) {
            DoubanReviewTab(
                title = ctx.title,
                vodId = ctx.vodId ?: "tmdb_${ctx.tmdbId}",
                year = ctx.year,
                sourceKey = ctx.sourceKey,
                isMovieHint = ctx.isMovie,
                showKey = "tmdb_panel_${ctx.tmdbId}",
                portraitSheet = ctx.hasSheetHeader,
                onOpenReview = { review ->
                    ctx.showOverlay { dismiss ->
                        DoubanReviewDetailScreen(reviewId = review.id, preview = review, onBack = dismiss)
                    }
                },
            )
        }
    }
}
