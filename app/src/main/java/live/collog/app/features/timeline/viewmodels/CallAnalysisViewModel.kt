package live.collog.app.features.timeline.viewmodels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import live.collog.app.config.AppEnvironment
import live.collog.app.features.home.models.NextCallChecklist
import live.collog.app.features.timeline.models.CallAnalysis
import live.collog.app.features.timeline.models.CallAnalysisBundle
import live.collog.app.features.timeline.models.CallAnalysisState
import live.collog.app.features.timeline.models.fromBundle
import live.collog.app.shared.services.api.ApiEndpoint
import live.collog.app.shared.services.api.ApiError
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.CollogApi

/** 피그마 「최종본」 통화 분석(269:5235): 통화 하나의 상태를 보고, 분석이 끝났으면 결과를 불러온다. iOS에는 없다. */
class CallAnalysisViewModel(private val callId: String) {
    var state by mutableStateOf<CallAnalysisState>(CallAnalysisState.Loading)
        private set

    suspend fun load(environment: AppEnvironment) {
        state = CallAnalysisState.Loading
        state = try {
            fetch(environment.api, environment.session.user?.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CallAnalysisState.Error(e.message ?: "요청을 처리하지 못했어요")
        }
    }

    /** [userId]는 로그인한 나. 내가 분석 대상인 통화에는 「다음 통화에 확인할 것」을 만들지 않아 신호도 받지 않는다. */
    private suspend fun fetch(api: CollogApi, userId: String?): CallAnalysisState {
        val call = api.callSummary(callId)
        when (call.state) {
            "ANALYZED" -> Unit
            "ANALYSIS_EXCLUDED" -> {
                // 분량을 다 써서 빠진 통화는 음성 인식을 돌리지 않아 요약·응급 안내가 없다
                if (call.isAnalysisQuotaExceeded) {
                    return CallAnalysisState.Unavailable("분석 대상에서 제외된 통화예요.", null, quotaExceeded = true)
                }
                // 짧아서 제외된 통화도 서버가 요약이나 응급 안내를 남길 수 있다. 없거나(404)·실패하면 조용히 넘긴다.
                val extraction = try {
                    api.extraction(callId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                return CallAnalysisState.Unavailable(
                    "분석 대상에서 제외된 통화예요.",
                    "동의가 없거나 대화가 짧은 통화는 분석하지 않아요.",
                    safetyNotice = extraction?.safetyNotice?.takeIf { it.isNotBlank() },
                    summary = extraction?.summary?.takeIf { it.isNotBlank() },
                )
            }
            "ANALYSIS_FAILED" -> return CallAnalysisState.Unavailable("통화를 분석하지 못했어요.", null)
            else -> return CallAnalysisState.Pending
        }

        return coroutineScope {
            val features = async { notFoundAsNull { api.acousticFeatures(callId) } }
            val extraction = async { notFoundAsNull { api.extraction(callId) } }
            // 타임라인과 같은 기준선. 못 받으면 비교 없이 보여 준다(iOS `try?`).
            val baselines = async {
                try {
                    api.baselines(call.parentId).filter { it.kind == "ROLLING" && it.isReady }.associateBy { it.metric }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyMap()
                }
            }
            // 「다음 통화에 확인할 것」의 신호 줄: 이 통화에서 나온 promoted·acute 신호(무료도 열리는 ACUTE 포함). 못 받으면 없이
            val signals = async { if (call.parentId == userId) emptyList() else NextCallChecklist.signals(api, call.parentId) }
            val extracted = extraction.await() ?: return@coroutineScope CallAnalysisState.Pending
            val analysis = CallAnalysis.fromBundle(
                CallAnalysisBundle(call, features.await(), extracted, transcript = null),
                baselines.await(),
                signals = signals.await(),
            )
            // 내가 분석 대상이면 가족에게 물어볼 것이 아니라 카드를 두지 않는다
            CallAnalysisState.Ready(if (call.parentId == userId) analysis.copy(nextCall = null) else analysis)
        }
    }
}

/** `GET /v1/calls/{callId}`를 통화 요약으로 받는다. `CollogApi.callStatus`는 시작 시각·분석 대상을 읽지 않는다. */
private suspend fun CollogApi.callSummary(callId: String): CallSummaryDto =
    client.send(ApiEndpoint(path = "/v1/calls/$callId"))

/** 서버가 결과를 아직 만들지 않았으면(404) null. 다른 오류는 그대로 던진다. */
private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
    block()
} catch (e: ApiError.Server) {
    if (e.status == 404) null else throw e
}
