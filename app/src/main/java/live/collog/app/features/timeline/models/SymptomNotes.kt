package live.collog.app.features.timeline.models

import java.time.LocalDate
import java.time.format.DateTimeParseException
import live.collog.app.features.health.models.HealthDailyCalculator
import live.collog.app.shared.models.NoteCategory
import live.collog.app.shared.services.api.SymptomNoteDto

/** 직접 기록 입력 규칙(계획서 ④, 서버와 같다): 글은 앞뒤 공백을 떼고 1~200자, 날짜는 1년 전~오늘(서울). */
object SymptomNoteInput {
    const val MAX_LENGTH = 200
    const val PLACEHOLDER = "예: 무릎이 아프다고 하셨어요"

    fun limit(text: String): String = text.take(MAX_LENGTH)

    fun canSave(text: String): Boolean = text.trim().length in 1..MAX_LENGTH

    /** 고를 수 있는 가장 이른 날(2월 29일의 1년 전은 2월 28일). */
    fun earliest(today: LocalDate): LocalDate = today.minusYears(1)

    fun isSelectable(date: LocalDate, today: LocalDate): Boolean = date in earliest(today)..today
}

/** 「직접 기록 · 증상 · 지민」. 내가 쓴 메모는 이름 대신 「내가 씀」. */
fun SymptomNoteDto.caption(): String {
    val author = if (mine) "내가 씀" else authorName?.takeIf { it.isNotBlank() } ?: "가족"
    return "직접 기록 · ${NoteCategory.title(category)} · $author"
}

val SymptomNoteDto.observedDate: LocalDate?
    get() = try {
        LocalDate.parse(observedOn)
    } catch (_: DateTimeParseException) {
        null
    }

/** 타임라인 한 주에 날짜 순으로 섞어 놓는 것: 통화 카드 또는 직접 기록. */
sealed interface TimelineItem {
    data class Call(val entry: CallTimelineEntry) : TimelineItem

    data class Note(val note: SymptomNoteDto) : TimelineItem
}

/**
 * 한 주의 통화 카드와 직접 기록을 날짜 최신순으로 섞는다. 같은 날이면 통화가 먼저, 그 안의 순서는 서버 순서 그대로.
 * 통화 날짜는 그 통화([TimelineWeekPage.calls])의 시작 시각을 서울 날짜로 본다(직접 기록 날짜와 같은 기준).
 * 날짜를 모르는 카드(체험 견본)는 맨 뒤.
 */
fun TimelineWeekPage.timelineItems(): List<TimelineItem> {
    if (notes.isEmpty()) return entries.map { TimelineItem.Call(it) }
    val callDates = calls.associate { it.callId to it.startedAt.atZone(HealthDailyCalculator.zone).toLocalDate() }
    val items = entries.map { TimelineItem.Call(it) to it.callId?.let(callDates::get) } +
        notes.map { TimelineItem.Note(it) to it.observedDate }
    return items.sortedWith(compareByDescending(nullsFirst()) { it.second }).map { it.first }
}
