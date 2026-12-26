package com.github.tvbox.osc.mobile.ext.zhuiju.ui.week

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuAirEntry
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuDayStat
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuShowDay
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuAirPhrase
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuMonthGrid
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuMonthTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuWeekdayLabel
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPicture
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPlatformBadge
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.zhuijuClickable
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.zhuijuOpenUrl
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.zhuijuTraktUrl
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsOnWallpaper
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperCardBorder
import java.time.LocalDate
import java.time.YearMonth

/**
 * 周历配色：全部取自当前主题，和设置页、资源库同一套卡片语言。
 * 壁纸模式下主题的 surface 是透明的，页面不铺任何底，直接露出壳子壁纸；卡片靠淡叠色 + 细描边分层。
 */
internal data class WeekColors(
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val faint: Color,
    val card: Color,
    val border: Color,
    val fill: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onWallpaper: Boolean,
)

@Composable
internal fun weekColors(): WeekColors {
    val scheme = MaterialTheme.colorScheme
    val onWallpaper = settingsOnWallpaper()
    val accent = settingsAccent()
    return WeekColors(
        text = scheme.onSurface,
        secondary = scheme.onSurfaceVariant,
        muted = scheme.onSurfaceVariant.copy(alpha = 0.72f),
        faint = scheme.onSurface.copy(alpha = 0.28f),
        card = if (onWallpaper) scheme.onSurface.copy(alpha = 0.06f) else scheme.surfaceContainer,
        border = if (onWallpaper) wallpaperCardBorder() else Color.Transparent,
        fill = scheme.onSurface.copy(alpha = if (onWallpaper) 0.08f else 0.06f),
        accent = accent,
        onAccent = if (accent.luminance() > 0.55f) Color(0xFF101114) else Color.White,
        accentSoft = accent.copy(alpha = if (onWallpaper) 0.16f else 0.11f),
        onWallpaper = onWallpaper,
    )
}

/** 等宽数字 */
@Composable
internal fun tabular(): TextStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")

internal val CardShape = RoundedCornerShape(20.dp)

internal fun Modifier.weekCard(c: WeekColors, shape: RoundedCornerShape = CardShape): Modifier =
    this.clip(shape).background(c.card).then(if (c.border != Color.Transparent) Modifier.border(1.dp, c.border, shape) else Modifier)

// ---------------------------------------------------------------- 顶栏

/** 同步状态：已同步 / 同步中 / 待同步 / 同步失败 / 仅本机 */
internal data class WeekSync(val color: Color, val text: String)

@Composable
internal fun WeekHeader(
    c: WeekColors,
    sync: WeekSync,
    refreshing: Boolean,
    onSync: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    followCount: Int = 0,
    onAll: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("追更", fontSize = if (compact) 26.sp else 32.sp, fontWeight = FontWeight.ExtraBold, color = c.text, letterSpacing = (-0.6).sp)
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(c.fill)
                .clickable(onClick = onSync)
                .padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(sync.color))
            Spacer(Modifier.width(6.dp))
            Text(sync.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.secondary, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(c.fill).clickable(enabled = !refreshing, onClick = onRefresh),
            contentAlignment = Alignment.Center,
        ) {
            if (refreshing) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = c.secondary)
            else Icon(Icons.Rounded.Refresh, "刷新", modifier = Modifier.size(18.dp), tint = c.secondary)
        }
        if (onAll != null && followCount > 0) {
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.fill)
                    .clickable(onClick = onAll)
                    .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("全部 $followCount", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.text, style = tabular())
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(16.dp), tint = c.secondary)
            }
        }
    }
}

// ---------------------------------------------------------------- 月历

/**
 * 月历卡：有更新的日子是淡色方块 + 「N集」小胶囊（全看过的变成灰色对勾），今天实心强调色，选中描边。
 * [cell] 是格子高度：竖屏 54dp，横屏手机 40dp。
 * [collapsed] 时只露选中那一周（左右箭头按周翻），底部把手展开整月；[onToggle] 为空时不能收起（横屏）。
 */
@Composable
internal fun MonthCalendar(
    c: WeekColors,
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    stats: Map<LocalDate, ZhuijuDayStat>,
    cell: Dp,
    onSelect: (LocalDate) -> Unit,
    onMonth: (Int) -> Unit,
    onToday: () -> Unit,
    modifier: Modifier = Modifier,
    footer: String? = null,
    collapsed: Boolean = false,
    onToggle: (() -> Unit)? = null,
    onWeek: ((Int) -> Unit)? = null,
) {
    val weeks = zhuijuMonthGrid(month).chunked(7)
    val shown = if (collapsed) listOf(weeks.firstOrNull { selected in it } ?: weeks.first()) else weeks
    val compact = cell < 48.dp
    Column(
        modifier
            .fillMaxWidth()
            .weekCard(c, RoundedCornerShape(24.dp))
            .animateContentSize()
            .padding(start = 12.dp, end = 12.dp, top = if (compact) 10.dp else 14.dp, bottom = if (onToggle != null) 0.dp else if (compact) 10.dp else 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = if (compact) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                zhuijuMonthTitle(month),
                fontSize = if (compact) 18.sp else 21.sp,
                fontWeight = FontWeight.Bold,
                color = c.text,
                style = tabular(),
                modifier = if (onToggle != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle) else Modifier,
            )
            Spacer(Modifier.weight(1f))
            if (selected != today) {
                Text(
                    "今天",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.accent,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onToday).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            val step: (Int) -> Unit = { delta -> if (collapsed && onWeek != null) onWeek(delta) else onMonth(delta) }
            RoundButton(c, Icons.AutoMirrored.Rounded.KeyboardArrowLeft, if (collapsed) "上一周" else "上个月", compact) { step(-1) }
            Spacer(Modifier.width(8.dp))
            RoundButton(c, Icons.AutoMirrored.Rounded.KeyboardArrowRight, if (collapsed) "下一周" else "下个月", compact) { step(1) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 6.dp)) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, label ->
                Text(
                    label,
                    fontSize = 12.sp,
                    color = if (i >= 5) c.muted else c.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        shown.forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    // 收起时这一周可能跨月：两边的日子照常显示、能点
                    DayCell(c, date, if (collapsed) YearMonth.from(date) else month, today, selected, stats[date], cell, Modifier.weight(1f)) { onSelect(date) }
                }
            }
        }
        if (footer != null && !collapsed) {
            Text(footer, fontSize = 11.sp, color = c.muted, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
        }
        if (onToggle != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggle)
                    .padding(top = 2.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (collapsed) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                        if (collapsed) "展开月历" else "收起月历",
                        tint = c.muted,
                        modifier = Modifier.size(22.dp),
                    )
                    if (collapsed) {
                        val count = weeks.flatten().filter { YearMonth.from(it) == month }.sumOf { stats[it]?.episodes ?: 0 }
                        if (count > 0) Text("本月 $count 集", fontSize = 11.5.sp, color = c.muted, style = tabular())
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(c: WeekColors, icon: ImageVector, label: String, compact: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(if (compact) 32.dp else 38.dp).clip(CircleShape).background(c.fill).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = c.text, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun DayCell(
    c: WeekColors,
    date: LocalDate,
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    stat: ZhuijuDayStat?,
    height: Dp,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val inMonth = YearMonth.from(date) == month
    val isToday = date == today
    val isSelected = date == selected
    val small = height < 48.dp
    val shape = RoundedCornerShape(if (small) 12.dp else 16.dp)
    val bg = when {
        isToday && inMonth -> c.accent
        stat != null && inMonth -> c.accentSoft
        else -> Color.Transparent
    }
    Column(
        modifier
            .height(height)
            .clip(shape)
            .background(bg)
            .then(if (isSelected && !isToday && inMonth) Modifier.border(1.5.dp, c.accent, shape) else Modifier)
            .clickable(enabled = inMonth, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "${date.dayOfMonth}",
            fontSize = if (small) 15.sp else 18.sp,
            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !inMonth -> c.faint
                isToday -> c.onAccent
                else -> c.text
            },
            style = tabular(),
        )
        if (stat != null && inMonth) {
            val done = stat.unwatched == 0
            Spacer(Modifier.height(if (small) 1.dp else 3.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            isToday -> c.onAccent
                            done -> c.fill
                            else -> c.accent
                        },
                    )
                    .padding(horizontal = 6.dp, vertical = if (small) 0.dp else 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (done) {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(10.dp), tint = if (isToday) c.accent else c.secondary)
                    Spacer(Modifier.width(1.dp))
                }
                Text(
                    "${stat.episodes}集",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isToday -> c.accent
                        done -> c.secondary
                        else -> c.onAccent
                    },
                    style = tabular(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 卡片

/** 选中日子的标题：11月26日 今天 · 周四            2 部 · 3 集 */
@Composable
internal fun DayTitle(c: WeekColors, date: LocalDate, today: LocalDate, shows: Int, episodes: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        val weekday = zhuijuWeekdayLabel(date)
        Text("${date.monthValue}月${date.dayOfMonth}日", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = c.text, style = tabular())
        Spacer(Modifier.width(8.dp))
        Text(
            when (date) {
                today -> "今天 · $weekday"
                today.plusDays(1) -> "明天 · $weekday"
                today.minusDays(1) -> "昨天 · $weekday"
                else -> weekday
            },
            fontSize = 13.sp,
            color = if (date == today) c.accent else c.secondary,
            fontWeight = if (date == today) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        Spacer(Modifier.weight(1f))
        if (episodes > 0) {
            Text(if (shows == episodes) "$episodes 集" else "$shows 部 · $episodes 集", fontSize = 12.5.sp, color = c.muted, style = tabular(), modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

/**
 * 一天里一部剧的更新：海报 + 剧名 / 播出平台 + 年份类型 + 当天更新的几集（点一下标记看过）和播出时刻 + 追更进度。
 * 点卡片接着看，长按出操作。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShowDayCard(c: WeekColors, day: ZhuijuShowDay, actions: WeekActions, modifier: Modifier = Modifier) {
    val follow = day.follow
    val progress = follow.progress
    val single = progress.seasonCount <= 1
    Row(
        modifier
            .fillMaxWidth()
            .weekCard(c)
            .zhuijuClickable(onClick = { actions.onResume(follow) }, onLongClick = { actions.onMenu(follow, day.entries.firstOrNull()) })
            .padding(12.dp),
    ) {
        ZhuijuPicture(follow.poster, Modifier.width(76.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            // 剧名独占一行，最多两行，不和任何角标抢宽度
            Text(
                follow.title,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = c.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            // 第二行：播出平台台标 + 年份 · 季数 · 类型
            Row(verticalAlignment = Alignment.CenterVertically) {
                follow.platforms.sortedBy { if (com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlatforms.isStreaming(it.name)) 0 else 1 }.take(2).forEach {
                    ZhuijuPlatformBadge(it, c.secondary, c.fill, height = 18.dp)
                    Spacer(Modifier.width(6.dp))
                }
                val meta = listOfNotNull(
                    follow.year.takeIf { it.isNotBlank() },
                    progress.seasonCount.takeIf { it > 1 }?.let { "$it 季" },
                    follow.genres.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, fontSize = 12.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            val title = day.entries.singleOrNull()?.airing?.title
            if (!title.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(title, fontSize = 12.5.sp, color = c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    day.entries.forEach { entry -> EpisodeChip(c, entry, single) { actions.onToggleWatched(entry) } }
                    badgeOf(day)?.let { (text, color) ->
                        Text(
                            text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = color,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 5.dp),
                        )
                    }
                }
                day.timeText?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        it,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (day.allWatched) c.muted else c.text,
                        style = tabular(),
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            if (progress.aired > 0) {
                Spacer(Modifier.height(10.dp))
                ProgressLine(c, progress.fraction ?: 0f, "已看 ${progress.completed}/${progress.aired}")
            }
        }
    }
}

private fun badgeOf(day: ZhuijuShowDay): Pair<String, Color>? {
    val first = day.entries.first()
    return when {
        day.entries.any { it.isFinale } -> "季终" to Color(0xFFE5484D)
        first.isPremiere -> (if (first.airing.season <= 1) "首播" else "新季") to Color(0xFFE38A00)
        else -> null
    }
}

/** 集号胶囊：E15 / S2 · E5；看过是灰底对勾，未看是强调色描边圆圈。点一下切换 */
@Composable
internal fun EpisodeChip(c: WeekColors, entry: ZhuijuAirEntry, single: Boolean, onClick: () -> Unit) {
    val watched = entry.watched
    val label = if (single) "E${entry.airing.number}" else "S${entry.airing.season} · E${entry.airing.number}"
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (watched) c.fill else Color.Transparent)
            .border(1.dp, if (watched) Color.Transparent else c.accent.copy(alpha = 0.55f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            if (watched) "已看" else "标记已看",
            modifier = Modifier.size(13.dp),
            tint = if (watched) c.secondary else c.accent,
        )
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (watched) c.muted else c.text, style = tabular())
    }
}

@Composable
internal fun ProgressLine(c: WeekColors, fraction: Float, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.fill)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.accent))
        }
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 11.5.sp, color = c.muted, style = tabular())
    }
}

/** 待看：海报 + 下一集（已播 / 什么时候播）+ 进度；右边「标记看过」「接着看」 */
@Composable
internal fun UpNextCard(c: WeekColors, follow: ZhuijuFollow, actions: WeekActions, modifier: Modifier = Modifier) {
    val progress = follow.progress
    val next = progress.next
    val single = progress.seasonCount <= 1
    val nextLabel = next?.let { if (single) "第 ${it.second} 集" else "第 ${it.first} 季第 ${it.second} 集" }
    val air = next?.let { n -> follow.airs.firstOrNull { it.season == n.first && it.number == n.second } }
    val aired = next != null && progress.isAired(next.first, next.second)
    val status = when {
        next == null -> "已追平"
        aired -> "下一集 $nextLabel · 已播出"
        air != null -> "下一集 $nextLabel · ${zhuijuAirPhrase(air)}"
        else -> "下一集 $nextLabel"
    }
    Row(
        modifier
            .fillMaxWidth()
            .weekCard(c)
            .zhuijuClickable(onClick = { actions.onResume(follow) }, onLongClick = { actions.onMenu(follow, null) })
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZhuijuPicture(follow.poster, Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(follow.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(status, fontSize = 12.5.sp, color = if (aired) c.accent else c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (progress.aired > 0) {
                Spacer(Modifier.height(9.dp))
                ProgressLine(c, progress.fraction ?: 0f, "${progress.completed}/${progress.aired}")
            }
        }
        Spacer(Modifier.width(12.dp))
        if (aired) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).border(1.dp, c.faint, CircleShape).clickable { actions.onMarkNext(follow) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, "标记下一集看过", tint = c.secondary, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(8.dp))
        }
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(c.accent).clickable { actions.onResume(follow) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.PlayArrow, "接着看", tint = c.onAccent, modifier = Modifier.size(22.dp)) }
    }
}

/** 追更列表的一行：海报 + 剧名 + 下次更新 / 暂无排期 + 已看集数 */
@Composable
internal fun FollowRow(c: WeekColors, follow: ZhuijuFollow, nextAir: ZhuijuAirEntry?, actions: WeekActions, modifier: Modifier = Modifier) {
    val progress = follow.progress
    val single = progress.seasonCount <= 1
    val status = when {
        follow.isMovie -> "电影"
        nextAir != null -> "${zhuijuAirPhrase(nextAir.local, nextAir.airing.timeKnown)} 更新 " +
            if (single) "E${nextAir.airing.number}" else "S${nextAir.airing.season} · E${nextAir.airing.number}"
        progress.isCaughtUp -> "已追平 · 暂无排期"
        else -> "暂无排期"
    }.let { text -> follow.platforms.firstOrNull()?.let { "${it.name} · $text" } ?: text }
    Row(
        modifier
            .fillMaxWidth()
            .weekCard(c)
            .zhuijuClickable(onClick = { actions.onResume(follow) }, onLongClick = { actions.onMenu(follow, null) })
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZhuijuPicture(follow.poster, Modifier.width(46.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(follow.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(status, fontSize = 12.5.sp, color = if (nextAir != null) c.secondary else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (progress.aired > 0) {
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("${progress.completed}/${progress.aired}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.text, style = tabular())
                Text("已看", fontSize = 10.5.sp, color = c.muted)
            }
        }
    }
}

@Composable
internal fun SectionLabel(c: WeekColors, text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.secondary)
        Spacer(Modifier.weight(1f))
        if (trailing != null) Text(trailing, fontSize = 12.sp, color = c.muted, style = tabular())
    }
}

/** 这天没有更新：提示下一次更新，点一下跳过去 */
@Composable
internal fun EmptyDayCard(c: WeekColors, next: ZhuijuAirEntry?, onJump: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().weekCard(c).padding(vertical = 26.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("这天没有更新", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.secondary)
        if (next != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                "下次更新：${next.date.monthValue}月${next.date.dayOfMonth}日 · ${next.follow.title}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onJump(next.date) }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** 一部追更都没有 */
@Composable
internal fun EmptyFollows(c: WeekColors, connected: Boolean, onOpenTrakt: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().weekCard(c, RoundedCornerShape(24.dp)).padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.CalendarMonth, null, modifier = Modifier.size(40.dp), tint = c.muted)
        Spacer(Modifier.height(14.dp))
        Text("还没有追更的剧", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.text)
        Spacer(Modifier.height(8.dp))
        Text(
            if (connected) "在剧集详情页的「追更」里添加，或者在 Trakt 上把剧加进待看，这里会按日历排好每一集。"
            else "在剧集详情页的「追更」里添加，这里会按日历排好每一集。连接 Trakt 后，追更和看到哪一集在所有设备上保持一致。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = c.secondary,
            textAlign = TextAlign.Center,
        )
        if (!connected) {
            Spacer(Modifier.height(18.dp))
            Text(
                "连接 Trakt",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = c.onAccent,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(c.accent).clickable(onClick = onOpenTrakt).padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
internal fun EmptyNote(c: WeekColors, text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().weekCard(c).padding(vertical = 28.dp, horizontal = 20.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 13.5.sp, color = c.secondary, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- 操作

/** 周历里所有卡片共用的操作 */
internal class WeekActions(
    val onResume: (ZhuijuFollow) -> Unit,
    val onMenu: (ZhuijuFollow, ZhuijuAirEntry?) -> Unit,
    val onToggleWatched: (ZhuijuAirEntry) -> Unit,
    val onMarkNext: (ZhuijuFollow) -> Unit,
)

/** 长按操作：接着看 / 标记已看 / 换站源 / 剧集资料 / 在 Trakt 打开 / 取消追更 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeekActionSheet(
    follow: ZhuijuFollow,
    entry: ZhuijuAirEntry?,
    onDismiss: () -> Unit,
    actions: WeekActions,
    onOpenSearch: (String) -> Unit,
    onOpenTmdb: (ZhuijuFollow) -> Unit,
) {
    val context = LocalContext.current
    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ZhuijuPicture(follow.poster, Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(follow.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = entry?.let { "${zhuijuAirPhrase(it.local, it.airing.timeKnown)} · ${it.airing.label(follow.progress.seasonCount <= 1)}" }
                            ?: follow.progress.aired.takeIf { it > 0 }?.let { "已看 ${follow.progress.completed}/$it 集" }
                        if (sub != null) Text(sub, fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                SheetRow(Icons.Rounded.PlayCircle, "接着看", scheme.primary) { onDismiss(); actions.onResume(follow) }
                if (entry != null) {
                    SheetRow(if (entry.watched) Icons.Rounded.RadioButtonUnchecked else Icons.Rounded.CheckCircle, if (entry.watched) "取消已看" else "标记已看") {
                        onDismiss(); actions.onToggleWatched(entry)
                    }
                } else if (follow.progress.nextIsAired) {
                    val next = follow.progress.next
                    SheetRow(Icons.Rounded.CheckCircle, "标记下一集已看" + (next?.let { "（S${it.first} · E${it.second}）" } ?: "")) {
                        onDismiss(); actions.onMarkNext(follow)
                    }
                }
                SheetRow(Icons.Rounded.SwapHoriz, "换站源") { onDismiss(); onOpenSearch(follow.title) }
                SheetRow(Icons.Rounded.Info, "剧集资料") { onDismiss(); onOpenTmdb(follow) }
                SheetRow(Icons.AutoMirrored.Rounded.OpenInNew, "在 Trakt 打开") { onDismiss(); zhuijuOpenUrl(context, zhuijuTraktUrl(follow)) }
                SheetRow(Icons.Rounded.DeleteOutline, "取消追更", scheme.error) {
                    onDismiss()
                    val removed = ZhuijuFollowStore.tryRemoveLocal(follow.key)
                    Toast.makeText(context, if (removed) "本机已取消追更" else "未能保存取消操作", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, text: String, tint: Color? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint ?: scheme.onSurfaceVariant)
        Spacer(Modifier.width(18.dp))
        Text(text, fontSize = 15.sp, color = if (tint == scheme.error) scheme.error else scheme.onSurface)
    }
}
