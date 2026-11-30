package live.collog.app.features.home.models

import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import live.collog.app.features.health.models.HealthDailyCalculator
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.CollogApi
import live.collog.app.shared.services.api.CollogTimestamp
import live.collog.app.shared.services.api.ExtractionDto
import live.collog.app.shared.services.api.SignalDto

/** 「다음 통화에 확인할 것」 한 줄. [key]는 체크 상태를 저장할 때 통화 ID 와 같이 쓴다. */
data class NextCallItem(val key: String, val text: String)

/**
 * 통화 직후 「다음 통화에 확인할 것」 카드(계획서 ③, 무료). 원천은 그 가족의 가장 최근 분석된 통화 하나다:
 * 그 통화에 promoted·acute 신호가 있으면 「컨디션이 평소와 같은지 여쭤보기」를 먼저, 그다음 추출에 나온 범주(증상·복약·수면·활동)마다
 * 홈 「다음 통화에서 물어보기」 질문([HealthFeedback.topics])을 한 줄씩, 모두 합쳐 3줄까지. 줄이 없으면 카드를 만들지 않는다.
 */
data class NextCallChecklist(val callId: String, val callDate: LocalDate, val items: List<NextCallItem>) {
    /** 「{이름}님과 {M월 d일} 통화에서 나온 이야기예요」 */
    fun subtitle(name: String): String = "${name}님과 ${callDate.monthValue}월 ${callDate.dayOfMonth}일 통화에서 나온 이야기예요"

    companion object {
        const val TITLE = "다음 통화에 확인할 것"
        const val DONE = "다 확인했어요"
        const val CONTINUE_TITLE = "지난 통화에서 이어서"
        const val SIGNAL_KEY = "signal"
        const val SIGNAL_TEXT = "컨디션이 평소와 같은지 여쭤보기"
        private const val MAX_ITEMS = 3

        /** 줄 순서: 신호 줄 다음 증상·복약·수면·활동. */
        private val categoryOrder = listOf("symptom", "medication", "sleep", "activity")

        /** 통화 끝 시각으로부터 신호 시각이 이만큼 늦어도 같은 통화로 본다(서버 저장 정밀도 차이). */
        private val signalTolerance: Duration = Duration.ofMinutes(1)

        fun items(extraction: ExtractionDto?, hasSignal: Boolean): List<NextCallItem> {
            val categories = categoryOrder.mapNotNull { key ->
                if (extraction?.item(key).isNullOrBlank()) return@mapNotNull null
                val question = HealthFeedback.topics.firstOrNull { it.first == key }?.third ?: return@mapNotNull null
                NextCallItem(key, question)
            }
            val signal = if (hasSignal) listOf(NextCallItem(SIGNAL_KEY, SIGNAL_TEXT)) else emptyList()
            return (signal + categories).take(MAX_ITEMS)
        }

        /** 신호가 이 통화에서 나왔는가: promoted·acute 이고 신호 시각이 통화 시작 ~ 끝(+1분) 사이. */
        fun hasSignal(call: CallSummaryDto, signals: List<SignalDto>): Boolean {
            val end = (call.endedAt ?: call.startedAt) + signalTolerance
            return signals.any { signal ->
                if (!signal.promoted && !signal.acute) return@any false
                val observed = signal.observedAt?.let(CollogTimestamp::parse) ?: return@any false
                !observed.isBefore(call.startedAt) && !observed.isAfter(end)
            }
        }

        /**
         * 가장 최근에 끝난 분석된 통화. 통화별 분석(추출)은 통화한 두 사람에게만 열려(다른 사람은 403) [userId](나)가
         * 건 사람이거나 받은 사람인 통화만 본다. 상대를 보내지 않는 옛 응답(`childId` 없음)은 본다(iOS 와 같다).
         */
        fun latestAnalyzed(calls: List<CallSummaryDto>, userId: String?): CallSummaryDto? =
            calls.filter { it.isAnalyzed && (it.childId == null || (userId != null && userId in listOf(it.parentId, it.childId))) }
                .maxByOrNull { it.endedAt ?: it.startedAt }

        /** 분석된 통화가 아니거나 줄이 0개면 null(카드를 숨긴다). 통화 날짜는 서울 날짜. */
        fun from(call: CallSummaryDto, extraction: ExtractionDto?, signals: List<SignalDto>): NextCallChecklist? {
            if (!call.isAnalyzed) return null
            val items = items(extraction, hasSignal(call, signals))
            if (items.isEmpty()) return null
            val date = (call.endedAt ?: call.startedAt).atZone(HealthDailyCalculator.zone).toLocalDate()
            return NextCallChecklist(call.callId, date, items)
        }

        /** 둘러보기 견본(홈 「다음 통화에서 물어보기」 견본과 같은 주제). */
        fun sample(contact: FamilyContact?, today: LocalDate = LocalDate.now(HealthDailyCalculator.zone)): NextCallChecklist {
            val keys = if (contact?.relation == "FATHER") listOf("activity") else listOf("sleep", "medication")
            val items = keys.map { key -> NextCallItem(key, HealthFeedback.topics.first { it.first == key }.third) }
            return NextCallChecklist("sample-call", today.minusDays(if (contact?.relation == "FATHER") 2 else 3), items)
        }

        /**
         * [calls](그 사람의 통화 목록)에서 내가 낀 가장 최근 분석된 통화를 골라 추출과 신호를 읽는다.
         * 신호는 PROMOTED(무료면 402 라 건너뜀)와 ACUTE(무료도 열림)를 같이 받는다. 무엇이든 실패하면 그 부분 없이 만든다.
         */
        suspend fun load(api: CollogApi, parentId: String, calls: List<CallSummaryDto>, userId: String?): NextCallChecklist? {
            val call = latestAnalyzed(calls, userId) ?: return null
            return coroutineScope {
                val extraction = async { orNull { api.extraction(call.callId) } }
                val signals = async { signals(api, parentId) }
                from(call, extraction.await(), signals.await())
            }
        }

        /** 이 사람의 promoted·acute 신호. 못 받은 쪽은 빈 목록. */
        suspend fun signals(api: CollogApi, parentId: String): List<SignalDto> = coroutineScope {
            val promoted = async { orNull { api.signals(parentId, "PROMOTED") }.orEmpty() }
            val acute = async { orNull { api.signals(parentId, "ACUTE") }.orEmpty() }
            promoted.await() + acute.await()
        }

        private suspend fun <T> orNull(block: suspend () -> T): T? = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        private fun ExtractionDto.item(key: String): String? = when (key) {
            "symptom" -> symptom
            "medication" -> medication
            "activity" -> activity
            "sleep" -> sleep
            else -> null
        }
    }
}
