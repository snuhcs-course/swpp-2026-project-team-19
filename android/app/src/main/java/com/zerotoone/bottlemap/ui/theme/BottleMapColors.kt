package com.zerotoone.bottlemap.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Role-named colours for screen code (UI refactor stage 1).
 *
 * Approved roles point to [BottleMapPalette] (DESIGN.md section 2). Every other colour that
 * screens use today is a "기존 값 유지용" (legacy-preserving) token named `legacy` + role, with
 * exactly the ARGB (alpha included) the screen used before, so replacing a literal with its token
 * changes nothing on screen. Stage 2 moves legacy tokens to approved roles; each KDoc says where
 * it is used and the role it should probably become.
 *
 * All members are plain (non-@Composable) values for now. Screens should read colours through
 * this object so that a later theme-aware version (for example `@Composable get()` reading
 * MaterialTheme) is a change to this file only.
 *
 * Illustration and third-party brand colours are not theme roles and live in the static objects
 * below ([P18BottleIllustrationColors], [MenuThumbnailIllustrationColors],
 * [PublishBottleIllustrationColors], [ReviewPaperIllustrationColors], [GoogleBrandColors]).
 * The mapping from each literal to its token is in docs/ui-review/1-tokens/token-map.md.
 */
object BottleMapColors {
    // Approved roles (BottleMapPalette).
    val canvas: Color get() = BottleMapPalette.canvas
    val surface: Color get() = BottleMapPalette.surface
    val surfaceElevated: Color get() = BottleMapPalette.surfaceElevated
    val surfaceVariant: Color get() = BottleMapPalette.surfaceVariant
    val primary: Color get() = BottleMapPalette.primary
    val onPrimary: Color get() = BottleMapPalette.onPrimary
    val primaryContainer: Color get() = BottleMapPalette.primaryContainer
    val onPrimaryContainer: Color get() = BottleMapPalette.onPrimaryContainer
    val textPrimary: Color get() = BottleMapPalette.textPrimary
    val textSecondary: Color get() = BottleMapPalette.textSecondary
    val textMuted: Color get() = BottleMapPalette.textMuted
    val outline: Color get() = BottleMapPalette.outline
    val outlineVariant: Color get() = BottleMapPalette.outlineVariant
    val divider: Color get() = BottleMapPalette.divider
    val error: Color get() = BottleMapPalette.error
    val onError: Color get() = BottleMapPalette.onError
    val errorContainer: Color get() = BottleMapPalette.errorContainer
    val onErrorContainer: Color get() = BottleMapPalette.onErrorContainer
    val success: Color get() = BottleMapPalette.success
    val onSuccess: Color get() = BottleMapPalette.onSuccess
    val successContainer: Color get() = BottleMapPalette.successContainer
    val onSuccessContainer: Color get() = BottleMapPalette.onSuccessContainer
    val scrim: Color get() = BottleMapPalette.scrim

    // Legacy-preserving ("기존 값 유지용") colours.
    /** UxColor.goldHover (declared, currently unused). Stage 2: primary. */
    val legacyPrimaryHover: Color = Color(0xFFD9AD7D)
    /** UxColor.toastBg: UxToast background. Stage 2: primaryContainer. */
    val legacyToastBg: Color = Color(0xFF483829)
    /** UxColor.toastBorder: UxToast border. Stage 2: outline. */
    val legacyToastBorder: Color = Color(0xFF8D6A4B)
    /** UxColor.toastText: UxToast message. Stage 2: onPrimaryContainer. */
    val legacyToastText: Color = Color(0xFFF3E3CE)
    /** UxColor.alertBg: alert banner background. Stage 2: errorContainer. */
    val legacyAlertBg: Color = Color(0xFF49312E)
    /** UxColor.alertBorder: alert banner border. Stage 2: outline. */
    val legacyAlertBorder: Color = Color(0xFF795149)
    /**
     * ReviewColor.pendingBorder: border of a review card that still needs a decision. Stage 2:
     * outline.
     */
    val legacyReviewPendingBorder: Color = Color(0xFF715640)
    /**
     * ReviewColor.issueDivider: divider inside a review card (outlineVariant at alpha 0x75). Stage
     * 2: divider.copy(alpha).
     */
    val legacyReviewIssueDivider: Color = Color(0x7551473F)
    /** ReviewColor.pourPanelBorder: default-pour panel border. Stage 2: outline. */
    val legacyReviewPourPanelBorder: Color = Color(0xFF927049)
    /** ReviewColor.pourPanelBg: default-pour panel background. Stage 2: primaryContainer. */
    val legacyReviewPourPanelBg: Color = Color(0xFF3D3026)
    /** ReviewColor.detailsBg: expanded details area of a review card. Stage 2: surface. */
    val legacyReviewDetailsBg: Color = Color(0xFF292521)
    /** ReviewColor.detailNameBg: name row in review details. Stage 2: surfaceElevated. */
    val legacyReviewDetailNameBg: Color = Color(0xFF332D28)
    /**
     * ReviewColor.selectedBg: selected choice / selectable row / size chip background. Stage 2:
     * primaryContainer.
     */
    val legacyReviewSelectedBg: Color = Color(0xFF5E4833)
    /** ReviewColor.selectedText: text on legacyReviewSelectedBg. Stage 2: onPrimaryContainer. */
    val legacyReviewSelectedText: Color = Color(0xFFFFE0B8)
    /** ReviewColor.primaryChoiceBorder (declared, currently unused). Stage 2: primary. */
    val legacyReviewPrimaryChoiceBorder: Color = Color(0xFF9E7A54)
    /** ReviewColor.primaryChoiceText (declared, currently unused). Stage 2: onPrimaryContainer. */
    val legacyReviewPrimaryChoiceText: Color = Color(0xFFFFDDB0)
    /** ReviewColor.publishBorder: publish panel border. Stage 2: outline. */
    val legacyReviewPublishBorder: Color = Color(0xFF735B43)
    /** ReviewColor.publishBg: publish panel background. Stage 2: surface. */
    val legacyReviewPublishBg: Color = Color(0xFF332B25)
    /** ReviewColor.publishProgress: publish progress fill. Stage 2: primary. */
    val legacyReviewPublishProgress: Color = Color(0xFF806044)
    /**
     * ReviewColor.mergeNotice: "merged lines" notice text in review cards. Stage 2:
     * onPrimaryContainer.
     */
    val legacyReviewMergeNoticeText: Color = Color(0xFFE4C397)
    /** ReviewColor.mergeButtonBg (declared, currently unused). Stage 2: surfaceVariant. */
    val legacyReviewMergeButtonBg: Color = Color(0xFF514236)
    /** ReviewColor.excludeBg: "exclude" action background. Stage 2: errorContainer. */
    val legacyReviewExcludeBg: Color = Color(0xFF382925)
    /** ReviewColor.excludeBorder: "exclude" action border. Stage 2: outline. */
    val legacyReviewExcludeBorder: Color = Color(0xFF745149)
    /** ReviewColor.excludeText: "exclude" action text. Stage 2: onErrorContainer. */
    val legacyReviewExcludeText: Color = Color(0xFFEBD5CE)
    /** ReviewColor.categoryBorder: category choice border. Stage 2: outline. */
    val legacyReviewCategoryBorder: Color = Color(0xFF806B55)
    /** ReviewColor.sourceBorder: frame around the source crop / real photo. Stage 2: outline. */
    val legacyReviewSourceBorder: Color = Color(0xFF87715E)
    /**
     * ReviewColor.photoBackdrop: full-screen photo viewer backdrop (review). Stage 2:
     * scrim.copy(alpha).
     */
    val legacyPhotoViewerBackdrop: Color = Color(0xDE0B0909)
    /** ReviewColor.sheetScrim: scrim behind the review bottom sheet. Stage 2: scrim.copy(alpha). */
    val legacySheetScrim: Color = Color(0xCA100E0D)
    /** ReviewColor.checkboxOff: unchecked checkbox fill in review. Stage 2: surfaceVariant. */
    val legacyCheckboxOffBg: Color = Color(0xFF3B3B3B)
    /** PhotoReviewScreen result icon disk, success. Stage 2: successContainer. */
    val legacyReviewResultSuccessBg: Color = Color(0xFF263A30)
    /** PhotoReviewScreen result icon disk, unknown failure. Stage 2: primaryContainer. */
    val legacyReviewResultWarningBg: Color = Color(0xFF3F3225)
    /** PhotoReviewScreen result icon disk, failure. Stage 2: errorContainer. */
    val legacyReviewResultErrorBg: Color = Color(0xFF3E2928)
    /** PhotoReviewScreen result icon border, success. Stage 2: success. */
    val legacyReviewResultSuccessBorder: Color = Color(0xFF456D55)
    /** PhotoReviewScreen result icon border, unknown failure. Stage 2: outline. */
    val legacyReviewResultWarningBorder: Color = Color(0xFF725638)
    /** PhotoReviewScreen result icon border, failure. Stage 2: outline. */
    val legacyReviewResultErrorBorder: Color = Color(0xFF78514D)
    /** PhotoReviewScreen PublicationNote background (normal). Stage 2: primaryContainer. */
    val legacyNoticeBg: Color = Color(0xFF362B21)
    /** PhotoReviewScreen PublicationNote border (normal). Stage 2: outline. */
    val legacyNoticeBorder: Color = Color(0xFF6C5136)
    /** PhotoReviewScreen PublicationNote title (normal). Stage 2: onPrimaryContainer. */
    val legacyNoticeTitle: Color = Color(0xFFF3D4AF)
    /** PhotoReviewScreen PublicationNote body (normal). Stage 2: onPrimaryContainer. */
    val legacyNoticeText: Color = Color(0xFFF1D5B3)
    /** PhotoReviewScreen PublicationNote background (critical). Stage 2: errorContainer. */
    val legacyCriticalNoticeBg: Color = Color(0xFF3A2926)
    /** PhotoReviewScreen PublicationNote border (critical). Stage 2: outline. */
    val legacyCriticalNoticeBorder: Color = Color(0xFF80514C)
    /** PhotoReviewScreen PublicationNote body (critical). Stage 2: onErrorContainer. */
    val legacyCriticalNoticeText: Color = Color(0xFFFFD7D1)
    /** OwnerPhotoStage8Screen "done" check disk. Stage 2: successContainer. */
    val legacyPublishDoneDiskBg: Color = Color(0xFF245740)
    /** OwnerPhotoStage8Screen "done" check stroke. Stage 2: onSuccessContainer. */
    val legacyPublishDoneCheck: Color = Color(0xFFE6FFF2)
    /** OwnerPhotoStage8Screen "publish failed" card. Stage 2: errorContainer. */
    val legacyPublishFailedBg: Color = Color(0xFF492927)
    /**
     * OwnerPhotoStage8Screen existing-price hint / price-mismatch card background. Stage 2:
     * surface.
     */
    val legacyPriceNoticeBg: Color = Color(0xFF302822)
    /**
     * OwnerPhotoStage8Screen existing-price hint / price-mismatch card border. Stage 2: outline.
     */
    val legacyPriceNoticeBorder: Color = Color(0xFF75583D)
    /** OwnerPhotoStage8Screen V4PriceBadge background. Stage 2: primaryContainer. */
    val legacyPriceBadgeBg: Color = Color(0xFF4A382A)
    /** OwnerPhotoStage8Screen "price differs" badge text. Stage 2: onPrimaryContainer. */
    val legacyPriceDiffBadgeText: Color = Color(0xFFD5B991)
    /** OwnerPhotoStage8Screen V4ReviewStateBadge background. Stage 2: surfaceVariant. */
    val legacyStateBadgeBg: Color = Color(0xFF463D34)
    /** OwnerPhotoStage8Screen V4ReviewStateBadge background, "skipped". Stage 2: surfaceVariant. */
    val legacyStateBadgeSkippedBg: Color = Color(0xFF423B36)
    /**
     * OwnerPhotoStage8Screen highlight box drawn over the original menu photo. Stage 2: primary.
     */
    val legacySourceBoxHighlight: Color = Color(0xFFFFBC74)
    /** OwnerMenuPhotoStage7Screen primary button disabled container. Stage 2: surfaceVariant. */
    val legacyDisabledButtonBg: Color = Color(0xFF65513C)
    /**
     * Menu-photo thumbnail tile background (OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen).
     * Stage 2: surfaceVariant.
     */
    val legacyPhotoTileBg: Color = Color(0xFFE9DDC9)
    /** OwnerPreviewHtmlV4Screen bar photo pager background. Stage 2: surfaceVariant. */
    val legacyPhotoPlaceholderBg: Color = Color(0xFF4A382A)
    /** OwnerV4Visual V4TagChip selected background. Stage 2: primaryContainer. */
    val legacySelectedChipBg: Color = Color(0xFF4A382A)
    /**
     * OwnerManualMenuScreen danger buttons (cancel import, reset menu, ManualTopButton danger).
     * Stage 2: errorContainer.
     */
    val legacyDangerButtonBg: Color = Color(0xFF693630)
    /** OwnerManualMenuScreen danger button border. Stage 2: outline. */
    val legacyDangerButtonBorder: Color = Color(0xFF7B453E)
    /** OwnerManualMenuScreen danger button text/icon. Stage 2: onErrorContainer. */
    val legacyDangerButtonText: Color = Color(0xFFFFE8E5)
    /**
     * Discount badge background (CustomerP18DetailShared, OwnerSharedMenuRow,
     * OwnerManualMenuScreen). Stage 2: primaryContainer.
     */
    val legacyDiscountBadgeBg: Color = Color(0xFF4B3826)
    /** Discount badge border (same places). Stage 2: outline. */
    val legacyDiscountBadgeBorder: Color = Color(0xFF9C7A52)
    /**
     * Discount badge background on a sold-out row (OwnerSharedMenuRow). Stage 2: surfaceVariant.
     */
    val legacySoldOutDiscountBg: Color = Color(0xFF414141)
    /** Discount badge border on a sold-out row (OwnerSharedMenuRow). Stage 2: outline. */
    val legacySoldOutDiscountBorder: Color = Color(0xFF666666)
    /** Discount badge text on a sold-out row (OwnerSharedMenuRow). Stage 2: textMuted. */
    val legacySoldOutDiscountText: Color = Color(0xFFB0B0B0)
    /** Sold-out status badge border (P18SoldOutBadge, OwnerSharedMenuRow). Stage 2: outline. */
    val legacySoldOutStatusBorder: Color = Color(0xFF737373)
    /** Sold-out primary text: item / bar name, price, sold-out badge text. Stage 2: textMuted. */
    val legacySoldOutTextPrimary: Color = Color(0xFFB1B1B1)
    /** Sold-out secondary text in menu rows. Stage 2: textMuted. */
    val legacySoldOutTextSecondary: Color = Color(0xFF929292)
    /** Sold-out pour and price text in OwnerMenuPriceLine. Stage 2: textMuted. */
    val legacySoldOutOptionText: Color = Color(0xFF999999)
    /**
     * Sold-out menu thumbnail border (normal state uses outlineVariant). Stage 2: outlineVariant.
     */
    val legacySoldOutThumbnailBorder: Color = Color(0xFF686868)
    /** OwnerV4Visual multi-line field hint text. Stage 2: textMuted. */
    val legacyInputHint: Color = Color(0xFF938780)
    /** OwnerV4Visual V4FormField placeholder. Stage 2: textMuted. */
    val legacyInputPlaceholder: Color = Color(0xFFA69B91)
    /** AccountScreens "my bar" entry card background. Stage 2: surface. */
    val legacyOwnerEntryCardBg: Color = Color(0xFF2A2521)
    /** AccountScreens "my bar" entry card border. Stage 2: outline. */
    val legacyOwnerEntryCardBorder: Color = Color(0xFF8C6C4A)
    /** AccountScreens "my bar" entry icon tile. Stage 2: primaryContainer. */
    val legacyOwnerEntryIconBg: Color = Color(0xFF5C4329)
    /** AccountScreens settings row divider. Stage 2: divider. */
    val legacyAccountRowDivider: Color = Color(0xFF3F3732)
    /**
     * Google sign-in button label on the gold button (value is canvas, role is onPrimary). Stage
     * 2: onPrimary.
     */
    val legacyOnPrimaryCanvas: Color get() = BottleMapPalette.canvas
    /**
     * CustomerP18Explore map "my location" button fill. Stage 2: surface (map control role to be
     * defined).
     */
    val legacyMapControlBg: Color = Color.White
    /**
     * CustomerP18Explore map "my location" button border and icon. Stage 2: onSurface on map
     * control.
     */
    val legacyMapControlContent: Color = Color.Black
    /** CustomerP18Explore bar card open-arrow chevron. Stage 2: textPrimary. */
    val legacyBarCardChevron: Color = Color.White
    /** P18ScrollTopButton background. Stage 2: surfaceElevated. */
    val legacyScrollTopButtonBg: Color = Color.Black
}

/**
 * Fill colours of the four P18 bottle silhouettes in CustomerP18BottleSvg.kt, transcribed from the
 * P18 HTML SVG. bottle1..bottle4 are P18BottleShapes[0..3]. Illustration values, not theme roles.
 */
object P18BottleIllustrationColors {
    val bottle1Neck: Color = Color(0xFF6F9079)
    val bottle1Body: Color = Color(0xFF1F4A2E)
    val bottle1Label: Color = Color(0xFFF0E6CC)
    val bottle1LabelStripe: Color = Color(0xFFB06A35)
    val bottle1NeckBand: Color = Color(0xFFD69458)
    val bottle1Cap: Color = Color(0xFFD69458)
    val bottle2Neck: Color = Color(0xFF9CC294)
    val bottle2Body: Color = Color(0xFF4F7A2A)
    val bottle2Label: Color = Color(0xFFF6F7F2)
    val bottle2LabelStripe: Color = Color(0xFF2F7A3E)
    val bottle2Cap: Color = Color(0xFF2F6A3A)
    val bottle3Shoulder: Color = Color(0xFFD2C6B2)
    val bottle3Body: Color = Color(0xFFB0702A)
    val bottle3Label: Color = Color(0xFFF4EDDC)
    val bottle3LabelStripe: Color = Color(0xFFB06A3A)
    val bottle3Cap: Color = Color(0xFFC77A48)
    val bottle3CapBand: Color = Color(0xFFC77A48)
    val bottle4Neck: Color = Color(0xFFCFC4BB)
    val bottle4Body: Color = Color(0xFF933C1C)
    val bottle4Label: Color = Color(0xFFF6F3EE)
    val bottle4LabelTopStripe: Color = Color(0xFF3A332E)
    val bottle4Cap: Color = Color(0xFF3A3532)
}

/**
 * Placeholder bottle drawn in the 37x49dp menu-row thumbnail (CustomerP18DetailShared,
 * OwnerSharedMenuRow), normal and sold-out. Illustration values, not theme roles.
 */
object MenuThumbnailIllustrationColors {
    val background: Color = Color(0xFF40352C)
    val bottle: Color = Color(0xFF658C7A)
    val cap: Color = Color(0xFF967F58)
    val label: Color = Color(0xFFE1D2B5)
    val soldOutBackground: Color = Color(0xFF363636)
    val soldOutBottle: Color = Color(0xFF888888)
    val soldOutCap: Color = Color(0xFF999999)
    val soldOutLabel: Color = Color(0xFFB7B7B7)
}

/**
 * St8Bottle in OwnerPhotoStage8Screen (small bottle on the recognised-line header). Illustration
 * values.
 */
object PublishBottleIllustrationColors {
    val neck: Color = Color(0xFFA86E36)
    val body: Color = Color(0xFF986128)
    val label: Color = Color(0xFFDFC08C)
    val cap: Color get() = BottleMapPalette.primary
}

/**
 * Mock menu-paper drawings: the source crop and mock sheet in owner/review/PhotoReviewParts.kt
 * (ReviewColor) and the paper strip of the recognised line in OwnerPhotoStage8Screen. Illustration
 * values, not theme roles.
 */
object ReviewPaperIllustrationColors {
    val sheetPaper: Color = Color(0xFFE9DDC5)
    val sheetBorder: Color = Color(0xFF9A8469)
    val sheetText: Color = Color(0xFF443326)
    val paperA: Color = Color(0xFFC7B59A)
    val paperB: Color = Color(0xFFE5D7BF)
    val paperC: Color = Color(0xFFAD9372)
    val paperLine: Color = Color(0x186B5947)
    val focusBorder: Color = Color(0xFF9D5435)
    val focusFill: Color = Color(0x11F1E6D1)
    val focusText: Color = Color(0xFF30251B)
    val stripPaper: Color = Color(0xFFE7DDCB)
    val stripText: Color = Color(0xFF2A231D)
    val stripDash: Color = Color(0xFFA99C8A)
}

/**
 * Google's own brand colours for the sign-in button (must follow Google's sign-in branding). Not
 * theme roles.
 */
object GoogleBrandColors {
    val blue: Color = Color(0xFF4285F4)
}
