package live.collog.app.features.report

import kotlinx.coroutines.test.runTest
import live.collog.app.TestEnvironment
import live.collog.app.features.report.models.VisitGroup
import live.collog.app.features.report.models.VisitPdfFit
import live.collog.app.features.report.models.VisitSummary
import live.collog.app.features.report.viewmodels.VisitSummaryState
import live.collog.app.features.report.viewmodels.VisitSummaryViewModel
import live.collog.app.shared.models.HealthCondition
import live.collog.app.shared.services.api.CollogJson
import live.collog.app.shared.services.api.VisitSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 계획서 ② 진료 전 요약: 서버 응답 디코딩, 화면·PDF 글, 한 장 넘침 처리, 402·403·404 구분. */
class VisitSummaryTests {
    private val full =
        """
        {"parentId":"mom","from":"2026-07-31","to":"2026-08-29","days":30,"generatedAt":"2026-08-29T03:00:00+00:00",
        "conditions":["FORGETFULNESS","CANCER_X","RHINITIS"],
        "callStats":{"callCount":11,"totalDurationSec":7080,"analyzedCallCount":8},
        "signals":[{"date":"2026-08-12","text":"말 사이 쉼이 4주째 길어지고 있어요","acute":false},{"date":"2026-08-10","text":" ","acute":true}],
        "items":{"symptom":[{"date":"2026-08-25","text":"요즘 기침이 좀 나네","callId":"c1"}],"medication":[],"sleep":[],
        "activity":[{"date":"2026-08-20","text":"산책 다녀왔어","callId":"c2"}]},
        "notes":[{"date":"2026-08-20","category":"SLEEP","text":"밤에 두세 번 깬다고 하심","authorName":"지민"},
        {"date":"2026-08-19","category":"UNKNOWN","text":"메모","authorName":null}],
        "repeatCount":3,
        "safetyNotices":[{"date":"2026-08-24","text":"가슴이 답답하다고 하셨어요. 119 안내를 확인해 주세요."}],
        "disclaimer":"이 요약은 의료 진단이 아니며, 가족 통화에서 나온 말을 날짜별로 모은 참고 자료예요."}
        """.trimIndent()

    private fun decode(json: String): VisitSummaryDto = CollogJson.decodeFromString(VisitSummaryDto.serializer(), json)

    @Test
    fun fullSummaryFollowsTheSectionWording() {
        val summary = VisitSummary.from(decode(full), "엄마", "어머니")

        assertEquals("진료 전 요약 — 엄마", summary.title)
        assertEquals("7월 31일 ~ 8월 29일", summary.periodText)
        // 코드를 한글 이름으로, 모르는 코드는 뺀다
        assertEquals("건망증 · 비염", summary.conditionsText)
        assertEquals("통화 11건 · 총 118분 · 분석 8건", summary.callStatsText)
        // 글이 빈 신호는 뺀다
        assertEquals(listOf("8월 12일 · 말 사이 쉼이 4주째 길어지고 있어요"), summary.signals)
        // 빈 범주는 소제목째 빠지고, 순서는 증상·복약·수면·활동
        assertEquals(
            listOf(
                VisitGroup("증상", listOf("8월 25일 · \"요즘 기침이 좀 나네\"")),
                VisitGroup("활동", listOf("8월 20일 · \"산책 다녀왔어\"")),
            ),
            summary.itemGroups,
        )
        assertEquals(listOf("8월 20일 · 수면 · 밤에 두세 번 깬다고 하심 — 지민", "8월 19일 · 기타 · 메모"), summary.notes)
        assertEquals("3회", summary.repeatText)
        assertEquals(listOf("8월 24일 · 가슴이 답답하다고 하셨어요. 119 안내를 확인해 주세요."), summary.safetyNotices)
        assertFalse(summary.isEmpty)
    }

    @Test
    fun legacyConditionCodesStillShowTheirNamesForDisplayOnly() {
        val dto = decode(
            """{"from":"2026-11-01","to":"2026-11-30",
            "conditions":["HYPERTENSION","DIABETES","DYSLIPIDEMIA","ASTHMA","OBESITY","FORGETFULNESS"]}""",
        )
        assertEquals("고혈압 · 당뇨 · 이상지질혈증 · 천식 · 비만 · 건망증", VisitSummary.from(dto, "엄마", "어머니").conditionsText)
        // 질환 고르는 화면의 선택지는 그대로 새 셋뿐
        assertEquals(listOf("FORGETFULNESS", "RESPIRATORY", "RHINITIS"), HealthCondition.entries.map { it.rawValue })
        assertNull(HealthCondition.from("DIABETES"))
    }

    @Test
    fun emptyPeriodIsEmptyAndHidesZeroRepeats() {
        val dto = decode(
            """
            {"from":"2026-11-17","to":"2026-11-30","days":14,"conditions":["UNKNOWN"],
            "callStats":{"callCount":0,"totalDurationSec":0,"analyzedCallCount":0},
            "signals":[],"items":{"symptom":[],"medication":[],"sleep":[],"activity":[]},"notes":[],
            "repeatCount":0,"safetyNotices":[],"disclaimer":"참고 자료예요."}
            """.trimIndent(),
        )
        val summary = VisitSummary.from(dto, "나", "본인")

        assertTrue(summary.isEmpty)
        assertNull(summary.conditionsText)
        assertNull(summary.callStatsText)
        assertNull(summary.repeatText)
        assertTrue(summary.itemGroups.isEmpty())
    }

    @Test
    fun missingFieldsStillDecode() {
        val summary = VisitSummary.from(decode("""{"from":"2026-08-01","to":"2026-08-30"}"""), "엄마", "어머니")
        assertTrue(summary.isEmpty)
        assertEquals("", summary.disclaimer)
    }

    @Test
    fun pdfKeepsEverythingWhenItFits() {
        val keep = VisitPdfFit.keep(listOf(listOf(10f, 10f), listOf(10f)), fixed = 100f, moreHeight = 10f, available = 200f)
        assertEquals(listOf(2, 1), keep)
    }

    @Test
    fun pdfTrimsTheLongestListFirstAndCountsTheMoreLine() {
        // 고정 100 + 목록(5줄·2줄·1줄, 줄마다 10) = 180 > 160
        val keep = VisitPdfFit.keep(
            listOf(List(5) { 10f }, List(2) { 10f }, listOf(10f)),
            fixed = 100f,
            moreHeight = 10f,
            available = 160f,
        )
        // 첫 목록 5→2(+「외 3건」 한 줄) = 30: 100 + 30 + 20 + 10 = 160
        assertEquals(listOf(2, 2, 1), keep)
        assertEquals("외 3건", VisitPdfFit.moreText(5 - keep[0]))
    }

    @Test
    fun pdfLeavesOneLinePerListBeforeDroppingWholeLists() {
        val lists = listOf(List(4) { 10f }, List(4) { 10f })
        // 한 줄씩만 남겨도(각 10 + 외 10) 넘치면 뒤 목록부터 「외 N건」만 남긴다
        assertEquals(listOf(1, 1), VisitPdfFit.keep(lists, fixed = 0f, moreHeight = 10f, available = 40f))
        assertEquals(listOf(1, 0), VisitPdfFit.keep(lists, fixed = 0f, moreHeight = 10f, available = 30f))
        assertEquals(listOf(0, 0), VisitPdfFit.keep(lists, fixed = 0f, moreHeight = 10f, available = 5f))
    }

    @Test
    fun viewModelAsksForTheChosenDaysAndSeparatesErrors() = runTest {
        val fixture = TestEnvironment()
        try {
            var status = 200
            fixture.respond = { request ->
                assertEquals("/v1/parents/mom/visit-summary", request.url.encodedPath)
                when (status) {
                    200 -> 200 to full
                    402 -> 402 to """{"code":"PREMIUM_REQUIRED","message":"주간 리포트는 프리미엄에서 볼 수 있어요."}"""
                    403 -> 403 to """{"code":"SCOPE_DENIED","message":"공유하지 않았어요"}"""
                    else -> status to """{"detail":"Not Found"}"""
                }
            }
            val model = VisitSummaryViewModel("mom", "엄마", "어머니")
            model.load(fixture.environment)
            assertEquals("30", fixture.requests.last().url.queryParameter("days"))
            assertTrue(model.state is VisitSummaryState.Ready)

            model.select(90, fixture.environment)
            assertEquals("90", fixture.requests.last().url.queryParameter("days"))

            status = 402
            model.load(fixture.environment)
            assertEquals(VisitSummaryState.PremiumRequired, model.state)

            status = 403
            model.load(fixture.environment)
            assertEquals(VisitSummaryState.NotShared, model.state)

            status = 404
            model.load(fixture.environment)
            assertEquals(VisitSummaryState.NotReady, model.state)

            status = 500
            model.load(fixture.environment)
            assertTrue(model.state is VisitSummaryState.Error)
        } finally {
            fixture.cleanUp()
        }
    }

    @Test
    fun guestSeesASampleWithoutNetwork() = runTest {
        val fixture = TestEnvironment()
        try {
            fixture.environment.settings.isGuestMode = true
            val model = VisitSummaryViewModel(null, "어머니", "어머니")
            model.load(fixture.environment)
            val state = model.state as VisitSummaryState.Ready
            assertFalse(state.summary.isEmpty)
            assertTrue(fixture.paths.isEmpty())
        } finally {
            fixture.cleanUp()
        }
    }

    @Test
    fun dayOptionTitles() {
        assertEquals(listOf("2주", "1달", "3달"), VisitSummaryViewModel.dayOptions.map(VisitSummaryViewModel::title))
    }
}
