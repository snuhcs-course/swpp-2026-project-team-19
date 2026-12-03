package com.zerotoone.bottlemap.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * One complete set of BottleMap colour roles (stage 3: theme-aware). [BottleMapDarkColors] holds
 * exactly the stage 2 values; [BottleMapLightColors] is the light proposal. Screens never read this
 * class directly: they read [BottleMapColors], which picks the scheme the nearest
 * [BottleMapTheme] provides through [LocalBottleMapColors]. See [BottleMapColors] for the role of
 * each member.
 */
@Immutable
class BottleMapColorScheme(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val outline: Color,
    val outlineVariant: Color,
    val divider: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val scrim: Color,
    val legacyPrimaryHover: Color,
    val legacyToastBg: Color,
    val legacyToastBorder: Color,
    val legacyToastText: Color,
    val legacyAlertBg: Color,
    val legacyAlertBorder: Color,
    val legacyReviewPendingBorder: Color,
    val legacyReviewIssueDivider: Color,
    val legacyReviewPourPanelBorder: Color,
    val legacyReviewPourPanelBg: Color,
    val legacyReviewDetailsBg: Color,
    val legacyReviewDetailNameBg: Color,
    val legacyReviewSelectedBg: Color,
    val legacyReviewSelectedText: Color,
    val legacyReviewPrimaryChoiceBorder: Color,
    val legacyReviewPrimaryChoiceText: Color,
    val legacyReviewPublishBorder: Color,
    val legacyReviewPublishBg: Color,
    val legacyReviewPublishProgress: Color,
    val legacyReviewMergeNoticeText: Color,
    val legacyReviewMergeButtonBg: Color,
    val legacyReviewExcludeBg: Color,
    val legacyReviewExcludeBorder: Color,
    val legacyReviewExcludeText: Color,
    val legacyReviewCategoryBorder: Color,
    val legacyReviewSourceBorder: Color,
    val legacyPhotoViewerBackdrop: Color,
    val legacySheetScrim: Color,
    val legacyCheckboxOffBg: Color,
    val legacyReviewResultSuccessBg: Color,
    val legacyReviewResultWarningBg: Color,
    val legacyReviewResultErrorBg: Color,
    val legacyReviewResultSuccessBorder: Color,
    val legacyReviewResultWarningBorder: Color,
    val legacyReviewResultErrorBorder: Color,
    val legacyNoticeBg: Color,
    val legacyNoticeBorder: Color,
    val legacyNoticeTitle: Color,
    val legacyNoticeText: Color,
    val legacyCriticalNoticeBg: Color,
    val legacyCriticalNoticeBorder: Color,
    val legacyCriticalNoticeText: Color,
    val legacyPublishDoneDiskBg: Color,
    val legacyPublishDoneCheck: Color,
    val legacyPublishFailedBg: Color,
    val legacyPriceNoticeBg: Color,
    val legacyPriceNoticeBorder: Color,
    val legacyPriceBadgeBg: Color,
    val legacyPriceDiffBadgeText: Color,
    val legacyStateBadgeBg: Color,
    val legacyStateBadgeSkippedBg: Color,
    val legacySourceBoxHighlight: Color,
    val legacyDisabledButtonBg: Color,
    val legacyPhotoTileBg: Color,
    val legacyPhotoPlaceholderBg: Color,
    val legacySelectedChipBg: Color,
    val legacyDangerButtonBg: Color,
    val legacyDangerButtonBorder: Color,
    val legacyDangerButtonText: Color,
    val legacyDiscountBadgeBg: Color,
    val legacyDiscountBadgeBorder: Color,
    val legacySoldOutDiscountBg: Color,
    val legacySoldOutDiscountBorder: Color,
    val legacySoldOutDiscountText: Color,
    val legacySoldOutStatusBorder: Color,
    val legacySoldOutTextPrimary: Color,
    val legacySoldOutTextSecondary: Color,
    val legacySoldOutOptionText: Color,
    val legacySoldOutThumbnailBorder: Color,
    val legacyInputHint: Color,
    val legacyInputPlaceholder: Color,
    val legacyOwnerEntryCardBg: Color,
    val legacyOwnerEntryCardBorder: Color,
    val legacyOwnerEntryIconBg: Color,
    val legacyAccountRowDivider: Color,
    val legacyOnPrimaryCanvas: Color,
    val legacyMapControlBg: Color,
    val legacyMapControlContent: Color,
    val legacyBarCardChevron: Color,
    val legacyScrollTopButtonBg: Color,
    val scrollTopButtonBorder: Color,
)

/** Dark Cocoa Charcoal: exactly the stage 2 values (pixel-identical dark screens). */
val BottleMapDarkColors: BottleMapColorScheme = BottleMapColorScheme(
    isDark = true,
    canvas = BottleMapPalette.canvas,
    surface = BottleMapPalette.surface,
    surfaceElevated = BottleMapPalette.surfaceElevated,
    surfaceVariant = BottleMapPalette.surfaceVariant,
    primary = BottleMapPalette.primary,
    onPrimary = BottleMapPalette.onPrimary,
    primaryContainer = BottleMapPalette.primaryContainer,
    onPrimaryContainer = BottleMapPalette.onPrimaryContainer,
    textPrimary = BottleMapPalette.textPrimary,
    textSecondary = BottleMapPalette.textSecondary,
    textMuted = BottleMapPalette.textMuted,
    outline = BottleMapPalette.outline,
    outlineVariant = BottleMapPalette.outlineVariant,
    divider = BottleMapPalette.divider,
    error = BottleMapPalette.error,
    onError = BottleMapPalette.onError,
    errorContainer = BottleMapPalette.errorContainer,
    onErrorContainer = BottleMapPalette.onErrorContainer,
    success = BottleMapPalette.success,
    onSuccess = BottleMapPalette.onSuccess,
    successContainer = BottleMapPalette.successContainer,
    onSuccessContainer = BottleMapPalette.onSuccessContainer,
    scrim = BottleMapPalette.scrim,
    legacyPrimaryHover = Color(0xFFD9AD7D),
    legacyToastBg = Color(0xFF483829),
    legacyToastBorder = Color(0xFF8D6A4B),
    legacyToastText = Color(0xFFF3E3CE),
    legacyAlertBg = Color(0xFF49312E),
    legacyAlertBorder = Color(0xFF795149),
    legacyReviewPendingBorder = Color(0xFF715640),
    legacyReviewIssueDivider = Color(0x7551473F),
    legacyReviewPourPanelBorder = Color(0xFF927049),
    legacyReviewPourPanelBg = Color(0xFF3D3026),
    legacyReviewDetailsBg = Color(0xFF292521),
    legacyReviewDetailNameBg = Color(0xFF332D28),
    legacyReviewSelectedBg = Color(0xFF5E4833),
    legacyReviewSelectedText = Color(0xFFFFE0B8),
    legacyReviewPrimaryChoiceBorder = Color(0xFF9E7A54),
    legacyReviewPrimaryChoiceText = Color(0xFFFFDDB0),
    legacyReviewPublishBorder = Color(0xFF735B43),
    legacyReviewPublishBg = Color(0xFF332B25),
    legacyReviewPublishProgress = Color(0xFF806044),
    legacyReviewMergeNoticeText = Color(0xFFE4C397),
    legacyReviewMergeButtonBg = Color(0xFF514236),
    legacyReviewExcludeBg = Color(0xFF382925),
    legacyReviewExcludeBorder = Color(0xFF745149),
    legacyReviewExcludeText = Color(0xFFEBD5CE),
    legacyReviewCategoryBorder = Color(0xFF806B55),
    legacyReviewSourceBorder = Color(0xFF87715E),
    legacyPhotoViewerBackdrop = Color(0xDE0B0909),
    legacySheetScrim = Color(0xCA100E0D),
    legacyCheckboxOffBg = Color(0xFF3B3B3B),
    legacyReviewResultSuccessBg = Color(0xFF263A30),
    legacyReviewResultWarningBg = Color(0xFF3F3225),
    legacyReviewResultErrorBg = Color(0xFF3E2928),
    legacyReviewResultSuccessBorder = Color(0xFF456D55),
    legacyReviewResultWarningBorder = Color(0xFF725638),
    legacyReviewResultErrorBorder = Color(0xFF78514D),
    legacyNoticeBg = Color(0xFF362B21),
    legacyNoticeBorder = Color(0xFF6C5136),
    legacyNoticeTitle = Color(0xFFF3D4AF),
    legacyNoticeText = Color(0xFFF1D5B3),
    legacyCriticalNoticeBg = Color(0xFF3A2926),
    legacyCriticalNoticeBorder = Color(0xFF80514C),
    legacyCriticalNoticeText = Color(0xFFFFD7D1),
    legacyPublishDoneDiskBg = Color(0xFF245740),
    legacyPublishDoneCheck = Color(0xFFE6FFF2),
    legacyPublishFailedBg = Color(0xFF492927),
    legacyPriceNoticeBg = Color(0xFF302822),
    legacyPriceNoticeBorder = Color(0xFF75583D),
    legacyPriceBadgeBg = Color(0xFF4A382A),
    legacyPriceDiffBadgeText = Color(0xFFD5B991),
    legacyStateBadgeBg = Color(0xFF463D34),
    legacyStateBadgeSkippedBg = Color(0xFF423B36),
    legacySourceBoxHighlight = Color(0xFFFFBC74),
    legacyDisabledButtonBg = Color(0xFF65513C),
    legacyPhotoTileBg = Color(0xFFE9DDC9),
    legacyPhotoPlaceholderBg = Color(0xFF4A382A),
    legacySelectedChipBg = Color(0xFF4A382A),
    legacyDangerButtonBg = Color(0xFF693630),
    legacyDangerButtonBorder = Color(0xFF7B453E),
    legacyDangerButtonText = Color(0xFFFFE8E5),
    legacyDiscountBadgeBg = Color(0xFF4B3826),
    legacyDiscountBadgeBorder = Color(0xFF9C7A52),
    legacySoldOutDiscountBg = Color(0xFF414141),
    legacySoldOutDiscountBorder = Color(0xFF666666),
    legacySoldOutDiscountText = Color(0xFFB0B0B0),
    legacySoldOutStatusBorder = Color(0xFF737373),
    legacySoldOutTextPrimary = Color(0xFFB1B1B1),
    legacySoldOutTextSecondary = Color(0xFFADADAD), // stage 2: was #929292 (below 4.5:1 on cards)
    legacySoldOutOptionText = Color(0xFFADADAD), // stage 2: was #999999 (below 4.5:1 on cards)
    legacySoldOutThumbnailBorder = Color(0xFF686868),
    legacyInputHint = BottleMapPalette.textMuted, // stage 2: was #938780 (4.0:1)
    legacyInputPlaceholder = BottleMapPalette.textMuted, // stage 2: was #A69B91
    legacyOwnerEntryCardBg = Color(0xFF2A2521),
    legacyOwnerEntryCardBorder = Color(0xFF8C6C4A),
    legacyOwnerEntryIconBg = Color(0xFF5C4329),
    legacyAccountRowDivider = Color(0xFF3F3732),
    legacyOnPrimaryCanvas = BottleMapPalette.canvas,
    legacyMapControlBg = Color.White,
    legacyMapControlContent = Color.Black,
    legacyBarCardChevron = Color.White,
    legacyScrollTopButtonBg = BottleMapPalette.surfaceElevated, // stage 2 (#241): was Color.Black, same as the page
    scrollTopButtonBorder = BottleMapPalette.outline,
)

/**
 * Light "warm whisky paper" proposal (stage 3, not approved yet). Approved roles come from
 * [BottleMapLightPalette]; each legacy role follows the light value of the role its KDoc names,
 * tuned where the dark value deliberately differed. Photo-viewer backdrop, the highlight box over
 * the menu photo and the map controls sit on photos or map tiles, so they keep their dark values.
 * Checked by docs/ui-review/tools/contrast.py --scheme light.
 */
val BottleMapLightColors: BottleMapColorScheme = BottleMapColorScheme(
    isDark = false,
    canvas = BottleMapLightPalette.canvas,
    surface = BottleMapLightPalette.surface,
    surfaceElevated = BottleMapLightPalette.surfaceElevated,
    surfaceVariant = BottleMapLightPalette.surfaceVariant,
    primary = BottleMapLightPalette.primary,
    onPrimary = BottleMapLightPalette.onPrimary,
    primaryContainer = BottleMapLightPalette.primaryContainer,
    onPrimaryContainer = BottleMapLightPalette.onPrimaryContainer,
    textPrimary = BottleMapLightPalette.textPrimary,
    textSecondary = BottleMapLightPalette.textSecondary,
    textMuted = BottleMapLightPalette.textMuted,
    outline = BottleMapLightPalette.outline,
    outlineVariant = BottleMapLightPalette.outlineVariant,
    divider = BottleMapLightPalette.divider,
    error = BottleMapLightPalette.error,
    onError = BottleMapLightPalette.onError,
    errorContainer = BottleMapLightPalette.errorContainer,
    onErrorContainer = BottleMapLightPalette.onErrorContainer,
    success = BottleMapLightPalette.success,
    onSuccess = BottleMapLightPalette.onSuccess,
    successContainer = BottleMapLightPalette.successContainer,
    onSuccessContainer = BottleMapLightPalette.onSuccessContainer,
    scrim = BottleMapLightPalette.scrim,
    legacyPrimaryHover = Color(0xFF744A16),
    legacyToastBg = BottleMapLightPalette.primaryContainer,
    legacyToastBorder = Color(0xFFC29A66),
    legacyToastText = BottleMapLightPalette.onPrimaryContainer,
    legacyAlertBg = BottleMapLightPalette.errorContainer,
    legacyAlertBorder = Color(0xFFD9A49B),
    legacyReviewPendingBorder = Color(0xFFB8986F),
    legacyReviewIssueDivider = Color(0xFFE4D8C5),
    legacyReviewPourPanelBorder = Color(0xFFC29A66),
    legacyReviewPourPanelBg = Color(0xFFF8EAD3),
    legacyReviewDetailsBg = Color(0xFFF8F2E8),
    legacyReviewDetailNameBg = BottleMapLightPalette.surfaceElevated,
    legacyReviewSelectedBg = BottleMapLightPalette.primaryContainer,
    legacyReviewSelectedText = BottleMapLightPalette.onPrimaryContainer,
    legacyReviewPrimaryChoiceBorder = BottleMapLightPalette.primary,
    legacyReviewPrimaryChoiceText = BottleMapLightPalette.onPrimaryContainer,
    legacyReviewPublishBorder = Color(0xFFC9AC86),
    legacyReviewPublishBg = BottleMapLightPalette.surface,
    legacyReviewPublishProgress = BottleMapLightPalette.primary,
    legacyReviewMergeNoticeText = Color(0xFF6B4513),
    legacyReviewMergeButtonBg = BottleMapLightPalette.surfaceVariant,
    legacyReviewExcludeBg = Color(0xFFFBE7E3),
    legacyReviewExcludeBorder = Color(0xFFD9A49B),
    legacyReviewExcludeText = BottleMapLightPalette.onErrorContainer,
    legacyReviewCategoryBorder = Color(0xFFB7A893),
    legacyReviewSourceBorder = Color(0xFFA8977F),
    legacyPhotoViewerBackdrop = Color(0xDE0B0909),
    legacySheetScrim = Color(0x992A2219),
    legacyCheckboxOffBg = Color(0xFFE6DCCB),
    legacyReviewResultSuccessBg = BottleMapLightPalette.successContainer,
    legacyReviewResultWarningBg = BottleMapLightPalette.primaryContainer,
    legacyReviewResultErrorBg = BottleMapLightPalette.errorContainer,
    legacyReviewResultSuccessBorder = Color(0xFF7FB394),
    legacyReviewResultWarningBorder = Color(0xFFC9A06A),
    legacyReviewResultErrorBorder = Color(0xFFD9A49B),
    legacyNoticeBg = Color(0xFFF8EAD3),
    legacyNoticeBorder = Color(0xFFD4B285),
    legacyNoticeTitle = Color(0xFF4A3010),
    legacyNoticeText = Color(0xFF4A3418),
    legacyCriticalNoticeBg = Color(0xFFFBE7E3),
    legacyCriticalNoticeBorder = Color(0xFFE0A59C),
    legacyCriticalNoticeText = BottleMapLightPalette.onErrorContainer,
    legacyPublishDoneDiskBg = BottleMapLightPalette.successContainer,
    legacyPublishDoneCheck = BottleMapLightPalette.onSuccessContainer,
    legacyPublishFailedBg = BottleMapLightPalette.errorContainer,
    legacyPriceNoticeBg = Color(0xFFFBF3E6),
    legacyPriceNoticeBorder = Color(0xFFCFAE82),
    legacyPriceBadgeBg = BottleMapLightPalette.primaryContainer,
    legacyPriceDiffBadgeText = Color(0xFF5A3A12),
    legacyStateBadgeBg = BottleMapLightPalette.surfaceVariant,
    legacyStateBadgeSkippedBg = Color(0xFFE8E2D9),
    legacySourceBoxHighlight = Color(0xFFFFBC74),
    legacyDisabledButtonBg = Color(0xFFDCCBB3),
    legacyPhotoTileBg = Color(0xFFE9DDC9),
    legacyPhotoPlaceholderBg = BottleMapLightPalette.surfaceVariant,
    legacySelectedChipBg = BottleMapLightPalette.primaryContainer,
    legacyDangerButtonBg = BottleMapLightPalette.errorContainer,
    legacyDangerButtonBorder = Color(0xFFE0A59C),
    legacyDangerButtonText = BottleMapLightPalette.onErrorContainer,
    legacyDiscountBadgeBg = BottleMapLightPalette.primaryContainer,
    legacyDiscountBadgeBorder = Color(0xFFC29A66),
    legacySoldOutDiscountBg = Color(0xFFE6E6E6),
    legacySoldOutDiscountBorder = Color(0xFFA8A8A8),
    legacySoldOutDiscountText = Color(0xFF595959),
    legacySoldOutStatusBorder = Color(0xFF9A9A9A),
    legacySoldOutTextPrimary = Color(0xFF5E5E5E),
    legacySoldOutTextSecondary = Color(0xFF636363),
    legacySoldOutOptionText = Color(0xFF636363),
    legacySoldOutThumbnailBorder = Color(0xFFB5B5B5),
    legacyInputHint = BottleMapLightPalette.textMuted,
    legacyInputPlaceholder = BottleMapLightPalette.textMuted,
    legacyOwnerEntryCardBg = BottleMapLightPalette.surface,
    legacyOwnerEntryCardBorder = Color(0xFFC29A66),
    legacyOwnerEntryIconBg = BottleMapLightPalette.primaryContainer,
    legacyAccountRowDivider = BottleMapLightPalette.outlineVariant,
    legacyOnPrimaryCanvas = BottleMapLightPalette.onPrimary,
    legacyMapControlBg = Color.White,
    legacyMapControlContent = Color.Black,
    legacyBarCardChevron = BottleMapLightPalette.textPrimary,
    legacyScrollTopButtonBg = BottleMapLightPalette.surface,
    scrollTopButtonBorder = BottleMapLightPalette.outline,
)

/**
 * The colour scheme of the nearest [BottleMapTheme]. Defaults to dark so that a composable rendered
 * outside any theme (an old preview, a test) looks like the stage 2 app.
 */
val LocalBottleMapColors = staticCompositionLocalOf { BottleMapDarkColors }

/**
 * Role-named colours for screen code. Every member reads the scheme of the nearest
 * [BottleMapTheme] ([LocalBottleMapColors]), so it must be read in composable scope; code that
 * draws outside composition (draw lambdas, bitmaps, remembered objects) reads the colour first and
 * passes it in.
 *
 * Approved roles map to [BottleMapPalette] (dark) and [BottleMapLightPalette] (light). Every other
 * colour is a "기존 값 유지용" (legacy-preserving) token named `legacy` + role; each KDoc says where
 * it is used and the role it should probably become.
 *
 * Illustration and third-party brand colours are not theme roles and live in the static objects
 * below ([P18BottleIllustrationColors], [MenuThumbnailIllustrationColors],
 * [PublishBottleIllustrationColors], [ReviewPaperIllustrationColors], [GoogleBrandColors]).
 * The mapping from each literal to its token is in docs/ui-review/1-tokens/token-map.md.
 */
object BottleMapColors {
    // Approved roles (BottleMapPalette in dark, BottleMapLightPalette in light).
    val canvas: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.canvas
    val surface: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.surface
    val surfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.surfaceElevated
    val surfaceVariant: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.surfaceVariant
    val primary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.primary
    val onPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onPrimary
    val primaryContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.primaryContainer
    val onPrimaryContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onPrimaryContainer
    val textPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.textPrimary
    val textSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.textSecondary
    val textMuted: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.textMuted
    val outline: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.outline
    val outlineVariant: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.outlineVariant
    val divider: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.divider
    val error: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.error
    val onError: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onError
    val errorContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.errorContainer
    val onErrorContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onErrorContainer
    val success: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.success
    val onSuccess: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onSuccess
    val successContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.successContainer
    val onSuccessContainer: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.onSuccessContainer
    val scrim: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.scrim
    // Legacy-preserving ("기존 값 유지용") colours.
    /** UxColor.goldHover (declared, currently unused). Stage 2: primary. */
    val legacyPrimaryHover: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPrimaryHover
    /** UxColor.toastBg: UxToast background. Stage 2: primaryContainer. */
    val legacyToastBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyToastBg
    /** UxColor.toastBorder: UxToast border. Stage 2: outline. */
    val legacyToastBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyToastBorder
    /** UxColor.toastText: UxToast message. Stage 2: onPrimaryContainer. */
    val legacyToastText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyToastText
    /** UxColor.alertBg: alert banner background. Stage 2: errorContainer. */
    val legacyAlertBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyAlertBg
    /** UxColor.alertBorder: alert banner border. Stage 2: outline. */
    val legacyAlertBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyAlertBorder
    /**
     * ReviewColor.pendingBorder: border of a review card that still needs a decision. Stage 2:
     * outline.
     */
    val legacyReviewPendingBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPendingBorder
    /**
     * ReviewColor.issueDivider: divider inside a review card (outlineVariant at alpha 0x75). Stage
     * 2: divider.copy(alpha).
     */
    val legacyReviewIssueDivider: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewIssueDivider
    /** ReviewColor.pourPanelBorder: default-pour panel border. Stage 2: outline. */
    val legacyReviewPourPanelBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPourPanelBorder
    /** ReviewColor.pourPanelBg: default-pour panel background. Stage 2: primaryContainer. */
    val legacyReviewPourPanelBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPourPanelBg
    /** ReviewColor.detailsBg: expanded details area of a review card. Stage 2: surface. */
    val legacyReviewDetailsBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewDetailsBg
    /** ReviewColor.detailNameBg: name row in review details. Stage 2: surfaceElevated. */
    val legacyReviewDetailNameBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewDetailNameBg
    /**
     * ReviewColor.selectedBg: selected choice / selectable row / size chip background. Stage 2:
     * primaryContainer.
     */
    val legacyReviewSelectedBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewSelectedBg
    /** ReviewColor.selectedText: text on legacyReviewSelectedBg. Stage 2: onPrimaryContainer. */
    val legacyReviewSelectedText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewSelectedText
    /** ReviewColor.primaryChoiceBorder (declared, currently unused). Stage 2: primary. */
    val legacyReviewPrimaryChoiceBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPrimaryChoiceBorder
    /** ReviewColor.primaryChoiceText (declared, currently unused). Stage 2: onPrimaryContainer. */
    val legacyReviewPrimaryChoiceText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPrimaryChoiceText
    /** ReviewColor.publishBorder: publish panel border. Stage 2: outline. */
    val legacyReviewPublishBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPublishBorder
    /** ReviewColor.publishBg: publish panel background. Stage 2: surface. */
    val legacyReviewPublishBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPublishBg
    /** ReviewColor.publishProgress: publish progress fill. Stage 2: primary. */
    val legacyReviewPublishProgress: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewPublishProgress
    /**
     * ReviewColor.mergeNotice: "merged lines" notice text in review cards. Stage 2:
     * onPrimaryContainer.
     */
    val legacyReviewMergeNoticeText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewMergeNoticeText
    /** ReviewColor.mergeButtonBg (declared, currently unused). Stage 2: surfaceVariant. */
    val legacyReviewMergeButtonBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewMergeButtonBg
    /** ReviewColor.excludeBg: "exclude" action background. Stage 2: errorContainer. */
    val legacyReviewExcludeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewExcludeBg
    /** ReviewColor.excludeBorder: "exclude" action border. Stage 2: outline. */
    val legacyReviewExcludeBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewExcludeBorder
    /** ReviewColor.excludeText: "exclude" action text. Stage 2: onErrorContainer. */
    val legacyReviewExcludeText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewExcludeText
    /** ReviewColor.categoryBorder: category choice border. Stage 2: outline. */
    val legacyReviewCategoryBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewCategoryBorder
    /** ReviewColor.sourceBorder: frame around the source crop / real photo. Stage 2: outline. */
    val legacyReviewSourceBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewSourceBorder
    /**
     * ReviewColor.photoBackdrop: full-screen photo viewer backdrop (review). Stage 2:
     * scrim.copy(alpha).
     */
    val legacyPhotoViewerBackdrop: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPhotoViewerBackdrop
    /** ReviewColor.sheetScrim: scrim behind the review bottom sheet. Stage 2: scrim.copy(alpha). */
    val legacySheetScrim: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySheetScrim
    /** ReviewColor.checkboxOff: unchecked checkbox fill in review. Stage 2: surfaceVariant. */
    val legacyCheckboxOffBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyCheckboxOffBg
    /** PhotoReviewScreen result icon disk, success. Stage 2: successContainer. */
    val legacyReviewResultSuccessBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultSuccessBg
    /** PhotoReviewScreen result icon disk, unknown failure. Stage 2: primaryContainer. */
    val legacyReviewResultWarningBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultWarningBg
    /** PhotoReviewScreen result icon disk, failure. Stage 2: errorContainer. */
    val legacyReviewResultErrorBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultErrorBg
    /** PhotoReviewScreen result icon border, success. Stage 2: success. */
    val legacyReviewResultSuccessBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultSuccessBorder
    /** PhotoReviewScreen result icon border, unknown failure. Stage 2: outline. */
    val legacyReviewResultWarningBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultWarningBorder
    /** PhotoReviewScreen result icon border, failure. Stage 2: outline. */
    val legacyReviewResultErrorBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyReviewResultErrorBorder
    /** PhotoReviewScreen PublicationNote background (normal). Stage 2: primaryContainer. */
    val legacyNoticeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyNoticeBg
    /** PhotoReviewScreen PublicationNote border (normal). Stage 2: outline. */
    val legacyNoticeBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyNoticeBorder
    /** PhotoReviewScreen PublicationNote title (normal). Stage 2: onPrimaryContainer. */
    val legacyNoticeTitle: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyNoticeTitle
    /** PhotoReviewScreen PublicationNote body (normal). Stage 2: onPrimaryContainer. */
    val legacyNoticeText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyNoticeText
    /** PhotoReviewScreen PublicationNote background (critical). Stage 2: errorContainer. */
    val legacyCriticalNoticeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyCriticalNoticeBg
    /** PhotoReviewScreen PublicationNote border (critical). Stage 2: outline. */
    val legacyCriticalNoticeBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyCriticalNoticeBorder
    /** PhotoReviewScreen PublicationNote body (critical). Stage 2: onErrorContainer. */
    val legacyCriticalNoticeText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyCriticalNoticeText
    /** OwnerPhotoStage8Screen "done" check disk. Stage 2: successContainer. */
    val legacyPublishDoneDiskBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPublishDoneDiskBg
    /** OwnerPhotoStage8Screen "done" check stroke. Stage 2: onSuccessContainer. */
    val legacyPublishDoneCheck: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPublishDoneCheck
    /** OwnerPhotoStage8Screen "publish failed" card. Stage 2: errorContainer. */
    val legacyPublishFailedBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPublishFailedBg
    /**
     * OwnerPhotoStage8Screen existing-price hint / price-mismatch card background. Stage 2:
     * surface.
     */
    val legacyPriceNoticeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPriceNoticeBg
    /**
     * OwnerPhotoStage8Screen existing-price hint / price-mismatch card border. Stage 2: outline.
     */
    val legacyPriceNoticeBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPriceNoticeBorder
    /** OwnerPhotoStage8Screen V4PriceBadge background. Stage 2: primaryContainer. */
    val legacyPriceBadgeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPriceBadgeBg
    /** OwnerPhotoStage8Screen "price differs" badge text. Stage 2: onPrimaryContainer. */
    val legacyPriceDiffBadgeText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPriceDiffBadgeText
    /** OwnerPhotoStage8Screen V4ReviewStateBadge background. Stage 2: surfaceVariant. */
    val legacyStateBadgeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyStateBadgeBg
    /** OwnerPhotoStage8Screen V4ReviewStateBadge background, "skipped". Stage 2: surfaceVariant. */
    val legacyStateBadgeSkippedBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyStateBadgeSkippedBg
    /**
     * OwnerPhotoStage8Screen highlight box drawn over the original menu photo. Stage 2: primary.
     */
    val legacySourceBoxHighlight: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySourceBoxHighlight
    /** OwnerMenuPhotoStage7Screen primary button disabled container. Stage 2: surfaceVariant. */
    val legacyDisabledButtonBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDisabledButtonBg
    /**
     * Menu-photo thumbnail tile background (OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen).
     * Stage 2: surfaceVariant.
     */
    val legacyPhotoTileBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPhotoTileBg
    /** OwnerPreviewHtmlV4Screen bar photo pager background. Stage 2: surfaceVariant. */
    val legacyPhotoPlaceholderBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyPhotoPlaceholderBg
    /** OwnerV4Visual V4TagChip selected background. Stage 2: primaryContainer. */
    val legacySelectedChipBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySelectedChipBg
    /**
     * OwnerManualMenuScreen danger buttons (cancel import, reset menu, ManualTopButton danger).
     * Stage 2: errorContainer.
     */
    val legacyDangerButtonBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDangerButtonBg
    /** OwnerManualMenuScreen danger button border. Stage 2: outline. */
    val legacyDangerButtonBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDangerButtonBorder
    /** OwnerManualMenuScreen danger button text/icon. Stage 2: onErrorContainer. */
    val legacyDangerButtonText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDangerButtonText
    /**
     * Discount badge background (CustomerP18DetailShared, OwnerSharedMenuRow,
     * OwnerManualMenuScreen). Stage 2: primaryContainer.
     */
    val legacyDiscountBadgeBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDiscountBadgeBg
    /** Discount badge border (same places). Stage 2: outline. */
    val legacyDiscountBadgeBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyDiscountBadgeBorder
    /**
     * Discount badge background on a sold-out row (OwnerSharedMenuRow). Stage 2: surfaceVariant.
     */
    val legacySoldOutDiscountBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutDiscountBg
    /** Discount badge border on a sold-out row (OwnerSharedMenuRow). Stage 2: outline. */
    val legacySoldOutDiscountBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutDiscountBorder
    /** Discount badge text on a sold-out row (OwnerSharedMenuRow). Stage 2: textMuted. */
    val legacySoldOutDiscountText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutDiscountText
    /** Sold-out status badge border (P18SoldOutBadge, OwnerSharedMenuRow). Stage 2: outline. */
    val legacySoldOutStatusBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutStatusBorder
    /** Sold-out primary text: item / bar name, price, sold-out badge text. Stage 2: textMuted. */
    val legacySoldOutTextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutTextPrimary
    /** Sold-out secondary text in menu rows. Stage 2: textMuted. */
    val legacySoldOutTextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutTextSecondary
    /** Sold-out pour and price text in OwnerMenuPriceLine. Stage 2: textMuted. */
    val legacySoldOutOptionText: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutOptionText
    /**
     * Sold-out menu thumbnail border (normal state uses outlineVariant). Stage 2: outlineVariant.
     */
    val legacySoldOutThumbnailBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacySoldOutThumbnailBorder
    /** OwnerV4Visual multi-line field hint text. Stage 2: textMuted. */
    val legacyInputHint: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyInputHint
    /** OwnerV4Visual V4FormField placeholder. Stage 2: textMuted. */
    val legacyInputPlaceholder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyInputPlaceholder
    /** AccountScreens "my bar" entry card background. Stage 2: surface. */
    val legacyOwnerEntryCardBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyOwnerEntryCardBg
    /** AccountScreens "my bar" entry card border. Stage 2: outline. */
    val legacyOwnerEntryCardBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyOwnerEntryCardBorder
    /** AccountScreens "my bar" entry icon tile. Stage 2: primaryContainer. */
    val legacyOwnerEntryIconBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyOwnerEntryIconBg
    /** AccountScreens settings row divider. Stage 2: divider. */
    val legacyAccountRowDivider: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyAccountRowDivider
    /**
     * Google sign-in button label on the gold button (value is canvas, role is onPrimary). Stage
     * 2: onPrimary.
     */
    val legacyOnPrimaryCanvas: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyOnPrimaryCanvas
    /**
     * CustomerP18Explore map "my location" button fill. Stage 2: surface (map control role to be
     * defined).
     */
    val legacyMapControlBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyMapControlBg
    /**
     * CustomerP18Explore map "my location" button border and icon. Stage 2: onSurface on map
     * control.
     */
    val legacyMapControlContent: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyMapControlContent
    /** CustomerP18Explore bar card open-arrow chevron. Stage 2: textPrimary. */
    val legacyBarCardChevron: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyBarCardChevron
    /** P18ScrollTopButton background. Stage 2: surfaceElevated. */
    val legacyScrollTopButtonBg: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.legacyScrollTopButtonBg
    /** Stage 2 (#241): ring around the scroll-to-top disk so it stands out from the page (>= 3:1). */
    val scrollTopButtonBorder: Color
        @Composable @ReadOnlyComposable get() = LocalBottleMapColors.current.scrollTopButtonBorder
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
    /** Tile behind the bottle. Follows the theme: a dark tile on a light page read as a hole (stage 3). */
    val background: Color @Composable @ReadOnlyComposable
        get() = if (LocalBottleMapColors.current.isDark) Color(0xFF40352C) else Color(0xFFEADFCB)
    val bottle: Color = Color(0xFF658C7A)
    val cap: Color = Color(0xFF967F58)
    val label: Color = Color(0xFFE1D2B5)
    val soldOutBackground: Color @Composable @ReadOnlyComposable
        get() = if (LocalBottleMapColors.current.isDark) Color(0xFF363636) else Color(0xFFE4E4E4)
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
