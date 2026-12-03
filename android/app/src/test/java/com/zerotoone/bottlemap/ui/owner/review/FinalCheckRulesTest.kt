package com.zerotoone.bottlemap.ui.owner.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 최종 확인 (시안 12): what the menu board shows of the reviewed state. */
class FinalCheckRulesTest {
    private fun whisky(id: String, photo: Int = 1, line: Int = 1, price: Double = 12000.0, linked: Boolean = true,
        required: Boolean = false, options: List<ReviewOption> = emptyList()) = ReviewItem(
        id = id, name = id, type = ReviewItemType.WHISKY, match = ReviewMatch.EXACT,
        linkedProductId = if (linked) "product-$id" else null, price = price, volume = 30.0,
        photoIndex = photo, sourceLine = line, required = required, options = options)

    private fun other(id: String, photo: Int = 1, line: Int = 1, price: Double = 9000.0,
        options: List<ReviewOption> = emptyList()) = ReviewItem(
        id = id, name = id, type = ReviewItemType.OTHER, match = ReviewMatch.NONE, price = price, volume = 0.0,
        photoIndex = photo, sourceLine = line, options = options)

    @Test fun onePagePerPhotoWithLinesInPhotoOrder() {
        val state = PhotoReviewState(items = listOf(
            whisky("b", photo = 2, line = 1), whisky("late", line = 5), other("food", line = 3), whisky("early", line = 2)))

        val pages = FinalCheckRules.pages(state)

        assertEquals(listOf(1, 2), pages.map { it.photoIndex })
        assertEquals(listOf("early", "late"), pages[0].whisky.map { it.itemId })
        assertEquals(listOf("food"), pages[0].other.map { it.itemId })
        assertEquals(4, FinalCheckRules.menuCount(pages))
    }

    @Test fun whiskyColumnsAreGlassSizesAscendingThenBottle() {
        val state = PhotoReviewState(items = listOf(
            whisky("a", options = listOf(ReviewOption(700.0, 180000.0, bottle = true))),
            whisky("b", line = 2, options = listOf(ReviewOption(15.0, 7000.0)))))

        val page = FinalCheckRules.pages(state).single()

        assertEquals(listOf("15ml", "30ml", "Bottle"), page.columns)
        assertEquals(listOf("30ml" to 12000.0, "Bottle" to 180000.0), page.whisky[0].prices)
    }

    @Test fun excludedMergedAndUnfinishedLinesAreNotOnTheBoard() {
        val state = PhotoReviewState(items = listOf(
            whisky("shown"),
            whisky("excluded", line = 2).copy(excluded = true),
            whisky("child", line = 3).copy(mergedInto = "shown"),
            whisky("no-price", line = 4, price = 0.0)))

        assertEquals(listOf("shown"), FinalCheckRules.pages(state).flatMap { it.whisky }.map { it.itemId })
    }

    @Test fun marksTellAutoMatchedFromOwnerChecked() {
        assertEquals(FinalCheckMark.AUTO, FinalCheckRules.mark(whisky("a")))
        assertEquals(FinalCheckMark.EDITED, FinalCheckRules.mark(whisky("a", required = true)))
        assertNull(FinalCheckRules.mark(whisky("a", linked = false)))
        assertNull(FinalCheckRules.mark(other("a")))
        val pages = FinalCheckRules.pages(PhotoReviewState(items = listOf(
            whisky("a"), whisky("b", line = 2), whisky("c", line = 3, required = true), other("d", line = 4))))
        assertEquals(2, FinalCheckRules.markCount(pages, FinalCheckMark.AUTO))
        assertEquals(1, FinalCheckRules.markCount(pages, FinalCheckMark.EDITED))
    }

    @Test fun otherMenuOptionsKeepTheirOwnNames() {
        val state = PhotoReviewState(items = listOf(other("wine", options = listOf(
            ReviewOption(0.0, 60000.0, bottle = true, label = "Bottle"), ReviewOption(150.0, 15000.0, label = " Large ")))))

        assertEquals(listOf("" to 9000.0, "Bottle" to 60000.0, "Large" to 15000.0),
            FinalCheckRules.pages(state).single().other.single().prices)
    }

    @Test fun pricesUseThousandsSeparators() {
        assertEquals("180,000", FinalCheckRules.price(180000.0))
    }
}
