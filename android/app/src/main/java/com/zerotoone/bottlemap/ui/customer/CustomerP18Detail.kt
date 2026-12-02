
package com.zerotoone.bottlemap.ui.customer

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.zerotoone.bottlemap.ui.theme.BottleMapPalette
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

/** API §3.15.5: include overnight carryover and current operating exceptions. */
internal fun p18BusinessStatus(
    hours:List<BarWeeklyHoursDto>, exception:BarOperatingExceptionDto?,
    at:ZonedDateTime,
):P18BusinessStatus {
    val day=at.withZoneSameInstant(KST).toLocalDate()
    val now=at.withZoneSameInstant(KST).toLocalTime()
    val prev=day.minusDays(1)
    fun covered(date:LocalDate):Boolean = exception!=null &&
        runCatching{date>=LocalDate.parse(exception.startDate) &&
            date<=LocalDate.parse(exception.endDate)}.getOrDefault(false)
    fun effective(date:LocalDate):Pair<LocalTime,LocalTime>? {
        if(covered(date) && exception!=null) {
            if(exception.kind!="custom_hours")return null
            return runCatching {LocalTime.parse(requireNotNull(exception.openTime)) to
                LocalTime.parse(requireNotNull(exception.closeTime))}.getOrNull()
        }
        val item=hours.firstOrNull{it.dayOfWeek==date.dayOfWeek.value}
        if(item==null || item.closed)return null
        return runCatching {LocalTime.parse(requireNotNull(item.openTime)) to
            LocalTime.parse(requireNotNull(item.closeTime))}.getOrNull()
    }
    val old=effective(prev)
    // Yesterday's exception note carries into today only while its actual
    // overnight custom-hours interval is still active, not for closures.
    val overnightExceptionStillActive=covered(prev) &&
        exception?.kind=="custom_hours" &&
        old!=null && old.second<old.first && now<old.second
    val note=if(covered(day) || overnightExceptionStillActive)
        exception?.note else null
    if(covered(day) && exception?.kind!="custom_hours")
        return P18BusinessStatus("임시 휴무",note=note)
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
    return P18BusinessStatus(if(available)"영업 종료" else "영업시간 정보 없음",note=note)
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

@OptIn(ExperimentalMaterial3Api::class)
/** Null route highlight must not match a product-less (null productId) row. */
internal fun p18HighlightedCategory(
    items: List<BarMenuItemUiModel>, highlightProductId: String?,
): String? = highlightProductId?.let { id ->
    items.firstOrNull { it.productId == id }?.category
}

internal fun p18InitiallyCollapsedCategories(highlightCategory: String?): Set<String> {
    val defaults = setOf("cocktail","food","snack","brandy","gin","rum","wine",
        "beer","otheralcohol","other")
    if(highlightCategory == null) return defaults
    val key = highlightCategory.trim().lowercase(Locale.ROOT)
    // Product search opens exactly its category. Normally-open whisky must
    // close when the highlighted product belongs to a different category.
    return (defaults + setOf("whisky","whiskey")) - key
}

@Composable
internal fun CustomerP18BarDetail(
    bar:BarDetailUiModel,
    empty:EmptyMenuReason?,
    onBack:()->Unit,
    highlightProductId:String?,
) {
    val context=LocalContext.current
    val clipboard=LocalClipboardManager.current
    val scroll=rememberScrollState()
    val anchorPx=with(LocalDensity.current){160.dp.roundToPx()}
    var highlightTarget by remember(bar.barId,highlightProductId) {
        mutableIntStateOf(-1)
    }
    LaunchedEffect(highlightTarget) {
        if(highlightProductId!=null && highlightTarget>=0)
            scroll.animateScrollTo(highlightTarget)
    }
    var photoIndex by rememberSaveable(bar.barId) {mutableIntStateOf(0)}
    var photoFull by rememberSaveable {mutableStateOf(false)}
    // Owner customer-preview uses one exclusive panel: hours | address | phone.
    var expanded by rememberSaveable(bar.barId) {mutableStateOf("")}
    var menuQuery by rememberSaveable(bar.barId) {mutableStateOf("")}
    var aliasLookup by remember(bar.barId) { mutableStateOf(BarAliasLookupState()) }
    var aliasRetryNonce by remember(bar.barId) { mutableIntStateOf(0) }
    // A local miss may be an alias. Keep the existing public catalog API,
    // but distinguish a failed request from a genuine empty search result.
    LaunchedEffect(bar.barId, menuQuery, aliasRetryNonce) {
        aliasLookup = BarAliasLookupState()
        val query = menuQuery.trim()
        barAliasLocalValidation(query)?.let { message ->
            aliasLookup = BarAliasLookupState(query = query, validationMessage = message)
            return@LaunchedEffect
        }
        val hasLocalMatch = bar.items.any {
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
    // Product-search navigation opens only the matching category. Once opened,
    // the regular category accordion still closes and reopens on user taps.
    // A normal bar visit has no search target. Product-less rows also
    // have null productId and must never be treated as a highlighted hit.
    val highlightedCategory = p18HighlightedCategory(bar.items, highlightProductId)
    var collapsed by rememberSaveable(bar.barId, highlightProductId) {
        mutableStateOf(p18InitiallyCollapsedCategories(highlightedCategory))
    }
    var at by remember {mutableStateOf(ZonedDateTime.now(KST))}
    LaunchedEffect(bar.barId) { while(true) { at=ZonedDateTime.now(KST);delay(30000) } }
    val open=p18BusinessStatus(bar.weeklyHours,bar.operatingException,at)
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
    Box(Modifier.fillMaxSize().background(P18Bg).testTag("customer-bar-detail")) {
      Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(72.dp).padding(start=8.dp,end=20.dp),
            verticalAlignment=Alignment.CenterVertically) {P18Back(onBack)}
        Column(Modifier.fillMaxSize().verticalScroll(scroll)
            .padding(start=20.dp,end=20.dp,top=0.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(bar.name,fontSize=22.sp,lineHeight=30.sp,
                fontFamily=MaterialTheme.typography.headlineSmall.fontFamily,
                fontWeight=FontWeight.Bold,color=P18Text)
            var dragDistance by remember {mutableStateOf(0f)}
            Box(Modifier.fillMaxWidth().height(185.dp)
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
                        .background(if(i==photoIndex)P18Gold else BottleMapPalette.outline,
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
                    Text(open.text,color=if(open.open)BottleMapPalette.success else P18Muted,
                        fontSize=12.sp,fontWeight=FontWeight.Bold)
                    open.next?.let {Text(it,fontSize=11.sp,color=P18Muted)}
                    Canvas(Modifier.size(22.dp)
                        .clickable { expanded=p18NextExpandedPanel(expanded,"hours") }
                        .testTag("customer-hours-toggle")) {
                        val leftY=if(expanded=="hours") .65f else .35f
                        val centerY=if(expanded=="hours") .35f else .65f
                        val stroke=2.dp.toPx()
                        drawLine(P18Gold,
                            Offset(size.width*.18f,size.height*leftY),
                            Offset(size.width*.50f,size.height*centerY),
                            strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(P18Gold,
                            Offset(size.width*.50f,size.height*centerY),
                            Offset(size.width*.82f,size.height*leftY),
                            strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
                P18PreviewSmallButton("지도","location") {
                    expanded=p18NextExpandedPanel(expanded,"address")
                }
                Spacer(Modifier.width(6.dp))
                P18PreviewSmallButton("전화","phone") {
                    expanded=p18NextExpandedPanel(expanded,"phone")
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
            Row(Modifier.fillMaxWidth().padding(top=6.dp),
                horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Text("메뉴",color=P18Text,fontSize=16.sp,fontWeight=FontWeight.Bold)
                Text(bar.publishedAtText?.replace("갱신","최근 갱신")
                    ?: "최근 갱신 기록 없음",color=P18Muted,fontSize=11.sp)
            }
            P18SearchField(menuQuery,{menuQuery=it},{},
                placeholder="메뉴 검색",modifier=Modifier.fillMaxWidth().height(48.dp),
                focused=false)
            // Only render outcomes for the current query. Local invalid text
            // is detected immediately (no debounced request or stale flicker).
            val queryScopedAlias = queryScopedBarAlias(aliasLookup, menuQuery)
            val validationText = barAliasLocalValidation(menuQuery)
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
            val filtered=bar.items.filter {
                validationText == null && (
                barMenuMatchesQuery(it.menuDisplayName,it.brandName,menuQuery) ||
                    (menuQuery.isNotBlank() &&
                        queryScopedAlias != null && !queryScopedAlias.failed &&
                        !queryScopedAlias.loading &&
                        it.productId != null && it.productId in queryScopedAlias.productIds))
            }
            if (barMenuSearchHasNoResults(
                    menuQuery, empty == null && bar.items.isNotEmpty(),
                    filtered.isNotEmpty(), validationText, queryScopedAlias)) {
                Text("검색 결과가 없어요.",
                    color = P18Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        .testTag("customer-bar-menu-no-results"))
            }
            val categories=filtered.groupBy{it.category.ifBlank{"whisky"}}
            categories.forEach { (category,menu) ->
                val key=category.lowercase(Locale.ROOT)
                val title=when(key) {
                    "whisky","whiskey"->"위스키"
                    "brandy"->"브랜디"
                    "cocktail"->"칵테일"
                    "food","snack"->"안주"
                    "otheralcohol"->"기타 주류"
                    "gin"->"진"
                    "rum"->"럼"
                    "wine"->"와인"
                    "beer"->"맥주"
                    "other"->"기타"
                    else->category
                }
                val open=menuQuery.isNotBlank() || key !in collapsed
                Row(Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(P18Surface)
                    .clickable {
                        collapsed=if(open)collapsed+key else collapsed-key
                    }.padding(horizontal=12.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(title,color=P18Text,fontSize=14.sp,fontWeight=FontWeight.Bold,
                        modifier=Modifier.weight(1f))
                    P18DetailCategoryChevron(open=open)
                }
                if(open) {
                    val byBrand=if(key in listOf("whisky","whiskey","brandy")) {
                        menu.groupBy{it.brandName?.takeIf(String::isNotBlank) ?: "기타 브랜드"}
                    } else mapOf("" to menu)
                    byBrand.entries.forEachIndexed { groupIndex,group ->
                        if(key in listOf("whisky","whiskey","brandy")) {
                            Text(group.key,
                                modifier=Modifier.padding(start=4.dp,top=18.dp,bottom=8.dp),
                                fontSize=13.sp,fontWeight=FontWeight.Bold,color=P18Gold)
                        } else Spacer(Modifier.height(8.dp))
                        group.value.forEachIndexed { index,item ->
                            val highlighted=highlightProductId!=null &&
                                highlightProductId==item.productId
                            Box(Modifier.fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    if(highlighted && highlightTarget<0)
                                        highlightTarget=(scroll.value+
                                            coords.positionInRoot().y.toInt()-anchorPx)
                                            .coerceAtLeast(0)
                                }) {
                                P18OwnerParityMenuRow(item,highlighted,at)
                            }
                            if(index<group.value.lastIndex)
                                Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
                        }
                        if(groupIndex<byBrand.size-1) {
                            Spacer(Modifier.height(8.dp))
                            Box(Modifier.fillMaxWidth().height(2.dp).background(P18Line))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
      }
      P18ScrollTopButton(scroll,Modifier.align(Alignment.BottomEnd)
          .padding(end=16.dp,bottom=18.dp))
    }
}


/** Exactly one of Owner preview's hours/address/phone panels can be open. */
internal fun p18NextExpandedPanel(current:String,tapped:String):String =
    if(current==tapped)"" else tapped
