package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.ui.common.UserInputException

/**
 * TODO(Backend contract): phonePublic is an Android/Mock domain property, NOT a DTO.
 * The approved UI controls the bar number itself. API 3.7 ownerContactPhonePublic
 * controls only fallback owner contact consent and cannot implement this property.
 * Never send an invented field, erase the private number, or acknowledge a fake save.
 */
internal fun requireLivePhoneVisibility(old:MockBar, updated:MockBar) {
    if(!updated.phonePublic && !updated.phone.isNullOrBlank())
        throw UserInputException("매장 전화번호의 공개 여부는 아직 서버에 저장할 수 없어요. 변경 내용은 저장되지 않았어요.")
}

internal fun requireLiveApplicationPhoneConsent(draft:MockRegistrationDraft) {
    if(draft.phonePublic!=true)
        throw UserInputException("매장 전화번호의 공개 여부는 서버 연동을 준비 중이에요. 신청은 제출되지 않았어요.")
}
