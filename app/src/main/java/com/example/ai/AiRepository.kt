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
        prefs: UserPreferencesState,
        history: List<AiChatMessage> = emptyList()
    ): Flow<AdvisorStreamEvent>

    suspend fun parseNaturalLanguageBatch(
        text: String,
        prefs: UserPreferencesState,
        forceAi: Boolean = false,
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList(),
        localOnly: Boolean = false
    ): AiParseResult

    suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState,
        forceAi: Boolean = false,
        mode: ReceiptRecognitionMode = ReceiptRecognitionMode.CONFIGURED_ROUTE
    ): AiParseResult
}

enum class ReceiptRecognitionMode(val label: String) {
    FAST_OFFLINE("极速离线识别"),
    CLOUD_VISION("云端视觉精析"),
    CONFIGURED_ROUTE("按预设路由识别")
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
        data object CloudPool : ResolvedRoute
        data class CloudProfile(val profile: ApiProfile) : ResolvedRoute
        data class LocalModel(val specificModelId: String?) : ResolvedRoute
    }

    private fun resolveRoute(scenario: AiScenario, prefs: UserPreferencesState): ResolvedRoute {
        val targetId = prefs.routing.profileIdFor(scenario)
        if (targetId == ApiProfile.MLKIT_OFFLINE_OCR_ID) {
            return ResolvedRoute.MlKitOfflineOcr
        }
        if (targetId == ApiProfile.CLOUD_POOL_ROUTE_ID) {
            return ResolvedRoute.CloudPool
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

    private fun buildCloudCandidates(
        primaryProfile: ApiProfile?,
        prefs: UserPreferencesState,
        requireVision: Boolean,
        explicitPool: Boolean
    ): List<ApiProfile> {
        val pool = prefs.cloudModelPool
        if (explicitPool || (pool.enabled && pool.routeIds.isNotEmpty())) {
            val scheduled = CloudModelPoolScheduler.buildAttemptOrder(
                pool = pool,
                profiles = prefs.apiProfiles,
                primaryProfile = if (explicitPool) null else primaryProfile,
                requireVision = requireVision,
                advanceCursor = true,
                strictVisionOnly = requireVision
            )
            if (scheduled.isNotEmpty()) return scheduled
            // If strict vision filtering skipped every pure-text model in the pool, do NOT send images to text-only models!
            if (explicitPool && requireVision) return emptyList()
        }
        if (primaryProfile != null && primaryProfile.engineType == AiEngineType.CUSTOM_CLOUD_API) {
            return listOf(primaryProfile)
        }
        // Fallback when user explicitly routed to CloudPool before adding items: use configured custom cloud APIs
        val allCustom = prefs.apiProfiles
            .filter { !it.isBuiltIn && it.engineType == AiEngineType.CUSTOM_CLOUD_API && it.baseUrl.isNotBlank() }
        return if (requireVision) {
            allCustom.filter { it.modelSupportsVision(it.modelName) }
        } else {
            allCustom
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
        prefs: UserPreferencesState,
        history: List<AiChatMessage>
    ): Flow<AdvisorStreamEvent> = flow {
        val route = resolveRoute(AiScenario.ADVISOR, prefs)
        val recentHistory = history.filter { it.text.isNotBlank() }.takeLast(12)
        val systemPrompt = """
            你是「文文拾光 (ww.folio)」的私人财务顾问。语气克制、专业、敏锐且有温度，不使用浮夸口号。
            请结合下方用户真实的账本实时数据与历史对话上下文，给出数据驱动、条理清晰、可落地的中文财务分析与行动建议。
            排版与输出规范：
            1. 支持并使用规范的 Markdown 排版（小标题、加粗关键数字、分点清单、引用提示块）。
            2. 当涉及消费结构对比、预算分配、存钱测算、买前冷静评估或优化方案对比时，优先使用标准 Markdown 表格（| 列1 | 列2 | 列3 |）直观呈现。
            3. 回答先给核心结论，再用数据支撑，最后给 2-3 条立刻能执行的建议。
            【当前账本实时数据】
            $ledgerSummaryContext
        """.trimIndent()

        fun buildTranscriptPrompt(): String = buildString {
            append(systemPrompt)
            if (recentHistory.isNotEmpty()) {
                append("\n\n【历史对话上下文（请保持记忆与连贯性）】\n")
                recentHistory.forEach { turn ->
                    append(if (turn.isUser) "用户：" else "顾问：")
                    append(turn.text.take(1600))
                    append('\n')
                }
            }
            append("\n【本轮用户提问】\n")
            append(userPrompt)
        }

        when (route) {
            is ResolvedRoute.LocalModel, ResolvedRoute.MlKitOfflineOcr -> {
                val specificId = (route as? ResolvedRoute.LocalModel)?.specificModelId
                val ready = ensureTargetLocalModelReady(specificId, prefs)
                if (ready) {
                    val label = "端侧本地模型 · ${localEngine.state.value.modelDisplayName}"
                    concurrencyController.guardLocalFlow("local_advisor") {
                        localEngine.generateStream(buildTranscriptPrompt())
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

            is ResolvedRoute.CloudPool -> {
                val candidates = buildCloudCandidates(null, prefs, requireVision = false, explicitPool = true)
                if (candidates.isEmpty()) {
                    throw IllegalStateException("多模型轮询池暂未配置可用云端模型，请先在「AI 引擎中心」添加云端 API 并加入模型池。")
                }
                var lastErr: Exception? = null
                var succeeded = false
                val strategyTag = if (prefs.cloudModelPool.strategy == CloudPoolStrategy.ROUND_ROBIN) "轮询" else "顺延"
                for ((idx, candidate) in candidates.withIndex()) {
                    val apiKey = secureStore.decryptSecret(candidate.encryptedApiKey)
                    val failoverSuffix = if (idx > 0) " · 自动顺延#${idx + 1}" else " · $strategyTag"
                    val label = "云端多模型池 · ${candidate.name} (${candidate.modelName})$failoverSuffix"
                    var emittedAny = false
                    try {
                        concurrencyController.guardCloudFlow("pool_advisor") {
                            customCloudClient.streamChat(
                                baseUrl = candidate.baseUrl,
                                modelName = candidate.modelName,
                                apiKey = apiKey,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                                history = recentHistory
                            )
                        }.collect { delta ->
                            emittedAny = true
                            emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                        }
                        if (!emittedAny) throw IllegalStateException("${candidate.modelName} 返回空内容")
                        emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                        succeeded = true
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Pool advisor candidate ${candidate.modelName} failed (#${idx + 1}): ${e.message}")
                        lastErr = e
                        if (emittedAny) throw e
                    }
                }
                if (!succeeded) throw (lastErr ?: IllegalStateException("云端模型池所有候选模型均调用失败。"))
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = route.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val candidates = buildCloudCandidates(profile, prefs, requireVision = false, explicitPool = false)
                        var lastErr: Exception? = null
                        var succeeded = false
                        for ((idx, candidate) in candidates.withIndex()) {
                            val apiKey = secureStore.decryptSecret(candidate.encryptedApiKey)
                            val suffix = if (idx > 0) " · 故障顺延#${idx + 1}" else ""
                            val label = "云端方案 · ${candidate.name} (${candidate.modelName})$suffix"
                            var emittedAny = false
                            try {
                                concurrencyController.guardCloudFlow("custom_advisor") {
                                    customCloudClient.streamChat(
                                        baseUrl = candidate.baseUrl,
                                        modelName = candidate.modelName,
                                        apiKey = apiKey,
                                        systemPrompt = systemPrompt,
                                        userPrompt = userPrompt,
                                        history = recentHistory
                                    )
                                }.collect { delta ->
                                    emittedAny = true
                                    emit(AdvisorStreamEvent.Chunk(delta, label, isPlaceholderSample = false))
                                }
                                if (!emittedAny) throw IllegalStateException("${candidate.modelName} 返回空内容")
                                emit(AdvisorStreamEvent.Done(label, isPlaceholderSample = false))
                                succeeded = true
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Cloud advisor candidate ${candidate.modelName} failed (#${idx + 1}): ${e.message}")
                                lastErr = e
                                if (emittedAny || idx == candidates.lastIndex) throw e
                            }
                        }
                        if (!succeeded) throw (lastErr ?: IllegalStateException("云端模型调用失败。"))
                    }

                    AiEngineType.BUILTIN_GEMINI -> {
                        if (!isFirebaseInitialized()) {
                            throw buildChinaFriendlyGeminiError()
                        }
                        val fullPrompt = buildTranscriptPrompt()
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
        forceAi: Boolean,
        knownAccountNames: List<String>,
        knownTags: List<String>,
        localOnly: Boolean
    ): AiParseResult {
        val startMs = System.currentTimeMillis()
        val learnedRules = prefs.learnedRules
        val customRules = prefs.customRules

        // Explicit 1-Tap Local Text Engine Fast Path (<1ms, zero network, recognizes accounts/polarity/#tags)
        if (localOnly) {
            val report = LocalRuleEngine.evaluateWithTrace(
                rawInput = text,
                customRules = customRules,
                learnedRules = learnedRules,
                knownAccountNames = knownAccountNames,
                knownTags = knownTags
            )
            val matchedCustomNames = report.drafts
                .filter { it.matchOrigin == DraftMatchOrigin.CUSTOM_RULE && it.matchedRuleName.isNotBlank() }
                .map { it.matchedRuleName }
            if (matchedCustomNames.isNotEmpty()) {
                runCatching { secureStore.recordCustomRuleHits(matchedCustomNames) }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return AiParseResult(
                drafts = report.drafts,
                engineLabel = "本地文字引擎极速整理 · ${report.elapsedLabel}",
                requiresFirebaseNotice = false,
                usedRuleFirst = true,
                elapsedMs = elapsed,
                rawSourceText = text
            )
        }

        // Stage 1: Compiled Aho-Corasick Rule-First + Personal Memory Fast Path (<0.5ms, zero AI latency when confident)
        if (prefs.ruleFirstEnabled && !forceAi) {
            val report = LocalRuleEngine.evaluateWithTrace(
                rawInput = text,
                customRules = customRules,
                learnedRules = learnedRules,
                knownAccountNames = knownAccountNames,
                knownTags = knownTags
            )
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
        val accountsGuide = knownAccountNames.filter { it.isNotBlank() }.distinct().take(12).joinToString("、")
        val tagsGuide = knownTags.filter { it.isNotBlank() }.distinct().take(16).joinToString("、")
        val systemPrompt = buildString {
            appendLine("你是中文财务记账整理器。将用户输入拆解为全部支出(EXPENSE)、收入(INCOME)、退款(REFUND)或内部划转(TRANSFER)明细。")
            appendLine("特别注意方向：'微信收入/支付宝到账/收款/X转了N给我/发工资/报销/兼职/副业' 一定是 INCOME；'微信花了/微信支出/我转给X/买了/吃了/扣款' 一定是 EXPENSE；明确退货退款用 REFUND。")
            appendLine("标题规范（极其重要）：note 必须是 2-6 字极简核心物品或事项标题（例如“棉鞋”、“晚餐”、“买菜”、“瑞幸咖啡”），严禁照抄整句，严禁在 note 中残留“我在/拼多多/淘宝/用微信支付/花了/买了/块钱”等废话；消费平台（如拼多多/淘宝/美团/抖音）与场景（如购物/服饰/买菜/晚餐）放入 tags，付款方式（如微信/支付宝/美团月付）放入 accountHint。")
            appendLine("示例：'拼多多用微信支付买了双棉鞋，11.95元' -> note='棉鞋', categoryId='clothes', accountHint='微信', tags=['拼多多','网购','购物','服饰']")
            appendLine("可用 categoryId：$catGuide")
            if (accountsGuide.isNotBlank()) {
                appendLine("用户已有账户名称（优先原样填入 accountHint）：$accountsGuide")
            }
            if (tagsGuide.isNotBlank()) {
                appendLine("用户常用标签（如匹配或用户输入了 #标签 / 标签：xxx 请务必放入 tags 数组）：$tagsGuide")
            }
            appendLine("字段：type, amount, currencyCode, categoryId, accountHint, note(2-6字极简核心标题), reimburseStatus, splitAmount, tags(中文标签数组)。")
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
                            appendLine("账单转JSON数组(note只写2-6字核心词,勿抄原句;别人转我/收入=INCOME,花买吃=EXPENSE):")
                            appendLine("例1:拼多多用微信支付买了双棉鞋11.95元->[{\"type\":\"EXPENSE\",\"amount\":11.95,\"categoryId\":\"clothes\",\"accountHint\":\"微信\",\"note\":\"棉鞋\",\"tags\":[\"拼多多\",\"网购\",\"服饰\"]}]")
                            appendLine("例2:微信花了10买黄焖鸡#午餐->[{\"type\":\"EXPENSE\",\"amount\":10,\"categoryId\":\"food\",\"accountHint\":\"微信\",\"note\":\"黄焖鸡\",\"tags\":[\"午餐\",\"吃饭\"]}]")
                            if (accountsGuide.isNotBlank()) appendLine("账户:$accountsGuide")
                            if (fewShotHints.isNotBlank()) appendLine(fewShotHints)
                            appendLine("输入:$text")
                            append("JSON:")
                        }
                    } else {
                        buildString {
                            appendLine("提取账单JSON数组。note必须是2-6字极简标题(如棉鞋/晚餐/买菜)，严禁照抄原句；平台和品类放到tags，付款渠道放到accountHint。")
                            appendLine("categoryId:$catGuide")
                            if (accountsGuide.isNotBlank()) appendLine("用户账户:$accountsGuide")
                            if (tagsGuide.isNotBlank()) appendLine("常用标签:$tagsGuide")
                            appendLine("例1:拼多多用微信支付买了双棉鞋11.95元->[{\"type\":\"EXPENSE\",\"amount\":11.95,\"currencyCode\":\"CNY\",\"categoryId\":\"clothes\",\"accountHint\":\"微信\",\"note\":\"棉鞋\",\"reimburseStatus\":\"NONE\",\"splitAmount\":0,\"tags\":[\"拼多多\",\"网购\",\"服饰\"]}]")
                            appendLine("例2:美团月付23块钱买了晚饭->[{\"type\":\"EXPENSE\",\"amount\":23,\"currencyCode\":\"CNY\",\"categoryId\":\"food\",\"accountHint\":\"美团月付\",\"note\":\"晚饭\",\"reimburseStatus\":\"NONE\",\"splitAmount\":0,\"tags\":[\"美团\",\"吃饭\",\"晚餐\"]}]")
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
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Local LLM batch parse fell back to rules", e)
                        emptyList()
                    }.ifEmpty {
                        LocalNlpParser.parseBatchParagraph(
                            rawInput = text,
                            learnedRules = learnedRules,
                            customRules = customRules,
                            knownAccountNames = knownAccountNames,
                            knownTags = knownTags
                        )
                    }
                    AiParseResult(
                        drafts = parsed,
                        engineLabel = "端侧模型 · ${localEngine.state.value.modelDisplayName}",
                        requiresFirebaseNotice = false
                    )
                } else {
                    AiParseResult(
                        drafts = LocalNlpParser.parseBatchParagraph(
                            rawInput = text,
                            learnedRules = learnedRules,
                            customRules = customRules,
                            knownAccountNames = knownAccountNames,
                            knownTags = knownTags
                        ),
                        engineLabel = "本机极速中文规则引擎",
                        requiresFirebaseNotice = false
                    )
                }
            }

            is ResolvedRoute.CloudPool -> {
                val candidates = buildCloudCandidates(null, prefs, requireVision = false, explicitPool = true)
                runCloudBatchCandidates(
                    candidates = candidates,
                    systemPrompt = systemPrompt,
                    text = text,
                    learnedRules = learnedRules,
                    customRules = customRules,
                    knownAccountNames = knownAccountNames,
                    knownTags = knownTags,
                    poolLabelPrefix = "云端多模型池"
                )
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = route.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val candidates = buildCloudCandidates(profile, prefs, requireVision = false, explicitPool = false)
                        runCloudBatchCandidates(
                            candidates = candidates,
                            systemPrompt = systemPrompt,
                            text = text,
                            learnedRules = learnedRules,
                            customRules = customRules,
                            knownAccountNames = knownAccountNames,
                            knownTags = knownTags,
                            poolLabelPrefix = "云端方案"
                        )
                    }

                    AiEngineType.BUILTIN_GEMINI -> {
                        if (!isFirebaseInitialized()) {
                            AiParseResult(
                                drafts = LocalNlpParser.parseBatchParagraph(
                                    rawInput = text,
                                    learnedRules = learnedRules,
                                    customRules = customRules,
                                    knownAccountNames = knownAccountNames,
                                    knownTags = knownTags
                                ),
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
                                    LocalNlpParser.parseBatchParagraph(
                                        rawInput = text,
                                        learnedRules = learnedRules,
                                        customRules = customRules,
                                        knownAccountNames = knownAccountNames,
                                        knownTags = knownTags
                                    )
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
                                    drafts = LocalNlpParser.parseBatchParagraph(
                                        rawInput = text,
                                        learnedRules = learnedRules,
                                        customRules = customRules,
                                        knownAccountNames = knownAccountNames,
                                        knownTags = knownTags
                                    ),
                                    engineLabel = "本机离线中文引擎（网络回退）",
                                    requiresFirebaseNotice = false,
                                    infoBanner = "内置 Gemini 连接失败（国内需境外网络），已自动切回本机零延迟引擎完成拆解。"
                                )
                            }
                        }
                    }

                    AiEngineType.LOCAL_LITERT_LM -> {
                        AiParseResult(
                            drafts = LocalNlpParser.parseBatchParagraph(
                                rawInput = text,
                                learnedRules = learnedRules,
                                customRules = customRules,
                                knownAccountNames = knownAccountNames,
                                knownTags = knownTags
                            ),
                            engineLabel = "本机极速中文规则引擎",
                            requiresFirebaseNotice = false
                        )
                    }
                }
            }
        }

        // Stage 3: Post-AI Guard + Custom Rules + Personal Memory + Explicit #Tags & Known User Tags
        val aiTagged = rawResult.drafts.map { d ->
            if (d.matchOrigin == DraftMatchOrigin.BUILTIN_RULE && !rawResult.engineLabel.contains("规则")) {
                d.copy(matchOrigin = DraftMatchOrigin.AI_MODEL, matchedRuleName = rawResult.engineLabel)
            } else d
        }
        val guardedDrafts = UserLearningEngine.applyGuardAndPersonalMemory(
            drafts = aiTagged,
            sourceText = text,
            learnedRules = learnedRules,
            customRules = customRules,
            knownUserTags = knownTags
        )
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return rawResult.copy(
            drafts = guardedDrafts,
            elapsedMs = elapsed,
            rawSourceText = text
        )
    }

    private fun resolveBestFallbackCloudVisionProfile(prefs: UserPreferencesState): ApiProfile? {
        // 1. Prefer custom cloud provider with explicit/inferred vision model (Qwen-VL, GLM-4V, Doubao-Vision, GPT-4o, Gemini, etc.)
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

    private fun resolveBestFallbackCloudTextProfile(prefs: UserPreferencesState): ApiProfile? {
        return prefs.apiProfiles.firstOrNull {
            !it.isBuiltIn && it.engineType == AiEngineType.CUSTOM_CLOUD_API && it.baseUrl.isNotBlank()
        }
    }

    override suspend fun parseReceiptImage(
        bitmap: Bitmap,
        captionHint: String,
        prefs: UserPreferencesState,
        forceAi: Boolean,
        mode: ReceiptRecognitionMode
    ): AiParseResult {
        val startMs = System.currentTimeMillis()
        val learnedRules = prefs.learnedRules
        val initialRoute = resolveRoute(AiScenario.RECEIPT_OCR, prefs)

        // Stage 1: Built-in Enhanced Offline 2D Spatial Layout OCR (runs in ~120ms for instant grounding & offline fallback)
        val ocrResult = runCatching {
            OnDeviceReceiptOcrEngine.recognizeAndExtract(
                bitmap = bitmap,
                captionHint = captionHint,
                learnedRules = learnedRules,
                customRules = prefs.customRules
            )
        }.getOrNull()

        val ocrGrounding = ocrResult?.rawText?.take(1400).orEmpty()

        // 3-Tier Smart Vision Routing with explicit user override support (Screenshot Share Quick Picker):
        // - FAST_OFFLINE: force 0-network local PP-OCRv5 / 2D Spatial OCR
        // - CLOUD_VISION: force Cloud Vision / Multi-Model Pool
        // - CONFIGURED_ROUTE: follow ScenarioRouting.RECEIPT_OCR + smart fallback
        val effectiveForceAi = forceAi || mode == ReceiptRecognitionMode.CLOUD_VISION
        val shouldPreferCloud = mode != ReceiptRecognitionMode.FAST_OFFLINE &&
            (effectiveForceAi || prefs.receiptCloudVisionFallbackEnabled)
        val fallbackVisionProfile = if (shouldPreferCloud) resolveBestFallbackCloudVisionProfile(prefs) else null
        val fallbackTextProfile = if (shouldPreferCloud && fallbackVisionProfile == null && ocrGrounding.length >= 6) {
            resolveBestFallbackCloudTextProfile(prefs)
        } else null

        var useHybridTextOnlyLlm = false
        val effectiveRoute: ResolvedRoute = when {
            mode == ReceiptRecognitionMode.FAST_OFFLINE -> ResolvedRoute.MlKitOfflineOcr
            mode == ReceiptRecognitionMode.CLOUD_VISION && initialRoute == ResolvedRoute.MlKitOfflineOcr && fallbackVisionProfile != null -> {
                ResolvedRoute.CloudProfile(fallbackVisionProfile)
            }
            mode == ReceiptRecognitionMode.CLOUD_VISION && initialRoute == ResolvedRoute.MlKitOfflineOcr && fallbackTextProfile != null -> {
                useHybridTextOnlyLlm = true
                ResolvedRoute.CloudProfile(fallbackTextProfile)
            }
            initialRoute is ResolvedRoute.CloudProfile -> {
                val p = initialRoute.profile
                if (p.engineType == AiEngineType.CUSTOM_CLOUD_API && !p.modelSupportsVision(p.modelName)) {
                    useHybridTextOnlyLlm = true
                }
                initialRoute
            }
            initialRoute == ResolvedRoute.MlKitOfflineOcr && fallbackVisionProfile != null -> {
                ResolvedRoute.CloudProfile(fallbackVisionProfile)
            }
            initialRoute == ResolvedRoute.MlKitOfflineOcr && fallbackTextProfile != null -> {
                useHybridTextOnlyLlm = true
                ResolvedRoute.CloudProfile(fallbackTextProfile)
            }
            else -> initialRoute
        }

        val fewShotHints = UserLearningEngine.buildFewShotPromptHints("$ocrGrounding $captionHint", learnedRules)
        val catGuide = buildCategoryIdGuide()
        val promptText = CloudReceiptEnhancer.buildReceiptUserPrompt(
            catGuide = catGuide,
            captionHint = captionHint,
            ocrGrounding = ocrGrounding,
            fewShotHints = fewShotHints,
            isTextOnlyHybrid = useHybridTextOnlyLlm
        )

        val rawResult: AiParseResult = when (effectiveRoute) {
            ResolvedRoute.MlKitOfflineOcr -> {
                val fallback = ocrResult?.drafts.orEmpty().ifEmpty {
                    if (captionHint.isNotBlank()) LocalNlpParser.parseBatchParagraph(captionHint, learnedRules, prefs.customRules) else emptyList()
                }
                val confPct = ((ocrResult?.confidence ?: 0f) * 100f).toInt()
                AiParseResult(
                    drafts = fallback,
                    engineLabel = if (fallback.isNotEmpty()) "${ocrResult?.templateLabel ?: "离线 2D OCR"} (把握 $confPct%)" else "离线 2D OCR",
                    requiresFirebaseNotice = false,
                    infoBanner = when {
                        fallback.isEmpty() && !prefs.receiptCloudVisionFallbackEnabled ->
                            "离线 OCR 未检测到明确实付金额。建议开启「智能云端识图增强」并配置 Qwen2.5-VL / GLM-4V / DeepSeek 等云端模型。"
                        fallback.isEmpty() ->
                            "离线 OCR 未检测到明确实付金额，且尚未配置云端 API。可在「引擎中心 → 云端 API」添加视觉或大模型（推荐阿里百炼 Qwen2.5-VL / 智谱 GLM-4V-Flash / 硅基流动）。"
                        confPct < 78 ->
                            "纯离线识别把握度 $confPct%，如需更高准确率可在「引擎中心」接入云端视觉或大模型并开启「智能云端识图增强」。"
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

            is ResolvedRoute.CloudPool -> {
                val candidates = buildCloudCandidates(null, prefs, requireVision = true, explicitPool = true)
                runCloudReceiptCandidates(
                    candidates = candidates,
                    bitmap = bitmap,
                    catGuide = catGuide,
                    captionHint = captionHint,
                    ocrGrounding = ocrGrounding,
                    fewShotHints = fewShotHints,
                    ocrResult = ocrResult
                )
            }

            is ResolvedRoute.CloudProfile -> {
                val profile = effectiveRoute.profile
                when (profile.engineType) {
                    AiEngineType.CUSTOM_CLOUD_API -> {
                        val candidates = buildCloudCandidates(profile, prefs, requireVision = !useHybridTextOnlyLlm, explicitPool = false)
                        runCloudReceiptCandidates(
                            candidates = candidates,
                            bitmap = bitmap,
                            catGuide = catGuide,
                            captionHint = captionHint,
                            ocrGrounding = ocrGrounding,
                            fewShotHints = fewShotHints,
                            ocrResult = ocrResult
                        )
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
                            val scaled = downscaleForCloudVision(bitmap, maxWidth = 1280, maxHeight = 2048)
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

    private suspend fun runCloudBatchCandidates(
        candidates: List<ApiProfile>,
        systemPrompt: String,
        text: String,
        learnedRules: List<LearnedCorrectionRule>,
        customRules: List<CustomLocalRule>,
        knownAccountNames: List<String>,
        knownTags: List<String>,
        poolLabelPrefix: String
    ): AiParseResult {
        if (candidates.isEmpty()) {
            return AiParseResult(
                drafts = LocalNlpParser.parseBatchParagraph(
                    rawInput = text,
                    learnedRules = learnedRules,
                    customRules = customRules,
                    knownAccountNames = knownAccountNames,
                    knownTags = knownTags
                ),
                engineLabel = "本机极速中文引擎（未配置云端模型）",
                requiresFirebaseNotice = false,
                infoBanner = "模型池暂未添加可用云端模型，已自动使用本机零延迟中文引擎解析。"
            )
        }
        var lastError: Exception? = null
        val failedNames = mutableListOf<String>()
        for ((idx, candidate) in candidates.withIndex()) {
            val apiKey = secureStore.decryptSecret(candidate.encryptedApiKey)
            try {
                val raw = concurrencyController.runCloudTask("custom_batch_parse") {
                    customCloudClient.completeJson(
                        baseUrl = candidate.baseUrl,
                        modelName = candidate.modelName,
                        apiKey = apiKey,
                        systemPrompt = "$systemPrompt 只返回合法 JSON 数组。",
                        userPrompt = text
                    )
                }
                val parsed = parseJsonDraftArray(raw)
                if (parsed.isNotEmpty() || idx == candidates.lastIndex) {
                    val finalDrafts = parsed.ifEmpty {
                        LocalNlpParser.parseBatchParagraph(
                            rawInput = text,
                            learnedRules = learnedRules,
                            customRules = customRules,
                            knownAccountNames = knownAccountNames,
                            knownTags = knownTags
                        )
                    }
                    val suffix = if (idx > 0) " · 顺延#${idx + 1}" else ""
                    return AiParseResult(
                        drafts = finalDrafts,
                        engineLabel = "$poolLabelPrefix · ${candidate.name} (${candidate.modelName})$suffix",
                        requiresFirebaseNotice = false,
                        infoBanner = if (failedNames.isNotEmpty()) {
                            "前序模型（${failedNames.joinToString(" / ")}）调用受限或超时，已自动顺延至 ${candidate.modelName} 完成整理。"
                        } else null
                    )
                }
                failedNames += candidate.modelName
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cloud batch candidate ${candidate.modelName} failed (#${idx + 1}): ${e.message}")
                lastError = e
                failedNames += candidate.modelName
            }
        }
        val fallbackDrafts = LocalNlpParser.parseBatchParagraph(
            rawInput = text,
            learnedRules = learnedRules,
            customRules = customRules,
            knownAccountNames = knownAccountNames,
            knownTags = knownTags
        )
        return if (fallbackDrafts.isNotEmpty()) {
            AiParseResult(
                drafts = fallbackDrafts,
                engineLabel = "本机极速中文引擎（云端顺延回退）",
                requiresFirebaseNotice = false,
                infoBanner = "云端候选模型均调用失败（${lastError?.localizedMessage?.take(56) ?: "网络或限流"}），已自动切回本机零延迟中文引擎。"
            )
        } else {
            throw (lastError ?: IllegalStateException("云端模型池所有模型调用失败"))
        }
    }

    private suspend fun runCloudReceiptCandidates(
        candidates: List<ApiProfile>,
        bitmap: Bitmap,
        catGuide: String,
        captionHint: String,
        ocrGrounding: String,
        fewShotHints: String,
        ocrResult: ReceiptOcrExtraction?
    ): AiParseResult {
        if (candidates.isEmpty()) {
            return AiParseResult(
                drafts = ocrResult?.drafts.orEmpty(),
                engineLabel = "${ocrResult?.templateLabel ?: "离线 2D OCR"}（已跳过纯文本模型）",
                requiresFirebaseNotice = false,
                infoBanner = "模型池内暂未包含视觉多模态模型（视觉识别已自动跳过纯文本模型），已使用离线 2D OCR 完成识别。"
            )
        }
        var scaled: Bitmap? = null
        var lastError: Exception? = null
        val failedNames = mutableListOf<String>()
        try {
            for ((idx, candidate) in candidates.withIndex()) {
                val isVision = candidate.modelSupportsVision(candidate.modelName)
                val useHybrid = !isVision
                if (useHybrid && ocrGrounding.length < 4 && idx < candidates.lastIndex) {
                    continue
                }
                val imgForCall = if (!useHybrid) {
                    if (scaled == null) scaled = downscaleForCloudVision(bitmap, maxWidth = 1280, maxHeight = 2560)
                    scaled
                } else null
                val promptForCandidate = CloudReceiptEnhancer.buildReceiptUserPrompt(
                    catGuide = catGuide,
                    captionHint = captionHint,
                    ocrGrounding = ocrGrounding,
                    fewShotHints = fewShotHints,
                    isTextOnlyHybrid = useHybrid
                )
                val apiKey = secureStore.decryptSecret(candidate.encryptedApiKey)
                try {
                    val raw = concurrencyController.runCloudTask("custom_receipt_ocr") {
                        customCloudClient.completeJson(
                            baseUrl = candidate.baseUrl,
                            modelName = candidate.modelName,
                            apiKey = apiKey,
                            systemPrompt = CloudReceiptEnhancer.RECEIPT_SYSTEM_PROMPT,
                            userPrompt = promptForCandidate,
                            bitmap = imgForCall
                        )
                    }
                    val parsed = CloudReceiptEnhancer.parseCloudDraftsJson(raw)
                    if (parsed.isNotEmpty() || idx == candidates.lastIndex) {
                        val finalDrafts = parsed.ifEmpty { ocrResult?.drafts.orEmpty() }
                        val modeTag = if (useHybrid) "2D OCR + 云端大模型" else "云端高清视觉"
                        val suffix = if (idx > 0) " · 顺延#${idx + 1}" else ""
                        return AiParseResult(
                            drafts = finalDrafts,
                            engineLabel = "$modeTag · ${candidate.modelName}$suffix",
                            requiresFirebaseNotice = false,
                            infoBanner = if (failedNames.isNotEmpty()) {
                                "前序模型（${failedNames.joinToString(" / ")}）调用受限，已自动顺延至 ${candidate.modelName} 完成识图。"
                            } else null
                        )
                    }
                    failedNames += candidate.modelName
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Cloud receipt candidate ${candidate.modelName} failed (#${idx + 1}): ${e.message}")
                    lastError = e
                    failedNames += candidate.modelName
                }
            }
            if (!ocrResult?.drafts.isNullOrEmpty()) {
                return AiParseResult(
                    drafts = ocrResult!!.drafts,
                    engineLabel = "${ocrResult.templateLabel}（云端顺延回退）",
                    requiresFirebaseNotice = false,
                    infoBanner = "云端识图候选模型均失败（${lastError?.localizedMessage?.take(52) ?: "网络异常"}），已回退本地离线 OCR 结果。"
                )
            }
            throw (lastError ?: IllegalStateException("云端识图候选模型全部调用失败"))
        } finally {
            val s = scaled
            if (s != null && s !== bitmap) runCatching { s.recycle() }
        }
    }

    private fun downscaleForCloudVision(bitmap: Bitmap, maxWidth: Int = 1280, maxHeight: Int = 2560): Bitmap {
        val scaleW = maxWidth.toFloat() / bitmap.width.coerceAtLeast(1)
        val scaleH = maxHeight.toFloat() / bitmap.height.coerceAtLeast(1)
        val scale = minOf(1f, scaleW, scaleH)
        if (scale >= 0.99f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun parseStructuredItemsObject(rawJson: String): List<ParsedTransactionDraft> =
        CloudReceiptEnhancer.parseCloudDraftsJson(rawJson)

    private fun parseJsonDraftArray(raw: String): List<ParsedTransactionDraft> =
        CloudReceiptEnhancer.parseCloudDraftsJson(raw)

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
