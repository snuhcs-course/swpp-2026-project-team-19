package com.zerotoone.bottlemap.ui.owner

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.network.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MenuUploadViewModelTest {
    private val models = mutableListOf<MenuUploadViewModel>()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    @Before fun mainDispatcher() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun resetDispatcher() { models.forEach { it.viewModelScope.cancel() }; Dispatchers.resetMain() }
    private suspend fun TestScope.settle(vm: MenuUploadViewModel) {
        runCurrent()
        vm.state.first { !it.loadingBars && !it.selectionBusy && !it.working }
        runCurrent()
    }
    private fun model(f: OwnerApiFixture, saved: SavedStateHandle = SavedStateHandle()) =
        MenuUploadViewModel(app, saved, f.repository).also { models += it }
    private fun photo(name: String = "menu.png"): Uri {
        val file = File(app.cacheDir, name)
        val bitmap = Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return Uri.fromFile(file)
    }

    @Test fun defaultSavedStateFactoryCreatesProductionConstructor() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            // Exercise the reflection path used by MenuUploadScreen's viewModel(),
            // rather than the three-argument fake-repository test constructor.
            val vm = ViewModelProvider(controller.get())[MenuUploadViewModel::class.java]
            models += vm
            assertTrue(vm.state.value.loadingBars)
            // The main test dispatcher has not started the default repository
            // request; cancel it before yielding so no real auth/API is touched.
            vm.viewModelScope.cancel()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun loadRestoresValidBarAndModeAndFailureCanRetry() = runTest {
        val f = OwnerApiFixture()
        f.handlers["getMyBars"] = { error("offline") }
        val saved = SavedStateHandle(mapOf("ownerSelectedBarId" to "gone", "ownerImportMode" to "FULL_REPLACE"))
        val vm = model(f, saved)
        settle(vm)
        assertFalse(vm.state.value.loadingBars)
        assertEquals("offline", vm.state.value.errorMessage)
        f.handlers["getMyBars"] = { MyOwnedBarsDto(f.bars) }
        vm.loadBars(); settle(vm)
        assertEquals("bar", vm.state.value.selectedBarId)
        assertEquals("bar", saved.get<String>("ownerSelectedBarId"))
        assertEquals(ImportModeUi.FULL_REPLACE, vm.state.value.mode)
        vm.setMode(ImportModeUi.PARTIAL_UPDATE)
        assertEquals("PARTIAL_UPDATE", saved.get<String>("ownerImportMode"))
    }

    @Test fun selectionDeduplicatesRemovesAndPersistsAcrossRecreation() = runTest {
        val f = OwnerApiFixture()
        val saved = SavedStateHandle()
        val vm = model(f, saved)
        settle(vm)
        val uri = photo()
        vm.addImages(listOf(uri, uri)); settle(vm)
        assertEquals(1, vm.state.value.selectedImages.size)
        assertTrue(vm.state.value.errorMessage!!.contains("duplicate"))
        val restored = model(f, saved); settle(restored)
        assertEquals(listOf(uri.toString()), restored.state.value.selectedImages.map { it.uri })
        restored.removeImage("missing")
        assertEquals(1, restored.state.value.selectedImages.size)
        restored.removeImage(uri.toString())
        assertTrue(restored.state.value.selectedImages.isEmpty())
        assertTrue(File(uri.path!!).exists())
    }

    @Test fun completeBatchUploadPollsThenClearsSelectionOnlyAfterNavigation() = runTest {
        val f = OwnerApiFixture()
        var polls = 0
        f.handlers["getMenuImport"] = {
            polls++
            f.job.copy(status = if (polls == 1) "processing" else "ready_for_review",
                progress = ImportProgressDto(1, if (polls == 1) 0 else 1, 0), pollAfterMs = 1)
        }
        f.handlers["uploadMenuImport"] = { MenuImportAcceptedDto("import", "uploaded", 1, "/api/menu-imports/import", 1) }
        val vm = model(f); settle(vm)
        vm.addImages(listOf(photo())); settle(vm)
        vm.upload(); settle(vm)
        assertEquals(2, polls)
        assertEquals("import", vm.state.value.openReviewImportId)
        assertFalse(vm.state.value.working)
        assertEquals(1, vm.state.value.selectedImages.size)
        vm.consumeReviewNavigation()
        assertNull(vm.state.value.openReviewImportId)
        assertTrue(vm.state.value.selectedImages.isEmpty())
    }

    @Test fun interruptedUploadReusesPreparedBytesAndKey() = runTest {
        val f = OwnerApiFixture()
        var attempts = 0
        f.handlers["uploadMenuImport"] = {
            if (++attempts == 1) throw BottleMapApiException(code = "NETWORK_ERROR", message = "offline")
            MenuImportAcceptedDto("import", "uploaded", 1, "/api/menu-imports/import", 0)
        }
        val vm = model(f); settle(vm)
        val uri = photo()
        vm.addImages(listOf(uri)); settle(vm)
        vm.upload(); settle(vm)
        assertFalse(vm.state.value.working)
        assertTrue(vm.state.value.errorMessage!!.contains("same images and key"))
        File(uri.path!!).delete() // retry must use the already validated immutable bytes
        vm.upload(); settle(vm)
        val calls = f.callsTo("uploadMenuImport")
        assertEquals(2, calls.size)
        assertEquals(calls.first().args[1], calls.last().args[1])
        assertEquals("import", vm.state.value.openReviewImportId)
    }

    @Test fun terminalExtractionFailureRequiresExplicitNewAttempt() = runTest {
        val f = OwnerApiFixture()
        f.job = f.job.copy(status = "failed", failure = ImportFailureDto("EXTRACTION_FAILED", "Unreadable"))
        f.handlers["uploadMenuImport"] = { MenuImportAcceptedDto("import", "uploaded", 1, "/api/menu-imports/import", 0) }
        val vm = model(f); settle(vm)
        vm.addImages(listOf(photo())); settle(vm)
        vm.upload(); settle(vm)
        assertTrue(vm.state.value.failedImportRequiresNewAttempt)
        vm.upload(); settle(vm)
        assertEquals(1, f.callsTo("uploadMenuImport").size)
        vm.startNewAttemptAfterFailure()
        assertFalse(vm.state.value.failedImportRequiresNewAttempt)
        assertEquals(1, vm.state.value.selectedImages.size)
    }

    @Test fun continuingExistingImportRetriesNetworkAndHandlesAlreadyApplied() = runTest {
        val f = OwnerApiFixture()
        f.bars = f.bars.map { it.copy(activeMenuImport = OwnedMenuImportDto("import", "processing")) }
        var polls = 0
        f.handlers["getMenuImport"] = {
            if (++polls == 1) throw BottleMapApiException(code = "NETWORK_ERROR", message = "offline")
            f.job.copy(status = "applied")
        }
        val vm = model(f); settle(vm)
        vm.continueActiveImport(); settle(vm)
        assertEquals(2, polls)
        assertFalse(vm.state.value.working)
        assertTrue(f.callsTo("uploadMenuImport").isEmpty())
        assertEquals(2, f.callsTo("getMyBars").size)
    }

    @Test fun unreadableImageNeverStartsAnUploadAndCameraLaunchFailureUnblocksEditing() = runTest {
        val f = OwnerApiFixture()
        val vm = model(f); settle(vm)
        vm.addImages(listOf(Uri.fromFile(File(app.cacheDir, "does-not-exist")))); settle(vm)
        assertTrue(vm.state.value.selectedImages.isEmpty())
        assertFalse(vm.state.value.selectionBusy)
        assertNotNull(vm.state.value.errorMessage)
        vm.cameraLaunchFailed("No camera")
        assertFalse(vm.state.value.cameraPending)
        assertTrue(vm.state.value.errorMessage!!.contains("No camera"))
        vm.discardInterruptedCamera(); vm.discardCameraPreview()
        assertTrue(f.callsTo("uploadMenuImport").isEmpty())
    }
}
