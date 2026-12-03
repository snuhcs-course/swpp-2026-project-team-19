package com.zerotoone.bottlemap.ui.theme

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Role-named text sizes for screen code (UI refactor stage 1).
 *
 * Approved roles point to [BottleMapTypeScale]. Every other size that screens use today is a
 * "기존 값 유지용" (legacy-preserving) token named `legacy` + role + size, with exactly the value
 * the screen used before, so replacing a literal with its token changes nothing on screen.
 * Stage 2 moves legacy tokens to approved roles; each KDoc names where it is used and the role
 * it should probably become. `Half` in a name means +0.5sp (for example `legacyNotice10Half` = 10.5sp).
 *
 * APIs that take a Float size (`uxText(size = ...)`, `ReviewField(fontSize = ...)`, Paint.textSize)
 * use `.value`, which is the sp number: `BottleMapTextSize.legacyMeta11.value == 11f`.
 * The mapping from each literal to its token is in docs/ui-review/1-tokens/token-map.md.
 */
object BottleMapTextSize {
    // Approved roles (DESIGN.md section 3, BottleMapTypeScale).
    val display: TextUnit get() = BottleMapTypeScale.display
    val screenTitle: TextUnit get() = BottleMapTypeScale.screenTitle
    val sectionTitle: TextUnit get() = BottleMapTypeScale.sectionTitle
    val cardTitle: TextUnit get() = BottleMapTypeScale.cardTitle
    val body: TextUnit get() = BottleMapTypeScale.body
    val label: TextUnit get() = BottleMapTypeScale.label
    val caption: TextUnit get() = BottleMapTypeScale.caption
    val price: TextUnit get() = BottleMapTypeScale.price
    val pourAmount: TextUnit get() = BottleMapTypeScale.pourAmount
    val unitRate: TextUnit get() = BottleMapTypeScale.unitRate
    val markerLabel: TextUnit get() = BottleMapTypeScale.markerLabel
    val markerPrice: TextUnit get() = BottleMapTypeScale.markerPrice
    val featureTag: TextUnit get() = BottleMapTypeScale.featureTag

    // Legacy-preserving ("기존 값 유지용") sizes, grouped by role.

    // badge: status / discount / "new" badge text
    /**
     * Used in CustomerP18DetailShared, OwnerSharedMenuRow. Stage 2: featureTag (12) or a badge
     * role.
     */
    val legacyBadge8: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 8.sp
    /**
     * Used in CustomerUnifiedSearch, OwnerSharedMenuRow. Stage 2: featureTag (12) or a badge role.
     */
    val legacyBadge9: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 9.sp
    /** Used in PhotoReviewCard. Stage 2: featureTag (12) or a badge role. */
    val legacyBadge9Half: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 9.5.sp
    /**
     * Used in OwnerManualMenuScreen, PhotoReviewCard ×2. Stage 2: featureTag (12) or a badge role.
     */
    val legacyBadge10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /** Used in CustomerP18DetailShared. Stage 2: featureTag (12) or a badge role. */
    val legacyBadge10Half: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.5.sp
    /** Used in OwnerPhotoStage8Screen ×2. Stage 2: featureTag (12) or a badge role. */
    val legacyBadge11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /**
     * Used in OwnerRegistrationDashboard, OwnerRegistrationReviewV4,
     * OwnerRegistrationV4Components. Stage 2: featureTag (12) or a badge role.
     */
    val legacyBadge12: TextUnit = 12.sp

    // body: body copy
    /** Used in CustomerP18Detail, OwnerPreviewHtmlV4Screen. Stage 2: body (16) / label (14). */
    val legacyBody11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /**
     * Used in OwnerManagementHomeScreen, OwnerPreviewHtmlV4Screen, PhotoReviewCard. Stage 2: body
     * (16) / label (14).
     */
    val legacyBody13: TextUnit = 13.sp
    /**
     * Used 38x in 13 files (e.g. OwnerRegistrationV4Components, CustomerP18Explore; full list in
     * token-map.md). Stage 2: body (16) / label (14).
     */
    val legacyBody14: TextUnit = 14.sp
    /**
     * Used 4x in 4 files (e.g. AccountScreens, CustomerP18Chrome; full list in token-map.md).
     * Stage 2: body (16) / label (14).
     */
    val legacyBody15: TextUnit = 15.sp

    // brandWordmark: BottleMap wordmark on the customer home
    /** Used in CustomerP18Home. Stage 2: a logo asset or screenTitle. */
    val legacyBrandWordmark18: TextUnit = 18.sp

    // button: button or text-link label
    /** Used in OwnerPhotoStage8Screen, OwnerSharedMenuRow, PhotoReviewCard. Stage 2: label (14). */
    val legacyButton10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /**
     * Used 13x in 6 files (e.g. OwnerManualMenuScreen, PhotoReviewCard; full list in token-
     * map.md). Stage 2: label (14).
     */
    val legacyButton11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /**
     * Used 22x in 8 files (e.g. PhotoReviewCard, OwnerPhotoHtmlV4Screen; full list in token-
     * map.md). Stage 2: label (14).
     */
    val legacyButton12: TextUnit = 12.sp
    /**
     * Used 7x in 6 files (e.g. OwnerMenuPhotoStage7Screen, CustomerP18Chrome; full list in token-
     * map.md). Stage 2: label (14).
     */
    val legacyButton13: TextUnit = 13.sp
    /**
     * Used 8x in 5 files (e.g. AccountScreens, MinimalUxKit; full list in token-map.md). Stage 2:
     * label (14).
     */
    val legacyButton15: TextUnit = 15.sp
    /**
     * Used 7x in 5 files (e.g. OwnerOnboardingScreen, OwnerRegistrationExceptionV4; full list in
     * token-map.md). Stage 2: label (14).
     */
    val legacyButton16: TextUnit = 16.sp

    // cardTitle: item / card title
    /**
     * Used 7x in 4 files (e.g. OwnerPhotoStage8Screen, PhotoReviewCard; full list in token-
     * map.md). Stage 2: cardTitle (16).
     */
    val legacyCardTitle12: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 12.sp
    /** Used in PhotoReviewCard. Stage 2: cardTitle (16). */
    val legacyCardTitle12Half: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 12.5.sp
    /** Used in OwnerManualMenuScreen, OwnerPhotoStage8Screen. Stage 2: cardTitle (16). */
    val legacyCardTitle13: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 13.sp
    /** Used in PhotoReviewCard. Stage 2: cardTitle (16). */
    val legacyCardTitle13Half: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 13.5.sp
    /**
     * Used 4x in 4 files (e.g. CustomerP18Explore, CustomerP18Home; full list in token-map.md).
     * Stage 2: cardTitle (16).
     */
    val legacyCardTitle14: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 14.sp
    /** Used in CustomerP18Results, OwnerPhotoStage8Screen ×3. Stage 2: cardTitle (16). */
    val legacyCardTitle15: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 15.sp
    /** Used in AccountScreens, OwnerPhotoStage8Screen ×3. Stage 2: cardTitle (16). */
    val legacyCardTitle17: TextUnit get() = BottleMapTypeScale.cardTitle // stage 2: was 17.sp

    // checkLabel: checkbox label
    /** Used in WelcomeScreens. Stage 2: label (14). */
    val legacyCheckLabel11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /** Used in PhotoReviewCard, WelcomeScreens. Stage 2: label (14). */
    val legacyCheckLabel12: TextUnit = 12.sp

    // error: error message
    /** Used in OwnerBottomConfirmSheet, OwnerOnboardingScreen. Stage 2: caption (12). */
    val legacyError13: TextUnit = 13.sp
    /** Used in AccountScreens. Stage 2: caption (12). */
    val legacyError14: TextUnit = 14.sp

    // fieldLabel: form field / row label
    /** Used in PhotoReviewCard. Stage 2: label (14) or caption (12). */
    val legacyFieldLabel10Half: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.5.sp
    /**
     * Used 7x in 4 files (e.g. PhotoReviewCard, CustomerP18Detail; full list in token-map.md).
     * Stage 2: label (14) or caption (12).
     */
    val legacyFieldLabel11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /**
     * Used 10x in 4 files (e.g. PhotoReviewCard, OwnerPhotoStage8Screen; full list in token-
     * map.md). Stage 2: label (14) or caption (12).
     */
    val legacyFieldLabel12: TextUnit = 12.sp
    /**
     * Used 11x in 6 files (e.g. OwnerManualMenuScreen, OwnerInfoHtmlV4Screen; full list in token-
     * map.md). Stage 2: label (14) or caption (12).
     */
    val legacyFieldLabel13: TextUnit = 13.sp
    /**
     * Used in OwnerRegistrationExceptionV4, OwnerRegistrationV4Components. Stage 2: label (14) or
     * caption (12).
     */
    val legacyFieldLabel14: TextUnit = 14.sp

    // fieldMessage: field validation or hint message
    /** Used in PhotoReviewCard. Stage 2: caption (12). */
    val legacyFieldMessage10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /** Used in OwnerRegistrationV4Components. Stage 2: caption (12). */
    val legacyFieldMessage11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp

    // glyph: text glyph used as an icon (›, ×, ⌕, ←, +, !)
    /** Used in OwnerInfoHtmlV4Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph13: TextUnit = 13.sp
    /**
     * Used in OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen. Stage 2: a BmIcon sized in dp
     * (text glyph).
     */
    val legacyGlyph15: TextUnit = 15.sp
    /** Used in OwnerManualMenuScreen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph16: TextUnit = 16.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph18: TextUnit = 18.sp
    /**
     * Used in CustomerP18Results, CustomerUnifiedSearch, OwnerManualMenuScreen. Stage 2: a BmIcon
     * sized in dp (text glyph).
     */
    val legacyGlyph20: TextUnit = 20.sp
    /**
     * Used in AccountScreens, OwnerPhotoStage8Screen, OwnerV4Visual. Stage 2: a BmIcon sized in dp
     * (text glyph).
     */
    val legacyGlyph21: TextUnit = 21.sp
    /** Used in AccountScreens ×2, CustomerP18Home. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph22: TextUnit = 22.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph24: TextUnit = 24.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph25: TextUnit = 25.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph26: TextUnit = 26.sp
    /**
     * Used in OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen. Stage 2: a BmIcon sized in dp
     * (text glyph).
     */
    val legacyGlyph28: TextUnit = 28.sp
    /** Used in OwnerManagementHomeScreen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph29: TextUnit = 29.sp
    /** Used in OwnerMenuPhotoStage7Screen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph30: TextUnit = 30.sp
    /** Used in PhotoReviewScreen. Stage 2: a BmIcon sized in dp (text glyph). */
    val legacyGlyph44: TextUnit = 44.sp

    // googleGlyph: the "G" of the Google sign-in button
    /** Used in GoogleSignInButton. Stage 2: Google's official G logo asset. */
    val legacyGoogleGlyph23: TextUnit = 23.sp

    // heroTitle: large screen / result title
    /**
     * Used in AccountScreens, CustomerP18Chrome, CustomerP18Detail. Stage 2: screenTitle (24) or
     * display (28).
     */
    val legacyHeroTitle22: TextUnit = 22.sp
    /**
     * Used in OwnerPhotoStage8Screen ×2, WelcomeScreens. Stage 2: screenTitle (24) or display
     * (28).
     */
    val legacyHeroTitle23: TextUnit = 23.sp
    /**
     * Used in OwnerPhotoStage8Screen, PhotoReviewScreen ×2. Stage 2: screenTitle (24) or display
     * (28).
     */
    val legacyHeroTitle25: TextUnit = 25.sp
    /** Used in OwnerPhotoStage8Screen ×3. Stage 2: screenTitle (24) or display (28). */
    val legacyHeroTitle26: TextUnit = 26.sp

    // hint: input placeholder
    /** Used in OwnerV4Visual ×2. Stage 2: body (same as its input). */
    val legacyHint13: TextUnit = 13.sp
    /** Used in CustomerP18Results. Stage 2: body (same as its input). */
    val legacyHint14: TextUnit = 14.sp
    /** Used in CustomerP18Explore. Stage 2: body (same as its input). */
    val legacyHint15: TextUnit = 15.sp

    // input: input / selected value text
    /** Used in PhotoReviewCard ×2. Stage 2: body (16). */
    val legacyInput12: TextUnit = 12.sp
    /** Used in OwnerManualMenuScreen ×3, OwnerV4Visual, PhotoReviewParts. Stage 2: body (16). */
    val legacyInput13: TextUnit = 13.sp
    /**
     * Used 7x in 5 files (e.g. OwnerManualMenuScreen, CustomerP18Results; full list in token-
     * map.md). Stage 2: body (16).
     */
    val legacyInput14: TextUnit = 14.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: body (16). */
    val legacyInput15: TextUnit = 15.sp

    // mapMarkerLabel: Kakao map marker Paint text (Float, multiplied by density)
    /** Used in NearbyKakaoMap ×4. Stage 2: markerLabel (12). */
    val legacyMapMarkerLabel10: TextUnit get() = BottleMapTypeScale.markerLabel // stage 2: was 10.sp

    // menuRowOption: pour and price text in compact menu rows (and their measuring TextStyle)
    /**
     * Used in CustomerP18DetailShared ×5, OwnerSharedMenuRow ×5. Stage 2: pourAmount (13) / price
     * / unitRate (12).
     */
    val legacyMenuRowOption10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp

    // meta: secondary info (counts, dates, guidance)
    /** Used in PhotoReviewScreen. Stage 2: caption (12). */
    val legacyMeta10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /**
     * Used 40x in 12 files (e.g. OwnerPhotoStage8Screen, PhotoReviewCard; full list in token-
     * map.md). Stage 2: caption (12).
     */
    val legacyMeta11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp
    /**
     * Used 17x in 10 files (e.g. CustomerP18Results, OwnerPhotoStage8Screen; full list in token-
     * map.md). Stage 2: caption (12).
     */
    val legacyMeta13: TextUnit = 13.sp

    // notice: inline notice
    /** Used in PhotoReviewCard ×3. Stage 2: caption (12). */
    val legacyNotice10Half: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.5.sp

    // noticeTitle: notice card title
    /** Used in PhotoReviewScreen. Stage 2: label (14). */
    val legacyNoticeTitle12: TextUnit = 12.sp
    /** Used in OwnerPhotoStage8Screen ×2. Stage 2: label (14). */
    val legacyNoticeTitle14: TextUnit = 14.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: label (14). */
    val legacyNoticeTitle15: TextUnit = 15.sp

    // option: selectable row label (PhotoReviewCard SelectableRow)
    /** Used in PhotoReviewCard ×2. Stage 2: label (14). */
    val legacyOption12: TextUnit = 12.sp
    /** Used in PhotoReviewCard ×3. Stage 2: label (14). */
    val legacyOption13: TextUnit = 13.sp

    // paperMockFocusLine: mock menu-paper focused line (illustration)
    /** Used in PhotoReviewParts. Stage 2: stays an illustration size. */
    val legacyPaperMockFocusLine13: TextUnit = 13.sp

    // paperMockHeader: mock menu-paper header (illustration)
    /** Used in PhotoReviewParts. Stage 2: stays an illustration size. */
    val legacyPaperMockHeader10: TextUnit = 10.sp
    /** Used in PhotoReviewParts. Stage 2: stays an illustration size. */
    val legacyPaperMockHeader16: TextUnit = 16.sp

    // paperMockLine: mock menu-paper line (illustration)
    /** Used in PhotoReviewParts ×2. Stage 2: stays an illustration size. */
    val legacyPaperMockLine8: TextUnit = 8.sp
    /** Used in PhotoReviewParts ×2. Stage 2: stays an illustration size. */
    val legacyPaperMockLine12: TextUnit = 12.sp

    // paperStrip: recognised line on the paper strip (illustration)
    /** Used in OwnerPhotoStage8Screen ×2. Stage 2: stays an illustration size. */
    val legacyPaperStrip17: TextUnit = 17.sp

    // photoOverlay: text drawn over a photo tile
    /** Used in OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen. Stage 2: caption (12). */
    val legacyPhotoOverlay10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /** Used in CustomerP18Detail. Stage 2: caption (12). */
    val legacyPhotoOverlay11: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 11.sp

    // price: price
    /** Used in PhotoReviewCard. Stage 2: price (16). */
    val legacyPrice11Half: TextUnit get() = BottleMapTypeScale.price // stage 2: was 11.5.sp
    /** Used in OwnerPhotoStage8Screen ×3, PhotoReviewCard. Stage 2: price (16). */
    val legacyPrice13: TextUnit get() = BottleMapTypeScale.price // stage 2: was 13.sp
    /** Used in OwnerPhotoStage8Screen. Stage 2: price (16). */
    val legacyPrice14: TextUnit get() = BottleMapTypeScale.price // stage 2: was 14.sp

    // sectionLabel: small section / group header
    /** Used in OwnerPhotoStage8Screen ×3. Stage 2: label (14). */
    val legacySectionLabel12: TextUnit = 12.sp
    /**
     * Used in CustomerP18Detail, OwnerManualMenuScreen, OwnerPreviewV4Menu. Stage 2: label (14).
     */
    val legacySectionLabel13: TextUnit = 13.sp
    /**
     * Used 9x in 6 files (e.g. OwnerRegistrationReviewV4, CustomerP18Home; full list in token-
     * map.md). Stage 2: label (14).
     */
    val legacySectionLabel14: TextUnit = 14.sp
    /** Used in OwnerManualMenuScreen, PhotoReviewScreen ×2. Stage 2: label (14). */
    val legacySectionLabel15: TextUnit = 15.sp

    // sectionTitle: section title
    /**
     * Used 10x in 5 files (e.g. CustomerP18Home, OwnerInfoHtmlV4Screen; full list in token-
     * map.md). Stage 2: sectionTitle (20).
     */
    val legacySectionTitle16: TextUnit = 16.sp
    /**
     * Used in CustomerP18Explore, CustomerUnifiedSearch, OwnerOnboardingScreen ×2. Stage 2:
     * sectionTitle (20).
     */
    val legacySectionTitle18: TextUnit = 18.sp

    // sheetTitle: bottom sheet / dialog title
    /** Used in AccountScreens. Stage 2: sectionTitle (20) or screenTitle (24). */
    val legacySheetTitle18: TextUnit = 18.sp
    /**
     * Used in OwnerBottomConfirmSheet, PhotoReviewScreen. Stage 2: sectionTitle (20) or
     * screenTitle (24).
     */
    val legacySheetTitle21: TextUnit = 21.sp

    // statValue: statistic number
    /** Used in PhotoReviewScreen. Stage 2: sectionTitle (20). */
    val legacyStatValue20: TextUnit = 20.sp
    /** Used in PhotoReviewScreen. Stage 2: sectionTitle (20). */
    val legacyStatValue22: TextUnit = 22.sp

    // stepLabel: step indicator label
    /** Used in OwnerMenuPhotoStage7Screen, OwnerPhotoStage8Screen ×2. Stage 2: caption (12). */
    val legacyStepLabel10: TextUnit get() = BottleMapTypeScale.caption // stage 2: was 10.sp
    /** Used in OwnerRegistrationV4Components. Stage 2: caption (12). */
    val legacyStepLabel12: TextUnit = 12.sp
    /** Used in OwnerPhotoStage8Screen, OwnerRegistrationV4Components. Stage 2: caption (12). */
    val legacyStepLabel14: TextUnit = 14.sp

    // tag: tag chip text
    /**
     * Used 7x in 6 files (e.g. OwnerPreviewHtmlV4Screen, CustomerP18Detail; full list in token-
     * map.md). Stage 2: featureTag (12).
     */
    val legacyTag11: TextUnit get() = BottleMapTypeScale.featureTag // stage 2: was 11.sp

    // topBarTitle: top bar / modal header title
    /** Used in OwnerPhotoStage8Screen. Stage 2: sectionTitle (20). */
    val legacyTopBarTitle15: TextUnit = 15.sp
    /** Used in PhotoReviewScreen. Stage 2: sectionTitle (20). */
    val legacyTopBarTitle16: TextUnit = 16.sp
    /** Used in PhotoReviewScreen, WelcomeScreens. Stage 2: sectionTitle (20). */
    val legacyTopBarTitle17: TextUnit = 17.sp
}
