package com.jarvis.autonomous.cafe

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.util.Date

/**
 * Print-ready acknowledgement slip per submitted case.
 * Person, service, portal, ack, date, next step — no identifiers.
 * Android PdfDocument only (no iText/AGPL).
 */
object CafeReceiptPdf {

    fun write(caseFile: CafeCase, outFile: File): Boolean = runCatching {
        val def = CafeServices.byId(caseFile.serviceId)
        val lines = listOf(
            "Jarvis Cafe — Application Receipt",
            "",
            "Naam: ${caseFile.personDisplayName}",
            "Service: ${def?.titleHinglish ?: caseFile.serviceId}" +
                if (caseFile.variant.isNotBlank()) " (${caseFile.variant})" else "",
            "Portal: ${caseFile.portalHost}",
            "Acknowledgement: ${caseFile.ackNumber}",
            "Jama tareekh: ${Date(caseFile.appliedAtMs)}",
            "Status: ${caseFile.status}",
            if (caseFile.nextCheckAtMs > 0L) {
                "Agli status jaanch: ${Date(caseFile.nextCheckAtMs)}"
            } else "",
            "",
            "Ye slip sirf jaankari ke liye hai — sarkari raseed portal se hi milegi."
        )
        val doc = PdfDocument()
        val page = doc.startPage(
            PdfDocument.PageInfo.Builder(595, 842, 1).create()
        )
        val paint = Paint().apply { textSize = 14f }
        var y = 60f
        for (line in lines) {
            page.canvas.drawText(CafeRedaction.scrub(line), 40f, y, paint)
            y += 24f
        }
        doc.finishPage(page)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        true
    }.getOrDefault(false)
}
