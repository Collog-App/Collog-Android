package live.collog.app.features.auth.views

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import live.collog.app.config.LocalAppEnvironment
import live.collog.app.features.auth.viewmodels.TermsAgreement
import live.collog.app.features.auth.viewmodels.TermsItem
import live.collog.app.features.auth.views.components.AuthBlockButton
import live.collog.app.features.auth.views.components.AuthCheckBox
import live.collog.app.features.settings.views.components.SettingsAlert
import live.collog.app.features.settings.views.components.SettingsDetailHeader
import live.collog.app.shared.ui.designsystem.CollogColors
import live.collog.app.shared.ui.designsystem.Pretendard
import live.collog.app.shared.ui.designsystem.Spacing
import live.collog.app.shared.ui.designsystem.pretendard
import live.collog.app.shared.ui.pressable

/** 서비스 이용약관 주소. 비우면 「보기」를 숨긴다. */
private val SERVICE_TERMS_URL: String? = "https://privacy.collog.live/terms.html"
private const val PRIVACY_URL = "https://privacy.collog.live"

/**
 * 피그마 「최종본」 약관 동의(269:3944). 위치정보 약관은 위치를 모으지 않아 뺐다.
 * 필수 세 가지(이용약관·개인정보 수집 및 이용·만 19세)만 받는다. 통화 분석·외부 AI·건강 민감정보 동의는 다음 화면
 * (ConsentScreen)에서 따로 받는다(11-29 기획, iOS 와 같게 — 민감정보는 다른 동의와 묶지 않는다). 그래서 이 화면은 서버에
 * 아무것도 남기지 않는다. 뒤로 가면 로그아웃을 묻는다.
 */
@Composable
fun TermsScreen(onAgreed: () -> Unit) {
    val environment = LocalAppEnvironment.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var agreement by remember { mutableStateOf(TermsAgreement()) }
    var confirmsSignOut by remember { mutableStateOf(false) }

    BackHandler { confirmsSignOut = true }

    Column(Modifier.fillMaxSize().background(CollogColors.gray00).statusBarsPadding()) {
        SettingsDetailHeader("약관 동의", onBack = { confirmsSignOut = true })
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.x5)
                .padding(top = Spacing.x5, bottom = Spacing.x5),
            verticalArrangement = Arrangement.spacedBy(Spacing.x4),
        ) {
            CheckRow("전체 동의하기", agreement.allChecked, isAll = true) { agreement = agreement.togglingAll() }
            TermsItem.entries.forEach { item ->
                val link: (() -> Unit)? = when (item) {
                    TermsItem.Service -> SERVICE_TERMS_URL?.let { url -> { context.open(url) } }
                    TermsItem.Privacy -> ({ context.open(PRIVACY_URL) })
                    TermsItem.Adult -> null
                }
                CheckRow(item.title, agreement.isChecked(item), onLink = link) { agreement = agreement.toggling(item) }
            }
        }

        AuthBlockButton(text = "다음으로", enabled = agreement.allChecked, onClick = onAgreed)
    }

    if (confirmsSignOut) {
        SettingsAlert(
            title = "로그아웃할까요?",
            message = "처음 화면으로 돌아가요. 다시 로그인하면 여기서부터 이어서 할 수 있어요.",
            confirmText = "로그아웃",
            onConfirm = { scope.launch { environment.signOut() } },
            onDismiss = { confirmsSignOut = false },
        )
    }
}

/** 피그마 Checkbox group(269:3950): 전체 동의는 굵게, 항목은 32dp 들여 쓴다. [onLink]가 있으면 오른쪽에 「보기」. */
@Composable
private fun CheckRow(
    title: String,
    checked: Boolean,
    isAll: Boolean = false,
    linkText: String = "보기",
    onLink: (() -> Unit)? = null,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (isAll) 0.dp else 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .semantics {
                    role = Role.Checkbox
                    stateDescription = if (checked) "선택됨" else "선택 안 됨"
                }
                .pressable(onClick = onToggle),
            horizontalArrangement = Arrangement.spacedBy(Spacing.x1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuthCheckBox(checked)
            Text(
                title,
                style = pretendard(if (isAll) Pretendard.SemiBold else Pretendard.Regular, 16f),
                color = if (isAll) CollogColors.gray1000 else CollogColors.gray900,
            )
        }
        if (onLink != null) {
            Text(
                linkText,
                style = pretendard(Pretendard.Regular, 14f).copy(textDecoration = TextDecoration.Underline),
                color = CollogColors.gray700,
                modifier = Modifier.padding(start = Spacing.x2).pressable(onClick = onLink),
            )
        }
    }
}

private fun android.content.Context.open(url: String) {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}
