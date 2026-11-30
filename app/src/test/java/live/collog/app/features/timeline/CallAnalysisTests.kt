package live.collog.app.features.timeline

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import live.collog.app.TestEnvironment
import live.collog.app.features.home.models.FamilyContact
import live.collog.app.features.timeline.models.CallAnalysis
import live.collog.app.features.timeline.models.CallAnalysisBundle
import live.collog.app.features.timeline.models.CallAnalysisState
import live.collog.app.features.timeline.models.fromBundle
import live.collog.app.features.timeline.viewmodels.CallAnalysisViewModel
import live.collog.app.shared.services.api.AcousticFeatureDto
import live.collog.app.shared.services.api.AcousticFeaturesDto
import live.collog.app.shared.services.api.ApiUser
import live.collog.app.shared.services.api.BaselineDto
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.ExtractionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 피그마 「최종본」 통화 분석(269:5235). iOS에는 없는 화면이라 옮길 테스트가 없다. */
class CallAnalysisTests {
    private val zone = ZoneId.of("Asia/Seoul")
    private val now = Instant.parse("2026-11-05T03:00:00Z") // 한국 시간 11월 5일 낮 12시

    private fun call(startedAt: Instant = now) = CallSummaryDto(
        callId = "call-1",
        parentId = "mom",
        state = "ANALYZED",
        startedAt = startedAt,
        durationSec = 600,
        recorded = true,
    )

    private fun cough(value: Double?, status: String = "OK") =
        AcousticFeatureDto(metric = "COUGH_EVENTS", value = value, unit = "회", status = status)

    private fun speech(value: Double?, status: String = "OK") =
        AcousticFeatureDto(metric = "SPEECH_RATE", value = value, unit = "음절/분", status = status)

    private fun extraction(
        symptom: String? = null,
        medication: String? = null,
        activity: String? = null,
        sleep: String? = null,
    ) = ExtractionDto("call-1", "OK", symptom, medication, activity, sleep)

    private fun analysis(
        features: List<AcousticFeatureDto>? = emptyList(),
        extraction: ExtractionDto? = extraction(),
        baselines: Map<String, BaselineDto> = emptyMap(),
        startedAt: Instant = now,
    ) = CallAnalysis.fromBundle(
        CallAnalysisBundle(
            call = call(startedAt),
            features = features?.let { AcousticFeaturesDto("call-1", it) },
            extraction = extraction,
            transcript = null,
        ),
        baselines,
        now = now,
        zone = zone,
    )

    @Test
    fun coughLineUsesMeasuredCount() {
        assertEquals("기침을 총 5번 하셨어요", analysis(listOf(cough(5.0))).acoustic)
        // 타임라인 카드와 같이 반올림한다
        assertEquals("기침을 총 3번 하셨어요", analysis(listOf(cough(2.5))).acoustic)
        assertEquals("이번 통화에서는 기침이 없었어요", analysis(listOf(cough(0.0))).acoustic)
        assertEquals(
            "기침을 총 5번 하셨어요\n말씀 속도는 분당 210음절이었어요",
            analysis(listOf(speech(209.6), cough(5.0))).acoustic,
        )
    }

    @Test
    fun acousticShowsOnlyMeasuredMetrics() {
        // 서버는 기침 감지기 검증 전까지 값 없이 UNMEASURABLE 로 보낸다 → 기침 줄을 빼고 잰 값만
        assertEquals(
            "말씀 속도는 분당 210음절이었어요",
            analysis(listOf(cough(null, status = "UNMEASURABLE"), speech(210.0))).acoustic,
        )
        assertEquals(
            "이번 통화에서는 계산된 음향 지표가 없어요",
            analysis(listOf(cough(null, status = "UNMEASURABLE"), speech(null, status = "UNMEASURABLE"))).acoustic,
        )
        assertEquals("이번 통화에서는 계산된 음향 지표가 없어요", analysis(emptyList()).acoustic)
        assertEquals("이번 통화에서는 계산된 음향 지표가 없어요", analysis(features = null).acoustic)
    }

    @Test
    fun conversationUsesTimelineStory() {
        val item = analysis(extraction = extraction(medication = "혈압약을 아침에 못 챙기셨어요", sleep = "잠을 깊게 못 주무셨어요"))
        assertEquals("혈압약을 아침에 못 챙기셨어요\n잠을 깊게 못 주무셨어요", item.conversation)
        assertEquals("이번 통화에서는 기록된 건강 이야기가 없었어요.", analysis(extraction = extraction()).conversation)
        assertEquals("아직 정리된 대화 항목이 없어요.", analysis(extraction = null).conversation)
    }

    @Test
    fun summaryIsShownSeparatelyFromHealthItems() {
        val item = analysis(
            extraction = ExtractionDto("call-1", "OK", sleep = "잠을 깊게 못 주무셨어요", summary = "주말 나들이 이야기를 하셨어요."),
        )
        assertEquals("주말 나들이 이야기를 하셨어요.", item.summary)
        // 「건강 대화 항목」에는 요약을 다시 넣지 않는다
        assertEquals("잠을 깊게 못 주무셨어요", item.conversation)
        assertEquals(null, analysis(extraction = ExtractionDto("call-1", "OK", summary = " ")).summary)
        assertEquals(null, analysis(extraction = null).summary)
    }

    @Test
    fun nextCallChecklistReplacesTheSingleRecommendation() {
        val checklist = analysis(extraction = extraction(medication = "혈압약", sleep = "잠")).nextCall!!
        assertEquals("call-1", checklist.callId)
        // 복약 다음 수면(빈 항목은 건너뛴다), 질문은 홈 「다음 통화에서 물어보기」 표
        assertEquals(
            listOf("최근 통화에서 나눈 약 이야기에서 더 알려주실 내용이 있어요?", "최근 통화에서 나눈 수면 이야기는 요즘 어때요?"),
            checklist.items.map { it.text },
        )
        assertEquals(null, analysis(extraction = extraction(symptom = "  ")).nextCall)
        assertEquals(null, analysis(extraction = null).nextCall)
    }

    @Test
    fun baselineUsesTimelineGaugesOrCollectingNotice() {
        assertEquals(
            "아직 평소 범위를 모으는 중이에요. 통화가 쌓이면 변화를 보여드릴게요.",
            analysis(listOf(AcousticFeatureDto("PAUSE_RATIO", 0.2, "%", "OK"))).baseline,
        )

        val ready = BaselineDto(
            metric = "PAUSE_RATIO", timeSlot = "ALL", kind = "ROLLING", status = "READY",
            sampleCount = 10, requiredCount = 5, median = 0.2, mad = 0.05,
        )
        val compared = analysis(
            features = listOf(AcousticFeatureDto("PAUSE_RATIO", 0.21, "%", "OK")),
            baselines = mapOf("PAUSE_RATIO" to ready),
        )
        assertEquals("말 사이 쉼: 평소 범위 안", compared.baseline)
    }

    @Test
    fun dayTextCountsCalendarDays() {
        assertEquals("오늘 통화", analysis(startedAt = Instant.parse("2026-11-04T15:30:00Z")).dayText)
        assertEquals("어제 통화", analysis(startedAt = Instant.parse("2026-11-04T14:30:00Z")).dayText)
        assertEquals("5일 전 통화", analysis(startedAt = Instant.parse("2026-10-31T03:00:00Z")).dayText)
    }

    @Test
    fun subjectNameComesFromFamilyThenMe() {
        val item = analysis()
        val mom = FamilyContact("m1", "mom", "김영희", "MOTHER", "")
        val me = ApiUser(id = "mom", role = "PARENT", name = "나")
        assertEquals("김영희", item.subjectName(listOf(mom), me))
        assertEquals("나", item.subjectName(emptyList(), me))
        assertEquals("가족", item.subjectName(emptyList(), me.copy(id = "other")))
        // 다른 화면처럼 닉네임이 있으면 닉네임
        assertEquals("Emul1", item.subjectName(emptyList(), me.copy(nickname = "Emul1")))
    }

    private fun withFixture(body: suspend (TestEnvironment) -> Unit) = runTest {
        val fixture = TestEnvironment()
        try {
            body(fixture)
        } finally {
            fixture.cleanUp()
        }
    }

    private fun callJson(state: String, reason: String? = null) =
        """{"callId":"c1","parentId":"mom","childId":"me","state":"$state","startedAt":"2026-11-05T03:00:00Z","durationSec":600,"recorded":true""" +
            (reason?.let { ""","recordingDisabledReason":"$it"""" } ?: "") + "}"

    private fun serve(
        fixture: TestEnvironment,
        state: String,
        extractionStatus: Int = 200,
        extractionBody: String? = null,
        reason: String? = null,
    ) {
        fixture.respond = { request ->
            when (request.url.encodedPath) {
                "/v1/calls/c1" -> 200 to callJson(state, reason)
                "/v1/calls/c1/extraction" ->
                    if (extractionBody != null) {
                        extractionStatus to extractionBody
                    } else if (extractionStatus == 200) {
                        200 to """{"callId":"c1","parseStatus":"OK","sleep":"잠을 깊게 못 주무셨어요","facts":[]}"""
                    } else {
                        extractionStatus to """{"code":"NOT_FOUND","message":"추출 결과가 아직 없습니다"}"""
                    }
                "/v1/calls/c1/acoustic-features" ->
                    200 to """{"callId":"c1","audioSource":"DEVICE_RAW","features":[{"metric":"COUGH_EVENTS","value":5.0,"unit":"회","status":"OK"}]}"""
                "/v1/parents/mom/baseline" -> 200 to """{"baselines":[]}"""
                else -> 404 to """{"code":"NOT_FOUND","message":"통화를 찾을 수 없습니다"}"""
            }
        }
    }

    @Test
    fun analyzedCallLoadsExtractionAndAcousticFeatures() = withFixture { fixture ->
        serve(fixture, "ANALYZED")
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val state = model.state as CallAnalysisState.Ready
        assertEquals("잠을 깊게 못 주무셨어요", state.analysis.conversation)
        assertEquals("기침을 총 5번 하셨어요", state.analysis.acoustic)
        assertEquals("mom", state.analysis.subjectId)
        assertTrue("/v1/parents/mom/baseline" in fixture.paths)
    }

    @Test
    fun analysisCardAddsTheSignalLineFromAcuteSignalsWhenPromotedIsLocked() = withFixture { fixture ->
        serve(fixture, "ANALYZED")
        val base = fixture.respond
        fixture.respond = { request ->
            if (request.url.encodedPath == "/v1/parents/mom/signals") {
                when (request.url.queryParameter("filter")) {
                    // 무료라 PROMOTED 는 402, ACUTE 는 열린다
                    "PROMOTED" -> 402 to """{"code":"PREMIUM_REQUIRED","message":"주간 리포트는 프리미엄에서 볼 수 있어요."}"""
                    else -> 200 to """{"signals":[{"signalId":"s1","metric":"PAUSE_RATIO","timeSlot":"ALL","consecutiveWeeks":0,
                        "promoted":false,"acute":true,"acuteText":"말 사이 쉼, 지난달 대비 +30%","observedAt":"2026-11-05T03:00:20+00:00"}]}"""
                }
            } else {
                base(request)
            }
        }
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val checklist = (model.state as CallAnalysisState.Ready).analysis.nextCall!!
        assertEquals(
            listOf("컨디션이 평소와 같은지 여쭤보기", "최근 통화에서 나눈 수면 이야기는 요즘 어때요?"),
            checklist.items.map { it.text },
        )
    }

    @Test
    fun myOwnCallHasNoNextCallCardAndSkipsSignals() = withFixture { fixture ->
        fixture.respond = { request ->
            when (request.url.encodedPath) {
                "/v1/calls/c1" ->
                    200 to """{"callId":"c1","parentId":"me","childId":"mom","state":"ANALYZED","startedAt":"2026-11-05T03:00:00Z","durationSec":600,"recorded":true}"""
                "/v1/calls/c1/extraction" -> 200 to """{"callId":"c1","parseStatus":"OK","sleep":"잘 잤어","facts":[]}"""
                "/v1/parents/me/baseline" -> 200 to """{"baselines":[]}"""
                else -> 404 to "{}"
            }
        }
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        assertEquals(null, (model.state as CallAnalysisState.Ready).analysis.nextCall)
        assertTrue(fixture.paths.none { it.endsWith("/signals") })
    }

    @Test
    fun processingCallIsPendingWithoutLoadingResults() = withFixture { fixture ->
        for (state in listOf("ENDED", "PROCESSING")) {
            serve(fixture, state)
            fixture.paths.clear()
            val model = CallAnalysisViewModel("c1")
            model.load(fixture.environment)

            assertEquals(CallAnalysisState.Pending, model.state)
            assertEquals(listOf("/v1/calls/c1"), fixture.paths.toList())
        }
    }

    @Test
    fun missingExtractionMeansNotReadyYet() = withFixture { fixture ->
        serve(fixture, "ANALYZED", extractionStatus = 404)
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)
        assertEquals(CallAnalysisState.Pending, model.state)
    }

    @Test
    fun excludedAndFailedCallsAreUnavailable() = withFixture { fixture ->
        serve(fixture, "ANALYSIS_EXCLUDED")
        val excluded = CallAnalysisViewModel("c1")
        excluded.load(fixture.environment)
        assertEquals("분석 대상에서 제외된 통화예요.", (excluded.state as CallAnalysisState.Unavailable).title)

        serve(fixture, "ANALYSIS_FAILED")
        fixture.paths.clear() // 제외된 통화는 응급 안내를 보려고 extraction 을 읽는다. 실패한 통화는 읽지 않는다.
        val failed = CallAnalysisViewModel("c1")
        failed.load(fixture.environment)
        assertEquals("통화를 분석하지 못했어요.", (failed.state as CallAnalysisState.Unavailable).title)
        assertFalse(fixture.paths.any { it.endsWith("/extraction") })
    }

    @Test
    fun callSkippedAfterTheMonthlyQuotaIsMarkedWithoutAskingForResults() = withFixture { fixture ->
        serve(fixture, "ANALYSIS_EXCLUDED", reason = "ANALYSIS_QUOTA_EXCEEDED")
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val state = model.state as CallAnalysisState.Unavailable
        assertTrue(state.quotaExceeded)
        assertEquals("분석 대상에서 제외된 통화예요.", state.title)
        // 음성 인식을 돌리지 않아 요약이 없으니 묻지 않는다
        assertEquals(listOf("/v1/calls/c1"), fixture.paths.toList())

        // 다른 사유로 빠진 통화는 지금처럼
        serve(fixture, "ANALYSIS_EXCLUDED", reason = "CONSENT_DENIED")
        val other = CallAnalysisViewModel("c1")
        other.load(fixture.environment)
        assertFalse((other.state as CallAnalysisState.Unavailable).quotaExceeded)
    }

    @Test
    fun excludedCallShowsSafetyNoticeWhenServerHasOne() = withFixture { fixture ->
        serve(
            fixture,
            "ANALYSIS_EXCLUDED",
            extractionBody = """{"callId":"c1","parseStatus":"EXCLUDED","facts":[],"safetyNotice":"응급 안내 문구"}""",
        )
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val state = model.state as CallAnalysisState.Unavailable
        assertEquals("분석 대상에서 제외된 통화예요.", state.title)
        assertEquals("응급 안내 문구", state.safetyNotice)
        assertEquals(null, state.summary)
    }

    @Test
    fun excludedCallShowsSummaryWhenServerHasOne() = withFixture { fixture ->
        serve(
            fixture,
            "ANALYSIS_EXCLUDED",
            extractionBody = """{"callId":"c1","parseStatus":"EXCLUDED","facts":[],"summary":"곧 다시 전화하겠다고 하셨어요."}""",
        )
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val state = model.state as CallAnalysisState.Unavailable
        assertEquals("곧 다시 전화하겠다고 하셨어요.", state.summary)
        assertEquals(null, state.safetyNotice)
        // 요약과 응급 안내는 한 번 받은 추출 결과에서 함께 읽는다
        assertEquals(1, fixture.paths.count { it.endsWith("/extraction") })
        assertFalse(fixture.paths.any { it.endsWith("/acoustic-features") })
    }

    @Test
    fun analyzedCallCarriesSummary() = withFixture { fixture ->
        serve(
            fixture,
            "ANALYZED",
            extractionBody = """{"callId":"c1","parseStatus":"OK","sleep":"잘 주무셨어요","facts":[],"summary":"텃밭 이야기를 하셨어요."}""",
        )
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)

        val state = model.state as CallAnalysisState.Ready
        assertEquals("텃밭 이야기를 하셨어요.", state.analysis.summary)
        assertEquals("잘 주무셨어요", state.analysis.conversation)
    }

    @Test
    fun excludedCallWithoutNoticeKeepsPlainScreen() = withFixture { fixture ->
        for (status in listOf(404, 500)) {
            serve(fixture, "ANALYSIS_EXCLUDED", extractionStatus = status)
            val model = CallAnalysisViewModel("c1")
            model.load(fixture.environment)
            val state = model.state as CallAnalysisState.Unavailable
            assertEquals("분석 대상에서 제외된 통화예요.", state.title)
            assertEquals(null, state.safetyNotice)
        }
        serve(fixture, "ANALYSIS_EXCLUDED", extractionBody = """{"callId":"c1","parseStatus":"EXCLUDED","facts":[]}""")
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)
        assertEquals(null, (model.state as CallAnalysisState.Unavailable).safetyNotice)
    }

    @Test
    fun otherServerErrorsShowTheMessage() = withFixture { fixture ->
        serve(fixture, "ANALYZED", extractionStatus = 500)
        val model = CallAnalysisViewModel("c1")
        model.load(fixture.environment)
        assertEquals(CallAnalysisState.Error("추출 결과가 아직 없습니다"), model.state)

        fixture.respond = { 404 to """{"code":"NOT_FOUND","message":"통화를 찾을 수 없습니다"}""" }
        model.load(fixture.environment)
        assertEquals(CallAnalysisState.Error("통화를 찾을 수 없습니다"), model.state)
    }
}
