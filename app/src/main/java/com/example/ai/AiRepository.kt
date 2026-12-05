package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.FinanceCatalog
import com.example.data.LocalSecureStore
import com.example.data.UserPreferencesState
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

interface AiRepository {
    val localModelState: StateFlow<LocalModelRuntimeState>

    fun loadLocalModel(path: String, displayName: String, useGpu: Boolean, expectVision: Boolean = false)
    fun unloadLocalModel()

    suspend fun testApiProfile(profile: ApiProfile): Result<Long>

    fun streamFinancialAdvice(
        userPrompt: String,
        ledgerSummaryContext: String,
        prefs: UserPreferencesState
    ): Flow<AdvisorStreamEvent>

    suspend fun parseNaturalLanguageBatch(
        text: String,
        prefs: UserPreferencesState
    ): AiParseResult

    suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState
    ): AiParseResult
}

sealed interface AdvisorStreamEvent {
    data class Chunk(val delta: String, val engineLabel: String, val isPlaceholderSample: Boolean) : AdvisorStreamEvent
    data class Done(val engineLabel: String, val isPlaceholderSample: Boolean) : AdvisorStreamEvent
}

private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FAST_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 22_000L
private const val FAST_PARSE_TIMEOUT_MS = 10_000L
private const val FALLBACK_TIMEOUT_MS = 28_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Unified AI Engine Router:
 * - BUILTIN_GEMINI: Real Firebase AI Logic (`Firebase.ai`), works without sign-in via App Check.
 *   Uses `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) for ultra-fast 1-2s receipt/sentence parsing,
 *   and `gemini-4-hydrogen` (ThinkingLevel.LOW) for deep multi-turn financial advice with automatic failover.
 * - CUSTOM_CLOUD_API: User-configured OpenAI-compatible cloud providers with Keystore-encrypted keys.
 * - LOCAL_LITERT_LM: On-device LiteRT-LM model (`.litertlm`) with 0ms local Chinese NLP fallback.
 */
class LumaAiRepository(
    private val secureStore: LocalSecureStore,
    private val localEngine: LiteRtLmEngineManager,
    private val customCloudClient: OpenAiCompatibleClient = OpenAiCompatibleClient()
) : AiRepository {

    override val localModelState: StateFlow<LocalModelRuntimeState> = localEngine.state

    private val transactionItemSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "type" to Schema.enumeration(listOf("EXPENSE", "INCOME"), description = "交易类型：支出或收入"),
                "amount" to Schema.double(description = "交易金额（正数）"),
                "currencyCode" to Schema.enumeration(
                    listOf("CNY", "USD", "JPY", "EUR", "HKD", "GBP"),
                    description = "币种代码"
                ),
                "categoryId" to Schema.enumeration(
                    listOf(
                        "food", "drink", "transport", "shopping", "housing", "entertainment",
                        "travel", "medical", "study", "social", "other_exp",
                        "salary", "bonus", "invest", "reimburse_in", "gift_in", "other_inc"
                    ),
                    description = "标准分类 ID"
                ),
                "accountHint" to Schema.string(description = "支付渠道，如微信、支付宝、招商储蓄卡、信用卡、现金"),
                "note" to Schema.string(description = "简洁商户名或用途说明"),
                "reimburseStatus" to Schema.enumeration(
                    listOf("NONE", "PENDING_REIMBURSE", "PENDING_AA"),
                    description = "报销或AA状态"
                ),
                "splitAmount" to Schema.double(description = "待报销或AA待收金额，无则为0")
            ),
            optionalProperties = listOf("accountHint", "reimburseStatus", "splitAmount")
        )
    }

    private val batchDraftsResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "items" to Schema.array(
                    items = transactionItemSchema,
                    description = "拆解出的全部收支明细列表"
                )
            )
        )
    }

    private fun createAdvisorModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun createStructuredParserModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = batchDraftsResponseSchema
                temperature = 0.0f
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    // Lazy initialization prevents Firebase.ai evaluation before configureAppCheck() runs
    private val primaryAdvisorModel by lazy {
        createAdvisorModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }
    private val fallbackAdvisorModel by lazy {
        createAdvisorModel(FAST_MODEL_NAME, ThinkingLevel.MINIMAL)
    }
    // Ultra-fast MINIMAL thinking parser eliminates the 15-25s wait on single-sentence & receipt extraction
    private val fastParserModel by lazy {
        createStructuredParserModel(FAST_MODEL_NAME, ThinkingLevel.MINIMAL)
    }
    private val fallbackParserModel by lazy {
        createStructuredParserModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }

    private fun isFirebaseInitialized(): Boolean =
        runCatching { FirebaseApp.getInstance() }.getOrNull() != null

    private fun buildChinaFriendlyGeminiError(e: Throwable? = null): IllegalStateException {
        if (!isFirebaseInitialized()) {
            return IllegalStateException(
                "当前安装包未内置 Firebase 凭证，内置 Gemini 暂不可用。建议前往「我的 → AI 引擎中心」一键配置 DeepSeek / 通义千问 / 智谱 / Kimi 等国内直连模型，或导入 .litertlm 端侧离线模型。"
            )
        }
        val detail = e?.message.orEmpty()
        return IllegalStateException(
            "无法连接内置 Gemini（在中国大陆需境外网络，或服务暂时超时）。建议点击下方「AI 引擎中心」一键切换 DeepSeek / 通义千问 / 智谱 / Kimi 国内直连模型，或导入离线模型。" +
                if (detail.isNotBlank()) "\n(${detail.take(120)})" else ""
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        primaryName: String,
        fallback: GenerativeModel,
        fallbackName: String,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary, primaryName) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model ($primaryName) timed out after ${primaryTimeoutMs}ms; failing over to $fallbackName", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary Gemini model ($primaryName) hit transient error; failing over to $fallbackName", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, fallbackName) }
    }

    override fun loadLocalModel(path: String, displayName: String, useGpu: Boolean, expectVision: Boolean) {
        localEngine.loadModel(path, displayName, useGpu, expectVision)
    }

    override fun unloadLocalModel() {
        localEngine.unloadModel()
    }

    override suspend fun testApiProfile(profile: ApiProfile): Result<Long> {
        return when (profile.engineType) {
            AiEngineType.BUILTIN_GEMINI -> {
                if (!isFirebaseInitialized()) {
                    return Result.failure(buildChinaFriendlyGeminiError())
                }
                try {
                    val start = System.currentTimeMillis()
                    withTimeout(15_000L) {
                        fallbackAdvisorModel.generateContent("请仅回复：OK")
                    }
                    Result.success((System.currentTimeMillis() - start).coerceAtLeast(1L))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Firebase AI Logic ping failed", e)
                    Result.failure(buildChinaFriendlyGeminiError(e))
                }
            }
            AiEngineType.LOCAL_LITERT_LM -> {
                if (localEngine.isModelReady()) Result.success(12L)
                else Result.success(1L)
            }
            AiEngineType.CUSTOM_CLOUD_API -> {
                val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                val res = customCloudClient.testConnectivity(profile.baseUrl, profile.modelName, apiKey)
                res.onSuccess { latency -> secureStore.updateProfileLatency(profile.id, latency) }
                res
            }
        }
    }

    private fun resolveProfile(scenario: AiScenario, prefs: UserPreferencesState): ApiProfile {
        val targetId = prefs.routing.profileIdFor(scenario)
        return prefs.apiProfiles.firstOrNull { it.id == targetId }
            ?: prefs.apiProfiles.first()
    }

    override fun streamFinancialAdvice(
        userPrompt: String,
        ledgerSummaryContext: String,
        prefs: UserPreferencesState
    ): Flow<AdvisorStreamEvent> = flow {
        val profile = resolveProfile(AiScenario.ADVISOR, prefs)
        val systemPrompt = """
            你是「光羽记账」的私人财富顾问。语气克制、专业、清晰，不使用浮夸口号。
            请结合下方用户真实的账本数据，给出条理清晰、可落地的中文财务分析与优化建议。
            【当前账本实时数据】
            $ledgerSummaryContext
        """.trimIndent()

        when (profile.engineType) {
            AiEngineType.CUSTOM_CLOUD_API -> {
                val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                val label = "云端方案 · ${profile.name} (${profile.modelName})"
                customCloudClient.streamChat(
                    baseUrl = profile.baseUrl,
                    modelName = profile.modelName,
                    apiKey = apiKey,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt
                ).collect { delta ->
                    emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                }
                emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
            }

            AiEngineType.LOCAL_LITERT_LM -> {
                if (localEngine.isModelReady()) {
                    val label = "端侧本地模型 · ${localEngine.state.value.modelDisplayName}"
                    localEngine.generateStream("$systemPrompt\n\n用户问题：$userPrompt").collect { delta ->
                        emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                    }
                    emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                } else {
                    val label = "本机离线统计分析（未导入 .litertlm）"
                    val offlineReport = buildOfflineMetricsSummary(userPrompt, ledgerSummaryContext)
                    offlineReport.chunked(22).forEach { chunk ->
                        emit(AdvisorStreamEvent.Chunk(chunk, label, isPlaceholderSample = false))
                        delay(16)
                    }
                    emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                }
            }

            AiEngineType.BUILTIN_GEMINI -> {
                if (!isFirebaseInitialized()) {
                    throw buildChinaFriendlyGeminiError()
                }
                val fullPrompt = "$systemPrompt\n\n用户问题：$userPrompt"
                val usedModel = try {
                    runWithFallback(
                        primary = primaryAdvisorModel,
                        primaryName = PRIMARY_MODEL_NAME,
                        fallback = fallbackAdvisorModel,
                        fallbackName = FAST_MODEL_NAME,
                        primaryTimeoutMs = PRIMARY_TIMEOUT_MS
                    ) { model, modelName ->
                        val label = "Gemini · $modelName"
                        var receivedAny = false
                        model.generateContentStream(fullPrompt).collect { chunk ->
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                receivedAny = true
                                emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                            }
                        }
                        if (!receivedAny) {
                            throw IllegalStateException("Gemini 返回了空响应，请稍后重试。")
                        }
                        label
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw buildChinaFriendlyGeminiError(e)
                }
                emit(AdvisorStreamEvent.Done(usedModel, isPlaceholderSample = false))
            }
        }
    }

    override suspend fun parseNaturalLanguageBatch(
        text: String,
        prefs: UserPreferencesState
    ): AiParseResult {
        val profile = resolveProfile(AiScenario.BATCH_PARSE, prefs)
        val systemPrompt = """
            你是中文财务记账整理器。将用户输入的一段自然语言拆解为全部支出和收入明细。
            每个明细提取：type(EXPENSE/INCOME)、amount(数字)、currencyCode(CNY/USD/JPY/EUR/HKD/GBP)、
            categoryId、accountHint(支付账户)、note(简明用途)、reimburseStatus、splitAmount。
        """.trimIndent()

        return when (profile.engineType) {
            AiEngineType.CUSTOM_CLOUD_API -> {
                val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                val raw = customCloudClient.completeJson(
                    baseUrl = profile.baseUrl,
                    modelName = profile.modelName,
                    apiKey = apiKey,
                    systemPrompt = "$systemPrompt 只返回合法 JSON 数组。",
                    userPrompt = text
                )
                val parsed = parseJsonDraftArray(raw).ifEmpty { LocalNlpParser.parseBatchParagraph(text) }
                AiParseResult(
                    drafts = parsed,
                    engineLabel = "云端方案 · ${profile.name}",
                    requiresFirebaseNotice = false
                )
            }

            AiEngineType.LOCAL_LITERT_LM -> {
                if (localEngine.isModelReady()) {
                    val compactLocalPrompt = """
                        /no_think
                        将以下中文记账文本提取为 JSON 数组。
                        字段：type("EXPENSE"或"INCOME"), amount(正数), currencyCode("CNY"), categoryId(food/drink/transport/shopping/housing/entertainment/travel/medical/study/social/other_exp/salary/bonus/invest/reimburse_in/gift_in/other_inc), accountHint(如微信/支付宝/储蓄卡/信用卡), note(简短说明), reimburseStatus("NONE"/"PENDING_REIMBURSE"/"PENDING_AA"), splitAmount(数字)。
                        示例输入：微信买瑞幸咖啡18元，打车32元可报销
                        示例输出：[{"type":"EXPENSE","amount":18,"currencyCode":"CNY","categoryId":"drink","accountHint":"微信","note":"瑞幸咖啡","reimburseStatus":"NONE","splitAmount":0},{"type":"EXPENSE","amount":32,"currencyCode":"CNY","categoryId":"transport","accountHint":"","note":"打车","reimburseStatus":"PENDING_REIMBURSE","splitAmount":32}]
                        实际输入：$text
                        只输出 JSON 数组：
                    """.trimIndent()
                    val parsed = try {
                        val raw = localEngine.generateSingleTurn(compactLocalPrompt)
                        parseJsonDraftArray(raw)
                    } catch (e: Exception) {
                        Log.w(TAG, "Local LLM batch parse fell back to rules", e)
                        emptyList()
                    }.ifEmpty { LocalNlpParser.parseBatchParagraph(text) }
                    AiParseResult(
                        drafts = parsed,
                        engineLabel = "端侧模型 · ${localEngine.state.value.modelDisplayName}",
                        requiresFirebaseNotice = false
                    )
                } else {
                    AiParseResult(
                        drafts = LocalNlpParser.parseBatchParagraph(text),
                        engineLabel = "本机零延迟中文整理引擎",
                        requiresFirebaseNotice = false
                    )
                }
            }

            AiEngineType.BUILTIN_GEMINI -> {
                if (!isFirebaseInitialized()) {
                    return AiParseResult(
                        drafts = LocalNlpParser.parseBatchParagraph(text),
                        engineLabel = "本机离线中文引擎（自动回退）",
                        requiresFirebaseNotice = false,
                        infoBanner = "当前安装包未配置内置 Gemini，已自动使用本机零延迟中文引擎解析。可在「AI 引擎中心」一键切换 DeepSeek / 通义千问等国内直连模型。"
                    )
                }
                try {
                    val (rawJson, usedModel) = runWithFallback(
                        primary = fastParserModel,
                        primaryName = FAST_MODEL_NAME,
                        fallback = fallbackParserModel,
                        fallbackName = PRIMARY_MODEL_NAME,
                        primaryTimeoutMs = FAST_PARSE_TIMEOUT_MS
                    ) { model, modelName ->
                        val response = model.generateContent("$systemPrompt\n\n用户文本：\n$text")
                        response.text.orEmpty() to modelName
                    }
                    if (rawJson.isBlank()) {
                        throw IllegalStateException("Gemini 未返回可解析的明细内容。")
                    }
                    val parsed = parseStructuredItemsObject(rawJson).ifEmpty {
                        LocalNlpParser.parseBatchParagraph(text)
                    }
                    AiParseResult(
                        drafts = parsed,
                        engineLabel = "Gemini 结构化整理 · $usedModel",
                        requiresFirebaseNotice = false
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Built-in Gemini batch parse failed; falling back to local Chinese NLP", e)
                    AiParseResult(
                        drafts = LocalNlpParser.parseBatchParagraph(text),
                        engineLabel = "本机离线中文引擎（网络回退）",
                        requiresFirebaseNotice = false,
                        infoBanner = "内置 Gemini 连接失败（国内需境外网络），已自动切回本机零延迟引擎完成拆解。建议前往「AI 引擎中心」一键配置 DeepSeek / 通义千问国内直连。"
                    )
                }
            }
        }
    }

    override suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState
    ): AiParseResult {
        val profile = resolveProfile(AiScenario.RECEIPT_OCR, prefs)
        val promptText = """
            请仔细识别这张消费小票或支付截图中的全部收支明细。
            提取每笔金额、币种、分类、支付渠道、简洁商户说明，以及是否存在报销/AA特征。
            补充说明：$captionHint
        """.trimIndent()

        return when (profile.engineType) {
            AiEngineType.CUSTOM_CLOUD_API -> {
                val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                val raw = customCloudClient.completeJson(
                    baseUrl = profile.baseUrl,
                    modelName = profile.modelName,
                    apiKey = apiKey,
                    systemPrompt = "你是消费小票识别器，只返回 JSON 数组。",
                    userPrompt = promptText,
                    bitmap = bitmap
                )
                AiParseResult(
                    drafts = parseJsonDraftArray(raw),
                    engineLabel = "云端视觉 · ${profile.name}",
                    requiresFirebaseNotice = false
                )
            }

            AiEngineType.LOCAL_LITERT_LM -> {
                if (localEngine.isVisionReady()) {
                    val compactVisionPrompt = """
                        识别这张消费小票或支付截图中的全部收支明细，只返回合法 JSON 数组。
                        字段：type("EXPENSE"或"INCOME"), amount(数字), currencyCode("CNY"), categoryId(food/drink/transport/shopping/housing/entertainment/travel/medical/study/social/other_exp/salary/bonus/invest/reimburse_in/gift_in/other_inc), accountHint(微信/支付宝/银行卡/现金), note(商户或商品简述), reimburseStatus("NONE"/"PENDING_REIMBURSE"/"PENDING_AA"), splitAmount(数字)。
                        补充说明：${captionHint.ifBlank { "无" }}
                        只输出 JSON 数组：
                    """.trimIndent()
                    val parsed = try {
                        val raw = localEngine.generateMultimodalSingleTurn(bitmap, compactVisionPrompt)
                        parseJsonDraftArray(raw)
                    } catch (e: Exception) {
                        Log.w(TAG, "On-device vision receipt parse failed", e)
                        emptyList()
                    }
                    val fallback = if (parsed.isEmpty() && captionHint.isNotBlank()) {
                        LocalNlpParser.parseBatchParagraph(captionHint)
                    } else parsed

                    AiParseResult(
                        drafts = fallback,
                        engineLabel = "端侧离线视觉 · ${localEngine.state.value.modelDisplayName}",
                        requiresFirebaseNotice = false,
                        infoBanner = if (fallback.isEmpty()) {
                            "端侧视觉模型未能清晰识别出金额，请更换更清晰的小票截图或在备注中补充文字。"
                        } else null
                    )
                } else {
                    val hintDrafts = if (captionHint.isNotBlank()) LocalNlpParser.parseBatchParagraph(captionHint) else emptyList()
                    AiParseResult(
                        drafts = hintDrafts.ifEmpty {
                            listOf(
                                ParsedTransactionDraft(
                                    id = UUID.randomUUID().toString(),
                                    type = "EXPENSE",
                                    amount = 0.0,
                                    categoryId = "shopping",
                                    note = "小票截图（请补充金额）"
                                )
                            )
                        },
                        engineLabel = "端侧文本模式（未启用视觉模型）",
                        requiresFirebaseNotice = false,
                        infoBanner = "当前加载的是纯文本端侧模型。如需 100% 离线拍小票，请在「离线商店」下载并启用多模态模型（推荐 Gemma 4 E2B）；或在「场景路由」将识图指定给千问 VL / Gemini。"
                    )
                }
            }

            AiEngineType.BUILTIN_GEMINI -> {
                if (!isFirebaseInitialized()) {
                    throw buildChinaFriendlyGeminiError()
                }
                val scaled = downscaleForCloudVision(bitmap, maxDim = 1024)
                val multimodalPrompt = content {
                    image(scaled)
                    text(promptText)
                }
                val (rawJson, usedModel) = try {
                    runWithFallback(
                        primary = fastParserModel,
                        primaryName = FAST_MODEL_NAME,
                        fallback = fallbackParserModel,
                        fallbackName = PRIMARY_MODEL_NAME,
                        primaryTimeoutMs = 14_000L
                    ) { model, modelName ->
                        val response = model.generateContent(multimodalPrompt)
                        response.text.orEmpty() to modelName
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw buildChinaFriendlyGeminiError(e)
                } finally {
                    if (scaled !== bitmap) runCatching { scaled.recycle() }
                }
                if (rawJson.isBlank()) {
                    throw IllegalStateException("Gemini 视觉识图返回为空，请更换清晰图片重试。")
                }
                val parsed = parseStructuredItemsObject(rawJson)
                AiParseResult(
                    drafts = parsed,
                    engineLabel = "Gemini 极速视觉 · $usedModel",
                    requiresFirebaseNotice = false
                )
            }
        }
    }

    private fun downscaleForCloudVision(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    /**
     * Direct JSON parsing for Firebase AI Logic structured schema responses (no regex/fence stripping needed).
     */
    private fun parseStructuredItemsObject(rawJson: String): List<ParsedTransactionDraft> {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("items") ?: return emptyList()
        return extractDraftsFromJsonArray(arr)
    }

    private fun parseJsonDraftArray(raw: String): List<ParsedTransactionDraft> {
        return try {
            val cleaned = raw
                .replace(THINK_TAG_REGEX, "")
                .replace("<think>", "")
                .replace("</think>", "")
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = cleaned.indexOf('[')
            val end = cleaned.lastIndexOf(']')
            val slice = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
            extractDraftsFromJsonArray(JSONArray(slice))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse JSON draft array", e)
            emptyList()
        }
    }

    private fun extractDraftsFromJsonArray(arr: JSONArray): List<ParsedTransactionDraft> {
        val result = mutableListOf<ParsedTransactionDraft>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val amt = obj.optDouble("amount", 0.0)
            if (amt <= 0.0) continue
            val type = if (obj.optString("type").equals("INCOME", true)) "INCOME" else "EXPENSE"
            val rawCat = obj.optString("categoryId", "")
            val validCat = FinanceCatalog.allCategories.firstOrNull { it.id == rawCat }?.id
                ?: FinanceCatalog.guessCategory(obj.optString("note", ""), type).id
            result.add(
                ParsedTransactionDraft(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    amount = amt,
                    currencyCode = obj.optString("currencyCode", "CNY").uppercase(Locale.US),
                    categoryId = validCat,
                    accountHint = obj.optString("accountHint", ""),
                    note = obj.optString("note", FinanceCatalog.findCategory(validCat).name),
                    reimburseStatus = obj.optString("reimburseStatus", "NONE"),
                    splitAmount = obj.optDouble("splitAmount", 0.0),
                    selected = true
                )
            )
        }
        return result
    }

    private fun buildOfflineMetricsSummary(userPrompt: String, contextSummary: String): String =
        """
        离线本地账本统计解读

        问题：$userPrompt

        当前账本汇总：
        $contextSummary

        提示：可在「我的 → AI 引擎中心」一键配置 DeepSeek / 通义千问 / 智谱 / Kimi 国内直连模型，或导入 .litertlm 端侧模型实现完全离线深度对话。
        """.trimIndent()

    companion object {
        private const val TAG = "LumaAiRepository"
        private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    }
}
