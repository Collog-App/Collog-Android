package live.collog.app.features.report.viewmodels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import live.collog.app.config.AppEnvironment
import live.collog.app.features.health.models.HealthDailyCalculator
import live.collog.app.features.report.models.VisitSummary
import live.collog.app.shared.services.api.ApiError
import live.collog.app.shared.services.api.CallStatsDto
import live.collog.app.shared.services.api.VisitEntryDto
import live.collog.app.shared.services.api.VisitNoteDto
import live.collog.app.shared.services.api.VisitSummaryDto

/** 진료 전 요약 화면의 상태. */
sealed interface VisitSummaryState {
    data object Loading : VisitSummaryState

    data class Ready(val summary: VisitSummary) : VisitSummaryState

    /** 옛 서버(404): 「아직 준비 중이에요」. */
    data object NotReady : VisitSummaryState

    /** 가족이 리포트 공유를 껐다(403). */
    data object NotShared : VisitSummaryState

    /** 결제가 켜져 있고 가족이 무료(402 `PREMIUM_REQUIRED`). 서버 메시지는 리포트 문구라 화면에 쓰지 않는다. */
    data object PremiumRequired : VisitSummaryState

    data class Error(val message: String) : VisitSummaryState
}

/**
 * 진료 전 1페이지 요약(계획서 ②). [parentId]는 요약 대상(「나」면 내 ID), 둘러보기는 null 이어도 견본을 보인다.
 * [name]·[relation]은 머리와 PDF 제목에 쓴다.
 */
class VisitSummaryViewModel(private val parentId: String?, private val name: String, private val relation: String) {
    /** 14·30·90일. 처음은 1달. */
    var days by mutableIntStateOf(30)
        private set
    var state by mutableStateOf<VisitSummaryState>(VisitSummaryState.Loading)
        private set

    private var generation = 0

    suspend fun select(days: Int, environment: AppEnvironment) {
        if (days == this.days && state !is VisitSummaryState.Error) return
        this.days = days
        load(environment)
    }

    suspend fun load(environment: AppEnvironment) {
        val generation = ++generation
        state = VisitSummaryState.Loading
        val next = if (environment.settings.isGuestMode) {
            VisitSummaryState.Ready(VisitSummary.from(sample(days), name, relation))
        } else if (parentId == null) {
            VisitSummaryState.Error("요청을 처리하지 못했어요")
        } else {
            try {
                VisitSummaryState.Ready(VisitSummary.from(environment.api.visitSummary(parentId, days), name, relation))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                when {
                    e.isPremiumRequired -> VisitSummaryState.PremiumRequired
                    e is ApiError.Server && e.status == 403 -> VisitSummaryState.NotShared
                    e is ApiError.Server && e.status == 404 -> VisitSummaryState.NotReady
                    else -> VisitSummaryState.Error(e.message)
                }
            } catch (e: Exception) {
                VisitSummaryState.Error(e.message ?: "요청을 처리하지 못했어요")
            }
        }
        if (generation == this.generation) state = next
    }

    companion object {
        val dayOptions = listOf(14, 30, 90)

        fun title(days: Int): String = when (days) {
            14 -> "2주"
            30 -> "1달"
            else -> "3달"
        }

        /** 둘러보기 견본. */
        internal fun sample(days: Int, today: LocalDate = LocalDate.now(HealthDailyCalculator.zone)): VisitSummaryDto {
            fun day(ago: Long) = today.minusDays(ago).toString()
            return VisitSummaryDto(
                from = today.minusDays(days - 1L).toString(),
                to = today.toString(),
                days = days,
                callStats = CallStatsDto(callCount = 11, totalDurationSec = 7080, analyzedCallCount = 8),
                signals = listOf(VisitEntryDto(day(4), "말 사이 쉼이 조금 길어지고 있어요")),
                items = mapOf(
                    "symptom" to listOf(VisitEntryDto(day(2), "허리가 좀 불편하네")),
                    "sleep" to listOf(VisitEntryDto(day(6), "요즘 밤에 자주 깨")),
                    "medication" to listOf(VisitEntryDto(day(6), "혈압약은 아침마다 챙겨 먹어")),
                ),
                notes = listOf(VisitNoteDto(day(5), "SLEEP", "밤에 두세 번 깬다고 하심", "지민")),
                repeatCount = 3,
                disclaimer = "이 요약은 의료 진단이 아니며, 가족 통화에서 나온 말을 날짜별로 모은 참고 자료예요.",
            )
        }
    }
}
