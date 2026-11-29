package com.zerotoone.bottlemap.ui.owner

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.zerotoone.bottlemap.data.owner.MockPhoto
import com.zerotoone.bottlemap.data.owner.MockPhotoKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OwnerMenuPhotoStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun photo(name: String, orientation: Int? = null): Uri {
        val file = File(context.cacheDir, name)
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        if (orientation != null) ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString()); saveAttributes()
        }
        return Uri.fromFile(file)
    }

    @Test fun completedPrivateCopiesAreReadableOrderedAndDeletableWithoutTouchingOriginals() {
        val store = OwnerMenuPhotoStore(context)
        val sourceA = photo("a.jpg")
        val sourceB = photo("b.jpg")
        val first = store.add(emptyList(), listOf(sourceA))
        val both = store.add(first, listOf(sourceB))
        assertEquals(first.single(), both.first())
        assertEquals(2, both.size)
        assertTrue(both.all(store::isReadable))
        assertTrue(store.size(both.last()) > 0)
        assertNotNull(store.preview(both.first()))
        store.delete(both.first())
        assertFalse(store.isReadable(both.first()))
        assertTrue(store.isReadable(both.last()))
        assertTrue(File(sourceA.path!!).exists())
        assertEquals(0, store.pruneUnreferencedCopies(listOf(both.last())))
    }

    @Test fun failedBatchRollsBackAllNewCopiesAndPreservesEarlierSelection() {
        val store = OwnerMenuPhotoStore(context)
        val earlier = store.add(emptyList(), listOf(photo("earlier.jpg")))
        val directory = File(Uri.parse(earlier.single().uri).path!!).parentFile!!
        val before = directory.listFiles()!!.map { it.name }.toSet()
        val invalid = File(context.cacheDir, "broken.jpg").apply { writeText("not an image") }
        assertTrue(runCatching { store.add(earlier, listOf(photo("good.jpg"), Uri.fromFile(invalid))) }.isFailure)
        assertEquals(before, directory.listFiles()!!.map { it.name }.toSet())
        assertTrue(store.isReadable(earlier.single()))
    }

    @Test fun exifRotationIsNormalizedAndExternalFilesCannotBeDeleted() {
        val store = OwnerMenuPhotoStore(context)
        val source = photo("rotated.jpg", ExifInterface.ORIENTATION_ROTATE_90)
        val stored = store.add(emptyList(), listOf(source)).single()
        val preview = requireNotNull(store.preview(stored))
        assertEquals(48, preview.width)
        assertEquals(32, preview.height)
        preview.recycle()
        val external = MockPhoto("external", source.toString(), MockPhotoKind.MENU_CAPTURE)
        assertFalse(store.isReadable(external))
        store.delete(external)
        assertTrue(File(source.path!!).exists())
        assertNull(store.preview(external))
    }
}
