
package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerotoone.bottlemap.data.MapBar
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.network.BarOperatingExceptionDto
import com.zerotoone.bottlemap.network.BarWeeklyHoursDto
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.data.CustomerRepository
import com.zerotoone.bottlemap.network.BottleMapApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

private val KST=ZoneId.of("Asia/Seoul")
/** Bar-local text search only: tolerate spacing and hyphen differences.
 * Embedding/catalog matching remains a separate server-owned search path.
 */
internal fun barMenuMatchesQuery(name: String, brand: String?, query: String): Boolean {
    fun canonical(s: String): String =
        s.lowercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '-' }
    val needle = canonical(query)
    // Blank filter shows everything; a nonblank token stripped to empty (---)
    // must NOT accidentally match every row.
    return (needle.isEmpty() && query.isBlank()) ||
        (needle.isNotEmpty() && (canonical(name).contains(needle) ||
            canonical(brand.orEmpty()).contains(needle)))
}


/** A menu-local miss may require the public catalog alias search (§3.10.5). */
internal fun barAliasLookupNeeded(query: String, hasLocalMatch: Boolean): Boolean =
    query.isNotBlank() && query.any(Char::isLetterOrDigit) && !hasLocalMatch

/** The bar-detail search has the same nonsearchable-query guard as search home.
 * A deterministic invalid query should not be labelled a network failure. */
internal fun barAliasLocalValidation(query: String): String? = when {
    query.trim().length > 100 -> "검색어는 100자 이내로 입력해 주세요."
    query.isNotBlank() && query.none(Char::isLetterOrDigit) ->
        "검색할 수 있는 문자가 없어요. 검색어를 다시 입력해 주세요."
    else -> null
}

internal fun barAliasServerValidation(error: BottleMapApiException): String? {
    if (error.httpStatus != 422) return null
    return when (error.fieldErrors.firstOrNull { it.path == "query" }?.code) {
        "NOT_SEARCHABLE" -> "검색할 수 있는 문자가 없어요. 검색어를 다시 입력해 주세요."
        "STRING_TOO_LONG" -> "검색어는 100자 이내로 입력해 주세요."
        "BLANK" -> "검색어를 입력해 주세요."
        else -> null
    }
}

/** Keep outcomes query-scoped so stale errors/results never appear for new input. */
internal data class BarAliasLookupState(
    val query: String = "",
    val loading: Boolean = false,
    val failed: Boolean = false,
    val validationMessage: String? = null,
    val productIds: Set<String> = emptySet(),
)

internal fun queryScopedBarAlias(state: BarAliasLookupState, query: String): BarAliasLookupState? =
    state.takeIf { it.query.isNotEmpty() && it.query == query.trim() }

/** A real empty result must wait until alias lookup finishes; never show it
 * during debouncing, validation, network failure, or on an empty bar menu. */
internal fun barMenuSearchHasNoResults(
    query: String,
    hasPublishedItems: Boolean,
    hasMatches: Boolean,
    validationMessage: String?,
    alias: BarAliasLookupState?,
): Boolean = query.isNotBlank() && hasPublishedItems && !hasMatches &&
    validationMessage == null && alias != null && alias.query == query.trim() &&
    !alias.loading && !alias.failed && alias.validationMessage == null

internal data class P18BusinessStatus(val text:String,val next:String?=null,
    val note:String?=null, val open:Boolean=false)

/** True when [date] (Seoul calendar date) lies inside the exception's inclusive range. */
private fun p18ExceptionCovers(exception:BarOperatingExceptionDto?,date:LocalDate):Boolean =
    exception!=null && runCatching{date>=LocalDate.parse(exception.startDate) &&
        date<=LocalDate.parse(exception.endDate)}.getOrDefault(false)

/**
 * Opening interval (open to close, close < open means it ends after midnight) of one Seoul
 * date: a custom-hours exception replaces the weekly hours, any other covering exception
 * closes the day, and a closed, missing or unparsable weekly entry means no opening.
 */
private fun p18EffectiveHours(
    hours:List<BarWeeklyHoursDto>, exception:BarOperatingExceptionDto?, date:LocalDate,
):Pair<LocalTime,LocalTime>? {
    if(p18ExceptionCovers(exception,date) && exception!=null) {
        if(exception.kind!="custom_hours")return null
        return runCatching {LocalTime.parse(requireNotNull(exception.openTime)) to
            LocalTime.parse(requireNotNull(exception.closeTime))}.getOrNull()
    }
    val item=hours.firstOrNull{it.dayOfWeek==date.dayOfWeek.value}
    if(item==null || item.closed)return null
    return runCatching {LocalTime.parse(requireNotNull(item.openTime)) to
        LocalTime.parse(requireNotNull(item.closeTime))}.getOrNull()
}

private val P18FullWeekdays=listOf("월요일","화요일","수요일","목요일","금요일","토요일","일요일")

/**
 * #240: when a bar is closed, the next opening within the coming 7 days (today included) as
 * "오늘 18:00 오픈", "내일 19:00 오픈" or, 2 to 6 days ahead, "수요일 18:00 오픈". Computed only
 * from the published weekly hours and the current operating exception (no API change).
 * Null when nothing opens within that window or the hours are unknown.
 */
internal fun p18NextOpening(
    hours:List<BarWeeklyHoursDto>, exception:BarOperatingExceptionDto?, at:ZonedDateTime,
):String? {
    val local=at.withZoneSameInstant(KST)
    val today=local.toLocalDate()
    val now=local.toLocalTime()
    for(offset in 0..6) {
        val date=today.plusDays(offset.toLong())
        val open=p18EffectiveHours(hours,exception,date)?.first ?: continue
        // Today's opening only counts while it is still ahead.
        if(offset==0 && open<=now) continue
        val time=String.format(Locale.ROOT,"%02d:%02d",open.hour,open.minute)
        return when(offset) {
            0->"오늘 $time 오픈"
            1->"내일 $time 오픈"
            else->"${P18FullWeekdays[date.dayOfWeek.value-1]} $time 오픈"
        }
    }
    return null
}

/** API §3.15.5: include overnight carryover and current operating exceptions. */
internal fun p18BusinessStatus(
    hours:List<BarWeeklyHoursDto>, exception:BarOperatingExceptionDto?,
    at:ZonedDateTime,
):P18BusinessStatus {
    val day=at.withZoneSameInstant(KST).toLocalDate()
    val now=at.withZoneSameInstant(KST).toLocalTime()
    val prev=day.minusDays(1)
    fun covered(date:LocalDate):Boolean = p18ExceptionCovers(exception,date)
    fun effective(date:LocalDate):Pair<LocalTime,LocalTime>? =
        p18EffectiveHours(hours,exception,date)
    val old=effective(prev)
    // Yesterday's exception note carries into today only while its actual
    // overnight custom-hours interval is still active, not for closures.
    val overnightExceptionStillActive=covered(prev) &&
        exception?.kind=="custom_hours" &&
        old!=null && old.second<old.first && now<old.second
    val note=if(covered(day) || overnightExceptionStillActive)
        exception?.note else null
    if(covered(day) && exception?.kind!="custom_hours")
        return P18BusinessStatus("임시 휴무",p18NextOpening(hours,exception,at),note=note)
    if(old!=null && old.second<old.first && now<old.second)
        return P18BusinessStatus("영업 중","종료 ${old.second}",note,true)
    val current=effective(day)
    if(current!=null && now>=current.first &&
        (current.second<current.first || now<current.second))
        return P18BusinessStatus("영업 중",
            (if(current.second<current.first)"익일 " else "")+
                current.second.toString()+" 종료",note,true)
    val available=covered(day) && exception?.kind=="custom_hours" ||
        hours.any {it.dayOfWeek==day.dayOfWeek.value}
    // Unknown hours keep today's text; a closed bar shows its next opening when known.
    return if(available) P18BusinessStatus("영업 종료",p18NextOpening(hours,exception,at),note=note)
    else P18BusinessStatus("영업시간 정보 없음",note=note)
}

@Composable
internal fun P18RemoteBarPhoto(url:String?,modifier:Modifier=Modifier,
    contentScale:ContentScale=ContentScale.Crop) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,url) {
        value=if(url.isNullOrBlank())null else withContext(Dispatchers.IO) {
            runCatching {
                val connection=URL(url).openConnection()
                connection.connectTimeout=10000
                connection.readTimeout=10000
                connection.getInputStream().use {stream->
                    BitmapFactory.decodeStream(stream,null,BitmapFactory.Options().apply {
                        inSampleSize=2
                    })?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    if(bitmap!=null) Image(requireNotNull(bitmap),null,
        modifier=modifier,contentScale=contentScale)
    else Box(modifier.background(P18Soft),contentAlignment=Alignment.Center) {
        BmIcon(BmIconId.BAR,"매장 사진 없음",Modifier.size(32.dp),tint=P18Muted)
    }
}

/** Null route highlight must not match a product-less (null productId) row. */
internal fun p18HighlightedCategory(
    items: List<BarMenuItemUiModel>, highlightProductId: String?,
): String? = highlightProductId?.let { id ->
    items.firstOrNull { it.productId == id }?.category
}

/**
 * Customer bar detail, final design 시안 14: the bar's name and status stay on top, and under
 * them two tabs. 메뉴 divides the menu by type (CustomerP18MenuTabs.kt); 매장 정보 is the photo,
 * description, hours, address and phone the screen always had.
 */
@Composable
internal fun CustomerP18BarDetail(
    bar:BarDetailUiModel,
    empty:EmptyMenuReason?,
    onBack:()->Unit,
    highlightProductId:String?,
    now:()->ZonedDateTime={ZonedDateTime.now(KST)},
    // Stage 5: "전화" opens the dialer. Returns false when no app can dial (tablets), and the
    // number panel with its copy button opens instead.
    dial:((String)->Boolean)?=null,
) {
    val context=LocalContext.current
    val scroll=rememberScrollState()
    val anchorPx=with(LocalDensity.current){190.dp.roundToPx()}
    var highlightTarget by remember(bar.barId,highlightProductId) {
        mutableIntStateOf(-1)
    }
    LaunchedEffect(highlightTarget) {
        if(highlightProductId!=null && highlightTarget>=0)
            scroll.animateScrollTo(highlightTarget)
    }
    var infoTab by rememberSaveable(bar.barId) {mutableStateOf(false)}
    // A visit from a product search opens that product's type as a list, so the found row can
    // be scrolled to and marked. Any other visit starts on the back bar.
    val searched=p18HighlightedCategory(bar.items,highlightProductId)!=null
    var menuTab by rememberSaveable(bar.barId,highlightProductId) {
        mutableStateOf(p18InitialMenuTab(bar.items,highlightProductId))
    }
    var shelfMode by rememberSaveable(bar.barId,highlightProductId) {mutableStateOf(!searched)}
    var opened by remember(bar.barId) {mutableStateOf<BarMenuItemUiModel?>(null)}
    var menuQuery by rememberSaveable(bar.barId) {mutableStateOf("")}
    var aliasLookup by remember(bar.barId) { mutableStateOf(BarAliasLookupState()) }
    var aliasRetryNonce by remember(bar.barId) { mutableIntStateOf(0) }
    val tabItems=bar.items.filter { p18MenuTab(it)==menuTab }
    val listShown=!p18TabHasShelves(menuTab) || !shelfMode
    // The search field belongs to the list of a bottle tab; elsewhere no query applies.
    val searchShown=p18TabHasShelves(menuTab) && !shelfMode
    val activeQuery=if(searchShown) menuQuery else ""
    // A local miss may be an alias. Keep the existing public catalog API,
    // but distinguish a failed request from a genuine empty search result.
    LaunchedEffect(bar.barId, activeQuery, menuTab, aliasRetryNonce) {
        aliasLookup = BarAliasLookupState()
        val query = activeQuery.trim()
        barAliasLocalValidation(query)?.let { message ->
            aliasLookup = BarAliasLookupState(query = query, validationMessage = message)
            return@LaunchedEffect
        }
        val hasLocalMatch = tabItems.any {
            barMenuMatchesQuery(it.menuDisplayName, it.brandName, query)
        }
        if (!barAliasLookupNeeded(query, hasLocalMatch)) return@LaunchedEffect
        delay(350)
        aliasLookup = BarAliasLookupState(query = query, loading = true)
        try {
            val result = CustomerRepository().searchProduct(
                query = query, productId = null, source = "input")
            val ids = result.matchedProducts.map { it.productId }.toSet() +
                result.items.filter { it.barId == bar.barId }.map { it.productId }
            aliasLookup = BarAliasLookupState(query = query, productIds = ids)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BottleMapApiException) {
            val validation = barAliasServerValidation(error)
            aliasLookup = BarAliasLookupState(query = query,
                failed = validation == null, validationMessage = validation)
        } catch (_: Exception) {
            aliasLookup = BarAliasLookupState(query = query, failed = true)
        }
    }
    var at by remember {mutableStateOf(now())}
    LaunchedEffect(bar.barId) { while(true) { at=now();delay(30000) } }
    val open=p18BusinessStatus(bar.weeklyHours,bar.operatingException,at)
    opened?.let { item -> P18MenuItemSheet(item,at) { opened=null } }
    Box(Modifier.fillMaxSize().background(P18Bg).testTag("customer-bar-detail")) {
      Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(start=8.dp,end=20.dp),
            verticalAlignment=Alignment.CenterVertically) {
            P18Back(onBack)
            Column(Modifier.weight(1f).padding(start=4.dp)) {
                Text(bar.name,fontSize=18.sp,lineHeight=24.sp,
                    fontFamily=MaterialTheme.typography.headlineSmall.fontFamily,
                    fontWeight=FontWeight.Bold,color=P18Text,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(open.text,color=if(open.open)BottleMapColors.success else P18Muted,
                        fontSize=11.sp,fontWeight=FontWeight.Bold)
                    open.next?.let {Text("· $it",fontSize=11.sp,color=P18Muted)}
                }
            }
        }
        P18DetailTabs(menuCount=bar.items.size,infoSelected=infoTab) { infoTab=it }
        if(infoTab) P18StoreInfoTab(bar,open,dial ?: { number -> p18OpenDialer(context,number) })
        else Column(Modifier.fillMaxSize().verticalScroll(scroll)
            // Audit P1: keep the last menu row clear of the scroll-to-top button (18dp + 48dp + gap).
            .padding(start=16.dp,end=16.dp,top=12.dp,bottom=84.dp)
            .testTag("customer-menu-tab"),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            P18MenuTypeChips(p18TabCounts(bar.items),menuTab) { menuTab=it }
            Row(Modifier.fillMaxWidth().heightIn(min=36.dp),
                horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Text(bar.menuUpdatedText.orEmpty(),color=P18Muted,fontSize=11.sp)
                if(p18TabHasShelves(menuTab) && tabItems.isNotEmpty())
                    P18MenuModeToggle(shelfMode) { shelfMode=it }
            }
            if(searchShown) P18SearchField(menuQuery,{menuQuery=it},{},
                placeholder="메뉴 검색",modifier=Modifier.fillMaxWidth().height(48.dp),
                focused=false)
            // Only render outcomes for the current query. Local invalid text
            // is detected immediately (no debounced request or stale flicker).
            val queryScopedAlias = queryScopedBarAlias(aliasLookup, activeQuery)
            val validationText = barAliasLocalValidation(activeQuery)
                ?: queryScopedAlias?.validationMessage
            if (queryScopedAlias?.loading == true && validationText == null) {
                Row(Modifier.fillMaxWidth().testTag("customer-bar-alias-loading"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(16.dp),
                        strokeWidth = 2.dp, color = P18Gold)
                    Spacer(Modifier.width(8.dp))
                    Text("메뉴를 검색하고 있어요.", color = P18Muted, fontSize = 12.sp)
                }
            }
            if (validationText != null) {
                Text(validationText, color = P18Muted, fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        .testTag("customer-bar-alias-validation"))
            }
            if (queryScopedAlias?.failed == true && validationText == null) {
                Column(Modifier.fillMaxWidth().testTag("customer-bar-alias-error"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("검색 결과를 불러오지 못했어요. 인터넷 연결을 확인해 주세요.",
                        color = P18Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { aliasRetryNonce++ },
                        border = BorderStroke(1.dp, P18Gold),
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = P18Gold),
                        modifier = Modifier.heightIn(min = 44.dp)
                            .testTag("customer-bar-alias-retry")) {
                        Text("다시 시도", fontSize = 13.sp)
                    }
                }
            }
            if(empty!=null) Text(if(empty==EmptyMenuReason.NO_PUBLISHED_MENU)
                "등록된 메뉴가 없습니다" else "현재 판매 중인 메뉴가 없습니다",
                modifier=Modifier.fillMaxWidth().padding(16.dp),
                color=P18Muted,textAlign=TextAlign.Center)
            else if(tabItems.isEmpty()) Text("${menuTab.title} 메뉴가 없어요",
                modifier=Modifier.fillMaxWidth().padding(16.dp)
                    .testTag("customer-menu-tab-empty"),
                color=P18Muted,fontSize=13.sp,textAlign=TextAlign.Center)
            val filtered=tabItems.filter {
                validationText == null && (
                barMenuMatchesQuery(it.menuDisplayName,it.brandName,activeQuery) ||
                    (activeQuery.isNotBlank() &&
                        queryScopedAlias != null && !queryScopedAlias.failed &&
                        !queryScopedAlias.loading &&
                        it.productId != null && it.productId in queryScopedAlias.productIds))
            }
            if (barMenuSearchHasNoResults(
                    activeQuery, empty == null && tabItems.isNotEmpty(),
                    filtered.isNotEmpty(), validationText, queryScopedAlias)) {
                Text("검색 결과가 없어요.",
                    color = P18Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        .testTag("customer-bar-menu-no-results"))
            }
            when {
                filtered.isEmpty() -> Unit
                menuTab==P18MenuTab.COCKTAIL -> P18CocktailBlocks(filtered,at)
                menuTab==P18MenuTab.FOOD -> P18FoodBoard(filtered,at)
                !listShown -> P18BackBar(p18Shelves(menuTab,filtered)) { opened=it }
                else -> P18MenuList(menuTab,filtered,highlightProductId,at) { y ->
                    if(highlightTarget<0)
                        highlightTarget=(scroll.value+y-anchorPx).coerceAtLeast(0)
                }
            }
        }
      }
      if(!infoTab) P18ScrollTopButton(scroll,Modifier.align(Alignment.BottomEnd)
          .padding(end=16.dp,bottom=18.dp))
    }
}

/** 매장 정보: the photo, description, tags, hours, address and phone of the screen before the tabs. */
@Composable
private fun P18StoreInfoTab(bar:BarDetailUiModel,open:P18BusinessStatus,dial:(String)->Boolean) {
    val clipboard=LocalClipboardManager.current
    var photoIndex by rememberSaveable(bar.barId) {mutableIntStateOf(0)}
    var photoFull by rememberSaveable {mutableStateOf(false)}
    // Owner customer-preview uses one exclusive panel: hours | address | phone.
    var expanded by rememberSaveable(bar.barId) {mutableStateOf("")}
    val photos=bar.photos
    val selectedPhoto=photos.getOrNull(if(photos.isEmpty())0 else photoIndex.mod(photos.size))
    if(photoFull && selectedPhoto!=null) Dialog(onDismissRequest={photoFull=false},
        properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.82f)
            .background(P18Bg,RoundedCornerShape(14.dp)).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                TextButton(onClick={photoFull=false}){Text("닫기 ×",color=P18Text)}
            }
            P18RemoteBarPhoto(selectedPhoto.imageUrl,Modifier.fillMaxWidth().weight(1f))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={photoIndex=(photoIndex+photos.size-1)%photos.size}) {
                    Text("‹ 이전",color=P18Gold)
                }
                Text("${photoIndex+1}/${photos.size}",color=P18Text)
                TextButton(onClick={photoIndex=(photoIndex+1)%photos.size}) {
                    Text("다음 ›",color=P18Gold)
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start=20.dp,end=20.dp,top=14.dp,bottom=24.dp)
        .testTag("customer-info-tab"),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
            var dragDistance by remember {mutableStateOf(0f)}
            // Stage 5: no empty 185dp placeholder when the bar has no photo; the menu moves up.
            if(photos.isNotEmpty()) Box(Modifier.fillMaxWidth().height(185.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(P18Soft)
                .pointerInput(photos.size) {
                    detectHorizontalDragGestures(onDragStart={dragDistance=0f},
                        onHorizontalDrag={c,d->dragDistance+=d;c.consume()},
                        onDragEnd={
                            if(photos.size>1) {
                                if(dragDistance>55)photoIndex=(photoIndex+photos.size-1)%photos.size
                                if(dragDistance< -55)photoIndex=(photoIndex+1)%photos.size
                            }
                            dragDistance=0f
                        })
                }
                .clickable(enabled=photos.isNotEmpty()){photoFull=true},
                contentAlignment=Alignment.Center) {
                P18RemoteBarPhoto(selectedPhoto?.imageUrl,Modifier.fillMaxSize(),
                    contentScale=ContentScale.Fit)
                if(photos.isNotEmpty()) Text("${photoIndex+1}/${photos.size}",
                    Modifier.align(Alignment.BottomEnd).padding(10.dp)
                        .background(P18Bg.copy(alpha=.85f),RoundedCornerShape(6.dp))
                        .padding(horizontal=8.dp,vertical=4.dp),
                    color=P18Text,fontSize=11.sp)
            }
            if(photos.size>1) Row(Modifier.fillMaxWidth(),
                horizontalArrangement=Arrangement.Center) {
                photos.forEachIndexed{ i,_->
                    Box(Modifier.padding(horizontal=4.dp).size(7.dp)
                        .background(if(i==photoIndex)P18Gold else BottleMapColors.outline,
                            CircleShape))
                }
            }
            if(!bar.description.isNullOrBlank())
                Text(bar.description,color=P18Muted,fontSize=12.sp,lineHeight=19.sp)
            if(bar.tags.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    bar.tags.forEach { tag ->
                        Box(Modifier.heightIn(min=25.dp)
                            .background(P18Elevated,RoundedCornerShape(50))
                            .border(1.dp,P18Line,RoundedCornerShape(50))
                            .padding(horizontal=9.dp,vertical=3.dp)) {
                            Text(tag,color=P18Text,fontSize=11.sp)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(open.text,color=if(open.open)BottleMapColors.success else P18Muted,
                        fontSize=12.sp,fontWeight=FontWeight.Bold)
                    open.next?.let {Text(it,fontSize=11.sp,color=P18Muted)}
                    val chevron=P18Gold  // read here: a draw scope is not composable
                    Canvas(Modifier.size(22.dp)
                        .clickable { expanded=p18NextExpandedPanel(expanded,"hours") }
                        .testTag("customer-hours-toggle")) {
                        val leftY=if(expanded=="hours") .65f else .35f
                        val centerY=if(expanded=="hours") .35f else .65f
                        val stroke=2.dp.toPx()
                        drawLine(chevron,
                            Offset(size.width*.18f,size.height*leftY),
                            Offset(size.width*.50f,size.height*centerY),
                            strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(chevron,
                            Offset(size.width*.50f,size.height*centerY),
                            Offset(size.width*.82f,size.height*leftY),
                            strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
                P18PreviewSmallButton("지도","location") {
                    expanded=p18NextExpandedPanel(expanded,"address")
                }
                // Stage 5: with a number, "전화" opens the dialer; without one, or on a device
                // that cannot dial, it opens the number panel with its copy button.
                P18PreviewSmallButton("전화","phone") {
                    val number=bar.phone?.takeIf { it.isNotBlank() }
                    if(number==null || !dial(number)) expanded=p18NextExpandedPanel(expanded,"phone")
                }
            }
            open.note?.let {Text(it,color=P18Muted,fontSize=12.sp)}
            if(expanded=="hours") {
                Column(Modifier.fillMaxWidth().background(P18Surface,RoundedCornerShape(9.dp))
                    .padding(horizontal=12.dp,vertical=10.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    val days=listOf("월","화","수","목","금","토","일")
                    days.forEachIndexed { index,label ->
                        val h=bar.weeklyHours.firstOrNull{it.dayOfWeek==index+1}
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(label,color=P18Muted,fontSize=11.sp,fontWeight=FontWeight.Bold)
                            Text(when {
                                h==null->"미설정"
                                h.closed->"휴무"
                                else->"${h.openTime} – ${if(h.closeTime.orEmpty()<h.openTime.orEmpty())"익일 " else ""}${h.closeTime}"
                            },color=P18Text,fontSize=11.sp)
                        }
                    }
                }
            }
            if(expanded=="address") {
                Column(Modifier.fillMaxWidth()
                    .background(P18Surface,RoundedCornerShape(9.dp))
                    .padding(12.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    P18PublishedBarMap(bar)
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement=Arrangement.spacedBy(9.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        P18PreviewGlyph("location",Modifier.size(17.dp),accent=true)
                        Text(bar.address,color=P18Text,fontSize=12.sp,
                            modifier=Modifier.weight(1f))
                        P18PreviewCopy({
                            if (bar.address.isNotBlank()) {
                                clipboard.setText(AnnotatedString(bar.address))
                            }
                        },enabled=bar.address.isNotBlank())
                    }
                }
            }
            if(expanded=="phone") {
                val phone = bar.phone?.takeIf { it.isNotBlank() }
                Row(Modifier.fillMaxWidth()
                    .background(P18Surface,RoundedCornerShape(9.dp))
                    .padding(horizontal=14.dp,vertical=12.dp),
                    horizontalArrangement=Arrangement.spacedBy(9.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    P18PreviewGlyph("phone",Modifier.size(17.dp),accent=true)
                    Column(Modifier.weight(1f)) {
                        if (phone != null) {
                            val label = when (bar.phoneSource) {
                                BarPhoneSource.BAR -> "매장 전화번호"
                                BarPhoneSource.OWNER_CONTACT -> "사장님 연락처"
                                null -> "연락처"
                            }
                            Text(label,color=P18Muted,fontSize=11.sp)
                        }
                        Text(phone ?: "전화번호 정보 없음",color=P18Text,fontSize=12.sp)
                    }
                    P18PreviewCopy({
                        phone?.let {
                            // Android 13+ provides its own clipboard preview.
                            // No duplicate app toast or modal for phone numbers.
                            clipboard.setText(AnnotatedString(it))
                        }
                    },enabled=phone!=null)
                }
            }
    }
}

/** Exactly one of Owner preview's hours/address/phone panels can be open. */
internal fun p18NextExpandedPanel(current:String,tapped:String):String =
    if(current==tapped)"" else tapped

/** Stage 5: opens the system dialer with the number filled in (no permission needed). */
internal fun p18OpenDialer(context:android.content.Context, phone:String):Boolean = try {
    val intent=Intent(Intent.ACTION_DIAL, Uri.fromParts("tel",phone,null))
    if(context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch(_:android.content.ActivityNotFoundException) {
    false
}
