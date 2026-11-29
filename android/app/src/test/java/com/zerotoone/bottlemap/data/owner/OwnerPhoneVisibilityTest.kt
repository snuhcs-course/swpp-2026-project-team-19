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
    @Test fun liveSubmissionAcceptsEitherChoiceButNeverInfersAnUnansweredChoice() {
        try {requireLiveApplicationPhoneConsent(MockRegistrationDraft(phonePublic=null));fail("unanswered")}
        catch(expected:UserInputException) {assertTrue(expected.message!!.contains("제출되지"))}
        requireLiveApplicationPhoneConsent(MockRegistrationDraft(phonePublic=false))
        requireLiveApplicationPhoneConsent(MockRegistrationDraft(phonePublic=true))
    }
    @Test fun retryCannotAcknowledgeAnOlderPublicApplicationAsPrivate() {
        val application=com.zerotoone.bottlemap.network.OwnerApplicationDto("a","new_bar","pending",
            proposedBar=com.zerotoone.bottlemap.network.OwnerApplicationProposedBarDto("Bar","Seoul","0200000000",true),
            createdAt="2026-11-29T00:00:00Z")
        val draft=MockRegistrationDraft(storePhone="0200000000",phonePublic=false)
        try {requirePendingApplicationPhone(application,draft);fail("different privacy choice")}
        catch(expected:UserInputException) {assertTrue(expected.message!!.contains("이미 제출된"))}
        requirePendingApplicationPhone(application.copy(proposedBar=application.proposedBar!!.copy(phonePublic=false)),draft)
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
