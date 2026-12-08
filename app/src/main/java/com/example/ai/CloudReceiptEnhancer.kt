package com.example.ai

import android.graphics.Bitmap
import com.example.data.FinanceCatalog
import com.example.data.LocalSecureStore
import com.example.data.UserPreferencesState
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Shared Cloud Vision & Hybrid (2D-OCR + Cloud Text LLM) receipt/screenshot enhancement helper.
 * Used by BOTH `AiRepository.parseReceiptImage` (in-app gallery/camera OCR) and
 * `PaymentAccessibilityService` Stage 2 (cross-app silent screenshot fallback capture).
 */
object CloudReceiptEnhancer {

    private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)

    const val RECEIPT_SYSTEM_PROMPT = """你是专业中文记账小票与电商/支付截图解析器。严格遵守以下规则，仅输出纯 JSON 数组（不要输出任何解释或 Markdown 之外的多余文字）：
1. 每条记录包含字段：type("EXPENSE"|"INCOME"|"REFUND"|"TRANSFER"), amount(正数), categoryId, accountHint(支付渠道如"微信"、"支付宝"、"招商银行储蓄卡(8821)"、"花呗"), note(简洁明了的商户+商品名，去除物流/凑单/已退款等杂词), tags(字符串数组), isRefundedOrder(布尔), orderNo(可选订单号), dateLabel(可选日期如"2026-04-08 14:20")。
2. 金额提取铁律：只取「实付/实付款/实际支付/合计/总计/退款金额」，严禁把划掉的原价、商品单价、优惠立减、满减红包、运费、手机电量或顶部时间当成金额。
3. 电商列表截图（拼多多/淘宝/京东/抖音/美团）：
   - 一张图若包含多个订单，逐笔输出；
   - 若某订单明确标注「退款成功/已退款/已全额退款/交易关闭」，设 isRefundedOrder=true（若整图本身是退款详情页，则 type="REFUND" 且 isRefundedOrder=false）。
4. 若截图确实没有任何消费/收款/退款金额，返回空数组 []。"""

    fun buildReceiptUserPrompt(
        catGuide: String,
        captionHint: String = "",
        ocrGrounding: String = "",
        fewShotHints: String = "",
        isTextOnlyHybrid: Boolean = false
    ): String = buildString {
        if (isTextOnlyHybrid) {
            appendLine("以下是从消费小票或支付/电商截图中按 2D 排版行提取的文字，请精准解析出全部收支/退款明细并返回 JSON 数组：")
        } else {
            appendLine("请仔细看图并结合下方本地 2D OCR 辅助文字，精准提取这张小票/订单/支付截图中的全部收支或退款明细，仅输出 JSON 数组：")
        }
        appendLine("可用 categoryId：$catGuide")
        if (captionHint.isNotBlank()) appendLine("场景/用户补充说明：$captionHint")
        if (ocrGrounding.isNotBlank()) appendLine("本地 2D OCR 预提取文本：\n$ocrGrounding")
        if (fewShotHints.isNotBlank()) appendLine(fewShotHints)
    }.trim()

    /**
     * Pure-Kotlin tolerant JSON parser for Cloud Vision & Cloud LLM draft arrays.
     * Supports `[...]`, `{"items":[...]}`, `{"transactions":[...]}`, `<think>` tags, and all 4 types.
     */
    fun parseCloudDraftsJson(raw: String): List<ParsedTransactionDraft> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val cleaned = raw
                .replace(THINK_BLOCK_REGEX, "")
                .replace("<think>", "")
                .replace("</think>", "")
                .trim()
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            val arr: JSONArray? = when {
                cleaned.startsWith("[") -> {
                    val end = cleaned.lastIndexOf(']')
                    JSONArray(if (end > 0) cleaned.substring(0, end + 1) else cleaned)
                }
                cleaned.startsWith("{") -> {
                    val end = cleaned.lastIndexOf('}')
                    val root = JSONObject(if (end > 0) cleaned.substring(0, end + 1) else cleaned)
                    root.optJSONArray("items")
                        ?: root.optJSONArray("transactions")
                        ?: root.optJSONArray("records")
                        ?: root.optJSONArray("data")
                        ?: JSONArray().put(root)
                }
                else -> {
                    val startArr = cleaned.indexOf('[')
                    val endArr = cleaned.lastIndexOf(']')
                    if (startArr >= 0 && endArr > startArr) {
                        JSONArray(cleaned.substring(startArr, endArr + 1))
                    } else {
                        val startObj = cleaned.indexOf('{')
                        val endObj = cleaned.lastIndexOf('}')
                        if (startObj >= 0 && endObj > startObj) {
                            val root = JSONObject(cleaned.substring(startObj, endObj + 1))
                            root.optJSONArray("items")
                                ?: root.optJSONArray("transactions")
                                ?: JSONArray().put(root)
                        } else null
                    }
                }
            }
            if (arr == null) return emptyList()
            extractDraftsFromJsonArray(arr)
        }.getOrDefault(emptyList())
    }

    private fun extractDraftsFromJsonArray(arr: JSONArray): List<ParsedTransactionDraft> {
        val result = mutableListOf<ParsedTransactionDraft>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawAmt = obj.optDouble("amount", Double.NaN)
            val amt = if (!rawAmt.isNaN()) rawAmt else {
                obj.optString("amount", "").replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: 0.0
            }
            if (amt <= 0.0 || amt > 9_999_999.0) continue

            val rawType = obj.optString("type", "EXPENSE").trim().uppercase(Locale.US)
            val type = when (rawType) {
                "INCOME", "REFUND", "TRANSFER" -> rawType
                else -> "EXPENSE"
            }

            val note = obj.optString("note", "").trim()
            val rawCat = obj.optString("categoryId", "").trim()
            val validCat = FinanceCatalog.findCategoryOrNull(rawCat)?.id
                ?: FinanceCatalog.guessCategory(note, if (type == "INCOME") "INCOME" else "EXPENSE").id

            val tagsArr = obj.optJSONArray("tags")
            val parsedTags = buildList {
                if (tagsArr != null) {
                    for (t in 0 until tagsArr.length()) {
                        val cleanTag = tagsArr.optString(t, "").trim().removePrefix("#").take(14)
                        if (cleanTag.isNotBlank() && cleanTag !in this) add(cleanTag)
                    }
                }
            }

            val isRefundedOrder = obj.optBoolean("isRefundedOrder", false)
            val orderNo = obj.optString("orderNo", "").trim().take(32)
            val dateLabel = obj.optString("dateLabel", "").trim().take(24)
            val parsedTs = if (dateLabel.isNotBlank()) {
                ReceiptOcrTextParser.extractExplicitTimestamp(dateLabel)
            } else null

            result.add(
                ParsedTransactionDraft(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    amount = amt,
                    currencyCode = obj.optString("currencyCode", "CNY").uppercase(Locale.US),
                    categoryId = validCat,
                    accountHint = obj.optString("accountHint", "").trim(),
                    note = note.ifBlank { FinanceCatalog.findCategory(validCat).name },
                    reimburseStatus = obj.optString("reimburseStatus", "NONE"),
                    splitAmount = obj.optDouble("splitAmount", 0.0),
                    tags = parsedTags,
                    selected = !isRefundedOrder,
                    timestampMillis = parsedTs,
                    dateLabel = dateLabel,
                    isRefundedOrder = isRefundedOrder,
                    orderNo = orderNo
                )
            )
        }
        return result
    }

    /**
     * Lightweight cloud vision / hybrid LLM escalation for cross-app silent screenshot fallback capture.
     * Enforces an 8.5s timeout so the user never gets stuck waiting on a slow network.
     */
    suspend fun enhanceScreenshotForCrossAppCapture(
        bitmap: Bitmap,
        ocrRawText: String,
        sourceAppLabel: String,
        prefs: UserPreferencesState,
        secureStore: LocalSecureStore
    ): Pair<List<ParsedTransactionDraft>, String>? {
        if (!prefs.receiptCloudVisionFallbackEnabled) return null

        val visionProfile = prefs.apiProfiles.firstOrNull { p ->
            !p.isBuiltIn && p.engineType == AiEngineType.CUSTOM_CLOUD_API &&
                p.effectiveModels.any { p.modelSupportsVision(it) }
        }?.let { p ->
            val visionList = p.effectiveModels.filter { p.modelSupportsVision(it) }
            // Prefer fast non-thinking vision models first for instant cross-app capture (e.g. flash-lite / 4.5v / 4.6v / 5v-turbo)
            val preferredVm = visionList.firstOrNull { m ->
                val l = m.lowercase(Locale.US)
                l.contains("flash-lite") || l.contains("deepseek-flash") || l.contains("glm-4.5v") ||
                    l.contains("glm-4.6v") || l.contains("glm-5v") || l.contains("4v-flash") || l.contains("vl-plus")
            } ?: visionList.first()
            p.copy(modelName = preferredVm, supportsVision = true)
        }

        val textProfile = if (visionProfile == null && ocrRawText.trim().length >= 6) {
            prefs.apiProfiles.firstOrNull { p ->
                !p.isBuiltIn && p.engineType == AiEngineType.CUSTOM_CLOUD_API && p.baseUrl.isNotBlank()
            }
        } else null

        val chosen = visionProfile ?: textProfile ?: return null
        val isVision = visionProfile != null
        val apiKey = secureStore.decryptSecret(chosen.encryptedApiKey)
        val catGuide = FinanceCatalog.allCategories.joinToString(",") { "${it.id}(${it.name})" }
        val userPrompt = buildReceiptUserPrompt(
            catGuide = catGuide,
            captionHint = "跨应用当前页补记（来源应用：$sourceAppLabel）",
            ocrGrounding = ocrRawText.take(1400),
            isTextOnlyHybrid = !isVision
        )

        val client = OpenAiCompatibleClient()
        return withTimeoutOrNull(14_000L) {
            runCatching {
                val raw = client.completeJson(
                    baseUrl = chosen.baseUrl,
                    modelName = chosen.modelName,
                    apiKey = apiKey,
                    systemPrompt = RECEIPT_SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    bitmap = if (isVision) bitmap else null
                )
                val drafts = parseCloudDraftsJson(raw).filter { !it.isRefundedOrder }
                if (drafts.isEmpty()) null
                else drafts to (if (isVision) "云端高清视觉" else "云端语义校准")
            }.getOrNull()
        }
    }
}
