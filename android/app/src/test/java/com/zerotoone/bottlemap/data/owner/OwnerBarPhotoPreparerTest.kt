package com.zerotoone.bottlemap.data.owner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OwnerBarPhotoPreparerTest {
    @Test fun portraitJpegWithoutAnOrientationTagStaysUpright() {
        assertUpload(width = 3000, height = 4000, orientation = null, blueAtTop = false)
    }

    @Test fun portraitJpegWithExif180IsTurnedUprightBeforeEncoding() {
        assertUpload(3000, 4000, ExifInterface.ORIENTATION_ROTATE_180, blueAtTop = true)
    }

    @Test fun landscapePixelsWithExif90AreEncodedAsAnUprightPortrait() {
        assertUpload(4000, 3000, ExifInterface.ORIENTATION_ROTATE_90, blueAtTop = true)
    }

    private fun assertUpload(width: Int, height: Int, orientation: Int?, blueAtTop: Boolean) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val file = File.createTempFile("bar-photo", ".jpg", app.cacheDir)
        try {
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(source)
                canvas.drawColor(Color.RED)
                val paint = Paint().apply { color = Color.BLUE }
                if (width > height) {
                    canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
                } else {
                    canvas.drawRect(0f, height / 2f, width.toFloat(), height.toFloat(), paint)
                }
                file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally {
                source.recycle()
            }
            if (orientation != null) {
                ExifInterface(file).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                    saveAttributes()
                }
            }

            val upload = prepareOwnerBarPhoto(app.contentResolver, Uri.fromFile(file))
            assertEquals("image/jpeg", upload.mimeType)
            assertTrue(upload.bytes.size in 1..(2 * 1024 * 1024))
            assertEquals(ExifInterface.ORIENTATION_UNDEFINED, ExifInterface(ByteArrayInputStream(upload.bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED))
            val decoded = BitmapFactory.decodeByteArray(upload.bytes, 0, upload.bytes.size)
            try {
                assertTrue(decoded.height in 2000..2048)
                assertEquals(decoded.height * 3 / 4, decoded.width)
                val top = decoded.getPixel(decoded.width / 2, decoded.height / 4)
                val bottom = decoded.getPixel(decoded.width / 2, decoded.height * 3 / 4)
                assertEquals(blueAtTop, Color.blue(top) > Color.red(top))
                assertEquals(!blueAtTop, Color.blue(bottom) > Color.red(bottom))
            } finally {
                decoded.recycle()
            }
        } finally {
            file.delete()
        }
    }
}
