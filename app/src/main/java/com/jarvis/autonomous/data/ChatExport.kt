package com.jarvis.autonomous.data

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1.35.0 (chat sections + export, design
 * CHAT_SECTIONS_EXPORT_DESIGN_2026-12-07.md §4): full-chat export —
 * PDF (default, framework PdfDocument, no dep), Text/Markdown, JSON.
 * DOCX NOT in v1. On-device only; the file's only exit is the user's
 * own share/SAF action. No hub call, no upload, no new permission.
 * The text/markdown/JSON writers are pure (harness-testable); only the
 * PDF renderer touches android.graphics.
 */
data class ExportTurn(
    val sender: String,
    val message: String,
    val tsMs: Long,
    val sectionId: String
)

/**
 * 1.36.11 — the ONE place that decides which chat-export formats
 * the agent path accepts and which file extension each gets.
 *
 * Root cause of the Markdown block (1.36.10 delivery): the format
 * set was written out by hand in THREE places — the engine gate
 * (JarvisAgentEngine), the lenient parser (LlmClient) — and the
 * writer's `when` had no Markdown branch, so "Markdown" fell to
 * the `else` (buildMarkdown, .txt) only if it survived the gate,
 * which it never did. One source of truth now: the gate, the
 * parser, and the writer all read this object, so they can never
 * drift apart again.
 *
 * "Text" stays a .txt file (Markdown body in a text file — the
 * Command tab writes it exactly this way, unchanged).
 * "Markdown" (and its "MD" abbreviation) gets a real .md file.
 * Pure — harness-testable.
 */
object ChatExportFormat {
    /** Formats the agent path accepts (case-insensitive). */
    val AGENT_FORMATS = setOf("PDF", "TEXT", "JSON", "MARKDOWN", "MD")

    fun isAgentFormat(format: String): Boolean =
        format.uppercase() in AGENT_FORMATS

    /** File extension (no dot) for an agent-path format. */
    fun extension(format: String): String = when (format.uppercase()) {
        "PDF" -> "pdf"
        "JSON" -> "json"
        "MARKDOWN", "MD" -> "md"
        else -> "txt"
    }
}

object ChatExportText {
    const val UNKNOWN_TIME = "samay pata nahi"
    const val ARCHIVE_HEADING = "Purani baat-cheet (archive)"
    const val SUMMARIES_HEADING = "Purane summaries (poora text nahi bacha)"

    fun formatTime(tsMs: Long): String =
        if (tsMs < 0) UNKNOWN_TIME
        else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(tsMs))

    fun formatDay(tsMs: Long): String =
        SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(tsMs))

    fun fileNameBase(nowMs: Long): String =
        "Jarvis-Chat-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.getDefault()).format(Date(nowMs))

    /**
     * Plain text / Markdown body. Sections in time order, messages in
     * time order inside each section. Archive entries (older than the
     * live 80) come first under their own heading. [scopeSectionId]
     * limits the export to one section (null = all). System lines are
     * excluded unless [includeSystem] is on. [summaries] are the
     * pre-80 one-line summaries — appendix only, never full text.
     */
    fun buildMarkdown(
        sections: List<ChatSection>,
        liveTurns: List<ExportTurn>,
        archiveTurns: List<ExportTurn>,
        summaries: List<String>,
        includeSystem: Boolean,
        scopeSectionId: String?,
        nowMs: Long
    ): String {
        val sb = StringBuilder()
        sb.append("# Jarvis chat export • ${formatDay(nowMs)}\n\n")
        sb.append("Sirf chat text — documents alag se share karein.\n")
        sb.append("Live 80 + archive (500 tak) verbatim; usse purana sirf summaries me hai.\n\n")
        val sectionById = sections.associateBy { it.id }
        val showTurn: (ExportTurn) -> Boolean =
            { (includeSystem || it.sender != "System") &&
                (scopeSectionId == null || it.sectionId == scopeSectionId) }

        if (scopeSectionId != null) {
            // One section: its archive turns + live turns, one block.
            val turns = (archiveTurns + liveTurns).filter(showTurn)
            if (turns.isNotEmpty()) {
                appendSectionBlock(sb, sectionById[scopeSectionId], turns)
            }
        } else {
            // Archive first (oldest), under its own heading.
            val arch = archiveTurns.filter(showTurn)
            if (arch.isNotEmpty()) {
                sb.append("## $ARCHIVE_HEADING\n\n")
                arch.forEach { sb.append(turnLine(it)).append("\n") }
                sb.append("\n")
            }
            // Live sections in time order (sections list is
            // time-ordered). A turn whose sectionId has no matching
            // section record renders under "Purani baat-cheet".
            val liveBySection = liveTurns.filter(showTurn).groupBy { it.sectionId }
            val orderedSectionIds = sections.map { it.id } +
                liveBySection.keys.filter { it !in sections.map { s -> s.id } }
            for (sectionId in orderedSectionIds) {
                val turns = liveBySection[sectionId].orEmpty()
                if (turns.isEmpty()) continue
                appendSectionBlock(sb, sectionById[sectionId], turns)
            }
        }

        if (summaries.isNotEmpty() && scopeSectionId == null) {
            sb.append("## $SUMMARIES_HEADING\n\n")
            summaries.forEach { sb.append("- ").append(it).append("\n") }
            sb.append("\n")
        }
        return sb.toString()
    }

    private fun appendSectionBlock(sb: StringBuilder, section: ChatSection?, turns: List<ExportTurn>) {
        val title = section?.title ?: ChatSectionStore.MIGRATION_TITLE
        val firstTs = turns.firstOrNull()?.tsMs ?: -1L
        val whenPart = if (firstTs >= 0) " • ${formatDay(firstTs)}, ${formatTime(firstTs)}" else ""
        sb.append("## $title • ${turns.size} msgs$whenPart\n\n")
        turns.forEach { sb.append(turnLine(it)).append("\n") }
        sb.append("\n")
    }

    fun turnLine(turn: ExportTurn): String =
        "- [${formatTime(turn.tsMs)}] ${turn.sender}: ${turn.message}"

    /** Raw backup: sections + live + archive, verbatim. */
    fun buildJson(
        sections: List<ChatSection>,
        liveTurns: List<ExportTurn>,
        archiveTurns: List<ExportTurn>,
        nowMs: Long
    ): String {
        val root = JSONObject()
        root.put("exportedAtMs", nowMs)
        root.put("app", "Jarvis")
        val secArr = JSONArray()
        sections.forEach { secArr.put(it.toJson()) }
        root.put("sections", secArr)
        root.put("live", turnsToJson(liveTurns))
        root.put("archive", turnsToJson(archiveTurns))
        return root.toString(2)
    }

    private fun turnsToJson(turns: List<ExportTurn>): JSONArray {
        val arr = JSONArray()
        turns.forEach { t ->
            arr.put(JSONObject().apply {
                put("sender", t.sender)
                put("message", t.message)
                put("tsMs", t.tsMs)
                put("sectionId", t.sectionId)
            })
        }
        return arr
    }
}

/**
 * PDF renderer (§4.2): framework PdfDocument, A4, ~11pt black on
 * white, one section per headed block, page numbers + footer.
 * Print-plain by design — not the app's cream theme.
 */
object ChatExportPdf {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40
    private const val BODY_SIZE = 11f
    private const val HEAD_SIZE = 13f
    private const val TITLE_SIZE = 16f
    private const val FOOT_SIZE = 9f

    fun render(
        sections: List<ChatSection>,
        liveTurns: List<ExportTurn>,
        archiveTurns: List<ExportTurn>,
        summaries: List<String>,
        includeSystem: Boolean,
        scopeSectionId: String?,
        nowMs: Long
    ): ByteArray {
        val md = ChatExportText.buildMarkdown(
            sections, liveTurns, archiveTurns, summaries,
            includeSystem, scopeSectionId, nowMs
        )
        return renderMarkdown(md, nowMs)
    }

    /** Draws pre-built markdown-ish lines (## headings, "- [..]" turns). */
    fun renderMarkdown(markdown: String, nowMs: Long): ByteArray {
        val doc = PdfDocument()
        val bodyPaint = Paint().apply { color = Color.BLACK; textSize = BODY_SIZE }
        val headPaint = Paint().apply { color = Color.BLACK; textSize = HEAD_SIZE; isFakeBoldText = true }
        val titlePaint = Paint().apply { color = Color.BLACK; textSize = TITLE_SIZE; isFakeBoldText = true }
        val footPaint = Paint().apply { color = Color.GRAY; textSize = FOOT_SIZE }
        val footerText = "Jarvis chat export • ${ChatExportText.formatDay(nowMs)}"
        val contentWidth = (PAGE_W - 2 * MARGIN).toFloat()
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var y = MARGIN + 16f
        fun newPage() {
            drawFooter(page, footerText, pageNo, footPaint)
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            y = MARGIN + 16f
        }
        fun ensureSpace(need: Float) {
            if (y + need > PAGE_H - MARGIN - 24f) newPage()
        }
        for (rawLine in markdown.lines()) {
            val line = rawLine.trimEnd()
            when {
                line.startsWith("# ") -> {
                    ensureSpace(28f)
                    y += 8f
                    page.canvas.drawText(line.removePrefix("# ").trim(), MARGIN.toFloat(), y, titlePaint)
                    y += 22f
                }
                line.startsWith("## ") -> {
                    ensureSpace(24f)
                    y += 10f
                    page.canvas.drawText(line.removePrefix("## ").trim(), MARGIN.toFloat(), y, headPaint)
                    y += 18f
                }
                line.isBlank() -> {
                    y += 6f
                }
                else -> {
                    val wrapped = wrapLine(line, bodyPaint, contentWidth)
                    for (w in wrapped) {
                        ensureSpace(16f)
                        page.canvas.drawText(w, MARGIN.toFloat(), y, bodyPaint)
                        y += 15f
                    }
                }
            }
        }
        drawFooter(page, footerText, pageNo, footPaint)
        doc.finishPage(page)
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private fun drawFooter(page: PdfDocument.Page, text: String, pageNo: Int, paint: Paint) {
        page.canvas.drawText(text, MARGIN.toFloat(), (PAGE_H - 24).toFloat(), paint)
        val num = "page $pageNo"
        page.canvas.drawText(num, (PAGE_W - MARGIN - paint.measureText(num)), (PAGE_H - 24).toFloat(), paint)
    }

    private fun wrapLine(line: String, paint: Paint, maxWidth: Float): List<String> {
        if (paint.measureText(line) <= maxWidth) return listOf(line)
        val out = ArrayList<String>()
        var rest = line
        while (paint.measureText(rest) > maxWidth) {
            var cut = rest.length
            while (cut > 0 && paint.measureText(rest.substring(0, cut)) > maxWidth) cut--
            if (cut <= 0) cut = 1 // one char can never exceed the width; never stall.
            // Prefer a word boundary.
            val space = rest.substring(0, cut).lastIndexOf(' ')
            if (space > maxWidth / BODY_SIZE / 2) cut = space
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
            if (rest.isEmpty()) break
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }
}
