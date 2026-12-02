package com.zerotoone.bottlemap.network

/** Confirmed API fields from §3.20. A null field is omitted by Moshi. */
data class BarChangeFieldsDto(
    val name: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val phone: String? = null,
    val phoneRemoved: Boolean = false,
)

data class BarChangeRequestDto(
    val changeRequestId: String,
    val barId: String,
    val status: String,
    val requested: BarChangeFieldsDto,
    val rejectionReason: String? = null,
    val dismissedAt: String? = null,
)

data class BarChangeRequestsDto(val items: List<BarChangeRequestDto>)
