package com.zerotoone.bottlemap.data.owner

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.zerotoone.bottlemap.data.PreparedMenuImage
import com.zerotoone.bottlemap.data.applyExifOrientation
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_BAR_PHOTO_EDGE = 2048
private const val MAX_BAR_PHOTO_BYTES = 2 * 1024 * 1024

/** Decode the original picker URI upright before encoding the upload JPEG. */
internal suspend fun prepareOwnerBarPhoto(
    resolver: ContentResolver,
    uri: Uri,
): PreparedMenuImage = withContext(Dispatchers.IO) {
    val bitmap = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applies EXIF rotation and reflection to the original pixels.
            val source = if (uri.scheme == ContentResolver.SCHEME_FILE) {
                ImageDecoder.createSource(File(uri.path ?: throw IOException("Missing photo path")))
            } else {
                ImageDecoder.createSource(resolver, uri)
            }
            try {
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
                    val size = boundedPhotoSize(info.size.width, info.size.height)
                    if (size != info.size) decoder.setTargetSize(size.width, size.height)
                }
            } catch (_: IOException) {
                // Some sources are readable as streams even when the native decoder can't open them.
                decodeLegacyBarPhoto(resolver, uri)
            }
        } else {
            decodeLegacyBarPhoto(resolver, uri)
        }
    } catch (error: IOException) {
        throw IOException("매장 사진을 읽을 수 없어요.", error)
    }

    try {
        val output = ByteArrayOutputStream()
        for (quality in listOf(85, 75, 65, 55, 45)) {
            output.reset()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output) &&
                output.size() in 1..MAX_BAR_PHOTO_BYTES
            ) {
                return@withContext PreparedMenuImage("owner-bar-photo.jpg", "image/jpeg", output.toByteArray())
            }
        }
        throw IOException("매장 사진을 2MB 이하로 압축하지 못했어요.")
    } finally {
        bitmap.recycle()
    }
}

private fun boundedPhotoSize(width: Int, height: Int): Size {
    val edge = maxOf(width, height)
    if (edge <= MAX_BAR_PHOTO_EDGE) return Size(width, height)
    fun scaled(length: Int): Int = ((length.toLong() * MAX_BAR_PHOTO_EDGE) / edge)
        .toInt().coerceAtLeast(1)
    return Size(scaled(width), scaled(height))
}

private fun decodeLegacyBarPhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IOException("매장 사진을 읽을 수 없어요.")
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampledBitmapSize(bounds.outWidth, bounds.outHeight, MAX_BAR_PHOTO_EDGE)
    }
    val orientation = try {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
            )
        }
    } catch (_: IOException) {
        null
    } ?: ExifInterface.ORIENTATION_NORMAL
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IOException("매장 사진을 읽을 수 없어요.")
    val upright = applyExifOrientation(bitmap, orientation)
    if (upright !== bitmap) bitmap.recycle()
    val size = boundedPhotoSize(upright.width, upright.height)
    if (size.width == upright.width && size.height == upright.height) return upright
    return try {
        Bitmap.createScaledBitmap(upright, size.width, size.height, true)
    } finally {
        upright.recycle()
    }
}
