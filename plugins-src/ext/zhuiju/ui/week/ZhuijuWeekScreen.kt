package com.github.tvbox.osc.mobile.ext.zhuiju.ui.week

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuAirEntry
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuDayStat
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuShowDay
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuDayStats
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuDays
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuMonthGrid
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuNextUpdate
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuNotStarted
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuScheduleWindow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuShowDays
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuUpNext
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 页面数据：竖屏、横屏共用 */
private class WeekState(
    val today: LocalDate,
    val month: YearMonth,
    val selected: LocalDate,
    val stats: Map<LocalDate, ZhuijuDayStat>,
    val shows: List<ZhuijuShowDay>,
    val episodes: Int,
    val nextUpdate: ZhuijuAirEntry?,
    val unwatched: List<ZhuijuFollow>,
    val footer: String?,
    val empty: Boolean,
    val connected: Boolean,
    val followCount: Int,
)

/** 「还没看」默认露几部 */
private const val UNWATCHED_PREVIEW = 3

/**
 * 追更周历（底部 tab），一页到底：
 * 顶栏（标题、同步状态、刷新、全部追更）→ 月历（有更新的日子标集数）→ 选中那天按剧合并的更新卡 →
 * 「还没看」（已经播出还没看的剧，没有就不显示）。全部追更从顶栏打开底部面板。
 * 页面不铺底色、不做模糊背景，直接坐在壳子的壁纸 / 主题底上；横屏左月历、右当天更新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZhuijuWeekScreen(
    onResume: (ZhuijuFollow) -> Unit,
    onOpenTrakt: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenTmdb: (ZhuijuFollow) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val c = weekColors()
    val follows by ZhuijuFollowStore.follows.collectAsStateWithLifecycle()
    val syncStatus by TraktSync.status.collectAsStateWithLifecycle()
    val auth by TraktAuth.state.collectAsStateWithLifecycle()
    val metaRefreshing by ZhuijuMeta.refreshing.collectAsStateWithLifecycle()
    val connected = remember(auth) { TraktAuth.isConnected }
    val zone = remember { ZoneId.systemDefault() }
    // 跨过零点自动换「今天」
    val today by produceState(LocalDate.now(zone)) {
        while (true) {
            delay(60_000)
            val now = LocalDate.now(zone)
            if (now != value) value = now
        }
    }

    var monthKey by rememberSaveable { mutableLongStateOf(YearMonth.from(today).atDay(1).toEpochDay()) }
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var sheet by remember { mutableStateOf<Pair<ZhuijuFollow, ZhuijuAirEntry?>?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var unwatchedExpanded by rememberSaveable { mutableStateOf(false) }
    // 竖屏月历默认收起成一周，点把手展开整月
    var calendarExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        TraktSync.requestSync()
        ZhuijuMeta.requestRefresh()
    }

    val month = YearMonth.from(LocalDate.ofEpochDay(monthKey))
    val selected = LocalDate.ofEpochDay(selectedDay)
    val grid = remember(month) { zhuijuMonthGrid(month) }
    val days = remember(follows, grid) { zhuijuDays(follows, grid.first(), grid.size, zone) }
    val stats = remember(days) { zhuijuDayStats(days) }
    val (windowFrom, windowTo) = zhuijuScheduleWindow(today)
    val state = remember(follows, today, month, selected, days, connected) {
        val day = days.firstOrNull { it.date == selected } ?: zhuijuDays(follows, selected, 1, zone).first()
        WeekState(
            today = today,
            month = month,
            selected = selected,
            stats = stats,
            shows = zhuijuShowDays(day),
            episodes = day.entries.size,
            nextUpdate = zhuijuNextUpdate(follows, selected, zone),
            unwatched = zhuijuUpNext(follows) + zhuijuNotStarted(follows),
            footer = if (month.atEndOfMonth().isBefore(windowFrom) || month.atDay(1).isAfter(windowTo)) "排期只覆盖本月和接下来两个月" else null,
            empty = follows.isEmpty(),
            connected = connected,
            followCount = follows.size,
        )
    }

    val sync = when {
        !connected -> WeekSync(c.muted, "仅本机")
        syncStatus.running -> WeekSync(Color(0xFFFF9F0A), "同步中")
        syncStatus.blocked > 0 || syncStatus.error != null -> WeekSync(Color(0xFFFF453A), "同步失败")
        syncStatus.pending > 0 -> WeekSync(Color(0xFFFF9F0A), "待同步 ${syncStatus.pending}")
        syncStatus.lastSyncAt == null -> WeekSync(c.muted, "尚未同步")
        else -> WeekSync(Color(0xFF30D158), "已同步")
    }
    val refreshing = syncStatus.running || metaRefreshing
    val onRefresh = {
        TraktSync.requestSync(force = true)
        ZhuijuMeta.requestRefresh(force = true)
    }

    fun select(date: LocalDate) {
        selectedDay = date.toEpochDay()
        monthKey = YearMonth.from(date).atDay(1).toEpochDay()
    }

    fun changeMonth(delta: Int) {
        val target = month.plusMonths(delta.toLong())
        monthKey = target.atDay(1).toEpochDay()
        // 本月选今天，其他月选第一天有更新的日子
        val targetGrid = zhuijuMonthGrid(target)
        val firstWithEpisodes = zhuijuDays(follows, targetGrid.first(), targetGrid.size, zone)
            .firstOrNull { YearMonth.from(it.date) == target && it.entries.isNotEmpty() }?.date
        selectedDay = (if (target == YearMonth.from(today)) today else firstWithEpisodes ?: target.atDay(1)).toEpochDay()
    }

    val actions = remember {
        WeekActions(
            onResume = onResume,
            onMenu = { follow, entry -> sheet = follow to entry },
            onToggleWatched = { entry ->
                val watched = ZhuijuFollowStore.toggleEpisode(entry.follow.key, entry.airing.season, entry.airing.number)
                if (watched != null) Toast.makeText(context, if (watched) "已标记看过 ${entry.airing.code}" else "已取消看过 ${entry.airing.code}", Toast.LENGTH_SHORT).show()
            },
            onMarkNext = { follow ->
                ZhuijuFollowStore.byKey(follow.key)?.progress?.next?.let { next ->
                    ZhuijuFollowStore.setWatched(follow.key, next.first, listOf(next.second), true)
                    Toast.makeText(context, "已标记看过 S${next.first} · E${next.second}", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    val bottom = bottomNavClearance(contentPadding.calculateBottomPadding())

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val layout = windowLayout()
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().statusBarsPadding().tabContentPadding(),
        ) {
            val header: @Composable (Modifier, Boolean) -> Unit = { modifier, compact ->
                WeekHeader(
                    c, sync, refreshing, onSync = onOpenTrakt, onRefresh = onRefresh, modifier = modifier,
                    compact = compact, followCount = state.followCount, onAll = { showAll = true },
                )
            }
            if (layout.landscape && layout.widthDp >= 600) {
                Landscape(
                    c, state, bottom, layout.shortHeight, actions, header, unwatchedExpanded,
                    onExpand = { unwatchedExpanded = !unwatchedExpanded },
                    onSelect = ::select, onMonth = ::changeMonth, onToday = { select(today) }, onOpenTrakt = onOpenTrakt,
                )
            } else {
                Portrait(
                    c, state, bottom, actions, header, unwatchedExpanded,
                    onExpand = { unwatchedExpanded = !unwatchedExpanded },
                    calendarExpanded = calendarExpanded,
                    onToggleCalendar = { calendarExpanded = !calendarExpanded },
                    onWeek = { delta -> select(selected.plusWeeks(delta.toLong())) },
                    onSelect = ::select, onMonth = ::changeMonth, onToday = { select(today) }, onOpenTrakt = onOpenTrakt,
                )
            }
        }

        if (showAll) {
            AllFollowsSheet(
                follows = follows,
                zone = zone,
                today = today,
                onDismiss = { showAll = false },
                actions = WeekActions(
                    onResume = { showAll = false; onResume(it) },
                    onMenu = { follow, entry -> showAll = false; sheet = follow to entry },
                    onToggleWatched = actions.onToggleWatched,
                    onMarkNext = actions.onMarkNext,
                ),
            )
        }

        sheet?.let { (follow, entry) ->
            // 打开期间列表刷新了：用最新的条目
            val latest = follows.firstOrNull { it.key == follow.key } ?: follow
            WeekActionSheet(
                follow = latest,
                entry = entry?.copy(follow = latest),
                onDismiss = { sheet = null },
                actions = actions,
                onOpenSearch = onOpenSearch,
                onOpenTmdb = onOpenTmdb,
            )
        }
    }
}

// ---------------------------------------------------------------- 竖屏

@Composable
private fun Portrait(
    c: WeekColors,
    state: WeekState,
    bottom: Dp,
    actions: WeekActions,
    header: @Composable (Modifier, Boolean) -> Unit,
    unwatchedExpanded: Boolean,
    onExpand: () -> Unit,
    calendarExpanded: Boolean,
    onToggleCalendar: () -> Unit,
    onWeek: (Int) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onMonth: (Int) -> Unit,
    onToday: () -> Unit,
    onOpenTrakt: () -> Unit,
) {
    val listState = rememberLazyListState()
    NavigationScrollToTop(listState)
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") { header(Modifier.padding(start = 6.dp, top = 14.dp, bottom = 2.dp), false) }
        if (state.empty) {
            item(key = "empty") { EmptyFollows(c, state.connected, onOpenTrakt) }
            return@LazyColumn
        }
        item(key = "calendar") {
            MonthCalendar(
                c, state.month, state.today, state.selected, state.stats, cell = 54.dp,
                onSelect = onSelect, onMonth = onMonth, onToday = onToday, footer = state.footer,
                collapsed = !calendarExpanded, onToggle = onToggleCalendar, onWeek = onWeek,
            )
        }
        item(key = "day-title") {
            DayTitle(c, state.selected, state.today, state.shows.size, state.episodes, Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp))
        }
        dayItems(c, state, actions, onSelect)
        unwatchedItems(c, state, actions, unwatchedExpanded, onExpand)
    }
}

private fun LazyListScope.dayItems(c: WeekColors, state: WeekState, actions: WeekActions, onSelect: (LocalDate) -> Unit) {
    if (state.shows.isEmpty()) {
        item(key = "day-empty") { EmptyDayCard(c, state.nextUpdate, onSelect) }
    } else {
        items(state.shows, key = { "d" + it.key }) { ShowDayCard(c, it, actions) }
    }
}

/** 还没看：已播出未看的剧，默认露 3 部，多了可以展开 */
private fun LazyListScope.unwatchedItems(c: WeekColors, state: WeekState, actions: WeekActions, expanded: Boolean, onExpand: () -> Unit) {
    if (state.unwatched.isEmpty()) return
    item(key = "uw-title") { SectionLabel(c, "还没看", "${state.unwatched.size} 部", Modifier.padding(start = 2.dp, top = 16.dp)) }
    val shown = if (expanded) state.unwatched else state.unwatched.take(UNWATCHED_PREVIEW)
    items(shown, key = { "u" + it.key }) { UpNextCard(c, it, actions) }
    if (state.unwatched.size > UNWATCHED_PREVIEW) {
        item(key = "uw-more") { MoreButton(c, if (expanded) "收起" else "展开其余 ${state.unwatched.size - UNWATCHED_PREVIEW} 部", onExpand) }
    }
}

@Composable
private fun MoreButton(c: WeekColors, text: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.secondary,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(c.fill).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        )
    }
}

// ---------------------------------------------------------------- 横屏

/** 横屏：顶栏一行；左边月历，右边当天更新 + 还没看，各自滚动 */
@Composable
private fun Landscape(
    c: WeekColors,
    state: WeekState,
    bottom: Dp,
    shortHeight: Boolean,
    actions: WeekActions,
    header: @Composable (Modifier, Boolean) -> Unit,
    unwatchedExpanded: Boolean,
    onExpand: () -> Unit,
    onSelect: (LocalDate) -> Unit,
    onMonth: (Int) -> Unit,
    onToday: () -> Unit,
    onOpenTrakt: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        header(Modifier.padding(start = 4.dp, top = if (shortHeight) 8.dp else 14.dp, bottom = if (shortHeight) 8.dp else 12.dp), true)
        if (state.empty) {
            Box(Modifier.fillMaxSize().padding(bottom = bottom), contentAlignment = Alignment.TopCenter) {
                EmptyFollows(c, state.connected, onOpenTrakt, Modifier.width(520.dp))
            }
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val left = (maxWidth * 0.42f).coerceIn(300.dp, 440.dp)
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(left)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = bottom + 16.dp),
                ) {
                    MonthCalendar(
                        c, state.month, state.today, state.selected, state.stats,
                        cell = if (shortHeight) 40.dp else 50.dp,
                        onSelect = onSelect, onMonth = onMonth, onToday = onToday, footer = state.footer,
                    )
                }
                Spacer(Modifier.width(20.dp))
                val listState = rememberLazyListState()
                NavigationScrollToTop(listState)
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = bottom + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "day-title") {
                        DayTitle(c, state.selected, state.today, state.shows.size, state.episodes, Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp))
                    }
                    dayItems(c, state, actions, onSelect)
                    unwatchedItems(c, state, actions, unwatchedExpanded, onExpand)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 全部追更

/** 全部追更：按下次更新排，没排期的放后面；点一下接着看，长按出操作 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllFollowsSheet(
    follows: List<ZhuijuFollow>,
    zone: ZoneId,
    today: LocalDate,
    onDismiss: () -> Unit,
    actions: WeekActions,
) {
    val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val next = remember(follows, today) {
        follows.associate { f ->
            f.key to f.airs.filter { it.airsAt >= startOfToday }.minByOrNull { it.airsAt }
                ?.let { ZhuijuAirEntry(f, it, Instant.ofEpochMilli(it.airsAt).atZone(zone)) }
        }
    }
    val scheduled = follows.mapNotNull { f -> next[f.key]?.let { f to it } }.sortedBy { it.second.airing.airsAt }
    val unscheduled = follows.filter { next[it.key] == null }.sortedBy { it.title }
    BaseThemeOverlay {
        val c = weekColors()
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            LazyColumn(
                Modifier.fillMaxWidth().navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "title") {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                        Text("全部追更", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = c.text)
                        Spacer(Modifier.width(8.dp))
                        Text("${follows.size} 部", fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                if (scheduled.isNotEmpty()) {
                    item(key = "sec-s") { SectionLabel(c, "近期更新", "${scheduled.size} 部", Modifier.padding(top = 4.dp)) }
                    items(scheduled, key = { "s" + it.first.key }) { (follow, air) -> FollowRow(c, follow, air, actions) }
                }
                if (unscheduled.isNotEmpty()) {
                    item(key = "sec-n") { SectionLabel(c, "暂无排期", "${unscheduled.size} 部", Modifier.padding(top = 10.dp)) }
                    items(unscheduled, key = { "n" + it.key }) { FollowRow(c, it, null, actions) }
                }
            }
        }
    }
}
