package live.collog.app.features.report

import java.time.LocalDate
import java.time.YearMonth
import live.collog.app.features.report.models.CallCalendar
import live.collog.app.features.report.models.CallDayState
import live.collog.app.features.report.models.MonthlyReport
import live.collog.app.features.report.models.WeeklyReport
import live.collog.app.features.report.models.fromDto
import live.collog.app.shared.services.api.CallDayDto
import live.collog.app.shared.services.api.CollogJson
import live.collog.app.shared.services.api.ReportDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 계획서 ① 월간 리포트: 한 줄 요약 규칙, 숫자 칸, 통화 달력, 새 필드 디코딩(옛 서버는 없음). */
class MonthlyReportTests {
    @Test
    fun summaryFollowsTheSharedRule() {
        assertEquals("이번 달 분석된 통화가 아직 없어요", MonthlyReport.summary(0, 0, "어머니", isSelf = false))
        // 분석된 통화가 없으면 신호 수와 상관없이 「아직 없어요」
        assertEquals("이번 달 분석된 통화가 아직 없어요", MonthlyReport.summary(0, 2, "어머니", isSelf = false))
        assertEquals("이번 달 평소와 달라진 신호가 2번 있었어요", MonthlyReport.summary(5, 2, "어머니", isSelf = false))
        assertEquals("이번 달 평소와 달라진 신호가 1번 있었어요", MonthlyReport.summary(5, 1, "나", isSelf = true))
        assertEquals("이번 달 어머니님은 대체로 평소 범위 안이었어요", MonthlyReport.summary(5, 0, "어머니", isSelf = false))
        assertEquals("이번 달 내 목소리는 대체로 평소 범위 안이었어요", MonthlyReport.summary(5, 0, "나", isSelf = true))
    }

    @Test
    fun statsUseCallStatsAndPromotedSignals() {
        val dto = decode(monthly(withNewFields = true, promoted = 2))
        val report = MonthlyReport.fromDto(dto, August, "어머니", isSelf = false, trend = null, today = Today)

        assertEquals(listOf("통화" to "11건", "총 통화" to "118분", "변화 신호" to "2개"), report.stats.map { it.label to it.value + it.unit })
        assertEquals("이번 달 평소와 달라진 신호가 2번 있었어요", report.summary)
        assertTrue(report.calendar != null)
    }

    @Test
    fun oldServerHidesCallNumbersAndCalendar() {
        val dto = decode(monthly(withNewFields = false))
        assertNull(dto.callStats)
        assertNull(dto.callDays)

        val report = MonthlyReport.fromDto(dto, August, "어머니", isSelf = false, trend = null, today = Today)
        assertEquals(listOf("변화 신호"), report.stats.map { it.label })
        assertNull(report.calendar)
        assertNull(WeeklyReport.fromDto(dto, null).callStatsText)
    }

    @Test
    fun weeklyReportShowsCallCountLineOnlyWhenServerSendsIt() {
        val dto = decode(monthly(withNewFields = true))
        assertEquals("통화 11회 · 총 118분", WeeklyReport.fromDto(dto, null).callStatsText)
    }

    @Test
    fun totalMinutesRoundToNearest() {
        fun minutes(seconds: Int) =
            MonthlyReport.fromDto(
                decode(monthly(withNewFields = true, totalSeconds = seconds)), August, "어머니", false, null, Today,
            ).stats[1].value
        assertEquals("0", minutes(29))
        assertEquals("1", minutes(31))
        assertEquals("2", minutes(90))
        assertEquals("118", minutes(7080))
    }

    @Test
    fun calendarStartsOnMondayAndMarksCallAndSignalDays() {
        // 2026-08-01 은 토요일: 월~금 다섯 칸이 빈칸
        val weeks = CallCalendar.weeks(
            August,
            listOf(
                CallDayDto("2026-08-04", callCount = 1, durationSec = 840),
                CallDayDto("2026-08-12", callCount = 2, durationSec = 1260, signal = true),
                CallDayDto("2026-08-31", callCount = 1),
                CallDayDto("not-a-date", callCount = 1),
            ),
            today = LocalDate.parse("2026-08-12"),
        )

        assertEquals(6, weeks.size)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals(List(5) { null }, weeks[0].take(5))
        assertEquals(LocalDate.parse("2026-08-01"), weeks[0][5]?.date)
        assertEquals(LocalDate.parse("2026-08-02"), weeks[0][6]?.date)
        // 8월 3일(월)이 둘째 줄 첫 칸
        assertEquals(LocalDate.parse("2026-08-03"), weeks[1][0]?.date)

        val days = weeks.flatten().filterNotNull().associateBy { it.date.dayOfMonth }
        assertEquals(31, days.size)
        assertEquals(CallDayState.Called, days[4]?.state)
        assertEquals(CallDayState.Signal, days[12]?.state)
        assertEquals(CallDayState.Called, days[31]?.state)
        assertEquals(CallDayState.None, days[5]?.state)
        assertTrue(days[12]!!.isToday)
        assertFalse(days[4]!!.isToday)
        // 31일(월) 뒤 여섯 칸은 빈칸
        assertEquals(LocalDate.parse("2026-08-31"), weeks[5][0]?.date)
        assertEquals(List(6) { null }, weeks[5].drop(1))
    }

    @Test
    fun calendarOfMonthStartingOnMondayHasNoLeadingBlanks() {
        // 2026-06-01 은 월요일, 30일 → 다섯 줄
        val weeks = CallCalendar.weeks(YearMonth.of(2026, 6), emptyList(), today = Today)
        assertEquals(5, weeks.size)
        assertEquals(1, weeks[0][0]?.date?.dayOfMonth)
        assertTrue(weeks.flatten().filterNotNull().all { it.state == CallDayState.None && !it.isToday })
    }

    @Test
    fun emptyMonthDecodesWithEmptyCallDays() {
        val dto = decode(
            monthly(withNewFields = true, analyzed = 0, callCount = 0, totalSeconds = 0)
                .replace(CallDaysJson, "[]"),
        )
        val report = MonthlyReport.fromDto(dto, August, "어머니", false, null, Today)
        assertEquals("이번 달 분석된 통화가 아직 없어요", report.summary)
        assertEquals(listOf("0건", "0분", "0개"), report.stats.map { it.value + it.unit })
        assertTrue(report.calendar!!.flatten().filterNotNull().all { it.state == CallDayState.None })
    }

    private fun decode(json: String): ReportDto = CollogJson.decodeFromString(ReportDto.serializer(), json)

    private fun monthly(
        withNewFields: Boolean,
        promoted: Int = 0,
        analyzed: Int = 8,
        callCount: Int = 11,
        totalSeconds: Int = 7080,
    ): String {
        val signal = """{"signalId":"s","metric":"PAUSE_RATIO","timeSlot":"ALL","consecutiveWeeks":4,"promoted":true,"acute":false,"summaryText":"말 사이 쉼"}"""
        val extra = if (withNewFields) {
            ""","callStats":{"callCount":$callCount,"totalDurationSec":$totalSeconds},"callDays":$CallDaysJson"""
        } else {
            ""
        }
        return """
            {"parentId":"mom","period":"MONTHLY","from":"2026-08-01","to":"2026-08-31","state":"READY",
            "disclaimer":"참고용","promotedSignals":[${List(promoted) { signal }.joinToString(",")}],"acuteSignals":[],
            "conversationItems":{"sleep":["잘 주무셨다"]},
            "repeatObservation":{"count":1,"callsWithRepeat":1,"label":"되물음"},
            "acousticTrends":[],"analyzedCallCount":$analyzed$extra}
        """.trimIndent()
    }

    private companion object {
        val August: YearMonth = YearMonth.of(2026, 8)
        val Today: LocalDate = LocalDate.parse("2026-11-30")
        const val CallDaysJson =
            """[{"date":"2026-08-04","callCount":1,"durationSec":840,"signal":false},{"date":"2026-08-12","callCount":2,"durationSec":1260,"signal":true}]"""
    }
}
