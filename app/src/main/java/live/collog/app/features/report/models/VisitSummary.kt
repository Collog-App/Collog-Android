package live.collog.app.features.report.models

import java.time.LocalDate
import java.time.format.DateTimeParseException
import live.collog.app.shared.models.HealthCondition
import live.collog.app.shared.models.NoteCategory
import live.collog.app.shared.services.api.VisitSummaryDto

/** 진료 전 요약의 소제목 묶음(증상·복약·수면·활동). */
data class VisitGroup(val title: String, val lines: List<String>)

/**
 * 진료 전 1페이지 요약(계획서 ②) 화면과 PDF 가 같이 쓰는 글. 순서도 같다:
 * ⓐ 머리 ⓑ 통화 기록 ⓒ 평소와 달라진 점 ⓓ 통화에서 나온 이야기 ⓔ 가족이 적은 메모 ⓕ 되묻는 표현 ⓖ 응급 관련 말씀 ⓗ 고지.
 * 진단하지 않는다: 서버가 모은 말과 날짜만 옮긴다.
 */
data class VisitSummary(
    val name: String,
    val relation: String,
    /** 「7월 31일 ~ 8월 29일」 */
    val periodText: String,
    /** 등록 질환(「건망증 · 비염」). 없거나 모르는 코드뿐이면 null. */
    val conditionsText: String?,
    /** 「통화 11건 · 총 118분 · 분석 8건」. 서버가 보내지 않으면 null. */
    val callStatsText: String?,
    val signals: List<String>,
    /** 빈 범주는 빠져 있다. */
    val itemGroups: List<VisitGroup>,
    val notes: List<String>,
    /** 「3회」. 0이면 null. */
    val repeatText: String?,
    val safetyNotices: List<String>,
    val disclaimer: String,
) {
    val title: String get() = "진료 전 요약 — $name"

    /** 모든 칸이 비었다: 화면은 「이 기간에 정리할 통화 이야기가 아직 없어요」만. */
    val isEmpty: Boolean
        get() = callStatsText == null && signals.isEmpty() && itemGroups.isEmpty() && notes.isEmpty() &&
            repeatText == null && safetyNotices.isEmpty()

    companion object {
        const val CALLS_TITLE = "통화 기록"
        const val SIGNALS_TITLE = "평소와 달라진 점"
        const val ITEMS_TITLE = "통화에서 나온 이야기"
        const val NOTES_TITLE = "가족이 적은 메모"
        const val REPEAT_TITLE = "되묻는 표현"
        const val SAFETY_TITLE = "응급 관련 말씀"
        const val NO_SIGNALS = "눈에 띄는 변화 신호는 없었어요"
        const val EMPTY = "이 기간에 정리할 통화 이야기가 아직 없어요"

        /**
         * 진료 전 요약 표시 전용: 질환 고르는 화면에서 빠진 옛 코드(iOS 는 아직 쓴다)의 이름.
         * 가족끼리 앱이 달라도 이름이 빠지지 않게 할 뿐, 고를 수 있는 질환([HealthCondition])은 바꾸지 않는다.
         */
        internal val legacyConditionTitles = mapOf(
            "DIABETES" to "당뇨",
            "HYPERTENSION" to "고혈압",
            "DYSLIPIDEMIA" to "이상지질혈증",
            "ASTHMA" to "천식",
            "OBESITY" to "비만",
        )

        private val categories = listOf("symptom" to "증상", "medication" to "복약", "sleep" to "수면", "activity" to "활동")

        fun from(dto: VisitSummaryDto, name: String, relation: String): VisitSummary {
            val stats = dto.callStats
            return VisitSummary(
                name = name,
                relation = relation,
                periodText = "${dayText(dto.from)} ~ ${dayText(dto.to)}",
                // 서버는 프로필 질환 코드(FORGETFULNESS 등)를 준다. 옛 코드는 표시용 이름으로, 그래도 모르는 코드는 뺀다
                conditionsText = dto.conditions
                    .mapNotNull { HealthCondition.from(it)?.title ?: legacyConditionTitles[it] }
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(" · "),
                // 통화가 한 건도 없으면 칸째 비운다(모든 칸이 비었는지 가를 때도 쓴다)
                callStatsText = stats?.takeIf { it.callCount > 0 }?.let {
                    listOfNotNull(
                        "통화 ${it.callCount}건",
                        "총 ${callMinutes(it.totalDurationSec)}분",
                        it.analyzedCallCount?.let { count -> "분석 ${count}건" },
                    ).joinToString(" · ")
                },
                signals = dto.signals.filter { it.text.isNotBlank() }.map { "${dayText(it.date)} · ${it.text}" },
                itemGroups = categories.mapNotNull { (key, title) ->
                    val lines = dto.items[key].orEmpty().filter { it.text.isNotBlank() }
                        // 서버 추출값은 원문이 아니라 요약 문장이라 따옴표로 감싸지 않는다(실제 한 말로 읽히지 않게)
                        .map { "${dayText(it.date)} · ${it.text}" }
                    if (lines.isEmpty()) null else VisitGroup(title, lines)
                },
                notes = dto.notes.filter { it.text.isNotBlank() }.map { note ->
                    val author = note.authorName?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                    "${dayText(note.date)} · ${NoteCategory.title(note.category)} · ${note.text}$author"
                },
                repeatText = dto.repeatCount.takeIf { it > 0 }?.let { "${it}회" },
                safetyNotices = dto.safetyNotices.filter { it.text.isNotBlank() }.map { "${dayText(it.date)} · ${it.text}" },
                disclaimer = dto.disclaimer,
            )
        }

        /** "2026-08-25" → 「8월 25일」. 읽지 못하면 그대로. */
        internal fun dayText(raw: String): String = try {
            val date = LocalDate.parse(raw)
            "${date.monthValue}월 ${date.dayOfMonth}일"
        } catch (_: DateTimeParseException) {
            raw
        }
    }
}

/**
 * PDF 한 장(A4)에 넣을 때 목록마다 몇 줄을 남길지 정한다(계획서 ②: 넘치면 범주별 앞쪽 몇 개만 넣고 「외 N건」).
 * 높이는 그리는 쪽이 재서 넘긴다(단위는 상관없다).
 */
object VisitPdfFit {
    /**
     * - [lists]: 줄일 수 있는 목록마다 줄 높이(최신순).
     * - [fixed]: 줄일 수 없는 부분(제목·머리·소제목·고지 등)의 높이 합.
     * - [moreHeight]: 「외 N건」 한 줄 높이.
     *
     * 다 들어가면 모두 남긴다. 넘치면 남은 줄이 가장 많은 목록부터 한 줄씩 뺀다(목록마다 한 줄은 남긴다).
     * 그래도 넘치면 뒤 목록부터 「외 N건」만 남긴다. 돌려주는 값 = 목록마다 남길 줄 수.
     */
    fun keep(lists: List<List<Float>>, fixed: Float, moreHeight: Float, available: Float): List<Int> {
        val keep = lists.map { it.size }.toMutableList()
        fun height(index: Int): Float {
            val lines = lists[index]
            val kept = lines.take(keep[index]).sum()
            return if (keep[index] < lines.size) kept + moreHeight else kept
        }
        fun total(): Float = fixed + lists.indices.sumOf { height(it).toDouble() }.toFloat()

        while (total() > available) {
            val longest = keep.indices.filter { keep[it] > 1 }.maxByOrNull { keep[it] }
            if (longest != null) {
                keep[longest] -= 1
                continue
            }
            val last = keep.indices.lastOrNull { keep[it] > 0 } ?: break
            keep[last] = 0
        }
        return keep
    }

    /** 「외 N건」. */
    fun moreText(hidden: Int): String = "외 ${hidden}건"
}
