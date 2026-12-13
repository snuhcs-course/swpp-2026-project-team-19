package com.zerotoone.bottlemap.ui.customer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.ui.common.brandBottleDrawable
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import java.text.NumberFormat
import java.time.ZonedDateTime
import java.util.Locale

/*
 * The 메뉴 tab of the customer bar detail (final design 시안 14). What goes where is decided in
 * CustomerP18MenuSections.kt; this file only draws it:
 *   위스키, 기타 주류 - a back bar of shelves swiped left and right, or a list
 *   칵테일           - two columns of blocks with a glass icon
 *   안주             - a paper menu board, list only
 */

private val ShelfWood = Color(0xFF7A5536)
private val SoldOutGlass = Color(0xFF8A8A8A)
private val SoldOutDark = Color(0xFF5C5C5C)
private val LabelCream = Color(0xFFEEEADF)

/** 메뉴 N | 매장 정보. */
@Composable
internal fun P18DetailTabs(menuCount:Int,infoSelected:Boolean,onSelect:(Boolean)->Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            listOf("메뉴 $menuCount" to false,"매장 정보" to true).forEach { (title,info) ->
                val selected=info==infoSelected
                Column(Modifier.weight(1f).heightIn(min=48.dp)
                    .clickable { onSelect(info) }
                    .semantics { role=Role.Tab; this.selected=selected }
                    .testTag(if(info)"customer-detail-tab-info" else "customer-detail-tab-menu"),
                    horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.Bottom) {
                    Text(title,color=if(selected)P18Gold else P18Muted,fontSize=13.sp,
                        fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal,
                        modifier=Modifier.padding(bottom=9.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp)
                        .background(if(selected)P18Gold else Color.Transparent))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
    }
}

/** 위스키 42 · 기타 주류 23 · 칵테일 8 · 안주 6. Every type is listed, also one without a menu. */
@Composable
internal fun P18MenuTypeChips(
    counts:Map<P18MenuTab,Int>,selected:P18MenuTab,tagPrefix:String="customer-menu-type",
    onSelect:(P18MenuTab)->Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        P18MenuTab.entries.forEach { tab ->
            val on=tab==selected
            // The pill is 36dp high; the node that takes the tap is 48dp (DESIGN.md 4).
            Box(Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp)
                .clip(RoundedCornerShape(50))
                .clickable { onSelect(tab) }
                .semantics { role=Role.Tab; this.selected=on }
                .testTag("$tagPrefix-${tab.name}"),
                contentAlignment=Alignment.Center) {
                Box(Modifier.heightIn(min=36.dp)
                    .background(if(on)P18Gold else Color.Transparent,RoundedCornerShape(50))
                    .border(1.dp,if(on)P18Gold else P18Line,RoundedCornerShape(50))
                    .padding(horizontal=12.dp),
                    contentAlignment=Alignment.Center) {
                    Text("${tab.title} ${counts[tab] ?: 0}",fontSize=12.sp,maxLines=1,
                        fontWeight=if(on)FontWeight.Bold else FontWeight.Normal,
                        color=if(on)BottleMapColors.onPrimary else P18Text)
                }
            }
        }
    }
}

/** Shelf | list, for the two bottle tabs. */
@Composable
internal fun P18MenuModeToggle(shelfMode:Boolean,onSelect:(Boolean)->Unit) {
    // Each half is drawn 40 x 36dp inside a 48 x 48dp node that takes the tap (DESIGN.md 4).
    Row {
        listOf(true,false).forEach { shelf ->
            val on=shelf==shelfMode
            val tint=if(on)BottleMapColors.onPrimary else P18Text
            val corner=if(shelf)RoundedCornerShape(topStart=8.dp,bottomStart=8.dp)
                else RoundedCornerShape(topEnd=8.dp,bottomEnd=8.dp)
            Box(Modifier.size(48.dp)
                .clickable { onSelect(shelf) }
                .semantics {
                    contentDescription=if(shelf)"선반으로 보기" else "목록으로 보기"
                    role=Role.RadioButton; selected=on
                }
                .testTag(if(shelf)"customer-menu-mode-shelf" else "customer-menu-mode-list"),
                contentAlignment=if(shelf)Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(width=40.dp,height=36.dp)
                    .background(if(on)P18Gold else Color.Transparent,corner)
                    .border(1.dp,if(on)P18Gold else P18Line,corner),
                    contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(16.dp)) {
                    val u=size.width/16f
                    val w=1.6f*u
                    if(shelf) {
                        // Two bottles standing on a shelf.
                        drawLine(tint,Offset(1*u,13.5f*u),Offset(15*u,13.5f*u),w,StrokeCap.Round)
                        drawRect(tint,Offset(3.5f*u,6*u),Size(3.5f*u,7*u))
                        drawRect(tint,Offset(4.5f*u,2.5f*u),Size(1.5f*u,3.5f*u))
                        drawRect(tint,Offset(9*u,6*u),Size(3.5f*u,7*u))
                        drawRect(tint,Offset(10*u,2.5f*u),Size(1.5f*u,3.5f*u))
                    } else listOf(4f,8f,12f).forEach { y ->
                        drawLine(tint,Offset(2*u,y*u),Offset(14*u,y*u),w,StrokeCap.Round)
                    }
                }
                }
            }
        }
    }
}

// ---- back bar ----

/**
 * The shelves as pages swiped left and right, the next shelf showing at the right edge. A menu
 * found by product search ([highlightProductId]) is marked on its bottle, and the shelves open
 * on the shelf that holds it.
 */
@Composable
internal fun P18BackBar(
    shelves:List<P18Shelf>,
    highlightProductId:String?=null,
    onOpen:(BarMenuItemUiModel)->Unit,
) {
    if(shelves.isEmpty()) return
    // A new set of shelves (another tab) starts on the found menu's shelf, else on its first.
    key(shelves.map(P18Shelf::key)) {
        val pager=rememberPagerState(initialPage=p18FoundShelfIndex(shelves,highlightProductId)) {
            shelves.size
        }
        Column(Modifier.fillMaxWidth().testTag("customer-back-bar"),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            HorizontalPager(pager,
                contentPadding=PaddingValues(end=if(shelves.size>1)22.dp else 0.dp),
                pageSpacing=8.dp,verticalAlignment=Alignment.Top) { page ->
                P18ShelfPage(shelves[page],highlightProductId,onOpen)
            }
            if(shelves.size>1) Row(Modifier.fillMaxWidth()
                .semantics { contentDescription=p18ShelfPosition(pager.currentPage,shelves.size) }
                .testTag("customer-shelf-position"),
                horizontalArrangement=Arrangement.Center,
                verticalAlignment=Alignment.CenterVertically) {
                if (shelves.size > 7) {
                    Text("${pager.currentPage + 1} / ${shelves.size}", color = P18Gold,
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                } else shelves.indices.forEach { index ->
                    val on=index==pager.currentPage
                    Box(Modifier.padding(horizontal=3.dp)
                        .size(width=if(on)14.dp else 5.dp,height=5.dp)
                        .background(if(on)P18Gold else P18Muted.copy(alpha=.6f),CircleShape))
                }
            }
        }
    }
}

@Composable
private fun P18ShelfPage(shelf:P18Shelf,highlightProductId:String?,onOpen:(BarMenuItemUiModel)->Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min=380.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(P18Surface)
        .border(1.dp,P18Line,RoundedCornerShape(10.dp))
        .padding(top=10.dp,bottom=12.dp)
        .testTag("customer-shelf-${shelf.key}")) {
        shelf.title?.let {
            Text(it,color=P18Text,fontSize=13.sp,fontWeight=FontWeight.Bold,
                modifier=Modifier.padding(start=12.dp,bottom=4.dp))
        }
        shelf.items.chunked(P18_SHELF_COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),
                verticalAlignment=Alignment.Bottom) {
                row.forEach { item ->
                    val found=p18IsFoundMenu(item,highlightProductId)
                    Box(Modifier.weight(1f).height(84.dp)
                        .clickable(onClickLabel="가격 보기") { onOpen(item) }
                        // The drawing says nothing; the name is a separate row under the shelf.
                        .semantics {
                            contentDescription=item.menuDisplayName+
                                (if(item.soldOut)", 품절" else "")+(if(found)", 찾은 메뉴" else "")
                        }
                        .testTag(if(found)"customer-shelf-found-bottle" else "customer-shelf-bottle"),
                        contentAlignment=Alignment.BottomCenter) {
                        P18BottleArt(item,Modifier.size(width=40.dp,height=64.dp))
                        // The same gold "찾은 메뉴" mark as the list row (P18OwnerParityMenuRow).
                        if(found) Box(Modifier.align(Alignment.TopCenter)
                            .background(P18Gold,RoundedCornerShape(20.dp))
                            .padding(horizontal=5.dp,vertical=1.dp)
                            .testTag("customer-shelf-found")) {
                            Text("찾은 메뉴",color=BottleMapColors.onPrimary,fontSize=9.sp,lineHeight=12.sp,
                                fontWeight=FontWeight.Bold,maxLines=1)
                        }
                        if(item.soldOut) Box(Modifier.align(Alignment.Center)
                            .rotate(-14f)
                            .background(P18Text,RoundedCornerShape(3.dp))
                            .padding(horizontal=5.dp,vertical=1.dp)
                            .testTag("customer-shelf-sold-out")) {
                            Text("품절",color=P18Bg,fontSize=9.sp,lineHeight=12.sp,
                                fontWeight=FontWeight.Bold)
                        }
                    }
                }
                repeat(P18_SHELF_COLUMNS-row.size) { Spacer(Modifier.weight(1f)) }
            }
            Box(Modifier.fillMaxWidth().height(5.dp).background(ShelfWood))
            Row(Modifier.fillMaxWidth().padding(start=6.dp,end=6.dp,top=6.dp,bottom=14.dp)) {
                row.forEach { item ->
                    Text(item.menuDisplayName,Modifier.weight(1f).padding(horizontal=2.dp),
                        color=if(item.soldOut)P18Muted else P18Text,fontSize=10.sp,
                        lineHeight=13.sp,fontWeight=FontWeight.Medium,
                        textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
                repeat(P18_SHELF_COLUMNS-row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Whether [item] is the menu a product search opened this bar for (never a product-less row). */
internal fun p18IsFoundMenu(item:BarMenuItemUiModel,highlightProductId:String?):Boolean =
    highlightProductId!=null && item.productId==highlightProductId

/** The shelf that holds the found menu, so the shelves open on it; else the first shelf. */
internal fun p18FoundShelfIndex(shelves:List<P18Shelf>,highlightProductId:String?):Int =
    shelves.indexOfFirst { shelf -> shelf.items.any { p18IsFoundMenu(it,highlightProductId) } }
        .coerceAtLeast(0)

/** Bottle colours of the 기타 주류 shelves: glass, then cap. Decoration only. */
private fun bottleColors(shelfKey:String):Pair<Color,Color> = when(shelfKey) {
    "gin" -> Color(0xFF9FD0CB) to Color(0xFFD9D4C8)
    "rum" -> Color(0xFF9A6A43) to Color(0xFF46403A)
    "tequila" -> Color(0xFFD8C68A) to Color(0xFF8C6B3F)
    "vodka" -> Color(0xFFA9C4E0) to Color(0xFFC9CED6)
    "brandy" -> Color(0xFFB5653A) to Color(0xFFB89B5E)
    "wine" -> Color(0xFF7D3542) to Color(0xFF8E2F3C)
    "beer" -> Color(0xFFA9742E) to Color(0xFFD0B24A)
    "sake" -> Color(0xFF7FA08A) to Color(0xFFEDEDE4)
    else -> Color(0xFF8C8279) to Color(0xFF5E5650)
}

/**
 * The bottle of a shelf slot. A whisky of a catalog brand has its own illustration
 * (docs/bottle_icons); every other bottle is one plain shape in the colour of its type, and a
 * bottle of unknown type carries a question mark. A sold-out bottle is drawn without colour.
 */
@Composable
internal fun P18BottleArt(item:BarMenuItemUiModel,modifier:Modifier=Modifier) {
    P18BottleArt(modifier, whisky=item.menuCategory=="whisky", brandId=item.brandId,
        brandName=item.brandName, soldOut=item.soldOut, shelfKey=p18OtherShelfKey(item))
}

@Composable
internal fun P18BottleArt(
    modifier: Modifier,
    whisky: Boolean,
    brandId: String? = null,
    brandName: String? = null,
    soldOut: Boolean = false,
    shelfKey: String = "",
) {
    val drawable=if(whisky) brandBottleDrawable(brandId,brandName) else null
    if(drawable!=null) {
        Image(painterResource(drawable),contentDescription=null,
            modifier=if(soldOut) modifier.alpha(.7f) else modifier,
            colorFilter=if(soldOut)
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null)
        return
    }
    val unknown=!whisky && shelfKey==P18_SHELF_UNKNOWN
    val (glass,cap)=when {
        soldOut -> SoldOutGlass to SoldOutDark
        whisky -> Color(0xFF658C7A) to Color(0xFF967F58)
        else -> bottleColors(shelfKey)
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u=size.width/40f
            val body=Path().apply {
                moveTo(17.5f*u,9*u); lineTo(22.5f*u,9*u); lineTo(22.5f*u,17*u)
                cubicTo(22.5f*u,21*u,29.5f*u,21.5f*u,29.5f*u,27*u)
                lineTo(29.5f*u,59.5f*u)
                quadraticTo(29.5f*u,61.5f*u,27.5f*u,61.5f*u)
                lineTo(12.5f*u,61.5f*u)
                quadraticTo(10.5f*u,61.5f*u,10.5f*u,59.5f*u)
                lineTo(10.5f*u,27*u)
                cubicTo(10.5f*u,21.5f*u,17.5f*u,21*u,17.5f*u,17*u)
                close()
            }
            drawPath(body,glass)
            drawRoundRect(cap,Offset(17*u,2.2f*u),Size(6*u,7.8f*u),CornerRadius(1*u))
            drawRect(if(soldOut) Color(0xFFBDBDBD) else LabelCream,
                Offset(11.8f*u,34*u),Size(16.4f*u,18*u))
            if(!unknown) {
                val line=if(soldOut) SoldOutDark else cap
                drawRect(line,Offset(14*u,38.5f*u),Size(12*u,1.3f*u))
                drawRect(line,Offset(14*u,42.5f*u),Size(8*u,1.3f*u))
            }
        }
        if(unknown) Text("?",color=Color(0xFF46403A),fontSize=13.sp,lineHeight=14.sp,
            fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=22.dp))
    }
}

/** A shelf shows no prices, so a bottle opens its menu row: sizes, prices and discount. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun P18MenuItemSheet(item:BarMenuItemUiModel,now:ZonedDateTime,onDismiss:()->Unit) {
    ModalBottomSheet(onDismissRequest=onDismiss,containerColor=P18Bg) {
        Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=28.dp)
            .testTag("customer-menu-item-sheet")) {
            P18OwnerParityMenuRow(item,highlighted=false,now=now)
        }
    }
}

// ---- list ----

/**
 * The list of a bottle tab: the rows the screen had before the tabs, whisky under its brand and
 * the other drinks under their shelf's name. `onHighlightPositioned` reports where the searched
 * row is, so the screen can scroll to it.
 */
@Composable
internal fun P18MenuList(
    tab:P18MenuTab,items:List<BarMenuItemUiModel>,highlightProductId:String?,
    now:ZonedDateTime,onHighlightPositioned:(Int)->Unit,
) {
    val groups:List<Pair<String,List<BarMenuItemUiModel>>> = if(tab==P18MenuTab.WHISKY)
        items.groupBy { it.brandName?.takeIf(String::isNotBlank) ?: "기타 브랜드" }.toList()
    else p18OtherShelves(items).map { it.title.orEmpty() to it.items }
    Column(Modifier.fillMaxWidth().testTag("customer-menu-list")) {
        groups.forEachIndexed { groupIndex,(title,rows) ->
            Text(title,modifier=Modifier.padding(start=4.dp,top=if(groupIndex==0)4.dp else 18.dp,
                bottom=8.dp),fontSize=13.sp,fontWeight=FontWeight.Bold,color=P18Gold)
            rows.forEachIndexed { index,item ->
                val highlighted=highlightProductId!=null && highlightProductId==item.productId
                Box(Modifier.fillMaxWidth().onGloballyPositioned { coords ->
                    if(highlighted) onHighlightPositioned(coords.positionInParent().y.toInt())
                }) { P18OwnerParityMenuRow(item,highlighted,now) }
                if(index<rows.lastIndex)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
            }
            if(groupIndex<groups.lastIndex) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(P18Line))
            }
        }
    }
}

// ---- cocktails ----

/**
 * The mark of a price that is a period discount right now (API spec 3.9: the discounted price is
 * shown with a sign that it is one), as on the menu list rows.
 */
@Composable
private fun P18BoardDiscountBadge(option:BarMenuOptionUiModel,now:ZonedDateTime) {
    if(!p18DiscountActive(option,now.toInstant())) return
    Box(Modifier.background(BottleMapColors.primaryContainer,RoundedCornerShape(3.dp))
        .border(1.dp,P18Gold,RoundedCornerShape(3.dp))
        .padding(horizontal=3.dp,vertical=2.dp)
        .testTag("customer-board-discount")) {
        Text("할인",color=BottleMapColors.onPrimaryContainer,fontSize=9.sp,lineHeight=10.sp,maxLines=1)
    }
}

private fun boardPrice(option:BarMenuOptionUiModel,now:ZonedDateTime):String =
    option.priceKrw?.let {
        NumberFormat.getIntegerInstance(Locale.KOREA)
            .format(p18EffectivePrice(it,option.discount,now.toInstant()))
    } ?: option.text

/** Two columns of blocks: the glass, the name, the price. The base spirit is not shown. */
@Composable
internal fun P18CocktailBlocks(items:List<BarMenuItemUiModel>,now:ZonedDateTime) {
    Column(Modifier.fillMaxWidth().testTag("customer-cocktail-blocks"),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach { item -> P18CocktailBlock(item,now,Modifier.weight(1f)) }
                if(row.size==1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun P18CocktailBlock(item:BarMenuItemUiModel,now:ZonedDateTime,modifier:Modifier) {
    val text=if(item.soldOut)P18Muted else P18Text
    Row(modifier.heightIn(min=76.dp)
        .background(P18Surface,RoundedCornerShape(10.dp))
        .border(1.dp,P18Line,RoundedCornerShape(10.dp))
        .padding(horizontal=10.dp,vertical=10.dp)
        .testTag("customer-cocktail-block"),
        verticalAlignment=Alignment.Bottom,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        P18GlassIcon(p18Glass(item.glass),Modifier.size(width=34.dp,height=44.dp),item.soldOut)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(item.menuDisplayName,Modifier.weight(1f,fill=false),color=text,
                    fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                if(item.soldOut) P18SoldOutBadge()
            }
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.End) {
                item.options.forEach { option ->
                    val label=p18BoardOptionLabel(option)
                    Row(verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        P18BoardDiscountBadge(option,now)
                        // Wraps on a narrow card or with large text, so the price is never cut.
                        Text((if(label.isEmpty())"" else "$label  ")+boardPrice(option,now)+"원",
                            Modifier.weight(1f,fill=false),
                            color=text,fontSize=12.sp,lineHeight=16.sp,
                            fontWeight=FontWeight.Medium,textAlign=TextAlign.End)
                    }
                }
                if(item.options.isEmpty()) Text("가격 없음",color=P18Muted,fontSize=12.sp)
            }
        }
    }
}

/**
 * The glass of a cocktail block, one drawing per `Glass` value (API spec 2.3). A cocktail whose
 * glass is not known gets the coupe. Decoration: the name beside it says what the drink is.
 */
@Composable
internal fun P18GlassIcon(glass:P18Glass?,modifier:Modifier=Modifier,soldOut:Boolean=false) {
    val outline=P18Muted
    Canvas(modifier.testTag("customer-glass-${glass?.name ?: "DEFAULT"}")) {
        val u=size.width/34f
        fun drink(color:Color)=if(soldOut)SoldOutGlass else color
        val stroke=Stroke(1.4f*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun stem(top:Float) {
            drawLine(outline,Offset(17*u,top*u),Offset(17*u,40*u),1.4f*u,StrokeCap.Round)
            drawLine(outline,Offset(10*u,40.5f*u),Offset(24*u,40.5f*u),1.6f*u,StrokeCap.Round)
        }
        fun shape(vararg points:Pair<Float,Float>)=Path().apply {
            moveTo(points[0].first*u,points[0].second*u)
            points.drop(1).forEach { lineTo(it.first*u,it.second*u) }
            close()
        }
        when(glass) {
            P18Glass.ROCK -> {
                drawRect(drink(Color(0xFFC77B3B)),Offset(7.5f*u,26*u),Size(19*u,13*u))
                drawRect(drink(Color(0xFFF0E2C8)),Offset(13*u,23*u),Size(8*u,8*u))
                drawPath(shape(6f to 18f,28f to 18f,27f to 40f,7f to 40f),outline,style=stroke)
            }
            P18Glass.HIGHBALL -> {
                drawRect(drink(Color(0xFFEFD98C)),Offset(10.5f*u,14*u),Size(13*u,25.5f*u))
                drawPath(shape(9.5f to 6f,24.5f to 6f,24f to 40f,10f to 40f),outline,style=stroke)
                drawLine(drink(Color(0xFFD98A3A)),Offset(20*u,2*u),Offset(17*u,30*u),1.4f*u,
                    StrokeCap.Round)
            }
            P18Glass.MARTINI -> {
                drawPath(shape(7f to 11f,27f to 11f,17f to 23f),drink(Color(0xFFB9D7B0)))
                drawPath(shape(4f to 8f,30f to 8f,17f to 24f),outline,style=stroke)
                stem(24f)
            }
            P18Glass.MARGARITA -> {
                drawPath(shape(5f to 10f,29f to 10f,23f to 16f,20f to 16f,17f to 22f,
                    14f to 16f,11f to 16f),drink(Color(0xFFBFD66B)))
                drawPath(shape(3f to 8f,31f to 8f,24f to 17f,20.5f to 17f,17f to 24f,
                    13.5f to 17f,10f to 17f),outline,style=stroke)
                stem(24f)
            }
            P18Glass.MULE -> {
                drawRoundRect(drink(Color(0xFFB8733F)),Offset(6*u,14*u),Size(18*u,26*u),
                    CornerRadius(2.5f*u))
                drawArc(drink(Color(0xFFB8733F)),-90f,180f,false,Offset(20*u,19*u),
                    Size(10*u,13*u),style=Stroke(2.2f*u,cap=StrokeCap.Round))
                drawRect(drink(Color(0xFF8FBF7A)),Offset(13*u,9*u),Size(5*u,5*u))
            }
            P18Glass.WINE -> {
                val bowl=Path().apply {
                    moveTo(9*u,6*u); lineTo(25*u,6*u)
                    cubicTo(27*u,16*u,24*u,25*u,17*u,25*u)
                    cubicTo(10*u,25*u,7*u,16*u,9*u,6*u); close()
                }
                val wine=Path().apply {
                    moveTo(8.6f*u,15*u); lineTo(25.4f*u,15*u)
                    cubicTo(25*u,21*u,22*u,24*u,17*u,24*u)
                    cubicTo(12*u,24*u,9*u,21*u,8.6f*u,15*u); close()
                }
                drawPath(wine,drink(Color(0xFF9B3348)))
                drawPath(bowl,outline,style=stroke)
                stem(25f)
            }
            P18Glass.TIKI -> {
                drawPath(shape(9f to 10f,25f to 10f,23.5f to 40f,10.5f to 40f),
                    drink(Color(0xFFD9552F)))
                drawPath(shape(9f to 10f,25f to 10f,24.3f to 24f,9.7f to 24f),
                    drink(Color(0xFFE9A135)))
                drawLine(drink(Color(0xFF4F8A5B)),Offset(21*u,2*u),Offset(18*u,14*u),1.6f*u,
                    StrokeCap.Round)
                drawCircle(drink(Color(0xFF4F8A5B)),2.6f*u,Offset(13*u,8*u))
            }
            P18Glass.COUPE,null -> {
                val bowl=Path().apply {
                    moveTo(5*u,10*u); lineTo(29*u,10*u)
                    cubicTo(29*u,18*u,24*u,22*u,17*u,22*u)
                    cubicTo(10*u,22*u,5*u,18*u,5*u,10*u); close()
                }
                val pour=Path().apply {
                    moveTo(6*u,13*u); lineTo(28*u,13*u)
                    cubicTo(27*u,18.5f*u,23*u,21*u,17*u,21*u)
                    cubicTo(11*u,21*u,7*u,18.5f*u,6*u,13*u); close()
                }
                drawPath(pour,drink(Color(0xFFB8364A)))
                drawPath(bowl,outline,style=stroke)
                stem(22f)
            }
        }
    }
}

// ---- food ----

/**
 * A paper menu board: a serif title between rules, then each menu with its own options on dotted
 * lines (1인 / 2인, 하프 / 레귤러), or name and price on one line when it has a single price.
 */
@Composable
internal fun P18FoodBoard(items:List<BarMenuItemUiModel>,now:ZonedDateTime) {
    Column(Modifier.fillMaxWidth()
        .background(P18Surface,RoundedCornerShape(10.dp))
        .border(1.dp,P18Line,RoundedCornerShape(10.dp))
        .padding(horizontal=14.dp,vertical=16.dp)
        .testTag("customer-food-board"),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(1.dp).background(P18Muted))
            Text("안주",color=P18Text,fontSize=17.sp,fontFamily=FontFamily.Serif)
            Box(Modifier.weight(1f).height(1.dp).background(P18Muted))
        }
        items.forEach { item ->
            val text=if(item.soldOut)P18Muted else P18Text
            Column(Modifier.fillMaxWidth().testTag("customer-food-entry"),
                verticalArrangement=Arrangement.spacedBy(3.dp)) {
                val single=p18BoardSingleLine(item)
                P18BoardLine(dotted=single) {
                    Row(Modifier.weight(1f,fill=false).background(P18Surface).padding(end=6.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(item.menuDisplayName,Modifier.weight(1f,fill=false),color=text,
                            fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold)
                        if(item.soldOut) P18SoldOutBadge()
                    }
                    if(single) P18BoardPrice(item.options.single(),now,text)
                }
                if(!single) item.options.forEach { option ->
                    Box(Modifier.padding(start=12.dp)) {
                        P18BoardLine {
                            // A long option label wraps: two options can differ only at the end.
                            Text(p18BoardOptionLabel(option),color=P18Muted,fontSize=12.sp,
                                modifier=Modifier.weight(1f,fill=false).background(P18Surface)
                                    .padding(end=6.dp))
                            P18BoardPrice(option,now,text)
                        }
                    }
                }
                if(item.options.isEmpty()) Text("가격 없음",color=P18Muted,fontSize=12.sp,
                    modifier=Modifier.padding(start=12.dp))
            }
        }
    }
}

/** The price at the right end of a board line, with the discount mark before it when one is on. */
@Composable
private fun P18BoardPrice(option:BarMenuOptionUiModel,now:ZonedDateTime,color:Color) {
    Row(Modifier.background(P18Surface).padding(start=6.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        P18BoardDiscountBadge(option,now)
        Text(boardPrice(option,now)+"원",color=color,fontSize=13.sp,fontWeight=FontWeight.Bold,maxLines=1)
    }
}

/**
 * One line of the board: what it is at the left, its price at the right, and a dotted line drawn
 * behind both. The two ends paint the board's colour under themselves, so the dots show only in
 * the gap between them, however long the name is.
 */
@Composable
private fun P18BoardLine(
    dotted:Boolean=true,
    content:@Composable androidx.compose.foundation.layout.RowScope.()->Unit,
) {
    val color=P18Muted
    Row(Modifier.fillMaxWidth().drawBehind { if(dotted) leader(color) },
        verticalAlignment=Alignment.Bottom,
        horizontalArrangement=Arrangement.SpaceBetween,content=content)
}

private fun DrawScope.leader(color:Color) {
    val y=size.height-5.dp.toPx()
    drawLine(color,Offset(0f,y),Offset(size.width,y),1.dp.toPx(),
        pathEffect=PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(),3.dp.toPx())))
}
