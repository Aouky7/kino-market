package com.github.tvbox.osc.mobile.ext.zhuiju.review.ui

import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewComment
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewItem
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewService
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import kotlinx.coroutines.launch

/**
 * 单篇剧评：全文 + 回复。
 * preview 是列表带过来的摘要，先渲染避免白屏。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DoubanReviewDetailScreen(
    reviewId: String,
    preview: DoubanReviewItem?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val commentPageSize = 20

    var review by remember { mutableStateOf(preview) }
    var comments by remember { mutableStateOf<List<DoubanReviewComment>>(emptyList()) }
    var commentsTotal by remember { mutableStateOf(0) }
    var hasMoreComments by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(preview == null) }
    var failed by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }

    fun load() {
        loading = review == null
        failed = false
        scope.launch {
            val fetchedReview = DoubanReviewService.review(reviewId)
            val commentPage = DoubanReviewService.comments(reviewId, count = commentPageSize)
            if (fetchedReview != null) review = fetchedReview
            loading = false
            failed = fetchedReview == null && review == null
            if (commentPage != null) {
                comments = commentPage.items
                commentsTotal = commentPage.total
                hasMoreComments = commentPage.hasMore
            }
        }
    }

    fun loadComments() {
        if (loadingMore || !hasMoreComments) return
        loadingMore = true
        scope.launch {
            val page = DoubanReviewService.comments(reviewId, start = comments.size, count = commentPageSize)
            loadingMore = false
            if (page == null) return@launch
            comments = comments + page.items.filter { next -> comments.none { it.id == next.id } }
            commentsTotal = page.total
            hasMoreComments = page.hasMore
        }
    }

    LaunchedEffect(reviewId) { load() }

    // 实底主题页：
    // BaseThemeOverlay 恢复原主题底色/文字，声明主题基调图标防止底页浅色声明踩踏
    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    SystemBarIconClaim(lightIcons = scheme.background.isDarkTone())
    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .horizontalSafePadding(),
    ) {
        // AppBar：返回 + 在豆瓣打开
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("剧评", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.douban.com/review/$reviewId/"))
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }) {
                Icon(Icons.Rounded.OpenInNew, contentDescription = "在豆瓣打开")
            }
        }

        when {
            loading && review == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            failed && review == null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.CloudOff, null, modifier = Modifier.size(44.dp), tint = scheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("这篇剧评加载失败", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { load() }, shape = RoundedCornerShape(20.dp)) { Text("重试") }
            }
            else -> review?.let { r -> ReviewBody(
                review = r,
                comments = comments,
                commentsTotal = commentsTotal,
                hasMoreComments = hasMoreComments,
                loadingMore = loadingMore,
                commentsEmpty = comments.isEmpty(),
                commentsLoading = loading,
                onLoadMore = { loadComments() },
            ) }
        }
    }
    }
}

@Composable
private fun ReviewBody(
    review: DoubanReviewItem,
    comments: List<DoubanReviewComment>,
    commentsTotal: Int,
    hasMoreComments: Boolean,
    loadingMore: Boolean,
    commentsEmpty: Boolean,
    commentsLoading: Boolean,
    onLoadMore: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val content = review.content.ifEmpty { review.abstract }
    // 长文：横屏/平板限宽居中，行长保持可读
    LazyColumn(
        Modifier.fillMaxSize().readableWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 32.dp),
    ) {
        // 作者行
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DoubanReviewAvatar(review.user.avatar, size = 38)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        review.user.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    val meta = listOf(review.createTime, review.user.location).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(meta, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        // 星级行
        if (review.rating.starCount > 0) {
            item {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("看过", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(review.rating.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                    Spacer(Modifier.width(6.dp))
                    DoubanStars(review.rating.starCount.toDouble(), size = 14)
                }
            }
        }
        // 标题
        item {
            Spacer(Modifier.height(16.dp))
            Text(
                review.title,
                fontSize = 21.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
        }
        // 剧透提示
        if (review.spoiler) {
            item {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("这篇剧评可能有剧透", fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
        // 正文
        item {
            Spacer(Modifier.height(18.dp))
            Text(content, fontSize = 15.5.sp, lineHeight = 29.sp, color = scheme.onSurface)
        }
        // 配图
        if (review.photos.isNotEmpty()) {
            item {
                Spacer(Modifier.height(18.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    review.photos.take(6).forEach { photo ->
                        DoubanReviewImage(photo, width = 100, height = 68, radius = 6)
                    }
                }
            }
        }
        // 统计
        item {
            val parts = buildList {
                if (review.commentsCount > 0) add("回复 ${review.commentsCount}")
                if (review.usefulCount > 0) add("有用 ${review.usefulCount}")
                if (review.resharesCount > 0) add("转发 ${review.resharesCount}")
                if (review.readCount > 0) add("阅读 ${review.readCount}")
            }
            if (parts.isNotEmpty() || review.subjectTitle.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        parts.joinToString(" · "),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (review.subjectTitle.isNotEmpty()) {
                        Text("《${review.subjectTitle}》", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        // 回复区
        item {
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(16.dp))
            DoubanReviewSectionTitle(if (commentsTotal > 0) "回复 $commentsTotal" else "回复")
            Spacer(Modifier.height(6.dp))
        }
        if (commentsEmpty) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 26.dp)) {
                    Text(
                        if (commentsLoading) "正在加载回复…" else "还没有回复",
                        fontSize = 12.5.sp,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            items(comments.size, key = { comments[it].id.ifEmpty { "c$it" } }) { index ->
                val comment = comments[index]
                CommentRow(comment)
            }
        }
        if (hasMoreComments) {
            item {
                // 到达底部回调加载更多
                LaunchedEffect(comments.size) {
                    kotlinx.coroutines.delay(150)
                    onLoadMore()
                }
                Text(
                    if (loadingMore) "正在加载…" else "上拉加载更多",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun CommentRow(comment: DoubanReviewComment) {
    val scheme = MaterialTheme.colorScheme
    val name = comment.user.name.ifEmpty { "豆瓣网友" }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        DoubanReviewAvatar(comment.user.avatar, size = 30)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.ThumbUp, null, modifier = Modifier.size(13.dp), tint = scheme.onSurfaceVariant)
                Spacer(Modifier.width(3.dp))
                Text("${comment.voteCount}", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Text(comment.metaText, fontSize = 11.sp, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(comment.text, fontSize = 14.sp, lineHeight = 23.sp, color = scheme.onSurface)
        }
    }
}

