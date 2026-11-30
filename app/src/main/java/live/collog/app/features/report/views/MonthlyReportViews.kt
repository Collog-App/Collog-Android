package live.collog.app.features.report.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import live.collog.app.features.report.models.CallCalendarDay
import live.collog.app.features.report.models.CallDayState
import live.collog.app.features.report.models.MonthlyReport
import live.collog.app.shared.components.spec.SpecStatRow
import live.collog.app.shared.ui.designsystem.Pretendard
import live.collog.app.shared.ui.designsystem.SpecColors
import live.collog.app.shared.ui.designsystem.SpecDivider
import live.collog.app.shared.ui.designsystem.phraseLineBreaks
import live.collog.app.shared.ui.designsystem.specCard
import live.collog.app.shared.ui.designsystem.specText

private val Weekdays = listOf("월", "화", "수", "목", "금", "토", "일")
private val DayShape = RoundedCornerShape(10.dp)

/** 월간 맨 위 카드(계획서 그림 1 오른쪽): 한 줄 요약, 구분선, 숫자 칸(통화 · 총 통화 · 변화 신호). */
@Composable
fun MonthlySummaryCard(report: MonthlyReport, modifier: Modifier = Modifier) {
    Column(modifier.specCard(padding = 20.dp)) {
        Text(report.summary, style = specText(Pretendard.Bold, 18f).copy(lineHeight = 25.sp).phraseLineBreaks())
        Spacer(Modifier.height(18.dp))
        SpecDivider()
        Spacer(Modifier.height(16.dp))
        SpecStatRow(report.stats)
    }
}

/** 통화 달력: 월~일 7칸, 통화한 날 = 초록 바탕, 변화 신호가 나온 날 = 주황 바탕, 오늘은 테두리. 아래 범례. */
@Composable
fun CallCalendarCard(weeks: List<List<CallCalendarDay?>>, modifier: Modifier = Modifier) {
    Column(modifier.specCard(padding = 20.dp)) {
        Text("통화 달력", style = specText(Pretendard.Bold, 16f))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            Weekdays.forEach { day ->
                Text(
                    day,
                    Modifier.weight(1f),
                    style = specText(Pretendard.Regular, 12f, SpecColors.muted),
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            weeks.forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    week.forEach { day ->
                        Box(Modifier.weight(1f).aspectRatio(1f)) { if (day != null) CalendarDay(day) }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(SpecColors.greenSurface, "통화한 날")
            Legend(SpecColors.orangeSurface, "변화 신호가 나온 날")
        }
    }
}

@Composable
private fun CalendarDay(day: CallCalendarDay) {
    val (surface, text) = when (day.state) {
        CallDayState.Called -> SpecColors.greenSurface to SpecColors.green
        CallDayState.Signal -> SpecColors.orangeSurface to SpecColors.orange
        CallDayState.None -> Color.Transparent to SpecColors.sub
    }
    val label = when (day.state) {
        CallDayState.Called -> "${day.date.dayOfMonth}일 통화한 날"
        CallDayState.Signal -> "${day.date.dayOfMonth}일 변화 신호가 나온 날"
        CallDayState.None -> "${day.date.dayOfMonth}일"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(surface, DayShape)
            .then(if (day.isToday) Modifier.border(1.5.dp, SpecColors.ink, DayShape) else Modifier)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${day.date.dayOfMonth}",
            style = specText(if (day.state == CallDayState.None) Pretendard.Regular else Pretendard.Bold, 14f, text),
        )
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Text(label, style = specText(Pretendard.Regular, 12f, SpecColors.muted), modifier = Modifier.padding(end = 2.dp))
    }
}
