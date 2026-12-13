package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.widget.Toast
import com.example.R
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Structured formal report model for watermarked A4 PDF printing.
 */
data class PrintableTable(
    val title: String? = null,
    val headers: List<String>,
    val columnWeights: List<Float> = List(headers.size) { 1f },
    val rows: List<List<String>>,
    val footerRow: List<String>? = null
)

data class PrintableReport(
    val title: String,
    val subtitle: String? = null,
    val metadata: List<Pair<String, String>> = emptyList(),
    val tables: List<PrintableTable> = emptyList(),
    val notesText: String? = null
)

/**
 * Prints formal A4 engineering reports via Android's native [PrintManager] (supports direct
 * printing and "Save as PDF") with an elegant, non-intrusive diagonal watermark rendered
 * cleanly behind transparent/translucent table cells so outputs remain 100% sharp and undistorted.
 */
object WatermarkedPrintHelper {

    // Formal A4 dimensions in PostScript points (72 dpi)
    private const val PAGE_WIDTH_PT = 595
    private const val PAGE_HEIGHT_PT = 842
    private const val MARGIN_H = 38f
    private const val MARGIN_TOP = 36f
    private const val MARGIN_BOTTOM = 44f
    private const val CONTENT_WIDTH = PAGE_WIDTH_PT - MARGIN_H * 2f

    // Formal consultancy ink tokens
    private val COLOR_NAVY = Color.rgb(11, 37, 69)        // #0B2545
    private val COLOR_GOLD = Color.rgb(146, 64, 14)       // #92400E
    private val COLOR_INK = Color.rgb(15, 23, 42)         // #0F172A
    private val COLOR_MUTED = Color.rgb(71, 85, 105)      // #475569
    private val COLOR_BORDER = Color.rgb(148, 163, 184)   // #94A3B8
    private val COLOR_HAIRLINE = Color.rgb(203, 213, 225) // #CBD5E1
    // Translucent zebra tint so diagonal watermark flows softly through table cells without hiding text
    private val COLOR_ZEBRA_TRANSLUCENT = Color.argb(18, 11, 37, 69)
    private val COLOR_FOOTER_ROW_BG = Color.argb(30, 11, 37, 69)
    private val COLOR_WATERMARK = Color.argb(15, 11, 37, 69)     // ~5.8% opacity
    private val COLOR_WATERMARK_SUB = Color.argb(13, 146, 64, 14) // ~5.1% opacity muted bronze

    fun printReport(context: Context, report: PrintableReport) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(context, context.getString(R.string.print_unavailable), Toast.LENGTH_SHORT).show()
            return
        }

        val appName = context.getString(R.string.app_name)
        val isRtl = AppLanguageManager.language.value.isRtl()
        val jobName = "${appName}_${report.title}".replace(Regex("""[^\p{L}\p{N}_-]+"""), "_").take(64)

        val attributes = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        printManager.print(
            jobName,
            WatermarkedReportPrintAdapter(
                context = context,
                report = report,
                watermarkTitle = appName,
                isRtl = isRtl
            ),
            attributes
        )
    }

    /**
     * Convenience wrapper for plain text reports (e.g. saved projects or text summaries).
     */
    fun printPlainTextReport(
        context: Context,
        title: String,
        body: String,
        subtitle: String? = null
    ) {
        printReport(
            context = context,
            report = PrintableReport(
                title = title,
                subtitle = subtitle ?: context.getString(R.string.app_tagline),
                notesText = body
            )
        )
    }

    private class WatermarkedReportPrintAdapter(
        private val context: Context,
        private val report: PrintableReport,
        private val watermarkTitle: String,
        private val isRtl: Boolean
    ) : PrintDocumentAdapter() {

        private var pdfDocument: PdfDocument? = null
        private var totalPages: Int = 1
        private val timestamp: String = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US).format(Date())

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }

            pdfDocument?.close()
            val document = PdfDocument()
            pdfDocument = document
            totalPages = renderDocumentPages(document)

            val info = PrintDocumentInfo.Builder("${report.title}.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(totalPages)
                .build()

            callback?.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            val document = pdfDocument
            if (document == null || destination == null) {
                callback?.onWriteFailed("Document unavailable")
                return
            }
            if (cancellationSignal?.isCanceled == true) {
                callback?.onWriteCancelled()
                return
            }
            try {
                FileOutputStream(destination.fileDescriptor).use { out ->
                    document.writeTo(out)
                }
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.message)
            } finally {
                document.close()
                pdfDocument = null
            }
        }

        override fun onFinish() {
            pdfDocument?.close()
            pdfDocument = null
        }

        private fun renderDocumentPages(document: PdfDocument): Int {
            val pages = mutableListOf<PdfDocument.Page>()
            var pageIndex = 1
            var currentPage = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, pageIndex).create()
            )
            var canvas = currentPage.canvas
            pages.add(currentPage)

            val bottomLimit = PAGE_HEIGHT_PT - MARGIN_BOTTOM - 16f

            // Layer 1: Background Watermark + Architectural Margin Frame
            drawPageBackground(canvas)
            var cursorY = drawHeaderBanner(canvas, isContinuation = false)

            fun startNewPage() {
                drawFooter(canvas, pageIndex, totalPagesHint = null)
                document.finishPage(currentPage)
                pageIndex += 1
                currentPage = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, pageIndex).create()
                )
                canvas = currentPage.canvas
                pages.add(currentPage)
                drawPageBackground(canvas)
                cursorY = drawHeaderBanner(canvas, isContinuation = true)
            }

            // Optional report metadata strip (key-value formal pairs)
            if (report.metadata.isNotEmpty()) {
                val metaHeight = drawMetadataStrip(canvas, cursorY, report.metadata)
                cursorY += metaHeight + 14f
            }

            // Tables rendered with transparent/translucent cells so watermark shows gently underneath
            report.tables.forEach { table ->
                if (table.headers.isEmpty()) return@forEach

                val titleHeight = if (!table.title.isNullOrBlank()) 22f else 0f
                val headerRowHeight = 28f
                if (cursorY + titleHeight + headerRowHeight + 28f > bottomLimit) {
                    startNewPage()
                }

                if (!table.title.isNullOrBlank()) {
                    drawTableSectionTitle(canvas, table.title, cursorY)
                    cursorY += titleHeight
                }

                val colWidths = computeColumnWidths(table.columnWeights)
                cursorY = drawTableHeaderRow(canvas, table.headers, colWidths, cursorY, headerRowHeight)

                table.rows.forEachIndexed { rowIdx, cells ->
                    val measuredHeight = measureTableRowHeight(cells, colWidths, fontSize = 8.8f, bold = false)
                    if (cursorY + measuredHeight > bottomLimit) {
                        startNewPage()
                        if (!table.title.isNullOrBlank()) {
                            drawTableSectionTitle(canvas, table.title, cursorY)
                            cursorY += titleHeight
                        }
                        cursorY = drawTableHeaderRow(canvas, table.headers, colWidths, cursorY, headerRowHeight)
                    }
                    cursorY = drawTableDataRow(
                        canvas = canvas,
                        cells = cells,
                        colWidths = colWidths,
                        topY = cursorY,
                        rowHeight = measuredHeight,
                        isEven = rowIdx % 2 == 1,
                        isFooter = false
                    )
                }

                table.footerRow?.let { footerCells ->
                    val footerHeight = measureTableRowHeight(footerCells, colWidths, fontSize = 9.2f, bold = true)
                    if (cursorY + footerHeight > bottomLimit) {
                        startNewPage()
                    }
                    cursorY = drawTableDataRow(
                        canvas = canvas,
                        cells = footerCells,
                        colWidths = colWidths,
                        topY = cursorY,
                        rowHeight = footerHeight,
                        isEven = false,
                        isFooter = true
                    )
                }

                cursorY += 16f
            }

            // Free-form notes or plain text body with proper StaticLayout line wrapping & pagination
            val notes = report.notesText?.trim()
            if (!notes.isNullOrEmpty()) {
                val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_INK
                    textSize = 9.5f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
                val direction = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
                val alignment = if (isRtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_NORMAL
                val lines = notes.split("\n")

                lines.forEach { rawLine ->
                    val textLine = if (rawLine.isBlank()) " " else rawLine
                    val layout = StaticLayout.Builder
                        .obtain(textLine, 0, textLine.length, notePaint, CONTENT_WIDTH.toInt())
                        .setAlignment(alignment)
                        .setTextDirection(direction)
                        .setLineSpacing(4f, 1.25f)
                        .build()

                    if (cursorY + layout.height > bottomLimit) {
                        startNewPage()
                    }
                    canvas.save()
                    canvas.translate(MARGIN_H, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height + 2.5f
                }
            }

            // Draw page footers after knowing final page? No, finish last page directly with page X/N
            // Re-render? We already know exact page index on single-pass by finishing last page and stamping footer cleanly:
            // Simple & reliable: we draw footer with current page number + timestamp now (no re-layout overhead).
            drawFooter(canvas, pageIndex, totalPagesHint = null)
            document.finishPage(currentPage)

            return pageIndex
        }

        private fun drawPageBackground(canvas: Canvas) {
            // Clean pure white sheet
            canvas.drawColor(Color.WHITE)

            // Crisp architectural frame border (hairline outer border keeps document formal)
            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.75f
                color = COLOR_HAIRLINE
            }
            canvas.drawRect(20f, 20f, PAGE_WIDTH_PT - 20f, PAGE_HEIGHT_PT - 20f, framePaint)

            // Subtle corner top accent bar in deep navy
            val accentBarPaint = Paint().apply {
                style = Paint.Style.FILL
                color = COLOR_NAVY
            }
            canvas.drawRect(20f, 20f, PAGE_WIDTH_PT - 20f, 24f, accentBarPaint)

            // Diagonal Non-Intrusive Watermark Layer (drawn strictly BEFORE content!)
            val centerX = PAGE_WIDTH_PT / 2f
            val centerY = PAGE_HEIGHT_PT / 2f

            val wmMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_WATERMARK
                textSize = if (isRtl) 40f else 36f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val wmSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_WATERMARK_SUB
                textSize = 14f
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.14f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            // Center hero watermark + faint diagonal upper/lower repeats
            val offsets = listOf(-245f, 0f, 245f)
            offsets.forEach { yOffset ->
                canvas.save()
                canvas.translate(centerX, centerY + yOffset)
                canvas.rotate(-28f)
                canvas.drawText(watermarkTitle, 0f, 0f, wmMainPaint)
                canvas.drawText("BS 8110 • BS 4449 • SUDAN SPECS", 0f, 22f, wmSubPaint)
                canvas.restore()
            }
        }

        private fun drawHeaderBanner(canvas: Canvas, isContinuation: Boolean): Float {
            val topY = MARGIN_TOP
            val bannerHeight = if (isContinuation) 36f else 58f

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = COLOR_NAVY
            }
            val rect = RectF(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + bannerHeight)
            canvas.drawRoundRect(rect, 4f, 4f, bgPaint)

            // Thin architectural gold baseline under header
            val goldLine = Paint().apply {
                style = Paint.Style.FILL
                color = COLOR_GOLD
            }
            canvas.drawRect(MARGIN_H, topY + bannerHeight - 2.5f, PAGE_WIDTH_PT - MARGIN_H, topY + bannerHeight, goldLine)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = if (isContinuation) 11.5f else 14f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 241, 245, 249)
                textSize = 8.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            val innerW = (CONTENT_WIDTH - 24f).toInt()

            val headerTitle = if (isContinuation) {
                "${report.title} (${context.getString(R.string.print_continued_label)})"
            } else {
                report.title
            }
            val titleLayout = StaticLayout.Builder
                .obtain(headerTitle, 0, headerTitle.length, titlePaint, innerW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(dir)
                .setMaxLines(1)
                .build()

            canvas.save()
            canvas.translate(MARGIN_H + 12f, topY + if (isContinuation) 10f else 12f)
            titleLayout.draw(canvas)
            canvas.restore()

            if (!isContinuation) {
                val subText = report.subtitle ?: context.getString(R.string.app_tagline)
                val subLayout = StaticLayout.Builder
                    .obtain(subText, 0, subText.length, subPaint, innerW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(dir)
                    .setMaxLines(1)
                    .build()
                canvas.save()
                canvas.translate(MARGIN_H + 12f, topY + 34f)
                subLayout.draw(canvas)
                canvas.restore()
            }

            return topY + bannerHeight + 14f
        }

        private fun drawMetadataStrip(
            canvas: Canvas,
            topY: Float,
            metadata: List<Pair<String, String>>
        ): Float {
            val cellWidth = CONTENT_WIDTH / metadata.size.coerceAtLeast(1)
            val height = 34f
            val bgPaint = Paint().apply {
                style = Paint.Style.FILL
                color = COLOR_ZEBRA_TRANSLUCENT
            }
            val borderPaint = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.7f
                color = COLOR_BORDER
            }
            canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + height, bgPaint)
            canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + height, borderPaint)

            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_MUTED
                textSize = 7.4f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_NAVY
                textSize = 9f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR

            metadata.forEachIndexed { idx, (k, v) ->
                val visualIdx = if (isRtl) (metadata.size - 1 - idx) else idx
                val cellX = MARGIN_H + visualIdx * cellWidth
                if (visualIdx > 0) {
                    canvas.drawLine(cellX, topY, cellX, topY + height, borderPaint)
                }
                val w = (cellWidth - 10f).toInt().coerceAtLeast(24)
                val kLayout = StaticLayout.Builder.obtain(k, 0, k.length, labelPaint, w)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(dir)
                    .setMaxLines(1)
                    .build()
                val vLayout = StaticLayout.Builder.obtain(v, 0, v.length, valuePaint, w)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(dir)
                    .setMaxLines(1)
                    .build()
                canvas.save()
                canvas.translate(cellX + 5f, topY + 5f)
                kLayout.draw(canvas)
                canvas.restore()
                canvas.save()
                canvas.translate(cellX + 5f, topY + 17f)
                vLayout.draw(canvas)
                canvas.restore()
            }
            return height
        }

        private fun drawTableSectionTitle(canvas: Canvas, title: String, topY: Float) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_NAVY
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            val layout = StaticLayout.Builder.obtain(title, 0, title.length, paint, CONTENT_WIDTH.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(dir)
                .setMaxLines(1)
                .build()
            canvas.save()
            canvas.translate(MARGIN_H, topY + 2f)
            layout.draw(canvas)
            canvas.restore()
        }

        private fun computeColumnWidths(weights: List<Float>): List<Float> {
            val safeWeights = if (weights.isEmpty()) listOf(1f) else weights
            val sum = safeWeights.sum().takeIf { it > 0f } ?: safeWeights.size.toFloat()
            return safeWeights.map { CONTENT_WIDTH * (it / sum) }
        }

        private fun drawTableHeaderRow(
            canvas: Canvas,
            headers: List<String>,
            colWidths: List<Float>,
            topY: Float,
            rowHeight: Float
        ): Float {
            val fillPaint = Paint().apply {
                style = Paint.Style.FILL
                color = COLOR_NAVY
            }
            val borderPaint = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.6f
                color = COLOR_NAVY
            }
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 8.8f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR

            canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + rowHeight, fillPaint)
            canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + rowHeight, borderPaint)

            val orderedIndices = if (isRtl) headers.indices.reversed() else headers.indices.toList()
            var x = MARGIN_H
            val dividerPaint = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.5f
                color = Color.argb(90, 255, 255, 255)
            }
            orderedIndices.forEachIndexed { pos, colIdx ->
                val cw = colWidths.getOrElse(colIdx) { CONTENT_WIDTH / headers.size }
                if (pos > 0) {
                    canvas.drawLine(x, topY, x, topY + rowHeight, dividerPaint)
                }
                val txt = headers[colIdx]
                val w = (cw - 8f).toInt().coerceAtLeast(16)
                val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, textPaint, w)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setTextDirection(dir)
                    .setMaxLines(2)
                    .build()
                val yOffset = topY + (rowHeight - layout.height) / 2f
                canvas.save()
                canvas.translate(x + 4f, yOffset)
                layout.draw(canvas)
                canvas.restore()
                x += cw
            }
            return topY + rowHeight
        }

        private fun measureTableRowHeight(
            cells: List<String>,
            colWidths: List<Float>,
            fontSize: Float,
            bold: Boolean
        ): Float {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = fontSize
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            var maxH = 18f
            cells.forEachIndexed { idx, txt ->
                val cw = colWidths.getOrElse(idx) { CONTENT_WIDTH / cells.size.coerceAtLeast(1) }
                val w = (cw - 8f).toInt().coerceAtLeast(16)
                val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, paint, w)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(dir)
                    .setLineSpacing(2f, 1.15f)
                    .build()
                if (layout.height > maxH) maxH = layout.height.toFloat()
            }
            return maxH + 10f
        }

        private fun drawTableDataRow(
            canvas: Canvas,
            cells: List<String>,
            colWidths: List<Float>,
            topY: Float,
            rowHeight: Float,
            isEven: Boolean,
            isFooter: Boolean
        ): Float {
            // Translucent fill preserves crisp watermark legibility behind rows!
            if (isFooter || isEven) {
                val bgPaint = Paint().apply {
                    style = Paint.Style.FILL
                    color = if (isFooter) COLOR_FOOTER_ROW_BG else COLOR_ZEBRA_TRANSLUCENT
                }
                canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + rowHeight, bgPaint)
            }

            val borderPaint = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = if (isFooter) 0.9f else 0.55f
                color = if (isFooter) COLOR_NAVY else COLOR_BORDER
            }
            canvas.drawRect(MARGIN_H, topY, PAGE_WIDTH_PT - MARGIN_H, topY + rowHeight, borderPaint)

            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isFooter) COLOR_NAVY else COLOR_INK
                textSize = if (isFooter) 9.2f else 8.8f
                typeface = Typeface.create(Typeface.SANS_SERIF, if (isFooter) Typeface.BOLD else Typeface.NORMAL)
            }
            val dir = if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            val orderedIndices = if (isRtl) colWidths.indices.reversed() else colWidths.indices.toList()

            var x = MARGIN_H
            orderedIndices.forEachIndexed { pos, colIdx ->
                val cw = colWidths[colIdx]
                if (pos > 0) {
                    canvas.drawLine(x, topY, x, topY + rowHeight, borderPaint)
                }
                val txt = cells.getOrElse(colIdx) { "" }
                val w = (cw - 8f).toInt().coerceAtLeast(16)
                val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, textPaint, w)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(dir)
                    .setLineSpacing(2f, 1.15f)
                    .build()
                val yOffset = topY + (rowHeight - layout.height) / 2f
                canvas.save()
                canvas.translate(x + 4f, yOffset)
                layout.draw(canvas)
                canvas.restore()
                x += cw
            }
            return topY + rowHeight
        }

        private fun drawFooter(canvas: Canvas, pageNumber: Int, totalPagesHint: Int?) {
            val lineY = PAGE_HEIGHT_PT - MARGIN_BOTTOM + 6f
            val linePaint = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.6f
                color = COLOR_HAIRLINE
            }
            canvas.drawLine(MARGIN_H, lineY, PAGE_WIDTH_PT - MARGIN_H, lineY, linePaint)

            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_MUTED
                textSize = 7.6f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val stamp = context.getString(R.string.print_footer_stamp, watermarkTitle)
            val pageText = if (totalPagesHint != null) {
                context.getString(R.string.print_page_of, pageNumber, totalPagesHint)
            } else {
                context.getString(R.string.print_page_number, pageNumber)
            }

            if (isRtl) {
                footerPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(stamp, PAGE_WIDTH_PT - MARGIN_H, lineY + 13f, footerPaint)
                footerPaint.textAlign = Paint.Align.LEFT
                canvas.drawText("$timestamp  |  $pageText", MARGIN_H, lineY + 13f, footerPaint)
            } else {
                footerPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(stamp, MARGIN_H, lineY + 13f, footerPaint)
                footerPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("$timestamp  |  $pageText", PAGE_WIDTH_PT - MARGIN_H, lineY + 13f, footerPaint)
            }
        }
    }
}
