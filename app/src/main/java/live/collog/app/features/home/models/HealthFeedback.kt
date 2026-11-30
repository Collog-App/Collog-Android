package live.collog.app.features.home.models

/**
 * iOS `HealthFeedback`의 「다음 통화에서 물어보기」 주제 표. 두 앱이 같은 질문을 쓴다.
 * 홈과 통화 분석 화면의 「다음 통화에 확인할 것」([NextCallChecklist])이 범주마다 이 질문을 한 줄씩 쓴다.
 */
object HealthFeedback {
    /** (대화 항목 키, 이름, 다음 통화 질문). */
    internal val topics = listOf(
        Triple("symptom", "몸 상태", "최근 통화에서 나눈 몸 상태 이야기는 요즘 어때요?"),
        Triple("medication", "복약", "최근 통화에서 나눈 약 이야기에서 더 알려주실 내용이 있어요?"),
        Triple("activity", "활동", "최근 통화에서 나눈 활동 이야기에서 달라진 점이 있어요?"),
        Triple("sleep", "수면", "최근 통화에서 나눈 수면 이야기는 요즘 어때요?"),
    )
}
