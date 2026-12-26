package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.tmdb.TmdbApi

/**
 * 规整条目元信息：把豆瓣原始的 "2026 / 中国大陆 / 剧情 悬疑 / 导演 / 主演" 洗成干净短标签，
 * 避免一行挤满导演演员姓名，也避免年份和集数重复拼接。
 */
internal data class CleanItemMeta(
    val year: String,
    val region: String,
    val genres: List<String>,
    val episodes: String,
) {
    /** Hero / 横卡用的精炼信息行，例如 "2026 · 中国大陆 · 剧情 / 悬疑 · 更新至20集" */
    fun heroLine(): String = listOfNotNull(
        year.takeIf { it.isNotEmpty() },
        region.takeIf { it.isNotEmpty() },
        genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
        episodes.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")

    /** 海报卡片下方的超短副标题，例如 "2026 · 更新至20集" 或 "2026 · 科幻 / 动作" */
    fun cardLine(): String = listOfNotNull(
        year.takeIf { it.isNotEmpty() },
        episodes.takeIf { it.isNotEmpty() } ?: genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
}

internal fun parseItemMeta(item: RecommendItem): CleanItemMeta {
    val sub = item.subTitle.orEmpty().trim()
    val year = item.year.orEmpty().trim()
    val episodes = item.episodesInfo.orEmpty().trim()

    if (sub.contains("/")) {
        val parts = sub.split("/").map { it.trim() }.filter { it.isNotEmpty() }
        val firstIsYear = parts.firstOrNull()?.matches(Regex("^\\d{4}$")) == true
        val parsedYear = year.ifEmpty { if (firstIsYear) parts.first() else "" }
        val offset = if (firstIsYear) 1 else 0
        val region = parts.getOrNull(offset).orEmpty().split(" ").firstOrNull().orEmpty()
        val genres = parts.getOrNull(offset + 1).orEmpty()
            .split(Regex("[\\s·]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 6 }
            .take(3)
        return CleanItemMeta(parsedYear, region, genres, episodes)
    }

    val genres = item.genreTitle.orEmpty()
        .split(Regex("[·/]"))
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.matches(Regex("^\\d{4}$")) && it != episodes }
        .take(3)
    return CleanItemMeta(year, "", genres, episodes)
}

/** 是否有干净的 TMDB 横图（区别于含文字水印的豆瓣竖海报） */
internal fun RecommendItem.hasCleanBackdrop(): Boolean =
    backdropPath.isNotBlank() && backdropPath != posterPath

/** 竖屏主视觉优先图：优先 TMDB 无字图(thumbnailPath) → TMDB 干净横图 → 海报 */
internal fun RecommendItem.heroArtUrl(): String {
    val thumb = thumbnailPath?.takeIf { it.isNotBlank() }
    if (thumb != null) return TmdbApi.getImageUrl(thumb, "w1280")
    return if (hasCleanBackdrop()) fullBackdropPath else fullPosterPath.ifEmpty { fullBackdropPath }
}

/** 横屏主视觉优先图：优先 TMDB 16:9 横图 */
internal fun RecommendItem.landscapeHeroUrl(): String =
    if (hasCleanBackdrop()) fullBackdropPath else fullPosterPath.ifEmpty { fullBackdropPath }
