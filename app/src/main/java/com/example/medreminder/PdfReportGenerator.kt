
package com.example.medreminder

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.ceil

object PdfReportGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40f

    private fun parseDateToMillis(dateStr: String): Long {
        return try {
            SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).parse(dateStr)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun generateAndSave(
        context: Context,
        uri: Uri,
        startDateStr: String,
        endDateStr: String,
        allSugar: List<SugarRecord>,
        allMeds: List<Medicine>
    ): Boolean {
        val startMs = parseDateToMillis(startDateStr)
        val endMs = parseDateToMillis(endDateStr) + 86399999L

        val dailyFirstSugar = allSugar
            .filter {
                val ms = parseDateToMillis(it.date)
                ms in startMs..endMs
            }
            .sortedWith(compareBy({ parseDateToMillis(it.date) }, { it.time }))
            .distinctBy { it.date }

        val pdfDocument = PdfDocument()
        var pageNumber = 1
        var page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#004D40"); textSize = 14f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY; textSize = 11f
        }

        var yPos = 50f
        canvas.drawText("Отчёт о здоровье и приёме лекарств", MARGIN, yPos, titlePaint)
        yPos += 22f
        canvas.drawText("Период: с $startDateStr по $endDateStr", MARGIN, yPos, textPaint)
        yPos += 35f

        canvas.drawText("1. График сахара по дням (первый замер за день)", MARGIN, yPos, sectionPaint)
        yPos += 20f
        yPos = drawSugarChart(canvas, yPos, dailyFirstSugar)
        yPos += 35f

        canvas.drawText("2. Лекарства на курсе в этот период", MARGIN, yPos, sectionPaint)
        yPos += 22f

        if (allMeds.isEmpty()) {
            canvas.drawText("Активных записей о лекарствах нет.", MARGIN, yPos, textPaint)
        } else {
            for (med in allMeds) {
                if (yPos > PAGE_HEIGHT - 50f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    yPos = 50f
                }
                val doseInfo = if (med.dosage.isNotEmpty()) " (${med.dosage})" else ""
                canvas.drawText("• ${med.name}$doseInfo — осталось приёмов: ${med.remainingDoses}", MARGIN + 10f, yPos, textPaint)
                yPos += 20f
            }
        }

        pdfDocument.finishPage(page)

        return try {
            context.contentResolver.openOutputStream(uri)?.use { out -> pdfDocument.writeTo(out) }
            pdfDocument.close()
            true
        } catch (_: Exception) {
            pdfDocument.close()
            false
        }
    }

    private fun drawSugarChart(canvas: Canvas, startY: Float, data: List<SugarRecord>): Float {
        val chartLeft = MARGIN + 30f
        val chartRight = PAGE_WIDTH - MARGIN
        val chartTop = startY
        val chartBottom = startY + 170f
        val chartWidth = chartRight - chartLeft
        val chartHeight = chartBottom - chartTop

        val borderPaint = Paint().apply { color = Color.GRAY; strokeWidth = 1f; style = Paint.Style.STROKE }
        val gridPaint = Paint().apply { color = Color.parseColor("#E0F2F1"); strokeWidth = 1f }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 9f }

        canvas.drawRect(chartLeft, chartTop, chartRight, chartBottom, borderPaint)

        if (data.isEmpty()) {
            canvas.drawText("Нет замеров сахара за выбранный период", chartLeft + 20f, chartTop + 85f, labelPaint)
            return chartBottom
        }

        val maxY = ceil(data.maxOf { it.value }.coerceAtLeast(10f) / 2f) * 2f
        for (i in 0..5) {
            val valY = (maxY / 5) * i
            val y = chartBottom - (i.toFloat() / 5) * chartHeight
            canvas.drawLine(chartLeft, y, chartRight, y, gridPaint)
            canvas.drawText(String.format(Locale.US, "%.1f", valY), MARGIN, y + 3f, labelPaint)
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0288D1"); strokeWidth = 2.5f; style = Paint.Style.STROKE }
        val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#00796B"); style = Paint.Style.FILL }

        val stepX = if (data.size > 1) chartWidth / (data.size - 1) else chartWidth / 2f
        val path = Path()
        val labelStep = ceil(data.size / 7.0).toInt().coerceAtLeast(1)

        data.forEachIndexed { index, rec ->
            val x = if (data.size > 1) chartLeft + index * stepX else chartLeft + chartWidth / 2f
            val y = chartBottom - (rec.value / maxY) * chartHeight
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)

            canvas.drawCircle(x, y, 4f, pointPaint)
            canvas.drawText(rec.value.toString(), x - 8f, y - 7f, labelPaint)

            if (index % labelStep == 0 || index == data.lastIndex) {
                canvas.drawText(rec.date.take(5), x - 12f, chartBottom + 14f, labelPaint)
            }
        }
        canvas.drawPath(path, linePaint)
        return chartBottom + 15f
    }
}
