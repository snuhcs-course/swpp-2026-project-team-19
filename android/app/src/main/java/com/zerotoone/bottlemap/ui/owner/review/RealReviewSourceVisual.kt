package com.zerotoone.bottlemap.ui.owner.review

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.sampledBitmapSize
import com.zerotoone.bottlemap.ui.common.UxColor
import com.zerotoone.bottlemap.ui.common.uxText
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shared decoded source per signed URL. Crops are derived from one 1600px
 * bitmap; grouped lines never each download/decode the same signed photo.
 * Memory is bounded and purged on account switch/logout.
 */
internal object ReviewSourceBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val mutex = Mutex()
    @Volatile private var generation = 0L

    suspend fun getOrLoad(url: String, loader: suspend () -> Bitmap?): Bitmap? =
        mutex.withLock {
            cache.get(url)?.let { return@withLock it }
            val before = generation
            val image = loader()
            if (before == generation && image != null && !image.isRecycled)
                cache.put(url, image)
            image
        }

    fun clearForAccountChange() {
        generation++
        cache.evictAll()
    }
}

/**
 * Actual server-signed photo in the same visual bounds as the v20 SourceVisual.
 * Never attach the Owner bearer token to a signed CDN URL. Decode a sampled
 * 1600px bitmap, with a strict 10MiB download cap.
 */
@Composable
internal fun RealReviewSourceVisual(
    sourceUrl: String,
    box: List<Int>?,
    height: Dp,
    large: Boolean,
    modifier: Modifier = Modifier,
    refreshSourceUrl: (suspend () -> String?)? = null,
) {
    val loaded by produceState<Pair<Boolean, Bitmap?>>(
        initialValue = false to null, key1 = sourceUrl, key2 = box, key3 = large,
    ) {
        try {
            val photo = withContext(Dispatchers.IO) {
                retrieveSignedReviewBitmap(sourceUrl, box)
            } ?: refreshSourceUrl?.invoke()?.takeIf { it != sourceUrl }?.let { fresh ->
                withContext(Dispatchers.IO) {
                    retrieveSignedReviewBitmap(fresh, box)
                }
            }
            value = true to photo
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = true to null
        }
    }
    val image = loaded.second
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.fillMaxWidth().height(height)
            .clip(shape)
            .background(UxColor.surface)
            .border(1.dp, ReviewColor.sourceBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = requireNotNull(image).asImageBitmap(),
                contentDescription = "원본 메뉴판 사진",
                modifier = Modifier.fillMaxSize(),
                // Preserve the OCR box's natural aspect ratio: never stretch or
                // crop its edges a second time to fill the card/modal slot.
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(if (loaded.first) "원본 사진을 열 수 없어요."
                else "원본 사진을 불러오고 있어요.",
                style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.sub))
        }
    }
}

/** HTTP(S) URLs only; server returns short-lived signed links (API §5.4). */
private suspend fun retrieveSignedReviewBitmap(
    sourceUrl: String, normalizedBox: List<Int>?,
): Bitmap? {
    if (!sourceUrl.startsWith("https://") && !sourceUrl.startsWith("http://")) return null
    val decoded = ReviewSourceBitmapCache.getOrLoad(sourceUrl) {
        withContext(Dispatchers.IO) { downloadSignedReviewBitmap(sourceUrl) }
    } ?: return null
    if (normalizedBox == null || normalizedBox.size != 4) return decoded
    val left = (normalizedBox[0].coerceIn(0, 1000) * decoded.width / 1000)
        .coerceIn(0, decoded.width - 1)
    val top = (normalizedBox[1].coerceIn(0, 1000) * decoded.height / 1000)
        .coerceIn(0, decoded.height - 1)
    val right = (normalizedBox[2].coerceIn(0, 1000) * decoded.width / 1000)
        .coerceIn(left + 1, decoded.width)
    val bottom = (normalizedBox[3].coerceIn(0, 1000) * decoded.height / 1000)
        .coerceIn(top + 1, decoded.height)
    return Bitmap.createBitmap(decoded, left, top, right - left, bottom - top)
}

private fun downloadSignedReviewBitmap(sourceUrl: String): Bitmap? {
    val connection = URL(sourceUrl).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 20_000
    connection.instanceFollowRedirects = false
    try {
        if (connection.responseCode != 200) return null
        val sizeCap = 10 * 1024 * 1024
        val data = connection.inputStream.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > sizeCap) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return BitmapFactory.decodeByteArray(data, 0, data.size,
            BitmapFactory.Options().apply {
                inSampleSize = sampledBitmapSize(bounds.outWidth, bounds.outHeight, 1600)
            })
    } finally {
        connection.disconnect()
    }
}
