package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.Immutable
import com.example.data.CategoryInfo
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.media.MediaKind
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Curated life-memory mood stamps for the "拾光手账" experience.
 * Automatically matched from explicit mood markers, journal starter prefixes, or transaction tags
 * so both new and historical entries work seamlessly without destructive migrations.
 */
@Immutable
enum class MemoryMoodPreset(
    val id: String,
    val label: String,
    val emoji: String,
    val markerToken: String,
    val keywords: List<String>,
    val accentHex: Long
) {
    HAPPY("happy", "开心满足", "✨", "✨ 今日满足：", listOf("满足", "开心", "快乐", "超值", "好心情", "爽"), 0xFFD4B98C),
    DELICIOUS("delicious", "美食打卡", "🍜", "🍜 味道记录：", listOf("味道", "好吃", "美味", "探店", "火锅", "咖啡", "奶茶", "烧烤", "拉面"), 0xFFE29578),
    LUCKY("lucky", "生活小确幸", "🌤️", "🌤️ 生活小确幸：", listOf("小确幸", "治愈", "放松", "散步", "阳光", "温柔", "舒服"), 0xFF66BB9A),
    MEMORABLE("memorable", "值得纪念", "🎞️", "🎞️ 纪念时刻：", listOf("纪念", "生日", "旅行", "周年", "礼物", "聚会", "难忘"), 0xFF7B9FE0),
    RANT("rant", "微吐槽", "💬", "💬 吐槽一下：", listOf("吐槽", "一般", "贵", "排队", "无语", "踩雷", "避雷", "坑"), 0xFFE07A7A),
    TIRED("tired", "辛苦自己", "🌙", "🌙 劳累慰藉：", listOf("加班", "累", "疲惫", "熬夜", "犒劳", "辛苦"), 0xFFA68FD4);

    companion object {
        fun detect(journalBody: String, note: String, tags: List<String>): MemoryMoodPreset? {
            val combined = "$journalBody $note ${tags.joinToString(" ")}".trim()
            if (combined.isBlank()) return null
            // 1. Exact emoji / marker prefix match first
            entries.firstOrNull { preset ->
                journalBody.contains(preset.markerToken) ||
                    journalBody.contains(preset.emoji) ||
                    tags.any { it.equals(preset.label, ignoreCase = true) || it.equals(preset.id, ignoreCase = true) }
            }?.let { return it }
            // 2. Keyword semantic match
            return entries.firstOrNull { preset ->
                preset.keywords.any { kw -> combined.contains(kw, ignoreCase = true) }
            }
        }

        fun applyMoodPrefix(currentJournal: String, mood: MemoryMoodPreset): String {
            var cleaned = currentJournal.trimStart()
            entries.forEach { preset ->
                if (cleaned.startsWith(preset.markerToken)) {
                    cleaned = cleaned.removePrefix(preset.markerToken).trimStart()
                }
            }
            return if (cleaned.isBlank()) mood.markerToken else "${mood.markerToken}$cleaned"
        }
    }
}

@Immutable
data class MemoryTimelineEntry(
    val transaction: TransactionEntity,
    val category: CategoryInfo,
    val attachments: List<TransactionMediaAttachment>,
    val mood: MemoryMoodPreset?,
    val dateLabel: String,
    val timeLabel: String,
    val monthKey: String
) {
    val visualAttachments: List<TransactionMediaAttachment>
        get() = attachments.filter { it.isVisualMedia }

    val audioAttachments: List<TransactionMediaAttachment>
        get() = attachments.filter { it.isAudio }
}

@Immutable
data class MemoryFilterCriteria(
    val query: String = "",
    val mood: MemoryMoodPreset? = null,
    val mediaKind: MediaKind? = null,
    val tag: String? = null
) {
    val isActive: Boolean
        get() = query.isNotBlank() || mood != null || mediaKind != null || !tag.isNullOrBlank()
}

@Immutable
data class MonthlyPosterCategoryItem(
    val name: String,
    val amount: Double,
    val sharePct: Float,
    val colorHex: Long
)

@Immutable
data class MonthlyMemoryPosterData(
    val ledgerName: String,
    val periodTitle: String,
    val shortRange: String,
    val netExpense: Double,
    val totalIncome: Double,
    val netSavings: Double,
    val txCount: Int,
    val streakDays: Int,
    val memoryEntryCount: Int,
    val photoCount: Int,
    val motionPhotoCount: Int,
    val videoCount: Int,
    val audioCount: Int,
    val topMood: MemoryMoodPreset?,
    val highlightQuote: String,
    val topCategories: List<MonthlyPosterCategoryItem>,
    val coverAttachments: List<TransactionMediaAttachment>
)

@Immutable
enum class MemoryPosterTheme(val label: String) {
    OBSIDIAN_GOLD("曜石黑金"),
    WARM_PARCHMENT("暖笺晨光")
}

object MemoryTimelineEngine {

    fun buildTimelineEntries(transactions: List<TransactionEntity>): List<MemoryTimelineEntry> {
        val dateFmt = SimpleDateFormat("M月d日 E", Locale.CHINA)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        val monthFmt = SimpleDateFormat("yyyy-MM", Locale.US)

        return transactions
            .asSequence()
            .filter { it.hasRichMemory }
            .sortedByDescending { it.timestamp }
            .map { tx ->
                val attachments = tx.parsedMediaAttachments
                val cat = FinanceCatalog.findCategoryForType(tx.categoryId, tx.type)
                val mood = MemoryMoodPreset.detect(tx.journalBody, tx.note, tx.parsedTags)
                val d = Date(tx.timestamp)
                MemoryTimelineEntry(
                    transaction = tx,
                    category = cat,
                    attachments = attachments,
                    mood = mood,
                    dateLabel = dateFmt.format(d),
                    timeLabel = timeFmt.format(d),
                    monthKey = monthFmt.format(d)
                )
            }
            .toList()
    }

    fun filterEntries(
        entries: List<MemoryTimelineEntry>,
        criteria: MemoryFilterCriteria
    ): List<MemoryTimelineEntry> {
        if (!criteria.isActive) return entries
        val q = criteria.query.trim()
        val hasQ = q.isNotEmpty()
        val targetTag = criteria.tag?.trim().orEmpty()

        return entries.filter { entry ->
            if (criteria.mood != null && entry.mood != criteria.mood) return@filter false
            if (criteria.mediaKind != null && entry.attachments.none { it.kind == criteria.mediaKind }) return@filter false
            if (targetTag.isNotEmpty() && entry.transaction.parsedTags.none { it.equals(targetTag, ignoreCase = true) }) {
                return@filter false
            }
            if (hasQ) {
                val tx = entry.transaction
                val matched = tx.journalBody.contains(q, ignoreCase = true) ||
                    tx.note.contains(q, ignoreCase = true) ||
                    entry.category.name.contains(q, ignoreCase = true) ||
                    tx.parsedTags.any { it.contains(q, ignoreCase = true) } ||
                    (entry.mood?.label?.contains(q, ignoreCase = true) == true)
                if (!matched) return@filter false
            }
            true
        }
    }

    fun computeMonthlyPoster(
        ledgerName: String,
        cycle: BillingCycleRange,
        periodTxs: List<TransactionEntity>,
        streakDays: Int
    ): MonthlyMemoryPosterData {
        var expCents = 0L
        var incCents = 0L
        val catCents = HashMap<String, Long>()
        val memoryEntries = buildTimelineEntries(periodTxs)

        for (tx in periodTxs) {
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

        val netExp = MoneyMath.fromCents(expCents)
        val totalInc = MoneyMath.fromCents(incCents)
        val totalExpSafe = netExp.coerceAtLeast(0.01)

        val topCats = catCents.entries
            .sortedByDescending { it.value }
            .take(4)
            .map { (catId, cents) ->
                val cat = FinanceCatalog.findCategoryForType(catId, "EXPENSE")
                val amt = MoneyMath.fromCents(cents)
                val argb = ((cat.color.alpha * 255).toInt().coerceIn(0, 255).toLong() shl 24) or
                    ((cat.color.red * 255).toInt().coerceIn(0, 255).toLong() shl 16) or
                    ((cat.color.green * 255).toInt().coerceIn(0, 255).toLong() shl 8) or
                    (cat.color.blue * 255).toInt().coerceIn(0, 255).toLong()
                MonthlyPosterCategoryItem(
                    name = cat.name,
                    amount = amt,
                    sharePct = ((amt / totalExpSafe) * 100.0).toFloat(),
                    colorHex = argb
                )
            }

        var photoCount = 0
        var motionCount = 0
        var videoCount = 0
        var audioCount = 0
        val covers = ArrayList<TransactionMediaAttachment>(4)
        val moodFreq = HashMap<MemoryMoodPreset, Int>()

        for (entry in memoryEntries) {
            entry.mood?.let { moodFreq[it] = (moodFreq[it] ?: 0) + 1 }
            for (att in entry.attachments) {
                when (att.kind) {
                    MediaKind.PHOTO -> photoCount++
                    MediaKind.MOTION_PHOTO -> motionCount++
                    MediaKind.VIDEO -> videoCount++
                    MediaKind.AUDIO -> audioCount++
                }
                if (att.isVisualMedia && covers.size < 4) {
                    covers.add(att)
                }
            }
        }

        val topMood = moodFreq.maxByOrNull { it.value }?.key
        val highlightQuote = memoryEntries
            .map { it.transaction.journalBody.trim().replace("\n", " ") }
            .firstOrNull { it.length >= 6 }
            ?.take(72)
            ?: if (periodTxs.isNotEmpty()) {
                "这一周期共认真记录了 ${periodTxs.size} 笔生活轨迹，每一笔都算数。"
            } else {
                "记录花出去的每一笔，也留住生活里闪闪发光的瞬间。"
            }

        return MonthlyMemoryPosterData(
            ledgerName = ledgerName.ifBlank { "日常账本" },
            periodTitle = cycle.displayTitle,
            shortRange = cycle.shortRangeLabel,
            netExpense = netExp,
            totalIncome = totalInc,
            netSavings = MoneyMath.fromCents(incCents - expCents),
            txCount = periodTxs.size,
            streakDays = streakDays,
            memoryEntryCount = memoryEntries.size,
            photoCount = photoCount,
            motionPhotoCount = motionCount,
            videoCount = videoCount,
            audioCount = audioCount,
            topMood = topMood,
            highlightQuote = highlightQuote,
            topCategories = topCats,
            coverAttachments = covers
        )
    }
}

/**
 * Renders a crisp 1080x1680 high-resolution editorial commemorative poster bitmap
 * combining financial metrics, top categories, mood stamp, life quote, and vault photos.
 */
object MemoryPosterRenderer {

    fun renderPosterBitmap(
        context: Context,
        data: MonthlyMemoryPosterData,
        theme: MemoryPosterTheme,
        mediaVaultManager: MediaVaultManager?,
        privacyMask: Boolean = false
    ): Bitmap {
        val w = 1080
        val h = 1680
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val isDark = theme == MemoryPosterTheme.OBSIDIAN_GOLD

        // 1. Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                if (isDark) intArrayOf(0xFF0E1015.toInt(), 0xFF181B24.toInt(), 0xFF111319.toInt())
                else intArrayOf(0xFFFAF6EF.toInt(), 0xFFF3ECE0.toInt(), 0xFFEFE6D7.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle champagne aura glow at top right
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0x22D4B98C else 0x26C49A6C
        }
        canvas.drawCircle(w * 0.86f, h * 0.10f, 260f, glowPaint)

        val textPrimary = if (isDark) 0xFFF6F5F1.toInt() else 0xFF1D1B18.toInt()
        val textSecondary = if (isDark) 0xFFA4AAB8.toInt() else 0xFF6B655B.toInt()
        val accentGold = if (isDark) 0xFFD4B98C.toInt() else 0xFF9A7542.toInt()
        val cardFill = if (isDark) 0x20FFFFFF else 0xC8FFFFFF.toInt()
        val cardStroke = if (isDark) 0x33FFFFFF else 0x289A7542

        val pad = 72f
        var cursorY = 112f

        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentGold
            textSize = 28f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("WW.FOLIO · 拾光纪念月报", pad, cursorY, eyebrowPaint)
        cursorY += 72f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 64f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(data.periodTitle, pad, cursorY, titlePaint)
        cursorY += 44f

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textSecondary
            textSize = 28f
        }
        canvas.drawText("${data.ledgerName}  ·  ${data.shortRange}  ·  连记 ${data.streakDays} 天", pad, cursorY, subPaint)
        cursorY += 54f

        // 2. Cover Photo Strip (up to 3 software-backed photos from vault if available)
        val loadedThumbs = if (mediaVaultManager != null) {
            data.coverAttachments.take(3).mapNotNull { att ->
                runCatching { mediaVaultManager.loadSoftwareThumbnailSync(att, maxDimensionPx = 560) }.getOrNull()
            }
        } else emptyList()

        if (loadedThumbs.isNotEmpty()) {
            val stripH = 310f
            val gap = 18f
            val count = loadedThumbs.size
            val totalW = w - pad * 2f
            val cellW = (totalW - gap * (count - 1)) / count
            loadedThumbs.forEachIndexed { idx, thumb ->
                val left = pad + idx * (cellW + gap)
                val destRect = RectF(left, cursorY, left + cellW, cursorY + stripH)
                val clipPath = android.graphics.Path().apply {
                    addRoundRect(destRect, 28f, 28f, android.graphics.Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(clipPath)
                drawCenterCrop(canvas, thumb, destRect)
                canvas.restore()

                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = cardStroke
                }
                canvas.drawRoundRect(destRect, 28f, 28f, strokePaint)
            }
            cursorY += stripH + 42f
        }

        // 3. Primary KPI Glass Card
        val kpiCardRect = RectF(pad, cursorY, w - pad, cursorY + 250f)
        drawGlassCard(canvas, kpiCardRect, cardFill, cardStroke)

        val fmtMoney: (Double) -> String = { v ->
            if (privacyMask) "¥****" else String.format(Locale.US, "¥%,.2f", v)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textSecondary
            textSize = 26f
        }
        val bigNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 52f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val medNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentGold
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawText("本周期净支出", kpiCardRect.left + 38f, kpiCardRect.top + 60f, labelPaint)
        canvas.drawText(fmtMoney(data.netExpense), kpiCardRect.left + 38f, kpiCardRect.top + 128f, bigNumPaint)

        val col2X = kpiCardRect.left + 38f
        val col3X = kpiCardRect.left + 340f
        val col4X = kpiCardRect.left + 640f
        canvas.drawText("总收入", col2X, kpiCardRect.top + 184f, labelPaint)
        canvas.drawText(fmtMoney(data.totalIncome), col2X, kpiCardRect.top + 226f, medNumPaint.apply { color = 0xFF4BA87D.toInt() })

        canvas.drawText("周期结余", col3X, kpiCardRect.top + 184f, labelPaint)
        canvas.drawText(
            fmtMoney(data.netSavings),
            col3X,
            kpiCardRect.top + 226f,
            medNumPaint.apply { color = if (data.netSavings >= 0) accentGold else 0xFFE07A7A.toInt() }
        )

        canvas.drawText("记账 / 拾光", col4X, kpiCardRect.top + 184f, labelPaint)
        canvas.drawText(
            "${data.txCount} 笔 · ${data.memoryEntryCount} 篇",
            col4X,
            kpiCardRect.top + 226f,
            medNumPaint.apply { color = textPrimary }
        )
        cursorY = kpiCardRect.bottom + 36f

        // 4. Category Breakdown Bars Card
        if (data.topCategories.isNotEmpty()) {
            val catH = 88f + data.topCategories.size * 76f
            val catRect = RectF(pad, cursorY, w - pad, cursorY + catH)
            drawGlassCard(canvas, catRect, cardFill, cardStroke)
            canvas.drawText("消费主力分类", catRect.left + 38f, catRect.top + 56f, eyebrowPaint.apply { textSize = 26f })
            var rowY = catRect.top + 110f
            val maxBarW = catRect.width() - 76f
            data.topCategories.forEach { cat ->
                val rowText = "${cat.name}  ${String.format(Locale.US, "%.1f%%", cat.sharePct)}"
                canvas.drawText(rowText, catRect.left + 38f, rowY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = textPrimary
                    textSize = 28f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                })
                val amtStr = fmtMoney(cat.amount)
                val amtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = textSecondary
                    textSize = 28f
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(amtStr, catRect.right - 38f, rowY, amtPaint)
                val trackRect = RectF(catRect.left + 38f, rowY + 14f, catRect.right - 38f, rowY + 28f)
                canvas.drawRoundRect(trackRect, 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDark) 0x22FFFFFF else 0x1A000000
                })
                val fillW = (maxBarW * (cat.sharePct / 100f).coerceIn(0.04f, 1f))
                val fillRect = RectF(trackRect.left, trackRect.top, trackRect.left + fillW, trackRect.bottom)
                canvas.drawRoundRect(fillRect, 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cat.colorHex.toInt()
                })
                rowY += 76f
            }
            cursorY = catRect.bottom + 36f
        }

        // 5. Life Memory Quote & Mood Stamp Card (clamped safely above footer)
        val quoteTop = cursorY.coerceAtMost(h - 332f)
        val quoteBottom = (quoteTop + 224f).coerceAtMost(h - 108f)
        val quoteRect = RectF(pad, quoteTop, w - pad, quoteBottom)
        drawGlassCard(canvas, quoteRect, cardFill, cardStroke)
        val moodTitle = data.topMood?.let { "本月主打情绪 · ${it.emoji} ${it.label}" } ?: "拾光随笔印记"
        canvas.drawText(moodTitle, quoteRect.left + 38f, quoteRect.top + 52f, eyebrowPaint.apply { textSize = 25f })

        val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 31f
        }
        drawWrappedText(
            canvas = canvas,
            text = "“${data.highlightQuote}”",
            x = quoteRect.left + 38f,
            startY = quoteRect.top + 106f,
            maxWidth = quoteRect.width() - 76f,
            lineHeight = 44f,
            maxLines = 2,
            paint = quotePaint
        )

        val mediaFoot = "留存 ${data.photoCount + data.motionPhotoCount} 张影像 · ${data.videoCount} 段视频 · ${data.audioCount} 条语音"
        canvas.drawText(mediaFoot, quoteRect.left + 38f, quoteRect.bottom - 26f, labelPaint.apply { textSize = 24f })

        // Footer watermark
        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textSecondary
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("文文拾光 ww.folio · 本地优先 · 留住财务与生活的温柔秩序", w / 2f, h - 54f, footPaint)

        return bmp
    }

    fun writePngToStream(bitmap: Bitmap, out: OutputStream): Boolean =
        bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)

    private fun drawGlassCard(canvas: Canvas, rect: RectF, fillColor: Int, strokeColor: Int) {
        canvas.drawRoundRect(rect, 34f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        })
        canvas.drawRoundRect(rect, 34f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = strokeColor
        })
    }

    private fun drawCenterCrop(canvas: Canvas, src: Bitmap, dest: RectF) {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return
        val needsCopy = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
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

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        lineHeight: Float,
        maxLines: Int,
        paint: Paint
    ) {
        var remaining = text
        var y = startY
        var lineIdx = 0
        while (remaining.isNotEmpty() && lineIdx < maxLines) {
            val count = paint.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
            val isLast = lineIdx == maxLines - 1 && count < remaining.length
            val line = if (isLast) remaining.take((count - 1).coerceAtLeast(1)) + "…" else remaining.take(count)
            canvas.drawText(line, x, y, paint)
            remaining = remaining.drop(count)
            y += lineHeight
            lineIdx++
        }
    }
}
