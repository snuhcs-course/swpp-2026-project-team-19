package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.ui.common.UserInputException

private val MockRegistrationDraft.usesLinkedContact: Boolean
    get() = storePhoneMatchesContact && storePhone.isNotBlank() && storePhone == contactPhone

internal val MockRegistrationDraft.proposedBusinessPhone: String?
    get() = storePhone.takeUnless { usesLinkedContact || it.isBlank() }

internal val MockRegistrationDraft.contactPhonePublic: Boolean
    get() = phonePublic == true && when (kind) {
        MockApplicationKind.NEW_BAR -> usesLinkedContact
        MockApplicationKind.EXISTING_BAR -> storePhone == contactPhone
    }

/** API 3.11.2 accepts both choices; only an unanswered choice must return to consent. */
internal fun requireLiveApplicationPhoneConsent(draft:MockRegistrationDraft) {
    if(draft.phonePublic==null)
        throw UserInputException("전화번호 공개 여부를 선택해 주세요. 신청은 제출되지 않았어요.")
}

/** A retry must not acknowledge an older pending application's different privacy choice. */
internal fun requirePendingApplicationPhone(application: com.zerotoone.bottlemap.network.OwnerApplicationDto, draft: MockRegistrationDraft) {
    val matches = when(draft.kind) {
        MockApplicationKind.NEW_BAR -> {
            val proposedBar = application.proposedBar
            val samePhone = proposedBar?.phone == draft.proposedBusinessPhone ||
                // An earlier app may already have submitted the linked number in both fields.
                (draft.usesLinkedContact && proposedBar?.phone == draft.storePhone)
            proposedBar != null && proposedBar.phonePublic == draft.phonePublic && samePhone &&
                application.contactPhone == draft.contactPhone &&
                application.contactPhonePublic == draft.contactPhonePublic
        }
        MockApplicationKind.EXISTING_BAR -> draft.phonePublic != null &&
            application.applicantNote == com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(draft) &&
            application.contactPhone == draft.contactPhone &&
            application.contactPhonePublic == draft.contactPhonePublic
    }
    if(!matches)
        throw UserInputException("이미 제출된 신청의 전화번호 설정이 달라요. 신청 상태를 확인해 주세요.")
}
