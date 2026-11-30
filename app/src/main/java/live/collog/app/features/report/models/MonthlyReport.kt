package live.collog.app.features.report.models

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import live.collog.app.shared.components.chart.TrendSeries
import live.collog.app.shared.components.stat.CallStat
import live.collog.app.shared.services.api.CallDayDto
import live.collog.app.shared.services.api.ReportDto

/** 통화 달력 칸의 바탕: 통화 없음 / 통화한 날(초록) / 변화 신호가 나온 날(주황). */
enum class CallDayState { None, Called, Signal }

/** 통화 달력의 하루. [isToday]면 테두리를 두른다. */
data class CallCalendarDay(val date: LocalDate, val state: CallDayState, val isToday: Boolean)

/**
 * 리포트 「월간」(`private/plan_features_contract.md` ①). 맨 위 한 줄 요약과 숫자 칸, 통화 달력, 그 아래는 주간과 같은 본문([report]).
 * [calendar]는 서버가 `callDays` 를 모르면(옛 서버) null 이라 달력을 숨긴다.
 */
data class MonthlyReport(
    val summary: String,
    val stats: List<CallStat>,
    val calendar: List<List<CallCalendarDay?>>?,
    val report: WeeklyReport,
) {
    companion object {
        /** 맨 위 한 줄 요약. 서버가 아니라 앱이 정한다(iOS 와 같은 규칙). [name]은 「나」가 아닐 때 이름. */
        fun summary(analyzedCallCount: Int, promotedSignalCount: Int, name: String, isSelf: Boolean): String = when {
            analyzedCallCount <= 0 -> "이번 달 분석된 통화가 아직 없어요"
            promotedSignalCount > 0 -> "이번 달 평소와 달라진 신호가 ${promotedSignalCount}번 있었어요"
            isSelf -> "이번 달 내 목소리는 대체로 평소 범위 안이었어요"
            else -> "이번 달 ${name}님은 대체로 평소 범위 안이었어요"
        }

        /** 둘러보기 견본: 이번 달 오늘까지 사흘마다 통화하고 두 날에 변화 신호가 나왔다. */
        fun sample(relation: String?, name: String, month: YearMonth, today: LocalDate): MonthlyReport {
            val lastDay = if (YearMonth.from(today) == month) today.dayOfMonth else month.lengthOfMonth()
            val days = (1..lastDay step 3).mapIndexed { index, day ->
                CallDayDto(month.atDay(day).toString(), callCount = 1, durationSec = 720, signal = index == 2 || index == 5)
            }
            return MonthlyReport(
                summary = summary(analyzedCallCount = days.size, promotedSignalCount = 0, name = name, isSelf = false),
                stats = listOf(
                    CallStat("통화", "${days.size}", "건", null),
                    CallStat("총 통화", "${callMinutes(days.sumOf { it.durationSec })}", "분", null),
                    CallStat("변화 신호", "0", "개", null),
                ),
                calendar = CallCalendar.weeks(month, days, today),
                report = WeeklyReport.sample(relation),
            )
        }
    }
}

/** 월간 리포트 응답으로 화면 값을 만든다. 변화 신호 개수 = `promotedSignals` 개수, 총 통화 분 = 초/60 반올림. */
fun MonthlyReport.Companion.fromDto(
    dto: ReportDto,
    month: YearMonth,
    name: String,
    isSelf: Boolean,
    trend: TrendSeries?,
    today: LocalDate,
): MonthlyReport {
    val promoted = dto.promotedSignals.size
    val stats = buildList {
        dto.callStats?.let {
            add(CallStat("통화", "${it.callCount}", "건", null))
            add(CallStat("총 통화", "${callMinutes(it.totalDurationSec)}", "분", null))
        }
        add(CallStat("변화 신호", "$promoted", "개", null))
    }
    return MonthlyReport(
        summary = summary(dto.analyzedCallCount, promoted, name, isSelf),
        stats = stats,
        calendar = dto.callDays?.let { CallCalendar.weeks(month, it, today) },
        report = WeeklyReport.fromDto(dto, trend),
    )
}

/** 통화 달력 칸 계산: 월요일 시작 7칸씩, 1일 앞과 말일 뒤는 빈칸(null). */
object CallCalendar {
    fun weeks(month: YearMonth, callDays: List<CallDayDto>, today: LocalDate): List<List<CallCalendarDay?>> {
        val byDate = callDays.mapNotNull { day -> parse(day.date)?.let { it to day } }.toMap()
        // DayOfWeek.value: 월요일 1 … 일요일 7
        val leading = month.atDay(1).dayOfWeek.value - 1
        val cells: List<CallCalendarDay?> = List(leading) { null } + (1..month.lengthOfMonth()).map { dayOfMonth ->
            val date = month.atDay(dayOfMonth)
            val info = byDate[date]
            val state = when {
                info == null -> CallDayState.None
                info.signal -> CallDayState.Signal
                info.callCount > 0 -> CallDayState.Called
                else -> CallDayState.None
            }
            CallCalendarDay(date, state, date == today)
        }
        return cells.chunked(7).map { week -> week + List(7 - week.size) { null } }
    }

    private fun parse(raw: String): LocalDate? = try {
        LocalDate.parse(raw)
    } catch (_: DateTimeParseException) {
        null
    }
}
