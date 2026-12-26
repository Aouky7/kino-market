package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfSource
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Official TMDB company/network artwork; never infer a logo from a brand name. */
@Composable
internal fun BrandLogo(
    shelf: ShelfDef,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val source = shelf.source
    val configured = TmdbApi.isConfigured
    val apiUrl = TmdbApi.apiUrl
    val imageBase = TmdbApi.imageUrlBase
    val logoUrl by produceState<String?>(null, source, configured, apiUrl, imageBase) {
        value = null
        if (configured) value = BrandLogoCache.logoPath(source)?.let { TmdbApi.getImageUrl(it, "w500") }
    }
    var imageLoaded by remember(logoUrl) { mutableStateOf(false) }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Keep fixed caller-provided bounds, including during lookup, image loading and failures.
        if (!imageLoaded) {
            Text(
                text = shelf.title,
                color = tint ?: Prism.colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        logoUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = shelf.title,
                contentScale = ContentScale.Fit,
                colorFilter = tint?.let { ColorFilter.tint(it) },
                onLoading = { imageLoaded = false },
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (imageLoaded) 1f else 0f },
            )
        }
    }
}

private object BrandLogoCache {
    private data class Lookup(val path: String?, val expiresAt: Long)

    private val lookups = ConcurrentHashMap<String, Lookup>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private const val SUCCESS_TTL_MS = 6 * 60 * 60 * 1000L
    private const val FAILURE_TTL_MS = 30 * 1000L

    suspend fun logoPath(source: ShelfSource): String? {
        val endpoints = when (source) {
            is ShelfSource.Company -> ids(source.companyIds).map { "/company/$it" }
            is ShelfSource.DomesticPlatform -> listOfNotNull(
                source.tmdbNetworkId.takeIf { it > 0 }?.let { "/network/$it" },
            )
            is ShelfSource.Discover -> ids(source.filters["with_networks"].orEmpty()).map { "/network/$it" }
            else -> emptyList()
        }
        for (endpoint in endpoints) {
            cachedPath(endpoint)?.let { return it }
        }
        return null
    }

    private fun ids(value: String): List<Int> = value.split('|', ',')
        .mapNotNull { it.trim().toIntOrNull()?.takeIf { id -> id > 0 } }
        .distinct()

    private suspend fun cachedPath(endpoint: String): String? {
        // Share concurrent card/hero requests, but do not let a transient failure poison later visits.
        val key = "${TmdbApi.apiUrl}$endpoint"
        val mutex = locks.getOrPut(key) { Mutex() }
        return mutex.withLock {
            lookups[key]?.takeIf { it.expiresAt > SystemClock.elapsedRealtime() }?.let { return@withLock it.path }
            val path = try {
                val id = endpoint.substringAfterLast('/').toInt()
                val logoPath = if (endpoint.startsWith("/company/")) {
                    TmdbApi.companyLogo(id)
                } else {
                    TmdbApi.networkLogo(id)
                }
                logoPath?.takeIf { it.isNotBlank() && it != "null" }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            lookups[key] = Lookup(
                path = path,
                expiresAt = SystemClock.elapsedRealtime() + if (path != null) SUCCESS_TTL_MS else FAILURE_TTL_MS,
            )
            path
        }
    }
}
