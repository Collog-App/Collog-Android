package live.collog.app.features.home

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import live.collog.app.MemoryPreferences
import live.collog.app.TestEnvironment
import live.collog.app.features.home.models.FamilyContact
import live.collog.app.features.home.models.NextCallChecklist
import live.collog.app.features.home.models.NextCallItem
import live.collog.app.features.home.viewmodels.HomeViewModel
import live.collog.app.shared.services.NextCallChecks
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.CollogJson
import live.collog.app.shared.services.api.ExtractionDto
import live.collog.app.shared.services.api.SignalDto
import live.collog.app.shared.services.api.SignalsResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 계획서 ③ 「다음 통화에 확인할 것」: 줄 고르기, 신호와 통화 짝짓기, 체크 저장, 홈 불러오기. */
class NextCallChecklistTests {
    private val start = Instant.parse("2026-11-29T14:50:00Z") // 서울 11월 29일 23:50
    private val end = Instant.parse("2026-11-29T15:05:00Z") // 서울 11월 30일 00:05

    private fun call(id: String = "c1", state: String = "ANALYZED", startedAt: Instant = start, endedAt: Instant? = end) =
        CallSummaryDto(callId = id, parentId = "mom", state = state, startedAt = startedAt, endedAt = endedAt, durationSec = 900, recorded = true)

    private fun extraction(symptom: String? = null, medication: String? = null, activity: String? = null, sleep: String? = null) =
        ExtractionDto("c1", "OK", symptom = symptom, medication = medication, activity = activity, sleep = sleep)

    private fun signal(observedAt: String?, promoted: Boolean = true, acute: Boolean = false) =
        SignalDto("s", "SPEECH_RATE", "ALL", 4, promoted, acute, observedAt = observedAt)

    @Test
    fun signalLineComesFirstThenSymptomMedicationSleepActivityUpToThree() {
        val all = extraction(symptom = "기침", medication = "혈압약", activity = "산책", sleep = "잠")
        assertEquals(
            listOf("signal", "symptom", "medication"),
            NextCallChecklist.items(all, hasSignal = true).map { it.key },
        )
        assertEquals(
            listOf("symptom", "medication", "sleep"),
            NextCallChecklist.items(all, hasSignal = false).map { it.key },
        )
        assertEquals(
            listOf("컨디션이 평소와 같은지 여쭤보기", "최근 통화에서 나눈 활동 이야기에서 달라진 점이 있어요?"),
            NextCallChecklist.items(extraction(activity = "산책", symptom = " "), hasSignal = true).map { it.text },
        )
        assertTrue(NextCallChecklist.items(extraction(), hasSignal = false).isEmpty())
        assertTrue(NextCallChecklist.items(null, hasSignal = false).isEmpty())
    }

    @Test
    fun signalBelongsToTheCallWhenObservedBetweenStartAndEnd() {
        val call = call()
        assertTrue(NextCallChecklist.hasSignal(call, listOf(signal("2026-11-29T15:05:00+00:00"))))
        // 서버 저장 정밀도 차이(1분 안)
        assertTrue(NextCallChecklist.hasSignal(call, listOf(signal("2026-11-29T15:05:40.123456"))))
        assertTrue(NextCallChecklist.hasSignal(call, listOf(signal("2026-11-29T15:05:00Z", promoted = false, acute = true))))
        // 앞 통화의 신호, 신호가 아닌 측정값, 시각 없음은 짝이 아니다
        assertFalse(NextCallChecklist.hasSignal(call, listOf(signal("2026-11-28T10:00:00Z"))))
        assertFalse(NextCallChecklist.hasSignal(call, listOf(signal("2026-11-29T15:05:00Z", promoted = false))))
        assertFalse(NextCallChecklist.hasSignal(call, listOf(signal(null))))
    }

    @Test
    fun checklistUsesTheSeoulDateOfTheLatestAnalyzedCall() {
        val latest = NextCallChecklist.latestAnalyzed(
            listOf(
                call("old", startedAt = start.minusSeconds(86_400), endedAt = end.minusSeconds(86_400)),
                call("c1"),
                call("processing", state = "PROCESSING", startedAt = end, endedAt = null),
            ),
        )
        assertEquals("c1", latest?.callId)

        val checklist = NextCallChecklist.from(latest!!, extraction(sleep = "잠"), emptyList())!!
        assertEquals(LocalDate.parse("2026-11-30"), checklist.callDate)
        assertEquals("엄마님과 11월 30일 통화에서 나온 이야기예요", checklist.subtitle("엄마"))

        assertNull(NextCallChecklist.from(call(state = "ANALYSIS_EXCLUDED"), extraction(sleep = "잠"), emptyList()))
        assertNull(NextCallChecklist.from(latest, extraction(), emptyList()))
        assertNull(NextCallChecklist.latestAnalyzed(listOf(call(state = "ENDED"))))
    }

    @Test
    fun checksAreSavedPerCallAndCollapseWhenAllAreDone() {
        val preferences = MemoryPreferences()
        val checks = NextCallChecks(preferences)
        val items = listOf(NextCallItem("signal", "컨디션"), NextCallItem("sleep", "수면"))
        val first = NextCallChecklist("c1", LocalDate.parse("2026-11-30"), items)

        checks.setChecked("c1", items[0], true)
        assertFalse(checks.isDone(first))
        assertEquals(listOf("sleep"), checks.unchecked(first).map { it.key })

        checks.setChecked("c1", items[1], true)
        assertTrue(checks.isDone(first))
        assertTrue(checks.unchecked(first).isEmpty())

        // 앱을 다시 켜도 남는다
        val reopened = NextCallChecks(preferences)
        assertTrue(reopened.isDone(first))
        // 새 분석 통화는 새 목록
        assertFalse(reopened.isDone(first.copy(callId = "c2")))

        reopened.setChecked("c1", items[0], false)
        assertFalse(NextCallChecks(preferences).isChecked("c1", items[0]))
    }

    @Test
    fun signalsDecodeWithAndWithoutObservedAt() {
        val body = """{"signals":[{"signalId":"a","metric":"SPEECH_RATE","timeSlot":"ALL","consecutiveWeeks":4,"promoted":true,"acute":false,
            "observedAt":"2026-11-29T15:05:00+00:00","vsAnchor":null,"vsRolling":null},
            {"signalId":"b","metric":"SPEECH_RATE","timeSlot":"ALL","consecutiveWeeks":0,"promoted":false,"acute":true}]}"""
        val signals = CollogJson.decodeFromString(SignalsResponse.serializer(), body).signals
        assertEquals("2026-11-29T15:05:00+00:00", signals[0].observedAt)
        assertNull(signals[1].observedAt)
    }

    private val mom = FamilyContact("m1", "mom", "엄마", "MOTHER", "어머니")

    private val callsJson =
        """{"calls":[{"callId":"c1","parentId":"mom","state":"ANALYZED","startedAt":"2026-11-29T14:50:00Z","endedAt":"2026-11-29T15:05:00Z","durationSec":900,"recorded":true}]}"""

    @Test
    fun homeBuildsTheCardFromTheCallsItAlreadyHas() = runTest {
        val fixture = TestEnvironment()
        try {
            fixture.respond = { request ->
                when (request.url.encodedPath) {
                    "/v1/parents/mom/calls" -> 200 to callsJson
                    "/v1/parents/mom/baseline" -> 200 to """{"baselines":[]}"""
                    // 무료라 리포트가 막혀도 카드는 무료다
                    "/v1/parents/mom/reports" -> 402 to """{"code":"PREMIUM_REQUIRED","message":"막힘"}"""
                    "/v1/calls/c1/extraction" -> 200 to """{"callId":"c1","parseStatus":"OK","symptom":"기침이 나네"}"""
                    "/v1/parents/mom/signals" -> if (request.url.queryParameter("filter") == "ACUTE") {
                        200 to """{"signals":[]}"""
                    } else {
                        200 to """{"signals":[{"signalId":"a","metric":"SPEECH_RATE","timeSlot":"ALL","consecutiveWeeks":4,"promoted":true,"acute":false,"observedAt":"2026-11-29T15:05:00+00:00"}]}"""
                    }
                    else -> error("Unexpected ${request.url.encodedPath}")
                }
            }
            val model = HomeViewModel()
            model.refresh(fixture.environment, contact = mom)
            fixture.paths.clear()
            model.loadNextCall(fixture.environment, mom)

            val checklist = model.nextCall
            assertNotNull(checklist)
            assertEquals(listOf("signal", "symptom"), checklist!!.items.map { it.key })
            // 통화 목록은 다시 받지 않는다
            assertTrue(fixture.paths.none { it.endsWith("/calls") })
        } finally {
            fixture.cleanUp()
        }
    }

    @Test
    fun homeHidesTheCardWithoutAnalyzedCalls() = runTest {
        val fixture = TestEnvironment()
        try {
            fixture.respond = { request ->
                when (request.url.encodedPath) {
                    "/v1/parents/mom/calls" -> 200 to """{"calls":[]}"""
                    "/v1/parents/mom/baseline" -> 200 to """{"baselines":[]}"""
                    else -> 500 to "{}"
                }
            }
            val model = HomeViewModel()
            model.refresh(fixture.environment, contact = mom)
            fixture.paths.clear()
            model.loadNextCall(fixture.environment, mom)
            assertNull(model.nextCall)
            assertTrue(fixture.paths.isEmpty())
        } finally {
            fixture.cleanUp()
        }
    }

    @Test
    fun guestSeesASampleCardWithoutRequests() = runTest {
        val fixture = TestEnvironment()
        try {
            fixture.environment.settings.isGuestMode = true
            val model = HomeViewModel()
            model.loadNextCall(fixture.environment, FamilyContact.samples.first())
            assertEquals(2, model.nextCall?.items?.size)
            model.loadNextCall(fixture.environment, FamilyContact.samples.last())
            assertEquals(listOf("activity"), model.nextCall?.items?.map { it.key })
            assertTrue(fixture.paths.isEmpty())
        } finally {
            fixture.cleanUp()
        }
    }
}
