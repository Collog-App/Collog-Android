package live.collog.app.shared.models

/** 직접 기록 범주(서버 `symptom_notes.category`). 입력 칩·타임라인·진료 전 요약이 같은 이름을 쓴다. */
enum class NoteCategory(val rawValue: String, val title: String) {
    Symptom("SYMPTOM", "증상"),
    Medication("MEDICATION", "복약"),
    Sleep("SLEEP", "수면"),
    Meal("MEAL", "식사"),
    Memory("MEMORY", "기억"),
    Other("OTHER", "기타"),
    ;

    companion object {
        /** 모르는 값은 「기타」. */
        fun title(raw: String): String = entries.firstOrNull { it.rawValue == raw }?.title ?: Other.title
    }
}
