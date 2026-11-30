package live.collog.app.shared.services

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import live.collog.app.features.home.models.NextCallChecklist
import live.collog.app.features.home.models.NextCallItem

/**
 * 「다음 통화에 확인할 것」 체크 상태(계획서 ③). 기기에만 두고 서버로 보내지 않는다. 키 = 통화 ID + 줄 키라
 * 새 분석 통화가 생기면 자연히 새 목록이 된다. [preferences]가 없으면(단위 시험) 메모리에만 둔다.
 * 홈·통화 분석 화면·통화 화면이 같은 값을 본다(Compose 가 바뀐 체크를 바로 다시 그린다).
 */
class NextCallChecks(private val preferences: SharedPreferences? = null) {
    private val checked = mutableStateMapOf<String, Boolean>()

    fun isChecked(callId: String, item: NextCallItem): Boolean {
        val key = key(callId, item)
        return checked[key] ?: (preferences?.getBoolean(key, false) ?: false)
    }

    fun setChecked(callId: String, item: NextCallItem, value: Boolean) {
        val key = key(callId, item)
        checked[key] = value
        preferences?.edit()?.apply { if (value) putBoolean(key, true) else remove(key) }?.apply()
    }

    /** 모두 체크했다: 카드는 「다 확인했어요」로 접힌다. */
    fun isDone(checklist: NextCallChecklist): Boolean = checklist.items.all { isChecked(checklist.callId, it) }

    /** 아직 체크하지 않은 줄(통화 화면 「지난 통화에서 이어서」). */
    fun unchecked(checklist: NextCallChecklist): List<NextCallItem> =
        checklist.items.filterNot { isChecked(checklist.callId, it) }

    private fun key(callId: String, item: NextCallItem) = "nextCall.$callId.${item.key}"
}
