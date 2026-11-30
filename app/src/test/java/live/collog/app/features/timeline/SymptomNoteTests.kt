package live.collog.app.features.timeline

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import live.collog.app.TestEnvironment
import live.collog.app.features.timeline.models.CallTimelineEntry
import live.collog.app.features.timeline.models.SymptomNoteInput
import live.collog.app.features.timeline.models.TimelineItem
import live.collog.app.features.timeline.models.TimelineWeekPage
import live.collog.app.features.timeline.models.caption
import live.collog.app.features.timeline.models.timelineItems
import live.collog.app.features.timeline.viewmodels.TimelineViewModel
import live.collog.app.shared.models.NoteCategory
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.CollogJson
import live.collog.app.shared.services.api.SymptomNoteDto
import live.collog.app.shared.services.api.SymptomNotesResponse
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 계획서 ④ 직접 기록: 입력 규칙, 표시 문구, 통화와 섞는 순서, 디코딩, 불러오기·저장·지우기. */
class SymptomNoteTests {
    private val originalToday = TimelineWeekPage.today

    @Before
    fun fixToday() {
        TimelineWeekPage.today = { LocalDate.parse("2026-10-24") }
    }

    @After
    fun restoreToday() {
        TimelineWeekPage.today = originalToday
    }

    private fun note(id: String, date: String, mine: Boolean = false, author: String? = "지민", category: String = "SLEEP") =
        SymptomNoteDto(id = id, authorName = author, observedOn = date, category = category, text = "메모 $id", mine = mine)

    @Test
    fun inputRulesMatchTheServer() {
        assertFalse(SymptomNoteInput.canSave("   "))
        assertTrue(SymptomNoteInput.canSave(" 무릎이 아프다고 하셨어요 "))
        assertEquals(200, SymptomNoteInput.limit("가".repeat(250)).length)
        assertTrue(SymptomNoteInput.canSave("가".repeat(200)))
        assertFalse(SymptomNoteInput.canSave("가".repeat(201)))

        val today = LocalDate.parse("2028-02-29")
        assertEquals(LocalDate.parse("2027-02-28"), SymptomNoteInput.earliest(today))
        assertTrue(SymptomNoteInput.isSelectable(LocalDate.parse("2027-02-28"), today))
        assertFalse(SymptomNoteInput.isSelectable(LocalDate.parse("2027-02-27"), today))
        assertFalse(SymptomNoteInput.isSelectable(LocalDate.parse("2028-03-01"), today))
    }

    @Test
    fun captionShowsCategoryAndWhoWroteIt() {
        assertEquals("직접 기록 · 수면 · 지민", note("a", "2026-10-20").caption())
        assertEquals("직접 기록 · 수면 · 내가 씀", note("a", "2026-10-20", mine = true).caption())
        assertEquals("직접 기록 · 기타 · 가족", note("a", "2026-10-20", author = null, category = "NEW").caption())
        assertEquals(
            listOf("증상", "복약", "수면", "식사", "기억", "기타"),
            NoteCategory.entries.map { it.title },
        )
    }

    @Test
    fun notesAreMixedWithCallsByDateNewestFirst() {
        fun call(id: String, startedAt: String) =
            CallSummaryDto(callId = id, parentId = "mom", state = "ANALYZED", startedAt = Instant.parse(startedAt), recorded = true)
        fun entry(id: String) = CallTimelineEntry.sample.copy(callId = id)
        val page = TimelineWeekPage(
            offset = 0,
            // 서울 날짜: c1 = 10월 22일, c2 = 10월 20일(UTC 15시 = 서울 다음 날 0시 전이라 20일)
            calls = listOf(call("c1", "2026-10-22T01:00:00Z"), call("c2", "2026-10-20T14:00:00Z")),
            entries = listOf(entry("c1"), entry("c2")),
            notes = listOf(note("n1", "2026-10-23"), note("n2", "2026-10-22"), note("n3", "2026-10-19")),
        )

        val order = page.timelineItems().map {
            when (it) {
                is TimelineItem.Call -> it.entry.callId
                is TimelineItem.Note -> it.note.id
            }
        }
        // 같은 날(22일)이면 통화가 먼저
        assertEquals(listOf("n1", "c1", "n2", "c2", "n3"), order)
        // 메모가 없으면 통화 카드 그대로
        assertEquals(2, page.copy(notes = emptyList()).timelineItems().size)
    }

    @Test
    fun notesDecodeFromTheServerShape() {
        val body = """{"notes":[{"id":"n1","parentId":"mom","authorId":"me","authorName":"테스터","observedOn":"2026-10-20",
            "category":"SYMPTOM","text":"무릎이 아프다고 하셨어요","createdAt":"2026-10-20T10:00:00+09:00","mine":true}]}"""
        val note = CollogJson.decodeFromString(SymptomNotesResponse.serializer(), body).notes.single()
        assertEquals("2026-10-20", note.observedOn)
        assertTrue(note.mine)
        assertEquals("직접 기록 · 증상 · 내가 씀", note.caption())
        assertTrue(CollogJson.decodeFromString(SymptomNotesResponse.serializer(), "{}").notes.isEmpty())
    }

    private fun withFixture(body: suspend (TestEnvironment) -> Unit) = runTest {
        val fixture = TestEnvironment()
        try {
            body(fixture)
        } finally {
            fixture.cleanUp()
        }
    }

    private fun Request.path() = url.encodedPath

    private val notesJson =
        """{"notes":[{"id":"n1","parentId":"mom","authorId":"dad","authorName":"아빠","observedOn":"2026-10-20","category":"SLEEP","text":"밤에 깨셨대","mine":false}]}"""

    private suspend fun serve(fixture: TestEnvironment, notes: (Request) -> Pair<Int, String>) {
        fixture.respond = { request ->
            val path = request.path()
            when {
                path.endsWith("/members") ->
                    200 to """{"members":[{"memberId":"m1","userId":"mom","name":"엄마","relation":"MOTHER","status":"ACTIVE"}]}"""
                path.endsWith("/baseline") -> 200 to """{"baselines":[]}"""
                path.endsWith("/calls") -> 200 to """{"calls":[]}"""
                path.contains("symptom-notes") -> notes(request)
                else -> 404 to "{}"
            }
        }
        fixture.environment.family.refresh(fixture.environment)
        fixture.requests.clear()
    }

    @Test
    fun timelineLoadsTheWeekNotesAndOnlyOnTheTimelineTab() = withFixture { fixture ->
        serve(fixture) { 200 to notesJson }
        val model = TimelineViewModel()
        model.loadPage(0, fixture.environment)

        val request = fixture.requests.single { it.path() == "/v1/parents/mom/symptom-notes" }
        assertEquals("2026-10-19", request.url.queryParameter("from"))
        assertEquals("2026-10-25", request.url.queryParameter("to"))
        assertEquals(listOf("n1"), model.page(0).notes.map { it.id })
        assertTrue(model.notesSupported)

        fixture.requests.clear()
        TimelineViewModel(0).loadPage(0, fixture.environment)
        assertTrue(fixture.requests.none { it.path().contains("symptom-notes") })
    }

    @Test
    fun oldServerHidesTheButton() = withFixture { fixture ->
        serve(fixture) { 404 to """{"detail":"Not Found"}""" }
        val model = TimelineViewModel()
        model.loadPage(0, fixture.environment)
        assertFalse(model.notesSupported)
        assertTrue(model.page(0).notes.isEmpty())
        assertTrue(model.page(0).isLoaded)
    }

    @Test
    fun savedNoteJoinsItsWeekAndServerMessagesAreShownAsIs() = withFixture { fixture ->
        var postStatus = 201
        serve(fixture) { request ->
            if (request.method == "POST") {
                when (postStatus) {
                    201 -> 201 to """{"id":"n2","parentId":"mom","authorId":"me","authorName":"테스터","observedOn":"2026-10-21",
                        "category":"SYMPTOM","text":"무릎이 아프다고 하셨어요","createdAt":"2026-10-21T10:00:00+09:00","mine":true}"""
                    409 -> 409 to """{"code":"CONFLICT","message":"통화 분석에 동의한 가족만 건강 메모를 남길 수 있어요"}"""
                    else -> postStatus to """{"detail":"Not Found"}"""
                }
            } else {
                200 to notesJson
            }
        }
        val model = TimelineViewModel()
        model.loadPage(0, fixture.environment)

        assertNull(model.addNote(fixture.environment, LocalDate.parse("2026-10-21"), NoteCategory.Symptom, "  무릎이 아프다고 하셨어요 "))
        val post = fixture.requests.last { it.method == "POST" }
        val body = okio.Buffer().also { post.body!!.writeTo(it) }.readUtf8()
        assertEquals(
            """{"observedOn":"2026-10-21","category":"SYMPTOM","text":"무릎이 아프다고 하셨어요"}""",
            body,
        )
        assertEquals(listOf("n2", "n1"), model.page(0).notes.map { it.id })

        postStatus = 409
        assertEquals(
            "통화 분석에 동의한 가족만 건강 메모를 남길 수 있어요",
            model.addNote(fixture.environment, LocalDate.parse("2026-10-21"), NoteCategory.Sleep, "메모"),
        )
        postStatus = 404
        assertEquals("아직 준비 중이에요", model.addNote(fixture.environment, LocalDate.parse("2026-10-21"), NoteCategory.Sleep, "메모"))
        assertEquals(2, model.page(0).notes.size)
    }

    @Test
    fun deletingMyNoteRemovesItAndFailuresKeepIt() = withFixture { fixture ->
        var deleteStatus = 500
        serve(fixture) { request ->
            if (request.method == "DELETE") deleteStatus to "{}" else 200 to notesJson
        }
        val model = TimelineViewModel()
        model.loadPage(0, fixture.environment)
        val note = model.page(0).notes.single()

        assertFalse(model.deleteNote(fixture.environment, note))
        assertEquals(1, model.page(0).notes.size)

        // 이미 지워졌으면(404) 지운 것으로 본다
        deleteStatus = 404
        assertTrue(model.deleteNote(fixture.environment, note))
        assertEquals("/v1/symptom-notes/n1", fixture.requests.last().path())
        assertTrue(model.page(0).notes.isEmpty())
    }
}
