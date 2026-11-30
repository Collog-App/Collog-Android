package live.collog.app.shared.services.api

import java.time.Instant
import kotlinx.serialization.Serializable

// iOS `APIReportModels.swift`.

@Serializable
data class ConsentDocument(
    val version: String,
    val fullText: String,
    val collectedItems: List<String>,
    val purpose: String,
    val retentionPeriod: String,
    val rawAudioPolicy: String,
    val requiredItems: List<String>,
)

object ConsentItemLabel {
    fun korean(code: String): String = when (code) {
        "SENSITIVE_HEALTH_COLLECTION" -> "건강 민감정보 수집·이용"
        "VOICE_FEATURE_EXTRACTION" -> "음성 특징값 추출"
        "CALL_RECORDING" -> "통화 녹음과 분석"
        "REPORT_SHARING_WITH_CHILD" -> "가족과 리포트 공유"
        "THIRD_PARTY_AI_PROCESSING" -> "Deepgram, Google Gemini, ElevenLabs에 데이터 전송"
        else -> code
    }
}

@Serializable
data class ConsentRecordDto(
    val consentId: String,
    val userId: String,
    val documentVersion: String,
    val status: String,
    val agreedItems: List<String>,
    val isCurrent: Boolean,
    val currentDocumentVersion: String,
) {
    val isGranted: Boolean get() = status == "GRANTED"
}

@Serializable
data class ProfileDto(
    val parentId: String,
    val conditions: List<String>,
    val isCompleted: Boolean? = null,
    @Serializable(with = CollogInstantSerializer::class) val updatedAt: Instant? = null,
    val concerns: String? = null,
) {
    val hasCompletedSetup: Boolean get() = isCompleted ?: (updatedAt != null || conditions.isNotEmpty())
}

@Serializable
data class InvitationDto(
    val invitationId: String,
    val code: String,
    val shareText: String,
    val status: String,
)

@Serializable
data class CallSummaryDto(
    val callId: String,
    val parentId: String,
    /** 통화의 다른 쪽 사람. 서버가 아직 보내지 않으면 null. */
    val childId: String? = null,
    val state: String,
    val timeSlot: String? = null,
    @Serializable(with = CollogInstantSerializer::class) val startedAt: Instant,
    @Serializable(with = CollogInstantSerializer::class) val endedAt: Instant? = null,
    val durationSec: Int? = null,
    val recorded: Boolean,
    val parentSpeechSec: Int? = null,
    /** 분석하지 않은 이유(서버 코드). 예: `ANALYSIS_QUOTA_EXCEEDED`(이번 달 분석 시간을 다 씀). */
    val recordingDisabledReason: String? = null,
) {
    val id: String get() = callId
    val isAnalyzed: Boolean get() = state == "ANALYZED"
    /** 받는 사람이 20초 넘게 말하지 않아 목소리·건강 분석에서 빠진 통화. 요약은 있을 수 있다. */
    val isAnalysisExcluded: Boolean get() = state == "ANALYSIS_EXCLUDED"
    /** 가족의 이번 달 분석 시간을 다 써서 분석하지 않은 통화(결제 1차). 음성 인식을 돌리지 않아 요약도 없다. */
    val isAnalysisQuotaExceeded: Boolean
        get() = isAnalysisExcluded && recordingDisabledReason == "ANALYSIS_QUOTA_EXCEEDED"
}

@Serializable
data class CallsResponse(val calls: List<CallSummaryDto>)

@Serializable
data class ComparisonDto(
    val deltaPct: Double,
    val direction: String,
    val robustZ: Double,
    val significant: Boolean,
)

@Serializable
data class SignalDto(
    val signalId: String,
    val metric: String,
    val timeSlot: String,
    val consecutiveWeeks: Int,
    val promoted: Boolean,
    val acute: Boolean,
    val summaryText: String? = null,
    val acuteText: String? = null,
    val vsAnchor: ComparisonDto? = null,
    val vsRolling: ComparisonDto? = null,
    /** 신호를 만든 통화가 끝난 시각(서버 `observed_at` = 통화 `ended_at`). 통화와 짝을 지을 때 쓴다. */
    val observedAt: String? = null,
)

@Serializable
data class SignalsResponse(val signals: List<SignalDto> = emptyList())

@Serializable
data class RepeatObservationDto(
    val count: Int,
    val callsWithRepeat: Int,
    val label: String,
)

@Serializable
data class AcousticTrendPointDto(
    val date: String,
    val value: Double? = null,
    val unit: String? = null,
)

@Serializable
data class AcousticTrendDto(
    val metric: String,
    val points: List<AcousticTrendPointDto>,
)

@Serializable
data class ReportDto(
    val parentId: String,
    val period: String,
    val from: String,
    val to: String,
    val state: String,
    val emptyMessage: String? = null,
    val disclaimer: String,
    val advisory: String? = null,
    val promotedSignals: List<SignalDto>,
    val acuteSignals: List<SignalDto>,
    val conversationItems: Map<String, List<String>>,
    val repeatObservation: RepeatObservationDto,
    val acousticTrends: List<AcousticTrendDto>,
    val recentAcousticHistory: List<AcousticTrendDto>? = null,
    val analyzedCallCount: Int,
    val containsDemoData: Boolean? = null,
    val demoDataNotice: String? = null,
    /** 서버가 아직 보내지 않으면 빈 목록. */
    val safetyNotices: List<SafetyNoticeDto> = emptyList(),
    /** 기간 안 연결된 통화(분석 여부와 무관). 옛 서버는 보내지 않아 null 이고, 화면은 그 부분만 숨긴다. */
    val callStats: CallStatsDto? = null,
    /** 통화한 날(서울 날짜 오름차순, 통화 없는 날은 없음). 옛 서버는 null 이라 통화 달력을 숨긴다. */
    val callDays: List<CallDayDto>? = null,
)

/** 리포트·진료 전 요약의 통화 수와 길이. [analyzedCallCount]는 진료 전 요약에만 온다. */
@Serializable
data class CallStatsDto(
    val callCount: Int = 0,
    val totalDurationSec: Int = 0,
    val analyzedCallCount: Int? = null,
)

/** 통화 달력의 하루. [signal]은 그날 끝난 통화에 promoted·acute 변화 신호가 있었는지. */
@Serializable
data class CallDayDto(
    /** "YYYY-MM-DD"(Asia/Seoul) */
    val date: String,
    val callCount: Int = 0,
    val durationSec: Int = 0,
    val signal: Boolean = false,
)

@Serializable
data class AcousticFeatureDto(
    val metric: String,
    val value: Double? = null,
    val unit: String,
    val status: String,
    val unmeasurableReason: String? = null,
) {
    val isMeasured: Boolean get() = status == "OK" && value != null
}

@Serializable
data class AcousticFeaturesDto(
    val callId: String,
    val features: List<AcousticFeatureDto>,
)

@Serializable
data class ExtractionDto(
    val callId: String,
    val parseStatus: String,
    val symptom: String? = null,
    val medication: String? = null,
    val activity: String? = null,
    val sleep: String? = null,
    val facts: List<ExtractionFactDto> = emptyList(),
    /** 통화 중 응급 표현이 있었을 때의 고정 안내 문구. 없거나 서버가 아직 보내지 않으면 null. */
    val safetyNotice: String? = null,
    /** 통화에서 나눈 이야기 한두 문장. 짧아서 분석에서 빠진 통화(`parseStatus` EXCLUDED)에도 올 수 있다. 없으면 null. */
    val summary: String? = null,
)

/** 서버 `ExtractionFact`: 범주별 요약과 근거 구간 번호(타임라인 키워드 줄 위치에 쓴다). */
@Serializable
data class ExtractionFactDto(
    val category: String,
    val summary: String = "",
    val polarity: String = "",
    val evidenceSegmentIds: List<String> = emptyList(),
)

@Serializable
data class RepeatEventDto(
    val startMs: Int,
    val endMs: Int,
    val category: String,
    val matchedText: String,
)

@Serializable
data class TranscriptSegmentDto(
    val segmentId: String,
    val startMs: Int,
    val endMs: Int,
)

@Serializable
data class TranscriptDto(
    val callId: String,
    val excluded: Boolean,
    val parentSpeechSec: Int,
    val segments: List<TranscriptSegmentDto> = emptyList(),
    val repeatEvents: List<RepeatEventDto>,
    val repeatRequestCount: Int,
    val repeatRequestsPerMinute: Double,
)

@Serializable
data class BaselineDto(
    val metric: String,
    val timeSlot: String,
    val kind: String,
    val status: String,
    val sampleCount: Int,
    val requiredCount: Int,
    val median: Double? = null,
    val mad: Double? = null,
) {
    val isReady: Boolean get() = status == "READY" && median != null && (mad ?: 0.0) > 0
}

@Serializable
data class BaselinesResponse(val baselines: List<BaselineDto>)

object MetricLabel {
    fun korean(metric: String): String = when (metric) {
        "SPEECH_RATE" -> "말씀 속도"
        "PAUSE_RATIO" -> "말 사이 쉼"
        "F0_VARIATION" -> "목소리 높낮이"
        "COUGH_EVENTS" -> "기침"
        else -> metric
    }

    fun unit(metric: String): String = when (metric) {
        "SPEECH_RATE" -> "음절/분"
        "PAUSE_RATIO" -> "%"
        "F0_VARIATION" -> "semitone"
        "COUGH_EVENTS" -> "회"
        else -> ""
    }
}

/**
 * `GET /v1/parents/{id}/visit-summary?days=14|30|90`: 진료 전 1페이지 요약(계획서 ②). 리포트와 같은 권한·프리미엄 검사(402·403).
 * 날짜는 모두 통화가 끝난 서울 날짜 "YYYY-MM-DD", 목록은 최신순. 칸이 빠져 와도 깨지지 않게 기본값을 둔다.
 */
@Serializable
data class VisitSummaryDto(
    val parentId: String = "",
    val from: String,
    val to: String,
    val days: Int = 30,
    val conditions: List<String> = emptyList(),
    val callStats: CallStatsDto? = null,
    val signals: List<VisitEntryDto> = emptyList(),
    /** symptom·medication·sleep·activity 마다 최대 20개. */
    val items: Map<String, List<VisitEntryDto>> = emptyMap(),
    val notes: List<VisitNoteDto> = emptyList(),
    val repeatCount: Int = 0,
    val safetyNotices: List<VisitEntryDto> = emptyList(),
    val disclaimer: String = "",
)

/** 날짜 + 문장 한 줄(변화 신호·통화에서 나온 이야기·응급 관련 말씀). [acute]는 변화 신호에만. */
@Serializable
data class VisitEntryDto(
    val date: String = "",
    val text: String = "",
    val acute: Boolean = false,
    val callId: String? = null,
)

/** 진료 전 요약의 「가족이 적은 메모」(④ 직접 기록). [category]는 `SYMPTOM|MEDICATION|SLEEP|MEAL|MEMORY|OTHER`. */
@Serializable
data class VisitNoteDto(
    val date: String = "",
    val category: String = "",
    val text: String = "",
    val authorName: String? = null,
)

/**
 * 직접 기록(계획서 ④, `GET·POST /v1/parents/{id}/symptom-notes`). 타임라인 공유 범위를 따른다.
 * [observedOn]은 서울 날짜 "YYYY-MM-DD", [mine]은 내가 쓴 메모(지울 수 있다), [authorName]은 쓴 사람 닉네임 또는 이름.
 */
@Serializable
data class SymptomNoteDto(
    val id: String,
    val parentId: String = "",
    val authorId: String = "",
    val authorName: String? = null,
    val observedOn: String,
    val category: String = "OTHER",
    val text: String = "",
    val createdAt: String? = null,
    val mine: Boolean = false,
)

@Serializable
data class SymptomNotesResponse(val notes: List<SymptomNoteDto> = emptyList())

@Serializable
data class SymptomNoteCreateBody(val observedOn: String, val category: String, val text: String)
