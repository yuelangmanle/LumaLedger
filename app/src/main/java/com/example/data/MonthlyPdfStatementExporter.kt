package com.example.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import com.example.domain.CashflowForecastReport
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native Android A4 (595×842pt) PDF Financial & Life-Journal Statement Generator (v6.1.0).
 * Supports Monthly & Yearly scopes, vector KPI cards, category breakdown bars,
 * embedded rounded Shiguang photo gallery cards, and automatic pagination.
 */
object MonthlyPdfStatementExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f

    data class PdfEmbeddedPhoto(
        val bitmap: Bitmap,
        val dateLabel: String,
        val caption: String,
        val amountLabel: String
    )

    data class StatementMetrics(
        val sortedTransactions: List<TransactionEntity>,
        val totalExpense: Double,
        val totalIncome: Double,
        val netBalance: Double,
        val topCategoryCents: List<Map.Entry<String, Long>>,
        val journalCount: Int,
        val estimatedPageCount: Int
    )

    fun computeMetrics(
        transactions: List<TransactionEntity>,
        embeddedPhotoCount: Int = 0
    ): StatementMetrics {
        val sortedTxs = transactions.sortedByDescending { it.timestamp }
        var expCents = 0L
        var incCents = 0L
        val catCents = HashMap<String, Long>()
        var journalCount = 0

        for (tx in sortedTxs) {
            if (tx.hasRichMemory) journalCount++
            when (tx.type) {
                "EXPENSE" -> {
                    val c = MoneyMath.toCents(tx.netExpenseCny)
                    expCents += c
                    val cat = FinanceCatalog.findCategoryForType(tx.categoryId, "EXPENSE")
                    catCents[cat.id] = (catCents[cat.id] ?: 0L) + c
                }
                "INCOME" -> incCents += MoneyMath.toCents(tx.amountCny)
            }
        }

        val topCats = catCents.entries.sortedByDescending { it.value }.take(6)
        val photoRows = if (embeddedPhotoCount <= 0) 0 else ((embeddedPhotoCount.coerceAtMost(6) + 2) / 3)
        val photoRowPenalty = photoRows * 6
        val firstPageRows = (18 - topCats.size - photoRowPenalty).coerceAtLeast(4)
        val extraRows = (sortedTxs.size - firstPageRows).coerceAtLeast(0)
        val estPages = 1 + if (extraRows == 0) 0 else ((extraRows + 29) / 30)

        return StatementMetrics(
            sortedTransactions = sortedTxs,
            totalExpense = MoneyMath.fromCents(expCents),
            totalIncome = MoneyMath.fromCents(incCents),
            netBalance = MoneyMath.fromCents(incCents - expCents),
            topCategoryCents = topCats,
            journalCount = journalCount,
            estimatedPageCount = estPages
        )
    }

    fun writeMonthlyStatementPdf(
        ledgerName: String,
        periodTitle: String,
        shortRange: String,
        transactions: List<TransactionEntity>,
        accountsById: Map<Long, AccountEntity>,
        streakDays: Int,
        forecast: CashflowForecastReport? = null,
        output: OutputStream,
        photoEntries: List<PdfEmbeddedPhoto> = emptyList(),
        isFullYear: Boolean = false
    ): Int {
        val pdf = PdfDocument()
        try {
            val usablePhotos = photoEntries.filter { !it.bitmap.isRecycled && it.bitmap.width > 0 && it.bitmap.height > 0 }.take(6)
            val metrics = computeMetrics(transactions, usablePhotos.size)
            val sortedTxs = metrics.sortedTransactions
            val totalExp = metrics.totalExpense
            val totalInc = metrics.totalIncome
            val netBal = metrics.netBalance
            val topCats = metrics.topCategoryCents
            val journalCount = metrics.journalCount

            val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
            val genDateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val generatedAt = genDateFmt.format(Date())

            var pageNum = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            var canvas = page.canvas

            // --- Page 1: Editorial Obsidian Header Banner ---
            val bannerRect = RectF(0f, 0f, PAGE_WIDTH.toFloat(), 118f)
            canvas.drawRect(bannerRect, Paint().apply { color = 0xFF151821.toInt() })
            // Subtle warm gold accent strip along bottom edge of banner
            canvas.drawRect(
                RectF(0f, 115f, PAGE_WIDTH.toFloat(), 118f),
                Paint().apply { color = 0xFFD4B98C.toInt() }
            )

            val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFD4B98C.toInt()
                textSize = 10f
                letterSpacing = 0.12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val titleWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFF6F5F1.toInt()
                textSize = 20.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xB8FFFFFF.toInt()
                textSize = 10f
            }

            val bannerEyebrow = if (isFullYear) {
                "WW.FOLIO · 文文拾光年度财务与生活账单"
            } else {
                "WW.FOLIO · 文文拾光周期财务与生活账单"
            }
            canvas.drawText(bannerEyebrow, MARGIN_X, 34f, goldPaint)
            canvas.drawText("$ledgerName · $periodTitle", MARGIN_X, 66f, titleWhitePaint)
            canvas.drawText(
                "统计周期：$shortRange   |   连续记录：$streakDays 天   |   导出时间：$generatedAt",
                MARGIN_X,
                92f,
                subWhitePaint
            )

            var y = 138f

            // --- KPI 4-Card Row ---
            val gap = 10f
            val cardW = (CONTENT_WIDTH - gap * 3f) / 4f
            val cardH = 62f
            val kpis = listOf(
                Triple("本期净支出", formatYen(totalExp), 0xFF1E222D.toInt()),
                Triple("本期总收入", formatYen(totalInc), 0xFF2E7D5B.toInt()),
                Triple("本期结余", formatYen(netBal), if (netBal >= 0) 0xFF8C6B3C.toInt() else 0xFFC85353.toInt()),
                Triple("流水 / 拾光", "${sortedTxs.size} 笔 / $journalCount 篇", 0xFF3E5C8A.toInt())
            )
            kpis.forEachIndexed { idx, (label, value, valColor) ->
                val left = MARGIN_X + idx * (cardW + gap)
                val rect = RectF(left, y, left + cardW, y + cardH)
                canvas.drawRoundRect(rect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7F4EE.toInt() })
                canvas.drawRoundRect(rect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f
                    color = 0xFFE2D9C8.toInt()
                })
                canvas.drawText(label, left + 10f, y + 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF6B655B.toInt()
                    textSize = 9.5f
                })
                canvas.drawText(value, left + 10f, y + 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = valColor
                    textSize = 13f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                })
            }
            y += cardH + 16f

            // Optional forecast strip
            if (forecast != null) {
                val fRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 34f)
                canvas.drawRoundRect(fRect, 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2EFE9.toInt() })
                canvas.drawText(
                    "节奏洞察（${forecast.trafficLight.badgeLabel}）：${forecast.headline}",
                    fRect.left + 12f,
                    fRect.top + 21f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFF2B2A27.toInt()
                        textSize = 9.8f
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                )
                y += 46f
            }

            // --- Category Breakdown Bars ---
            if (topCats.isNotEmpty()) {
                canvas.drawText("支出分类结构", MARGIN_X, y, sectionTitlePaint())
                y += 14f
                val safeTotal = totalExp.coerceAtLeast(0.01)
                val barMaxW = CONTENT_WIDTH - 190f
                topCats.forEach { (catId, cents) ->
                    val cat = FinanceCatalog.findCategoryForType(catId, "EXPENSE")
                    val amt = MoneyMath.fromCents(cents)
                    val pct = ((amt / safeTotal) * 100.0).toFloat()
                    canvas.drawText(cat.name, MARGIN_X, y + 11f, bodyTextPaint(bold = true))
                    val trackLeft = MARGIN_X + 74f
                    val trackRect = RectF(trackLeft, y + 3f, trackLeft + barMaxW, y + 11f)
                    canvas.drawRoundRect(trackRect, 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFECE8DF.toInt() })
                    val fillW = (barMaxW * (pct / 100f).coerceIn(0.02f, 1f))
                    canvas.drawRoundRect(
                        RectF(trackLeft, y + 3f, trackLeft + fillW, y + 11f),
                        4f,
                        4f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9A7B4F.toInt() }
                    )
                    val rightText = "${formatYen(amt)} (${String.format(Locale.US, "%.1f%%", pct)})"
                    canvas.drawText(
                        rightText,
                        PAGE_WIDTH - MARGIN_X,
                        y + 11f,
                        bodyTextPaint(bold = false).apply { textAlign = Paint.Align.RIGHT }
                    )
                    y += 20f
                }
                y += 10f
            }

            val bottomLimit = PAGE_HEIGHT - 44f

            // --- Embedded Shiguang Photo Gallery Grid (up to 6 real photos) ---
            if (usablePhotos.isNotEmpty()) {
                val photoGap = 10f
                val photoCols = 3
                val cellW = (CONTENT_WIDTH - photoGap * (photoCols - 1)) / photoCols
                val photoImgH = 92f
                val cardTotalH = photoImgH + 34f
                val rowsNeeded = (usablePhotos.size + photoCols - 1) / photoCols
                val blockHeight = 20f + rowsNeeded * (cardTotalH + 10f)

                if (y + blockHeight > bottomLimit) {
                    drawFooter(canvas, pageNum)
                    pdf.finishPage(page)
                    pageNum++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                    canvas = page.canvas
                    y = 42f
                }

                canvas.drawText("拾光影像精选（${usablePhotos.size} 张）", MARGIN_X, y, sectionTitlePaint())
                y += 14f

                usablePhotos.chunked(photoCols).forEach { rowPhotos ->
                    rowPhotos.forEachIndexed { colIdx, item ->
                        val left = MARGIN_X + colIdx * (cellW + photoGap)
                        val cardRect = RectF(left, y, left + cellW, y + cardTotalH)
                        // Card frame background
                        canvas.drawRoundRect(
                            cardRect,
                            8f,
                            8f,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7F4EE.toInt() }
                        )
                        val imgRect = RectF(left + 4f, y + 4f, left + cellW - 4f, y + 4f + photoImgH)
                        val clipPath = Path().apply {
                            addRoundRect(imgRect, 6f, 6f, Path.Direction.CW)
                        }
                        canvas.save()
                        canvas.clipPath(clipPath)
                        drawPhotoCenterCrop(canvas, item.bitmap, imgRect)
                        canvas.restore()

                        // Subtle border around entire photo card
                        canvas.drawRoundRect(
                            cardRect,
                            8f,
                            8f,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                strokeWidth = 0.75f
                                color = 0xFFE2D9C8.toInt()
                            }
                        )

                        // Caption & meta line under photo
                        val metaY = imgRect.bottom + 12f
                        canvas.drawText(
                            item.dateLabel.take(10),
                            left + 7f,
                            metaY,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0xFF7B7468.toInt()
                                textSize = 7.8f
                            }
                        )
                        canvas.drawText(
                            item.amountLabel.take(12),
                            left + cellW - 7f,
                            metaY,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0xFF8C6B3C.toInt()
                                textSize = 8f
                                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                                textAlign = Paint.Align.RIGHT
                            }
                        )
                        canvas.drawText(
                            item.caption.take(15),
                            left + 7f,
                            metaY + 12f,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0xFF262830.toInt()
                                textSize = 8.4f
                            }
                        )
                    }
                    y += cardTotalH + 10f
                }
                y += 8f
            }

            // --- Transaction Ledger Table ---
            if (y + 56f > bottomLimit) {
                drawFooter(canvas, pageNum)
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = 42f
            }
            canvas.drawText("收支明细清单（共 ${sortedTxs.size} 笔）", MARGIN_X, y, sectionTitlePaint())
            y += 12f
            y = drawTableHeader(canvas, y)

            val rowHeight = 22f
            sortedTxs.forEachIndexed { idx, tx ->
                if (y + rowHeight > bottomLimit) {
                    drawFooter(canvas, pageNum)
                    pdf.finishPage(page)
                    pageNum++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                    canvas = page.canvas
                    y = 42f
                    y = drawTableHeader(canvas, y)
                }

                if (idx % 2 == 1) {
                    canvas.drawRect(
                        RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowHeight),
                        Paint().apply { color = 0xFFFAF8F4.toInt() }
                    )
                }

                val catName = FinanceCatalog.findCategoryForType(tx.categoryId, tx.type).name
                val accName = if (tx.accountId <= 0L) "不记账户" else (accountsById[tx.accountId]?.name ?: "其他")
                val noteSummary = buildString {
                    append(tx.note.ifBlank { catName })
                    if (tx.journalBody.isNotBlank()) {
                        append(" · ")
                        append(tx.journalBody.trim().replace("\n", " "))
                    }
                }.take(24)

                val sign = when (tx.type) {
                    "INCOME" -> "+"
                    "EXPENSE" -> "-"
                    else -> ""
                }
                val displayAmt = if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny
                val amtStr = "$sign${formatYen(displayAmt)}"
                val amtColor = when (tx.type) {
                    "INCOME" -> 0xFF2E7D5B.toInt()
                    "EXPENSE" -> 0xFF1F232C.toInt()
                    else -> 0xFF6B655B.toInt()
                }

                val baseY = y + 15f
                canvas.drawText(dateFmt.format(Date(tx.timestamp)), MARGIN_X + 4f, baseY, cellPaint(0xFF5A5650.toInt()))
                canvas.drawText(catName.take(6), MARGIN_X + 86f, baseY, cellPaint(0xFF1F232C.toInt()))
                canvas.drawText(noteSummary, MARGIN_X + 150f, baseY, cellPaint(0xFF3A3834.toInt()))
                canvas.drawText(accName.take(8), MARGIN_X + 365f, baseY, cellPaint(0xFF6B655B.toInt()))
                canvas.drawText(
                    amtStr,
                    PAGE_WIDTH - MARGIN_X - 4f,
                    baseY,
                    cellPaint(amtColor, bold = true).apply { textAlign = Paint.Align.RIGHT }
                )

                y += rowHeight
            }

            drawFooter(canvas, pageNum)
            pdf.finishPage(page)
            pdf.writeTo(output)
            output.flush()
            return pageNum
        } finally {
            pdf.close()
        }
    }

    private fun drawPhotoCenterCrop(canvas: Canvas, src: Bitmap, dest: RectF) {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return
        val needsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            src.config == Bitmap.Config.HARDWARE
        val drawableBmp = if (needsCopy) {
            runCatching { src.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
        } else {
            src
        }
        try {
            val srcRatio = drawableBmp.width.toFloat() / drawableBmp.height.coerceAtLeast(1)
            val dstRatio = dest.width() / dest.height().coerceAtLeast(1f)
            val srcRect = if (srcRatio > dstRatio) {
                val cropW = (drawableBmp.height * dstRatio).toInt().coerceIn(1, drawableBmp.width)
                val left = (drawableBmp.width - cropW) / 2
                Rect(left, 0, left + cropW, drawableBmp.height)
            } else {
                val cropH = (drawableBmp.width / dstRatio).toInt().coerceIn(1, drawableBmp.height)
                val top = (drawableBmp.height - cropH) / 2
                Rect(0, top, drawableBmp.width, top + cropH)
            }
            canvas.drawBitmap(drawableBmp, srcRect, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } finally {
            if (needsCopy && drawableBmp !== src) {
                drawableBmp.recycle()
            }
        }
    }

    private fun drawTableHeader(canvas: Canvas, y: Float): Float {
        val headerRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f)
        canvas.drawRect(headerRect, Paint().apply { color = 0xFF202430.toInt() })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF6F5F1.toInt()
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val baseY = y + 14.5f
        canvas.drawText("日期时间", MARGIN_X + 4f, baseY, p)
        canvas.drawText("分类", MARGIN_X + 86f, baseY, p)
        canvas.drawText("摘要与随笔", MARGIN_X + 150f, baseY, p)
        canvas.drawText("账户", MARGIN_X + 365f, baseY, p)
        canvas.drawText("金额", PAGE_WIDTH - MARGIN_X - 4f, baseY, Paint(p).apply { textAlign = Paint.Align.RIGHT })
        return y + 24f
    }

    private fun drawFooter(canvas: Canvas, pageNum: Int) {
        val linePaint = Paint().apply {
            color = 0xFFE4DDD0.toInt()
            strokeWidth = 0.7f
        }
        canvas.drawLine(MARGIN_X, PAGE_HEIGHT - 32f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 32f, linePaint)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8C867C.toInt()
            textSize = 8.5f
        }
        canvas.drawText("文文拾光 ww.folio · 端到端本地生成，保护个人财务隐私", MARGIN_X, PAGE_HEIGHT - 18f, p)
        canvas.drawText("第 $pageNum 页", PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 18f, Paint(p).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun sectionTitlePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1D1F27.toInt()
        textSize = 12.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private fun bodyTextPaint(bold: Boolean): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2B2D35.toInt()
        textSize = 9.8f
        typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun cellPaint(colorInt: Int, bold: Boolean = false): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        textSize = 9.2f
        typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun formatYen(amount: Double): String =
        String.format(Locale.US, "¥%,.2f", amount)
}
