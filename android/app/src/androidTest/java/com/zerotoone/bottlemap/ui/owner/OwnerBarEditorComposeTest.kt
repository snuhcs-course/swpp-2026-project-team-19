package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performTextReplacement
import com.zerotoone.bottlemap.data.owner.MockOwnerSnapshot
import com.zerotoone.bottlemap.data.owner.MockOwnerStateStore
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.ui.common.ActionErrorNotices
import com.zerotoone.bottlemap.ui.common.UxToast
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.exifinterface.media.ExifInterface
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerotoone.bottlemap.data.owner.InMemoryMockOwnerStateStore
import com.zerotoone.bottlemap.data.owner.LocalOwnerMockRepository
import com.zerotoone.bottlemap.data.owner.OwnerMockFixtures
import com.zerotoone.bottlemap.data.owner.MockExceptionKind
import com.zerotoone.bottlemap.data.owner.MockOperatingException
import com.zerotoone.bottlemap.data.owner.MockPhoto
import com.zerotoone.bottlemap.data.owner.MockPhotoKind
import com.zerotoone.bottlemap.data.owner.MockBrand
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android-connected Compose tests; these require an emulator or USB device.
 * CI's JVM JUnit task does not execute this source set.
 */
@RunWith(AndroidJUnit4::class)
class OwnerBarEditorComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun unchangedInfoDisablesSave() {
        val repository = LocalOwnerMockRepository(InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        val vm = OwnerMockViewModel(repository)
        compose.setContent {
            MaterialTheme { OwnerInfoHtmlV4Screen(vm.state.collectAsState().value, vm, {}, {}) }
        }
        compose.onNodeWithTag("owner-info-save").assertIsNotEnabled()
    }

    @Test fun changedBarSaveNetworkFailureKeepsInputAndAllowsImmediateRetry() {
        val store = object : MockOwnerStateStore {
            var saved = OwnerMockFixtures.registeredBar()
            var offline = false
            override fun read(): MockOwnerSnapshot? = saved
            override fun write(snapshot: MockOwnerSnapshot) {
                if (offline) throw BottleMapApiException(code = "NETWORK_ERROR", message = "raw socket trace")
                saved = snapshot
            }
        }
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(store))
        var backs = 0
        var notices = 0
        val expectedDescription = "입력 보존 소개"
        compose.setContent { MaterialTheme {
            var toast by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                ActionErrorNotices.networkErrors.collect {
                    notices++
                    toast = ActionErrorNotices.NETWORK_MESSAGE
                }
            }
            Box {
                OwnerInfoHtmlV4Screen(vm.state.collectAsState().value, vm, { backs++ }, {})
                toast?.let { UxToast(it) }
            }
        } }
        compose.onNodeWithTag("owner-info-intro").performTextReplacement(expectedDescription)
        compose.runOnIdle { store.offline = true }
        repeat(2) { attempt ->
            compose.onNodeWithTag("owner-info-save").performScrollTo().assertIsEnabled().performClick()
            compose.onNodeWithTag("ux-toast").assertIsDisplayed()
            compose.onNodeWithText(ActionErrorNotices.NETWORK_MESSAGE).assertIsDisplayed()
            compose.onNodeWithText("raw socket trace").assertDoesNotExist()
            compose.onNodeWithText("다시 시도").assertDoesNotExist()
            compose.onNodeWithTag("owner-info-intro").assertTextEquals(expectedDescription)
            compose.runOnIdle {
                assertEquals(attempt + 1, notices)
                assertEquals(0, backs)
            }
        }
        compose.runOnIdle { store.offline = false }
        compose.onNodeWithTag("owner-info-save").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, backs)
            assertEquals(expectedDescription, store.saved.bars.first().description)
        }
    }

    @Test fun requestingNameDoesNotChangeThePublishedName() {
        val repository = LocalOwnerMockRepository(InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        val vm = OwnerMockViewModel(repository)
        var exits = 0
        compose.setContent {
            MaterialTheme {
                OwnerBarBasicInfoScreen(
                    state = vm.state.collectAsState().value, viewModel = vm,
                    onBack = { exits++ },
                )
            }
        }
        val initial = vm.preview("fixture-bar", 0)!!.bar.name
        compose.onNodeWithTag("owner-info-name").performTextClearance()
        compose.onNodeWithTag("owner-info-name").performTextInput("바뀐 매장")
        compose.runOnIdle {
            assertEquals(initial, vm.preview("fixture-bar", 0)!!.bar.name)
        }
        compose.onNodeWithTag("owner-bar-change-submit").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(initial, vm.preview("fixture-bar", 0)!!.bar.name)
            val state = vm.state.value as com.zerotoone.bottlemap.data.owner.MockOwnerLoadState.Ready
            assertEquals("바뀐 매장", state.snapshot.barChangeRequests.getValue("fixture-bar").requested.name)
            assertEquals(1, exits)
        }
    }

    @Test fun unsavedBackShowsConfirmationAndPreservesUntilExplicitDiscard() {
        val repository = LocalOwnerMockRepository(InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        val vm = OwnerMockViewModel(repository)
        var exited = false
        compose.setContent {
            MaterialTheme {
                OwnerInfoHtmlV4Screen(
                    vm.state.collectAsState().value, vm, onBack = { exited = true },
                    onPhotos = {}
                )
            }
        }
        val initial = vm.preview("fixture-bar", 0)!!.bar.name
        compose.onNodeWithTag("owner-info-intro").performTextClearance()
        compose.onNodeWithTag("owner-info-intro").performTextInput("임시 텍스트")
        compose.onNodeWithContentDescription("뒤로가기").performClick()
        compose.onNodeWithText("변경을 취소할까요?").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(false, exited)
            assertEquals(initial, vm.preview("fixture-bar", 0)!!.bar.name)
        }
        compose.onNodeWithText("계속 편집").performClick()
        compose.onNodeWithContentDescription("뒤로가기").performClick()
        compose.onNodeWithText("변경 취소").performClick()
        compose.runOnIdle {
            assertEquals(initial, vm.preview("fixture-bar", 0)!!.bar.name)
            assertEquals(true, exited)
        }
    }

    @Test fun inlineTagSelectionOnlyReachesCustomerAfterFormSave() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        compose.setContent {
            MaterialTheme {
                OwnerInfoHtmlV4Screen(
                    vm.state.collectAsState().value, vm,
                    onBack = {}, onPhotos = {})
            }
        }
        val before = vm.preview("fixture-bar", 0)!!.bar.tags
        compose.onNodeWithTag("owner-tag-search").performTextInput("혼술바")
        compose.runOnIdle { assertEquals(before, vm.preview("fixture-bar", 0)!!.bar.tags) }
        compose.onNodeWithText("혼술바 ＋").performScrollTo().performClick()
        compose.onNodeWithText("혼술바 ×").assertExists()
        compose.onNodeWithTag("owner-info-save").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(true, vm.preview("fixture-bar", 0)!!.bar.tags.contains("혼술바"))
        }
    }

    @Test fun selectingCoverInTwoColumnGridImmediatelyUpdatesSharedPreview() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val old = vm.preview("fixture-bar", 0)!!.bar
        val first = com.zerotoone.bottlemap.data.owner.MockPhoto(
            "first", "content://mock/first",
            com.zerotoone.bottlemap.data.owner.MockPhotoKind.BAR_GALLERY)
        val second = first.copy(photoId = "second", uri = "content://mock/second")
        vm.saveBar(old.copy(gallery = listOf(first, second)))
        compose.setContent {
            MaterialTheme {
                OwnerPhotoHtmlV4Screen(
                    vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithTag("owner-photo-tile-1").performClick()
        compose.onNodeWithText("대표 사진 등록").performClick()
        compose.runOnIdle {
            assertEquals("second", vm.preview("fixture-bar", 0)!!.bar.gallery.first().photoId)
        }
    }

    @Test fun customerPreviewExpandsScheduleFromStatusArrowWithoutPourLabel() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val saved = vm.preview("fixture-bar", 0)!!.bar.copy(
            defaultPourMl = 45,
            weeklyHours = listOf(com.zerotoone.bottlemap.data.owner.MockWeeklyHours(
                1, false, openMinutes = 18 * 60, closeMinutes = 2 * 60,
                closesNextDay = true))
        )
        vm.saveBar(saved)
        compose.setContent {
            MaterialTheme {
                OwnerPreviewHtmlV4Screen(vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithText("기본 잔 용량", substring = true).assertDoesNotExist()
        compose.onNodeWithText("영업시간", substring = false).assertDoesNotExist()
        compose.onNodeWithTag("owner-preview-hours-toggle").performClick()
        compose.onNodeWithText("18:00 – 익일 02:00", substring = true)
            .assertIsDisplayed()
    }

    @Test fun customerPreviewMapPhonePanelsAndManageReturnFollowHtmlV4() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val current = vm.preview("fixture-bar", 0)!!.bar
        vm.saveBar(current.copy(address = "서울시 관악구 관악로 20",
            phone = "02-1234-5678"))
        var manageCount = 0
        compose.setContent {
            MaterialTheme {
                OwnerPreviewHtmlV4Screen(
                    vm.state.collectAsState().value, vm, onBack = {},
                    onManage = { manageCount++ })
            }
        }
        compose.onNodeWithText("지도").performScrollTo().performClick()
        compose.onNodeWithText("서울시 관악구 관악로 20").assertIsDisplayed()
        compose.onNodeWithText("전화").performClick()
        compose.onNodeWithText("02-1234-5678").assertIsDisplayed()
        compose.onNodeWithTag("owner-preview-manage").performClick()
        compose.runOnIdle { assertEquals(1, manageCount) }
    }

    @Test fun operatingCustomerNoteStopsAt100CharactersWithoutCounter() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        compose.setContent {
            MaterialTheme {
                OwnerOperatingQuickScreen(
                    vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithText("오늘 휴무").performClick()
        compose.onNodeWithTag("owner-operating-note").performTextInput("가".repeat(115))
        val actual = compose.onNodeWithTag("owner-operating-note")
            .fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("가".repeat(100), actual)
        compose.onNodeWithText("100자", substring = true).assertDoesNotExist()
    }

    @Test fun customerStatusNoteAppearsAboveLabelOnlyWhenRequested() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val today = ownerToday(System.currentTimeMillis()).toEpochDay()
        val initial = vm.preview("fixture-bar", 0)!!.bar
        vm.saveBar(initial.copy(exceptions = listOf(
            MockOperatingException(
                "qa-tooltip", MockExceptionKind.CLOSED_TODAY, today, today,
                note = "내부 사정",
            )
        )))
        compose.setContent {
            MaterialTheme {
                OwnerPreviewHtmlV4Screen(vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithText("내부 사정").assertDoesNotExist()
        compose.onNodeWithTag("owner-preview-status-label").performClick()
        compose.onNodeWithTag("owner-preview-status-note").assertIsDisplayed()
        compose.onNodeWithText("내부 사정").assertIsDisplayed()
        compose.onNodeWithTag("owner-preview-status-label").performClick()
        compose.onNodeWithText("내부 사정").assertDoesNotExist()
    }

    @Test fun photoPopupCoversImageAndCloseDoesNotAlterSavedGallery() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val original = vm.preview("fixture-bar", 0)!!.bar
        val first = MockPhoto("first-photo", "content://mock/first", MockPhotoKind.BAR_GALLERY)
        val second = MockPhoto("second-photo", "content://mock/second", MockPhotoKind.BAR_GALLERY)
        vm.saveBar(original.copy(gallery = listOf(first, second)))
        compose.setContent {
            MaterialTheme {
                OwnerPhotoHtmlV4Screen(vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithTag("owner-photo-tile-1").performClick()
        compose.onNodeWithTag("owner-photo-action-panel").assertIsDisplayed()
        compose.onNodeWithText("대표 사진 등록").assertIsDisplayed()
        compose.onNodeWithText("삭제하기").assertIsDisplayed()
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithTag("owner-photo-action-panel").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(first, second),
                vm.preview("fixture-bar", 0)!!.bar.gallery)
        }
    }

    @Test fun customerPreviewShowsFourthSavedServingOption() {
        val repo = LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        val brand = MockBrand("brand-1", "Brand A")
        repo.saveBrand(brand)
        repo.saveCatalogProduct(MockCatalogProduct("product-12", "brand-1",
            "Bottle 12", ageYears = 12))
        repo.saveMenuItem(MockBarMenuItem("menu-1", "fixture-bar", "product-12",
            (1..4).map { i ->
                MockMenuOption("option-$i", pourMl = i * 15, priceKrw = i * 1000)
            }))
        val preview = repo.preview("fixture-bar", 0)!!
        compose.setContent {
            MaterialTheme {
                OwnerPreviewV4Menu(preview.bar, preview, listOf(brand), 0)
            }
        }
        // Search expands the matching category independent of initial grouping.
        compose.onNodeWithTag("owner-preview-menu-search").performTextInput("Bottle")
        compose.onNodeWithText("15ml").assertExists()
        compose.onNodeWithText("45ml").assertExists()
        compose.onNodeWithText("60ml").assertExists()
        compose.onNodeWithText("4,000원").assertExists()
    }

    @Test fun storedPhotoRendererAppliesExifRotateAndMirrorVariants() {
        val pixels = Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888)
        pixels.eraseColor(AndroidColor.WHITE)
        pixels.setPixel(0, 0, AndroidColor.RED)
        pixels.setPixel(1, 0, AndroidColor.GREEN)
        pixels.setPixel(0, 2, AndroidColor.BLUE)
        val upright = orientOwnerStoredBitmap(pixels, ExifInterface.ORIENTATION_NORMAL)
        assertEquals(2, upright.width)
        assertEquals(3, upright.height)
        assertEquals(AndroidColor.RED, upright.getPixel(0, 0))
        val rotated = orientOwnerStoredBitmap(pixels, ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(3, rotated.width)
        assertEquals(2, rotated.height)
        assertEquals(AndroidColor.RED, rotated.getPixel(2, 0))
        val mirrored = orientOwnerStoredBitmap(pixels, ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertEquals(2, mirrored.width)
        assertEquals(AndroidColor.RED, mirrored.getPixel(1, 0))
        val transposed = orientOwnerStoredBitmap(pixels, ExifInterface.ORIENTATION_TRANSPOSE)
        assertEquals(3, transposed.width)
        assertEquals(2, transposed.height)
        assertEquals(AndroidColor.RED, transposed.getPixel(0, 0))
    }

    @Test fun photoGalleryDoesNotLaunchPickerPastFifteenPhotos() {
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar())))
        val original = vm.preview("fixture-bar", 0)!!.bar
        val photos = (1..MAX_OWNER_BAR_GALLERY_PHOTOS).map { i ->
            MockPhoto("photo-$i", "content://mock/photo-$i", MockPhotoKind.BAR_GALLERY)
        }
        vm.saveBar(original.copy(gallery = photos))
        compose.setContent {
            MaterialTheme {
                OwnerPhotoHtmlV4Screen(vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithTag("owner-photo-add").performClick()
        compose.onNodeWithText("매장 사진은 최대 15장까지 등록할 수 있어요.").assertExists()
        compose.runOnIdle {
            assertEquals(photos, vm.preview("fixture-bar", 0)!!.bar.gallery)
        }
    }

    @Test fun photoEditorUsesImmediateActionsAndDoneButton() {
        val vm = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        )
        compose.setContent {
            MaterialTheme {
                OwnerPhotoHtmlV4Screen(vm.state.collectAsState().value, vm, onBack = {})
            }
        }
        compose.onNodeWithTag("owner-photo-add").assertExists()
        compose.onNodeWithTag("owner-photo-done").assertExists()
    }
    @Test fun basicInfoPrefillsEditableAddressAndShowsOnlyRequestedPhoneOnReceipt() {
        val initial = OwnerMockFixtures.registeredBar()
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(InMemoryMockOwnerStateStore(initial)))
        compose.setContent {
            MaterialTheme { OwnerBarBasicInfoScreen(vm.state.collectAsState().value, vm, {}) }
        }
        compose.onNodeWithTag("owner-info-address").assertTextEquals(initial.bars.single().address)
        compose.onNodeWithText("지도 위치 확인").assertDoesNotExist()
        compose.onNodeWithTag("owner-info-phone").performScrollTo().performTextReplacement("02-111-2222")
        compose.onNodeWithTag("owner-bar-change-submit").performScrollTo().performClick()
        compose.onNodeWithText("변경 요청 내용").assertExists()
        compose.onNodeWithText("02-111-2222").assertExists()
        compose.onNodeWithText("현재 등록된 정보").assertDoesNotExist()
        compose.onNodeWithText(initial.bars.single().address).assertDoesNotExist()
    }

    @Test fun phonePublicSwitchSavesIndependentlyAndPreviewMasksIt() {
        val initial=OwnerMockFixtures.registeredBar().let { state ->
            state.copy(bars=state.bars.map { it.copy(phone="0200000000",phonePublic=true) })
        }
        val repository=LocalOwnerMockRepository(InMemoryMockOwnerStateStore(initial))
        val vm=OwnerMockViewModel(repository)
        compose.setContent {
            MaterialTheme { OwnerBarBasicInfoScreen(vm.state.collectAsState().value, vm, {}) }
        }
        val original=vm.preview("fixture-bar",0)!!.bar.phone
        compose.onNodeWithTag("owner-info-phone-public").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(null,vm.preview("fixture-bar",0)!!.bar.phone)
            val state=vm.state.value as com.zerotoone.bottlemap.data.owner.MockOwnerLoadState.Ready
            assertEquals(original,state.snapshot.bars.single().phone)
            assertEquals(false,state.snapshot.bars.single().phonePublic)
        }
    }
}

