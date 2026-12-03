package com.zerotoone.bottlemap.data.owner.review

import com.zerotoone.bottlemap.data.owner.isBottleServingLabel
import com.zerotoone.bottlemap.data.owner.canonicalServingLabel

import com.zerotoone.bottlemap.data.owner.MockBar
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.data.owner.MockNewProductDraft
import com.zerotoone.bottlemap.data.owner.MockOwnerSnapshot
import com.zerotoone.bottlemap.data.owner.MockReviewDecision
import com.zerotoone.bottlemap.data.owner.MockDecisionKind
import com.zerotoone.bottlemap.data.owner.reviewServingKey
import com.zerotoone.bottlemap.data.owner.servingIdentityKey
import com.zerotoone.bottlemap.data.owner.ownerExistingUnlinkedOptions
import com.zerotoone.bottlemap.network.MenuImportStatusDto
import com.zerotoone.bottlemap.network.ReviewItemDto
import com.zerotoone.bottlemap.ui.owner.review.CatalogProduct
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewState
import com.zerotoone.bottlemap.ui.owner.review.PriceChoice
import com.zerotoone.bottlemap.ui.owner.review.RecognizedOffer
import com.zerotoone.bottlemap.ui.owner.review.ReviewItem
import com.zerotoone.bottlemap.ui.owner.review.ReviewItemType
import com.zerotoone.bottlemap.ui.owner.review.ReviewMatch
import com.zerotoone.bottlemap.ui.owner.review.ReviewOption
import com.zerotoone.bottlemap.ui.owner.review.ReviewPriceCandidate
import com.zerotoone.bottlemap.ui.owner.review.VolumeSource
import com.zerotoone.bottlemap.ui.owner.review.validPrice
import com.zerotoone.bottlemap.ui.owner.review.validVolume

/** Recovery after an uncertain network response must use this exact import ID. */
internal fun isAppliedReviewImport(status: MenuImportStatusDto, expectedId: String): Boolean =
    status.menuImportId == expectedId && status.status == "applied"

/** The agreed server DTO is the sole source of extracted IDs and option counts. */
internal fun mapServerPhotoReview(
    response: MenuImportStatusDto, snapshot: MockOwnerSnapshot,
): PhotoReviewState {
    require(response.status == "ready_for_review" && response.reviewVersion != null) {
        "검수할 수 없는 메뉴판 작업이에요."
    }
    val bar = snapshot.bars.firstOrNull { it.barId == response.barId }
        ?: error("검수할 매장 정보를 불러오지 못했어요.")
    val defaultPour = bar.defaultPourMl ?: 30
    val extracted = response.images.sortedBy { it.imageOrder }.flatMap { image ->
        image.items.sortedBy { it.itemOrder }.map { dto ->
            // Server itemOrder may be non-contiguous; do not synthesize a
            // displayed line number from the list index.
            dto to mapServerReviewItem(
                dto, image.imageOrder, dto.itemOrder, image.imageUrl, bar, snapshot, defaultPour
            )
        }
    }
    require(extracted.map { it.second.id }.distinct().size == extracted.size) {
        "서버에서 중복된 메뉴 검수 항목을 받았어요."
    }
    return PhotoReviewState(
        items = groupLiveWhiskyReview(extracted, snapshot, bar.barId),
        defaultPour = defaultPour.toDouble(),
    )
}

private fun isBottle(label: String?): Boolean = isBottleServingLabel(label)

/** A missing OCR pour only inherits the bar default for an explicit glass. */
private fun isGlass(label: String?): Boolean {
    val text = label?.trim()?.lowercase().orEmpty()
    return text.startsWith("잔") || text.startsWith("샷") ||
        text.startsWith("glass") || text.startsWith("shot")
}

private fun mapServerReviewItem(
    dto: ReviewItemDto, photoOrder: Int, sourceLine: Int, photoUrl: String, bar: MockBar,
    snapshot: MockOwnerSnapshot, defaultPour: Int,
): ReviewItem {
    val recognized = dto.options.sortedBy { it.optionOrder }
    // Keep ALL OCR options visible for owner review, including 4+.
    // Legacy UI review limit may be smaller than the server's 1..10 bound; never drop OCR options silently.
    val selectedCandidate = dto.candidates.firstOrNull {
        it.productId == dto.proposedProductId
    }
    val category = dto.extractedKind ?: selectedCandidate?.category ?: dto.newProductDraft?.category ?: "whisky"
    val nonProduct = dto.effectiveLineType !in setOf("product", "unknown")
    val other = nonProduct || !category.equals("whisky", ignoreCase = true)
    val match = when {
        other -> ReviewMatch.NEW
        dto.initialResolutionStatus == "exact_match" && dto.proposedProductId != null ->
            ReviewMatch.EXACT
        dto.candidates.size > 1 -> ReviewMatch.CANDIDATE
        dto.candidates.size == 1 -> ReviewMatch.AMBIGUOUS
        else -> ReviewMatch.NEW
    }
    val linkedId = dto.proposedProductId.takeIf {
        match == ReviewMatch.EXACT && !other && !nonProduct
    }
    // Keep the current bar price for each matching catalog product.
    // A candidate linked after initial review still needs a price-choice prompt.
    val firstScanned = recognized.firstOrNull()
    val existingPrices = snapshot.menuItems.filter { it.barId == bar.barId }
        .mapNotNull { row ->
            val matches = row.options.filter { saved ->
                when {
                    firstScanned == null -> false
                    // Bottle has its own identity; for all other servings
                    // only pourMl matters (잔 30ml == 샷 30ml).
                    isBottle(firstScanned.extractedOptionLabel) ->
                        isBottle(saved.label)
                    isBottle(saved.label) -> false
                    else -> saved.pourMl != null &&
                        saved.pourMl == (firstScanned.extractedPourMl ?: defaultPour)
                }
            }
            // Pre-#168 persisted rows can contain two labels for the same ml.
            // Never silently select one of their DIFFERENT prices.
            val match = matches.singleOrNull()
                ?: matches.firstOrNull().takeIf {
                    matches.isNotEmpty() &&
                        matches.map { it.priceKrw }.distinct().size == 1
                } ?: row.options.singleOrNull().takeIf {
                    firstScanned?.extractedPourMl == null &&
                        firstScanned?.extractedOptionLabel == null &&
                        it != null && !isBottle(it.label)
                }
            match?.let { row.productId to it.priceKrw.toDouble() }
        }.toMap()
    val existingServingPrices = snapshot.menuItems.filter { it.barId == bar.barId &&
        it.productId.isNotBlank() }.groupBy { it.productId }.mapValues { (_, rows) ->
        rows.flatMap { row ->
            row.options.map { saved ->
                ReviewPriceCandidate(
                    servingKey = servingIdentityKey(saved.pourMl, saved.label),
                    volumeMl = saved.pourMl,
                    bottle = isBottle(saved.label),
                    label = saved.label,
                    priceKrw = saved.priceKrw,
                    existing = true,
                )
            }
        }
    }
    val catalogNames = snapshot.products.associate { it.productId to it.displayName }
    val existingMenuNames = snapshot.menuItems.filter { it.barId == bar.barId && it.productId.isNotBlank() }
        .mapNotNull { row -> (row.displayNameOverride ?: catalogNames[row.productId])?.let { row.productId to it } }
        .toMap()
    val options = recognized.map { option ->
        val bottle = isBottle(option.extractedOptionLabel)
        ReviewOption(
            volume = if (bottle) 0.0
                else (option.extractedPourMl
                    ?: defaultPour.takeIf { !other || isGlass(option.extractedOptionLabel) })
                    ?.toDouble() ?: Double.NaN,
            price = (option.extractedPriceKrw ?: 0).toDouble(),
            bottle = bottle,
            sourceOptionId = option.extractedOptionId,
            label = option.extractedOptionLabel,
            volumeFromDefault = option.extractedPourMl == null && !bottle &&
                (!other || isGlass(option.extractedOptionLabel)),
        )
    }
    val first = options.firstOrNull()
    val firstServerOption = recognized.firstOrNull()
    val oldPrice = linkedId?.let(existingPrices::get)
    val photoPrice = firstServerOption?.extractedPriceKrw?.toDouble()
    // Raw OCR text is evidence, not a publishable menu name: it can contain
    // price/volume tokens. A missing name must remain blank until Owner input.
    val displayName = dto.extractedProductName?.trim()?.ifBlank { null }
        ?: dto.newProductDraft?.displayName?.trim()?.ifBlank { null }
        ?: ""
    // Existing product-less rows update by normalized bar-local menu name, NOT
    // by a catalog productId. Show their saved prices during review, not just
    // during final wire serialization where a discount could be cleared.
    val oldUnlinked = if (linkedId == null && displayName.isNotBlank())
        ownerExistingUnlinkedOptions(snapshot, bar.barId, displayName) else emptyList()
    val unlinkedCandidates = if (oldUnlinked.isEmpty()) emptyList() else
        options.mapNotNull { option ->
            val price = option.price.takeIf(::validPrice)?.toInt() ?: return@mapNotNull null
            val pour = option.volume.takeIf(::validVolume)?.toInt()
            ReviewPriceCandidate(
                servingKey = servingIdentityKey(if (option.bottle) null else pour, option.label),
                volumeMl = pour,
                bottle = option.bottle,
                label = option.label,
                priceKrw = price,
                sourceItemId = dto.extractedItemId,
            )
        } + oldUnlinked.map { saved ->
            ReviewPriceCandidate(
                servingKey = servingIdentityKey(saved.pourMl, saved.label),
                volumeMl = saved.pourMl,
                bottle = isBottle(saved.label),
                label = saved.label,
                priceKrw = saved.priceKrw,
                existing = true,
            )
        }
    return ReviewItem(
        id = dto.extractedItemId,
        name = displayName,
        type = if (other) ReviewItemType.OTHER else ReviewItemType.WHISKY,
        match = match,
        matchConfirmed = linkedId != null,
        newConfirmed = linkedId != null || other,
        linkedProductId = linkedId,
        linkedProductName = selectedCandidate?.displayName.takeIf { linkedId != null },
        newProductName = dto.newProductDraft?.displayName ?: displayName,
        price = first?.price ?: 0.0,
        volume = first?.volume ?: defaultPour.toDouble(),
        bottle = first?.bottle ?: false,
        volumeSource = if (first?.volumeFromDefault == true)
            VolumeSource.DEFAULT else VolumeSource.PHOTO,
        primaryHasOption = first != null,
        primarySourceOptionId = first?.sourceOptionId,
        primaryOptionLabel = first?.label,
        existingPriceByProductId = existingPrices,
        existingServingPricesByProductId = existingServingPrices,
        existingMenuNameByProductId = existingMenuNames,
        priceCandidates = unlinkedCandidates,
        options = options.drop(1),
        oldPrice = oldPrice,
        photoPrice = photoPrice,
        priceChoice = if (oldPrice != null && photoPrice != null &&
            oldPrice != photoPrice) PriceChoice.NONE else PriceChoice.PHOTO,
        nameSaved = displayName.isNotBlank() && (linkedId != null || other || nonProduct),
        excluded = nonProduct,
        raw = dto.rawText,
        photoIndex = photoOrder,
        sourceLine = sourceLine,
        hasSourceBox = dto.sourceBox?.size == 4,
        required = !nonProduct,
        recognizedName = displayName,
        recognizedProductId = linkedId,
        menuCategory = dto.extractedMenuCategory,
        sourcePhotoUrl = photoUrl,
        sourceBox = dto.sourceBox,
        recognizedOffers = recognized.map {
            RecognizedOffer(volumeMl = it.extractedPourMl,
                bottle = isBottle(it.extractedOptionLabel),
                priceKrw = it.extractedPriceKrw)
        },
        candidates = dto.candidates.sortedBy { it.candidateRank }
            .map { CatalogProduct(it.productId, it.displayName) },
    )
}

/**
 * Convert an owner-confirmed v20 card to an existing Stage-8 decision.
 * The existing production adapter owns the single 8.1 transaction,
 * add-only policy, discount preservation, and post-publish warnings.
 */
internal fun mapConfirmedReviewDecision(
    card: ReviewItem, extracted: ReviewItemDto, defaultPour: Double,
    existingBrands: Map<String, String>,
): MockReviewDecision {
    if (card.excluded) return MockReviewDecision(MockDecisionKind.EXCLUDE)
    require(card.name.trim().length in 1..200) {
        "메뉴 이름은 1~200자로 입력해 주세요."
    }
    val raw = extracted.options.sortedBy { it.optionOrder }
    // Both whisky and other preserve every reviewer-edited OCR option, not
    // a hidden, uneditable reconstruction from the initial server response.
    val choices = PhotoReviewRules.optionSummary(card)
    require(choices.isNotEmpty() && choices.all {
        validPrice(it.price) &&
            (it.bottle || (card.type == ReviewItemType.OTHER || validVolume(it.volume)))
    }) { "${card.name}: 가격과 용량을 확인해 주세요." }
    require(choices.size <= PhotoReviewRules.MAX_OPTIONS) {
        "${card.name}: 검수 옵션 개수를 확인해 주세요."
    }
    val byId = raw.associateBy { it.extractedOptionId }
    require(choices.mapNotNull { it.sourceOptionId }.distinct().size ==
        choices.count { it.sourceOptionId != null }) {
        "${card.name}: 중복된 OCR 옵션을 선택할 수 없어요."
    }
    require(choices.all { choice ->
        choice.sourceOptionId == null || choice.sourceOptionId in byId
    }) { "${card.name}: 검수 옵션이 서버와 일치하지 않아요." }
    // A manually added option has no OCR ID. The final options[] request
    // sends null extractedOptionId, not a fabricated server identity.
    val retainedIds = choices.mapNotNull { it.sourceOptionId }.toSet()
    val excludedOptionIds = raw.map { it.extractedOptionId }
        .filterNot { it in retainedIds }
    val mapped = choices.mapIndexed { index, chosen ->
        // An owner-added option must never borrow a different OCR option ID.
        val source = chosen.sourceOptionId?.let(byId::get)
        // The reviewed option, not the original OCR label, determines
        // Bottle identity. A cleared "병"/"Bottle" label with a new pour
        // must remain a non-bottle option with its reviewed pour/label.
        // Keep the original extractedOptionId for server traceability.
        val bottle = chosen.bottle
        // The explicit Bottle checkbox wins over an older OCR label. Once
        // unchecked, a retained original "병"/"Bottle" must not recreate it.
        val label = if (bottle) "Bottle" else
            canonicalServingLabel(chosen.label)?.takeUnless(::isBottle)
        MockMenuOption(
            optionId = source?.extractedOptionId ?: "manual-${card.id}-$index",
            label = label,
            pourMl = when {
                bottle -> null
                card.type == ReviewItemType.WHISKY -> chosen.volume.toInt()
                // OTHER may add, change or clear an OCR pour. Its reviewed
                // volume is authoritative even if old OCR label was unsized.
                // Unspecified source options keep NaN and publish null.
                else -> chosen.volume.takeIf(::validVolume)?.toInt()
            },
            priceKrw = chosen.price.toInt(),
        )
    }
    val override = card.name.trim().takeIf {
        it.isNotEmpty() && it != extracted.extractedProductName
    }
    if (card.linkedProductId != null) {
        return MockReviewDecision(
            MockDecisionKind.SELECT_PRODUCT,
            productId = card.linkedProductId,
            correctedOptions = mapped,
            displayNameOverride = override,
            excludedOptionIds = excludedOptionIds,
        )
    }
    // A non-whisky item is published to this bar only: neither a product
    // confirmation nor a catalog search/brand is required by §8.1.
    require(card.type == ReviewItemType.OTHER || (card.newConfirmed && card.nameSaved)) {
        "${card.name}: 신규 위스키 이름을 확인해 주세요."
    }
    val sourceDraft = extracted.newProductDraft
    // The AI may return stale whisky brand metadata even when its final
    // extractedKind is other. Never carry that metadata into an Other draft;
    // §8.10 publishes only a bar-local name, price and serving options.
    val category = if (card.type == ReviewItemType.WHISKY) "whisky" else "other"
    val brandText = if (card.type == ReviewItemType.WHISKY)
        (extracted.extractedBrandName ?: sourceDraft?.brandText)?.trim().orEmpty()
        else ""
    val brandId = existingBrands[brandText.lowercase()]
    // The owner-confirmed on-screen name is authoritative. newProductName
    // can be a stale OCR draft after editing the detail name.
    val finalName = card.name.trim()
    require(finalName.isNotBlank()) { "게시할 메뉴 이름을 입력해 주세요." }
    return MockReviewDecision(
        MockDecisionKind.CREATE_PRODUCT,
        correctedOptions = mapped,
        displayNameOverride = override,
        excludedOptionIds = excludedOptionIds,
        newProduct = MockNewProductDraft(
            name = finalName,
            brandId = brandId,
            brandName = brandText.takeIf { brandId == null && it.isNotBlank() },
            category = category,
            ageYears = sourceDraft?.ageYears.takeIf { category == "whisky" },
            editionName = sourceDraft?.editionName.takeIf { category == "whisky" },
            abvPercent = sourceDraft?.abv.takeIf { category == "whisky" },
        ),
    )
}
