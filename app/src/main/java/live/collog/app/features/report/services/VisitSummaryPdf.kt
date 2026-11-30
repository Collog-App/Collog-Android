package live.collog.app.features.report.services

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import live.collog.app.R
import live.collog.app.features.report.models.VisitPdfFit
import live.collog.app.features.report.models.VisitSummary

/**
 * 진료 전 요약을 A4 한 장 PDF 로 만든다(계획서 ②, `android.graphics.pdf.PdfDocument`). 화면과 같은 순서로 그리고,
 * 한 장을 넘으면 목록마다 앞쪽 몇 줄만 남기고 「외 N건」([VisitPdfFit]). 맨 아래 고지와 「콜록에서 만든 요약 · 만든 날」.
 * 파일은 앱 캐시 폴더에만 두고 만들 때마다 전 파일을 지운다. 공유는 FileProvider 로 시스템 공유 창을 연다.
 */
object VisitSummaryPdf {
    private const val PAGE_WIDTH = 595 // A4, 1/72 인치
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 44f
    private const val DIRECTORY = "visit-summary"
    private val fileDate: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE

    fun fileName(today: LocalDate): String = "collog-visit-summary-${today.format(fileDate)}.pdf"

    /** [today]는 서울 날짜(파일 이름·「만든 날」). 디스크 쓰기라 IO 스레드에서 부른다. */
    fun write(context: Context, summary: VisitSummary, today: LocalDate): File {
        val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val file = File(directory, fileName(today))
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            Painter(Fonts(context)).draw(page.canvas, summary, today)
            document.finishPage(page)
            file.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
        return file
    }

    fun share(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private class Fonts(context: Context) {
        val regular: Typeface = ResourcesCompat.getFont(context, R.font.pretendard_regular) ?: Typeface.DEFAULT
        val bold: Typeface = ResourcesCompat.getFont(context, R.font.pretendard_bold) ?: Typeface.DEFAULT_BOLD
    }

    /** 한 덩어리 글. [gap]은 위 여백. */
    private class Block(val text: String, val paint: TextPaint, val gap: Float, val indent: Float = 0f) {
        val layout: StaticLayout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, (PAGE_WIDTH - MARGIN * 2 - indent).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.2f)
            .setIncludePad(false)
            .build()
        val height: Float get() = gap + layout.height

        fun draw(canvas: Canvas, top: Float): Float {
            canvas.save()
            canvas.translate(MARGIN + indent, top + gap)
            layout.draw(canvas)
            canvas.restore()
            return top + height
        }
    }

    /** 고정 덩어리이거나, 앞쪽 몇 줄만 남길 수 있는 목록. */
    private sealed interface Part {
        class Fixed(val block: Block) : Part
        class Lines(val blocks: List<Block>) : Part
    }

    private class Painter(fonts: Fonts) {
        private val ink = Color.rgb(0x2D, 0x31, 0x39)
        private val sub = Color.rgb(0x4A, 0x50, 0x58)
        private val muted = Color.rgb(0x8A, 0x90, 0x99)
        private val green = Color.rgb(0x3E, 0x9A, 0x62)
        private val red = Color.rgb(0xC3, 0x0D, 0x00)

        private val title = paint(fonts.bold, 19f, ink)
        private val header = paint(fonts.bold, 12f, ink)
        private val meta = paint(fonts.regular, 10.5f, sub)
        private val section = paint(fonts.bold, 12f, green)
        private val group = paint(fonts.bold, 10.5f, ink)
        private val body = paint(fonts.regular, 10.5f, ink)
        private val safety = paint(fonts.regular, 10.5f, red)
        private val note = paint(fonts.regular, 9f, muted)

        private fun paint(typeface: Typeface, size: Float, color: Int) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
        }

        fun draw(canvas: Canvas, summary: VisitSummary, today: LocalDate) {
            // 페이지는 기본이 투명이라 어두운 미리보기에서 글이 안 보인다. 먼저 흰색으로 채운다
            canvas.drawColor(Color.WHITE)
            val parts = parts(summary)
            val footer = listOf(
                Block(summary.disclaimer, note, 0f),
                Block("콜록에서 만든 요약 · 만든 날 $today", note, 4f),
            ).filter { it.text.isNotBlank() }
            val lists = parts.filterIsInstance<Part.Lines>()
            val fixed = parts.filterIsInstance<Part.Fixed>().sumOf { it.block.height.toDouble() }.toFloat() +
                footer.sumOf { it.height.toDouble() }.toFloat() + 16f
            val more = Block(VisitPdfFit.moreText(99), body, 3f, indent = 8f).height
            val keep = VisitPdfFit.keep(
                lists.map { list -> list.blocks.map { it.height } },
                fixed = fixed,
                moreHeight = more,
                available = PAGE_HEIGHT - MARGIN * 2,
            )

            var y = MARGIN
            var listIndex = 0
            for (part in parts) {
                when (part) {
                    is Part.Fixed -> y = part.block.draw(canvas, y)
                    is Part.Lines -> {
                        val kept = keep[listIndex++]
                        part.blocks.take(kept).forEach { y = it.draw(canvas, y) }
                        val hidden = part.blocks.size - kept
                        if (hidden > 0) y = Block(VisitPdfFit.moreText(hidden), meta, 3f, indent = 8f).draw(canvas, y)
                    }
                }
            }

            var footerTop = PAGE_HEIGHT - MARGIN - footer.sumOf { it.height.toDouble() }.toFloat()
            footer.forEach { footerTop = it.draw(canvas, footerTop) }
        }

        private fun parts(summary: VisitSummary): List<Part> = buildList {
            fun fixed(text: String, paint: TextPaint, gap: Float, indent: Float = 0f) = add(Part.Fixed(Block(text, paint, gap, indent)))
            fun lines(items: List<String>, paint: TextPaint = body) =
                add(Part.Lines(items.map { Block("· $it", paint, 3f, indent = 8f) }))

            // ⓐ 머리
            fixed(summary.title, title, 0f)
            fixed("${summary.name} · ${summary.relation}", header, 12f)
            fixed("기간 ${summary.periodText}", meta, 4f)
            summary.conditionsText?.let { fixed("등록 질환 $it", meta, 2f) }

            if (summary.isEmpty) {
                fixed(VisitSummary.EMPTY, body, 18f)
                return@buildList
            }
            // ⓑ 통화 기록
            summary.callStatsText?.let {
                fixed(VisitSummary.CALLS_TITLE, section, 16f)
                fixed(it, body, 4f)
            }
            // ⓒ 평소와 달라진 점
            fixed(VisitSummary.SIGNALS_TITLE, section, 14f)
            if (summary.signals.isEmpty()) fixed(VisitSummary.NO_SIGNALS, body, 4f) else lines(summary.signals)
            // ⓓ 통화에서 나온 이야기
            if (summary.itemGroups.isNotEmpty()) {
                fixed(VisitSummary.ITEMS_TITLE, section, 14f)
                summary.itemGroups.forEach { item ->
                    fixed(item.title, group, 6f)
                    lines(item.lines)
                }
            }
            // ⓔ 가족이 적은 메모
            if (summary.notes.isNotEmpty()) {
                fixed(VisitSummary.NOTES_TITLE, section, 14f)
                lines(summary.notes)
            }
            // ⓕ 되묻는 표현
            summary.repeatText?.let {
                fixed(VisitSummary.REPEAT_TITLE, section, 14f)
                fixed(it, body, 4f)
            }
            // ⓖ 응급 관련 말씀
            if (summary.safetyNotices.isNotEmpty()) {
                fixed(VisitSummary.SAFETY_TITLE, section, 14f)
                lines(summary.safetyNotices, safety)
            }
        }
    }
}
