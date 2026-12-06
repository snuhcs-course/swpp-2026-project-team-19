package com.zerotoone.bottlemap.data.owner

import android.app.Application
import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.network.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveOwnerScreenRepositoryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private fun LiveOwnerScreenRepository.snapshot(): MockOwnerSnapshot = when (val s = state.value) {
        is MockOwnerLoadState.Ready -> s.snapshot
        is MockOwnerLoadState.Empty -> s.snapshot
        else -> error("Expected loaded state: $s")
    }
    private suspend fun TestScope.repository(f: OwnerApiFixture): LiveOwnerScreenRepository {
        val repo = LiveOwnerScreenRepository(app, f.repository, { f.token }, backgroundScope)
        runCurrent()
        repo.state.first { it is MockOwnerLoadState.Ready && it.snapshot.bars.isNotEmpty() }
        return repo
    }

    @Test fun accountLoadMapsPublishedIdentityHoursAndImportHistory() = runTest {
        val f = OwnerApiFixture()
        f.bars = f.bars.map { it.copy(defaultPourMl = null,
            weeklyHours = listOf(BarWeeklyHoursDto(1, false, "18:00", "02:00")),
            activeMenuImport = OwnedMenuImportDto("active", "processing")) }
        f.history = listOf("new", "old").map { MenuImportListItemDto(it, "partial_update", "failed", 2, 1, createdAt = "2026-11-01T00:00:00Z") }
        f.applications = listOf(OwnerApplicationDto("application", "new_bar", "rejected",
            proposedBar = OwnerApplicationProposedBarDto("Proposed", "Other address", "02-1234-5678"),
            rejectionReason = "check", createdAt = "2026-11-01T00:00:00Z",
            menuPhotos = listOf(OwnerApplicationMenuPhotoDto(0, "https://example.invalid/page.jpg"))))
        val s = repository(f).snapshot()
        assertEquals("bar", s.selectedBarId)
        assertNull(s.bars.single().defaultPourMl)
        assertTrue(f.callsTo("updateOwnedBar").isEmpty())
        assertTrue(s.bars.single().weeklyHours.single().closesNextDay)
        assertEquals(listOf("old", "new", "active"), s.imports.map { it.menuImportId })
        assertEquals("row", s.menuItems.single().barMenuItemId)
        assertEquals("option", s.menuItems.single().options.single().optionId)
        assertEquals(MockApplicationStatus.REJECTED, s.applications.single().status)
        assertEquals(1, s.applications.single().registrationPhotos.size)
    }

    @Test fun logoutClearsCachedOwnerAndRegistrationDraft() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        repo.saveRegistrationDraft(MockRegistrationDraft(proposedBarName = "Private draft"))
        f.token = null
        repo.retryLoad()
        assertEquals(MockOwnerLoadState.Loading, repo.state.value)
        runCurrent()
        assertTrue(repo.snapshot().bars.isEmpty())
        assertNull(repo.snapshot().registrationDraft)
    }

    @Test fun sameAccountNetworkFailureRetainsVerifiedCacheButNewAccountCannotSeeIt() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["getMyBars"] = { throw BottleMapApiException(code = "NETWORK_ERROR", message = "offline") }
        repo.retryLoad(); runCurrent()
        assertEquals("bar", repo.snapshot().bars.single().barId)
        f.token = "different-account"
        repo.retryLoad(); runCurrent()
        repo.state.first { it == MockOwnerLoadState.NetworkUnavailable }
        assertEquals(MockOwnerLoadState.NetworkUnavailable, repo.state.value)
    }

    @Test fun saveBarSendsOnlyEditedFieldsAndPreservesDraftAcrossRefresh() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        val draft = MockRegistrationDraft(proposedBarName = "Unrelated draft")
        repo.saveRegistrationDraft(draft)
        f.handlers["updateOwnedBar"] = {
            f.bars = f.bars.map { bar -> bar.copy(description = "Description") }; f.bars.single()
        }
        repo.saveBarLive(repo.snapshot().bars.single().copy(description = "Description"))
        assertEquals(mapOf("description" to "Description"),
            f.callsTo("updateOwnedBar").single().args.last())
        assertEquals("Description", repo.snapshot().bars.single().description)
        assertEquals(draft, repo.snapshot().registrationDraft)
        repo.saveBarLive(repo.snapshot().bars.single())
        assertEquals(1, f.callsTo("updateOwnedBar").size)
    }

    @Test fun canceledApplicationDismissalIsLocalAndRemainsAfterRefresh() = runTest {
        val f = OwnerApiFixture()
        f.applications = listOf(OwnerApplicationDto("canceled-test", "new_bar", "canceled",
            proposedBar = OwnerApplicationProposedBarDto("Canceled", "Address", null),
            createdAt = "2026-11-01T00:00:00Z"))
        val repo = repository(f)
        repo.dismissCanceledApplication("canceled-test")
        repo.retryLoad()
        runCurrent()
        assertEquals(MockApplicationStatus.CANCELED, repo.snapshot().applications.single().status)
        assertTrue("canceled-test" in repo.snapshot().dismissedApplicationIds)
        assertTrue(f.callsTo("cancelOwnerApplication").isEmpty())
    }

    @Test fun serverAcknowledgedStockWriteSurvivesFailedRefresh() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["setOwnedItemSoldOut"] = {
            f.handlers["getMyBars"] = { throw BottleMapApiException(code = "NETWORK_ERROR", message = "offline") }
            f.menu.copy(items = f.menu.items.map { it.copy(soldOut = true) })
        }
        repo.setSoldOutLive("row", true)
        assertTrue(repo.snapshot().menuItems.single().soldOut)
        assertEquals(mapOf("soldOut" to true), f.callsTo("setOwnedItemSoldOut").single().args.last())
    }

    @Test fun manualMenuWritesUseServerVersionAndRejectDestructiveOptionTruncation() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["updateOwnedMenuItem"] = { f.menu }
        f.handlers["addOwnedMenuItem"] = { f.menu }
        val row = repo.snapshot().menuItems.single()
        repo.saveManualMenuItemLive(row.copy(displayNameOverride = "Renamed"), null, null)
        @Suppress("UNCHECKED_CAST") val body = f.callsTo("updateOwnedMenuItem").single().args.last() as Map<String, Any?>
        assertEquals(7, body["menuVersion"])
        assertEquals("Renamed", body["displayName"])
        assertFalse(body.containsKey("productId"))
        assertTrue(runCatching { repo.saveManualMenuItemLive(row.copy(options = List(4) { row.options.single() }), null, null) }.isFailure)
        assertEquals(1, f.callsTo("updateOwnedMenuItem").size)
        val product = MockCatalogProduct("11111111-1111-4111-8111-111111111111", "brand", "Second whisky", category = "whisky")
        repo.saveManualMenuItemLive(row.copy(barMenuItemId = "new-row", productId = product.productId), product, null)
        @Suppress("UNCHECKED_CAST") val added = f.callsTo("addOwnedMenuItem").single().args.last() as Map<String, Any?>
        assertEquals(product.productId, added["productId"])
        assertFalse(added.containsKey("kind"))
    }

    @Test fun confirmedCatalogLinkKeepsOwnersTypedNameAsDisplayName() = runTest {
        // #242: after "맞아요" the add request is productId + the owner's typed displayName (spec 3.14.3).
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["addOwnedMenuItem"] = { f.menu }
        val row = repo.snapshot().menuItems.single()
        val product = MockCatalogProduct("22222222-2222-4222-8222-222222222222", "brand",
            "Lagavulin 16 Year Old", category = "whisky")
        repo.saveManualMenuItemLive(row.copy(barMenuItemId = "new-row", productId = product.productId,
            displayNameOverride = "라가불린 16년"), product, null)
        @Suppress("UNCHECKED_CAST") val added = f.callsTo("addOwnedMenuItem").single().args.last() as Map<String, Any?>
        assertEquals(product.productId, added["productId"])
        assertEquals("라가불린 16년", added["displayName"])
        assertFalse(added.containsKey("kind"))
        assertFalse(added.containsKey("newProduct"))
    }

    @Test fun deleteResetAndConfirmationUseLatestMenuVersion() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["removeOwnedMenuItem"] = { f.menu = f.menu.copy(items = emptyList(), menuVersion = 8); f.menu }
        f.handlers["resetOwnedMenu"] = { f.menu = f.menu.copy(menuVersion = 9); f.menu }
        f.handlers["confirmOwnedMenu"] = { f.bars.single() }
        repo.deleteMenuItemLive("row")
        assertTrue(repo.snapshot().menuItems.isEmpty())
        assertEquals(7, f.callsTo("removeOwnedMenuItem").single().args.last())
        repo.clearMenuForBarLive("bar")
        assertEquals(mapOf("menuVersion" to 8), f.callsTo("resetOwnedMenu").single().args.last())
        repo.confirmMenuInformationLive("bar")
        assertEquals(mapOf("menuVersion" to 9), f.callsTo("confirmOwnedMenu").single().args.last())
    }

    @Test fun catalogSearchTrimsBoundsAndReplacesStaleActivationFlags() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["searchOwnerCatalogBrands"] = { OwnerCatalogBrandsDto(listOf(OwnerCatalogBrandDto("brand", "Brand", "alias"))) }
        f.handlers["searchOwnerCatalogProducts"] = { OwnerCatalogProductsDto(listOf(OwnerCatalogProductDto("product", "Whisky", "brand", "Brand", "whisky", isActive = false, matchedAlias = "alias"))) }
        repo.searchCatalogBrandsLive(" x ")
        repo.searchCatalogBrandsLive(" Brand ")
        assertEquals("Brand", f.callsTo("searchOwnerCatalogBrands").single().args[1])
        assertTrue(repo.searchCatalogLive(" ").isEmpty())
        repo.searchCatalogLive(" Whisky ")
        assertFalse(repo.snapshot().products.single().isActive)
        assertEquals("alias", repo.snapshot().products.single().matchedAlias)
    }

    @Test fun pollMapsExactNonProductAndMissingPriceWithoutInventingPublication() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        val image = f.job.images.single()
        f.job = f.job.copy(images = listOf(image.copy(items = image.items + listOf(
            image.items.single().copy(extractedItemId = "heading", effectiveLineType = "section_header", options = emptyList()),
            image.items.single().copy(extractedItemId = "missing-price", options = emptyList())
        ))), progress = ImportProgressDto(1,1,0))
        assertEquals(MockImportStatus.READY_FOR_REVIEW, repo.pollPhotoImportLive("import"))
        val job = repo.snapshot().imports.single()
        assertEquals(2, job.reviewVersion)
        assertEquals(MockDecisionKind.SELECT_PRODUCT, job.images.single().lines[0].decision?.kind)
        assertEquals(MockDecisionKind.CONFIRM_NON_PRODUCT, job.images.single().lines[1].decision?.kind)
        assertTrue(job.images.single().lines[2].needsPriceEntry)
        assertNull(job.images.single().lines[2].decision)
        assertTrue(f.callsTo("reviewAndApply").isEmpty())
        f.job = f.job.copy(status = "failed", failure = ImportFailureDto("EXTRACTION_FAILED", "private server detail"))
        repo.pollPhotoImportLive("import")
        assertFalse(repo.snapshot().imports.single().failureReason.orEmpty().contains("private"))
    }

    @Test fun operatingExceptionKeepsSeoulLocalDatesAndOvernightTimes() = runTest {
        val f = OwnerApiFixture()
        val repo = repository(f)
        f.handlers["setOperatingException"] = { f.bars.single() }
        f.handlers["removeOperatingException"] = { f.bars.single() }
        val day = LocalDate.of(2026,11,29).toEpochDay()
        repo.applyOperatingExceptionLive("bar", MockOperatingException("exception", MockExceptionKind.CUSTOM_HOURS,
            day, day, note = "Late", openMinutes = 18*60, closeMinutes = 2*60))
        @Suppress("UNCHECKED_CAST") val body = f.callsTo("setOperatingException").single().args.last() as Map<String, Any?>
        assertEquals("2026-11-29", body["date"])
        assertEquals("18:00", body["openTime"])
        assertEquals("02:00", body["closeTime"])
        repo.cancelOperatingExceptionLive("bar")
        assertEquals(1, f.callsTo("removeOperatingException").size)
    }
    @Test fun hiddenPhoneIsLoadedSavedAndRetainedWithoutChangingContactConsent() = runTest {
        val f=OwnerApiFixture()
        f.bars=f.bars.map { it.copy(phone="0200000000",phonePublic=false) }
        val repo=repository(f)
        assertFalse(repo.snapshot().bars.single().phonePublic)
        assertEquals("0200000000",repo.snapshot().bars.single().phone)
        f.handlers["updateOwnedBar"] = { args ->
            @Suppress("UNCHECKED_CAST") val body=args.last() as Map<String,Any?>
            f.bars=f.bars.map { it.copy(phonePublic=body["phonePublic"] as? Boolean ?: it.phonePublic) }
            f.bars.single()
        }
        for(public in listOf(true,false)) {
            repo.saveBarLive(repo.snapshot().bars.single().copy(phonePublic=public))
            assertEquals(public,repo.snapshot().bars.single().phonePublic)
            assertEquals("0200000000",repo.snapshot().bars.single().phone)
        }
        assertEquals(listOf(mapOf("phonePublic" to true),mapOf("phonePublic" to false)),
            f.callsTo("updateOwnedBar").map { it.args.last() })
    }
    @Test fun existingApplicationRetryPreservesChangedDraftAfterAttachmentFailure() = runTest {
        val f=OwnerApiFixture()
        val repo=repository(f)
        val file=java.io.File(app.cacheDir,"existing-consent-menu.png")
        val bitmap=android.graphics.Bitmap.createBitmap(16,16,android.graphics.Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
        try {
            val draft=MockRegistrationDraft(kind=MockApplicationKind.EXISTING_BAR,existingBarId="candidate",
                businessNumberDigits="1234567891",contactPhone="0200000000",storePhone="0200000000",phonePublic=false,
                initialMenuPhotos=listOf(MockPhoto("menu",android.net.Uri.fromFile(file).toString(),MockPhotoKind.MENU_CAPTURE)))
            val response=OwnerApplicationDto("claim","existing_bar","pending",
                bar=OwnerApplicationBarDto("candidate","Bar","Seoul"),businessRegistrationNumber=draft.businessNumberDigits,
                contactPhone=draft.contactPhone,contactPhonePublic=false,
                applicantNote=com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(draft),
                createdAt="2026-11-29T00:00:00Z")
            f.handlers["applyForBar"] = { f.applications=listOf(response); response }
            f.handlers["uploadApplicationMenuPhotos"] = { throw BottleMapApiException(code="NETWORK_ERROR",message="offline") }
            repo.saveRegistrationDraft(draft)
            try {repo.submitRegistrationDraftLive();fail("upload must fail")}
            catch(expected:BottleMapApiException) {assertEquals("NETWORK_ERROR",expected.code)}
            @Suppress("UNCHECKED_CAST") val body=f.callsTo("applyForBar").single().args.last() as Map<String,Any?>
            assertEquals(false,body["contactPhonePublic"])
            assertEquals(response.applicantNote,body["applicantNote"])
            assertFalse((body["applicantNote"] as String).contains(com.zerotoone.bottlemap.ui.owner.EXISTING_PUBLIC_PHONE_NOTE))
            for(changed in listOf(draft.copy(phonePublic=true),draft.copy(storePhone="0211112222"),
                draft.copy(contactPhone="01011112222"))) {
                repo.saveRegistrationDraft(changed)
                try {repo.submitRegistrationDraftLive();fail("changed phone/consent must not be acknowledged")}
                catch(expected:com.zerotoone.bottlemap.ui.common.UserInputException) {
                    assertTrue(expected.message!!.contains("이미 제출된"))
                }
                assertEquals(changed,repo.snapshot().registrationDraft)
            }
            assertEquals(1,f.callsTo("applyForBar").size)
            assertEquals(1,f.callsTo("uploadApplicationMenuPhotos").size)
            // The unchanged choice resumes the pending application without another POST.
            repo.saveRegistrationDraft(draft)
            f.handlers["uploadApplicationMenuPhotos"] = { response }
            repo.submitRegistrationDraftLive()
            assertEquals(1,f.callsTo("applyForBar").size)
            assertEquals(2,f.callsTo("uploadApplicationMenuPhotos").size)
            assertNull(repo.snapshot().registrationDraft)
            assertFalse(repo.snapshot().applications.single().phonePublic)
            assertEquals(draft.storePhone,repo.snapshot().applications.single().storePhone)
        } finally { file.delete() }
    }
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun declinedApplicationConsentIsSubmittedAndMappedBack() = runTest {
        val f=OwnerApiFixture()
        val repo=repository(f)
        val file=java.io.File(app.cacheDir,"phone-consent-cover.png")
        val bitmap=android.graphics.Bitmap.createBitmap(16,16,android.graphics.Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        val response=OwnerApplicationDto("private-application","new_bar","pending",
            proposedBar=OwnerApplicationProposedBarDto("New bar","Seoul","0200000000",false),
            createdAt="2026-11-29T00:00:00Z")
        f.handlers["applyForBar"] = { f.applications=listOf(response); response }
        f.handlers["uploadApplicationCoverPhoto"] = { response }
        repo.saveRegistrationDraft(MockRegistrationDraft(proposedBarName="New bar",proposedBarAddress="Seoul",
            businessNumberDigits="1234567891",contactPhone="01000000000",storePhone="0200000000",phonePublic=false,
            applicantGallery=listOf(MockPhoto("cover",android.net.Uri.fromFile(file).toString(),MockPhotoKind.BAR_GALLERY))))
        repo.submitRegistrationDraftLive()
        @Suppress("UNCHECKED_CAST") val body=f.callsTo("applyForBar").single().args.last() as Map<String,Any?>
        @Suppress("UNCHECKED_CAST") val proposed=body["proposedBar"] as Map<String,Any?>
        assertEquals(false,proposed["phonePublic"])
        assertEquals("0200000000",proposed["phone"])
        assertEquals(false,body["contactPhonePublic"])
        assertFalse(repo.snapshot().applications.single().phonePublic)
        assertNull(repo.snapshot().registrationDraft)
        file.delete()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun newApplicationSeparatesLinkedContactFromAnIndependentlyEnteredBarNumber() = runTest {
        val file = java.io.File(app.cacheDir, "linked-contact-cover.png")
        val bitmap = android.graphics.Bitmap.createBitmap(16,16,android.graphics.Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
        try {
            val number = "01012345678"
            for ((linked, public) in listOf(true to true, true to false, false to true)) {
                val fixture = OwnerApiFixture()
                val repo = repository(fixture)
                val businessPhone = if (linked) null else number
                val response = OwnerApplicationDto("a","new_bar","pending",
                    proposedBar=OwnerApplicationProposedBarDto("Bar","Seoul",businessPhone,public),
                    contactPhone=number,contactPhonePublic=linked && public,createdAt="2026-11-29T00:00:00Z")
                fixture.handlers["applyForBar"] = { fixture.applications=listOf(response); response }
                fixture.handlers["uploadApplicationCoverPhoto"] = { response }
                repo.saveRegistrationDraft(MockRegistrationDraft(
                    proposedBarName="Bar",proposedBarAddress="Seoul",businessNumberDigits="1234567891",
                    contactPhone=number,storePhone=number,storePhoneMatchesContact=linked,phonePublic=public,
                    applicantGallery=listOf(MockPhoto("cover",android.net.Uri.fromFile(file).toString(),MockPhotoKind.BAR_GALLERY))))
                repo.submitRegistrationDraftLive()
                val body = fixture.callsTo("applyForBar").single().args.last() as Map<*, *>
                val proposedBar = body["proposedBar"] as Map<*, *>
                assertEquals(number,body["contactPhone"])
                assertEquals(businessPhone,proposedBar["phone"])
                assertEquals(public,proposedBar["phonePublic"])
                assertEquals(linked && public,body["contactPhonePublic"])
                val savedApplication = repo.snapshot().applications.single()
                assertEquals(number,savedApplication.contactPhone)
                assertEquals(businessPhone,savedApplication.storePhone)
                assertEquals(linked && public,savedApplication.contactPhonePublic)
            }
        } finally {
            file.delete()
        }
    }
}
