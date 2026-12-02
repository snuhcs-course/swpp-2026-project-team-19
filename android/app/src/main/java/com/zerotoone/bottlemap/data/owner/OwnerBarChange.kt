package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.data.MapPlaceSearchSource
import com.zerotoone.bottlemap.ui.common.UserInputException
import java.io.IOException

data class OwnerBarChangeFields(
    val name: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val phoneChanged: Boolean = false,
    val phone: String? = null,
)

enum class OwnerBarChangeStatus { PENDING, APPROVED, REJECTED, CANCELED }

data class OwnerBarChange(
    val id: String,
    val barId: String,
    val status: OwnerBarChangeStatus,
    val requested: OwnerBarChangeFields,
    val rejectionReason: String? = null,
)

internal fun OwnerBarChange?.visibleReview(): OwnerBarChange? =
    this?.takeIf { it.status == OwnerBarChangeStatus.PENDING || it.status == OwnerBarChangeStatus.REJECTED }

internal fun barChangeFields(
    bar: MockBar, name: String, address: String, phone: String?, prior: OwnerBarChangeFields? = null,
): OwnerBarChangeFields {
    val enteredAddress = address.trim()
    val changedAddress = enteredAddress.takeIf { it != bar.address.trim() }
    val restoredPin = prior?.takeIf {
        enteredAddress == (it.address ?: bar.address).trim() && it.latitude != null && it.longitude != null &&
            (changedAddress != null || it.latitude != bar.latitude || it.longitude != bar.longitude)
    }
    val enteredPhone = phone?.trim()?.ifBlank { null }
    return OwnerBarChangeFields(
        name = name.trim().takeIf { it != bar.name.trim() }, address = changedAddress,
        latitude = restoredPin?.latitude, longitude = restoredPin?.longitude,
        phoneChanged = enteredPhone != bar.phone, phone = enteredPhone.takeIf { it != bar.phone },
    )
}

internal fun OwnerBarChangeFields.hasChanges(): Boolean =
    name != null || address != null || latitude != null || longitude != null || phoneChanged

internal suspend fun OwnerBarChangeFields.resolveAddress(
    lookup: MapPlaceSearchSource,
): OwnerBarChangeFields {
    val enteredAddress = address ?: return this
    if (latitude != null && longitude != null) return this
    val places = try {
        lookup.search(enteredAddress)
    } catch (failure: IOException) {
        throw UserInputException("주소 위치를 확인하지 못했어요. 잠시 후 다시 시도해 주세요.")
    }
    val point = places.map { it.coordinate }.distinct().singleOrNull()
        ?: throw UserInputException("주소 위치를 특정할 수 없어요. 도로명과 건물 번호를 확인해 주세요.")
    return copy(latitude = point.latitude, longitude = point.longitude)
}
