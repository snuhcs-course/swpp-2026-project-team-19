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
            contactPhone="01012345678",contactPhonePublic=false,
            createdAt="2026-11-29T00:00:00Z")
        val draft=MockRegistrationDraft(storePhone="0200000000",contactPhone="01012345678",phonePublic=false)
        try {requirePendingApplicationPhone(application,draft);fail("different privacy choice")}
        catch(expected:UserInputException) {assertTrue(expected.message!!.contains("이미 제출된"))}
        requirePendingApplicationPhone(application.copy(proposedBar=application.proposedBar!!.copy(phonePublic=false)),draft)
    }
    @Test fun linkedContactRetryAcceptsMatchingCurrentAndLegacyPayloadsButChecksConsent() {
        val phone = "01012345678"
        val draft = MockRegistrationDraft(
            storePhone=phone,contactPhone=phone,storePhoneMatchesContact=true,phonePublic=true)
        val proposed = com.zerotoone.bottlemap.network.OwnerApplicationProposedBarDto("Bar","Seoul")
        val application = com.zerotoone.bottlemap.network.OwnerApplicationDto("a","new_bar","pending",
            proposedBar=proposed,contactPhone=phone,contactPhonePublic=true,createdAt="2026-11-29T00:00:00Z")
        requirePendingApplicationPhone(application,draft)
        requirePendingApplicationPhone(application.copy(proposedBar=proposed.copy(phone=phone)),draft)
        assertThrows(UserInputException::class.java) {
            requirePendingApplicationPhone(application.copy(contactPhonePublic=false),draft)
        }
        assertThrows(UserInputException::class.java) {
            requirePendingApplicationPhone(application.copy(contactPhone="01011112222"),draft)
        }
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
    @Test fun existingRetryRequiresVerifiedContactConsentAndMatchingPhoneProposal() {
        for(public in listOf(false,true)) {
            val draft=MockRegistrationDraft(kind=MockApplicationKind.EXISTING_BAR,
                storePhone="0200000000",contactPhone="0200000000",phonePublic=public)
            val application=com.zerotoone.bottlemap.network.OwnerApplicationDto("a","existing_bar","pending",
                createdAt="2026-11-29T00:00:00Z",contactPhone=draft.contactPhone,contactPhonePublic=public,
                applicantNote=com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(draft))
            requirePendingApplicationPhone(application,draft)
            for(changed in listOf(
                application.copy(contactPhonePublic=!public),
                application.copy(contactPhonePublic=null),
                application.copy(contactPhone="01011112222"),
                application.copy(applicantNote=null),
                application.copy(applicantNote=com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(
                    draft.copy(storePhone="0211112222"))),
                application.copy(applicantNote=com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(
                    draft.copy(phonePublic=!public))),
            )) {
                try {requirePendingApplicationPhone(changed,draft);fail("unverified or changed choice")}
                catch(expected:UserInputException) {assertTrue(expected.message!!.contains("이미 제출된"))}
            }
        }
    }
    @Test fun existingMockApprovalRetainsCandidateVisibilityForEitherApplicantChoice() {
        for(candidatePublic in listOf(false,true)) for(applicantPublic in listOf(false,true)) {
            val candidate=bar.copy(phonePublic=candidatePublic)
            val store=InMemoryMockOwnerStateStore(MockOwnerSnapshot(existingBarCandidates=listOf(candidate)))
            val repo=LocalOwnerMockRepository(store)
            repo.registerApplication(MockOwnerApplication("a",MockApplicationKind.EXISTING_BAR,
                MockApplicationStatus.PENDING,"Bar",barId="b",phonePublic=applicantPublic))
            // The caller cannot override the persisted candidate's visibility either.
            repo.approveForFixture("a",candidate.copy(phonePublic=!candidatePublic))
            val restored=(LocalOwnerMockRepository(store).state.value as MockOwnerLoadState.Ready).snapshot
            assertEquals(candidatePublic,restored.bars.single().phonePublic)
        }
    }
}
