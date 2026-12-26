package com.github.tvbox.osc.mobile.ext.zhuiju.review.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.StarHalf
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewComment
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewMatchStore
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewItem
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewService
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewSubject
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanShortComment
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.launch

/** 豆瓣星级黄 */
val DoubanStarColor = Color(0xFFF5A623)

/** 五星评级，支持半星 */
@Composable
fun DoubanStars(count: Double, size: Int = 13, color: Color = DoubanStarColor) {
    val filled = count.toInt()
    val half = count - filled >= 0.5
    Row {
        for (index in 0 until 5) {
            val image = when {
                index < filled -> Icons.Rounded.Star
                index == filled && half -> Icons.Rounded.StarHalf
                else -> Icons.Rounded.StarBorder
            }
            Icon(
                image,
                null,
                modifier = Modifier.size(size.dp),
                tint = if (index < filled || (index == filled && half)) color else color.copy(alpha = 0.3f),
            )
        }
    }
}

/** 圆形头像 */
@Composable
fun DoubanReviewAvatar(url: String, size: Int) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isEmpty()) {
            Text("豆", fontSize = (size * 0.4).sp, color = scheme.onSurfaceVariant)
        } else {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 剧照/配图占位 */
@Composable
fun DoubanReviewImage(url: String, width: Int, height: Int, radius: Int = 8) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(width.dp)
            .height(height.dp)
            .clip(RoundedCornerShape(radius.dp))
            .background(scheme.surfaceContainerHighest),
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 分区标题：左边一小段竖线 + 文字 */
@Composable
fun DoubanReviewSectionTitle(title: String) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(3.dp)
                .height(13.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.primary),
        )
        Spacer(Modifier.width(7.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
    }
}

private enum class ReviewTabState { Loading, Ready, Error, Searching, NotMatched }
private enum class ReviewFeed { Reviews, ShortComments }

/**
 * 详情页「剧评」子页：豆瓣条目匹配 → 剧评/短评双页签 + 条目卡 + 分页。
 */
@Composable
fun DoubanReviewTab(
    title: String,
    vodId: String,
    year: String,
    sourceKey: String?,
    isMovieHint: Boolean?,
    showKey: String,
    portraitSheet: Boolean = false,
    onOpenReview: (DoubanReviewItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pageSize = 20

    var state by remember(showKey) { mutableStateOf(ReviewTabState.Loading) }
    var subject by remember(showKey) { mutableStateOf<DoubanReviewSubject?>(null) }
    var activeSubjectId by remember(showKey) { mutableStateOf("") }
    var activeSubjectType by remember(showKey) { mutableStateOf("tv") }
    var feed by remember(showKey) { mutableStateOf(ReviewFeed.Reviews) }
    var items by remember(showKey) { mutableStateOf<List<DoubanReviewItem>>(emptyList()) }
    var shortItems by remember(showKey) { mutableStateOf<List<DoubanShortComment>>(emptyList()) }
    var candidates by remember(showKey) { mutableStateOf<List<DoubanReviewSubject>>(emptyList()) }
    var busy by remember(showKey) { mutableStateOf(false) }
    var reviewsLoadingMore by remember(showKey) { mutableStateOf(false) }
    var shortLoadingMore by remember(showKey) { mutableStateOf(false) }
    var reviewsLoadMoreFailed by remember(showKey) { mutableStateOf(false) }
    var shortLoadMoreFailed by remember(showKey) { mutableStateOf(false) }
    var searching by remember(showKey) { mutableStateOf(false) }
    var reviewsTotal by remember(showKey) { mutableStateOf(0) }
    var shortTotal by remember(showKey) { mutableStateOf(0) }
    var reviewsNextStart by remember(showKey) { mutableStateOf(0) }
    var shortNextStart by remember(showKey) { mutableStateOf(0) }
    var reviewsFailed by remember(showKey) { mutableStateOf(false) }
    var shortFailed by remember(showKey) { mutableStateOf(false) }
    var reviewsLoaded by remember(showKey) { mutableStateOf(false) }
    var shortLoaded by remember(showKey) { mutableStateOf(false) }
    var reviewsHasMore by remember(showKey) { mutableStateOf(false) }
    var shortHasMore by remember(showKey) { mutableStateOf(false) }
    var query by remember(showKey) { mutableStateOf(zhuijuCleanTitle(title)) }

    val total = when (feed) {
        ReviewFeed.Reviews -> reviewsTotal.takeIf { it > 0 } ?: subject?.reviewCount ?: 0
        ReviewFeed.ShortComments -> shortTotal.takeIf { it > 0 } ?: subject?.shortCommentCount ?: 0
    }
    val hasMore = if (feed == ReviewFeed.ShortComments) shortHasMore else reviewsHasMore
    val loadingMore = if (feed == ReviewFeed.ShortComments) shortLoadingMore else reviewsLoadingMore
    val loadMoreFailed = if (feed == ReviewFeed.ShortComments) shortLoadMoreFailed else reviewsLoadMoreFailed

    suspend fun loadSubject(id: String, type: String) {
        val isNew = activeSubjectId != id
        activeSubjectId = id
        activeSubjectType = type
        state = ReviewTabState.Loading
        if (isNew) {
            subject = null
            items = emptyList()
            shortItems = emptyList()
            reviewsLoaded = false
            shortLoaded = false
            reviewsHasMore = false
            shortHasMore = false
            reviewsLoadingMore = false
            shortLoadingMore = false
            reviewsLoadMoreFailed = false
            shortLoadMoreFailed = false
            reviewsTotal = 0
            shortTotal = 0
            reviewsNextStart = 0
            shortNextStart = 0
            reviewsFailed = false
            shortFailed = false
        }
        // 条目详情与当前列表拉取，详情失败不影响列表
        val subjectDeferred = DoubanReviewService.subject(id, type)
        val reviewPage = DoubanReviewService.reviews(id, type, count = pageSize)
        val shortPage = DoubanReviewService.interests(id, type, count = pageSize)
        if (subjectDeferred == null && reviewPage == null && shortPage == null) {
            state = ReviewTabState.Error
            return
        }
        if (subjectDeferred != null) {
            subject = subjectDeferred
            activeSubjectId = subjectDeferred.id.ifEmpty { id }
            activeSubjectType = subjectDeferred.type.ifEmpty { type }
        }
        if (reviewPage != null) {
            items = reviewPage.items
            reviewsTotal = reviewPage.total
            reviewsNextStart = reviewPage.items.size
            reviewsHasMore = reviewPage.hasMore && reviewPage.items.isNotEmpty()
            reviewsLoaded = true
            reviewsFailed = false
            reviewsLoadMoreFailed = false
        } else {
            reviewsFailed = true
        }
        if (shortPage != null) {
            shortItems = shortPage.items
            shortTotal = shortPage.total
            shortNextStart = shortPage.items.size
            shortHasMore = shortPage.hasMore && shortPage.items.isNotEmpty()
            shortLoaded = true
            shortFailed = false
            shortLoadMoreFailed = false
        } else {
            shortFailed = true
        }
        state = ReviewTabState.Ready
    }

    fun accept(s: DoubanReviewSubject, then: () -> Unit) {
        scope.launch {
            DoubanReviewMatchStore.save(sourceKey, vodId, s)
            loadSubject(s.id, s.type)
            then()
        }
    }

    suspend fun loadFeed(reset: Boolean, targetFeed: ReviewFeed = feed) {
        val sid = subject?.id?.ifEmpty { activeSubjectId } ?: activeSubjectId
        val stype = subject?.type?.ifEmpty { activeSubjectType } ?: activeSubjectType
        if (sid.isEmpty()) return
        if (reset) {
            if (busy) return
            busy = true
        } else {
            val currentLoading = if (targetFeed == ReviewFeed.Reviews) reviewsLoadingMore else shortLoadingMore
            val currentHasMore = if (targetFeed == ReviewFeed.Reviews) reviewsHasMore else shortHasMore
            if (currentLoading || !currentHasMore) return
            if (targetFeed == ReviewFeed.Reviews) {
                reviewsLoadingMore = true
                reviewsLoadMoreFailed = false
            } else {
                shortLoadingMore = true
                shortLoadMoreFailed = false
            }
        }
        val start = if (reset) 0 else (if (targetFeed == ReviewFeed.Reviews) reviewsNextStart else shortNextStart)
        try {
            if (targetFeed == ReviewFeed.Reviews) {
                val page = DoubanReviewService.reviews(sid, stype, start = start, count = pageSize)
                if (activeSubjectId != sid) return
                if (page == null) {
                    if (reset) reviewsFailed = true else reviewsLoadMoreFailed = true
                    return
                }
                items = if (reset) {
                    page.items
                } else {
                    items + page.items.filter { next -> items.none { it.id == next.id } }
                }
                reviewsNextStart = start + page.items.size
                reviewsTotal = page.total
                reviewsHasMore = page.hasMore && page.items.isNotEmpty()
                reviewsLoaded = true
                reviewsFailed = false
                reviewsLoadMoreFailed = false
            } else {
                val page = DoubanReviewService.interests(sid, stype, start = start, count = pageSize)
                if (activeSubjectId != sid) return
                if (page == null) {
                    if (reset) shortFailed = true else shortLoadMoreFailed = true
                    return
                }
                shortItems = if (reset) {
                    page.items
                } else {
                    shortItems + page.items.filter { next -> shortItems.none { it.id == next.id } }
                }
                shortNextStart = start + page.items.size
                shortTotal = page.total
                shortHasMore = page.hasMore && page.items.isNotEmpty()
                shortLoaded = true
                shortFailed = false
                shortLoadMoreFailed = false
            }
        } finally {
            if (reset) {
                busy = false
            } else if (targetFeed == ReviewFeed.Reviews) {
                reviewsLoadingMore = false
            } else {
                shortLoadingMore = false
            }
        }
    }

    fun setFeed(newFeed: ReviewFeed) {
        if (feed == newFeed) return
        feed = newFeed
        val loaded = if (newFeed == ReviewFeed.Reviews) reviewsLoaded else shortLoaded
        if (!loaded) {
            scope.launch { loadFeed(reset = true, targetFeed = newFeed) }
        }
    }

    fun runSearch() {
        val text = query.trim()
        if (text.isEmpty() || searching) return
        searching = true
        scope.launch {
            val result = DoubanReviewService.search(text, year = year, limit = 12)
            searching = false
            candidates = result?.candidates.orEmpty()
        }
    }

    fun bootstrap() {
        busy = true
        scope.launch {
            val saved = DoubanReviewMatchStore.get(sourceKey, vodId)
            if (saved != null) {
                busy = false
                loadSubject(saved.id, saved.type)
                return@launch
            }
            val result = DoubanReviewService.search(zhuijuCleanTitle(title), year = year, isMovie = isMovieHint)
            val matched = result?.matched
            if (matched == null || matched.id.isEmpty()) {
                busy = false
                candidates = result?.candidates.orEmpty()
                state = ReviewTabState.NotMatched
                return@launch
            }
            busy = false
            DoubanReviewMatchStore.save(sourceKey, vodId, matched)
            loadSubject(matched.id, matched.type)
        }
    }

    LaunchedEffect(showKey) { bootstrap() }

    when (state) {
        ReviewTabState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        ReviewTabState.Error -> MessagePaneReviews(
            title = "剧评服务连不上",
            message = "检查高级配置里的服务地址，或稍后重试",
            actionLabel = "重试",
            onAction = { bootstrap() },
            extraActionLabel = "手动搜索",
            onExtraAction = { state = ReviewTabState.Searching },
        )

        ReviewTabState.NotMatched -> ReviewSearchPane(
            hint = "没匹配到「$title」，换个名字试试",
            query = query,
            onQueryChange = { query = it },
            searching = searching,
            onSearch = { runSearch() },
            candidates = candidates,
            onAccept = { s -> scope.launch { accept(s) {} } },
            showBack = subject != null,
            onBack = { state = ReviewTabState.Ready },
        )

        ReviewTabState.Searching -> ReviewSearchPane(
            hint = "输入剧名，从豆瓣里挑一个条目",
            query = query,
            onQueryChange = { query = it },
            searching = searching,
            onSearch = { runSearch() },
            candidates = candidates,
            onAccept = { s -> scope.launch { accept(s) {} } },
            showBack = subject != null,
            onBack = { state = ReviewTabState.Ready },
        )

        ReviewTabState.Ready -> {
            val shortMode = feed == ReviewFeed.ShortComments
            val empty = if (shortMode) shortItems.isEmpty() else items.isEmpty()
            val failed = if (shortMode) shortFailed else reviewsFailed
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 28.dp),
            ) {
                subject?.let { s -> item(key = "subject") { SubjectHeader(s) { state = ReviewTabState.Searching } } }
                item(key = "header") { ListHeader(feed, total, portraitSheet, onSetFeed = { setFeed(it) }) }
                if (busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp).height(2.dp)) }
                if (empty) {
                    item(key = "empty") { EmptyState(subject, shortMode, failed, onRetry = { scope.launch { loadFeed(reset = true) } }) }
                } else if (shortMode) {
                    shortItems.forEachIndexed { index, comment ->
                        item(key = "short_${comment.id}_$index") {
                            ShortCommentRow(comment)
                            HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                } else {
                    items.forEachIndexed { index, review ->
                        item(key = "review_${review.id}_$index") {
                            ReviewRow(review, onOpen = { onOpenReview(review) })
                            HorizontalDivider(Modifier.padding(vertical = 13.dp), thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
                item(key = "footer") {
                    val text = when {
                        loadingMore -> "正在加载…"
                        loadMoreFailed -> "加载失败，点击重试"
                        hasMore -> "上拉加载更多"
                        empty -> ""
                        else -> "没有更多了"
                    }
                    if (text.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                    } else {
                        val canTapLoad = hasMore && !loadingMore
                        Text(
                            text,
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (canTapLoad) {
                                        Modifier.clickable { scope.launch { loadFeed(reset = false) } }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(vertical = 16.dp),
                        )
                    }
                    // 滚到底附近预加载下一页：通过 scope.launch 发起，避免 loadingMore 重组取消自身协程
                    if (hasMore && !loadMoreFailed) {
                        val currentFeed = feed
                        val nextStart = if (shortMode) shortNextStart else reviewsNextStart
                        LaunchedEffect(currentFeed, nextStart) {
                            kotlinx.coroutines.delay(150)
                            scope.launch { loadFeed(reset = false, targetFeed = currentFeed) }
                        }
                    }
                }
            }
        }
    }
}

/** 条目卡：海报 + 豆瓣评分 + 短评/剧评数量 */
@Composable
private fun SubjectHeader(subject: DoubanReviewSubject, onChangeMatch: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val meta = listOf(
        subject.year,
        subject.episodesInfo,
        subject.genres.take(3).joinToString(" "),
    ).filter { it.isNotEmpty() }.joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        DoubanReviewImage(subject.poster, width = 52, height = 76, radius = 6)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(subject.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (subject.rating.isScore) {
                    Text(subject.rating.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DoubanStarColor)
                    Spacer(Modifier.width(6.dp))
                    DoubanStars(subject.rating.value / 2, size = 13)
                    Spacer(Modifier.width(6.dp))
                } else {
                    Text("未开分", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
                }
                if (subject.ratingCountText.isNotEmpty()) {
                    Text(subject.ratingCountText, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                }
            }
            if (subject.countsText.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(subject.countsText, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
            }
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
            }
        }
        TextButton(onClick = onChangeMatch) {
            Text("换匹配", fontSize = 12.sp)
        }
    }
}

/** 列表切换：剧评和短评，豆瓣式文字页签 */
@Composable
private fun ListHeader(feed: ReviewFeed, total: Int, portraitSheet: Boolean, onSetFeed: (ReviewFeed) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = if (feed == ReviewFeed.Reviews) "篇" else "条"

    @Composable
    fun tab(target: ReviewFeed, text: String) {
        val selected = feed == target
        val color = if (selected) scheme.onSurface else scheme.onSurfaceVariant
        if (portraitSheet) {
            Box(Modifier.clip(CircleShape)
                .background(if (selected) scheme.primaryContainer else Color.Transparent)
                .clickable { onSetFeed(target) }.padding(horizontal = 16.dp, vertical = 7.dp)) {
                Text(text, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
            }
            return
        }
        Column(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { onSetFeed(target) }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text,
                fontSize = if (selected) 14.5.sp else 13.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = color,
            )
            Spacer(Modifier.height(3.dp))
            Box(
                Modifier
                    .width(16.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) scheme.primary else Color.Transparent),
            )
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(if (portraitSheet) Modifier.background(scheme.surfaceContainerLow, CircleShape).padding(3.dp) else Modifier) {
            tab(ReviewFeed.Reviews, "剧评")
            if (!portraitSheet) Spacer(Modifier.width(16.dp))
            tab(ReviewFeed.ShortComments, "短评")
        }
        Spacer(Modifier.weight(1f))
        if (total > 0) Text("$total $label", fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyState(subject: DoubanReviewSubject?, shortMode: Boolean, failed: Boolean, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = if (shortMode) "短评" else "剧评"
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (failed) Icons.Rounded.CloudOff else Icons.Rounded.RateReview,
            null,
            modifier = Modifier.size(40.dp),
            tint = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            if (failed) "${label}加载失败" else "这部还没有$label",
            fontSize = 13.sp,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (failed && subject != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry, shape = RoundedCornerShape(20.dp)) { Text("重试") }
        }
    }
}

/** 剧评行 */
@Composable
private fun ReviewRow(item: DoubanReviewItem, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val muted = scheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DoubanReviewAvatar(item.user.avatar, size = 26)
            Spacer(Modifier.width(8.dp))
            Text(
                item.user.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (item.rating.starCount > 0) {
                Spacer(Modifier.width(6.dp))
                Text("看过", fontSize = 11.sp, color = muted)
                Spacer(Modifier.width(3.dp))
                DoubanStars(item.rating.starCount.toDouble(), size = 12)
            }
            Spacer(Modifier.width(8.dp))
            Text(item.dateText, fontSize = 11.5.sp, color = muted)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 15.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        if (item.abstract.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(item.abstract, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 21.sp, color = muted)
        }
        if (item.photos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row {
                item.photos.take(3).forEach { photo ->
                    DoubanReviewImage(photo, width = 92, height = 62, radius = 6)
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
        if (item.statsText.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(item.statsText, fontSize = 11.5.sp, color = muted)
        }
    }
}

/** 短评行 */
@Composable
private fun ShortCommentRow(item: DoubanShortComment) {
    val scheme = MaterialTheme.colorScheme
    val muted = scheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        DoubanReviewAvatar(item.user.avatar, size = 28)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.user.name.ifEmpty { "豆瓣网友" },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.voteCount > 0) {
                    Icon(Icons.Rounded.ThumbUp, null, modifier = Modifier.size(13.dp), tint = muted)
                    Spacer(Modifier.width(3.dp))
                    Text("${item.voteCount}", fontSize = 11.sp, color = muted)
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.rating.starCount > 0) {
                    DoubanStars(item.rating.starCount.toDouble(), size = 12)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    item.metaText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = muted,
                )
            }
            if (item.comment.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(item.comment, fontSize = 13.5.sp, lineHeight = 21.sp, color = scheme.onSurface)
            }
        }
    }
}

@Composable
private fun MessagePaneReviews(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CloudOff, null, modifier = Modifier.size(44.dp), tint = scheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Row {
            Button(onClick = onAction, shape = RoundedCornerShape(20.dp)) { Text(actionLabel) }
            if (extraActionLabel != null && onExtraAction != null) {
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onExtraAction) { Text(extraActionLabel) }
            }
        }
    }
}

/** 手动挑条目 */
@Composable
private fun ReviewSearchPane(
    hint: String,
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    onSearch: () -> Unit,
    candidates: List<DoubanReviewSubject>,
    onAccept: (DoubanReviewSubject) -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(hint, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("剧名", fontSize = 13.sp) },
                textStyle = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = onSearch, enabled = !searching, shape = RoundedCornerShape(8.dp)) {
                if (searching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("搜索")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        for (candidate in candidates) {
            val meta = listOf(
                candidate.year,
                when (candidate.type) {
                    "movie" -> "电影"
                    "show" -> "综艺"
                    else -> "剧集"
                },
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onAccept(candidate) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                DoubanReviewImage(candidate.poster, width = 46, height = 68)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        candidate.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(meta, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    if (candidate.cardSubtitle.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            candidate.cardSubtitle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (candidate.rating.isScore) {
                    Text(candidate.rating.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DoubanStarColor)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (showBack) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onBack) { Text("返回剧评") }
            }
        }
    }
}
