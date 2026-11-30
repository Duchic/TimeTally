package com.timetally.app

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

data class ReportDocument(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val sessions: List<WorkSession>,
    val tasks: List<WorkTask>,
)

/** Writes a client-readable report without retaining a copy outside the selected document. */
fun writeReportPdf(report: ReportDocument, output: OutputStream) {
    val pdf = PdfDocument()
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 38, 42); textSize = 11f }
    val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(105, 110, 118); textSize = 9f }
    val strong = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(35, 38, 42); textSize = 16f; isFakeBoldText = true
    }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(220, 224, 229); strokeWidth = 1f }
    val money = NumberFormat.getCurrencyInstance(Locale.ENGLISH).apply { currency = Currency.getInstance("CZK") }
    val time = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH)
    val zone = ZoneId.systemDefault()
    fun formatted(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(time)
    fun amount(session: WorkSession): Double {
        val millis = (minOf(session.endMillis, report.endMillis) -
            maxOf(session.startMillis, report.startMillis)).coerceAtLeast(0)
        return millis.toDouble() / 3_600_000.0 * session.hourlyRateCents / 100.0
    }
    fun duration(ms: Long): String {
        if (ms in 1_000 until 60_000) return "00:00:%02d".format(Locale.ENGLISH, ms / 1_000)
        val minutes = ms / 60_000
        return "%d:%02d".format(Locale.ENGLISH, minutes / 60, minutes % 60)
    }
    try {
        var pageNumber = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
            val canvas = page!!.canvas
            canvas.drawText("TIMETALLY  /  WORK REPORT", 42f, 45f, muted)
            canvas.drawText(report.title.take(75), 42f, 76f, strong)
            canvas.drawText("${formatted(report.startMillis)}  —  ${formatted(report.endMillis)}", 42f, 96f, muted)
            canvas.drawLine(42f, 109f, 553f, 109f, line)
            y = 130f
        }
        newPage()
        report.sessions.sortedBy { it.startMillis }.forEach { session ->
            val task = report.tasks.firstOrNull { it.id == session.taskId } ?: return@forEach
            if (y > 735f) newPage()
            val canvas = page!!.canvas
            val effectiveStart = maxOf(session.startMillis, report.startMillis)
            val effectiveEnd = minOf(session.endMillis, report.endMillis)
            val rowTime = "${formatted(effectiveStart)} – ${formatted(effectiveEnd)}"
            canvas.drawText(task.name.take(36), 42f, y, ink)
            canvas.drawText(money.format(amount(session)), 485f, y, ink)
            y += 17f
            canvas.drawText("$rowTime  ·  ${duration(effectiveEnd - effectiveStart)}  ·  ${money.format(session.hourlyRateCents / 100.0)}/h  ·  ${session.billingStatus}",
                42f, y, muted)
            y += 15f
            if (session.description.isNotBlank()) {
                val words = session.description.replace('\n', ' ').split(Regex("\\s+"))
                var current = ""
                for (word in words) {
                    val candidate = if (current.isEmpty()) word else "$current $word"
                    if (muted.measureText(candidate) > 500f && current.isNotEmpty()) {
                        if (y > 760f) newPage()
                        page!!.canvas.drawText(current.take(130), 42f, y, muted)
                        y += 14f
                        current = word
                    } else current = candidate
                }
                if (current.isNotEmpty()) {
                    if (y > 760f) newPage()
                    page!!.canvas.drawText(current.take(130), 42f, y, muted)
                    y += 14f
                }
            }
            page!!.canvas.drawLine(42f, y + 5f, 553f, y + 5f, line)
            y += 21f
        }
        if (y > 760f) newPage()
        val totalHours = report.sessions.sumOf {
            (minOf(it.endMillis, report.endMillis) - maxOf(it.startMillis, report.startMillis)).coerceAtLeast(0)
        }
        val totalAmount = report.sessions.sumOf(::amount)
        page!!.canvas.drawText("TOTAL  ${duration(totalHours)}  /  ${money.format(totalAmount)}", 42f, y + 10f, strong)
        pdf.finishPage(page!!)
        pdf.writeTo(output)
    } finally { pdf.close() }
}
