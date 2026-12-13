package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.zerotoone.bottlemap.data.owner.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class OwnerRegistrationDashboardEntries(
    val bars: List<MockBar>,
    val closedBars: List<OwnerClosedBar>,
    val applications: List<MockOwnerApplication>,
) {
    val isEmpty: Boolean get() = bars.isEmpty() && closedBars.isEmpty() && applications.isEmpty()
}

internal fun MockOwnerSnapshot.registrationDashboardEntries() = OwnerRegistrationDashboardEntries(
    bars = bars.filter { it.closedAtEpochMs == null },
    closedBars = closedBars + bars.mapNotNull { bar ->
        bar.closedAtEpochMs?.takeUnless { bar.barId in dismissedClosedBarIds }?.let {
            OwnerClosedBar(bar.barId, bar.name, it)
        }
    },
    applications = applications.filterNot {
        it.applicationId in dismissedApplicationIds ||
            (it.status == MockApplicationStatus.APPROVED && it.barId != null)
    },
)

/** Approved ACTION_FIRST v4 HTML/PDF pp.21,22,28,29. Pure Mock snapshot display. */
@Composable
internal fun OwnerRegistrationDashboard(
    snapshot: MockOwnerSnapshot,
    onRegister: () -> Unit,
    onManage: (MockBar) -> Unit,
    onViewApplication: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onReapply: (MockOwnerApplication) -> Unit,
    onDismissCanceled: (String) -> Unit = {},
    onDismissClosed: (String) -> Unit = {},
    entries: OwnerRegistrationDashboardEntries = snapshot.registrationDashboardEntries(),
) {
    val (visibleBars, closedBars, visible) = entries
    if(visibleBars.isNotEmpty()){
        visibleBars.forEach { bar ->
            Column(Modifier.fillMaxWidth()
                .background(RegistrationV4.surface,RoundedCornerShape(16.dp))
                .padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(bar.name,Modifier.weight(1f),fontSize=16.sp,lineHeight=24.sp,
                        color=RegistrationV4.text,fontWeight=FontWeight.SemiBold)
                    RegistrationDashboardBadge(
                        when {
                            !bar.isPublic -> "일시 비공개"
                            snapshot.hasPublishedInitialReview(bar.barId) -> "승인됨"
                            else -> "메뉴 확인 필요"
                        }, "approved")
                }
                Text(bar.address,color=RegistrationV4.secondary,fontSize=14.sp,lineHeight=21.sp)
                Spacer(Modifier.height(8.dp))
                RegistrationDashboardAction("매장 관리하기", primary=true, onClick={onManage(bar)})
            }
        }
    }
    closedBars.forEach { bar ->
        Column(Modifier.fillMaxWidth().background(RegistrationV4.surface, RoundedCornerShape(16.dp))
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(bar.name, Modifier.weight(1f), color = RegistrationV4.text,
                    fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                RegistrationDashboardBadge("폐업", "rejected")
            }
            val date = java.time.Instant.ofEpochMilli(bar.closedAtEpochMs).atZone(java.time.ZoneId.of("Asia/Seoul"))
                .format(java.time.format.DateTimeFormatter.ofPattern("MM월 dd일", Locale.KOREAN))
            RegistrationEndedCardFooter("${date}에 폐업 처리 됐어요.") { onDismissClosed(bar.barId) }
        }
    }
    if(visible.isNotEmpty()){
        visible.forEach { app ->
            Column(Modifier.fillMaxWidth()
                .background(RegistrationV4.surface,RoundedCornerShape(16.dp))
                .padding(16.dp).testTag("registration-dashboard-application"),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(app.proposedBarName,Modifier.weight(1f),color=RegistrationV4.text,
                        fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold)
                    val label=when(app.status){
                        MockApplicationStatus.PENDING -> "검토 중"
                        MockApplicationStatus.REJECTED -> "승인되지 않음"
                        MockApplicationStatus.APPROVED -> "승인됨"
                        MockApplicationStatus.CANCELED -> "취소됨"
                    }
                    RegistrationDashboardBadge(label,when(app.status){
                        MockApplicationStatus.REJECTED -> "rejected"
                        MockApplicationStatus.APPROVED -> "approved"
                        else -> "pending"
                    })
                }
                // An older Mock fixture may have no timestamp. Never fabricate a
                // submission or review date, or call submission date review date.
                val reviewTime = if(app.status==MockApplicationStatus.REJECTED)
                    app.reviewedAtEpochMs else null
                val displayedTime=reviewTime ?: app.submittedAtEpochMs.takeIf { it>0L }
                val date=displayedTime?.let {
                    SimpleDateFormat("M월 d일",Locale.KOREAN).format(Date(it))
                }
                val message=when {
                    date==null -> "신청일 정보 없음"
                    reviewTime!=null -> "${date}에 검토했어요"
                    else -> "${date}에 신청했어요"
                }
                if (app.status == MockApplicationStatus.CANCELED) {
                    RegistrationEndedCardFooter(message) { onDismissCanceled(app.applicationId) }
                } else {
                    Text(message,color=RegistrationV4.secondary,
                        fontSize=14.sp,lineHeight=21.sp)
                }
                when(app.status){
                    MockApplicationStatus.PENDING -> {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            listOf("신청 완료","운영팀 확인 중","승인").forEachIndexed { i,name ->
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.fillMaxWidth().height(3.dp)
                                        .background(if(i<2)RegistrationV4.primary
                                            else RegistrationV4.border))
                                    Text(name,color=when(i){
                                        0->RegistrationV4.text;1->RegistrationV4.primary
                                        else->RegistrationV4.secondary
                                    },fontSize=12.sp,lineHeight=18.sp,
                                        fontWeight=if(i==1)FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                RegistrationDashboardAction("신청 내용 보기",onClick={
                                    onViewApplication(app.applicationId)
                                })
                            }
                            Box(Modifier.weight(1f)) {
                                RegistrationDashboardAction("신청 취소",onClick={
                                    onCancel(app.applicationId)
                                })
                            }
                        }
                    }
                    MockApplicationStatus.REJECTED -> {
                        Spacer(Modifier.height(8.dp))
                        Column(Modifier.fillMaxWidth()
                            .background(RegistrationV4.bg,RoundedCornerShape(12.dp))
                            .padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text("운영팀이 남긴 이유",color=RegistrationV4.secondary,
                                fontSize=12.sp,lineHeight=18.sp)
                            Text(app.rejectionReason
                                ?: "사업자 주소에서 매장을 확인할 수 없었어요. 주소를 다시 확인해 주세요.",
                                color=RegistrationV4.text,fontSize=14.sp,lineHeight=21.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)){
                                RegistrationDashboardAction("다시 신청하기",primary=true,
                                    onClick={onReapply(app)})
                            }
                            Box(Modifier.weight(1f)){
                                RegistrationDashboardAction("목록에서 지우기",
                                    onClick={onDismiss(app.applicationId)})
                            }
                        }
                    }
                    MockApplicationStatus.CANCELED -> Unit
                    MockApplicationStatus.APPROVED ->
                        RegistrationDashboardAction("매장 관리하기",onClick={
                            snapshot.bars.firstOrNull{it.barId==app.barId}?.let(onManage)
                        })
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().padding(top=4.dp)
        .border(1.dp,BottleMapColors.outline,RoundedCornerShape(12.dp))
        .ownerQuietClick(onClick=onRegister).testTag("registration-dashboard-add"),
        contentAlignment=Alignment.Center){
        Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)){
            RegistrationGlyph("plus",color=RegistrationV4.primary,size=16.dp)
            Text("다른 매장 등록하기",fontSize=14.sp,color=RegistrationV4.text)
        }
    }
}

@Composable
private fun RegistrationEndedCardFooter(message: String, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, Modifier.weight(1f), color = RegistrationV4.secondary, fontSize = 14.sp)
        Box(Modifier.heightIn(min = 44.dp).ownerQuietClick(onClick = onDelete),
            contentAlignment = Alignment.Center) {
            Box(Modifier.background(BottleMapColors.legacyDangerButtonBg, RoundedCornerShape(7.dp))
                .border(1.dp, BottleMapColors.legacyDangerButtonBorder, RoundedCornerShape(7.dp))
                .padding(horizontal = 11.dp, vertical = 7.dp)) {
                Text("삭제", color = BottleMapColors.legacyDangerButtonText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun RegistrationDashboardBadge(label:String,kind:String) {
    val bg=when(kind){
        "approved"->BottleMapColors.successContainer
        "rejected"->BottleMapColors.errorContainer
        else->BottleMapColors.primaryContainer
    }
    val fg=when(kind){
        "approved"->BottleMapColors.success
        "rejected"->BottleMapColors.onErrorContainer
        else->BottleMapColors.onPrimaryContainer
    }
    Box(Modifier.background(bg,RoundedCornerShape(50))
        .padding(horizontal=8.dp,vertical=2.dp)) {
        Text(label,color=fg,fontSize=12.sp,lineHeight=18.sp,
            fontWeight=FontWeight.SemiBold)
    }
}
@Composable
private fun RegistrationDashboardAction(
    label:String,primary:Boolean=false,onClick:()->Unit
){
    Box(Modifier.fillMaxWidth().heightIn(min=48.dp)
        .background(if(primary)RegistrationV4.primary else RegistrationV4.elevated,
            RoundedCornerShape(12.dp)).ownerQuietClick(onClick=onClick),
        contentAlignment=Alignment.Center) {
        Text(label,fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,
            color=if(primary)RegistrationV4.onPrimary else RegistrationV4.text)
    }
}
