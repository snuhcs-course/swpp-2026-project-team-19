
package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.common.KoreanWordWrap
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import com.zerotoone.bottlemap.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.data.Repositories
import com.zerotoone.bottlemap.network.PopularProductDto
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import com.zerotoone.bottlemap.ui.theme.BottleMapTypeScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

internal sealed interface P18PopularState {
    data object Loading: P18PopularState
    data class Ready(val items: List<PopularProductDto>): P18PopularState
    data object Error: P18PopularState
}

/** Missing popular data is not equivalent to hiding the entire home section. */
internal fun p18PopularPlaceholder(state: P18PopularState): String? = when(state) {
    P18PopularState.Loading -> "인기 위스키를 불러오고 있어요."
    is P18PopularState.Ready -> if(state.items.isEmpty())
        "아직 표시할 인기 위스키가 없어요." else null
    P18PopularState.Error -> null // Retry is already rendered separately.
}

/** Live §3.17 popular API, isolated failure cannot block the home screen. */
internal class P18PopularViewModel(
    private val repository:CustomerDiscoverySource=Repositories.customer,
): ViewModel() {
    private val mutable = MutableStateFlow<P18PopularState>(P18PopularState.Loading)
    val state = mutable.asStateFlow()
    private var initialized = false
    fun load(force: Boolean = false) {
        if (initialized && !force) return
        initialized = true
        mutable.value = P18PopularState.Loading
        viewModelScope.launch {
            try {
                mutable.value = P18PopularState.Ready(
                    repository.popularProducts(limit=10).items)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { mutable.value = P18PopularState.Error }
        }
    }
}

private const val RECENT_KEY = "customer-p18-recent-v1"
internal fun readP18Recents(context: Context): List<String> = runCatching {
    val raw = context.getSharedPreferences("bottlemap-search-history", Context.MODE_PRIVATE)
        .getString(RECENT_KEY, "[]").orEmpty()
    val array = JSONArray(raw)
    (0 until array.length()).map { array.getString(it) }
        .filter { it.isNotBlank() && it.length <= 100 }.distinct().take(8)
}.getOrDefault(emptyList())

internal fun rememberP18Search(context: Context, input: String): List<String> {
    val normalized = input.trim().take(100)
    if (normalized.isBlank()) return readP18Recents(context)
    val next = (listOf(normalized) + readP18Recents(context).filterNot { it == normalized }).take(8)
    val json = JSONArray().apply { next.forEach { put(it) } }.toString()
    context.getSharedPreferences("bottlemap-search-history", Context.MODE_PRIVATE)
        .edit().putString(RECENT_KEY,json).apply()
    return next
}

/** UAT 4.1: validation happens before navigation and never records an invalid search. */
internal fun customerHomeSearchError(query: String): String? {
    val normalized = query.trim()
    return when {
        normalized.isEmpty() -> "검색어를 입력해 주세요."
        normalized.length > 100 -> "검색어는 100자까지 입력할 수 있어요."
        normalized.none(Char::isLetterOrDigit) ->
            "검색할 수 있는 문자가 없습니다. 제품명을 입력해 주세요."
        else -> null
    }
}

internal fun clearP18Recents(context: Context) {
    context.getSharedPreferences("bottlemap-search-history", Context.MODE_PRIVATE)
        .edit().remove(RECENT_KEY).apply()
}

@Composable
internal fun CustomerP18Home(
    onSearch: (String, String) -> Unit,
    onPopular: (String) -> Unit,
    // Null when the 내 정보 bottom tab replaces the header account entry (UX v18).
    onAccount: (() -> Unit)?,
    onMap: () -> Unit,
    refreshAfterMissingProduct:Boolean=false,
    onMissingProductRefreshConsumed:()->Unit={},
    popularViewModel: P18PopularViewModel = viewModel(),
    showSearchExamples: Boolean = true,
    onClearRecents: () -> Unit = {},
    // Warms the active-bar list so 지도로 보기 shows its pins at once. No-op in tests.
    onPrefetchMap: () -> Unit = {},
) {
    val context = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    // Stage 5: the validation message sits under the search field and stays until the query
    // changes (it was a top toast that vanished after 2.5s, far from where the user looks).
    // The nonce lets the same message be announced again on a second tap.
    var searchNotice by remember { mutableStateOf<Pair<Long, String>?>(null) }
    // Home must always show an empty query after returning from any other route.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                search = ""
                searchNotice = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var recent by remember { mutableStateOf(readP18Recents(context)) }
    val popular by popularViewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(popularViewModel) { popularViewModel.load() }
    LaunchedEffect(Unit) { onPrefetchMap() }
    // Only a previously displayed popular product that became inactive forces
    // a refresh; ordinary Home re-entry must NOT blank or reload the cards.
    LaunchedEffect(refreshAfterMissingProduct) {
        if(refreshAfterMissingProduct) {
            onMissingProductRefreshConsumed()
            popularViewModel.load(force=true)
        }
    }
    fun launch(term: String, source: String) {
        val trimmed = term.trim()
        customerHomeSearchError(trimmed)?.let {
            searchNotice = System.nanoTime() to it
            return
        }
        searchNotice = null
        recent = rememberP18Search(context,trimmed)
        onSearch(trimmed,source)
    }
    Box(Modifier.fillMaxSize().background(P18Bg)) {
    Column(Modifier.fillMaxSize().testTag("customer-home")) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp,end=8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Image(
                    painter = painterResource(R.drawable.bottlemap_welcome_pin),
                    contentDescription = null,
                    modifier = Modifier.size(width = 23.dp, height = 30.dp)
                        .testTag("customer-home-pin"),
                    contentScale = ContentScale.Fit,
                )
                Text("BottleMap", style = MaterialTheme.typography.headlineSmall,
                    fontSize = BottleMapTextSize.legacyBrandWordmark18, fontWeight = FontWeight.Bold, color = P18Gold)
            }
            if (onAccount != null) Box(Modifier.size(48.dp).clickable(onClick=onAccount)
                .testTag("customer-account-entry"), contentAlignment=Alignment.Center) {
                BmIcon(BmIconId.ACCOUNT,"마이페이지",Modifier.size(24.dp),tint=P18Text)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(top=8.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(24.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp),
                verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Text("어떤 위스키를\n마실까요?",
                    style=MaterialTheme.typography.headlineSmall,
                    fontSize=BottleMapTextSize.screenTitle,lineHeight=32.sp,color=P18Text)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    P18SearchField(search, { search = it; searchNotice = null },
                        { launch(search, "input") }, modifier = Modifier.fillMaxWidth())
                    searchNotice?.let { (_, message) ->
                        Text(message, color = BottleMapColors.error,
                            fontSize = BottleMapTextSize.caption,
                            lineHeight = BottleMapTypeScale.captionLineHeight,
                            modifier = Modifier.padding(start = 4.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .testTag("customer-home-search-error"))
                    }
                }
            }
            if (recent.isNotEmpty() || showSearchExamples) Column(Modifier.fillMaxWidth(),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (recent.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=8.dp).heightIn(min=40.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("최근 검색",fontSize=BottleMapTextSize.legacySectionLabel14,color=P18Muted)
                        TextButton(onClick = {
                            clearP18Recents(context)
                            recent = emptyList()
                            onClearRecents()
                        }) {
                            Text("모두 지우기",fontSize=BottleMapTextSize.legacyButton13,color=P18Muted)
                        }
                    }
                } else {
                    Text("이렇게 찾아보세요",Modifier.padding(horizontal=20.dp),
                        fontSize=BottleMapTextSize.legacySectionLabel14,color=P18Muted)
                }
                // Stage 5: padding inside the scroll, so chips run to the screen edge.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal=20.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    val examples = if (recent.isEmpty()) listOf("글렌피딕","Glenfiddich 12") else recent.take(3)
                    examples.forEach { term ->
                        // 40dp pill, 48dp touch area reserved around it.
                        Box(Modifier.minimumInteractiveComponentSize().height(40.dp)
                            .background(if(recent.isEmpty())P18Bg else P18Surface,
                                RoundedCornerShape(20.dp))
                            .border(1.dp,if(recent.isEmpty())BottleMapColors.outline else P18Line,
                                RoundedCornerShape(20.dp))
                            .clickable {launch(term,if(recent.isEmpty())"input" else "recent")}
                            .padding(horizontal=14.dp),
                            contentAlignment=Alignment.Center) {
                            Text(term,color=P18Text,fontSize=BottleMapTextSize.label,fontWeight=FontWeight.Medium,
                                maxLines=1)
                        }
                    }
                }
            }
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                val items=(popular as? P18PopularState.Ready)?.items.orEmpty()
                if (items.isNotEmpty()) {
                    Text("요즘 많이 찾는 위스키",
                        Modifier.padding(horizontal=20.dp),fontSize=BottleMapTextSize.legacySectionTitle16,
                        fontWeight=FontWeight.SemiBold,color=P18Text)
                    // Stage 5: IntrinsicSize.Max keeps every card as tall as the tallest one.
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal=20.dp).height(IntrinsicSize.Max),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        items.forEach { product ->
                            // #246: a little wider so common names fit on their one line.
                            Column(Modifier.width(136.dp).heightIn(min=160.dp).fillMaxHeight()
                                .background(P18Surface,RoundedCornerShape(16.dp))
                                .clickable { onPopular(product.productId) }
                                .testTag("customer-popular-${product.productId}")
                                .padding(start=12.dp,end=12.dp,top=14.dp,bottom=12.dp),
                                horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                P18Bottle(product.brandName)
                                Column(horizontalAlignment=Alignment.CenterHorizontally,
                                    verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                    Text(product.displayName,color=P18Text,fontSize=BottleMapTextSize.legacyCardTitle14,
                                        lineHeight=20.sp,fontWeight=FontWeight.SemiBold,
                                        maxLines=1,overflow=TextOverflow.Ellipsis,
                                        textAlign=TextAlign.Center)
                                    Text("매장 ${product.barCount}곳",color=P18Muted,
                                        fontSize=BottleMapTextSize.caption,lineHeight=18.sp,
                                        textAlign=TextAlign.Center)
                                }
                            }
                        }
                    }
                } else if (popular is P18PopularState.Error) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp),
                        horizontalArrangement=Arrangement.SpaceBetween,
                        verticalAlignment=Alignment.CenterVertically) {
                        Text("요즘 많이 찾는 위스키",color=P18Muted,fontSize=BottleMapTextSize.legacySectionTitle16)
                        TextButton(onClick={popularViewModel.load(force=true)}) {
                            Text("다시 시도",color=P18Gold)
                        }
                    }
                } else {
                    // Loading/empty only: preserve the accepted successful cards.
                    Text("요즘 많이 찾는 위스키",Modifier.padding(horizontal=20.dp),
                        color=P18Muted,fontSize=BottleMapTextSize.legacySectionTitle16)
                    Text(requireNotNull(p18PopularPlaceholder(popular)),
                        Modifier.padding(horizontal=20.dp)
                            .testTag("customer-popular-placeholder"),
                        color=P18Muted,fontSize=BottleMapTextSize.legacyMeta13)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=20.dp)
                .heightIn(min=72.dp).background(P18Surface,RoundedCornerShape(16.dp))
                .clickable(onClick=onMap).testTag("customer-home-map")
                .padding(horizontal=16.dp,vertical=12.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).background(P18Elevated,RoundedCornerShape(12.dp)),
                    contentAlignment=Alignment.Center) {
                    BmIcon(BmIconId.MAP,null,Modifier.size(24.dp),tint=P18Gold)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text("지도로 보기",color=P18Text,fontSize=BottleMapTextSize.cardTitle,
                        fontWeight=FontWeight.SemiBold)
                    Text("지도를 움직여 매장과 메뉴를 찾아요",color=P18Muted,
                        fontSize=BottleMapTextSize.legacyMeta13,lineHeight=20.sp)
                }
                Text("›",fontSize=BottleMapTextSize.legacyGlyph22,color=P18Muted)
            }
        }
    }
    }
}
