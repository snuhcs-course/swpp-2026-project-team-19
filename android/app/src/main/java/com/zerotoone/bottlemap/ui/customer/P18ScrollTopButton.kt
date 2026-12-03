package com.zerotoone.bottlemap.ui.customer

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import kotlinx.coroutines.launch

/**
 * Shared fixed overlay for Customer detail and Owner customer preview.
 * Kept out of verticalScroll so it never moves with menu content.
 * 48dp touch target. #241: raised-surface disk with a 1dp outline ring so it stands out
 * from the page, and the centered amber (primary) upward chevron.
 */
@Composable
internal fun P18ScrollTopButton(
    scroll: ScrollState,
    modifier: Modifier=Modifier,
    emphasized: Boolean = false,
) {
    if(scroll.value<=0) return
    val scope=rememberCoroutineScope()
    Box(modifier.size(48.dp)
        .background(BottleMapColors.legacyScrollTopButtonBg,CircleShape)
        .border(if (emphasized) 2.dp else 1.dp,
            if (emphasized) P18Gold else BottleMapColors.scrollTopButtonBorder, CircleShape)
        .clickable { scope.launch { scroll.animateScrollTo(0) } }
        .semantics { contentDescription="페이지 맨 위로 이동" }
        .testTag("customer-preview-scroll-top"),
        contentAlignment=Alignment.Center) {
        P18DetailCategoryChevron(open=true)
    }
}
