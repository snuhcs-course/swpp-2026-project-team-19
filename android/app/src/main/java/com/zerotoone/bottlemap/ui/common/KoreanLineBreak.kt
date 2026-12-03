package com.zerotoone.bottlemap.ui.common

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak

/**
 * Stage 5: wraps Korean names between words ("맥캘란 12년 / 셰리 오크") rather than inside one
 * ("셰 / 리 오크"). Phrase breaking needs the Korean locale on the text; Android 13+ applies it,
 * older versions fall back to the default breaking.
 */
val KoreanWordWrap: TextStyle = TextStyle(
    localeList = LocaleList("ko-KR"),
    lineBreak = LineBreak(
        strategy = LineBreak.Strategy.Balanced,
        strictness = LineBreak.Strictness.Normal,
        wordBreak = LineBreak.WordBreak.Phrase,
    ),
)
