package live.collog.app.features.timeline.models

import java.time.YearMonth
import live.collog.app.features.report.models.MonthlyReport
import live.collog.app.shared.services.api.ApiFormat

/** 리포트 탭의 「주간 | 월간」 고르기. */
enum class ReportPeriod(val title: String) { Weekly("주간"), Monthly("월간") }

/** 리포트 「월간」 한 달. [offset]은 이번 달에서 떨어진 달 수(0 = 이번 달, 음수 = 지난달). 상태 칸은 [TimelineWeekPage]와 같다. */
data class MonthlyReportPage(
    val offset: Int,
    /** 못 받았으면 null(오류·공유 꺼짐·무료는 아래 칸으로 안다). */
    val report: MonthlyReport? = null,
    val isLoaded: Boolean = false,
    val reportError: String? = null,
    val reportNotShared: Boolean = false,
    val reportPremiumRequired: Boolean = false,
) {
    val month: YearMonth get() = month(offset)

    val title: String get() = "${month.year}년 ${month.monthValue}월"

    val rangeText: String
        get() = ApiFormat.shortRange(month.atDay(1).toString(), month.atEndOfMonth().toString())

    companion object {
        /** 주와 같은 「오늘」([TimelineWeekPage.today])에서 [offset]달 떨어진 달. */
        fun month(offset: Int): YearMonth = YearMonth.from(TimelineWeekPage.today()).plusMonths(offset.toLong())
    }
}
