package com.zerotoone.bottlemap.data.owner

import java.util.Locale

data class OwnerBarChangeFields(
    val name: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    // Mock only. Phone changes are not accepted by spec 3.20.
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

/** Only changed fields go to §3.20. An address always travels with the verified coordinate pair. */
internal fun barChangeFields(
    bar: MockBar, name: String, address: String, latitude: Double?, longitude: Double?,
    phone: String?, allowPhoneChange: Boolean,
): OwnerBarChangeFields {
    val addressChanged = address.trim() != bar.address.trim()
    fun compare(value: Double?) = value?.let { String.format(Locale.ROOT, "%.6f", it) }
    val pinChanged = latitude != null && longitude != null &&
        (compare(latitude) != compare(bar.latitude) || compare(longitude) != compare(bar.longitude))
    val sendPin = addressChanged || pinChanged
    val normalizedPhone = phone?.trim()?.ifBlank { null }
    return OwnerBarChangeFields(
        name = name.trim().takeIf { it != bar.name.trim() },
        address = address.trim().takeIf { addressChanged },
        latitude = latitude.takeIf { sendPin },
        longitude = longitude.takeIf { sendPin },
        phoneChanged = allowPhoneChange && normalizedPhone != bar.phone,
        phone = normalizedPhone.takeIf { allowPhoneChange },
    )
}

internal fun OwnerBarChangeFields.hasChanges(): Boolean =
    name != null || address != null || latitude != null || longitude != null || phoneChanged
