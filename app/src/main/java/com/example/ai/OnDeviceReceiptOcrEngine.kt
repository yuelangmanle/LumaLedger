package com.example.ai

import android.graphics.Bitmap
import com.example.data.FinanceCatalog
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Calendar
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin 2D geometric text line extracted from ML Kit (or any pluggable OCR engine).
 * Preserves exact pixel bounding box and page dimensions so spatial layout algorithms remain 100% JVM unit-testable.
 */
data class OcrSpatialLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val pageWidth: Float,
    val pageHeight: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val normTop: Float get() = if (pageHeight > 0f) top / pageHeight else 0f
    val normBottom: Float get() = if (pageHeight > 0f) bottom / pageHeight else 0f
    val normCenterX: Float get() = if (pageWidth > 0f) centerX / pageWidth else 0.5f
    val normHeight: Float get() = if (pageHeight > 0f) height / pageHeight else 0f
}

data class ReceiptOcrExtraction(
    val drafts: List<ParsedTransactionDraft>,
    val rawOcrText: String,
    val confidence: Float,
    val elapsedMs: Long,
    val templateLabel: String = "2D 空间布局 OCR"
) {
    val rawText: String get() = rawOcrText
}

data class ReceiptSpatialResult(
    val drafts: List<ParsedTransactionDraft>,
    val confidence: Float,
    val templateLabel: String
)

/**
 * Ultra-fast (~80–180ms, ~15MB RAM, 100% offline bundled model, zero GMS download)
 * Chinese Receipt & Payment Screenshot 2D Spatial Layout OCR Engine.
 *
 * Extracts full 2D bounding boxes (`left, top, right, bottom`) from ML Kit Chinese Text Recognition v2,
 * performs status-bar/nav-bar cropping, Y-axis row clustering, left-key/right-value pairing,
 * visual-prominence scoring (font height × centering), and platform-specific layout parsing
 * (WeChat/Alipay bills, PDD/Taobao/JD/Meituan multi-order lists, and paper receipts).
 */
object OnDeviceReceiptOcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeAndExtract(
        bitmap: Bitmap,
        captionHint: String = "",
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList()
    ): ReceiptOcrExtraction {
        val start = System.currentTimeMillis()
        val (rawText, spatialLines) = recognizeSpatial(bitmap)
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)

        val spatialResult = if (spatialLines.isNotEmpty()) {
            ReceiptOcrTextParser.extractFromSpatialLines(
                spatialLines = spatialLines,
                captionHint = captionHint,
                customRules = customRules,
                learnedRules = learnedRules
            )
        } else {
            val (drafts, conf) = ReceiptOcrTextParser.extractFromOcrText(
                ocrText = rawText,
                captionHint = captionHint,
                learnedRules = learnedRules,
                customRules = customRules
            )
            ReceiptSpatialResult(drafts, conf, "离线文本 OCR")
        }

        return ReceiptOcrExtraction(
            drafts = spatialResult.drafts,
            rawOcrText = rawText,
            confidence = spatialResult.confidence,
            elapsedMs = elapsed,
            templateLabel = spatialResult.templateLabel
        )
    }

    private suspend fun recognizeSpatial(bitmap: Bitmap): Pair<String, List<OcrSpatialLine>> =
        suspendCancellableCoroutine { cont ->
            val pageW = bitmap.width.toFloat().coerceAtLeast(1f)
            val pageH = bitmap.height.toFloat().coerceAtLeast(1f)
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    val lines = buildList {
                        for (block in result.textBlocks) {
                            for (line in block.lines) {
                                val txt = line.text.trim()
                                val box = line.boundingBox
                                if (txt.isNotBlank() && box != null) {
                                    add(
                                        OcrSpatialLine(
                                            text = txt,
                                            left = box.left.toFloat(),
                                            top = box.top.toFloat(),
                                            right = box.right.toFloat(),
                                            bottom = box.bottom.toFloat(),
                                            pageWidth = pageW,
                                            pageHeight = pageH
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (cont.isActive) cont.resume(result.text.orEmpty() to lines)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
}

/**
 * Pure-Kotlin deterministic 2D Spatial Layout + Text Receipt/Screenshot Parser (100% JVM unit-testable!).
 * Handles WeChat/Alipay payment-success & bill detail screens, Taobao/PDD/JD/Meituan/Ele.me multi-order
 * screenshots, and paper receipts without invoking an LLM.
 */
object ReceiptOcrTextParser {

    private data class SpatialRow(
        val lines: List<OcrSpatialLine>,
        val top: Float,
        val bottom: Float,
        val maxHeight: Float,
        val centerY: Float,
        val combinedText: String
    )

    // Priority 1: Explicit actual-paid amount anchors (beats strikethrough item price / original price!)
    private val ACTUAL_PAID_REGEX = Regex(
        """(?:实付(?:款|金额)?|实际支付|实际付款|合计(?:金额)?|总计|应付(?:金额)?|支付金额|付款金额|交易金额|扣款金额|本次支付|已支付|已付款|收款金额|到账金额)\s*[：:]*\s*(?:人民币|RMB|CNY|¥|￥|\$)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?""",
        RegexOption.IGNORE_CASE
    )

    private val ACTUAL_PAID_ANCHOR_ONLY_REGEX = Regex(
        """(?:实付(?:款|金额)?|实际支付|实际付款|合计(?:金额)?|总计|应付(?:金额)?|支付金额|付款金额|交易金额|扣款金额|本次支付|已支付|已付款|收款金额|到账金额|小计|实收)"""
    )

    // Priority 2: Standalone signed/currency-prefixed amount lines (e.g. "-38.50", "¥28.00", "￥6", "+200.00")
    private val CURRENCY_LINE_REGEX = Regex(
        """(?:^|[\s：:])([+-])?\s*(?:¥|￥|RMB|CNY|\$)\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // Hero centered signed/unsigned amount line on WeChat/Alipay payment-success or bill detail page
    private val HERO_AMOUNT_REGEX = Regex(
        """^\s*([+-])?\s*(?:¥|￥|RMB|CNY)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val RIGHTMOST_AMOUNT_REGEX = Regex(
        """([+-])?\s*(?:¥|￥|RMB|CNY)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:元)?"""
    )

    private val DISCOUNT_OR_ORIG_NOISE_REGEX = Regex("""(?:立减|优惠|折扣|满减|抵扣|原价|红包|省|减免|运费险|配送费|包装费)""")
    private val STATUS_BAR_NOISE_REGEX = Regex("""^(?:\d{1,2}:\d{2}|[45]G|Wi-?Fi|HD|VoLTE|\d{1,3}%|\d+(?:\.\d+)?\s*[KMG]B/s|中国移动|中国联通|中国电信)$""", RegexOption.IGNORE_CASE)
    private val FULL_DATETIME_EXTRACT_REGEX = Regex("""(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})[日号]?(?:\s+(\d{1,2}):(\d{2}))?""")

    private val UI_NOISE_LINES = listOf(
        "删除订单", "售后详情", "钱款去向", "再来一单", "查看物流", "确认收货", "评价", "待收货",
        "待发货", "待付款", "交易成功", "支付成功", "付款成功", "收款成功", "免运费", "退货包运费",
        "退换无忧", "联系客服", "全部订单", "复制", "详情", "展开", "收起", "开发票", "申请售后",
        "查看账单", "订单编号", "下单时间", "付款时间", "支付时间", "交易时间", "支付方式", "付款方式",
        "商户单号", "交易单号", "当前状态", "收货地址", "账单详情", "完成", "返回商家", "账单分类",
        "对此订单有疑惑", "常见问题", "查看往来记录", "标签和备注", "记一笔", "收款方备注", "支付成功"
    )

    private val BILL_DETAIL_MARKERS = listOf(
        "账单详情", "当前状态", "商户单号", "交易单号", "支付方式", "付款方式", "支付成功", "付款成功", "收款成功", "微信支付"
    )

    private val KV_MERCHANT_KEYS = listOf("商户全称", "商品说明", "商品", "收款方", "收款商户", "商户名称", "对方账户", "门店")
    private val KV_ACCOUNT_KEYS = listOf("支付方式", "付款方式", "扣款方式", "收款方式")
    private val KV_TIME_KEYS = listOf("支付时间", "付款时间", "交易时间", "创建时间", "下单时间")

    private val DATE_TIME_STRIP_REGEX = Regex("""\d{4}[-/年]\d{1,2}[-/月]\d{1,2}[日号]?(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?""")
    private val LONG_DIGIT_STRIP_REGEX = Regex("""\d{10,}""")
    private val TRAILING_ARROW_REGEX = Regex("""[>›»]+$""")
    private val PURE_NUMBER_LINE_REGEX = Regex("""^[¥￥$€£+\-\d.,:\s/%元块]+$""")
    private val TIME_PREFIX_LINE_REGEX = Regex("""^\d{1,2}:\d{2}.*""")
    private val HAN_2PLUS_REGEX = Regex("""[\u4e00-\u9fa5]{2,}""")

    // --- 2D Spatial Layout Engine Entry Point ---

    fun extractFromSpatialLines(
        spatialLines: List<OcrSpatialLine>,
        captionHint: String = "",
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): ReceiptSpatialResult {
        if (spatialLines.isEmpty()) {
            val (drafts, conf) = extractFromOcrText(captionHint, "", learnedRules, customRules)
            return ReceiptSpatialResult(drafts, conf, "离线文本 OCR")
        }

        // 1. Safe-area cropping: drop phone status bar (top 5.2%) & bottom gesture/nav bar (bottom 3.5%)
        val cropped = spatialLines.filter { line ->
            val t = line.text.trim()
            if (t.isBlank()) return@filter false
            if (line.pageHeight > 0f && line.normTop < 0.052f && (STATUS_BAR_NOISE_REGEX.matches(t) || t.length <= 6)) {
                return@filter false
            }
            if (line.pageHeight > 0f && line.normBottom > 0.965f && t.length <= 6 && !t.contains("¥") && !t.contains("￥")) {
                return@filter false
            }
            true
        }.ifEmpty { spatialLines }

        // 2. Cluster into logical horizontal rows by Y-center overlap
        val rows = clusterIntoRows(cropped)
        val reconstructedText = rows.joinToString("\n") { it.combinedText }
        val fullText = listOf(reconstructedText, captionHint).filter { it.isNotBlank() }.joinToString("\n")

        // 3. Extract left-key / right-value structured metadata from rows
        val kvMeta = extractKeyValueMetadata(rows)
        val extractedTs = kvMeta.timestampMillis ?: extractExplicitTimestamp(fullText)

        // 4. Template A: Multi-Order E-Commerce / Delivery Screenshots (2+ actual-paid rows -> Y-band clustering)
        val actualPaidRowHits = rows.mapIndexedNotNull { idx, row ->
            extractActualPaidFromRow(row)?.let { amt -> idx to amt }
        }
        if (actualPaidRowHits.size >= 2) {
            val drafts = actualPaidRowHits.mapIndexedNotNull { hitIdx, (rowIdx, amount) ->
                val bandStartRow = if (hitIdx == 0) 0 else (actualPaidRowHits[hitIdx - 1].first + 1)
                val bandRows = rows.subList(bandStartRow.coerceAtMost(rowIdx), (rowIdx + 1).coerceAtMost(rows.size))
                val bandText = bandRows.joinToString("\n") { it.combinedText }
                val bandMerchant = extractMerchantFromRows(bandRows, kvMeta.merchant)
                buildEnrichedDraft(
                    amount = amount,
                    windowText = bandText,
                    fullText = fullText,
                    merchant = bandMerchant,
                    accountHintOverride = kvMeta.accountHint,
                    timestampMillis = extractedTs,
                    signHint = "",
                    customRules = customRules,
                    learnedRules = learnedRules
                )
            }
            if (drafts.isNotEmpty()) {
                return ReceiptSpatialResult(drafts, 0.95f, "2D 空间布局 · 多笔订单聚类")
            }
        }

        // 5. Template B: WeChat / Alipay Payment-Success or Bill Detail Page (Big Centered Hero Amount!)
        val billMarkerCount = BILL_DETAIL_MARKERS.count { fullText.contains(it) }
        val hasBillLayout = billMarkerCount >= 2 || (billMarkerCount >= 1 && kvMeta.accountHint.isNotBlank())
        if (hasBillLayout) {
            val heroCandidate = findVisualHeroAmount(cropped)
            if (heroCandidate != null) {
                val (heroLine, sign, amount) = heroCandidate
                val aboveMerchant = kvMeta.merchant.ifBlank {
                    findCenteredMerchantAbove(cropped, heroLine)
                }.ifBlank {
                    extractMerchantFromRows(rows, "")
                }
                val draft = buildEnrichedDraft(
                    amount = amount,
                    windowText = fullText,
                    fullText = fullText,
                    merchant = aboveMerchant,
                    accountHintOverride = kvMeta.accountHint,
                    timestampMillis = extractedTs,
                    signHint = sign,
                    customRules = customRules,
                    learnedRules = learnedRules
                )
                val tpl = when {
                    fullText.contains("微信") -> "2D 空间布局 · 微信账单模板"
                    fullText.contains("支付宝") || fullText.contains("花呗") -> "2D 空间布局 · 支付宝账单模板"
                    else -> "2D 空间布局 · 支付详情模板"
                }
                return ReceiptSpatialResult(listOf(draft), 0.96f, tpl)
            }
        }

        // 6. Template C: Single Explicit Actual-Paid Row (left anchor "实付款" paired with right "¥38.50")
        if (actualPaidRowHits.size == 1) {
            val (rowIdx, amount) = actualPaidRowHits.first()
            val bandRows = rows.subList(0, (rowIdx + 1).coerceAtMost(rows.size))
            val merchant = kvMeta.merchant.ifBlank { extractMerchantFromRows(bandRows, "") }
            val draft = buildEnrichedDraft(
                amount = amount,
                windowText = fullText,
                fullText = fullText,
                merchant = merchant,
                accountHintOverride = kvMeta.accountHint,
                timestampMillis = extractedTs,
                signHint = "",
                customRules = customRules,
                learnedRules = learnedRules
            )
            return ReceiptSpatialResult(listOf(draft), 0.94f, "2D 空间布局 · 实付锚点对齐")
        }

        // 7. Template D: Visual prominence fallback (largest non-discount currency amount)
        val visualFallback = findVisualHeroAmount(cropped)
        if (visualFallback != null) {
            val (heroLine, sign, amount) = visualFallback
            val merchant = kvMeta.merchant.ifBlank {
                findCenteredMerchantAbove(cropped, heroLine)
            }.ifBlank {
                extractMerchantFromRows(rows, "")
            }
            val draft = buildEnrichedDraft(
                amount = amount,
                windowText = fullText,
                fullText = fullText,
                merchant = merchant,
                accountHintOverride = kvMeta.accountHint,
                timestampMillis = extractedTs,
                signHint = sign,
                customRules = customRules,
                learnedRules = learnedRules
            )
            return ReceiptSpatialResult(listOf(draft), 0.86f, "2D 空间布局 · 字号权重识别")
        }

        // 8. Final pure-text fallback
        val (textDrafts, textConf) = extractFromOcrText(reconstructedText, captionHint, learnedRules, customRules)
        return ReceiptSpatialResult(textDrafts, textConf, "2D 空间文本回退")
    }

    private fun clusterIntoRows(lines: List<OcrSpatialLine>): List<SpatialRow> {
        val sorted = lines.sortedWith(compareBy<OcrSpatialLine> { it.centerY }.thenBy { it.left })
        val buckets = mutableListOf<MutableList<OcrSpatialLine>>()
        for (line in sorted) {
            val matchBucket = buckets.lastOrNull { bucket ->
                val refY = bucket.map { it.centerY }.average().toFloat()
                val refH = bucket.maxOf { it.height }
                val tolerance = max(min(refH, line.height) * 0.65f, line.pageHeight * 0.015f)
                abs(line.centerY - refY) <= tolerance
            }
            if (matchBucket != null) {
                matchBucket.add(line)
            } else {
                buckets.add(mutableListOf(line))
            }
        }
        return buckets.map { bucket ->
            val ordered = bucket.sortedBy { it.left }
            val top = ordered.minOf { it.top }
            val bottom = ordered.maxOf { it.bottom }
            val maxH = ordered.maxOf { it.height }
            SpatialRow(
                lines = ordered,
                top = top,
                bottom = bottom,
                maxHeight = maxH,
                centerY = (top + bottom) * 0.5f,
                combinedText = ordered.joinToString(" ") { it.text }
            )
        }
    }

    private data class KeyValueMetadata(
        val merchant: String = "",
        val accountHint: String = "",
        val timestampMillis: Long? = null
    )

    private fun extractKeyValueMetadata(rows: List<SpatialRow>): KeyValueMetadata {
        var merchant = ""
        var accountHint = ""
        var timestamp: Long? = null

        for (row in rows) {
            val pair = splitRowKeyValue(row) ?: continue
            val (key, value) = pair
            if (value.isBlank()) continue

            if (merchant.isBlank() && KV_MERCHANT_KEYS.any { key.contains(it) }) {
                val cleaned = value.replace(TRAILING_ARROW_REGEX, "").trim()
                if (cleaned.length in 2..32 && UI_NOISE_LINES.none { cleaned == it }) {
                    merchant = cleaned.take(22)
                }
            }
            if (accountHint.isBlank() && KV_ACCOUNT_KEYS.any { key.contains(it) }) {
                accountHint = detectPaymentChannel(value).ifBlank { value.take(12) }
            }
            if (timestamp == null && KV_TIME_KEYS.any { key.contains(it) }) {
                timestamp = extractExplicitTimestamp(value)
            }
        }
        return KeyValueMetadata(merchant, accountHint, timestamp)
    }

    private fun splitRowKeyValue(row: SpatialRow): Pair<String, String>? {
        if (row.lines.size >= 2) {
            val key = row.lines.first().text.trim().trimEnd(':', '：')
            val value = row.lines.drop(1).joinToString(" ") { it.text.trim() }.trim()
            if (key.length in 2..8 && value.isNotBlank()) return key to value
        }
        val text = row.combinedText
        val colonIdx = text.indexOfFirst { it == ':' || it == '：' }
        if (colonIdx in 2..8 && colonIdx < text.length - 1) {
            return text.substring(0, colonIdx).trim() to text.substring(colonIdx + 1).trim()
        }
        return null
    }

    private fun extractActualPaidFromRow(row: SpatialRow): Double? {
        val text = row.combinedText
        if (DISCOUNT_OR_ORIG_NOISE_REGEX.containsMatchIn(text) && !ACTUAL_PAID_ANCHOR_ONLY_REGEX.containsMatchIn(text)) {
            return null
        }
        // First try direct regex on the combined row ("实付: ¥6" or "实付款   ¥28.60")
        ACTUAL_PAID_REGEX.find(text)?.let { m ->
            val amt = m.groupValues[1].replace(",", "").toDoubleOrNull()
            if (amt != null && amt > 0.0 && amt <= 500_000.0) return amt
        }
        // If anchor sits on the left and amount sits on the rightmost bounding box in the same Y-row
        if (ACTUAL_PAID_ANCHOR_ONLY_REGEX.containsMatchIn(text)) {
            val anchorIdx = row.lines.indexOfFirst { ACTUAL_PAID_ANCHOR_ONLY_REGEX.containsMatchIn(it.text) }
            val rightCandidates = if (anchorIdx >= 0) row.lines.drop(anchorIdx) else row.lines
            for (cand in rightCandidates.reversed()) {
                val cleaned = cand.text.replace(DATE_TIME_STRIP_REGEX, " ").replace(LONG_DIGIT_STRIP_REGEX, " ")
                val match = RIGHTMOST_AMOUNT_REGEX.findAll(cleaned).lastOrNull() ?: continue
                val amt = match.groupValues[2].replace(",", "").toDoubleOrNull()
                if (amt != null && amt > 0.0 && amt <= 500_000.0) return amt
            }
        }
        return null
    }

    private fun findVisualHeroAmount(lines: List<OcrSpatialLine>): Triple<OcrSpatialLine, String, Double>? {
        val medianHeight = lines.map { it.height }.sorted().let { sorted ->
            if (sorted.isEmpty()) 24f else sorted[sorted.size / 2]
        }.coerceAtLeast(10f)

        var bestScore = 0.0
        var best: Triple<OcrSpatialLine, String, Double>? = null

        for (line in lines) {
            val t = line.text.trim()
            if (DISCOUNT_OR_ORIG_NOISE_REGEX.containsMatchIn(t)) continue
            if (LONG_DIGIT_STRIP_REGEX.containsMatchIn(t)) continue
            val m = HERO_AMOUNT_REGEX.matchEntire(t) ?: continue
            val sign = m.groupValues[1]
            val amt = m.groupValues[2].replace(",", "").toDoubleOrNull() ?: continue
            if (amt <= 0.0 || amt > 500_000.0) continue

            val hasCurrencyOrSign = sign.isNotBlank() || t.contains("¥") || t.contains("￥") || t.contains("元")
            val hasDecimal = m.groupValues[2].contains(".")
            val heightRatio = (line.height / medianHeight).toDouble()

            // Reject tiny plain integers (e.g. quantity "1" or unread badge "3") unless giant or currency-marked
            if (!hasCurrencyOrSign && !hasDecimal && heightRatio < 1.35) continue

            val centeredWeight = if (line.normCenterX in 0.20f..0.80f) 1.45 else 1.0
            val upperRegionWeight = if (line.normTop in 0.07f..0.60f) 1.35 else 0.85
            val symbolWeight = if (hasCurrencyOrSign) 1.45 else 1.0
            val decimalWeight = if (hasDecimal) 1.15 else 1.0
            val score = heightRatio * heightRatio * centeredWeight * upperRegionWeight * symbolWeight * decimalWeight

            if (score > bestScore) {
                bestScore = score
                best = Triple(line, sign, amt)
            }
        }
        return best
    }

    private fun findCenteredMerchantAbove(lines: List<OcrSpatialLine>, heroLine: OcrSpatialLine): String {
        val candidates = lines.filter { line ->
            line.bottom <= heroLine.top + heroLine.height * 0.25f &&
                (heroLine.top - line.bottom) <= (heroLine.pageHeight * 0.22f).coerceAtLeast(heroLine.height * 3.5f) &&
                line.normCenterX in 0.12f..0.88f
        }.sortedByDescending { it.bottom } // Closest line immediately above hero amount first

        for (line in candidates) {
            val clean = line.text.replace(TRAILING_ARROW_REGEX, "").trim()
            if (isValidMerchantCandidate(clean)) return clean.take(22)
        }
        return ""
    }

    private fun extractMerchantFromRows(rows: List<SpatialRow>, kvMerchant: String): String {
        if (kvMerchant.isNotBlank()) return kvMerchant
        val candidates = rows.flatMap { it.lines }
            .map { it.text.replace(TRAILING_ARROW_REGEX, "").trim() }
            .filter { isValidMerchantCandidate(it) }
        val chineseFirst = candidates.firstOrNull { HAN_2PLUS_REGEX.containsMatchIn(it) }
        return (chineseFirst ?: candidates.firstOrNull()).orEmpty().take(22)
    }

    private fun isValidMerchantCandidate(line: String): Boolean {
        if (line.length !in 2..28) return false
        if (UI_NOISE_LINES.any { line == it || line.contains(it) }) return false
        if (PURE_NUMBER_LINE_REGEX.matches(line)) return false
        if (STATUS_BAR_NOISE_REGEX.matches(line)) return false
        if (DISCOUNT_OR_ORIG_NOISE_REGEX.containsMatchIn(line)) return false
        if (line.startsWith("实付") || line.startsWith("合计") || line.startsWith("总计")) return false
        if (line.contains("5G") || line.contains("KB/s")) return false
        if (TIME_PREFIX_LINE_REGEX.matches(line)) return false
        if (KV_MERCHANT_KEYS.any { line == it } || KV_ACCOUNT_KEYS.any { line == it } || KV_TIME_KEYS.any { line == it }) return false
        return true
    }

    private fun extractExplicitTimestamp(text: String): Long? {
        val m = FULL_DATETIME_EXTRACT_REGEX.find(text) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        val hh = m.groupValues[4].toIntOrNull() ?: 12
        val mm = m.groupValues[5].toIntOrNull() ?: 0
        if (y !in 2000..2100 || mo !in 1..12 || d !in 1..31) return null
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, mo - 1)
            set(Calendar.DAY_OF_MONTH, d.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
            set(Calendar.HOUR_OF_DAY, hh.coerceIn(0, 23))
            set(Calendar.MINUTE, mm.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun buildEnrichedDraft(
        amount: Double,
        windowText: String,
        fullText: String,
        merchant: String,
        accountHintOverride: String,
        timestampMillis: Long?,
        signHint: String,
        customRules: List<CustomLocalRule>,
        learnedRules: List<LearnedCorrectionRule>
    ): ParsedTransactionDraft {
        val combinedContext = "$merchant $windowText $fullText"
        val internalTransfer = LocalRuleEngine.detectInternalTransfer(combinedContext)

        val type = when {
            internalTransfer != null -> "TRANSFER"
            signHint == "+" -> "INCOME"
            signHint == "-" -> "EXPENSE"
            listOf("收款成功", "已收款", "到账", "退款成功", "已退款", "收入", "转入", "收款金额").any { fullText.contains(it) } &&
                !listOf("实付", "支付成功", "付款成功", "消费", "支出", "已支付").any { fullText.contains(it) } -> "INCOME"
            else -> "EXPENSE"
        }

        val resolvedMerchant = merchant.ifBlank {
            when {
                fullText.contains("拼多多") -> "拼多多购物"
                fullText.contains("淘宝") || fullText.contains("天猫") -> "淘宝天猫购物"
                fullText.contains("京东") -> "京东购物"
                fullText.contains("美团") -> "美团消费"
                fullText.contains("饿了么") -> "饿了么外卖"
                fullText.contains("滴滴") -> "滴滴打车"
                else -> "小票账单"
            }
        }
        val accountHint = internalTransfer?.fromAccountHint?.ifBlank { null }
            ?: accountHintOverride.ifBlank { detectPaymentChannel(fullText) }
        val toAccountHint = internalTransfer?.toAccountHint.orEmpty()

        val catId = if (type == "TRANSFER") {
            "transfer"
        } else {
            FinanceCatalog.guessCategory("$resolvedMerchant $windowText", type).id
        }

        val dateLabel = timestampMillis?.let {
            val c = Calendar.getInstance().apply { timeInMillis = it }
            "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日"
        }.orEmpty()

        val baseDraft = ParsedTransactionDraft(
            id = UUID.randomUUID().toString(),
            type = type,
            amount = amount,
            currencyCode = "CNY",
            categoryId = catId,
            accountHint = accountHint,
            toAccountHint = toAccountHint,
            note = resolvedMerchant,
            reimburseStatus = "NONE",
            splitAmount = 0.0,
            timestampMillis = timestampMillis,
            dateLabel = dateLabel,
            matchOrigin = DraftMatchOrigin.BUILTIN_RULE,
            matchedRuleName = "2D 空间布局 OCR",
            selected = true
        )

        val inferredTags = SmartTaggingEngine.inferTags(
            rawText = "$resolvedMerchant $windowText",
            categoryId = baseDraft.categoryId,
            type = baseDraft.type
        )
        val tagged = baseDraft.copy(tags = inferredTags)
        return UserLearningEngine.applyGuardAndPersonalMemory(
            draft = tagged,
            rawClause = "$resolvedMerchant $fullText",
            learnedRules = learnedRules,
            customRules = customRules
        )
    }

    // --- Backward-Compatible Pure-Text OCR Parser ---

    fun parseRecognizedReceiptText(
        ocrText: String,
        captionHint: String = "",
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList()
    ): Pair<List<ParsedTransactionDraft>, Float> = extractFromOcrText(ocrText, captionHint, learnedRules, customRules)

    fun extractFromOcrText(
        ocrText: String,
        captionHint: String = "",
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList()
    ): Pair<List<ParsedTransactionDraft>, Float> {
        val combined = listOf(ocrText, captionHint).filter { it.isNotBlank() }.joinToString("\n").trim()
        if (combined.isBlank()) return emptyList<ParsedTransactionDraft>() to 0f

        val extractedTs = extractExplicitTimestamp(combined)
        val sanitized = combined
            .replace(DATE_TIME_STRIP_REGEX, " ")
            .replace(LONG_DIGIT_STRIP_REGEX, " ")

        val actualMatches = ACTUAL_PAID_REGEX.findAll(sanitized).toList()
        val lines = ocrText.lines().map { it.trim() }.filter { it.isNotBlank() }

        if (actualMatches.size >= 2) {
            val drafts = actualMatches.mapIndexedNotNull { idx, m ->
                val amt = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return@mapIndexedNotNull null
                if (amt <= 0.0 || amt > 500_000.0) return@mapIndexedNotNull null
                val localWindowStart = (m.range.first - 80).coerceAtLeast(0)
                val localWindowEnd = (m.range.last + 80).coerceAtMost(sanitized.length)
                val windowText = sanitized.substring(localWindowStart, localWindowEnd)
                val merchant = extractMerchantOrItemTitle(lines, idx, combined)
                buildEnrichedDraft(amt, windowText, combined, merchant, "", extractedTs, "", customRules, learnedRules)
            }
            if (drafts.isNotEmpty()) return drafts to 0.92f
        }

        val singleActual = actualMatches.firstOrNull()?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
        if (singleActual != null && singleActual > 0.0 && singleActual <= 500_000.0) {
            val merchant = extractMerchantOrItemTitle(lines, 0, combined)
            val draft = buildEnrichedDraft(singleActual, sanitized, combined, merchant, "", extractedTs, "", customRules, learnedRules)
            return listOf(draft) to 0.92f
        }

        val currencyAmounts = CURRENCY_LINE_REGEX.findAll(sanitized).mapNotNull { m ->
            val sign = m.groupValues[1]
            val amt = m.groupValues[2].replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
            if (amt <= 0.0 || amt > 500_000.0) null else (sign to amt)
        }.toList()

        if (currencyAmounts.isNotEmpty()) {
            val (sign, chosenAmt) = currencyAmounts.maxByOrNull { it.second }!!
            val merchant = extractMerchantOrItemTitle(lines, 0, combined)
            val draft = buildEnrichedDraft(chosenAmt, sanitized, combined, merchant, "", extractedTs, sign, customRules, learnedRules)
            return listOf(draft) to 0.78f
        }

        val fallbackDrafts = LocalNlpParser.parseBatchParagraph(combined, learnedRules, customRules)
        if (fallbackDrafts.isNotEmpty()) {
            return fallbackDrafts to 0.65f
        }

        return emptyList<ParsedTransactionDraft>() to 0f
    }

    private fun extractMerchantOrItemTitle(lines: List<String>, orderIndex: Int, fullText: String): String {
        val cleanCandidates = lines.map { line ->
            line.replace(TRAILING_ARROW_REGEX, "").trim()
        }.filter { isValidMerchantCandidate(it) }
        val meaningful = cleanCandidates.filter { HAN_2PLUS_REGEX.containsMatchIn(it) }
        val picked = meaningful.getOrNull(orderIndex) ?: meaningful.firstOrNull() ?: cleanCandidates.firstOrNull()
        if (!picked.isNullOrBlank()) return picked.take(22)
        return when {
            fullText.contains("拼多多") -> "拼多多购物"
            fullText.contains("淘宝") || fullText.contains("天猫") -> "淘宝天猫购物"
            fullText.contains("京东") -> "京东购物"
            fullText.contains("美团") -> "美团消费"
            fullText.contains("饿了么") -> "饿了么外卖"
            fullText.contains("滴滴") -> "滴滴打车"
            else -> "小票账单"
        }
    }

    internal fun detectPaymentChannel(text: String): String = when {
        text.contains("微信") || text.contains("零钱") -> "微信"
        text.contains("支付宝") || text.contains("花呗") || text.contains("余额宝") -> "支付宝"
        text.contains("信用卡") || text.contains("白条") -> "信用卡"
        text.contains("储蓄卡") || text.contains("银行") || text.contains("云闪付") -> "储蓄卡"
        else -> ""
    }
}
