package com.zerotoone.bottlemap.ui.customer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.network.BarNameItemDto

/** Do not skip a choice when doing so would discard whisky results or another bar. */
internal fun p18ExactBar(query:String?, bars:List<BarNameItemDto>, noWhiskies:Boolean):BarNameItemDto? =
    bars.singleOrNull()?.takeIf {
        noWhiskies && query!=null && it.name.trim().equals(query.trim(),ignoreCase=true)
    }

@Composable
internal fun P18SearchSectionTitle(title:String,count:Int) {
    Row(Modifier.fillMaxWidth().padding(top=20.dp,bottom=8.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,color=P18Text,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
        Text(count.toString(),color=P18Gold,fontSize=14.sp)
    }
}

@Composable
internal fun P18BarChoiceRow(bar:BarNameItemDto,onClick:()->Unit) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min=86.dp).clickable(onClick=onClick)
            .testTag("customer-bar-choice-${bar.barId}").padding(vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            P18Photo()
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(bar.name,color=P18Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                Text(bar.address,color=P18Muted,fontSize=13.sp)
            }
            Text("›",color=P18Muted,fontSize=20.sp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
    }
}

/** Same neutral outline and gray status treatment as OwnerSharedMenuRow. Read-only. */
@Composable
internal fun P18SoldOutBadge() {
    Box(Modifier.border(1.dp,Color(0xFF737373),RoundedCornerShape(4.dp))
        .padding(4.dp).testTag("customer-sold-out")) {
        Text("품절",color=Color(0xFFB1B1B1),fontSize=9.sp,lineHeight=12.sp)
    }
}
