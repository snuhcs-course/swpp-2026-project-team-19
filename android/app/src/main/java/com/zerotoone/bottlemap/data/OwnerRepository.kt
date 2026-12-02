package com.zerotoone.bottlemap.data

import com.zerotoone.bottlemap.network.ApiClient
import com.zerotoone.bottlemap.network.BarDto
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.network.OwnerEndpoint
import com.zerotoone.bottlemap.network.MenuImportAcceptedDto
import com.zerotoone.bottlemap.network.MenuImportStatusDto
import com.zerotoone.bottlemap.network.ReviewAndApplyRequestDto
import com.zerotoone.bottlemap.network.ReviewAppliedResponseDto
import com.zerotoone.bottlemap.network.ReviewDraftSaveRequestDto
import com.zerotoone.bottlemap.network.ReviewDraftSavedResponseDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class OwnerRepository(
    private val api: () -> com.zerotoone.bottlemap.network.OwnerApi = { OwnerEndpoint.api },
    private val accessToken: suspend () -> String? = { AppAuth.gateway.currentAccessTokenOrNull() },
    private val refreshToken: suspend (String) -> String? = { AppAuth.gateway.refreshAccessTokenAfter401(it) },
    private val logout: suspend () -> Unit = { AppAuth.gateway.logout() },
) {
    suspend fun getBarChangeRequests(barId: String) =
        withOwnerAuth { api().getBarChangeRequests(it, barId).items }

    suspend fun getOwnedBar(barId: String) = withOwnerAuth { api().getOwnedBar(it, barId) }

    suspend fun requestBarChange(barId: String, fields: Map<String, Any>) =
        withOwnerAuth { api().requestBarChange(it, barId, fields) }

    suspend fun dismissBarChange(id: String) = withOwnerAuth { api().dismissBarChange(it, id) }
    suspend fun closeBar(barId: String) = withOwnerAuth { api().closeBar(it, barId) }
    suspend fun hideClosedBar(barId: String) = withOwnerAuth { api().hideClosedBar(it, barId) }

    suspend fun cancelBarChange(changeRequestId: String) =
        withOwnerAuth { api().cancelBarChange(it, changeRequestId) }

    /**
     * All production owner endpoints use the exact Supabase session shared with /api/me.
     * TEMP_AUTH_ENABLED is disabled on the deployed server.
     */
    private suspend fun <T> withOwnerAuth(block: suspend (String) -> T): T {
        val first = accessToken()
            ?: throw BottleMapApiException(code = "UNAUTHENTICATED", message = "로그인이 필요합니다.")
        try {
            return ApiClient.call { block("Bearer $first") }
        } catch (error: BottleMapApiException) {
            if (error.code != "UNAUTHENTICATED") throw error
            val refreshed = refreshToken(first)
                ?: throw BottleMapApiException(
                    code = "NETWORK_ERROR",
                    message = "로그인 세션을 갱신하지 못했어요. 연결을 확인해 주세요.",
                )
            try {
                return ApiClient.call { block("Bearer $refreshed") }
            } catch (retryError: BottleMapApiException) {
                if (retryError.code == "UNAUTHENTICATED") {
                    // A second Owner 401 means the new Supabase token was rejected.
                    logout()
                }
                throw retryError
            }
        }
    }

    suspend fun searchCatalogBrands(query: String):
        List<com.zerotoone.bottlemap.network.OwnerCatalogBrandDto> =
        withOwnerAuth { api().searchOwnerCatalogBrands(it, query).items }

    suspend fun searchCatalogProducts(query: String):
        List<com.zerotoone.bottlemap.network.OwnerCatalogProductDto> =
        withOwnerAuth { api().searchOwnerCatalogProducts(it, query).items }

    suspend fun getMyBars() = withOwnerAuth { api().getMyBars(it) }

    suspend fun getOwnedBars() = getMyBars().items

    suspend fun getMyApplications(): List<com.zerotoone.bottlemap.network.OwnerApplicationDto> =
        withOwnerAuth { authorization ->
            api().getMyOwnerApplications(authorization).items
        }

    suspend fun getBars(): List<BarDto> = getOwnedBars().map { bar ->
        BarDto(
            barId = bar.barId, name = bar.name, address = bar.address,
            latitude = bar.latitude, longitude = bar.longitude,
            phone = bar.phone, status = bar.status,
            activeMenuImport = bar.activeMenuImport?.let {
                com.zerotoone.bottlemap.network.ActiveMenuImportDto(it.menuImportId, it.status)
            },
        )
    }

    suspend fun addBarPhoto(barId: String, prepared: PreparedMenuImage):
        com.zerotoone.bottlemap.network.OwnedPhotoListDto =
        withOwnerAuth { token ->
            api().addOwnedBarPhoto(token, barId,
                MultipartBody.Part.createFormData("image", prepared.filename,
                    prepared.bytes.toRequestBody(prepared.mimeType.toMediaType())))
        }

    suspend fun deleteBarPhoto(barId: String, photoId: String):
        com.zerotoone.bottlemap.network.OwnedPhotoListDto =
        withOwnerAuth { api().deleteOwnedBarPhoto(it, barId, photoId) }

    suspend fun reorderBarPhotos(barId: String, ids: List<String>):
        com.zerotoone.bottlemap.network.OwnedPhotoListDto =
        withOwnerAuth { api().reorderOwnedBarPhotos(it, barId, mapOf("photoIds" to ids)) }

    suspend fun setOperatingException(barId: String, body: Map<String, Any?>):
        com.zerotoone.bottlemap.network.OwnedBarDto =
        withOwnerAuth { api().setOperatingException(it, barId, body) }

    suspend fun removeOperatingException(barId: String):
        com.zerotoone.bottlemap.network.OwnedBarDto =
        withOwnerAuth { api().removeOperatingException(it, barId) }

    suspend fun getOwnedMenu(barId: String): com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().getOwnedMenu(it, barId) }

    suspend fun updateBar(barId: String, fields: Map<String, Any?>):
        com.zerotoone.bottlemap.network.OwnedBarDto =
        withOwnerAuth { api().updateOwnedBar(it, barId, fields) }

    suspend fun addMenuItem(barId: String, body: Map<String, Any?>):
        com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().addOwnedMenuItem(it, barId, body) }

    suspend fun updateMenuItem(barId: String, itemId: String, body: Map<String, Any?>):
        com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().updateOwnedMenuItem(it, barId, itemId, body) }

    suspend fun deleteMenuItem(barId: String, itemId: String, version: Int):
        com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().removeOwnedMenuItem(it, barId, itemId, version) }

    suspend fun resetMenu(barId: String, version: Int?):
        com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().resetOwnedMenu(it, barId, mapOf("menuVersion" to version)) }

    suspend fun setSoldOut(barId: String, itemId: String, soldOut: Boolean):
        com.zerotoone.bottlemap.network.BarMenuResponseDto =
        withOwnerAuth { api().setOwnedItemSoldOut(it, barId, itemId, mapOf("soldOut" to soldOut)) }

    suspend fun confirmMenu(barId: String, version: Int?):
        com.zerotoone.bottlemap.network.OwnedBarDto =
        withOwnerAuth { api().confirmOwnedMenu(it, barId, mapOf("menuVersion" to version)) }

    suspend fun verifyBusinessRegistration(
        registrationNumber: String, representativeName: String, openingDate: String,
    ): com.zerotoone.bottlemap.network.OwnerBusinessVerificationDto =
        withOwnerAuth { authorization ->
            api().verifyBusinessRegistration(authorization, mapOf(
                "businessRegistrationNumber" to registrationNumber,
                "representativeName" to representativeName,
                "openingDate" to openingDate,
            ))
        }

    suspend fun uploadApplicationCoverPhoto(
        applicationId: String, image: PreparedMenuImage,
    ): com.zerotoone.bottlemap.network.OwnerApplicationDto =
        withOwnerAuth { authorization ->
            api().uploadApplicationCoverPhoto(
                authorization, applicationId,
                MultipartBody.Part.createFormData("image",image.filename,
                    image.bytes.toRequestBody(image.mimeType.toMediaType())))
        }

    suspend fun removeApplicationCoverPhoto(applicationId: String):
        com.zerotoone.bottlemap.network.OwnerApplicationDto =
        withOwnerAuth { api().removeApplicationCoverPhoto(it,applicationId) }

    suspend fun submitOwnerApplication(body: Map<String, Any?>):
        com.zerotoone.bottlemap.network.OwnerApplicationDto =
        withOwnerAuth { api().applyForBar(it, body) }

    suspend fun uploadApplicationMenuPhotos(
        applicationId: String, images: List<PreparedMenuImage>,
    ): com.zerotoone.bottlemap.network.OwnerApplicationDto =
        withOwnerAuth { authorization ->
            require(images.isNotEmpty()) { "메뉴 사진을 선택해 주세요." }
            val parts = images.map { image ->
                MultipartBody.Part.createFormData("images", image.filename,
                    image.bytes.toRequestBody(image.mimeType.toMediaType()))
            }
            api().uploadApplicationMenuPhotos(authorization, applicationId, parts)
        }

    suspend fun readBusinessCertificate(image: PreparedMenuImage):
        com.zerotoone.bottlemap.network.OwnerCertificateOcrDto =
        withOwnerAuth { authorization ->
            val part = MultipartBody.Part.createFormData(
                "image", image.filename, image.bytes.toRequestBody(image.mimeType.toMediaType()))
            api().readBusinessCertificate(authorization, part)
        }

    suspend fun cancelOwnerApplication(applicationId: String):
        com.zerotoone.bottlemap.network.OwnerApplicationDto =
        withOwnerAuth { api().cancelApplication(it, applicationId) }

    suspend fun cancelMenuImport(menuImportId: String): MenuImportStatusDto =
        withOwnerAuth { authorization ->
            api().cancelMenuImport(authorization, menuImportId)
        }

    suspend fun getMenuImports(barId: String):
        com.zerotoone.bottlemap.network.MenuImportListResponseDto =
        withOwnerAuth { authorization ->
            api().getMenuImports(authorization, barId, status = "all", limit = 20)
        }

    suspend fun getMenuImport(menuImportId: String): MenuImportStatusDto =
        withOwnerAuth { authorization ->
            api().getMenuImport(
                authorization = authorization,
                menuImportId = menuImportId,
            )
        }

    suspend fun uploadMenuImport(
        barId: String,
        images: List<PreparedMenuImage>,
        mode: String,
        idempotencyKey: String,
    ): MenuImportAcceptedDto = withOwnerAuth { authorization ->
        require(images.isNotEmpty()) { "Menu import must include photos" }
        val imageParts = images.map { image ->
            MultipartBody.Part.createFormData(
                "images",
                image.filename,
                image.bytes.toRequestBody(image.mimeType.toMediaType()),
            )
        }
        api().uploadMenuImport(
            authorization = authorization,
            idempotencyKey = idempotencyKey,
            barId = barId,
            images = imageParts,
            mode = mode.toRequestBody("text/plain".toMediaType()),
        )
    }

    suspend fun saveMenuReviewDraft(
        menuImportId: String,
        request: ReviewDraftSaveRequestDto,
    ): ReviewDraftSavedResponseDto = withOwnerAuth { authorization ->
        api().saveMenuReviewDraft(authorization, menuImportId, request)
    }

    suspend fun reviewAndApply(
        menuImportId: String,
        request: ReviewAndApplyRequestDto,
    ): ReviewAppliedResponseDto = withOwnerAuth { authorization ->
        api().reviewAndApply(
            authorization = authorization,
            menuImportId = menuImportId,
            request = request,
        )
    }
}

/** Developer-only operator repository; absent from customer variants. */
object OwnerRepositories {
    val owner: OwnerRepository by lazy { OwnerRepository() }
}
