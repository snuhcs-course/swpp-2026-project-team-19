package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.ui.common.UserInputException

/** API 3.11.2 accepts both choices; only an unanswered choice must return to consent. */
internal fun requireLiveApplicationPhoneConsent(draft:MockRegistrationDraft) {
    if(draft.phonePublic==null)
        throw UserInputException("전화번호 공개 여부를 선택해 주세요. 신청은 제출되지 않았어요.")
}

/** A retry must not acknowledge an older pending application's different privacy choice. */
internal fun requirePendingApplicationPhone(application: com.zerotoone.bottlemap.network.OwnerApplicationDto, draft: MockRegistrationDraft) {
    val matches = when(draft.kind) {
        MockApplicationKind.NEW_BAR -> application.proposedBar?.phonePublic == draft.phonePublic &&
            application.proposedBar?.phone.orEmpty() == draft.storePhone
        MockApplicationKind.EXISTING_BAR -> draft.phonePublic != null &&
            application.applicantNote == com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(draft) &&
            application.contactPhone == draft.contactPhone &&
            application.contactPhonePublic == (draft.phonePublic == true && draft.storePhone == draft.contactPhone)
    }
    if(!matches)
        throw UserInputException("이미 제출된 신청의 전화번호 설정이 달라요. 신청 상태를 확인해 주세요.")
}
