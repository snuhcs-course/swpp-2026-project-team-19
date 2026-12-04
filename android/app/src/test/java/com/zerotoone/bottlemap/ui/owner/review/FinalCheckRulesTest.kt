package com.zerotoone.bottlemap.ui.owner.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 최종 확인 (시안 12): what the menu board shows of the reviewed state. */
class FinalCheckRulesTest {
    @Test fun aGlassFilledWithTheDefaultPourIsNamedByTheSizeItIsPublishedWith() {
        assertEquals("30ml", FinalCheckRules.optionName(
            ReviewOption(30.0, 9000.0, label = "잔", volumeFromDefault = true)))
        assertEquals("잔", FinalCheckRules.optionName(ReviewOption(Double.NaN, 9000.0, label = "잔")))
    }

    /** A line as the server review loads it: every product line is `required` (LivePhotoReviewMapping). */
    private fun whisky(id: String, photo: Int = 1, line: Int = 1, price: Double = 12000.0, linked: Boolean = true,
        options: List<ReviewOption> = emptyList()) = ReviewItem(
        id = id, name = id, type = ReviewItemType.WHISKY, match = ReviewMatch.EXACT,
        linkedProductId = if (linked) "product-$id" else null, price = price, volume = 30.0,
        photoIndex = photo, sourceLine = line, required = true, options = options,
        recognizedOffers = (listOf(RecognizedOffer(volumeMl = 30, priceKrw = price.toInt())) + options.map {
            RecognizedOffer(volumeMl = if (it.bottle) null else it.volume.toInt(), bottle = it.bottle, priceKrw = it.price.toInt())
        }).filter { it.priceKrw != 0 })

    private fun other(id: String, photo: Int = 1, line: Int = 1, price: Double = 9000.0, category: String? = null,
        name: String = id, options: List<ReviewOption> = emptyList()) = ReviewItem(
        id = id, name = name, type = ReviewItemType.OTHER, match = ReviewMatch.NONE, price = price, volume = 0.0,
        photoIndex = photo, sourceLine = line, required = true, options = options, menuCategory = category,
        recognizedOffers = listOf(RecognizedOffer(priceKrw = price.toInt())) + options.map {
            RecognizedOffer(volumeMl = it.volume.takeIf(::validVolume)?.toInt(), bottle = it.bottle, priceKrw = it.price.toInt())
        })

    private fun pages(vararg items: ReviewItem) = FinalCheckRules.pages(PhotoReviewState(items = items.toList()))

    @Test fun onePagePerPhotoWithLinesInPhotoOrder() {
        val pages = pages(whisky("b", photo = 2, line = 1), whisky("late", line = 5), other("food", line = 3),
            whisky("early", line = 2))

        assertEquals(listOf(1, 2), pages.map { it.photoIndex })
        assertEquals(listOf("early", "late"), pages[0].whisky.map { it.itemId })
        assertEquals(listOf("food"), pages[0].others.single().second.map { it.itemId })
        assertEquals(4, FinalCheckRules.menuCount(pages))
    }

    @Test fun whiskyColumnsAreGlassSizesAscendingThenBottle() {
        val page = pages(
            whisky("a", options = listOf(ReviewOption(700.0, 180000.0, bottle = true))),
            whisky("b", line = 2, options = listOf(ReviewOption(15.0, 7000.0)))).single()

        assertEquals(listOf("15ml", "30ml", "Bottle"), page.columns)
        assertEquals(listOf("30ml" to 12000.0, "Bottle" to 180000.0), page.whisky[0].prices)
        // Three columns do not fit beside a name on a phone: each row lists its own servings.
        assertTrue(page.columns.size > FinalCheckRules.MAX_TABLE_COLUMNS)
    }

    @Test fun excludedMergedAndUnfinishedLinesAreNotOnTheBoard() {
        val pages = pages(
            whisky("shown"),
            whisky("excluded", line = 2).copy(excluded = true),
            whisky("child", line = 3).copy(mergedInto = "shown"),
            whisky("no-price", line = 4, price = 0.0))

        assertEquals(listOf("shown"), pages.flatMap { it.whisky }.map { it.itemId })
    }

    @Test fun aLineTheSystemMatchedAndNobodyChangedIsAutoEvenThoughEveryServerLineIsRequired() {
        val untouched = whisky("a")
        assertTrue(untouched.required)
        assertEquals(FinalCheckMark.AUTO, FinalCheckRules.mark(untouched))
        // A whisky the system did not link and a non-whisky line carry no mark while untouched.
        assertNull(FinalCheckRules.mark(whisky("a", linked = false)))
        assertNull(FinalCheckRules.mark(other("a")))
    }

    @Test fun aChangedNameLinkKindOrServingIsEdited() {
        val base = whisky("a")
        assertFalse(FinalCheckRules.edited(base))
        listOf(
            base.copy(name = "a 12년"),
            base.copy(linkedProductId = "product-other"),
            whisky("a", linked = false).copy(linkedProductId = "picked"),
            base.copy(price = 13000.0),
            base.copy(volume = 45.0),
            base.copy(options = listOf(ReviewOption(700.0, 150000.0, bottle = true))),
            PhotoReviewRules.reclassify(base, 30.0),
        ).forEach { changed -> assertEquals(changed.toString(), FinalCheckMark.EDITED, FinalCheckRules.mark(changed)) }
        assertEquals(FinalCheckMark.EDITED, FinalCheckRules.mark(other("b").copy(price = 9500.0)))
        // Changing the kind and back is no change.
        assertEquals(FinalCheckMark.AUTO,
            FinalCheckRules.mark(PhotoReviewRules.reclassify(PhotoReviewRules.reclassify(base, 30.0), 30.0)))
    }

    @Test fun theReviewListKeepsResolvedCardsInOrderAndHidesUntouchedMenus() {
        val auto = whisky("auto")
        val edited = whisky("edited", line = 2).copy(name = "edited!")
        val drink = other("drink", line = 3)
        val missing = whisky("missing", line = 4, linked = false)
        val pending = whisky("pending", line = 5).copy(price = 0.0)
        val state = PhotoReviewState(
            items = listOf(auto, edited, drink, missing, pending), reviewedItemIds = setOf("edited"),
        )
        assertEquals(listOf("edited", "pending"), PhotoReviewRules.reviewCards(state).map { it.id })
        val open = state.copy(items = listOf(auto.copy(expanded = true), edited, drink, missing, pending))
        assertEquals(listOf("auto", "edited", "pending"), PhotoReviewRules.reviewCards(open).map { it.id })
        assertEquals(listOf("auto", "edited", "missing"),
            FinalCheckRules.pages(state).flatMap { it.whisky }.map { it.itemId })
    }

    @Test fun marksAreCountedPerPublishedItem() {
        val pages = pages(whisky("a"), whisky("b", line = 2), whisky("c", line = 3).copy(name = "c!"),
            other("d", line = 4))

        assertEquals(2, FinalCheckRules.markCount(pages, FinalCheckMark.AUTO))
        assertEquals(1, FinalCheckRules.markCount(pages, FinalCheckMark.EDITED))
    }

    @Test fun otherMenuOptionsAreNamedAsTheyArePublished() {
        // A sized serving is published without its label and customers read its size; a label
        // stays only on a serving without a size (ownerFinalReviewOptions, servingDisplayLabel).
        val line = pages(other("wine", options = listOf(
            ReviewOption(0.0, 60000.0, bottle = true, label = "Bottle"),
            ReviewOption(150.0, 15000.0, label = " Large ")))).single().others.single().second.single()
        val labelled = pages(other("pasta").copy(primaryOptionLabel = " 하프 ")).single().others.single().second.single()

        assertEquals(listOf("" to 9000.0, "Bottle" to 60000.0, "150ml" to 15000.0), line.prices)
        assertEquals(listOf("하프" to 9000.0), labelled.prices)
    }

    @Test fun aPhotoWithNothingToPublishHasNoBoardAndTheOthersKeepTheirPhotoNumber() {
        val pages = pages(whisky("a"), whisky("gone", photo = 2).copy(excluded = true), whisky("c", photo = 3))

        assertEquals(listOf(1, 3), pages.map { it.photoIndex })
    }

    @Test fun servingsTheMenuHasAndThePhotoDoesNotUpdateStayOnTheItem() {
        fun saved(key: String, ml: Int?, price: Int, bottle: Boolean = false) =
            ReviewPriceCandidate(servingKey = key, volumeMl = ml, bottle = bottle, priceKrw = price, existing = true)
        val linked = whisky("a").copy(existingServingPricesByProductId = mapOf(
            "product-a" to listOf(saved("ml:30", 30, 12000), saved("ml:60", 60, 22000), saved("bottle", null, 150000, true)),
            "product-other" to listOf(saved("ml:15", 15, 5000))))
        val unlinked = other("b", line = 2).copy(priceCandidates = listOf(
            ReviewPriceCandidate("ml:unspecified", priceKrw = 9000, sourceItemId = "b"),
            ReviewPriceCandidate("ml:500", volumeMl = 500, priceKrw = 30000, existing = true)))

        val page = pages(linked, unlinked).single()

        assertEquals(listOf("30ml" to 12000.0, "60ml" to 22000.0, "Bottle" to 150000.0), page.whisky.single().prices)
        assertEquals(listOf("" to 9000.0, "500ml" to 30000.0), page.others.single().second.single().prices)
    }

    @Test fun anItemThatIsNotChangedKeepsTheNameItHasOnTheMenu() {
        fun saved(price: Int) = mapOf("product-a" to listOf(
            ReviewPriceCandidate("ml:30", volumeMl = 30, priceKrw = price, existing = true)))
        val names = mapOf("product-a" to "글렌피딕 12년")
        fun name(item: ReviewItem) = pages(item).single().whisky.single().name

        // same serving and price, the name only read differently: the menu keeps its name
        assertEquals("글렌피딕 12년", name(whisky("a").copy(existingServingPricesByProductId = saved(12000),
            existingMenuNameByProductId = names)))
        // a serving the menu does not have is an update, and so is a name the owner wrote
        assertEquals("a", name(whisky("a").copy(existingMenuNameByProductId = names, existingServingPricesByProductId =
            mapOf("product-a" to listOf(ReviewPriceCandidate("ml:60", volumeMl = 60, priceKrw = 22000, existing = true))))))
        assertEquals("글렌피딕 12", name(whisky("a").copy(name = "글렌피딕 12", existingServingPricesByProductId = saved(12000),
            existingMenuNameByProductId = names)))
        // an item that is not on the menu has only the name of the line
        assertEquals("a", name(whisky("a").copy(existingMenuNameByProductId = names)))
    }

    @Test fun nonWhiskyLinesStandInTheSectionOfTheirCategory() {
        val page = pages(
            other("플래터", line = 1, category = "food"), other("모히토", line = 2, category = "cocktail"),
            other("헨드릭스", line = 3, category = "spirit"), other("콜라", line = 4, category = "unknown"),
            other("하우스 와인", line = 5, category = "wine"), other("옛 서버의 줄", line = 6)).single()

        assertEquals(listOf(
            FinalCheckSection.OTHER_DRINKS to listOf("헨드릭스", "콜라", "하우스 와인", "옛 서버의 줄"),
            FinalCheckSection.COCKTAIL to listOf("모히토"),
            FinalCheckSection.FOOD to listOf("플래터"),
        ), page.others.map { (section, lines) -> section to lines.map { it.name } })
    }

    @Test fun linesPublishedAsOneItemAreOneLineWithTheirOptionsJoined() {
        // API spec 8.12: the same name key is one item, at the place of its first line.
        val pages = pages(
            other("glass", line = 1, name = "기네스", price = 11000.0, category = "unknown"),
            other("food", line = 2, category = "food"),
            other("bottle", photo = 2, line = 1, name = " 기네스 ", price = 11000.0, category = "beer",
                options = listOf(ReviewOption(0.0, 60000.0, bottle = true, label = "Bottle"))),
            // an unlinked whisky of the same name makes the whole item a whisky
            other("w1", photo = 2, line = 2, name = "하우스 블렌드", price = 8000.0),
            whisky("w2", photo = 2, line = 3, linked = false, price = 9000.0).copy(name = "하우스 블렌드",
                recognizedName = "하우스 블렌드"))

        assertEquals(3, FinalCheckRules.menuCount(pages))
        val guinness = pages[0].others.first { it.first == FinalCheckSection.OTHER_DRINKS }.second.single()
        assertEquals(listOf("glass", "bottle"), guinness.itemIds)  // a tap opens both cards
        assertEquals("glass" to listOf("" to 11000.0, "Bottle" to 60000.0), guinness.itemId to guinness.prices)
        assertEquals(listOf("w1"), pages[1].whisky.map { it.itemId })
        assertTrue(pages[1].others.isEmpty())
    }

    @Test fun aWhiskyTheServerMatchesAgainStandsAloneAndIsCounted() {
        // API spec 8.11: a corrected name is matched again while publishing, so the line is not
        // joined with a line that has the same name key now; its product is not known yet.
        fun house(id: String, line: Int, read: String) = whisky(id, line = line, linked = false, price = 9000.0)
            .copy(name = "하우스 블렌드", recognizedName = read)
        val kept = house("a", 1, "하우스 블렌드")
        // Only spacing or signs differ: the server does not match it again.
        val spaced = house("b", 2, "하우스  블렌드!")
        val renamed = house("c", 3, "하우스 블랜디드")
        val madeWhisky = whisky("d", line = 4, linked = false)
            .copy(classificationSnapshot = PhotoReviewRules.reclassify(other("x"), 30.0).classificationSnapshot)
        val pages = pages(kept, spaced, renamed, madeWhisky)

        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("d")), pages.single().whisky.map { it.itemIds })
        assertEquals(listOf(false, true, true), pages.single().whisky.map { it.rematched })
        assertEquals(2, FinalCheckRules.rematchCount(pages))
    }

    @Test fun aManualServingCannotHideAnotherLinesOcrPriceInFinalCheck() {
        val first = whisky("a", line = 1, linked = false, price = 8000.0)
            .copy(name = "하우스 12년", recognizedName = "하우스 12년", volume = 15.0)
        val second = whisky("b", line = 2, linked = false, price = 9500.0)
            .copy(name = "하우스 12", recognizedName = "하우스 12", primarySourceOptionId = "ocr-30")
        val added = PhotoReviewRules.addOption(first, defaultPour = 30.0)
        val sized = PhotoReviewRules.editOption(added, PhotoReviewRules.OptionField.VOLUME, 0, "30")
        val priced = PhotoReviewRules.editOption(sized, PhotoReviewRules.OptionField.PRICE, 0, "9000")
        val conflicted = PhotoReviewState(items = listOf(priced, second))
        assertEquals(setOf("a", "b"), PhotoReviewRules.duplicateUnlinkedPrices(conflicted))
        assertFalse(PhotoReviewRules.stats(conflicted).canPublish)
        val other = second.copy(type = ReviewItemType.OTHER)
        assertFalse(PhotoReviewRules.stats(conflicted.copy(items = listOf(priced, other))).canPublish)

        val resolved = PhotoReviewRules.editOption(priced, PhotoReviewRules.OptionField.VOLUME, 0, "60")
        assertTrue(PhotoReviewRules.stats(conflicted.copy(items = listOf(resolved, second))).canPublish)
        val item = pages(resolved, second).single().whisky.single()
        assertEquals(listOf("a", "b"), item.itemIds)
        assertEquals(listOf("15ml" to 8000.0, "60ml" to 9000.0, "30ml" to 9500.0), item.prices)
    }

    @Test fun aServingTheMenuKeepsWithoutASizeKeepsItsLabel() {
        val kept = ReviewPriceCandidate(servingKey = "label:잔", label = "잔", priceKrw = 15000, existing = true)
        val line = whisky("a", options = emptyList()).copy(linkedProductId = "p", price = 180000.0, bottle = true,
            recognizedOffers = listOf(RecognizedOffer(bottle = true, priceKrw = 180000)),
            existingServingPricesByProductId = mapOf("p" to listOf(kept)))

        assertEquals(listOf("Bottle" to 180000.0, "잔" to 15000.0), pages(line).single().whisky.single().prices)
    }

    @Test fun pricesUseThousandsSeparators() {
        assertEquals("180,000", FinalCheckRules.price(180000.0))
    }
}
