package live.collog.app.features.report.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import live.collog.app.config.LocalAppEnvironment
import live.collog.app.features.health.models.HealthDailyCalculator
import live.collog.app.features.home.views.components.HomeDetailHeader
import live.collog.app.features.report.models.VisitSummary
import live.collog.app.features.report.services.VisitSummaryPdf
import live.collog.app.features.report.viewmodels.VisitSummaryState
import live.collog.app.features.report.viewmodels.VisitSummaryViewModel
import live.collog.app.shared.components.emptystate.EmptyState
import live.collog.app.shared.components.emptystate.NotSharedEmptyState
import live.collog.app.shared.components.emptystate.PremiumLockedState
import live.collog.app.shared.ui.CollogProgress
import live.collog.app.shared.ui.OnChange
import live.collog.app.shared.ui.SegmentedPicker
import live.collog.app.shared.ui.designsystem.CollogColors
import live.collog.app.shared.ui.designsystem.CollogIcon
import live.collog.app.shared.ui.designsystem.Pretendard
import live.collog.app.shared.ui.designsystem.Spacing
import live.collog.app.shared.ui.designsystem.SpecColors
import live.collog.app.shared.ui.designsystem.specCard
import live.collog.app.shared.ui.designsystem.phraseLineBreaks
import live.collog.app.shared.ui.designsystem.specText
import live.collog.app.shared.ui.pressable

/** 리포트 탭 화면 스택에 넣는 진료 전 요약. [parentId]는 둘러보기면 null. */
data class VisitSummaryRoute(val parentId: String?, val name: String, val relation: String)

/**
 * 리포트 탭(주간·월간·잠긴 탭) 맨 아래 「진료실에 가져갈 한 장」 카드(계획서 그림 2 오른쪽).
 * 무료로 잠겼으면 버튼이 결제 화면을 연다(화면이 [onOpen]에서 고른다).
 */
@Composable
fun VisitSummaryCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.specCard(padding = 20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CollogIcon("doc.text.fill", size = 22.dp, color = SpecColors.green)
            Text("진료실에 가져갈 한 장", style = specText(Pretendard.Bold, 16f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "진료 때 의사 선생님께 보여드릴 수 있게 최근 통화 이야기를 정리해요",
            style = specText(Pretendard.Regular, 13f, SpecColors.sub).copy(lineHeight = 20.sp).phraseLineBreaks(),
        )
        Spacer(Modifier.height(16.dp))
        GreenButton("진료 전 요약 보기", onClick = onOpen)
    }
}

/** 진료 전 요약(계획서 ②): 기간 고르기 아래 ⓐ~ⓗ, 맨 아래 「PDF로 저장·공유」. */
@Composable
fun VisitSummaryScreen(route: VisitSummaryRoute) {
    val environment = LocalAppEnvironment.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val billing = environment.billing
    val viewModel = remember(route) { VisitSummaryViewModel(route.parentId, route.name, route.relation) }
    var isSharing by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) { viewModel.load(environment) }
    // 무료(402)면 결제 화면을 연다. 구매·복원으로 잠금이 풀리면 다시 읽는다
    OnChange(viewModel.state is VisitSummaryState.PremiumRequired) { _, required ->
        if (required) {
            billing.presentPaywall()
            billing.load(environment)
        }
    }
    OnChange(billing.isLocked) { wasLocked, locked -> if (wasLocked && !locked) viewModel.load(environment) }

    fun share(summary: VisitSummary) {
        if (isSharing) return
        isSharing = true
        shareError = null
        scope.launch {
            try {
                val today = LocalDate.now(HealthDailyCalculator.zone)
                val file = withContext(Dispatchers.IO) { VisitSummaryPdf.write(context, summary, today) }
                VisitSummaryPdf.share(context, file, summary.title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                shareError = "PDF를 만들지 못했어요. 잠시 뒤 다시 시도해 주세요."
            } finally {
                isSharing = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(CollogColors.gray50)) {
        HomeDetailHeader("진료 전 요약")
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = Spacing.x8),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SegmentedPicker(
                options = VisitSummaryViewModel.dayOptions,
                selection = viewModel.days,
                onSelect = { days -> scope.launch { viewModel.select(days, environment) } },
                label = VisitSummaryViewModel::title,
            )

            when (val state = viewModel.state) {
                VisitSummaryState.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = Spacing.x8), contentAlignment = Alignment.Center) {
                    CollogProgress()
                }
                VisitSummaryState.NotReady -> EmptyState(symbol = "doc.text.magnifyingglass", title = "아직 준비 중이에요")
                VisitSummaryState.NotShared -> NotSharedEmptyState()
                VisitSummaryState.PremiumRequired -> PremiumLockedState(onLearnMore = billing::presentPaywall)
                is VisitSummaryState.Error -> EmptyState(
                    symbol = "exclamationmark.circle",
                    title = "데이터를 불러오지 못했어요.",
                    message = state.message,
                    actionTitle = "다시 시도",
                    action = { scope.launch { viewModel.load(environment) } },
                )
                is VisitSummaryState.Ready -> {
                    SummaryContent(state.summary)
                    if (!state.summary.isEmpty) {
                        GreenButton(
                            "PDF로 저장·공유",
                            enabled = !isSharing,
                            onClick = { share(state.summary) },
                        )
                        shareError?.let { Text(it, style = specText(Pretendard.Medium, 12f, SpecColors.destructive)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryContent(summary: VisitSummary) {
    // ⓐ 머리
    Column(Modifier.specCard(padding = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(summary.name, style = specText(Pretendard.Bold, 18f))
            Text(
                summary.relation,
                style = specText(Pretendard.SemiBold, 12f, SpecColors.green),
                modifier = Modifier.background(SpecColors.greenSurface, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
        Text(summary.periodText, style = specText(Pretendard.Regular, 13f, SpecColors.sub))
        summary.conditionsText?.let { Text("등록 질환 · $it", style = specText(Pretendard.Regular, 13f, SpecColors.sub)) }
    }

    if (summary.isEmpty) {
        EmptyState(symbol = "doc.text.magnifyingglass", title = VisitSummary.EMPTY)
    } else {
        summary.callStatsText?.let { Section(VisitSummary.CALLS_TITLE) { Line(it) } }
        Section(VisitSummary.SIGNALS_TITLE) {
            if (summary.signals.isEmpty()) Line(VisitSummary.NO_SIGNALS, SpecColors.muted) else summary.signals.forEach { Line(it) }
        }
        if (summary.itemGroups.isNotEmpty()) {
            Section(VisitSummary.ITEMS_TITLE) {
                summary.itemGroups.forEachIndexed { index, group ->
                    if (index > 0) Spacer(Modifier.height(6.dp))
                    Text(group.title, style = specText(Pretendard.Bold, 13f, SpecColors.green))
                    group.lines.forEach { Line(it) }
                }
            }
        }
        if (summary.notes.isNotEmpty()) Section(VisitSummary.NOTES_TITLE) { summary.notes.forEach { Line(it) } }
        summary.repeatText?.let { Section(VisitSummary.REPEAT_TITLE) { Line(it) } }
        if (summary.safetyNotices.isNotEmpty()) {
            Section(VisitSummary.SAFETY_TITLE, background = SpecColors.concernSurface) {
                summary.safetyNotices.forEach { Line(it, CollogColors.red700) }
            }
        }
    }

    // ⓗ 고지
    if (summary.disclaimer.isNotBlank()) {
        Text(
            summary.disclaimer,
            style = specText(Pretendard.Regular, 12f, SpecColors.muted).copy(lineHeight = 18.sp).phraseLineBreaks(),
            modifier = Modifier.padding(horizontal = Spacing.x1),
        )
    }
}

@Composable
private fun Section(title: String, background: Color = Color.White, content: @Composable () -> Unit) {
    Column(
        Modifier.specCard(padding = 20.dp, background = background, shadowed = background == Color.White),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = specText(Pretendard.Bold, 15f))
        content()
    }
}

@Composable
private fun Line(text: String, color: Color = SpecColors.ink) {
    Text(text, style = specText(Pretendard.Regular, 14f, color).copy(lineHeight = 21.sp).phraseLineBreaks())
}

@Composable
private fun GreenButton(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(if (enabled) SpecColors.green else SpecColors.tag, RoundedCornerShape(14.dp))
            .pressable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = specText(Pretendard.Bold, 15f, if (enabled) Color.White else SpecColors.muted))
    }
}
