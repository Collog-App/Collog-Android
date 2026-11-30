package live.collog.app.features.timeline.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.launch
import live.collog.app.features.settings.views.components.SettingsAlert
import live.collog.app.features.timeline.models.SymptomNoteInput
import live.collog.app.features.timeline.models.caption
import live.collog.app.shared.models.NoteCategory
import live.collog.app.shared.services.api.SymptomNoteDto
import live.collog.app.shared.ui.designsystem.CollogColors
import live.collog.app.shared.ui.designsystem.LocalViewerAccent
import live.collog.app.shared.ui.designsystem.Pretendard
import live.collog.app.shared.ui.designsystem.SpecColors
import live.collog.app.shared.ui.designsystem.pretendardPlain
import live.collog.app.shared.ui.designsystem.specCard
import live.collog.app.shared.ui.designsystem.phraseLineBreaks
import live.collog.app.shared.ui.designsystem.specText
import live.collog.app.shared.ui.pressable

/** 타임라인 머리 오른쪽 「직접 기록」(계획서 ④). 보는 사람 칩과 같은 색. */
@Composable
fun SymptomNoteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalViewerAccent.current
    Text(
        "+ 직접 기록",
        style = specText(Pretendard.SemiBold, 13f, accent.text),
        modifier = modifier
            .pressable(onClick = onClick)
            .background(accent.light, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics { contentDescription = "직접 기록" },
    )
}

/** 타임라인 속 직접 기록 한 건: 「직접 기록 · 증상 · 지민」 + 글. 내가 쓴 것은 길게 눌러 지운다(확인 한 번). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SymptomNoteCard(note: SymptomNoteDto, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var confirming by remember { mutableStateOf(false) }
    Column(
        modifier
            .specCard(padding = 18.dp)
            .then(
                if (note.mine) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onLongClickLabel = "기록 지우기",
                        onLongClick = { confirming = true },
                        onClick = {},
                    )
                } else {
                    Modifier
                },
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(note.caption(), style = specText(Pretendard.SemiBold, 12f, SpecColors.green))
        Text(note.text, style = specText(Pretendard.Regular, 14f).copy(lineHeight = 22.sp).phraseLineBreaks())
    }
    if (confirming) {
        SettingsAlert(
            title = "이 기록을 지울까요?",
            message = note.text,
            confirmText = "지우기",
            destructive = true,
            onConfirm = onDelete,
            onDismiss = { confirming = false },
        )
    }
}

/**
 * 「직접 기록」 입력 시트: 날짜(기본 오늘, 1년 전~오늘), 범주 칩, 글(200자), 저장.
 * [onSave]는 성공하면 null, 실패하면 보일 문구(동의 409 는 서버 문구 그대로)를 돌려준다. [today]는 서울 날짜.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SymptomNoteSheet(
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: suspend (LocalDate, NoteCategory, String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(today) }
    var category by remember { mutableStateOf(NoteCategory.Symptom) }
    var text by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picksDate by remember { mutableStateOf(false) }
    val canSave = SymptomNoteInput.canSave(text) && !isSaving

    fun save() {
        if (!canSave) return
        isSaving = true
        error = null
        scope.launch {
            try {
                val message = onSave(date, category, text)
                if (message == null) onDismiss() else error = message
            } finally {
                isSaving = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CollogColors.gray50,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("직접 기록", style = specText(Pretendard.Bold, 18f))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("날짜", Modifier.weight(1f), style = specText(Pretendard.Medium, 14f, SpecColors.sub))
                Text(
                    "${date.monthValue}월 ${date.dayOfMonth}일" + if (date == today) " (오늘)" else "",
                    style = specText(Pretendard.SemiBold, 14f),
                    modifier = Modifier
                        .pressable { picksDate = true }
                        .background(Color.White, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NoteCategory.entries.forEach { option ->
                    val selected = option == category
                    Text(
                        option.title,
                        style = specText(Pretendard.SemiBold, 13f, if (selected) Color.White else SpecColors.sub),
                        modifier = Modifier
                            .pressable { category = option }
                            .background(if (selected) SpecColors.green else SpecColors.chip, CircleShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp)
                    .background(Color.White, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                Box {
                    if (text.isEmpty()) {
                        Text(SymptomNoteInput.PLACEHOLDER, style = specText(Pretendard.Regular, 14f, SpecColors.muted))
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = SymptomNoteInput.limit(it) },
                        textStyle = specText(Pretendard.Regular, 14f).copy(lineHeight = 21.sp),
                        cursorBrush = SolidColor(SpecColors.green),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${text.length}/${SymptomNoteInput.MAX_LENGTH}",
                    style = specText(Pretendard.Regular, 11f, SpecColors.muted),
                    modifier = Modifier.align(Alignment.End),
                )
            }

            error?.let { Text(it, style = specText(Pretendard.Medium, 12f, SpecColors.destructive)) }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .background(if (canSave) SpecColors.green else SpecColors.tag, RoundedCornerShape(14.dp))
                    .pressable(enabled = canSave, onClick = ::save),
                contentAlignment = Alignment.Center,
            ) {
                Text("저장", style = specText(Pretendard.Bold, 15f, if (canSave) Color.White else SpecColors.muted))
            }
        }
    }

    if (picksDate) {
        // DatePicker 는 UTC 자정 밀리초로 날짜를 다룬다. 기기 언어와 상관없이 한국어 달력(문구는 한국어뿐), 색은 앱 초록
        val colors = DatePickerDefaults.colors(
            containerColor = Color.White,
            selectedDayContainerColor = SpecColors.green,
            todayDateBorderColor = SpecColors.green,
            todayContentColor = SpecColors.green,
            selectedYearContainerColor = SpecColors.green,
            currentYearContentColor = SpecColors.green,
        )
        val state = remember {
            DatePickerState(
                locale = Locale.KOREAN,
                initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
                yearRange = SymptomNoteInput.earliest(today).year..today.year,
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        SymptomNoteInput.isSelectable(utcDate(utcTimeMillis), today)

                    override fun isSelectableYear(year: Int): Boolean = year in SymptomNoteInput.earliest(today).year..today.year
                },
            )
        }
        DatePickerDialog(
            onDismissRequest = { picksDate = false },
            colors = colors,
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let(::utcDate)?.takeIf { SymptomNoteInput.isSelectable(it, today) }?.let { date = it }
                    picksDate = false
                }) { Text("확인", style = pretendardPlain(Pretendard.SemiBold, 16f, CollogColors.blue600)) }
            },
            dismissButton = {
                TextButton(onClick = { picksDate = false }) {
                    Text("취소", style = pretendardPlain(Pretendard.Medium, 16f, CollogColors.blue600))
                }
            },
        ) { DatePicker(state, title = null, headline = null, showModeToggle = false, colors = colors) }
    }
}

private fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
