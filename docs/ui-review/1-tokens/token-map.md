# UI refactor stage 1: token map

Stage 1 rule: the screen must not change by one pixel. Screen code stops writing literal colours and
text sizes and uses the tokens in `ui/theme/BottleMapColors.kt` and `ui/theme/BottleMapTextSize.kt` instead.
Every token below has exactly the value of the literal it replaces (ARGB including alpha; sp including
half sizes). Do not change a value, merge two tokens, or pick a "close" approved role in this stage.

Generated from the source at `main` 04e96b71. Line numbers are from that revision; if a file has moved,
find the literal by the context column.

## How to replace

- `Color(0x…)` → the token in the table. Add `import com.zerotoone.bottlemap.ui.theme.BottleMapColors` (or the
  illustration object). Where the line spells `androidx.compose.ui.graphics.Color(0x…)`, replace the whole expression.
- `N.sp` in `fontSize = …`, `TextStyle(fontSize = …)` and `if (…) A.sp else B.sp` → `BottleMapTextSize.x`.
- Float sizes (`uxText(13f, …)`, `ReviewField(fontSize = 12f)`, `ReviewChoice(fontSize = 10f)`, `SelectableRow(…, 13f, …)`,
  default parameters `fontSize: Float = 13f`, comparisons `fontSize >= 13f`, `Paint.textSize = 10f*d`) →
  `BottleMapTextSize.x.value` (TextUnit.value is the sp number, so `legacyMeta11.value == 11f`).
- Local palette objects (`UxColor`, `V4Color`, `ReviewColor`, `RegistrationV4`) stay, with the same member names, so the
  hundreds of call sites that use them do not change. Only their member definitions change (see each file's note).
- `lineHeight`, `letterSpacing` and dp values are out of scope for stage 1; leave them as they are.
- `android.graphics.Color.rgb(…)` ints in `NearbyKakaoMap.kt` and `BarLocationMapScreen.kt` (Kakao map Paint colours) are
  not `Color(0x…)` literals and are out of scope for stage 1 (follow-up: `BottleMapColors.x.toArgb()`).
- `ui/theme/Tokens.kt` itself is not part of this inventory.

## Counts

- Colour occurrences mapped: 223 `Color(0x…)` literals (134 distinct values) and 11 `Color.White/Black/Transparent` uses.
- Size occurrences mapped: 419 `N.sp` literals and 121 Float size literals.
- Colour tokens: 23 approved roles, 80 legacy tokens, 48 illustration/brand values in 5 static objects.
- Text-size tokens: 13 approved roles, 101 legacy tokens.

## Legacy ("기존 값 유지용") colour tokens

| Token | Value | Where used | Suggested approved role (stage 2) |
|---|---|---|---|
| `legacyPrimaryHover` | `0xFFD9AD7D` | UxColor.goldHover (declared, currently unused) | primary |
| `legacyToastBg` | `0xFF483829` | UxColor.toastBg: UxToast background | primaryContainer |
| `legacyToastBorder` | `0xFF8D6A4B` | UxColor.toastBorder: UxToast border | outline |
| `legacyToastText` | `0xFFF3E3CE` | UxColor.toastText: UxToast message | onPrimaryContainer |
| `legacyAlertBg` | `0xFF49312E` | UxColor.alertBg: alert banner background | errorContainer |
| `legacyAlertBorder` | `0xFF795149` | UxColor.alertBorder: alert banner border | outline |
| `legacyReviewPendingBorder` | `0xFF715640` | ReviewColor.pendingBorder: border of a review card that still needs a decision | outline |
| `legacyReviewIssueDivider` | `0x7551473F` | ReviewColor.issueDivider: divider inside a review card (outlineVariant at alpha 0x75) | divider.copy(alpha) |
| `legacyReviewPourPanelBorder` | `0xFF927049` | ReviewColor.pourPanelBorder: default-pour panel border | outline |
| `legacyReviewPourPanelBg` | `0xFF3D3026` | ReviewColor.pourPanelBg: default-pour panel background | primaryContainer |
| `legacyReviewDetailsBg` | `0xFF292521` | ReviewColor.detailsBg: expanded details area of a review card | surface |
| `legacyReviewDetailNameBg` | `0xFF332D28` | ReviewColor.detailNameBg: name row in review details | surfaceElevated |
| `legacyReviewSelectedBg` | `0xFF5E4833` | ReviewColor.selectedBg: selected choice / selectable row / size chip background | primaryContainer |
| `legacyReviewSelectedText` | `0xFFFFE0B8` | ReviewColor.selectedText: text on legacyReviewSelectedBg | onPrimaryContainer |
| `legacyReviewPrimaryChoiceBorder` | `0xFF9E7A54` | ReviewColor.primaryChoiceBorder (declared, currently unused) | primary |
| `legacyReviewPrimaryChoiceText` | `0xFFFFDDB0` | ReviewColor.primaryChoiceText (declared, currently unused) | onPrimaryContainer |
| `legacyReviewPublishBorder` | `0xFF735B43` | ReviewColor.publishBorder: publish panel border | outline |
| `legacyReviewPublishBg` | `0xFF332B25` | ReviewColor.publishBg: publish panel background | surface |
| `legacyReviewPublishProgress` | `0xFF806044` | ReviewColor.publishProgress: publish progress fill | primary |
| `legacyReviewMergeNoticeText` | `0xFFE4C397` | ReviewColor.mergeNotice: "merged lines" notice text in review cards | onPrimaryContainer |
| `legacyReviewMergeButtonBg` | `0xFF514236` | ReviewColor.mergeButtonBg (declared, currently unused) | surfaceVariant |
| `legacyReviewExcludeBg` | `0xFF382925` | ReviewColor.excludeBg: "exclude" action background | errorContainer |
| `legacyReviewExcludeBorder` | `0xFF745149` | ReviewColor.excludeBorder: "exclude" action border | outline |
| `legacyReviewExcludeText` | `0xFFEBD5CE` | ReviewColor.excludeText: "exclude" action text | onErrorContainer |
| `legacyReviewCategoryBorder` | `0xFF806B55` | ReviewColor.categoryBorder: category choice border | outline |
| `legacyReviewSourceBorder` | `0xFF87715E` | ReviewColor.sourceBorder: frame around the source crop / real photo | outline |
| `legacyPhotoViewerBackdrop` | `0xDE0B0909` | ReviewColor.photoBackdrop: full-screen photo viewer backdrop (review) | scrim.copy(alpha) |
| `legacySheetScrim` | `0xCA100E0D` | ReviewColor.sheetScrim: scrim behind the review bottom sheet | scrim.copy(alpha) |
| `legacyCheckboxOffBg` | `0xFF3B3B3B` | ReviewColor.checkboxOff: unchecked checkbox fill in review | surfaceVariant |
| `legacyReviewResultSuccessBg` | `0xFF263A30` | PhotoReviewScreen result icon disk, success | successContainer |
| `legacyReviewResultWarningBg` | `0xFF3F3225` | PhotoReviewScreen result icon disk, unknown failure | primaryContainer |
| `legacyReviewResultErrorBg` | `0xFF3E2928` | PhotoReviewScreen result icon disk, failure | errorContainer |
| `legacyReviewResultSuccessBorder` | `0xFF456D55` | PhotoReviewScreen result icon border, success | success |
| `legacyReviewResultWarningBorder` | `0xFF725638` | PhotoReviewScreen result icon border, unknown failure | outline |
| `legacyReviewResultErrorBorder` | `0xFF78514D` | PhotoReviewScreen result icon border, failure | outline |
| `legacyNoticeBg` | `0xFF362B21` | PhotoReviewScreen PublicationNote background (normal) | primaryContainer |
| `legacyNoticeBorder` | `0xFF6C5136` | PhotoReviewScreen PublicationNote border (normal) | outline |
| `legacyNoticeTitle` | `0xFFF3D4AF` | PhotoReviewScreen PublicationNote title (normal) | onPrimaryContainer |
| `legacyNoticeText` | `0xFFF1D5B3` | PhotoReviewScreen PublicationNote body (normal) | onPrimaryContainer |
| `legacyCriticalNoticeBg` | `0xFF3A2926` | PhotoReviewScreen PublicationNote background (critical) | errorContainer |
| `legacyCriticalNoticeBorder` | `0xFF80514C` | PhotoReviewScreen PublicationNote border (critical) | outline |
| `legacyCriticalNoticeText` | `0xFFFFD7D1` | PhotoReviewScreen PublicationNote body (critical) | onErrorContainer |
| `legacyPublishDoneDiskBg` | `0xFF245740` | OwnerPhotoStage8Screen "done" check disk | successContainer |
| `legacyPublishDoneCheck` | `0xFFE6FFF2` | OwnerPhotoStage8Screen "done" check stroke | onSuccessContainer |
| `legacyPublishFailedBg` | `0xFF492927` | OwnerPhotoStage8Screen "publish failed" card | errorContainer |
| `legacyPriceNoticeBg` | `0xFF302822` | OwnerPhotoStage8Screen existing-price hint / price-mismatch card background | surface |
| `legacyPriceNoticeBorder` | `0xFF75583D` | OwnerPhotoStage8Screen existing-price hint / price-mismatch card border | outline |
| `legacyPriceBadgeBg` | `0xFF4A382A` | OwnerPhotoStage8Screen V4PriceBadge background | primaryContainer |
| `legacyPriceDiffBadgeText` | `0xFFD5B991` | OwnerPhotoStage8Screen "price differs" badge text | onPrimaryContainer |
| `legacyStateBadgeBg` | `0xFF463D34` | OwnerPhotoStage8Screen V4ReviewStateBadge background | surfaceVariant |
| `legacyStateBadgeSkippedBg` | `0xFF423B36` | OwnerPhotoStage8Screen V4ReviewStateBadge background, "skipped" | surfaceVariant |
| `legacySourceBoxHighlight` | `0xFFFFBC74` | OwnerPhotoStage8Screen highlight box drawn over the original menu photo | primary |
| `legacyDisabledButtonBg` | `0xFF65513C` | OwnerMenuPhotoStage7Screen primary button disabled container | surfaceVariant |
| `legacyPhotoTileBg` | `0xFFE9DDC9` | Menu-photo thumbnail tile background (OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen) | surfaceVariant |
| `legacyPhotoPlaceholderBg` | `0xFF4A382A` | OwnerPreviewHtmlV4Screen bar photo pager background | surfaceVariant |
| `legacySelectedChipBg` | `0xFF4A382A` | OwnerV4Visual V4TagChip selected background | primaryContainer |
| `legacyDangerButtonBg` | `0xFF693630` | OwnerManualMenuScreen danger buttons (cancel import, reset menu, ManualTopButton danger) | errorContainer |
| `legacyDangerButtonBorder` | `0xFF7B453E` | OwnerManualMenuScreen danger button border | outline |
| `legacyDangerButtonText` | `0xFFFFE8E5` | OwnerManualMenuScreen danger button text/icon | onErrorContainer |
| `legacyDiscountBadgeBg` | `0xFF4B3826` | Discount badge background (CustomerP18DetailShared, OwnerSharedMenuRow, OwnerManualMenuScreen) | primaryContainer |
| `legacyDiscountBadgeBorder` | `0xFF9C7A52` | Discount badge border (same places) | outline |
| `legacySoldOutDiscountBg` | `0xFF414141` | Discount badge background on a sold-out row (OwnerSharedMenuRow) | surfaceVariant |
| `legacySoldOutDiscountBorder` | `0xFF666666` | Discount badge border on a sold-out row (OwnerSharedMenuRow) | outline |
| `legacySoldOutDiscountText` | `0xFFB0B0B0` | Discount badge text on a sold-out row (OwnerSharedMenuRow) | textMuted |
| `legacySoldOutStatusBorder` | `0xFF737373` | Sold-out status badge border (P18SoldOutBadge, OwnerSharedMenuRow) | outline |
| `legacySoldOutTextPrimary` | `0xFFB1B1B1` | Sold-out primary text: item / bar name, price, sold-out badge text | textMuted |
| `legacySoldOutTextSecondary` | `0xFF929292` | Sold-out secondary text in menu rows | textMuted |
| `legacySoldOutOptionText` | `0xFF999999` | Sold-out pour and price text in OwnerMenuPriceLine | textMuted |
| `legacySoldOutThumbnailBorder` | `0xFF686868` | Sold-out menu thumbnail border (normal state uses outlineVariant) | outlineVariant |
| `legacyInputHint` | `0xFF938780` | OwnerV4Visual multi-line field hint text | textMuted |
| `legacyInputPlaceholder` | `0xFFA69B91` | OwnerV4Visual V4FormField placeholder | textMuted |
| `legacyOwnerEntryCardBg` | `0xFF2A2521` | AccountScreens "my bar" entry card background | surface |
| `legacyOwnerEntryCardBorder` | `0xFF8C6C4A` | AccountScreens "my bar" entry card border | outline |
| `legacyOwnerEntryIconBg` | `0xFF5C4329` | AccountScreens "my bar" entry icon tile | primaryContainer |
| `legacyAccountRowDivider` | `0xFF3F3732` | AccountScreens settings row divider | divider |
| `legacyOnPrimaryCanvas` | `BottleMapPalette.canvas (0xFF211E1B)` | Google sign-in button label on the gold button (value is canvas, role is onPrimary) | onPrimary |
| `legacyMapControlBg` | `Color.White` | CustomerP18Explore map "my location" button fill | surface (map control role to be defined) |
| `legacyMapControlContent` | `Color.Black` | CustomerP18Explore map "my location" button border and icon | onSurface on map control |
| `legacyBarCardChevron` | `Color.White` | CustomerP18Explore bar card open-arrow chevron | textPrimary |
| `legacyScrollTopButtonBg` | `Color.Black` | P18ScrollTopButton background | surfaceElevated |

## Legacy ("기존 값 유지용") text-size tokens

| Token | Value | Where used | Suggested approved role (stage 2) |
|---|---|---|---|
| `legacyBadge8` | 8.sp | status / discount / "new" badge text: CustomerP18DetailShared, OwnerSharedMenuRow | featureTag (12) or a badge role |
| `legacyBadge9` | 9.sp | status / discount / "new" badge text: CustomerUnifiedSearch, OwnerSharedMenuRow | featureTag (12) or a badge role |
| `legacyBadge9Half` | 9.5.sp | status / discount / "new" badge text: PhotoReviewCard | featureTag (12) or a badge role |
| `legacyBadge10` | 10.sp | status / discount / "new" badge text: OwnerManualMenuScreen, PhotoReviewCard ×2 | featureTag (12) or a badge role |
| `legacyBadge10Half` | 10.5.sp | status / discount / "new" badge text: CustomerP18DetailShared | featureTag (12) or a badge role |
| `legacyBadge11` | 11.sp | status / discount / "new" badge text: OwnerPhotoStage8Screen ×2 | featureTag (12) or a badge role |
| `legacyBadge12` | 12.sp | status / discount / "new" badge text: OwnerRegistrationDashboard, OwnerRegistrationReviewV4, OwnerRegistrationV4Components | featureTag (12) or a badge role |
| `legacyBody11` | 11.sp | body copy: CustomerP18Detail, OwnerPreviewHtmlV4Screen | body (16) / label (14) |
| `legacyBody13` | 13.sp | body copy: OwnerManagementHomeScreen, OwnerPreviewHtmlV4Screen, PhotoReviewCard | body (16) / label (14) |
| `legacyBody14` | 14.sp | body copy: AccountScreens ×2, CustomerP18Chrome ×2, CustomerP18Components, CustomerP18Explore ×5, CustomerUnifiedSearch, OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen ×3, OwnerPhotoStage8Screen ×5, OwnerRegistrationDashboard ×4, OwnerRegistrationExceptionV4 ×5, OwnerRegistrationReviewV4, OwnerRegistrationV4Components ×6, PhotoReviewScreen | body (16) / label (14) |
| `legacyBody15` | 15.sp | body copy: AccountScreens, CustomerP18Chrome, OwnerRegistrationExceptionV4, OwnerRegistrationV4Components | body (16) / label (14) |
| `legacyBrandWordmark18` | 18.sp | BottleMap wordmark on the customer home: CustomerP18Home | a logo asset or screenTitle |
| `legacyButton10` | 10.sp | button or text-link label: OwnerPhotoStage8Screen, OwnerSharedMenuRow, PhotoReviewCard | label (14) |
| `legacyButton11` | 11.sp | button or text-link label: CustomerP18DetailShared, OwnerManualMenuScreen ×4, OwnerPreviewHtmlV4Screen ×2, PhotoReviewCard ×4, PhotoReviewParts, WelcomeScreens | label (14) |
| `legacyButton12` | 12.sp | button or text-link label: OwnerInfoHtmlV4Screen ×3, OwnerManualMenuScreen ×3, OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen, OwnerPhotoHtmlV4Screen ×4, PhotoReviewCard ×6, PhotoReviewScreen ×3, WelcomeScreens | label (14) |
| `legacyButton13` | 13.sp | button or text-link label: CustomerP18Chrome, CustomerP18Detail, CustomerP18Home, OwnerManualMenuScreen, OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen | label (14) |
| `legacyButton15` | 15.sp | button or text-link label: AccountScreens ×2, MinimalUxKit ×2, OwnerMenuPhotoStage7Screen, OwnerPhotoStage8Screen ×2, PhotoReviewScreen | label (14) |
| `legacyButton16` | 16.sp | button or text-link label: CustomerP18Chrome, GoogleSignInButton, OwnerOnboardingScreen ×2, OwnerRegistrationExceptionV4 ×2, OwnerRegistrationV4Components | label (14) |
| `legacyCardTitle12` | 12.sp | item / card title: CustomerP18DetailShared, OwnerPhotoStage8Screen ×3, OwnerSharedMenuRow, PhotoReviewCard ×2 | cardTitle (16) |
| `legacyCardTitle12Half` | 12.5.sp | item / card title: PhotoReviewCard | cardTitle (16) |
| `legacyCardTitle13` | 13.sp | item / card title: OwnerManualMenuScreen, OwnerPhotoStage8Screen | cardTitle (16) |
| `legacyCardTitle13Half` | 13.5.sp | item / card title: PhotoReviewCard | cardTitle (16) |
| `legacyCardTitle14` | 14.sp | item / card title: CustomerP18Explore, CustomerP18Home, CustomerP18Results, OwnerRegistrationV4Components | cardTitle (16) |
| `legacyCardTitle15` | 15.sp | item / card title: CustomerP18Results, OwnerPhotoStage8Screen ×3 | cardTitle (16) |
| `legacyCardTitle17` | 17.sp | item / card title: AccountScreens, OwnerPhotoStage8Screen ×3 | cardTitle (16) |
| `legacyCheckLabel11` | 11.sp | checkbox label: WelcomeScreens | label (14) |
| `legacyCheckLabel12` | 12.sp | checkbox label: PhotoReviewCard, WelcomeScreens | label (14) |
| `legacyError13` | 13.sp | error message: OwnerBottomConfirmSheet, OwnerOnboardingScreen | caption (12) |
| `legacyError14` | 14.sp | error message: AccountScreens | caption (12) |
| `legacyFieldLabel10Half` | 10.5.sp | form field / row label: PhotoReviewCard | label (14) or caption (12) |
| `legacyFieldLabel11` | 11.sp | form field / row label: CustomerP18Detail, OwnerManualMenuScreen, OwnerPreviewHtmlV4Screen, PhotoReviewCard ×4 | label (14) or caption (12) |
| `legacyFieldLabel12` | 12.sp | form field / row label: OwnerOnboardingScreen, OwnerPhotoStage8Screen ×3, OwnerRegistrationV4Components, PhotoReviewCard ×5 | label (14) or caption (12) |
| `legacyFieldLabel13` | 13.sp | form field / row label: OwnerInfoHtmlV4Screen ×2, OwnerManualMenuScreen ×4, OwnerPhotoStage8Screen, OwnerV4Visual ×2, PhotoReviewCard, PhotoReviewScreen | label (14) or caption (12) |
| `legacyFieldLabel14` | 14.sp | form field / row label: OwnerRegistrationExceptionV4, OwnerRegistrationV4Components | label (14) or caption (12) |
| `legacyFieldMessage10` | 10.sp | field validation or hint message: PhotoReviewCard | caption (12) |
| `legacyFieldMessage11` | 11.sp | field validation or hint message: OwnerRegistrationV4Components | caption (12) |
| `legacyGlyph13` | 13.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerInfoHtmlV4Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph15` | 15.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerMenuPhotoStage7Screen, OwnerOnboardingScreen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph16` | 16.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerManualMenuScreen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph18` | 18.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerPhotoStage8Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph20` | 20.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): CustomerP18Results, CustomerUnifiedSearch, OwnerManualMenuScreen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph21` | 21.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): AccountScreens, OwnerPhotoStage8Screen, OwnerV4Visual | a BmIcon sized in dp (text glyph) |
| `legacyGlyph22` | 22.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): AccountScreens ×2, CustomerP18Home | a BmIcon sized in dp (text glyph) |
| `legacyGlyph24` | 24.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerPhotoStage8Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph25` | 25.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerPhotoStage8Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph26` | 26.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerPhotoStage8Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph28` | 28.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph29` | 29.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerManagementHomeScreen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph30` | 30.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): OwnerMenuPhotoStage7Screen | a BmIcon sized in dp (text glyph) |
| `legacyGlyph44` | 44.sp | text glyph used as an icon (›, ×, ⌕, ←, +, !): PhotoReviewScreen | a BmIcon sized in dp (text glyph) |
| `legacyGoogleGlyph23` | 23.sp | the "G" of the Google sign-in button: GoogleSignInButton | Google's official G logo asset |
| `legacyHeroTitle22` | 22.sp | large screen / result title: AccountScreens, CustomerP18Chrome, CustomerP18Detail | screenTitle (24) or display (28) |
| `legacyHeroTitle23` | 23.sp | large screen / result title: OwnerPhotoStage8Screen ×2, WelcomeScreens | screenTitle (24) or display (28) |
| `legacyHeroTitle25` | 25.sp | large screen / result title: OwnerPhotoStage8Screen, PhotoReviewScreen ×2 | screenTitle (24) or display (28) |
| `legacyHeroTitle26` | 26.sp | large screen / result title: OwnerPhotoStage8Screen ×3 | screenTitle (24) or display (28) |
| `legacyHint13` | 13.sp | input placeholder: OwnerV4Visual ×2 | body (same as its input) |
| `legacyHint14` | 14.sp | input placeholder: CustomerP18Results | body (same as its input) |
| `legacyHint15` | 15.sp | input placeholder: CustomerP18Explore | body (same as its input) |
| `legacyInput12` | 12.sp | input / selected value text: PhotoReviewCard ×2 | body (16) |
| `legacyInput13` | 13.sp | input / selected value text: OwnerManualMenuScreen ×3, OwnerV4Visual, PhotoReviewParts | body (16) |
| `legacyInput14` | 14.sp | input / selected value text: CustomerP18Results, OwnerManualMenuScreen ×3, OwnerOnboardingScreen, OwnerV4Visual, PhotoReviewScreen | body (16) |
| `legacyInput15` | 15.sp | input / selected value text: OwnerPhotoStage8Screen | body (16) |
| `legacyMapMarkerLabel10` | 10.sp | Kakao map marker Paint text (Float, multiplied by density): NearbyKakaoMap ×4 | markerLabel (12) |
| `legacyMenuRowOption10` | 10.sp | pour and price text in compact menu rows (and their measuring TextStyle): CustomerP18DetailShared ×5, OwnerSharedMenuRow ×5 | pourAmount (13) / price / unitRate (12) |
| `legacyMeta10` | 10.sp | secondary info (counts, dates, guidance): PhotoReviewScreen | caption (12) |
| `legacyMeta11` | 11.sp | secondary info (counts, dates, guidance): AccountScreens, CustomerP18Detail ×2, OwnerInfoHtmlV4Screen ×2, OwnerManualMenuScreen ×5, OwnerPhotoStage8Screen ×10, OwnerPreviewHtmlV4Screen, OwnerPreviewV4Menu, OwnerV4Visual, PhotoReviewCard ×9, PhotoReviewScreen ×6, RealReviewSourceVisual, WelcomeScreens | caption (12) |
| `legacyMeta13` | 13.sp | secondary info (counts, dates, guidance): AccountScreens, CustomerP18Explore, CustomerP18Home ×2, CustomerP18Results ×3, CustomerUnifiedSearch, OwnerBottomConfirmSheet, OwnerManualMenuScreen, OwnerMenuPhotoStage7Screen, OwnerPhotoStage8Screen ×3, PhotoReviewScreen ×3 | caption (12) |
| `legacyNotice10Half` | 10.5.sp | inline notice: PhotoReviewCard ×3 | caption (12) |
| `legacyNoticeTitle12` | 12.sp | notice card title: PhotoReviewScreen | label (14) |
| `legacyNoticeTitle14` | 14.sp | notice card title: OwnerPhotoStage8Screen ×2 | label (14) |
| `legacyNoticeTitle15` | 15.sp | notice card title: OwnerPhotoStage8Screen | label (14) |
| `legacyOption12` | 12.sp | selectable row label (PhotoReviewCard SelectableRow): PhotoReviewCard ×2 | label (14) |
| `legacyOption13` | 13.sp | selectable row label (PhotoReviewCard SelectableRow): PhotoReviewCard ×3 | label (14) |
| `legacyPaperMockFocusLine13` | 13.sp | mock menu-paper focused line (illustration): PhotoReviewParts | stays an illustration size |
| `legacyPaperMockHeader10` | 10.sp | mock menu-paper header (illustration): PhotoReviewParts | stays an illustration size |
| `legacyPaperMockHeader16` | 16.sp | mock menu-paper header (illustration): PhotoReviewParts | stays an illustration size |
| `legacyPaperMockLine8` | 8.sp | mock menu-paper line (illustration): PhotoReviewParts ×2 | stays an illustration size |
| `legacyPaperMockLine12` | 12.sp | mock menu-paper line (illustration): PhotoReviewParts ×2 | stays an illustration size |
| `legacyPaperStrip17` | 17.sp | recognised line on the paper strip (illustration): OwnerPhotoStage8Screen ×2 | stays an illustration size |
| `legacyPhotoOverlay10` | 10.sp | text drawn over a photo tile: OwnerMenuPhotoStage7Screen ×2, OwnerOnboardingScreen | caption (12) |
| `legacyPhotoOverlay11` | 11.sp | text drawn over a photo tile: CustomerP18Detail | caption (12) |
| `legacyPrice11Half` | 11.5.sp | price: PhotoReviewCard | price (16) |
| `legacyPrice13` | 13.sp | price: OwnerPhotoStage8Screen ×3, PhotoReviewCard | price (16) |
| `legacyPrice14` | 14.sp | price: OwnerPhotoStage8Screen | price (16) |
| `legacySectionLabel12` | 12.sp | small section / group header: OwnerPhotoStage8Screen ×3 | label (14) |
| `legacySectionLabel13` | 13.sp | small section / group header: CustomerP18Detail, OwnerManualMenuScreen, OwnerPreviewV4Menu | label (14) |
| `legacySectionLabel14` | 14.sp | small section / group header: CustomerP18Detail, CustomerP18Explore, CustomerP18Home ×2, OwnerManualMenuScreen, OwnerPreviewV4Menu, OwnerRegistrationReviewV4 ×3 | label (14) |
| `legacySectionLabel15` | 15.sp | small section / group header: OwnerManualMenuScreen, PhotoReviewScreen ×2 | label (14) |
| `legacySectionTitle16` | 16.sp | section title: CustomerP18Detail, CustomerP18Home ×3, OwnerInfoHtmlV4Screen ×3, OwnerManualMenuScreen ×2, OwnerPreviewV4Menu | sectionTitle (20) |
| `legacySectionTitle18` | 18.sp | section title: CustomerP18Explore, CustomerUnifiedSearch, OwnerOnboardingScreen ×2 | sectionTitle (20) |
| `legacySheetTitle18` | 18.sp | bottom sheet / dialog title: AccountScreens | sectionTitle (20) or screenTitle (24) |
| `legacySheetTitle21` | 21.sp | bottom sheet / dialog title: OwnerBottomConfirmSheet, PhotoReviewScreen | sectionTitle (20) or screenTitle (24) |
| `legacyStatValue20` | 20.sp | statistic number: PhotoReviewScreen | sectionTitle (20) |
| `legacyStatValue22` | 22.sp | statistic number: PhotoReviewScreen | sectionTitle (20) |
| `legacyStepLabel10` | 10.sp | step indicator label: OwnerMenuPhotoStage7Screen, OwnerPhotoStage8Screen ×2 | caption (12) |
| `legacyStepLabel12` | 12.sp | step indicator label: OwnerRegistrationV4Components | caption (12) |
| `legacyStepLabel14` | 14.sp | step indicator label: OwnerPhotoStage8Screen, OwnerRegistrationV4Components | caption (12) |
| `legacyTag11` | 11.sp | tag chip text: CustomerP18Detail, CustomerP18DetailShared, CustomerP18Explore, CustomerP18Results, OwnerPreviewHtmlV4Screen ×2, OwnerV4Visual | featureTag (12) |
| `legacyTopBarTitle15` | 15.sp | top bar / modal header title: OwnerPhotoStage8Screen | sectionTitle (20) |
| `legacyTopBarTitle16` | 16.sp | top bar / modal header title: PhotoReviewScreen | sectionTitle (20) |
| `legacyTopBarTitle17` | 17.sp | top bar / modal header title: PhotoReviewScreen, WelcomeScreens | sectionTitle (20) |

## Approved-role tokens

Colours (`BottleMapColors.x` → `BottleMapPalette.x`): `canvas`, `surface`, `surfaceElevated`, `surfaceVariant`, `primary`, `onPrimary`, `primaryContainer`, `onPrimaryContainer`, `textPrimary`, `textSecondary`, `textMuted`, `outline`, `outlineVariant`, `divider`, `error`, `onError`, `errorContainer`, `onErrorContainer`, `success`, `onSuccess`, `successContainer`, `onSuccessContainer`, `scrim`.

Text sizes (`BottleMapTextSize.x` → `BottleMapTypeScale.x`): `display` 28sp, `screenTitle` 24sp, `sectionTitle` 20sp, `cardTitle` 16sp, `body` 16sp, `label` 14sp, `caption` 12sp, `price` 16sp, `pourAmount` 13sp, `unitRate` 12sp, `markerLabel` 12sp, `markerPrice` 12sp, `featureTag` 12sp.
An approved size token is used only where the text plays that role; the same number in another role gets a legacy token.

## Illustration and brand colours (static, not theme roles)

- `P18BottleIllustrationColors`: Fill colours of the four P18 bottle silhouettes in CustomerP18BottleSvg.kt, transcribed from the P18 HTML SVG. bottle1..bottle4 are P18BottleShapes[0..3]. Illustration values, not theme roles. Members: `bottle1Neck` 0xFF6F9079, `bottle1Body` 0xFF1F4A2E, `bottle1Label` 0xFFF0E6CC, `bottle1LabelStripe` 0xFFB06A35, `bottle1NeckBand` 0xFFD69458, `bottle1Cap` 0xFFD69458, `bottle2Neck` 0xFF9CC294, `bottle2Body` 0xFF4F7A2A, `bottle2Label` 0xFFF6F7F2, `bottle2LabelStripe` 0xFF2F7A3E, `bottle2Cap` 0xFF2F6A3A, `bottle3Shoulder` 0xFFD2C6B2, `bottle3Body` 0xFFB0702A, `bottle3Label` 0xFFF4EDDC, `bottle3LabelStripe` 0xFFB06A3A, `bottle3Cap` 0xFFC77A48, `bottle3CapBand` 0xFFC77A48, `bottle4Neck` 0xFFCFC4BB, `bottle4Body` 0xFF933C1C, `bottle4Label` 0xFFF6F3EE, `bottle4LabelTopStripe` 0xFF3A332E, `bottle4Cap` 0xFF3A3532.
- `MenuThumbnailIllustrationColors`: Placeholder bottle drawn in the 37x49dp menu-row thumbnail (CustomerP18DetailShared, OwnerSharedMenuRow), normal and sold-out. Illustration values, not theme roles. Members: `background` 0xFF40352C, `bottle` 0xFF658C7A, `cap` 0xFF967F58, `label` 0xFFE1D2B5, `soldOutBackground` 0xFF363636, `soldOutBottle` 0xFF888888, `soldOutCap` 0xFF999999, `soldOutLabel` 0xFFB7B7B7.
- `PublishBottleIllustrationColors`: St8Bottle in OwnerPhotoStage8Screen (small bottle on the recognised-line header). Illustration values. Members: `neck` 0xFFA86E36, `body` 0xFF986128, `label` 0xFFDFC08C, `cap` palette:primary.
- `ReviewPaperIllustrationColors`: Mock menu-paper drawings: the source crop and mock sheet in owner/review/PhotoReviewParts.kt (ReviewColor) and the paper strip of the recognised line in OwnerPhotoStage8Screen. Illustration values, not theme roles. Members: `sheetPaper` 0xFFE9DDC5, `sheetBorder` 0xFF9A8469, `sheetText` 0xFF443326, `paperA` 0xFFC7B59A, `paperB` 0xFFE5D7BF, `paperC` 0xFFAD9372, `paperLine` 0x186B5947, `focusBorder` 0xFF9D5435, `focusFill` 0x11F1E6D1, `focusText` 0xFF30251B, `stripPaper` 0xFFE7DDCB, `stripText` 0xFF2A231D, `stripDash` 0xFFA99C8A.
- `GoogleBrandColors`: Google's own brand colours for the sign-in button (must follow Google's sign-in branding). Not theme roles. Members: `blue` 0xFF4285F4.

## `Color.White` / `Color.Black` / `Color.Transparent`

- `common/OwnerBottomConfirmSheet.kt:54` `Color.Black` → `BottleMapColors.scrim` (keep `.copy(alpha = 0.65f)`)
- `customer/CustomerP18Explore.kt:487` `Color.White` → `BottleMapColors.legacyBarCardChevron`
- `customer/CustomerP18Explore.kt:504` `Color.White` → `BottleMapColors.legacyMapControlBg`
- `customer/CustomerP18Explore.kt:505` `Color.Black` → `BottleMapColors.legacyMapControlContent`
- `customer/CustomerP18Explore.kt:508` `Color.Black` → `BottleMapColors.legacyMapControlContent`
- `customer/NearbyBarsScreen.kt:528` `Color.Transparent` → keep `Color.Transparent` (no role token)
- `customer/NearbyBarsScreen.kt:529` `Color.Transparent` → keep `Color.Transparent` (no role token)
- `customer/NearbyBarsScreen.kt:530` `Color.Transparent` → keep `Color.Transparent` (no role token)
- `customer/NearbyBarsScreen.kt:531` `Color.Transparent` → keep `Color.Transparent` (no role token)
- `customer/P18ScrollTopButton.kt:33` `Color.Black` → `BottleMapColors.legacyScrollTopButtonBg`
- `owner/OwnerOperatingQuickComponents.kt:209` `Color.Transparent` → keep `Color.Transparent` (no role token)

## Per-file map

Each row is one literal occurrence. Several rows can share a line (for example `if (soldOut) A else B`).

### Bundle 1: `ui/customer/**`

12 files, 161 occurrences.

#### `ui/customer/CustomerP18BottleSvg.kt` (22)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 27 | `Color(0xFF6F9079)` | `…0.5 V22.5 C10.5 18.5 17.4 18 17.4 15 Z",fill=Color(0xFF6F9079)),` | `P18BottleIllustrationColors.bottle1Neck` |
| 28 | `Color(0xFF1F4A2E)` | `…5 26.6 61.5 H13.4 Q11.4 61.5 11.4 59 Z",fill=Color(0xFF1F4A2E)),` | `P18BottleIllustrationColors.bottle1Body` |
| 29 | `Color(0xFFF0E6CC)` | `…ape(d="M11.9 42 H28.1 L27.8 56 H12.2 Z",fill=Color(0xFFF0E6CC)),` | `P18BottleIllustrationColors.bottle1Label` |
| 30 | `Color(0xFFB06A35)` | `…d="M11.9 43 H28.1 L28.08 43.8 H11.92 Z",fill=Color(0xFFB06A35)),` | `P18BottleIllustrationColors.bottle1LabelStripe` |
| 31 | `Color(0xFFD69458)` | `…ape(x=17.4f,y=12.4f,w=5.2f,h=1.5f,rx=0f,fill=Color(0xFFD69458)),` | `P18BottleIllustrationColors.bottle1NeckBand` |
| 32 | `Color(0xFFD69458)` | `… 3.1 V10.2 H16.7 V3.1 Q16.7 2 17.8 2 Z",fill=Color(0xFFD69458)),` | `P18BottleIllustrationColors.bottle1Cap` |
| 35 | `Color(0xFF9CC294)` | `…5 V25.5 C10.5 20.5 17.7 20 17.7 16.5 Z",fill=Color(0xFF9CC294)),` | `P18BottleIllustrationColors.bottle2Neck` |
| 36 | `Color(0xFF4F7A2A)` | `…27.5 61.5 H12.5 Q10.5 61.5 10.5 59.5 Z",fill=Color(0xFF4F7A2A)),` | `P18BottleIllustrationColors.bottle2Body` |
| 37 | `Color(0xFFF6F7F2)` | `…ape(x=11.1f,y=31f,w=17.8f,h=23f,rx=0.6f,fill=Color(0xFFF6F7F2)),` | `P18BottleIllustrationColors.bottle2Label` |
| 38 | `Color(0xFF2F7A3E)` | `…hape(x=11.1f,y=50.6f,w=17.8f,h=1f,rx=0f,fill=Color(0xFF2F7A3E)),` | `P18BottleIllustrationColors.bottle2LabelStripe` |
| 39 | `Color(0xFF2F6A3A)` | `…3.6 V9.4 H16.9 V3.6 Q16.9 2.5 18 2.5 Z",fill=Color(0xFF2F6A3A)),` | `P18BottleIllustrationColors.bottle2Cap` |
| 42 | `Color(0xFFD2C6B2)` | `…H6 C8.83 19.38 16.71 18.73 17.2 16.6 Z",fill=Color(0xFFD2C6B2)),` | `P18BottleIllustrationColors.bottle3Shoulder` |
| 43 | `Color(0xFFB0702A)` | `…5 41 5 29.5 C5 27.71 5.38 26.24 6 25 Z",fill=Color(0xFFB0702A)),` | `P18BottleIllustrationColors.bottle3Body` |
| 44 | `Color(0xFFF4EDDC)` | `…tleShape(x=8.5f,y=34f,w=23f,h=18f,rx=1f,fill=Color(0xFFF4EDDC)),` | `P18BottleIllustrationColors.bottle3Label` |
| 45 | `Color(0xFFB06A3A)` | `…leShape(x=8.5f,y=49f,w=23f,h=0.9f,rx=0f,fill=Color(0xFFB06A3A)),` | `P18BottleIllustrationColors.bottle3LabelStripe` |
| 46 | `Color(0xFFC77A48)` | `…5 10.8 15 10.2 V5.8 Q15 4.6 16.2 4.6 Z",fill=Color(0xFFC77A48)),` | `P18BottleIllustrationColors.bottle3Cap` |
| 47 | `Color(0xFFC77A48)` | `…ape(x=16.6f,y=10.8f,w=6.8f,h=1.6f,rx=0f,fill=Color(0xFFC77A48)),` | `P18BottleIllustrationColors.bottle3CapBand` |
| 50 | `Color(0xFFCFC4BB)` | `…4 20.3 L15.5 17.6 Q17.5 16 17.5 14.5 Z",fill=Color(0xFFCFC4BB)),` | `P18BottleIllustrationColors.bottle4Neck` |
| 51 | `Color(0xFF933C1C)` | `…11 61.5 11 59 V23.5 Q11 21.9 11.7 21 Z",fill=Color(0xFF933C1C)),` | `P18BottleIllustrationColors.bottle4Body` |
| 52 | `Color(0xFFF6F3EE)` | `…ape(x=11.8f,y=29f,w=16.4f,h=26f,rx=0.6f,fill=Color(0xFFF6F3EE)),` | `P18BottleIllustrationColors.bottle4Label` |
| 53 | `Color(0xFF3A332E)` | `…hape(x=11.8f,y=29f,w=16.4f,h=1.1f,rx=0f,fill=Color(0xFF3A332E)),` | `P18BottleIllustrationColors.bottle4LabelTopStripe` |
| 54 | `Color(0xFF3A3532)` | `…24 4.2 V10.2 H16 V4.2 Q16 3.2 17 3.2 Z",fill=Color(0xFF3A3532)),` | `P18BottleIllustrationColors.bottle4Cap` |

#### `ui/customer/CustomerP18Chrome.kt` (10)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 126 | `16.sp` | `Text(text,color=P18Text,fontSize=16.sp,lineHeight=24.sp,` | `BottleMapTextSize.body` |
| 141 | `16.sp` | `Text(text,color=P18Text,fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.body` |
| 166 | `13.sp` | `Text(mode,color=P18Text,fontSize=13.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacyButton13` |
| 175 | `14.sp` | `Text(label,color=P18Text,fontSize=14.sp,fontWeight=FontWeight.Medium)` | `BottleMapTextSize.label` |
| 211 | `14.sp` | `Text(productName,color=P18Muted,fontSize=14.sp,` | `BottleMapTextSize.legacyBody14` |
| 234 | `22.sp` | `fontSize=22.sp,lineHeight=30.sp,textAlign=TextAli…` | `BottleMapTextSize.legacyHeroTitle22` |
| 235 | `15.sp` | `Text(description,color=P18Muted,fontSize=15.sp,lineHeight=23.sp,` | `BottleMapTextSize.legacyBody15` |
| 249 | `16.sp` | `Text(button,fontSize=16.sp,lineHeight=23.sp,` | `BottleMapTextSize.legacyButton16` |
| 268 | `14.sp` | `Modifier.weight(1f),color=P18Text,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 274 | `14.sp` | `color=BottleMapPalette.onPrimary,fontSize=14.sp,` | `BottleMapTextSize.label` |

#### `ui/customer/CustomerP18Components.kt` (4)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 81 | `14.sp` | `Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,` | `BottleMapTextSize.label` |
| 95 | `14.sp` | `…xt(description, color = P18Muted, fontSize = 14.sp, lineHeight = 21.sp,` | `BottleMapTextSize.legacyBody14` |
| 132 | `16.sp` | `…uery.isEmpty()) Text(placeholder, fontSize = 16.sp, color = BottleMapPalette.textMute…` | `BottleMapTextSize.body` |
| 135 | `16.sp` | `…tyle = TextStyle(color = P18Text, fontSize = 16.sp),` | `BottleMapTextSize.body` |

#### `ui/customer/CustomerP18Detail.kt` (20)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 329 | `22.sp` | `Text(bar.name,fontSize=22.sp,lineHeight=30.sp,` | `BottleMapTextSize.legacyHeroTitle22` |
| 355 | `11.sp` | `color=P18Text,fontSize=11.sp)` | `BottleMapTextSize.legacyPhotoOverlay11` |
| 366 | `12.sp` | `Text(bar.description,color=P18Muted,fontSize=12.sp,lineHeight=19.sp)` | `BottleMapTextSize.caption` |
| 375 | `11.sp` | `Text(tag,color=P18Text,fontSize=11.sp)` | `BottleMapTextSize.legacyTag11` |
| 385 | `12.sp` | `fontSize=12.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.caption` |
| 386 | `11.sp` | `open.next?.let {Text(it,fontSize=11.sp,color=P18Muted)}` | `BottleMapTextSize.legacyMeta11` |
| 411 | `12.sp` | `…n.note?.let {Text(it,color=P18Muted,fontSize=12.sp)}` | `BottleMapTextSize.caption` |
| 421 | `11.sp` | `Text(label,color=P18Muted,fontSize=11.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyFieldLabel11` |
| 426 | `11.sp` | `},color=P18Text,fontSize=11.sp)` | `BottleMapTextSize.legacyBody11` |
| 441 | `12.sp` | `Text(bar.address,color=P18Text,fontSize=12.sp,` | `BottleMapTextSize.caption` |
| 459 | `12.sp` | `color=P18Text,fontSize=12.sp,modifier=Modifier.weight(1f))` | `BottleMapTextSize.caption` |
| 472 | `16.sp` | `Text("메뉴",color=P18Text,fontSize=16.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacySectionTitle16` |
| 474 | `11.sp` | `?: "최근 갱신 기록 없음",color=P18Muted,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 491 | `12.sp` | `…메뉴를 검색하고 있어요.", color = P18Muted, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 495 | `12.sp` | `…validationText, color = P18Muted, fontSize = 12.sp,` | `BottleMapTextSize.caption` |
| 505 | `12.sp` | `color = P18Muted, fontSize = 12.sp, textAlign = TextAlign.Center,` | `BottleMapTextSize.caption` |
| 513 | `13.sp` | `Text("다시 시도", fontSize = 13.sp)` | `BottleMapTextSize.legacyButton13` |
| 533 | `12.sp` | `color = P18Muted, fontSize = 12.sp, textAlign = TextAlign.Center,` | `BottleMapTextSize.caption` |
| 561 | `14.sp` | `Text(title,color=P18Text,fontSize=14.sp,fontWeight=FontWeight.Bold,` | `BottleMapTextSize.legacySectionLabel14` |
| 573 | `13.sp` | `fontSize=13.sp,fontWeight=FontWeight.Bold,color=P…` | `BottleMapTextSize.legacySectionLabel13` |

#### `ui/customer/CustomerP18DetailShared.kt` (25)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 106 | `11.sp` | `Text(label,fontSize=11.sp,color=P18Text,maxLines=1)` | `BottleMapTextSize.legacyTag11` |
| 117 | `11.sp` | `Text("복사",fontSize=11.sp,color=if(enabled)P18Gold else P18M…` | `BottleMapTextSize.legacyButton11` |
| 141 | `12.sp` | `…xt("매장 위치 정보가 없습니다.",color=P18Muted,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 172 | `Color(0xFFB1B1B1)` | `val primary=if(item.soldOut) Color(0xFFB1B1B1) else P18Text` | `BottleMapColors.legacySoldOutTextPrimary` |
| 173 | `Color(0xFF929292)` | `val secondary=if(item.soldOut) Color(0xFF929292) else P18Muted` | `BottleMapColors.legacySoldOutTextSecondary` |
| 181 | `10.sp` | `style=TextStyle(fontSize=10.sp),maxLines=1).size.width` | `BottleMapTextSize.legacyMenuRowOption10` |
| 189 | `10.sp` | `style=TextStyle(fontSize=10.sp),maxLines=1,` | `BottleMapTextSize.legacyMenuRowOption10` |
| 218 | `Color(0xFF363636)` | `.background(if(item.soldOut) Color(0xFF363636) else Color(0xFF40352C),RoundedCorn…` | `MenuThumbnailIllustrationColors.soldOutBackground` |
| 218 | `Color(0xFF40352C)` | `…ound(if(item.soldOut) Color(0xFF363636) else Color(0xFF40352C),RoundedCornerShape(6.dp))` | `MenuThumbnailIllustrationColors.background` |
| 219 | `Color(0xFF686868)` | `.border(1.dp,if(item.soldOut) Color(0xFF686868) else P18Line,RoundedCornerShape(6.…` | `BottleMapColors.legacySoldOutThumbnailBorder` |
| 223 | `Color(0xFF999999)` | `drawRect(if(item.soldOut) Color(0xFF999999) else Color(0xFF967F58),Offset(10*u…` | `MenuThumbnailIllustrationColors.soldOutCap` |
| 223 | `Color(0xFF967F58)` | `…Rect(if(item.soldOut) Color(0xFF999999) else Color(0xFF967F58),Offset(10*u,0f),` | `MenuThumbnailIllustrationColors.cap` |
| 225 | `Color(0xFF888888)` | `drawRoundRect(if(item.soldOut) Color(0xFF888888) else Color(0xFF658C7A),Offset(4*u,…` | `MenuThumbnailIllustrationColors.soldOutBottle` |
| 225 | `Color(0xFF658C7A)` | `…Rect(if(item.soldOut) Color(0xFF888888) else Color(0xFF658C7A),Offset(4*u,7*u),` | `MenuThumbnailIllustrationColors.bottle` |
| 227 | `Color(0xFFB7B7B7)` | `drawRect(if(item.soldOut) Color(0xFFB7B7B7) else Color(0xFFE1D2B5),Offset(6*u,…` | `MenuThumbnailIllustrationColors.soldOutLabel` |
| 227 | `Color(0xFFE1D2B5)` | `…Rect(if(item.soldOut) Color(0xFFB7B7B7) else Color(0xFFE1D2B5),Offset(6*u,18*u),` | `MenuThumbnailIllustrationColors.label` |
| 236 | `12.sp` | `color=primary,fontSize=12.sp,fontWeight=FontWeight.Bold,` | `BottleMapTextSize.legacyCardTitle12` |
| 243 | `10.5.sp` | `Text("찾은 메뉴",fontSize=10.5.sp,` | `BottleMapTextSize.legacyBadge10Half` |
| 259 | `Color(0xFF4B3826)` | `if(active) Box(Modifier.background(Color(0xFF4B3826),` | `BottleMapColors.legacyDiscountBadgeBg` |
| 261 | `Color(0xFF9C7A52)` | `.border(1.dp,Color(0xFF9C7A52),RoundedCornerShape(3.dp))` | `BottleMapColors.legacyDiscountBadgeBorder` |
| 263 | `Color(0xFFF7DFBF)` | `Text("할인",color=Color(0xFFF7DFBF),` | `BottleMapColors.onPrimaryContainer` |
| 264 | `8.sp` | `fontSize=8.sp,lineHeight=8.sp,maxLines=1)` | `BottleMapTextSize.legacyBadge8` |
| 268 | `10.sp` | `…fier.width(pourWidth),color=primary,fontSize=10.sp,lineHeight=11.sp,` | `BottleMapTextSize.legacyMenuRowOption10` |
| 273 | `10.sp` | `…Modifier.weight(1f),color=secondary,fontSize=10.sp,lineHeight=11.sp,` | `BottleMapTextSize.legacyMenuRowOption10` |
| 278 | `10.sp` | `Text("가격 없음",color=secondary,fontSize=10.sp)` | `BottleMapTextSize.legacyMenuRowOption10` |

#### `ui/customer/CustomerP18Explore.kt` (22)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 322 | `20.sp` | `fontSize=20.sp,lineHeight=28.sp,fontWeight=FontWe…` | `BottleMapTextSize.sectionTitle` |
| 326 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp,color=P18Muted)` | `BottleMapTextSize.legacyBody14` |
| 338 | `14.sp` | `Text("위치 없이 둘러보기",color=P18Muted,fontSize=14.sp,` | `BottleMapTextSize.label` |
| 390 | `18.sp` | `Text("이 지도 영역의 매장 ${ordered.size}곳",fontSize=18.sp,` | `BottleMapTextSize.legacySectionTitle18` |
| 431 | `14.sp` | `…xt("지도를 확대하면 매장이 보여요",color=P18Text,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 474 | `14.sp` | `Text(bar.name,color=P18Text,fontSize=14.sp,` | `BottleMapTextSize.legacyCardTitle14` |
| 487 | `Color.White` | `P18DetailCategoryChevron(open=false,color=Color.White,` | `BottleMapColors.legacyBarCardChevron` |
| 504 | `Color.White` | `.background(androidx.compose.ui.graphics.Color.White,CircleShape)` | `BottleMapColors.legacyMapControlBg` (replace the fully qualified `androidx.compose.ui.graphics.Color.White`) |
| 505 | `Color.Black` | `.border(1.5.dp,Color.Black,CircleShape)` | `BottleMapColors.legacyMapControlContent` |
| 508 | `Color.Black` | `…d.LOCATION,"내 위치로",Modifier.size(21.dp),tint=Color.Black)` | `BottleMapColors.legacyMapControlContent` |
| 520 | `14.sp` | `…ifier.padding(20.dp),color=P18Muted,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 535 | `14.sp` | `color=P18Muted,fontSize=14.sp)}` | `BottleMapTextSize.legacySectionLabel14` |
| 555 | `16.sp` | `Text(place.name,color=P18Text,fontSize=16.sp,` | `BottleMapTextSize.cardTitle` |
| 557 | `13.sp` | `Text(place.address,color=P18Muted,fontSize=13.sp,` | `BottleMapTextSize.legacyMeta13` |
| 589 | `15.sp` | `fontSize=15.sp,maxLines=1,overflow=TextOverflow.E…` | `BottleMapTextSize.legacyHint15` |
| 608 | `16.sp` | `Text(bar.name,color=P18Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold,` | `BottleMapTextSize.cardTitle` |
| 612 | `12.sp` | `fontSize=12.sp,color=P18Muted)}` | `BottleMapTextSize.caption` |
| 638 | `16.sp` | `Text(title,color=P18Text,fontSize=16.sp,` | `BottleMapTextSize.cardTitle` |
| 640 | `14.sp` | `Text(description,color=P18Muted,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 653 | `11.sp` | `Text(tag,color=P18Text,fontSize=11.sp,maxLines=1,` | `BottleMapTextSize.legacyTag11` |
| 667 | `14.sp` | `Text("장소를 찾지 못했어요.",fontSize=14.sp,color=P18Text,` | `BottleMapTextSize.legacyBody14` |
| 671 | `12.sp` | `color=P18Muted,fontSize=12.sp,lineHeight=18.sp,` | `BottleMapTextSize.caption` |

#### `ui/customer/CustomerP18Home.kt` (15)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 199 | `18.sp` | `fontSize = 18.sp, fontWeight = FontWeight.Bold, col…` | `BottleMapTextSize.legacyBrandWordmark18` |
| 213 | `24.sp` | `fontSize=24.sp,lineHeight=32.sp,color=P18Text)` | `BottleMapTextSize.screenTitle` |
| 223 | `14.sp` | `Text("최근 검색",fontSize=14.sp,color=P18Muted)` | `BottleMapTextSize.legacySectionLabel14` |
| 225 | `13.sp` | `Text("모두 지우기",fontSize=13.sp,color=P18Muted)` | `BottleMapTextSize.legacyButton13` |
| 229 | `14.sp` | `Text("이렇게 찾아보세요",fontSize=14.sp,color=P18Muted)` | `BottleMapTextSize.legacySectionLabel14` |
| 243 | `14.sp` | `Text(term,color=P18Text,fontSize=14.sp,fontWeight=FontWeight.Medium,` | `BottleMapTextSize.label` |
| 253 | `16.sp` | `Modifier.padding(horizontal=20.dp),fontSize=16.sp,` | `BottleMapTextSize.legacySectionTitle16` |
| 269 | `14.sp` | `…t(product.displayName,color=P18Text,fontSize=14.sp,` | `BottleMapTextSize.legacyCardTitle14` |
| 273 | `12.sp` | `fontSize=12.sp,lineHeight=18.sp,` | `BottleMapTextSize.caption` |
| 283 | `16.sp` | `Text("요즘 많이 찾는 위스키",color=P18Muted,fontSize=16.sp)` | `BottleMapTextSize.legacySectionTitle16` |
| 291 | `16.sp` | `color=P18Muted,fontSize=16.sp)` | `BottleMapTextSize.legacySectionTitle16` |
| 295 | `13.sp` | `color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 309 | `16.sp` | `Text("지도로 보기",color=P18Text,fontSize=16.sp,` | `BottleMapTextSize.cardTitle` |
| 312 | `13.sp` | `fontSize=13.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyMeta13` |
| 314 | `22.sp` | `Text("›",fontSize=22.sp,color=P18Muted)` | `BottleMapTextSize.legacyGlyph22` |

#### `ui/customer/CustomerP18Results.kt` (26)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 298 | `Color(0xFFB1B1B1)` | `…if(row.soldOut) androidx.compose.ui.graphics.Color(0xFFB1B1B1) else P18Text,fontSize=16.sp,lineHe…` | `BottleMapColors.legacySoldOutTextPrimary` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFFB1B1B1)`) |
| 298 | `16.sp` | `…hics.Color(0xFFB1B1B1) else P18Text,fontSize=16.sp,lineHeight=23.sp,` | `BottleMapTextSize.cardTitle` |
| 304 | `12.sp` | `…(row.distanceMeters),color=P18Muted,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 311 | `Color(0xFFB1B1B1)` | `…if(row.soldOut) androidx.compose.ui.graphics.Color(0xFFB1B1B1) else P18Text,` | `BottleMapColors.legacySoldOutTextPrimary` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFFB1B1B1)`) |
| 312 | `16.sp` | `fontWeight=FontWeight.SemiBold,fontSize=16.sp)` | `BottleMapTextSize.price` |
| 314 | `13.sp` | `color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.pourAmount` |
| 315 | `13.sp` | `…e Text("가격·용량 정보 없음",color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 318 | `12.sp` | `color=P18Muted,fontSize=12.sp,lineHeight=18.sp)` | `BottleMapTextSize.caption` |
| 341 | `20.sp` | `Text("정렬",color=P18Text,fontSize=20.sp,fontWeight=FontWeight.SemiBold,` | `BottleMapTextSize.sectionTitle` |
| 347 | `16.sp` | `…=if(sort==item)P18Gold else P18Text,fontSize=16.sp)` | `BottleMapTextSize.body` |
| 571 | `24.sp` | `fontSize=24.sp,lineHeight=32.sp,color=P18Text)` | `BottleMapTextSize.screenTitle` |
| 587 | `16.sp` | `…uct.displayName,Modifier.weight(1f),fontSize=16.sp,` | `BottleMapTextSize.cardTitle` |
| 591 | `13.sp` | `color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 592 | `20.sp` | `Text("›",color=P18Muted,fontSize=20.sp)` | `BottleMapTextSize.legacyGlyph20` |
| 644 | `14.sp` | `fontWeight=FontWeight.SemiBold,fontSize=14.sp)` | `BottleMapTextSize.legacyCardTitle14` |
| 646 | `24.sp` | `…erialTheme.typography.headlineSmall,fontSize=24.sp)` | `BottleMapTextSize.screenTitle` |
| 731 | `15.sp` | `fontSize=15.sp,maxLines=1,overflow=TextOverflow.E…` | `BottleMapTextSize.legacyCardTitle15` |
| 732 | `13.sp` | `…ext("${items.size}곳",color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 752 | `16.sp` | `color=P18Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold,` | `BottleMapTextSize.cardTitle` |
| 757 | `12.sp` | `color=P18Muted,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 765 | `11.sp` | `Text(tag,color=P18Text,fontSize=11.sp)` | `BottleMapTextSize.legacyTag11` |
| 774 | `16.sp` | `color=P18Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.price` |
| 776 | `13.sp` | `color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.pourAmount` |
| 779 | `12.sp` | `color=P18Muted,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 821 | `14.sp` | `…y.isEmpty()) Text("위스키 이름을 입력해 보세요",fontSize=14.sp,color=P18Muted)` | `BottleMapTextSize.legacyHint14` |
| 823 | `14.sp` | `…raphy.bodyMedium.copy(color=P18Text,fontSize=14.sp),` | `BottleMapTextSize.legacyInput14` |

#### `ui/customer/CustomerUnifiedSearch.kt` (8)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 29 | `18.sp` | `Text(title,color=P18Text,fontSize=18.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacySectionTitle18` |
| 30 | `14.sp` | `Text(count.toString(),color=P18Gold,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 43 | `16.sp` | `Text(bar.name,color=P18Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.cardTitle` |
| 44 | `13.sp` | `Text(bar.address,color=P18Muted,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 46 | `20.sp` | `Text("›",color=P18Muted,fontSize=20.sp)` | `BottleMapTextSize.legacyGlyph20` |
| 55 | `Color(0xFF737373)` | `Box(Modifier.border(1.dp,Color(0xFF737373),RoundedCornerShape(4.dp))` | `BottleMapColors.legacySoldOutStatusBorder` |
| 57 | `Color(0xFFB1B1B1)` | `Text("품절",color=Color(0xFFB1B1B1),fontSize=9.sp,lineHeight=12.sp)` | `BottleMapColors.legacySoldOutTextPrimary` |
| 57 | `9.sp` | `Text("품절",color=Color(0xFFB1B1B1),fontSize=9.sp,lineHeight=12.sp)` | `BottleMapTextSize.legacyBadge9` |

#### `ui/customer/NearbyBarsScreen.kt` (4)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 528 | `Color.Transparent` | `focusedIndicatorColor = Color.Transparent,` | keep `Color.Transparent` (no role token) |
| 529 | `Color.Transparent` | `unfocusedIndicatorColor = Color.Transparent,` | keep `Color.Transparent` (no role token) |
| 530 | `Color.Transparent` | `disabledIndicatorColor = Color.Transparent,` | keep `Color.Transparent` (no role token) |
| 531 | `Color.Transparent` | `errorIndicatorColor = Color.Transparent,` | keep `Color.Transparent` (no role token) |

#### `ui/customer/NearbyKakaoMap.kt` (4)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 606 | `10f` | `textSize = 10f*d` | `BottleMapTextSize.legacyMapMarkerLabel10.value` (keep `*d`) |
| 610 | `10f` | `textSize = 10f*d` | `BottleMapTextSize.legacyMapMarkerLabel10.value` (keep `*d`) |
| 667 | `10f` | `textSize=10f*d` | `BottleMapTextSize.legacyMapMarkerLabel10.value` (keep `*d`) |
| 724 | `10f` | `textSize=10f*d` | `BottleMapTextSize.legacyMapMarkerLabel10.value` (keep `*d`) |

#### `ui/customer/P18ScrollTopButton.kt` (1)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 33 | `Color.Black` | `.background(Color.Black,CircleShape)` | `BottleMapColors.legacyScrollTopButtonBg` |

### Bundle 2: `ui/owner/**` (excluding `ui/owner/review/**`)

18 files, 413 occurrences.

#### `ui/owner/OwnerInfoHtmlV4Screen.kt` (14)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 200 | `24.sp` | `Text("매장 정보 관리", fontSize = 24.sp, color = V4Color.text,` | `BottleMapTextSize.screenTitle` |
| 215 | `16.sp` | `Text("매장 사진", fontSize = 16.sp, color = V4Color.text,` | `BottleMapTextSize.legacySectionTitle16` |
| 217 | `12.sp` | `…("편집 ›", color = V4Color.primary, fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |
| 247 | `13.sp` | `Text("공개",color=V4Color.sub,fontSize=13.sp)` | `BottleMapTextSize.legacyFieldLabel13` |
| 259 | `12.sp` | `color = V4Color.text, fontSize = 12.sp)` | `BottleMapTextSize.legacyButton12` |
| 265 | `12.sp` | `…t("위치 미리보기", color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 272 | `16.sp` | `Text("정규 영업시간", fontSize = 16.sp, color = V4Color.text,` | `BottleMapTextSize.legacySectionTitle16` |
| 277 | `12.sp` | `…평일에 복사", color = V4Color.primary, fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |
| 291 | `13.sp` | `Text(dayName, fontSize = 13.sp, color = V4Color.text,` | `BottleMapTextSize.legacyFieldLabel13` |
| 333 | `11.sp` | `fontSize = 11.sp, color = V4Color.sub)` | `BottleMapTextSize.legacyMeta11` |
| 352 | `16.sp` | `…xt("매장 태그", color = V4Color.text, fontSize = 16.sp,` | `BottleMapTextSize.legacySectionTitle16` |
| 360 | `11.sp` | `color = V4Color.sub, fontSize = 11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 419 | `14.sp` | `) { Text("저장하기", fontSize = 14.sp, fontWeight = FontWeight.Bold) }` | `BottleMapTextSize.label` |
| 438 | `13.sp` | `Text("–", color = V4Color.text, fontSize = 13.sp)` | `BottleMapTextSize.legacyGlyph13` |

#### `ui/owner/OwnerManagementHomeScreen.kt` (4)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 78 | `16.sp` | `private val ownerHomeCardTitleSize = 16.sp` | `BottleMapTextSize.cardTitle` |
| 269 | `29.sp` | `Text("×", fontSize = 29.sp,` | `BottleMapTextSize.legacyGlyph29` |
| 291 | `13.sp` | `fontSize = 13.sp, fontWeight = FontWeight.Bold,` | `BottleMapTextSize.legacyBody13` |
| 449 | `24.sp` | `Text("영업 상태 변경", fontSize = 24.sp,` | `BottleMapTextSize.screenTitle` |

#### `ui/owner/OwnerManualMenuScreen.kt` (55)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 649 | `24.sp` | `fontFamily=FontFamily.Serif,fontSize=24.sp)` | `BottleMapTextSize.screenTitle` |
| 651 | `16.sp` | `fontWeight=FontWeight.Bold,fontSize=16.sp)` | `BottleMapTextSize.legacySectionTitle16` |
| 668 | `13.sp` | `fontWeight=FontWeight.Bold,fontSize=13.sp,` | `BottleMapTextSize.legacyCardTitle13` |
| 672 | `Color(0xFF693630)` | `.background(Color(0xFF693630),RoundedCornerShape(7.dp))` | `BottleMapColors.legacyDangerButtonBg` |
| 673 | `Color(0xFF7B453E)` | `.border(1.dp,Color(0xFF7B453E),RoundedCornerShape(7.dp))` | `BottleMapColors.legacyDangerButtonBorder` |
| 676 | `Color(0xFFFFE8E5)` | `Text("취소하기",color=Color(0xFFFFE8E5),fontSize=11.sp,` | `BottleMapColors.legacyDangerButtonText` |
| 676 | `11.sp` | `Text("취소하기",color=Color(0xFFFFE8E5),fontSize=11.sp,` | `BottleMapTextSize.legacyButton11` |
| 680 | `20.sp` | `Text("›",color=V4Color.sub,fontSize=20.sp)` | `BottleMapTextSize.legacyGlyph20` |
| 685 | `16.sp` | `fontSize = 16.sp)` | `BottleMapTextSize.legacySectionTitle16` |
| 690 | `12.sp` | `…u-add"), color = V4Color.primary, fontSize = 12.sp)` | `BottleMapTextSize.legacyButton12` |
| 692 | `Color(0xFFFFB4AB)` | `error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }` | `BottleMapColors.error` |
| 692 | `12.sp` | `…xt(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }` | `BottleMapTextSize.caption` |
| 709 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 711 | `11.sp` | `color=V4Color.primary,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 718 | `11.sp` | `fontSize = 11.sp,` | `BottleMapTextSize.legacyMeta11` |
| 747 | `14.sp` | `fontSize = 14.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.legacySectionLabel14` |
| 757 | `13.sp` | `color = V4Color.primary, fontSize = 13.sp,` | `BottleMapTextSize.legacySectionLabel13` |
| 790 | `Color(0xFF693630)` | `.background(Color(0xFF693630),RoundedCornerShape(7.dp))` | `BottleMapColors.legacyDangerButtonBg` |
| 791 | `Color(0xFF7B453E)` | `.border(1.dp, Color(0xFF7B453E), RoundedCornerShape(7.dp))` | `BottleMapColors.legacyDangerButtonBorder` |
| 800 | `Color(0xFFFFE8E5)` | `tint = Color(0xFFFFE8E5))` | `BottleMapColors.legacyDangerButtonText` |
| 801 | `Color(0xFFFFE8E5)` | `Text("전체 메뉴 초기화", color = Color(0xFFFFE8E5),` | `BottleMapColors.legacyDangerButtonText` |
| 802 | `12.sp` | `fontSize = 12.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacyButton12` |
| 812 | `24.sp` | `fontSize = 24.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.screenTitle` |
| 840 | `13.sp` | `color=V4Color.sub, fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 866 | `13.sp` | `Text("종류", color = V4Color.text, fontSize = 13.sp)` | `BottleMapTextSize.legacyFieldLabel13` |
| 875 | `14.sp` | `fontSize = 14.sp)` | `BottleMapTextSize.legacyInput14` |
| 876 | `16.sp` | `…ext("⌄", color = V4Color.primary, fontSize = 16.sp)` | `BottleMapTextSize.legacyGlyph16` |
| 892 | `13.sp` | `color = V4Color.text, fontSize = 13.sp)` | `BottleMapTextSize.legacyInput13` |
| 905 | `15.sp` | `…t("용량별 가격", color = V4Color.text, fontSize = 15.sp,` | `BottleMapTextSize.legacySectionLabel15` |
| 908 | `11.sp` | `fontSize = 11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 924 | `11.sp` | `color = V4Color.sub, fontSize = 11.sp)` | `BottleMapTextSize.legacyFieldLabel11` |
| 927 | `Color(0xFFF7DFBF)` | `color = Color(0xFFF7DFBF),` | `BottleMapColors.onPrimaryContainer` |
| 928 | `10.sp` | `fontSize = 10.sp, lineHeight = 10.sp,` | `BottleMapTextSize.legacyBadge10` |
| 930 | `Color(0xFF4B3826)` | `.background(Color(0xFF4B3826),` | `BottleMapColors.legacyDiscountBadgeBg` |
| 932 | `Color(0xFF9C7A52)` | `.border(1.dp, Color(0xFF9C7A52),` | `BottleMapColors.legacyDiscountBadgeBorder` |
| 940 | `11.sp` | `}, color = V4Color.primary, fontSize = 11.sp)` | `BottleMapTextSize.legacyButton11` |
| 951 | `13.sp` | `fontSize = 13.sp, fontWeight = FontWeight.SemiBold)` | `BottleMapTextSize.legacyFieldLabel13` |
| 957 | `14.sp` | `…t("Bottle", color = V4Color.text, fontSize = 14.sp)` | `BottleMapTextSize.legacyInput14` |
| 987 | `12.sp` | `… 용량 옵션 추가", color = V4Color.text, fontSize = 12.sp)` | `BottleMapTextSize.legacyButton12` |
| 990 | `11.sp` | `color = V4Color.sub, fontSize = 11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 993 | `Color(0xFFFFB4AB)` | `error?.let { Text(it, color = Color(0xFFFFB4AB)) }` | `BottleMapColors.error` |
| 999 | `24.sp` | `fontSize = 24.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.screenTitle` |
| 1001 | `12.sp` | `fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 1003 | `13.sp` | `…xt("적용 용량", color = V4Color.text, fontSize = 13.sp,` | `BottleMapTextSize.legacyFieldLabel13` |
| 1017 | `14.sp` | `color = V4Color.text, fontSize = 14.sp)` | `BottleMapTextSize.legacyInput14` |
| 1043 | `13.sp` | `color = V4Color.text, fontSize = 13.sp)` | `BottleMapTextSize.legacyInput13` |
| 1100 | `Color(0xFFFFB4AB)` | `error?.let { Text(it, color = Color(0xFFFFB4AB)) }` | `BottleMapColors.error` |
| 1135 | `11.sp` | `Text(label, color = V4Color.text, fontSize = 11.sp,` | `BottleMapTextSize.legacyButton11` |
| 1143 | `Color(0xFF693630)` | `.background(if (danger) Color(0xFF693630) else V4Color.elevated,` | `BottleMapColors.legacyDangerButtonBg` |
| 1145 | `Color(0xFF7B453E)` | `.border(1.dp, if (danger) Color(0xFF7B453E) else V4Color.line,` | `BottleMapColors.legacyDangerButtonBorder` |
| 1149 | `Color(0xFFFFE8E5)` | `Text(label, color = if (danger) Color(0xFFFFE8E5) else V4Color.text,` | `BottleMapColors.legacyDangerButtonText` |
| 1150 | `11.sp` | `fontSize = 11.sp, fontWeight = FontWeight.SemiBold)` | `BottleMapTextSize.legacyButton11` |
| 1157 | `13.sp` | `Text(label, color = V4Color.text, fontSize = 13.sp,` | `BottleMapTextSize.legacyFieldLabel13` |
| 1172 | `13.sp` | `fontSize = 13.sp)` | `BottleMapTextSize.legacyInput13` |
| 1200 | `13.sp` | `fontSize = 13.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.legacyButton13` |

#### `ui/owner/OwnerMenuPhotoStage7Screen.kt` (43)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 132 | `Color(0xFFFFB4AB)` | `.background(if (failed && i == step) Color(0xFFFFB4AB) else if (i <= step) V4Color.primar…` | `BottleMapColors.error` |
| 133 | `Color(0xFFFFB4AB)` | `Text(label, color = if (failed && i == step) Color(0xFFFFB4AB) else if (i <= step) V4Color.primar…` | `BottleMapColors.error` |
| 134 | `10.sp` | `fontSize = 10.sp, maxLines = 1)` | `BottleMapTextSize.legacyStepLabel10` |
| 151 | `Color(0xFF65513C)` | `disabledContainerColor = Color(0xFF65513C),` | `BottleMapColors.legacyDisabledButtonBg` |
| 154 | `15.sp` | `…el, fontWeight = FontWeight.Bold, fontSize = 15.sp)` | `BottleMapTextSize.legacyButton15` |
| 163 | `12.sp` | `Text(label, fontSize = 12.sp)` | `BottleMapTextSize.legacyButton12` |
| 187 | `Color(0xFF211A14)` | `val c = Color(0xFF211A14)` | `BottleMapColors.onPrimary` |
| 291 | `Color(0xFFC7BBB0)` | `drawPath(rim, Color(0xFFC7BBB0), style = Stroke(` | `BottleMapColors.textSecondary` |
| 319 | `14.sp` | `Text("카메라",color=V4Color.primary,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 329 | `14.sp` | `Text("갤러리",color=V4Color.primary,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 562 | `12.sp` | `…dingMessage, color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 567 | `24.sp` | `fontSize = 24.sp, fontWeight = FontWeight.Bold,` | `BottleMapTextSize.screenTitle` |
| 569 | `12.sp` | `Text("사진을 최대 15장까지 올릴 수 있어요.", fontSize = 12.sp, color = V4Color.sub)` | `BottleMapTextSize.caption` |
| 572 | `12.sp` | `color = V4Color.primary, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 579 | `Color(0xFFE9DDC9)` | `.background(Color(0xFFE9DDC9), RoundedCornerShape(7.dp))) {` | `BottleMapColors.legacyPhotoTileBg` |
| 590 | `10.sp` | `color = V4Color.background, fontSize = 10.sp)` | `BottleMapTextSize.legacyPhotoOverlay10` |
| 595 | `10.sp` | `color = V4Color.text, fontSize = 10.sp)` | `BottleMapTextSize.legacyPhotoOverlay10` |
| 607 | `15.sp` | `color = V4Color.text, fontSize = 15.sp)` | `BottleMapTextSize.legacyGlyph15` |
| 618 | `28.sp` | `…ext("+", color = V4Color.primary, fontSize = 28.sp,` | `BottleMapTextSize.legacyGlyph28` |
| 620 | `13.sp` | `…ext("사진 추가", color = V4Color.sub, fontSize = 13.sp)` | `BottleMapTextSize.legacyButton13` |
| 633 | `28.sp` | `Text("+", color = V4Color.sub, fontSize = 28.sp,` | `BottleMapTextSize.legacyGlyph28` |
| 635 | `13.sp` | `…ext("사진 추가", color = V4Color.sub, fontSize = 13.sp)` | `BottleMapTextSize.legacyButton13` |
| 641 | `12.sp` | `…서대로 올려주세요.", color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 642 | `12.sp` | `…s.size}/15", color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 649 | `Color(0xFFB9DFC8)` | `V4StrokeCheck(Modifier.size(16.dp), Color(0xFFB9DFC8))` | `BottleMapColors.success` |
| 650 | `13.sp` | `…xt(guidance, color = V4Color.sub, fontSize = 13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 654 | `Color(0xFFFFB4AB)` | `error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp,` | `BottleMapColors.error` |
| 654 | `12.sp` | `…xt(it, color = Color(0xFFFFB4AB), fontSize = 12.sp,` | `BottleMapTextSize.caption` |
| 658 | `Color(0xFFFFB4AB)` | `color = Color(0xFFFFB4AB), fontSize = 12.sp)` | `BottleMapColors.error` |
| 658 | `12.sp` | `color = Color(0xFFFFB4AB), fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 727 | `24.sp` | `fontSize = 24.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.screenTitle` |
| 733 | `14.sp` | `}, color = V4Color.sub, fontSize = 14.sp)` | `BottleMapTextSize.legacyBody14` |
| 798 | `24.sp` | `fontSize = 24.sp, fontWeight = FontWeight.Bold)` | `BottleMapTextSize.screenTitle` |
| 805 | `12.sp` | `color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 819 | `Color(0xFFFFB4AB)` | `val accent = Color(0xFFFFB4AB)` | `BottleMapColors.error` |
| 835 | `30.sp` | `color = V4Color.primary, fontSize = 30.sp)` | `BottleMapTextSize.legacyGlyph30` |
| 848 | `24.sp` | `… if (job?.status == MockImportStatus.FAILED) 24.sp else 16.sp,` | `BottleMapTextSize.screenTitle` |
| 848 | `16.sp` | `…tatus == MockImportStatus.FAILED) 24.sp else 16.sp,` | `BottleMapTextSize.body` |
| 860 | `16.sp` | `…atus.PROCESSING, MockImportStatus.UPLOADED)) 16.sp else 14.sp,` | `BottleMapTextSize.body` |
| 860 | `14.sp` | `…SING, MockImportStatus.UPLOADED)) 16.sp else 14.sp,` | `BottleMapTextSize.legacyBody14` |
| 863 | `Color(0xFFFFB4AB)` | `error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }` | `BottleMapColors.error` |
| 863 | `12.sp` | `…xt(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }` | `BottleMapTextSize.caption` |
| 876 | `14.sp` | `… 매장으로 돌아가기", color = V4Color.sub, fontSize = 14.sp)` | `BottleMapTextSize.label` |

#### `ui/owner/OwnerOnboardingScreen.kt` (26)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 627 | `18.sp` | `Text("전화번호를 공개할까요?",fontSize=18.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacySectionTitle18` |
| 628 | `14.sp` | `Text("승인 후 매장 정보에서 바꿀 수 있어요.",fontSize=14.sp,color=RegistrationV4.secondary)` | `BottleMapTextSize.legacyBody14` |
| 653 | `18.sp` | `fontWeight=FontWeight.SemiBold,fontSize=18.sp)` | `BottleMapTextSize.legacySectionTitle18` |
| 655 | `14.sp` | `color=RegistrationV4.secondary,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 674 | `16.sp` | `Text("바로 찍기",fontSize=16.sp,color=RegistrationV4.text)` | `BottleMapTextSize.legacyButton16` |
| 684 | `16.sp` | `Text("앨범에서 고르기",fontSize=16.sp,color=RegistrationV4.text)` | `BottleMapTextSize.legacyButton16` |
| 780 | `12.sp` | `fontSize=12.sp,color=RegistrationV4.secondary)` | `BottleMapTextSize.caption` |
| 784 | `12.sp` | `fontSize=12.sp,color=RegistrationV4.error)` | `BottleMapTextSize.caption` |
| 810 | `12.sp` | `fontSize=12.sp,color=RegistrationV4.error)` | `BottleMapTextSize.caption` |
| 882 | `14.sp` | `color=RegistrationV4.text,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 884 | `12.sp` | `color=RegistrationV4.secondary,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 886 | `12.sp` | `color=RegistrationV4.secondary,fontSize=12.sp,` | `BottleMapTextSize.caption` |
| 931 | `14.sp` | `…ext("바꾸기",color=RegistrationV4.text,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 936 | `14.sp` | `…올리기",color=RegistrationV4.secondary,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 967 | `12.sp` | `…와 같아요",color=RegistrationV4.primary,fontSize=12.sp,` | `BottleMapTextSize.legacyButton12` |
| 986 | `Color(0xFFE9DDC9)` | `.background(Color(0xFFE9DDC9),RoundedCornerShape(7.dp))` | `BottleMapColors.legacyPhotoTileBg` |
| 993 | `10.sp` | `color=RegistrationV4.text,fontSize=10.sp)` | `BottleMapTextSize.legacyPhotoOverlay10` |
| 1015 | `15.sp` | `color=RegistrationV4.text,fontSize=15.sp)` | `BottleMapTextSize.legacyGlyph15` |
| 1026 | `28.sp` | `…xt("+",color=RegistrationV4.primary,fontSize=28.sp,` | `BottleMapTextSize.legacyGlyph28` |
| 1028 | `13.sp` | `… 추가",color=RegistrationV4.secondary,fontSize=13.sp)` | `BottleMapTextSize.legacyButton13` |
| 1034 | `12.sp` | `fontSize=12.sp,color=RegistrationV4.secondary)` | `BottleMapTextSize.caption` |
| 1036 | `12.sp` | `fontSize=12.sp,color=RegistrationV4.secondary)` | `BottleMapTextSize.caption` |
| 1137 | `13.sp` | `…lor=MaterialTheme.colorScheme.error,fontSize=13.sp,` | `BottleMapTextSize.legacyError13` |
| 1152 | `14.sp` | `…ext(value,color=RegistrationV4.text,fontSize=14.sp)}` | `BottleMapTextSize.legacyInput14` |
| 1156 | `12.sp` | `Text(label,fontSize=12.sp,color=RegistrationV4.secondary)` | `BottleMapTextSize.legacyFieldLabel12` |
| 1157 | `16.sp` | `Text(value,fontSize=16.sp,color=RegistrationV4.text)` | `BottleMapTextSize.body` |

#### `ui/owner/OwnerOperatingQuickComponents.kt` (1)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 209 | `Color.Transparent` | `…cted) MaterialTheme.colorScheme.primary else Color.Transparent,` | keep `Color.Transparent` (no role token) |

#### `ui/owner/OwnerPhotoHtmlV4Screen.kt` (6)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 153 | `24.sp` | `…"매장 사진 편집", color = V4Color.text, fontSize = 24.sp,` | `BottleMapTextSize.screenTitle` |
| 171 | `12.sp` | `… 갤러리에서 추가", color = V4Color.text, fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |
| 225 | `12.sp` | `Text("대표 사진 등록", fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |
| 236 | `12.sp` | `Text("삭제하기", fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |
| 237 | `Color(0xFFFFB4AB)` | `color = Color(0xFFFFB4AB))` | `BottleMapColors.error` |
| 245 | `12.sp` | `Text("닫기", fontSize = 12.sp,` | `BottleMapTextSize.legacyButton12` |

#### `ui/owner/OwnerPhotoStage8Screen.kt` (106)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 190 | `15.sp` | `Text(text,fontSize=15.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyButton15` |
| 199 | `15.sp` | `Text(text,fontSize=15.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyButton15` |
| 211 | `12.sp` | `Text(title,color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.legacyFieldLabel12` |
| 217 | `15.sp` | `placeholder={Text(placeholder,fontSize=15.sp)},` | `BottleMapTextSize.legacyInput15` |
| 239 | `10.sp` | `fontSize=10.sp)` | `BottleMapTextSize.legacyStepLabel10` |
| 248 | `14.sp` | `Text(firstLabel,color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 253 | `14.sp` | `Text(secondLabel,color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 279 | `Color(0xFF4A382A)` | `Box(Modifier.background(Color(0xFF4A382A),RoundedCornerShape(100))` | `BottleMapColors.legacyPriceBadgeBg` |
| 281 | `11.sp` | `Text(label,color=color,fontSize=11.sp,maxLines=1)` | `BottleMapTextSize.legacyBadge11` |
| 286 | `Color(0xFF423B36)` | `Box(Modifier.background(if(isSkip)Color(0xFF423B36) else Color(0xFF463D34),` | `BottleMapColors.legacyStateBadgeSkippedBg` |
| 286 | `Color(0xFF463D34)` | `….background(if(isSkip)Color(0xFF423B36) else Color(0xFF463D34),` | `BottleMapColors.legacyStateBadgeBg` |
| 288 | `11.sp` | `Text(label,color=V4Color.sub,fontSize=11.sp,maxLines=1)` | `BottleMapTextSize.legacyBadge11` |
| 299 | `16.sp` | `Text(name,color=V4Color.text,fontSize=16.sp,maxLines=2)` | `BottleMapTextSize.cardTitle` |
| 302 | `11.sp` | `Text(source,color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 303 | `Color(0xFFD5B991)` | `if(different) V4PriceBadge("가격이 달라요",Color(0xFFD5B991))` | `BottleMapColors.legacyPriceDiffBadgeText` |
| 310 | `13.sp` | `color=V4Color.text,fontSize=13.sp)` | `BottleMapTextSize.legacyPrice13` |
| 312 | `13.sp` | `color=V4Color.sub,fontSize=13.sp,` | `BottleMapTextSize.legacyPrice13` |
| 319 | `Color(0xFF75583D)` | `Row(Modifier.fillMaxWidth().border(1.dp,Color(0xFF75583D),` | `BottleMapColors.legacyPriceNoticeBorder` |
| 320 | `Color(0xFF302822)` | `RoundedCornerShape(12.dp)).background(Color(0xFF302822),RoundedCornerShape(12.dp))` | `BottleMapColors.legacyPriceNoticeBg` |
| 326 | `14.sp` | `…lor.text,fontWeight=FontWeight.Bold,fontSize=14.sp)` | `BottleMapTextSize.legacyNoticeTitle14` |
| 328 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 337 | `20.sp` | `fontSize=20.sp,fontWeight=FontWeight.Bold,maxLine…` | `BottleMapTextSize.sectionTitle` |
| 342 | `10.sp` | `Text(label,color=V4Color.primary,fontSize=10.sp,maxLines=1)` | `BottleMapTextSize.legacyButton10` |
| 351 | `26.sp` | `Text("←",color=V4Color.text,fontSize=26.sp)` | `BottleMapTextSize.legacyGlyph26` |
| 354 | `14.sp` | `fontSize=14.sp,modifier=Modifier.align(Alignment.…` | `BottleMapTextSize.legacyStepLabel14` |
| 393 | `Color(0xFFA86E36)` | `drawRect(Color(0xFFA86E36),topLeft=Offset(16f*u,8f*u),` | `PublishBottleIllustrationColors.neck` |
| 395 | `Color(0xFF986128)` | `drawRoundRect(Color(0xFF986128),topLeft=Offset(11f*u,14f*u),` | `PublishBottleIllustrationColors.body` |
| 397 | `Color(0xFFDFC08C)` | `drawRoundRect(Color(0xFFDFC08C),topLeft=Offset(14f*u,27f*u),` | `PublishBottleIllustrationColors.label` |
| 399 | `Color(0xFFC99D6B)` | `drawRect(Color(0xFFC99D6B),topLeft=Offset(16f*u,5f*u),` | `PublishBottleIllustrationColors.cap` |
| 416 | `12.sp` | `color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 419 | `Color(0xFFE7DDCB)` | `…illMaxWidth().heightIn(min=50.dp).background(Color(0xFFE7DDCB),` | `ReviewPaperIllustrationColors.stripPaper` |
| 422 | `Color(0xFF2A231D)` | `Text(line.sourceText,color=Color(0xFF2A231D),fontSize=17.sp,` | `ReviewPaperIllustrationColors.stripText` |
| 422 | `17.sp` | `….sourceText,color=Color(0xFF2A231D),fontSize=17.sp,` | `BottleMapTextSize.legacyPaperStrip17` |
| 425 | `Color(0xFFA99C8A)` | `drawLine(Color(0xFFA99C8A),Offset.Zero,Offset(size.width,0f),` | `ReviewPaperIllustrationColors.stripDash` |
| 431 | `Color(0xFF2A231D)` | `color=Color(0xFF2A231D),fontSize=17.sp,fontWeight=FontWeig…` | `ReviewPaperIllustrationColors.stripText` |
| 431 | `17.sp` | `color=Color(0xFF2A231D),fontSize=17.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyPaperStrip17` |
| 437 | `14.sp` | `color=V4Color.text,fontSize=14.sp)` | `BottleMapTextSize.legacyPrice14` |
| 439 | `14.sp` | `Text("원본 사진 보기",color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 575 | `25.sp` | `Text("←",color=V4Color.text,fontSize=25.sp)` | `BottleMapTextSize.legacyGlyph25` |
| 578 | `16.sp` | `…tStyle=TextStyle(color=V4Color.text,fontSize=16.sp),` | `BottleMapTextSize.body` |
| 587 | `24.sp` | `Text("⌕",color=V4Color.sub,fontSize=24.sp)` | `BottleMapTextSize.legacyGlyph24` |
| 590 | `16.sp` | `Text("메뉴 이름 검색",color=V4Color.sub,fontSize=16.sp)` | `BottleMapTextSize.body` |
| 628 | `10.sp` | `Text(label,color=V4Color.sub,fontSize=10.sp)` | `BottleMapTextSize.legacyStepLabel10` |
| 633 | `13.sp` | `color=V4Color.sub,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 635 | `26.sp` | `fontWeight=FontWeight.Bold,fontSize=26.sp)` | `BottleMapTextSize.legacyHeroTitle26` |
| 647 | `12.sp` | `color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 671 | `14.sp` | `Text("저장",color=V4Color.primary,fontSize=14.sp,` | `BottleMapTextSize.label` |
| 677 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 678 | `11.sp` | `… 표시가 없는 잔에 적용해요.",color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 693 | `24.sp` | `color=V4Color.text,fontSize=24.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.screenTitle` |
| 726 | `17.sp` | `…(line.sourceText,color=V4Color.text,fontSize=17.sp,` | `BottleMapTextSize.legacyCardTitle17` |
| 729 | `13.sp` | `?: "가격 확인 필요",color=V4Color.text,fontSize=13.sp)` | `BottleMapTextSize.legacyPrice13` |
| 732 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 747 | `12.sp` | `fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 773 | `15.sp` | `fontSize=15.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyCardTitle15` |
| 775 | `13.sp` | `color=V4Color.text,fontSize=13.sp)` | `BottleMapTextSize.legacyCardTitle13` |
| 778 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 819 | `17.sp` | `color=V4Color.text,fontSize=17.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyCardTitle17` |
| 822 | `15.sp` | `color=V4Color.text,fontSize=15.sp)` | `BottleMapTextSize.legacyCardTitle15` |
| 825 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 829 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 832 | `11.sp` | `color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 913 | `12.sp` | `Text("숙성 연수",color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.legacyFieldLabel12` |
| 933 | `14.sp` | `Text("없음",color=V4Color.primary,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 951 | `12.sp` | `Text("등록될 이름",fontSize=12.sp,color=V4Color.sub)` | `BottleMapTextSize.legacyFieldLabel12` |
| 952 | `17.sp` | `Text(brand.ifBlank{"병입사 미입력"},fontSize=17.sp,` | `BottleMapTextSize.legacyCardTitle17` |
| 957 | `15.sp` | `color=V4Color.text,fontSize=15.sp)` | `BottleMapTextSize.legacyCardTitle15` |
| 1100 | `11.sp` | `Text("자동으로 찾은 메뉴",color=V4Color.sub,fontSize=11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 1104 | `16.sp` | `color=V4Color.text,fontSize=16.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.cardTitle` |
| 1118 | `13.sp` | `…: "용량 미표기")+" 가격",color=V4Color.sub,fontSize=13.sp)` | `BottleMapTextSize.legacyFieldLabel13` |
| 1150 | `26.sp` | `color=V4Color.text,fontSize=26.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyHeroTitle26` |
| 1152 | `13.sp` | `color=V4Color.sub,fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 1161 | `23.sp` | `fontSize=23.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyHeroTitle23` |
| 1165 | `12.sp` | `}}개",color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 1169 | `12.sp` | `fontWeight=FontWeight.Bold,fontSize=12.sp)` | `BottleMapTextSize.legacySectionLabel12` |
| 1174 | `12.sp` | `fontSize=12.sp,modifier=Modifier.weight(1f))` | `BottleMapTextSize.legacyCardTitle12` |
| 1181 | `12.sp` | `color=V4Color.primary,fontSize=12.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacySectionLabel12` |
| 1189 | `12.sp` | `Text(name,color=V4Color.text,fontSize=12.sp,` | `BottleMapTextSize.legacyCardTitle12` |
| 1203 | `12.sp` | `color=V4Color.primary,fontSize=12.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacySectionLabel12` |
| 1206 | `12.sp` | `…(line.sourceText,color=V4Color.text,fontSize=12.sp,` | `BottleMapTextSize.legacyCardTitle12` |
| 1215 | `12.sp` | `Text("검수 완료",color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 1216 | `26.sp` | `Text("메뉴 게시",color=V4Color.text,fontSize=26.sp,` | `BottleMapTextSize.legacyHeroTitle26` |
| 1224 | `14.sp` | `…xt("줄별 결과 보기",color=V4Color.primary,fontSize=14.sp)` | `BottleMapTextSize.label` |
| 1225 | `18.sp` | `Text("›",color=V4Color.primary,fontSize=18.sp)` | `BottleMapTextSize.legacyGlyph18` |
| 1232 | `Color(0xFF245740)` | `.background(Color(0xFF245740),RoundedCornerShape(50)),` | `BottleMapColors.legacyPublishDoneDiskBg` |
| 1234 | `Color(0xFFE6FFF2)` | `V4StrokeCheck(Modifier.size(32.dp),Color(0xFFE6FFF2))` | `BottleMapColors.legacyPublishDoneCheck` |
| 1240 | `23.sp` | `color=V4Color.text,fontSize=23.sp,fontWeight=FontWeight.Bold,` | `BottleMapTextSize.legacyHeroTitle23` |
| 1244 | `13.sp` | `fontSize=13.sp,modifier=Modifier.align(Alignment.…` | `BottleMapTextSize.legacyMeta13` |
| 1247 | `14.sp` | `Text("새로 더한 메뉴",color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 1252 | `14.sp` | `…ext("카탈로그에 새로 등록",color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 1258 | `14.sp` | `Text("건너뛴 줄",color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 1264 | `Color(0xFF75583D)` | `.border(1.dp,Color(0xFF75583D),RoundedCornerShape(12.dp))` | `BottleMapColors.legacyPriceNoticeBorder` |
| 1265 | `Color(0xFF302822)` | `.background(Color(0xFF302822),RoundedCornerShape(12.dp))` | `BottleMapColors.legacyPriceNoticeBg` |
| 1272 | `14.sp` | `…lor.text,fontWeight=FontWeight.Bold,fontSize=14.sp)` | `BottleMapTextSize.legacyNoticeTitle14` |
| 1274 | `12.sp` | `color=V4Color.sub,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 1276 | `21.sp` | `Text("›",color=V4Color.sub,fontSize=21.sp)` | `BottleMapTextSize.legacyGlyph21` |
| 1279 | `Color(0xFF492927)` | `Column(Modifier.fillMaxWidth().background(Color(0xFF492927),` | `BottleMapColors.legacyPublishFailedBg` |
| 1282 | `Color(0xFFFFB4AB)` | `Text("ⓘ 메뉴에 더하지 못했어요",color=Color(0xFFFFB4AB),` | `BottleMapColors.error` |
| 1283 | `15.sp` | `fontSize=15.sp,fontWeight=FontWeight.Bold)` | `BottleMapTextSize.legacyNoticeTitle15` |
| 1285 | `12.sp` | `color=V4Color.text,fontSize=12.sp)` | `BottleMapTextSize.caption` |
| 1287 | `25.sp` | `Text("게시 실패",color=V4Color.text,fontSize=25.sp,` | `BottleMapTextSize.legacyHeroTitle25` |
| 1295 | `Color(0xFFFFB4AB)` | `error?.let{Text(it,color=Color(0xFFFFB4AB),fontSize=12.sp)}` | `BottleMapColors.error` |
| 1295 | `12.sp` | `…let{Text(it,color=Color(0xFFFFB4AB),fontSize=12.sp)}` | `BottleMapTextSize.caption` |
| 1490 | `15.sp` | `Text("원본 사진 보기",color=V4Color.text,fontSize=15.sp,` | `BottleMapTextSize.legacyTopBarTitle15` |
| 1503 | `Color(0xFFFFBC74)` | `drawRect(Color(0xFFFFBC74),` | `BottleMapColors.legacySourceBoxHighlight` |
| 1513 | `14.sp` | `Text("닫기",color=V4Color.sub,fontSize=14.sp)` | `BottleMapTextSize.label` |

#### `ui/owner/OwnerPreviewHtmlV4Screen.kt` (15)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 171 | `11.sp` | `Text("← 관리", color = V4Color.sub, fontSize = 11.sp)` | `BottleMapTextSize.legacyButton11` |
| 177 | `Color(0xFF4A382A)` | `.background(Color(0xFF4A382A))` | `BottleMapColors.legacyPhotoPlaceholderBg` |
| 222 | `12.sp` | `Text(it, color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 233 | `11.sp` | `Text(tag, color = V4Color.text, fontSize = 11.sp)` | `BottleMapTextSize.legacyTag11` |
| 246 | `12.sp` | `color = V4Color.positive, fontSize = 12.sp,` | `BottleMapTextSize.caption` |
| 268 | `11.sp` | `Text(it, color = V4Color.sub, fontSize = 11.sp,` | `BottleMapTextSize.legacyMeta11` |
| 312 | `11.sp` | `Text(label, color = V4Color.sub, fontSize = 11.sp,` | `BottleMapTextSize.legacyFieldLabel11` |
| 326 | `11.sp` | `}, color = V4Color.text, fontSize = 11.sp)` | `BottleMapTextSize.legacyBody11` |
| 343 | `12.sp` | `…ar.address, color = V4Color.text, fontSize = 12.sp,` | `BottleMapTextSize.caption` |
| 357 | `12.sp` | `color = V4Color.text, fontSize = 12.sp,` | `BottleMapTextSize.caption` |
| 388 | `Color(0xFF403832)` | `val fill = Color(0xFF403832)` | `BottleMapColors.surfaceVariant` |
| 389 | `Color(0xFF786A60)` | `val outline = Color(0xFF786A60)` | `BottleMapColors.outline` |
| 394 | `13.sp` | `Text(note, color = V4Color.text, fontSize = 13.sp,` | `BottleMapTextSize.legacyBody13` |
| 422 | `11.sp` | `Text(label, fontSize = 11.sp, color = V4Color.text, maxLines = …` | `BottleMapTextSize.legacyTag11` |
| 432 | `11.sp` | `Text(label, fontSize = 11.sp,` | `BottleMapTextSize.legacyButton11` |

#### `ui/owner/OwnerPreviewV4Menu.kt` (5)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 73 | `16.sp` | `Text("메뉴", color = V4Color.text, fontSize = 16.sp,` | `BottleMapTextSize.legacySectionTitle16` |
| 76 | `11.sp` | `color = V4Color.sub, fontSize = 11.sp)` | `BottleMapTextSize.legacyMeta11` |
| 81 | `12.sp` | `color = V4Color.sub, fontSize = 12.sp)` | `BottleMapTextSize.caption` |
| 98 | `14.sp` | `fontWeight = FontWeight.Bold, fontSize = 14.sp,` | `BottleMapTextSize.legacySectionLabel14` |
| 113 | `13.sp` | `fontSize = 13.sp, fontWeight = FontWeight.Bold,` | `BottleMapTextSize.legacySectionLabel13` |

#### `ui/owner/OwnerRegistrationDashboard.kt` (18)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 51 | `16.sp` | `Text(bar.name,Modifier.weight(1f),fontSize=16.sp,lineHeight=24.sp,` | `BottleMapTextSize.cardTitle` |
| 57 | `14.sp` | `…ress,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyBody14` |
| 75 | `16.sp` | `fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWe…` | `BottleMapTextSize.cardTitle` |
| 102 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyBody14` |
| 115 | `12.sp` | `},fontSize=12.sp,lineHeight=18.sp,` | `BottleMapTextSize.caption` |
| 140 | `12.sp` | `fontSize=12.sp,lineHeight=18.sp)` | `BottleMapTextSize.caption` |
| 143 | `14.sp` | `color=RegistrationV4.text,fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyBody14` |
| 158 | `14.sp` | `Text("신청이 취소됐어요.",fontSize=14.sp,` | `BottleMapTextSize.legacyBody14` |
| 169 | `Color(0xFF786A60)` | `.border(1.dp,Color(0xFF786A60),RoundedCornerShape(12.dp))` | `BottleMapColors.outline` |
| 175 | `14.sp` | `Text("다른 매장 등록하기",fontSize=14.sp,color=RegistrationV4.text)` | `BottleMapTextSize.label` |
| 183 | `Color(0xFF244C38)` | `"approved"->Color(0xFF244C38)` | `BottleMapColors.successContainer` |
| 184 | `Color(0xFF8E3736)` | `"rejected"->Color(0xFF8E3736)` | `BottleMapColors.errorContainer` |
| 185 | `Color(0xFF503C29)` | `else->Color(0xFF503C29)` | `BottleMapColors.primaryContainer` |
| 188 | `Color(0xFFB9DFC8)` | `"approved"->Color(0xFFB9DFC8)` | `BottleMapColors.success` |
| 189 | `Color(0xFFFFD8CC)` | `"rejected"->Color(0xFFFFD8CC)` | `BottleMapColors.onErrorContainer` |
| 190 | `Color(0xFFF7DFBF)` | `else->Color(0xFFF7DFBF)` | `BottleMapColors.onPrimaryContainer` |
| 194 | `12.sp` | `Text(label,color=fg,fontSize=12.sp,lineHeight=18.sp,` | `BottleMapTextSize.legacyBadge12` |
| 206 | `14.sp` | `Text(label,fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWe…` | `BottleMapTextSize.label` |

#### `ui/owner/OwnerRegistrationExceptionV4.kt` (19)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 56 | `Color(0xFF8E3736)` | `Box(Modifier.size(64.dp).background(if(error)Color(0xFF8E3736)` | `BottleMapColors.errorContainer` |
| 57 | `Color(0xFF503C29)` | `else Color(0xFF503C29),CircleShape),contentAlignment=Alig…` | `BottleMapColors.primaryContainer` |
| 60 | `Color(0xFFFFD8CC)` | `val fg=if(error)Color(0xFFFFD8CC) else Color(0xFFF7DFBF)` | `BottleMapColors.onErrorContainer` |
| 60 | `Color(0xFFF7DFBF)` | `val fg=if(error)Color(0xFFFFD8CC) else Color(0xFFF7DFBF)` | `BottleMapColors.onPrimaryContainer` |
| 79 | `14.sp` | `…itle,color=RegistrationV4.secondary,fontSize=14.sp,` | `BottleMapTextSize.legacyBody14` |
| 111 | `14.sp` | `color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 122 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyFieldLabel14` |
| 124 | `15.sp` | `fontSize=15.sp,lineHeight=22.sp,color=if(error)Re…` | `BottleMapTextSize.legacyBody15` |
| 128 | `14.sp` | `…tLabel,color=RegistrationV4.primary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.label` |
| 141 | `Color(0xFF786A60)` | `.border(1.dp,Color(0xFF786A60),RoundedCornerShape(16.dp))` | `BottleMapColors.outline` |
| 144 | `14.sp` | `color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 146 | `16.sp` | `Text(name,color=RegistrationV4.text,fontSize=16.sp,lineHeight=24.sp,` | `BottleMapTextSize.cardTitle` |
| 148 | `14.sp` | `…ress,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 163 | `14.sp` | `Text(text,fontSize=14.sp,lineHeight=21.sp,fontWeight=FontWe…` | `BottleMapTextSize.label` |
| 187 | `Color(0xFF786A60)` | `.background(Color(0xFF786A60),RoundedCornerShape(4.dp)))` | `BottleMapColors.outline` |
| 194 | `20.sp` | `color=RegistrationV4.text,fontSize=20.sp,lineHeight=28.sp,` | `BottleMapTextSize.sectionTitle` |
| 199 | `14.sp` | `color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyBody14` |
| 205 | `16.sp` | `Text("닫기",color=RegistrationV4.text,fontSize=16.sp,` | `BottleMapTextSize.legacyButton16` |
| 212 | `16.sp` | `fontSize=16.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacyButton16` |

#### `ui/owner/OwnerRegistrationPhoneInput.kt` (2)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 105 | `16.sp` | `…TextStyle(color=RegistrationV4.text,fontSize=16.sp,lineHeight=24.sp),` | `BottleMapTextSize.body` |
| 109 | `16.sp` | `…ceholder,color=RegistrationV4.muted,fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.body` |

#### `ui/owner/OwnerRegistrationReviewV4.kt` (9)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 51 | `14.sp` | `… 정보",color=RegistrationV4.secondary,fontSize=14.sp)` | `BottleMapTextSize.legacySectionLabel14` |
| 53 | `Color(0xFF244C38)` | `Modifier.background(if(businessVerified)Color(0xFF244C38) else Color(0xFF503C29),` | `BottleMapColors.successContainer` |
| 53 | `Color(0xFF503C29)` | `…d(if(businessVerified)Color(0xFF244C38) else Color(0xFF503C29),` | `BottleMapColors.primaryContainer` |
| 57 | `Color(0xFFB9DFC8)` | `color=if(businessVerified)Color(0xFFB9DFC8) else Color(0xFFF7DFBF),` | `BottleMapColors.success` |
| 57 | `Color(0xFFF7DFBF)` | `…r=if(businessVerified)Color(0xFFB9DFC8) else Color(0xFFF7DFBF),` | `BottleMapColors.onPrimaryContainer` |
| 58 | `12.sp` | `fontSize=12.sp)` | `BottleMapTextSize.legacyBadge12` |
| 67 | `14.sp` | `… 정보",color=RegistrationV4.secondary,fontSize=14.sp)` | `BottleMapTextSize.legacySectionLabel14` |
| 79 | `14.sp` | `…신청자",color=RegistrationV4.secondary,fontSize=14.sp)` | `BottleMapTextSize.legacySectionLabel14` |
| 94 | `14.sp` | `color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp,` | `BottleMapTextSize.legacyBody14` |

#### `ui/owner/OwnerRegistrationV4Components.kt` (38)

Local palette `RegistrationV4`: Keep `internal object RegistrationV4` and its member names; every member duplicates an approved palette value, so point each to the approved role, for example `val bg get() = BottleMapColors.canvas`.

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 55 | `Color(0xFF211E1B)` | `val bg=Color(0xFF211E1B)` | `BottleMapColors.canvas` |
| 56 | `Color(0xFF302B27)` | `val surface=Color(0xFF302B27)` | `BottleMapColors.surface` |
| 57 | `Color(0xFF3A332E)` | `val elevated=Color(0xFF3A332E)` | `BottleMapColors.surfaceElevated` |
| 58 | `Color(0xFFC99D6B)` | `val primary=Color(0xFFC99D6B)` | `BottleMapColors.primary` |
| 59 | `Color(0xFF211A14)` | `val onPrimary=Color(0xFF211A14)` | `BottleMapColors.onPrimary` |
| 60 | `Color(0xFFF2EDE8)` | `val text=Color(0xFFF2EDE8)` | `BottleMapColors.textPrimary` |
| 61 | `Color(0xFFC7BBB0)` | `val secondary=Color(0xFFC7BBB0)` | `BottleMapColors.textSecondary` |
| 62 | `Color(0xFFB9AEA4)` | `val muted=Color(0xFFB9AEA4)` | `BottleMapColors.textMuted` |
| 63 | `Color(0xFF51473F)` | `val border=Color(0xFF51473F)` | `BottleMapColors.outlineVariant` |
| 64 | `Color(0xFFFFB4AB)` | `val error=Color(0xFFFFB4AB)` | `BottleMapColors.error` |
| 95 | `12.sp` | `color=RegistrationV4.secondary,fontSize=12.sp,lineHeight=18.sp,` | `BottleMapTextSize.legacyStepLabel12` |
| 104 | `14.sp` | `…itle,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyBody14` |
| 111 | `Color(0xFF403832)` | `…round(if(enabled)RegistrationV4.primary else Color(0xFF403832))` | `BottleMapColors.surfaceVariant` |
| 116 | `16.sp` | `fontWeight=FontWeight.SemiBold,fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.legacyButton16` |
| 236 | `14.sp` | `Text((i+1).toString(),fontSize=14.sp,fontWeight=FontWeight.SemiBold,` | `BottleMapTextSize.legacyStepLabel14` |
| 241 | `16.sp` | `Text(title,fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWe…` | `BottleMapTextSize.cardTitle` |
| 243 | `14.sp` | `Text(subtitle,fontSize=14.sp,lineHeight=20.sp,color=Registratio…` | `BottleMapTextSize.legacyBody14` |
| 251 | `14.sp` | `Text("미리 준비해 주세요",fontSize=14.sp,fontWeight=FontWeight.SemiBold,` | `BottleMapTextSize.legacyCardTitle14` |
| 258 | `14.sp` | `Text(text,fontSize=14.sp,lineHeight=21.sp,color=Registratio…` | `BottleMapTextSize.legacyBody14` |
| 283 | `16.sp` | `fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.cardTitle` |
| 284 | `Color(0xFF503C29)` | `if(tag!=null) Box(Modifier.background(Color(0xFF503C29),RoundedCornerShape(12.dp))` | `BottleMapColors.primaryContainer` |
| 286 | `Color(0xFFF7DFBF)` | `Text(tag,color=Color(0xFFF7DFBF),fontSize=12.sp,lineHeight=18.sp)` | `BottleMapColors.onPrimaryContainer` |
| 286 | `12.sp` | `Text(tag,color=Color(0xFFF7DFBF),fontSize=12.sp,lineHeight=18.sp)` | `BottleMapTextSize.featureTag` |
| 289 | `14.sp` | `…itle,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 303 | `12.sp` | `…abel,color=RegistrationV4.secondary,fontSize=12.sp,lineHeight=18.sp)` | `BottleMapTextSize.legacyFieldLabel12` |
| 311 | `16.sp` | `else RegistrationV4.text,fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.body` |
| 323 | `16.sp` | `…TextStyle(color=RegistrationV4.text,fontSize=16.sp,lineHeight=24.sp),` | `BottleMapTextSize.body` |
| 327 | `16.sp` | `fontSize=16.sp,lineHeight=24.sp)` | `BottleMapTextSize.body` |
| 340 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp)` | `BottleMapTextSize.legacyFieldLabel14` |
| 342 | `15.sp` | `Text(value,fontSize=15.sp,color=RegistrationV4.text,lineHeig…` | `BottleMapTextSize.legacyBody15` |
| 343 | `11.sp` | `if(hint!=null) Text(hint,fontSize=11.sp,color=RegistrationV4.secondary,lin…` | `BottleMapTextSize.legacyFieldMessage11` |
| 353 | `14.sp` | `Text("수정",fontSize=14.sp,lineHeight=20.sp,color=Registratio…` | `BottleMapTextSize.label` |
| 385 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp,textAlign=TextAli…` | `BottleMapTextSize.legacyBody14` |
| 393 | `Color(0xFFB9DFC8)` | `RegistrationGlyph("check",color=Color(0xFFB9DFC8),size=16.dp)` | `BottleMapColors.success` |
| 394 | `14.sp` | `…text,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=20.sp)` | `BottleMapTextSize.legacyBody14` |
| 399 | `Color(0xFF503C29)` | `Row(Modifier.background(if(public)Color(0xFF503C29) else RegistrationV4.elevated,` | `BottleMapColors.primaryContainer` |
| 403 | `Color(0xFFF7DFBF)` | `val color=if(public)Color(0xFFF7DFBF) else RegistrationV4.secondary` | `BottleMapColors.onPrimaryContainer` |
| 406 | `12.sp` | `color=color,fontSize=12.sp,lineHeight=18.sp)` | `BottleMapTextSize.legacyBadge12` |

#### `ui/owner/OwnerSharedMenuRow.kt` (29)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 54 | `Color(0xFFB1B1B1)` | `val primary = if (soldOut) Color(0xFFB1B1B1) else V4Color.text` | `BottleMapColors.legacySoldOutTextPrimary` |
| 55 | `Color(0xFF929292)` | `val secondary = if (soldOut) Color(0xFF929292) else V4Color.sub` | `BottleMapColors.legacySoldOutTextSecondary` |
| 56 | `Color(0xFF363636)` | `val imageBackground = if (soldOut) Color(0xFF363636) else Color(0xFF40352C)` | `MenuThumbnailIllustrationColors.soldOutBackground` |
| 56 | `Color(0xFF40352C)` | `…ground = if (soldOut) Color(0xFF363636) else Color(0xFF40352C)` | `MenuThumbnailIllustrationColors.background` |
| 57 | `Color(0xFF888888)` | `val imageBottle = if (soldOut) Color(0xFF888888) else Color(0xFF658C7A)` | `MenuThumbnailIllustrationColors.soldOutBottle` |
| 57 | `Color(0xFF658C7A)` | `…Bottle = if (soldOut) Color(0xFF888888) else Color(0xFF658C7A)` | `MenuThumbnailIllustrationColors.bottle` |
| 58 | `Color(0xFFB7B7B7)` | `val imageLabel = if (soldOut) Color(0xFFB7B7B7) else Color(0xFFE1D2B5)` | `MenuThumbnailIllustrationColors.soldOutLabel` |
| 58 | `Color(0xFFE1D2B5)` | `…eLabel = if (soldOut) Color(0xFFB7B7B7) else Color(0xFFE1D2B5)` | `MenuThumbnailIllustrationColors.label` |
| 73 | `10.sp` | `style = TextStyle(fontSize = 10.sp), maxLines = 1).size.width` | `BottleMapTextSize.legacyMenuRowOption10` |
| 78 | `10.sp` | `style = TextStyle(fontSize = 10.sp), maxLines = 1).size.width` | `BottleMapTextSize.legacyMenuRowOption10` |
| 92 | `Color(0xFF686868)` | `.border(1.dp, if (soldOut) Color(0xFF686868) else V4Color.line,` | `BottleMapColors.legacySoldOutThumbnailBorder` |
| 96 | `Color(0xFF999999)` | `drawRect(if (soldOut) Color(0xFF999999) else Color(0xFF967F58),` | `MenuThumbnailIllustrationColors.soldOutCap` |
| 96 | `Color(0xFF967F58)` | `drawRect(if (soldOut) Color(0xFF999999) else Color(0xFF967F58),` | `MenuThumbnailIllustrationColors.cap` |
| 110 | `12.sp` | `color = primary, fontSize = 12.sp, fontWeight = FontWeight.Bold,` | `BottleMapTextSize.legacyCardTitle12` |
| 113 | `Color(0xFF737373)` | `Box(Modifier.border(1.dp, if (soldOut) Color(0xFF737373)` | `BottleMapColors.legacySoldOutStatusBorder` |
| 117 | `9.sp` | `color = secondary, fontSize = 9.sp, lineHeight = 9.sp,` | `BottleMapTextSize.legacyBadge9` |
| 128 | `10.sp` | `… Text("가격 없음", color = secondary, fontSize = 10.sp)` | `BottleMapTextSize.legacyMenuRowOption10` |
| 153 | `Color(0xFF999999)` | `val textColor = if (soldOut) Color(0xFF999999) else V4Color.text` | `BottleMapColors.legacySoldOutOptionText` |
| 154 | `Color(0xFF999999)` | `val priceColor = if (soldOut) Color(0xFF999999) else V4Color.sub` | `BottleMapColors.legacySoldOutOptionText` |
| 160 | `Color(0xFF414141)` | `if (soldOut) Color(0xFF414141) else Color(0xFF4B3826),` | `BottleMapColors.legacySoldOutDiscountBg` |
| 160 | `Color(0xFF4B3826)` | `if (soldOut) Color(0xFF414141) else Color(0xFF4B3826),` | `BottleMapColors.legacyDiscountBadgeBg` |
| 162 | `Color(0xFF666666)` | `.border(1.dp, if (soldOut) Color(0xFF666666) else Color(0xFF9C7A52),` | `BottleMapColors.legacySoldOutDiscountBorder` |
| 162 | `Color(0xFF9C7A52)` | `…er(1.dp, if (soldOut) Color(0xFF666666) else Color(0xFF9C7A52),` | `BottleMapColors.legacyDiscountBadgeBorder` |
| 165 | `Color(0xFFB0B0B0)` | `Text("할인", color = if (soldOut) Color(0xFFB0B0B0)` | `BottleMapColors.legacySoldOutDiscountText` |
| 166 | `Color(0xFFF7DFBF)` | `else Color(0xFFF7DFBF), fontSize = 8.sp, lineHeight = 8.s…` | `BottleMapColors.onPrimaryContainer` |
| 166 | `8.sp` | `else Color(0xFFF7DFBF), fontSize = 8.sp, lineHeight = 8.sp,` | `BottleMapTextSize.legacyBadge8` |
| 172 | `10.sp` | `fontSize = 10.sp, lineHeight = 11.sp, maxLines = 1,…` | `BottleMapTextSize.legacyMenuRowOption10` |
| 175 | `10.sp` | `color = priceColor, fontSize = 10.sp, lineHeight = 11.sp,` | `BottleMapTextSize.legacyMenuRowOption10` |
| 191 | `10.sp` | `Text(label, color = V4Color.text, fontSize = 10.sp)` | `BottleMapTextSize.legacyButton10` |

#### `ui/owner/OwnerV4Visual.kt` (22)

Local palette `V4Color`: Keep `internal object V4Color` and its member names; every member duplicates an approved palette value, so point each to the approved role, for example `val background get() = BottleMapColors.canvas`.

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 63 | `Color(0xFF211E1B)` | `val background = Color(0xFF211E1B)` | `BottleMapColors.canvas` |
| 64 | `Color(0xFF302B27)` | `val surface = Color(0xFF302B27)` | `BottleMapColors.surface` |
| 65 | `Color(0xFF3A332E)` | `val elevated = Color(0xFF3A332E)` | `BottleMapColors.surfaceElevated` |
| 66 | `Color(0xFFC99D6B)` | `val primary = Color(0xFFC99D6B)` | `BottleMapColors.primary` |
| 67 | `Color(0xFFF2EDE8)` | `val text = Color(0xFFF2EDE8)` | `BottleMapColors.textPrimary` |
| 68 | `Color(0xFFC7BBB0)` | `val sub = Color(0xFFC7BBB0)` | `BottleMapColors.textSecondary` |
| 69 | `Color(0xFF51473F)` | `val line = Color(0xFF51473F)` | `BottleMapColors.outlineVariant` |
| 70 | `Color(0xFFB9DFC8)` | `val positive = Color(0xFFB9DFC8)` | `BottleMapColors.success` |
| 85 | `13.sp` | `…Text(label, color = V4Color.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)` | `BottleMapTextSize.legacyFieldLabel13` |
| 88 | `13.sp` | `Text(label,color=V4Color.text,fontSize=13.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.legacyFieldLabel13` |
| 101 | `14.sp` | `textStyle = TextStyle(fontSize = 14.sp, color = V4Color.text, lineHeight …` | `BottleMapTextSize.legacyInput14` |
| 106 | `Color(0xFFA69B91)` | `Text(placeholder, color = Color(0xFFA69B91), fontSize = 13.sp)` | `BottleMapColors.legacyInputPlaceholder` |
| 106 | `13.sp` | `…older, color = Color(0xFFA69B91), fontSize = 13.sp)` | `BottleMapTextSize.legacyHint13` |
| 141 | `11.sp` | `Text(label, color = V4Color.sub, fontSize = 11.sp, maxLines = 2)` | `BottleMapTextSize.legacyMeta11` |
| 158 | `11.sp` | `Text(text, color = V4Color.text, fontSize = 11.sp,` | `BottleMapTextSize.legacyTag11` |
| 182 | `21.sp` | `Text("⌕", color = V4Color.sub, fontSize = 21.sp, lineHeight = 22.sp)` | `BottleMapTextSize.legacyGlyph21` |
| 186 | `13.sp` | `textStyle = TextStyle(fontSize = 13.sp, color = V4Color.text,` | `BottleMapTextSize.legacyInput13` |
| 192 | `13.sp` | `if (value.isEmpty()) Text(hint, fontSize = 13.sp,` | `BottleMapTextSize.legacyHint13` |
| 193 | `Color(0xFF938780)` | `lineHeight = 19.sp, color = Color(0xFF938780))` | `BottleMapColors.legacyInputHint` |
| 206 | `Color(0xFF4A382A)` | `.background(if (selected) Color(0xFF4A382A) else V4Color.elevated,` | `BottleMapColors.legacySelectedChipBg` |
| 212 | `12.sp` | `Text(label, fontSize = 12.sp, color = if (selected) Color(0xFFF…` | `BottleMapTextSize.featureTag` |
| 212 | `Color(0xFFF7DFBF)` | `…bel, fontSize = 12.sp, color = if (selected) Color(0xFFF7DFBF)` | `BottleMapColors.onPrimaryContainer` |

#### `ui/owner/V4StrokeCheck.kt` (1)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 16 | `Color(0xFFB9DFC8)` | `color: Color = Color(0xFFB9DFC8),` | `BottleMapColors.success` |

### Bundle 3: `ui/owner/review/**`

4 files, 147 occurrences.

#### `ui/owner/review/PhotoReviewCard.kt` (54)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 84 | `13.5f` | `….name.ifBlank { "이름 입력 필요" }, style = uxText(13.5f, 720))` | `BottleMapTextSize.legacyCardTitle13Half.value` |
| 86 | `10.5f` | `Text(it, style = uxText(10.5f, 580, ReviewColor.mergeNotice, lin…` | `BottleMapTextSize.legacyNotice10Half.value` |
| 93 | `13f` | `style = uxText(13f, 740, UxColor.gold), maxLines = 1,…` | `BottleMapTextSize.legacyPrice13.value` |
| 119 | `11f` | `Text(location, style = uxText(11f, 400, UxColor.muted, lineHeight = …` | `BottleMapTextSize.legacyMeta11.value` |
| 126 | `12f` | `…(x.expanded) "접기" else "펼치기", style = uxText(12f, 750, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 146 | `11f` | `Text(sourceLocation, style = uxText(11f, 400, UxColor.muted, lineHeight = …` | `BottleMapTextSize.legacyMeta11.value` |
| 164 | `12f` | `style = uxText(12f, 730))` | `BottleMapTextSize.legacyCardTitle12.value` |
| 166 | `10.5f` | `Text(notice, style = uxText(10.5f, 630, ReviewColor.mergeNotice, lin…` | `BottleMapTextSize.legacyNotice10Half.value` |
| 179 | `12f` | `….name.ifBlank { "이름 미인식" } }, style = uxText(12f, 730))` | `BottleMapTextSize.legacyCardTitle12.value` |
| 181 | `10.5f` | `Text(it, style = uxText(10.5f, 630, ReviewColor.mergeNotice, lin…` | `BottleMapTextSize.legacyNotice10Half.value` |
| 190 | `11f` | `…me.isNotEmpty()) Text(volume, style = uxText(11f, 400, UxColor.muted, lineHeight = …` | `BottleMapTextSize.legacyMeta11.value` |
| 192 | `11.5f` | `Text(it, style = uxText(11.5f, 750, lineHeight = 1.5f), maxLines…` | `BottleMapTextSize.legacyPrice11Half.value` |
| 219 | `11f` | `Text(label, style = uxText(11f, 680, UxColor.sub), modifier = Mod…` | `BottleMapTextSize.legacyFieldLabel11.value` |
| 236 | `12f` | `Text(label, style = uxText(12f, 680, UxColor.sub, lineHeight = 1.…` | `BottleMapTextSize.legacyFieldLabel12.value` |
| 239 | `12.5f` | `Text(name, style = uxText(12.5f, 700, lineHeight = 1.5f), modifier…` | `BottleMapTextSize.legacyCardTitle12Half.value` |
| 253 | `12f` | `Text(label, style = uxText(12f, 680, UxColor.sub, lineHeight = 1.…` | `BottleMapTextSize.legacyFieldLabel12.value` |
| 282 | `11f` | `) { Text("저장", style = uxText(11f, 750, UxColor.goldOn)) }` | `BottleMapTextSize.legacyButton11.value` |
| 292 | `12f` | `Text(title, style = uxText(12f, 680, UxColor.sub), modifier = Mod…` | `BottleMapTextSize.legacyFieldLabel12.value` |
| 303 | `12f` | `) { Text("확인", style = uxText(12f, 760, if (enabled) UxColor.goldOn …` | `BottleMapTextSize.legacyButton12.value` |
| 327 | `12f` | `Text(label, style = uxText(12f, 730, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 342 | `13f` | `if (fontSize >= 13f) UxColor.outline else UxColor.line…` | `BottleMapTextSize.legacyOption13.value` |
| 344 | `13f` | `.padding(horizontal = if (fontSize >= 13f) 15.dp else 13.dp, vertical = padV…` | `BottleMapTextSize.legacyOption13.value` |
| 372 | `11f` | `Text("가격을 선택해 주세요", style = uxText(11f, 680, UxColor.sub))` | `BottleMapTextSize.legacyFieldLabel11.value` |
| 375 | `10f` | `Text(size, style = uxText(10f, 760, ReviewColor.selectedText))` | `BottleMapTextSize.legacyBadge10.value` |
| 393 | `9.5f` | `style = uxText(9.5f, 800,` | `BottleMapTextSize.legacyBadge9Half.value` |
| 402 | `10f` | `minHeight = 46.dp, fontSize = 10f, horizontalPadding = 2.dp,` | `BottleMapTextSize.legacyButton10.value` |
| 432 | `12f` | `49, 12f, 9, 10, "review-volume-pick-${x.id…` | `BottleMapTextSize.legacyOption12.value` |
| 443 | `11f` | `Text("세부사항에서 저장을 눌러 주세요.", style = uxText(11f, 400, UxColor.gold, lineHeight = 1…` | `BottleMapTextSize.legacyMeta11.value` |
| 463 | `13f` | `48, 13f, 9, 12, "review-candidate-$id-${c.…` | `BottleMapTextSize.legacyOption13.value` |
| 479 | `10.5f` | `Text("가격을 선택해 주세요", style = uxText(10.5f, 680, UxColor.sub), maxLines = 1,` | `BottleMapTextSize.legacyFieldLabel10Half.value` |
| 488 | `10f` | `Text("New", style = uxText(10f, 800, UxColor.goldOn, lineHeight =…` | `BottleMapTextSize.legacyBadge10.value` |
| 512 | `12f` | `placeholder = "예: 15,000", fontSize = 12f, minHeight = 39.dp, radius = 9.dp,` | `BottleMapTextSize.legacyInput12.value` |
| 520 | `12f` | `placeholder = "ml", fontSize = 12f, minHeight = 39.dp, radius = 9.dp,` | `BottleMapTextSize.legacyInput12.value` |
| 554 | `11f` | `) { Text("저장", style = uxText(11f, 750, UxColor.goldOn)) }` | `BottleMapTextSize.legacyButton11.value` |
| 583 | `12f` | `…m.selectSearchResult(id, p.productId) }, 50, 12f, 9, 10,` | `BottleMapTextSize.legacyOption12.value` |
| 592 | `12f` | `Text("검색된 위스키가 없어요.", style = uxText(12f, 400, UxColor.muted),` | `BottleMapTextSize.caption.value` |
| 598 | `12f` | `Text("새로 등록하기", style = uxText(12f, 750, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 624 | `11f` | `Text("메뉴 이름", style = uxText(11f, 400, UxColor.muted))` | `BottleMapTextSize.legacyFieldLabel11.value` |
| 637 | `13f` | `…t(x.name.ifBlank { "이름 없음" }, style = uxText(13f, 400))` | `BottleMapTextSize.legacyBody13.value` |
| 648 | `12f` | `…t(if (saving) "저장" else "수정", style = uxText(12f, 750, if (saving) UxColor.goldOn e…` | `BottleMapTextSize.legacyButton12.value` |
| 650 | `11f` | `…g) Text("수정한 이름은 저장해야 적용돼요.", style = uxText(11f, 400, UxColor.gold))` | `BottleMapTextSize.legacyMeta11.value` |
| 656 | `12f` | `Text("가격 옵션", style = uxText(12f, 750))` | `BottleMapTextSize.legacyFieldLabel12.value` |
| 658 | `11f` | `style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta11.value` |
| 723 | `11f` | `Text(label, style = uxText(11f, 700, color), textAlign = TextAlig…` | `BottleMapTextSize.legacyButton11.value` |
| 733 | `13f` | `Text("용량별 가격", style = uxText(13f, 750))` | `BottleMapTextSize.legacyFieldLabel13.value` |
| 734 | `11f` | `…ewRules.MAX_PICKED_VOLUMES}", style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta11.value` |
| 740 | `11f` | `style = uxText(11f, 400, UxColor.muted), modifier = M…` | `BottleMapTextSize.legacyMeta11.value` |
| 749 | `11f` | `) { Text("＋ 용량 옵션 추가", style = uxText(11f, 680)) }` | `BottleMapTextSize.legacyButton11.value` |
| 753 | `11f` | `style = uxText(11f, 400, UxColor.muted))` | `BottleMapTextSize.legacyMeta11.value` |
| 773 | `11f` | `Text("${seq}번 옵션", style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyFieldLabel11.value` |
| 777 | `12f` | `Text("제거", style = uxText(12f, 400, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 788 | `12f` | `Text("Bottle 판매", style = uxText(12f, 400))` | `BottleMapTextSize.legacyCheckLabel12.value` |
| 810 | `12f` | `Text(label, style = uxText(12f, 650, UxColor.sub))` | `BottleMapTextSize.legacyFieldLabel12.value` |
| 815 | `10f` | `if (invalid) Text(message, style = uxText(10f, 400, UxColor.muted, lineHeight = …` | `BottleMapTextSize.legacyFieldMessage10.value` |

#### `ui/owner/review/PhotoReviewParts.kt` (42)

Local palette `ReviewColor`: Keep `internal object ReviewColor` and its member names so call sites stay unchanged. Point each member to its token: UI colours to `BottleMapColors.legacyReview…`/`legacy…`, mock-paper colours to `ReviewPaperIllustrationColors.…`, for example `val pendingBorder get() = BottleMapColors.legacyReviewPendingBorder` and `val sheetPaper get() = ReviewPaperIllustrationColors.sheetPaper`.

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 55 | `Color(0xFF715640)` | `val pendingBorder = Color(0xFF715640)` | `BottleMapColors.legacyReviewPendingBorder` |
| 56 | `Color(0x7551473F)` | `val issueDivider = Color(0x7551473F)` | `BottleMapColors.legacyReviewIssueDivider` |
| 57 | `Color(0xFF927049)` | `val pourPanelBorder = Color(0xFF927049)` | `BottleMapColors.legacyReviewPourPanelBorder` |
| 58 | `Color(0xFF3D3026)` | `val pourPanelBg = Color(0xFF3D3026)` | `BottleMapColors.legacyReviewPourPanelBg` |
| 59 | `Color(0xFF292521)` | `val detailsBg = Color(0xFF292521)` | `BottleMapColors.legacyReviewDetailsBg` |
| 60 | `Color(0xFF332D28)` | `val detailNameBg = Color(0xFF332D28)` | `BottleMapColors.legacyReviewDetailNameBg` |
| 61 | `Color(0xFF5E4833)` | `val selectedBg = Color(0xFF5E4833)` | `BottleMapColors.legacyReviewSelectedBg` |
| 62 | `Color(0xFFFFE0B8)` | `val selectedText = Color(0xFFFFE0B8)` | `BottleMapColors.legacyReviewSelectedText` |
| 63 | `Color(0xFF9E7A54)` | `val primaryChoiceBorder = Color(0xFF9E7A54)` | `BottleMapColors.legacyReviewPrimaryChoiceBorder` |
| 64 | `Color(0xFFFFDDB0)` | `val primaryChoiceText = Color(0xFFFFDDB0)` | `BottleMapColors.legacyReviewPrimaryChoiceText` |
| 65 | `Color(0xFF735B43)` | `val publishBorder = Color(0xFF735B43)` | `BottleMapColors.legacyReviewPublishBorder` |
| 66 | `Color(0xFF332B25)` | `val publishBg = Color(0xFF332B25)` | `BottleMapColors.legacyReviewPublishBg` |
| 67 | `Color(0xFF806044)` | `val publishProgress = Color(0xFF806044)` | `BottleMapColors.legacyReviewPublishProgress` |
| 68 | `Color(0xFFE4C397)` | `val mergeNotice = Color(0xFFE4C397)` | `BottleMapColors.legacyReviewMergeNoticeText` |
| 69 | `Color(0xFF514236)` | `val mergeButtonBg = Color(0xFF514236)` | `BottleMapColors.legacyReviewMergeButtonBg` |
| 70 | `Color(0xFF382925)` | `val excludeBg = Color(0xFF382925)` | `BottleMapColors.legacyReviewExcludeBg` |
| 71 | `Color(0xFF745149)` | `val excludeBorder = Color(0xFF745149)` | `BottleMapColors.legacyReviewExcludeBorder` |
| 72 | `Color(0xFFEBD5CE)` | `val excludeText = Color(0xFFEBD5CE)` | `BottleMapColors.legacyReviewExcludeText` |
| 73 | `Color(0xFF806B55)` | `val categoryBorder = Color(0xFF806B55)` | `BottleMapColors.legacyReviewCategoryBorder` |
| 74 | `Color(0xFF87715E)` | `val sourceBorder = Color(0xFF87715E)` | `BottleMapColors.legacyReviewSourceBorder` |
| 75 | `Color(0xFF9D5435)` | `val sourceFocusBorder = Color(0xFF9D5435)` | `ReviewPaperIllustrationColors.focusBorder` |
| 76 | `Color(0x11F1E6D1)` | `val sourceFocusFill = Color(0x11F1E6D1)` | `ReviewPaperIllustrationColors.focusFill` |
| 77 | `Color(0xFF30251B)` | `val sourceFocusText = Color(0xFF30251B)` | `ReviewPaperIllustrationColors.focusText` |
| 78 | `Color(0xFFE9DDC5)` | `val sheetPaper = Color(0xFFE9DDC5)` | `ReviewPaperIllustrationColors.sheetPaper` |
| 79 | `Color(0xFF9A8469)` | `val sheetBorder = Color(0xFF9A8469)` | `ReviewPaperIllustrationColors.sheetBorder` |
| 80 | `Color(0xFF443326)` | `val sheetText = Color(0xFF443326)` | `ReviewPaperIllustrationColors.sheetText` |
| 81 | `Color(0xFFC7B59A)` | `val paperA = Color(0xFFC7B59A)` | `ReviewPaperIllustrationColors.paperA` |
| 82 | `Color(0xFFE5D7BF)` | `val paperB = Color(0xFFE5D7BF)` | `ReviewPaperIllustrationColors.paperB` |
| 83 | `Color(0xFFAD9372)` | `val paperC = Color(0xFFAD9372)` | `ReviewPaperIllustrationColors.paperC` |
| 84 | `Color(0x186B5947)` | `val paperLine = Color(0x186B5947)` | `ReviewPaperIllustrationColors.paperLine` |
| 85 | `Color(0xDE0B0909)` | `val photoBackdrop = Color(0xDE0B0909)` | `BottleMapColors.legacyPhotoViewerBackdrop` |
| 86 | `Color(0xCA100E0D)` | `val sheetScrim = Color(0xCA100E0D)` | `BottleMapColors.legacySheetScrim` |
| 87 | `Color(0xFF3B3B3B)` | `val checkboxOff = Color(0xFF3B3B3B)` | `BottleMapColors.legacyCheckboxOffBg` |
| 100 | `13f` | `fontSize: Float = 13f,` | `BottleMapTextSize.legacyInput13.value` |
| 170 | `11f` | `fontSize: Float = 11f,` | `BottleMapTextSize.legacyButton11.value` |
| 264 | `13f` | `Text(raw, style = uxText(13f, 700, ReviewColor.sourceFocusText,…` | `BottleMapTextSize.legacyPaperMockFocusLine13.value` |
| 279 | `16f` | `…"WHISKY · DRINKS", style = uxText(if (large) 16f else 10f, 700, ReviewColor.sheetTe…` | `BottleMapTextSize.legacyPaperMockHeader16.value` |
| 279 | `10f` | `… DRINKS", style = uxText(if (large) 16f else 10f, 700, ReviewColor.sheetText,` | `BottleMapTextSize.legacyPaperMockHeader10.value` |
| 281 | `12f` | `Text(raw, style = uxText(if (large) 12f else 8f, 700, ReviewColor.sheetTex…` | `BottleMapTextSize.legacyPaperMockLine12.value` |
| 281 | `8f` | `Text(raw, style = uxText(if (large) 12f else 8f, 700, ReviewColor.sheetText), maxL…` | `BottleMapTextSize.legacyPaperMockLine8.value` |
| 284 | `12f` | `style = uxText(if (large) 12f else 8f, 700, ReviewColor.sheetTex…` | `BottleMapTextSize.legacyPaperMockLine12.value` |
| 284 | `8f` | `style = uxText(if (large) 12f else 8f, 700, ReviewColor.sheetText), maxL…` | `BottleMapTextSize.legacyPaperMockLine8.value` |

#### `ui/owner/review/PhotoReviewScreen.kt` (50)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 196 | `13f` | `style = uxText(13f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta13.value` |
| 230 | `12f` | `Text("항목이 없어요.", style = uxText(12f, 400, UxColor.muted),` | `BottleMapTextSize.caption.value` |
| 304 | `17f` | `Text("메뉴 검수", style = uxText(17f, 700, letterSpacing = (-0.3).sp))` | `BottleMapTextSize.legacyTopBarTitle17.value` |
| 307 | `12f` | `Text("나중에 하기", style = uxText(12f, 750, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 322 | `10f` | `Text(label, style = uxText(10f, 400, UxColor.muted))` | `BottleMapTextSize.legacyMeta10.value` |
| 323 | `20f` | `Text(count.toString(), style = uxText(20f, 750))` | `BottleMapTextSize.legacyStatValue20.value` |
| 342 | `13f` | `Text("기본 잔 용량", style = uxText(13f, 750), modifier = Modifier.weight(…` | `BottleMapTextSize.legacyFieldLabel13.value` |
| 345 | `14f` | `…r-input"), placeholder = "예: 30", fontSize = 14f,` | `BottleMapTextSize.legacyInput14.value` |
| 348 | `12f` | `Text("ml", style = uxText(12f, 400, UxColor.sub))` | `BottleMapTextSize.caption.value` |
| 354 | `12f` | `style = uxText(12f, 750, UxColor.goldOn))` | `BottleMapTextSize.legacyButton12.value` |
| 373 | `15f` | `…(groupTitles.getValue(group), style = uxText(15f, 750))` | `BottleMapTextSize.legacySectionLabel15.value` |
| 375 | `11f` | `Text(count.toString(), style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta11.value` |
| 389 | `12f` | `Text("모두 확인했어요.", style = uxText(12f, 400, UxColor.sub), maxLines = 1)` | `BottleMapTextSize.caption.value` |
| 393 | `12f` | `Text("게시하기로 이동", style = uxText(12f, 700, UxColor.gold), maxLines = 1)` | `BottleMapTextSize.legacyButton12.value` |
| 413 | `15f` | `Text("게시하기", style = uxText(15f, 700), modifier = Modifier.padding…` | `BottleMapTextSize.legacySectionLabel15.value` |
| 415 | `11f` | `style = uxText(11f, 400, UxColor.muted))` | `BottleMapTextSize.legacyMeta11.value` |
| 431 | `15f` | `style = uxText(15f, 750, if (canSubmit) UxColor.goldO…` | `BottleMapTextSize.legacyButton15.value` |
| 435 | `12f` | `Text(draftProblem.orEmpty(), style = uxText(12f, 450, UxColor.error),` | `BottleMapTextSize.caption.value` |
| 439 | `11f` | `style = uxText(11f, 400, UxColor.muted))` | `BottleMapTextSize.legacyMeta11.value` |
| 441 | `12f` | `…> Text("기본 잔 용량을 저장하는 중이에요.", style = uxText(12f, 450, UxColor.muted))` | `BottleMapTextSize.caption.value` |
| 442 | `12f` | `…> Text("매장 기본 잔 용량을 입력해주세요.", style = uxText(12f, 400, UxColor.error, lineHeight = …` | `BottleMapTextSize.caption.value` |
| 445 | `11f` | `style = uxText(11f, 400, UxColor.muted), modifier = M…` | `BottleMapTextSize.legacyMeta11.value` |
| 486 | `21f` | `Text(title, style = uxText(21f, 700, serif = true), modifier = Mo…` | `BottleMapTextSize.legacySheetTitle21.value` |
| 487 | `13f` | `Text(body, style = uxText(13f, 400, UxColor.sub, lineHeight = 1.…` | `BottleMapTextSize.legacyMeta13.value` |
| 521 | `16f` | `…ne}번째 줄" else "${photo}번째 장", style = uxText(16f, 760),` | `BottleMapTextSize.legacyTopBarTitle16.value` |
| 534 | `11f` | `…ext("사진에서 메뉴 위치를 특정하지 못했어요.", style = uxText(11f, 400, UxColor.sub),` | `BottleMapTextSize.legacyMeta11.value` |
| 606 | `Color(0xFF263A30)` | `success -> androidx.compose.ui.graphics.Color(0xFF263A30)` | `BottleMapColors.legacyReviewResultSuccessBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF263A30)`) |
| 608 | `Color(0xFF3F3225)` | `…lure.UNKNOWN -> androidx.compose.ui.graphics.Color(0xFF3F3225)` | `BottleMapColors.legacyReviewResultWarningBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF3F3225)`) |
| 609 | `Color(0xFF3E2928)` | `else -> androidx.compose.ui.graphics.Color(0xFF3E2928)` | `BottleMapColors.legacyReviewResultErrorBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF3E2928)`) |
| 612 | `Color(0xFF456D55)` | `success -> androidx.compose.ui.graphics.Color(0xFF456D55)` | `BottleMapColors.legacyReviewResultSuccessBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF456D55)`) |
| 613 | `Color(0xFF725638)` | `…lure.UNKNOWN -> androidx.compose.ui.graphics.Color(0xFF725638)` | `BottleMapColors.legacyReviewResultWarningBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF725638)`) |
| 615 | `Color(0xFF78514D)` | `else -> androidx.compose.ui.graphics.Color(0xFF78514D)` | `BottleMapColors.legacyReviewResultErrorBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF78514D)`) |
| 640 | `25f` | `Text(title, style = uxText(25f, 760, lineHeight = 1.4f),` | `BottleMapTextSize.legacyHeroTitle25.value` |
| 642 | `14f` | `Text(description, style = uxText(14f, 400, UxColor.sub, lineHeight = 1.…` | `BottleMapTextSize.legacyBody14.value` |
| 645 | `12f` | `Text(message, style = uxText(12f, 500, UxColor.error, lineHeight = …` | `BottleMapTextSize.caption.value` |
| 658 | `11f` | `Text(name, style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta11.value` |
| 660 | `22f` | `…ext(values[index].toString(), style = uxText(22f, 750))` | `BottleMapTextSize.legacyStatValue22.value` |
| 666 | `12f` | `style = uxText(12f, 500, UxColor.sub),` | `BottleMapTextSize.caption.value` |
| 717 | `Color(0xFF3A2926)` | `…= if (critical) androidx.compose.ui.graphics.Color(0xFF3A2926)` | `BottleMapColors.legacyCriticalNoticeBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF3A2926)`) |
| 718 | `Color(0xFF362B21)` | `else androidx.compose.ui.graphics.Color(0xFF362B21)` | `BottleMapColors.legacyNoticeBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF362B21)`) |
| 719 | `Color(0xFF80514C)` | `…= if (critical) androidx.compose.ui.graphics.Color(0xFF80514C)` | `BottleMapColors.legacyCriticalNoticeBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF80514C)`) |
| 720 | `Color(0xFF6C5136)` | `else androidx.compose.ui.graphics.Color(0xFF6C5136)` | `BottleMapColors.legacyNoticeBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF6C5136)`) |
| 728 | `12f` | `…f (title != null) Text(title, style = uxText(12f, 760,` | `BottleMapTextSize.legacyNoticeTitle12.value` |
| 729 | `Color(0xFFF3D4AF)` | `…olor.error else androidx.compose.ui.graphics.Color(0xFFF3D4AF)))` | `BottleMapColors.legacyNoticeTitle` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFFF3D4AF)`) |
| 730 | `12f` | `Text(content, style = uxText(12f, 400,` | `BottleMapTextSize.caption.value` |
| 731 | `Color(0xFFFFD7D1)` | `if (critical) androidx.compose.ui.graphics.Color(0xFFFFD7D1)` | `BottleMapColors.legacyCriticalNoticeText` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFFFFD7D1)`) |
| 732 | `Color(0xFFF1D5B3)` | `else androidx.compose.ui.graphics.Color(0xFFF1D5B3), lineHeight = 1.7f))` | `BottleMapColors.legacyNoticeText` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFFF1D5B3)`) |
| 751 | `44f` | `Text("!", style = uxText(44f, 700, UxColor.error),` | `BottleMapTextSize.legacyGlyph44.value` |
| 755 | `25f` | `style = uxText(25f, 700, UxColor.text, serif = true),` | `BottleMapTextSize.legacyHeroTitle25.value` |
| 757 | `13f` | `Text(message, style = uxText(13f, 450, UxColor.sub),` | `BottleMapTextSize.legacyMeta13.value` |

#### `ui/owner/review/RealReviewSourceVisual.kt` (1)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 118 | `11f` | `style = uxText(11f, 400, UxColor.sub))` | `BottleMapTextSize.legacyMeta11.value` |

### Bundle 4: everything else (`ui/auth`, `ui/common`, ...)

5 files, 53 occurrences.

#### `ui/auth/AccountScreens.kt` (24)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 153 | `22.sp` | `fontSize=22.sp,lineHeight=30.sp,fontWeight=FontWe…` | `BottleMapTextSize.legacyHeroTitle22` |
| 156 | `14.sp` | `fontSize=14.sp,lineHeight=20.sp,color=P18Muted)` | `BottleMapTextSize.legacyBody14` |
| 158 | `22.sp` | `…user==null) Text("›",color=P18Muted,fontSize=22.sp)` | `BottleMapTextSize.legacyGlyph22` |
| 173 | `13.sp` | `color=P18Muted, fontSize=13.sp)` | `BottleMapTextSize.legacyMeta13` |
| 179 | `Color(0xFF2A2521)` | `.background(androidx.compose.ui.graphics.Color(0xFF2A2521),` | `BottleMapColors.legacyOwnerEntryCardBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF2A2521)`) |
| 181 | `Color(0xFF8C6C4A)` | `.border(1.dp,androidx.compose.ui.graphics.Color(0xFF8C6C4A),` | `BottleMapColors.legacyOwnerEntryCardBorder` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF8C6C4A)`) |
| 189 | `Color(0xFF5C4329)` | `.background(androidx.compose.ui.graphics.Color(0xFF5C4329),` | `BottleMapColors.legacyOwnerEntryIconBg` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF5C4329)`) |
| 194 | `17.sp` | `Text("내 매장 관리",color=P18Text,fontSize=17.sp,` | `BottleMapTextSize.legacyCardTitle17` |
| 196 | `14.sp` | `Text(subtitle,color=P18Muted,fontSize=14.sp)` | `BottleMapTextSize.legacyBody14` |
| 198 | `21.sp` | `Text("›",color=P18Muted,fontSize=21.sp)` | `BottleMapTextSize.legacyGlyph21` |
| 220 | `14.sp` | `Text("사용 기록 보내기",fontSize=14.sp,fontWeight=FontWeight.SemiBold,col…` | `BottleMapTextSize.label` |
| 221 | `11.sp` | `Text("앱 개선을 위한 오류·사용 기록이에요.",fontSize=11.sp,color=P18Muted)` | `BottleMapTextSize.legacyMeta11` |
| 227 | `Color(0xFF211A14)` | `.size(18.dp).background(if(usageEnabled)Color(0xFF211A14) else P18Muted,CircleShape))` | `BottleMapColors.onPrimary` |
| 235 | `15.sp` | `Text("사장님이신가요?",color=P18Muted,fontSize=15.sp)` | `BottleMapTextSize.legacyBody15` |
| 240 | `15.sp` | `Text("매장 등록하기",fontSize=15.sp,color=P18Gold,` | `BottleMapTextSize.legacyButton15` |
| 260 | `14.sp` | `Text(label,color=P18Text,fontSize=14.sp,fontWeight=FontWeight.SemiBold)` | `BottleMapTextSize.label` |
| 261 | `22.sp` | `Text("›",color=P18Muted,fontSize=22.sp)` | `BottleMapTextSize.legacyGlyph22` |
| 264 | `Color(0xFF3F3732)` | `.background(androidx.compose.ui.graphics.Color(0xFF3F3732)))` | `BottleMapColors.legacyAccountRowDivider` (replace the fully qualified `androidx.compose.ui.graphics.Color(0xFF3F3732)`) |
| 284 | `24.sp` | `…erialTheme.typography.headlineSmall,fontSize=24.sp,` | `BottleMapTextSize.screenTitle` |
| 290 | `Color(0xFFFFB4AB)` | `tint=Color(0xFFFFB4AB))` | `BottleMapColors.error` |
| 292 | `14.sp` | `fontSize=14.sp,lineHeight=21.sp,color=Color(0xFFF…` | `BottleMapTextSize.legacyError14` |
| 292 | `Color(0xFFFFB4AB)` | `fontSize=14.sp,lineHeight=21.sp,color=Color(0xFFFFB4AB))` | `BottleMapColors.error` |
| 310 | `15.sp` | `…isSigningOut) P18Muted else P18Text,fontSize=15.sp,` | `BottleMapTextSize.legacyButton15` |
| 326 | `18.sp` | `Text(title,color=P18Text,fontSize=18.sp,lineHeight=26.sp,` | `BottleMapTextSize.legacySheetTitle18` |

#### `ui/auth/GoogleSignInButton.kt` (6)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 163 | `Color(0xFFC99D6B)` | `containerColor = Color(0xFFC99D6B),` | `BottleMapColors.primary` |
| 164 | `Color(0xFF211A14)` | `contentColor = Color(0xFF211A14),` | `BottleMapColors.onPrimary` |
| 170 | `23.sp` | `Text("G",fontSize=23.sp,fontWeight=FontWeight.Bold,` | `BottleMapTextSize.legacyGoogleGlyph23` |
| 171 | `Color(0xFF4285F4)` | `color=Color(0xFF4285F4))` | `GoogleBrandColors.blue` |
| 172 | `16.sp` | `Text("Google 계정으로 계속",fontSize=16.sp,` | `BottleMapTextSize.legacyButton16` |
| 173 | `Color(0xFF211E1B)` | `fontWeight=FontWeight.SemiBold,color=Color(0xFF211E1B))` | `BottleMapColors.legacyOnPrimaryCanvas` |

#### `ui/auth/WelcomeScreens.kt` (10)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 122 | `28f` | `style = uxText(28f, 700, UxColor.text, 1.27f, serif =…` | `BottleMapTextSize.display.value` |
| 131 | `12f` | `Text("사장님이신가요?", style = uxText(12f, 400, UxColor.muted))` | `BottleMapTextSize.caption.value` |
| 134 | `12f` | `Text("매장 등록하기", style = uxText(12f, 700, UxColor.gold))` | `BottleMapTextSize.legacyButton12.value` |
| 149 | `11f` | `style = uxText(11f, 400, UxColor.muted),` | `BottleMapTextSize.legacyMeta11.value` |
| 157 | `11f` | `Text("개인정보처리방침", style = uxText(11f, 400, UxColor.sub),` | `BottleMapTextSize.legacyButton11.value` |
| 178 | `11f` | `Text(label, style = uxText(if(narrow) 11f else 12f, 500, UxColor.text))` | `BottleMapTextSize.legacyCheckLabel11.value` |
| 178 | `12f` | `…xt(label, style = uxText(if(narrow) 11f else 12f, 500, UxColor.text))` | `BottleMapTextSize.legacyCheckLabel12.value` |
| 186 | `12f` | `Text(message, style = uxText(12f, 400, UxColor.error))` | `BottleMapTextSize.caption.value` |
| 210 | `17f` | `Text("로그인", style = uxText(17f, 750, letterSpacing = (-0.45).sp))` | `BottleMapTextSize.legacyTopBarTitle17.value` |
| 222 | `23f` | `Text(title, style = uxText(23f, 700, lineHeight = 1.4f, serif = t…` | `BottleMapTextSize.legacyHeroTitle23.value` |

#### `ui/common/MinimalUxKit.kt` (9)

Local palette `UxColor`: Keep `object UxColor` and its member names. Change each literal member to a getter that points to the token, for example `val toastBg get() = BottleMapColors.legacyToastBg`. The palette members (`bg`, `gold`, ...) already point to BottleMapPalette and may stay or point to the same-named BottleMapColors roles.

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 54 | `Color(0xFFD9AD7D)` | `val goldHover = Color(0xFFD9AD7D)` | `BottleMapColors.legacyPrimaryHover` |
| 55 | `Color(0xFF483829)` | `val toastBg = Color(0xFF483829)` | `BottleMapColors.legacyToastBg` |
| 56 | `Color(0xFF8D6A4B)` | `val toastBorder = Color(0xFF8D6A4B)` | `BottleMapColors.legacyToastBorder` |
| 57 | `Color(0xFFF3E3CE)` | `val toastText = Color(0xFFF3E3CE)` | `BottleMapColors.legacyToastText` |
| 58 | `Color(0xFF49312E)` | `val alertBg = Color(0xFF49312E)` | `BottleMapColors.legacyAlertBg` |
| 59 | `Color(0xFF795149)` | `val alertBorder = Color(0xFF795149)` | `BottleMapColors.legacyAlertBorder` |
| 100 | `15f` | `Text(text, style = uxText(15f, 750, UxColor.goldOn))` | `BottleMapTextSize.legacyButton15.value` |
| 115 | `15f` | `Text(text, style = uxText(15f, 750, UxColor.text))` | `BottleMapTextSize.legacyButton15.value` |
| 130 | `12f` | `Text(message, style = uxText(12f, 400, UxColor.toastText))` | `BottleMapTextSize.caption.value` |

#### `ui/common/OwnerBottomConfirmSheet.kt` (4)

| Line | Literal | Context | Replace with |
|---:|---|---|---|
| 54 | `Color.Black` | `scrimColor = Color.Black.copy(alpha = 0.65f),` | `BottleMapColors.scrim` (keep `.copy(alpha = 0.65f)`) |
| 70 | `21f` | `Text(title, style = uxText(21f, 700, serif = true),` | `BottleMapTextSize.legacySheetTitle21.value` |
| 73 | `13f` | `Text(message, style = uxText(13f, 400, UxColor.sub, lineHeight = 1.…` | `BottleMapTextSize.legacyMeta13.value` |
| 78 | `13f` | `Text(error, style = uxText(13f, 400, UxColor.error),` | `BottleMapTextSize.legacyError13.value` |
