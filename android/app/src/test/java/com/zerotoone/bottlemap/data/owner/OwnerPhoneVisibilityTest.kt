package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.ui.common.UserInputException
import com.zerotoone.bottlemap.ui.owner.registrationResumePage
import com.zerotoone.bottlemap.ui.owner.registrationStorePhoneChanged
import org.junit.Assert.*
import org.junit.Test

class OwnerPhoneVisibilityTest {
    private val bar=MockBar("b","Bar","서울",phone="01000000000")
    @Test fun mockPrivatePhonePersistsButCustomerPreviewCannotExposeIt() {
        val store=InMemoryMockOwnerStateStore(MockOwnerSnapshot(bars=listOf(bar)))
        val repo=LocalOwnerMockRepository(store)
        repo.saveBar(bar.copy(phonePublic=false))
        val restored=LocalOwnerMockRepository(store)
        val state=restored.state.value as MockOwnerLoadState.Ready
        assertEquals(bar.phone,state.snapshot.bars.single().phone)
        assertFalse(state.snapshot.bars.single().phonePublic)
        assertNull(restored.preview("b",0)?.bar?.phone)
        restored.saveBar(state.snapshot.bars.single().copy(phonePublic=true))
        assertEquals(bar.phone,restored.preview("b",0)?.bar?.phone)
    }
    @Test fun liveDoesNotInventPrivatePhoneStorageOrAcknowledgeUnsupportedWithdrawal() {
        try {requireLivePhoneVisibility(bar,bar.copy(phonePublic=false));fail("private storage unsupported")}
        catch(expected:UserInputException) {assertTrue(expected.message!!.contains("저장되지"))}
        requireLivePhoneVisibility(bar,bar.copy(name="Edited"))
        requireLivePhoneVisibility(bar.copy(phone=null,phonePublic=false),bar)
        // Explicitly removing the number is supported. It is never done implicitly by unchecking.
        requireLivePhoneVisibility(bar,bar.copy(phone=null,phonePublic=false))
    }
    @Test fun liveSubmissionRequiresExplicitConsentAndNeverInfersItFromLegacyDrafts() {
        for(consent in listOf(null,false)) {
            try {requireLiveApplicationPhoneConsent(MockRegistrationDraft(phonePublic=consent));fail("no consent")}
            catch(expected:UserInputException) {assertTrue(expected.message!!.contains("제출되지"))}
        }
        requireLiveApplicationPhoneConsent(MockRegistrationDraft(phonePublic=true))
    }
    @Test fun changingTheNumberInvalidatesItsPriorConsentAndOldReviewCheckpoint() {
        val photo=MockPhoto("photo","content://mock",MockPhotoKind.MENU_CAPTURE)
        val draft=MockRegistrationDraft(contactPhone="01000000000",storePhone="0200000000",
            phonePublic=true,resumePageKey="REVIEW",initialMenuPhotos=listOf(photo))
        val edited=registrationStorePhoneChanged(draft,"0200001111")
        assertNull(edited.phonePublic)
        assertEquals("BARPHONE",registrationResumePage(edited))
        assertEquals("REVIEW",registrationResumePage(draft))
        assertEquals("REVIEW",registrationResumePage(draft.copy(phonePublic=false)))
    }
}
