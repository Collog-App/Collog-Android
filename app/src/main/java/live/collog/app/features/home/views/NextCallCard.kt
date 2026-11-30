package live.collog.app.features.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import live.collog.app.config.LocalAppEnvironment
import live.collog.app.features.home.models.NextCallChecklist
import live.collog.app.features.home.models.NextCallItem
import live.collog.app.shared.ui.designsystem.Pretendard
import live.collog.app.shared.ui.designsystem.SpecColors
import live.collog.app.shared.ui.designsystem.specCard
import live.collog.app.shared.ui.designsystem.phraseLineBreaks
import live.collog.app.shared.ui.designsystem.specText
import live.collog.app.shared.ui.pressable

/**
 * 「다음 통화에 확인할 것」(계획서 ③, 그림 3 오른쪽 체크리스트). 줄마다 둥근 체크(오늘 할 일과 같은 모양), 체크는 기기에 남는다.
 * 모두 체크하면 「다 확인했어요」만 남기고 접힌다(다음 분석 통화가 생기면 새 목록). 접힌 카드를 누르면 다시 펼쳐
 * 체크를 되돌릴 수 있다(iOS 와 같다). [name]은 부제의 이름.
 */
@Composable
fun NextCallCard(checklist: NextCallChecklist, name: String, modifier: Modifier = Modifier) {
    val checks = LocalAppEnvironment.current.nextCallChecks
    val isDone = checks.isDone(checklist)
    var expanded by remember(checklist.callId) { mutableStateOf(false) }
    // 하나라도 되돌리면 다시 모두 체크했을 때 접힌다
    LaunchedEffect(isDone) { if (!isDone) expanded = false }
    val isCollapsed = isDone && !expanded
    Column(
        modifier
            .specCard(padding = 0.dp)
            .then(
                if (isCollapsed) {
                    Modifier.pressable { expanded = true }
                } else {
                    Modifier
                },
            )
            .padding(start = 20.dp, end = 20.dp, top = 17.dp, bottom = if (isCollapsed) 17.dp else 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(NextCallChecklist.TITLE, Modifier.weight(1f), style = specText(Pretendard.Bold, 14f))
            if (isDone) Text(NextCallChecklist.DONE, style = specText(Pretendard.Bold, 12f, SpecColors.green))
        }
        if (!isCollapsed) {
            Spacer(Modifier.height(6.dp))
            Text(checklist.subtitle(name), style = specText(Pretendard.Regular, 12f, SpecColors.muted).phraseLineBreaks())
            Spacer(Modifier.height(6.dp))
            checklist.items.forEach { item ->
                CheckRow(item, checks.isChecked(checklist.callId, item)) { checked ->
                    checks.setChecked(checklist.callId, item, checked)
                }
            }
        }
    }
}

@Composable
private fun CheckRow(item: NextCallItem, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .pressable { onChange(!checked) }
            .semantics(mergeDescendants = true) {
                role = Role.Checkbox
                stateDescription = if (checked) "확인함" else "확인 전"
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val circle = Modifier.size(22.dp)
        if (checked) {
            Box(circle.background(SpecColors.green, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        } else {
            Box(circle.border(1.5.dp, SpecColors.tickNeutral, CircleShape))
        }
        Text(
            item.text,
            Modifier.weight(1f).padding(vertical = 8.dp),
            style = specText(Pretendard.Medium, 13f, if (checked) SpecColors.muted else SpecColors.ink).phraseLineBreaks(),
        )
    }
}
