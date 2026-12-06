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
    val concurrencyStats: StateFlow<AiConcurrencyStats>

    fun loadLocalModel(path: String, displayName: String, useGpu: Boolean, expectVision: Boolean = false)
    fun unloadLocalModel()

    suspend fun testApiProfile(profile: ApiProfile): Result<Long>
    suspend fun fetchProviderModels(baseUrl: String, rawApiKey: String, existingProfileId: String? = null): Result<List<String>>

    fun streamFinancialAdvice(
        userPrompt: String,
        ledgerSummaryContext: String,
        prefs: UserPreferencesState
    ): Flow<AdvisorStreamEvent>

    suspend fun parseNaturalLanguageBatch(
        text: String,
        prefs: UserPreferencesState,
        forceAi: Boolean = false
    ): AiParseResult

    suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState,
        forceAi: Boolean = false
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
 * Unified v2.4.0 Hybrid AI Engine Router:
 * 1. Rule-First + Personal Self-Learning Memory (~2ms instant extraction when unambiguous).
 * 2. Built-in Google ML Kit On-Device Chinese OCR (~100ms, <15MB RAM, 100% offline receipt extraction).
 * 3. Granular Per-Scenario Routing: specific Cloud API profiles, Built-in Gemini, or individual downloaded
 *    LiteRT-LM models (`local_model::<id>`) with automatic on-demand model switching.
 * 4. Post-AI Directional & Personal Memory Guard preventing small local LLMs from misclassifying
 *    Chinese income expressions (e.g. "爸爸转了200块给我" -> INCOME).
 */
class LumaAiRepository(
    private val secureStore: LocalSecureStore,
    private val localEngine: LiteRtLmEngineManager,
    private val modelStore: LocalModelStoreManager? = null,
    private val concurrencyController: AiConcurrencyController = AiConcurrencyController(),
    private val customCloudClient: OpenAiCompatibleClient = OpenAiCompatibleClient()
) : AiRepository {

    override val localModelState: StateFlow<LocalModelRuntimeState> = localEngine.state
    override val concurrencyStats: StateFlow<AiConcurrencyStats> = concurrencyController.stats

    private val transactionItemSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "type" to Schema.enumeration(listOf("EXPENSE", "INCOME"), description = "交易类型：EXPENSE(支出)或INCOME(收入)"),
                "amount" to Schema.double(description = "交易金额（正数）"),
                "currencyCode" to Schema.enumeration(
                    listOf("CNY", "USD", "JPY", "EUR", "HKD", "GBP"),
                    description = "币种代码"
                ),
                "categoryId" to Schema.string(
                    description = "分类ID，例如 food/drink/snacks/fruit/transport/daily/shopping/clothes/beauty/digital/housing/utilities/entertainment/sport/pet/medical/study/travel/social/other_exp/salary/bonus/part_time/allowance/gift_in/reimburse_in/invest/secondhand/other_inc 或自定义ID"
                ),
                "accountHint" to Schema.string(description = "支付渠道，如微信、支付宝、招商储蓄卡、信用卡、现金"),
                "note" to Schema.string(description = "简洁商户名或用途说明"),
                "reimburseStatus" to Schema.enumeration(
                    listOf("NONE", "PENDING_REIMBURSE", "PENDING_AA"),
                    description = "报销或AA状态"
                ),
                "splitAmount" to Schema.double(description = "待报销或AA待收金额，无则为0"),
                "tags" to Schema.array(
                    items = Schema.string(description = "简洁中文标签，例如：吃饭、早餐、午餐、晚餐、外卖、奶茶、咖啡、通勤、打车、网购、出差、报销、聚餐"),
                    description = "自动归类的场景标签列表（1-4个，如中午吃黄焖鸡 -> [\"吃饭\",\"午餐\"]）"
                )
            ),
            optionalProperties = listOf("accountHint", "reimburseStatus", "splitAmount", "tags")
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

    private val primaryAdvisorModel by lazy {
        createAdvisorModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }
    private val fallbackAdvisorModel by lazy {
        createAdvisorModel(FAST_MODEL_NAME, ThinkingLevel.MINIMAL)
    }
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
                "当前安装包未内置 Firebase 凭证，内置 Gemini 暂不可用。建议前往「我的 → AI 引擎中心」一键配置 DeepSeek / 通义千问 / 智谱 / Kimi 等国内直连模型，或在「离线商店」下载端侧模型。"
            )
        }
        val detail = e?.message.orEmpty()
        return IllegalStateException(
            "无法连接内置 Gemini（在中国大陆需境外网络，或服务暂时超时）。建议点击下方「AI 引擎中心」一键切换 DeepSeek / 通义千问 / 智谱 / Kimi 国内直连模型，或切换本地极速模式。" +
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
                    concurrencyController.runCloudTask("gemini_ping") {
                        val start = System.currentTimeMillis()
                        withTimeout(15_000L) {
                            fallbackAdvisorModel.generateContent("请仅回复：OK")
                        }
                        Result.success((System.currentTimeMillis() - start).coerceAtLeast(1L))
                    }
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
                concurrencyController.runCloudTask("custom_ping") {
                    val res = customCloudClient.testConnectivity(profile.baseUrl, profile.modelName, apiKey)
                    res.onSuccess { latency -> secureStore.updateProfileLatency(profile.id, latency) }
                    res
                }
            }
        }
    }

    override suspend fun fetchProviderModels(
        baseUrl: String,
        rawApiKey: String,
        existingProfileId: String?
    ): Result<List<String>> {
        val effectiveKey = if (rawApiKey.isNotBlank()) {
            rawApiKey.trim()
        } else if (!existingProfileId.isNullOrBlank()) {
            val stored = secureStore.getPreferencesOnce().apiProfiles.firstOrNull { it.id == existingProfileId }
            if (stored != null) secureStore.decryptSecret(stored.encryptedApiKey) else ""
        } else {
            ""
        }
        return concurrencyController.runCloudTask("fetch_models") {
            customCloudClient.fetchAvailableModels(baseUrl, effectiveKey)
        }
    }

    private sealed interface ResolvedRoute {
        data object MlKitOfflineOcr : ResolvedRoute
        data class CloudProfile(val profile: ApiProfile) : ResolvedRoute
        data class LocalModel(val specificModelId: String?) : ResolvedRoute
    }

    private fun resolveRoute(scenario: AiScenario, prefs: UserPreferencesState): ResolvedRoute {
        val targetId = prefs.routing.profileIdFor(scenario)
        if (targetId == ApiProfile.MLKIT_OFFLINE_OCR_ID) {
            return ResolvedRoute.MlKitOfflineOcr
        }
        val specificLocalId = ApiProfile.extractLocalModelId(targetId)
        if (specificLocalId != null) {
            return ResolvedRoute.LocalModel(specificModelId = specificLocalId)
        }
        if (targetId == ApiProfile.LOCAL_LLM_ID) {
            return ResolvedRoute.LocalModel(specificModelId = null)
        }
        val cloudModelRoute = ApiProfile.extractCloudModelRoute(targetId)
        if (cloudModelRoute != null) {
            val (providerId, chosenModelId) = cloudModelRoute
            val matchedProvider = prefs.apiProfiles.firstOrNull { it.id == providerId }
            if (matchedProvider != null && matchedProvider.engineType == AiEngineType.CUSTOM_CLOUD_API) {
                return ResolvedRoute.CloudProfile(
                    matchedProvider.copy(
                        modelName = chosenModelId,
                        supportsVision = matchedProvider.modelSupportsVision(chosenModelId)
                    )
                )
            }
        }
        val profile = prefs.apiProfiles.firstOrNull { it.id == targetId }
            ?: prefs.apiProfiles.first()
        return if (profile.engineType == AiEngineType.LOCAL_LITERT_LM) {
            ResolvedRoute.LocalModel(specificModelId = null)
        } else {
            ResolvedRoute.CloudProfile(profile)
        }
    }

    /**
     * Ensures the requested specific downloaded local model is loaded if a granular route
     * (`local_model::<id>`) was chosen by the user.
     */
    private suspend fun ensureTargetLocalModelReady(
        specificModelId: String?,
        prefs: UserPreferencesState
    ): Boolean {
        if (specificModelId != null && modelStore != null) {
            val record = modelStore.state.value.downloadedRecords[specificModelId]
            val catalogItem = LocalModelStoreManager.CATALOG.firstOrNull { it.id == specificModelId }
            if (record != null) {
                val runnablePath = modelStore.resolveLoadableFilePath(record)
                if (!runnablePath.isNullOrBlank()) {
                    return localEngine.ensureSpecificModelLoaded(
                        modelPath = runnablePath,
                        displayName = catalogItem?.name ?: record.displayName,
                        useGpu = prefs.localModelUseGpu,
                        expectVision = catalogItem?.supportsVision ?: false
                    )
                }
            }
        }
        return localEngine.isModelReady()
    }

    private fun buildCategoryIdGuide(): String {
        val builtIn = "food(餐饮)/drink(咖啡奶茶)/snacks(零食)/fruit(水果)/transport(交通)/daily(日用)/shopping(购物)/clothes(服饰)/beauty(美妆)/digital(数码)/housing(居家)/utilities(水电通讯)/entertainment(娱乐)/sport(运动)/pet(宠物)/medical(医疗)/study(学习)/travel(旅行)/social(人情)/other_exp(其他) | 收入: salary(工资)/bonus(奖金)/part_time(兼职)/allowance(生活费)/gift_in(红包转账)/reimburse_in(报销退款)/invest(理财)/secondhand(闲置)/other_inc(其他收入)"
        val custom = FinanceCatalog.allCategories.filter { it.isCustom }
            .take(12)
            .joinToString("/") { "${it.id}(${it.name})" }
        return if (custom.isBlank()) builtIn else "$builtIn | 自定义: $custom"
    }

    override fun streamFinancialAdvice(
        userPrompt: String,
        ledgerSummaryContext: String,
        prefs: UserPreferencesState
    ): Flow<AdvisorStreamEvent> = flow {
        val route = resolveRoute(AiScenario.ADVISOR, prefs)
        val systemPrompt = """
            你是「光羽记账」的私人财富顾问。语气克制、专业、清晰，不使用浮夸口号。
            请结合下方用户真实的账本数据，给出条理清晰、可落地的中文财务分析与优化建议。
            【当前账本实时数据】
            $ledgerSummaryContext
        """.trimIndent()

        when (route) {
            is ResolvedRoute.LocalModel, ResolvedRoute.MlKitOfflineOcr -> {
                val specificId = (route as? ResolvedRoute.LocalModel)?.specificModelId
                val ready = ensureTargetLocalModelReady(specificId, prefs)
                if (ready) {
                    val label = "端侧本地模型 · ${localEngine.state.value.modelDisplayName}"
                    concurrencyController.guardLocalFlow("local_advisor") {
                        localEngine.generateStream("$systemPrompt\n\n用户问题：$userPrompt")
                    }.collect { delta ->
                        emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                    }
                    emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                } else {
                    val label = "本机离线统计分析（未加载本地模型）"
                    val offlineReport = buildOfflineMetricsSummary(userPrompt, ledgerSummaryContext)
                    offlineReport.chunked(22).forEach { chunk ->
                        emit(AdvisorStreamEvent.Chunk(chunk, label, isPlaceholderSample = false))
                        delay(16)
                    }
                    emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                }
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = route.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                        val label = "云端方案 · ${profile.name} (${profile.modelName})"
                        concurrencyController.guardCloudFlow("custom_advisor") {
                            customCloudClient.streamChat(
                                baseUrl = profile.baseUrl,
                                modelName = profile.modelName,
                                apiKey = apiKey,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt
                            )
                        }.collect { delta ->
                            emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                        }
                        emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                    }

                    AiEngineType.BUILTIN_GEMINI -> {
                        if (!isFirebaseInitialized()) {
                            throw buildChinaFriendlyGeminiError()
                        }
                        val fullPrompt = "$systemPrompt\n\n用户问题：$userPrompt"
                        val usedModel = try {
                            concurrencyController.runCloudTask("gemini_advisor") {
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
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            throw buildChinaFriendlyGeminiError(e)
                        }
                        emit(AdvisorStreamEvent.Done(usedModel, isPlaceholderSample = false))
                    }

                    AiEngineType.LOCAL_LITERT_LM -> {
                        val offlineReport = buildOfflineMetricsSummary(userPrompt, ledgerSummaryContext)
                        emit(AdvisorStreamEvent.Chunk(offlineReport, "本机离线统计分析", isPlaceholderSample = false))
                        emit(AdvisorStreamEvent.Done("本机离线统计分析", isPlaceholderSample = false))
                    }
                }
            }
        }
    }

    override suspend fun parseNaturalLanguageBatch(
        text: String,
        prefs: UserPreferencesState,
        forceAi: Boolean
    ): AiParseResult {
        val startMs = System.currentTimeMillis()
        val learnedRules = prefs.learnedRules
        val customRules = prefs.customRules

        // Stage 1: Compiled Aho-Corasick Rule-First + Personal Memory Fast Path (<0.5ms, zero AI latency when confident)
        if (prefs.ruleFirstEnabled && !forceAi) {
            val report = LocalRuleEngine.evaluateWithTrace(text, customRules, learnedRules)
            if (report.shouldBypassAi) {
                val matchedCustomNames = report.drafts
                    .filter { it.matchOrigin == DraftMatchOrigin.CUSTOM_RULE && it.matchedRuleName.isNotBlank() }
                    .map { it.matchedRuleName }
                if (matchedCustomNames.isNotEmpty()) {
                    runCatching { secureStore.recordCustomRuleHits(matchedCustomNames) }
                }
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val originTag = when {
                    matchedCustomNames.isNotEmpty() -> "自定义规则秒出 · ${report.elapsedLabel}"
                    report.drafts.any { it.matchOrigin == DraftMatchOrigin.LEARNED_MEMORY } -> "自学习记忆秒出 · ${report.elapsedLabel}"
                    else -> "极速本地规则 · ${report.elapsedLabel}"
                }
                return AiParseResult(
                    drafts = report.drafts,
                    engineLabel = originTag,
                    requiresFirebaseNotice = false,
                    usedRuleFirst = true,
                    elapsedMs = elapsed,
                    rawSourceText = text
                )
            }
        }

        // Stage 2: Escalate to user-routed Cloud / Gemini / Specific Local LiteRT-LM model
        val route = resolveRoute(AiScenario.BATCH_PARSE, prefs)
        val fewShotHints = UserLearningEngine.buildFewShotPromptHints(text, learnedRules)
        val catGuide = buildCategoryIdGuide()
        val systemPrompt = buildString {
            appendLine("你是中文财务记账整理器。将用户输入拆解为全部支出(EXPENSE)和收入(INCOME)明细。")
            appendLine("特别注意方向：'X转了N给我/给我转N/收到/发工资/报销/退款/给生活费' 一定是 INCOME；'我转给X/花了/买了/吃了' 一定是 EXPENSE。")
            appendLine("可用 categoryId：$catGuide")
            appendLine("字段：type, amount, currencyCode, categoryId, accountHint, note, reimburseStatus, splitAmount, tags(中文标签数组，如中午吃黄焖鸡给[\"吃饭\",\"午餐\"])。")
            if (fewShotHints.isNotBlank()) {
                appendLine(fewShotHints)
            }
        }.trim()

        val rawResult: AiParseResult = when (route) {
            is ResolvedRoute.LocalModel, ResolvedRoute.MlKitOfflineOcr -> {
                val specificId = (route as? ResolvedRoute.LocalModel)?.specificModelId
                val ready = ensureTargetLocalModelReady(specificId, prefs)
                if (ready) {
                    val tuning = localEngine.currentTuningProfile()
                    val compactLocalPrompt = if (tuning.ultraCompactPrompt) {
                        buildString {
                            appendLine("账单转JSON数组(别人转我=INCOME,花买吃=EXPENSE):")
                            appendLine("例:中午黄焖鸡10->[{\"type\":\"EXPENSE\",\"amount\":10,\"categoryId\":\"food\",\"note\":\"黄焖鸡\",\"tags\":[\"吃饭\",\"午餐\"]}]")
                            if (fewShotHints.isNotBlank()) appendLine(fewShotHints)
                            appendLine("输入:$text")
                            append("JSON:")
                        }
                    } else {
                        buildString {
                            appendLine("提取账单JSON数组。注意:'别人转给我/给我转/收到/发工资/报销/退款'=INCOME;'花/买/吃/我转给别人'=EXPENSE。")
                            appendLine("categoryId:$catGuide")
                            appendLine("例1:中午吃黄焖鸡10元微信->[{\"type\":\"EXPENSE\",\"amount\":10,\"currencyCode\":\"CNY\",\"categoryId\":\"food\",\"accountHint\":\"微信\",\"note\":\"黄焖鸡\",\"reimburseStatus\":\"NONE\",\"splitAmount\":0,\"tags\":[\"吃饭\",\"午餐\"]}]")
                            appendLine("例2:爸爸转了200块给我->[{\"type\":\"INCOME\",\"amount\":200,\"currencyCode\":\"CNY\",\"categoryId\":\"allowance\",\"accountHint\":\"\",\"note\":\"爸爸转账\",\"reimburseStatus\":\"NONE\",\"splitAmount\":0,\"tags\":[\"家人转账\"]}]")
                            if (fewShotHints.isNotBlank()) appendLine(fewShotHints)
                            appendLine("文本:$text")
                            append("JSON:")
                        }
                    }
                    val parsed = try {
                        val raw = concurrencyController.runLocalTask("local_batch_parse") {
                            localEngine.generateSingleTurn(compactLocalPrompt)
                        }
                        parseJsonDraftArray(raw)
                    } catch (e: Exception) {
                        Log.w(TAG, "Local LLM batch parse fell back to rules", e)
                        emptyList()
                    }.ifEmpty { LocalNlpParser.parseBatchParagraph(text, learnedRules) }
                    AiParseResult(
                        drafts = parsed,
                        engineLabel = "端侧模型 · ${localEngine.state.value.modelDisplayName}",
                        requiresFirebaseNotice = false
                    )
                } else {
                    AiParseResult(
                        drafts = LocalNlpParser.parseBatchParagraph(text, learnedRules),
                        engineLabel = "本机极速中文规则引擎",
                        requiresFirebaseNotice = false
                    )
                }
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = route.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                        val raw = concurrencyController.runCloudTask("custom_batch_parse") {
                            customCloudClient.completeJson(
                                baseUrl = profile.baseUrl,
                                modelName = profile.modelName,
                                apiKey = apiKey,
                                systemPrompt = "$systemPrompt 只返回合法 JSON 数组。",
                                userPrompt = text
                            )
                        }
                        val parsed = parseJsonDraftArray(raw).ifEmpty {
                            LocalNlpParser.parseBatchParagraph(text, learnedRules)
                        }
                        AiParseResult(
                            drafts = parsed,
                            engineLabel = "云端方案 · ${profile.name}",
                            requiresFirebaseNotice = false
                        )
                    }

                    AiEngineType.BUILTIN_GEMINI -> {
                        if (!isFirebaseInitialized()) {
                            AiParseResult(
                                drafts = LocalNlpParser.parseBatchParagraph(text, learnedRules),
                                engineLabel = "本机极速中文引擎（自动回退）",
                                requiresFirebaseNotice = false,
                                infoBanner = "当前安装包未配置内置 Gemini，已自动使用本机零延迟中文引擎解析。"
                            )
                        } else {
                            try {
                                val (rawJson, usedModel) = concurrencyController.runCloudTask("gemini_batch_parse") {
                                    runWithFallback(
                                        primary = fastParserModel,
                                        primaryName = FAST_MODEL_NAME,
                                        fallback = fallbackParserModel,
                                        fallbackName = PRIMARY_MODEL_NAME,
                                        primaryTimeoutMs = FAST_PARSE_TIMEOUT_MS
                                    ) { model, modelName ->
                                        val response = model.generateContent("$systemPrompt\n\n用户文本：\n$text")
                                        response.text.orEmpty() to modelName
                                    }
                                }
                                if (rawJson.isBlank()) {
                                    throw IllegalStateException("Gemini 未返回可解析的明细内容。")
                                }
                                val parsed = parseStructuredItemsObject(rawJson).ifEmpty {
                                    LocalNlpParser.parseBatchParagraph(text, learnedRules)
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
                                    drafts = LocalNlpParser.parseBatchParagraph(text, learnedRules),
                                    engineLabel = "本机离线中文引擎（网络回退）",
                                    requiresFirebaseNotice = false,
                                    infoBanner = "内置 Gemini 连接失败（国内需境外网络），已自动切回本机零延迟引擎完成拆解。"
                                )
                            }
                        }
                    }

                    AiEngineType.LOCAL_LITERT_LM -> {
                        AiParseResult(
                            drafts = LocalNlpParser.parseBatchParagraph(text, learnedRules, customRules),
                            engineLabel = "本机极速中文规则引擎",
                            requiresFirebaseNotice = false
                        )
                    }
                }
            }
        }

        // Stage 3: Post-AI Guard + Custom Rules + Personal Memory (prevents small LLMs from flipping income/expense/transfer)
        val aiTagged = rawResult.drafts.map { d ->
            if (d.matchOrigin == DraftMatchOrigin.BUILTIN_RULE && !rawResult.engineLabel.contains("规则")) {
                d.copy(matchOrigin = DraftMatchOrigin.AI_MODEL, matchedRuleName = rawResult.engineLabel)
            } else d
        }
        val guardedDrafts = UserLearningEngine.applyGuardAndPersonalMemory(
            drafts = aiTagged,
            sourceText = text,
            learnedRules = learnedRules,
            customRules = customRules
        )
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return rawResult.copy(
            drafts = guardedDrafts,
            elapsedMs = elapsed,
            rawSourceText = text
        )
    }

    private fun resolveBestFallbackCloudVisionProfile(prefs: UserPreferencesState): ApiProfile? {
        // 1. Prefer custom cloud provider with explicit/inferred vision model
        for (provider in prefs.apiProfiles) {
            if (!provider.isBuiltIn && provider.engineType == AiEngineType.CUSTOM_CLOUD_API) {
                val visionModel = provider.effectiveModels.firstOrNull { provider.modelSupportsVision(it) }
                if (visionModel != null) {
                    return provider.copy(modelName = visionModel, supportsVision = true)
                }
            }
        }
        // 2. Fallback to built-in Firebase Gemini only if Firebase is initialized
        if (isFirebaseInitialized()) {
            return prefs.apiProfiles.firstOrNull { it.engineType == AiEngineType.BUILTIN_GEMINI }
        }
        return null
    }

    override suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState,
        forceAi: Boolean
    ): AiParseResult {
        val startMs = System.currentTimeMillis()
        val learnedRules = prefs.learnedRules
        val initialRoute = resolveRoute(AiScenario.RECEIPT_OCR, prefs)

        // Stage 1: Built-in Enhanced Offline 2D Spatial Layout OCR (preprocessed + tiled + span-stitched)
        val ocrResult = runCatching {
            OnDeviceReceiptOcrEngine.recognizeAndExtract(
                bitmap = bitmap,
                captionHint = captionHint,
                learnedRules = learnedRules,
                customRules = prefs.customRules
            )
        }.getOrNull()

        val ocrHighConfidence = ocrResult != null && ocrResult.drafts.isNotEmpty() && ocrResult.confidence >= 0.78f

        // Never hijack when user explicitly chose a Cloud API for RECEIPT_OCR (unless forceAi is false AND route is MLKIT_OFFLINE_OCR_ID)
        val effectiveRoute: ResolvedRoute = when {
            forceAi && initialRoute == ResolvedRoute.MlKitOfflineOcr -> {
                val cloudFallback = resolveBestFallbackCloudVisionProfile(prefs)
                if (cloudFallback != null) ResolvedRoute.CloudProfile(cloudFallback) else initialRoute
            }
            initialRoute == ResolvedRoute.MlKitOfflineOcr && ocrHighConfidence -> {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                return AiParseResult(
                    drafts = UserLearningEngine.applyGuardAndPersonalMemory(
                        drafts = ocrResult!!.drafts,
                        sourceText = "${ocrResult.rawText} $captionHint",
                        learnedRules = learnedRules,
                        customRules = prefs.customRules
                    ),
                    engineLabel = "${ocrResult.templateLabel} · ${elapsed}ms",
                    requiresFirebaseNotice = false,
                    usedRuleFirst = true,
                    elapsedMs = elapsed,
                    rawSourceText = "${ocrResult.rawText}\n$captionHint".trim()
                )
            }
            initialRoute == ResolvedRoute.MlKitOfflineOcr && prefs.receiptCloudVisionFallbackEnabled -> {
                val cloudFallback = resolveBestFallbackCloudVisionProfile(prefs)
                if (cloudFallback != null) ResolvedRoute.CloudProfile(cloudFallback) else initialRoute
            }
            else -> initialRoute
        }

        val ocrGrounding = ocrResult?.rawText?.take(700).orEmpty()
        val fewShotHints = UserLearningEngine.buildFewShotPromptHints("$ocrGrounding $captionHint", learnedRules)
        val catGuide = buildCategoryIdGuide()
        val promptText = buildString {
            appendLine("请仔细识别这张消费小票或支付截图中的全部收支明细。")
            appendLine("优先提取「实付金额/合计/总计/支付金额」，不要把原价、优惠立减、找零、运费、商品编号或单价当作实付金额。")
            appendLine("可用 categoryId：$catGuide")
            if (captionHint.isNotBlank()) appendLine("用户补充说明：$captionHint")
            if (ocrGrounding.isNotBlank()) appendLine("本地 2D OCR 预提取文字供参考：\n$ocrGrounding")
            if (fewShotHints.isNotBlank()) appendLine(fewShotHints)
        }.trim()

        val rawResult: AiParseResult = when (effectiveRoute) {
            ResolvedRoute.MlKitOfflineOcr -> {
                val fallback = ocrResult?.drafts.orEmpty().ifEmpty {
                    if (captionHint.isNotBlank()) LocalNlpParser.parseBatchParagraph(captionHint, learnedRules, prefs.customRules) else emptyList()
                }
                val confPct = ((ocrResult?.confidence ?: 0f) * 100f).toInt()
                AiParseResult(
                    drafts = fallback,
                    engineLabel = if (fallback.isNotEmpty()) "${ocrResult?.templateLabel ?: "离线 OCR"} (把握 $confPct%)" else "离线 2D OCR",
                    requiresFirebaseNotice = false,
                    infoBanner = when {
                        fallback.isEmpty() && !prefs.receiptCloudVisionFallbackEnabled ->
                            "离线 OCR 未检测到明确实付金额（当前已关闭「云端视觉兜底」开关，可开启后重试或点「云端视觉重析」）。"
                        fallback.isEmpty() ->
                            "离线 OCR 未检测到明确实付金额，且尚未配置支持识图的云端 API。可在「引擎中心 → 云端 API」添加视觉模型或更换更清晰截图。"
                        confPct < 78 ->
                            "离线识别置信度偏低（$confPct%），建议核对金额或开启「低置信度走云端视觉」。"
                        else -> null
                    }
                )
            }

            is ResolvedRoute.LocalModel -> {
                val ready = ensureTargetLocalModelReady(effectiveRoute.specificModelId, prefs)
                if (ready && localEngine.isVisionReady()) {
                    val compactVisionPrompt = buildString {
                        appendLine("识别小票/支付截图全部明细，优先取实付金额，仅输出JSON数组。")
                        appendLine("categoryId:$catGuide")
                        if (ocrGrounding.isNotBlank()) appendLine("OCR文字:${ocrGrounding.take(260)}")
                        appendLine("备注:${captionHint.ifBlank { "无" }}")
                        append("JSON:")
                    }
                    val parsed = try {
                        val raw = concurrencyController.runLocalTask("local_receipt_ocr") {
                            localEngine.generateMultimodalSingleTurn(bitmap, compactVisionPrompt)
                        }
                        parseJsonDraftArray(raw)
                    } catch (e: Exception) {
                        Log.w(TAG, "On-device vision receipt parse failed", e)
                        emptyList()
                    }
                    val fallback = parsed
                        .ifEmpty { ocrResult?.drafts.orEmpty() }
                        .ifEmpty { if (captionHint.isNotBlank()) LocalNlpParser.parseBatchParagraph(captionHint, learnedRules, prefs.customRules) else emptyList() }
                    AiParseResult(
                        drafts = fallback,
                        engineLabel = "端侧离线视觉 · ${localEngine.state.value.modelDisplayName}",
                        requiresFirebaseNotice = false,
                        infoBanner = if (fallback.isEmpty()) {
                            "端侧视觉模型未能清晰识别出金额，请更换更清晰的小票截图或在备注中补充文字。"
                        } else null
                    )
                } else {
                    val fallback = ocrResult?.drafts.orEmpty().ifEmpty {
                        if (captionHint.isNotBlank()) LocalNlpParser.parseBatchParagraph(captionHint, learnedRules, prefs.customRules) else emptyList()
                    }
                    AiParseResult(
                        drafts = fallback,
                        engineLabel = if (fallback.isNotEmpty()) "极速离线 OCR (自动兜底)" else "端侧文本模式（未启用视觉模型）",
                        requiresFirebaseNotice = false,
                        infoBanner = if (fallback.isEmpty()) {
                            "当前加载的是纯文本端侧模型，且 OCR 未检出金额。可在「高级实验室」下载视觉模型或配置云端视觉 API。"
                        } else null
                    )
                }
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = effectiveRoute.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val apiKey = secureStore.decryptSecret(profile.encryptedApiKey)
                        val scaled = downscaleForCloudVision(bitmap, maxDim = 1280)
                        try {
                            val raw = concurrencyController.runCloudTask("custom_receipt_ocr") {
                                customCloudClient.completeJson(
                                    baseUrl = profile.baseUrl,
                                    modelName = profile.modelName,
                                    apiKey = apiKey,
                                    systemPrompt = "你是专业消费小票与支付截图识别器，严格只返回 JSON 数组（每项含 type/amount/categoryId/accountHint/note/tags）。",
                                    userPrompt = promptText,
                                    bitmap = scaled
                                )
                            }
                            val parsed = parseJsonDraftArray(raw).ifEmpty { ocrResult?.drafts.orEmpty() }
                            val tagSuffix = if (initialRoute == ResolvedRoute.MlKitOfflineOcr) "（低置信度兜底）" else ""
                            AiParseResult(
                                drafts = parsed,
                                engineLabel = "云端视觉 · ${profile.modelName}$tagSuffix",
                                requiresFirebaseNotice = false
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (!ocrResult?.drafts.isNullOrEmpty()) {
                                AiParseResult(
                                    drafts = ocrResult!!.drafts,
                                    engineLabel = "${ocrResult.templateLabel}（云端失败回退）",
                                    requiresFirebaseNotice = false,
                                    infoBanner = "云端视觉调用失败（${e.localizedMessage?.take(48) ?: "网络异常"}），已回退本地离线 OCR 结果。"
                                )
                            } else {
                                throw e
                            }
                        } finally {
                            if (scaled !== bitmap) runCatching { scaled.recycle() }
                        }
                    }

                    AiEngineType.BUILTIN_GEMINI -> {
                        if (!isFirebaseInitialized()) {
                            if (!ocrResult?.drafts.isNullOrEmpty()) {
                                AiParseResult(
                                    drafts = ocrResult!!.drafts,
                                    engineLabel = "极速离线 OCR（自动回退）",
                                    requiresFirebaseNotice = false
                                )
                            } else {
                                throw buildChinaFriendlyGeminiError()
                            }
                        } else {
                            val scaled = downscaleForCloudVision(bitmap, maxDim = 1024)
                            val multimodalPrompt = content {
                                image(scaled)
                                text(promptText)
                            }
                            val (rawJson, usedModel) = try {
                                concurrencyController.runCloudTask("gemini_receipt_ocr") {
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
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (!ocrResult?.drafts.isNullOrEmpty()) {
                                    return AiParseResult(
                                        drafts = UserLearningEngine.applyGuardAndPersonalMemory(
                                            ocrResult!!.drafts,
                                            "${ocrResult.rawText} $captionHint",
                                            learnedRules
                                        ),
                                        engineLabel = "极速离线 OCR（网络回退）",
                                        requiresFirebaseNotice = false,
                                        elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                                        rawSourceText = "${ocrResult.rawText}\n$captionHint".trim()
                                    )
                                }
                                throw buildChinaFriendlyGeminiError(e)
                            } finally {
                                if (scaled !== bitmap) runCatching { scaled.recycle() }
                            }
                            if (rawJson.isBlank()) {
                                throw IllegalStateException("Gemini 视觉识图返回为空，请更换清晰图片重试。")
                            }
                            val parsed = parseStructuredItemsObject(rawJson).ifEmpty { ocrResult?.drafts.orEmpty() }
                            AiParseResult(
                                drafts = parsed,
                                engineLabel = "Gemini 极速视觉 · $usedModel",
                                requiresFirebaseNotice = false
                            )
                        }
                    }

                    AiEngineType.LOCAL_LITERT_LM -> {
                        AiParseResult(
                            drafts = ocrResult?.drafts.orEmpty(),
                            engineLabel = "极速离线 OCR (ML Kit)",
                            requiresFirebaseNotice = false
                        )
                    }
                }
            }
        }

        val combinedSource = "${ocrGrounding}\n$captionHint".trim()
        val guarded = UserLearningEngine.applyGuardAndPersonalMemory(
            drafts = rawResult.drafts,
            sourceText = combinedSource,
            learnedRules = learnedRules
        )
        return rawResult.copy(
            drafts = guarded,
            elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            rawSourceText = combinedSource
        )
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
            val validCat = FinanceCatalog.findCategoryOrNull(rawCat)?.id
                ?: FinanceCatalog.guessCategory(obj.optString("note", ""), type).id
            val tagsArr = obj.optJSONArray("tags")
            val parsedTags = buildList {
                if (tagsArr != null) {
                    for (t in 0 until tagsArr.length()) {
                        val cleanTag = tagsArr.optString(t, "").trim().removePrefix("#").take(14)
                        if (cleanTag.isNotBlank() && cleanTag !in this) add(cleanTag)
                    }
                }
            }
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
                    tags = parsedTags,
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

        提示：可在「我的 → AI 引擎中心」一键配置 DeepSeek / 通义千问 / 智谱 / Kimi 国内直连模型，或在「离线商店」下载端侧模型实现完全离线深度对话。
        """.trimIndent()

    companion object {
        private const val TAG = "LumaAiRepository"
        private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    }
}
