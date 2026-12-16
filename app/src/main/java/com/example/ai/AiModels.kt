package com.example.ai

import androidx.compose.runtime.Immutable

enum class AiEngineType {
    BUILTIN_GEMINI,
    CUSTOM_CLOUD_API,
    LOCAL_LITERT_LM
}

enum class AiScenario(val displayName: String, val subtitle: String) {
    ADVISOR("深度财务复盘与对话", "月度消费归因、省钱方案与多轮问答"),
    BATCH_PARSE("一句话与批量自然语言整理", "输入一段流水，自动拆解多笔收支明细"),
    RECEIPT_OCR("消费小票与截图视觉识别", "相册多图或截屏分享，提取实付金额与商户"),
    AUTO_NOTIFY("自动记账通知语义增强", "监听全平台支付通知并提取商户与用途")
}

@Immutable
data class ApiProfile(
    val id: String,
    val name: String,
    val engineType: AiEngineType,
    val baseUrl: String,
    val modelName: String,
    val models: List<String> = emptyList(),
    val visionModels: Set<String> = emptySet(),
    val providerType: String = "custom",
    val sourceTag: String = SOURCE_LOCAL,
    val encryptedApiKey: String = "",
    val enableThinking: Boolean = false,
    val supportsVision: Boolean = false,
    val lastLatencyMs: Long? = null,
    val isBuiltIn: Boolean = false
) {
    /**
     * Normalized deduplicated model list belonging to this single Base URL + API Key provider.
     * Primary [modelName] is always included first when non-blank.
     */
    val effectiveModels: List<String>
        get() = buildList {
            if (modelName.isNotBlank()) add(modelName.trim())
            models.forEach { raw ->
                val clean = raw.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }

    fun modelSupportsVision(targetModel: String): Boolean {
        val clean = targetModel.trim()
        if (clean.isEmpty()) return supportsVision
        if (clean in visionModels) return true
        if (supportsVision && clean == modelName) return true
        return inferModelSupportsVision(clean)
    }

    val hasAnyVisionModel: Boolean
        get() = supportsVision || effectiveModels.any { modelSupportsVision(it) }

    companion object {
        const val BUILTIN_GEMINI_ID = "builtin_gemini_firebase"
        const val LOCAL_LLM_ID = "local_litert_lm"
        const val MLKIT_OFFLINE_OCR_ID = "mlkit_offline_ocr"
        const val CLOUD_POOL_ROUTE_ID = "cloud_model_pool"
        const val LOCAL_MODEL_PREFIX = "local_model::"
        const val CLOUD_MODEL_PREFIX = "cloud_model::"

        const val SOURCE_LOCAL = "local"
        const val SOURCE_APILOT_PICK = "apilot_pick"
        const val SOURCE_APILOT_GATEWAY = "apilot_gateway"
        const val SOURCE_APILOT_JSON = "apilot_json"

        fun localModelProfileId(modelId: String): String = "$LOCAL_MODEL_PREFIX$modelId"

        fun extractLocalModelId(profileId: String): String? =
            if (profileId.startsWith(LOCAL_MODEL_PREFIX)) profileId.removePrefix(LOCAL_MODEL_PREFIX) else null

        fun cloudModelRouteId(profileId: String, modelId: String): String =
            "$CLOUD_MODEL_PREFIX$profileId::$modelId"

        /**
         * Parses `cloud_model::<profileId>::<modelId>`. Preserves colons inside modelId (e.g. `qwen2.5:7b`).
         */
        fun extractCloudModelRoute(routeId: String): Pair<String, String>? {
            if (!routeId.startsWith(CLOUD_MODEL_PREFIX)) return null
            val rest = routeId.removePrefix(CLOUD_MODEL_PREFIX)
            val sep = rest.indexOf("::")
            if (sep <= 0 || sep + 2 >= rest.length) return null
            return rest.substring(0, sep) to rest.substring(sep + 2)
        }

        fun inferModelSupportsVision(modelId: String): Boolean {
            val lower = modelId.lowercase().trim()
            if (lower.isEmpty()) return false
            // Image-generation / embedding / audio / pure-text-only utility models are NOT chat vision models
            if (listOf(
                    "u1.6", "cogview", "cogvideo", "dall-e", "embedding", "rerank", "tts", "whisper",
                    "deepseek-chat", "deepseek-reasoner", "deepseek-r1", "deepseek-v3", "deepseek-flash",
                    "glm-4.5-air", "glm-4-air", "glm-4-flash", "glm-4-plus", "glm-4-long",
                    "legal", "coder", "code"
                ).any { lower.contains(it) }
            ) {
                return false
            }
            // Exact pure-text GLM bases (e.g. glm-4.6, glm-4.5, glm-5, glm-5.3 without 'v')
            if (Regex("""^glm-\d+(?:\.\d+)?(?:-air|-flash|-flashx|-plus|-turbo)?(?::free)?$""").matches(lower)) {
                return false
            }
            return listOf(
                "-vl", "_vl", "vl-", "vision", "omni", "gpt-4o", "gpt-4.1", "gpt-4-turbo",
                "o1", "o3", "o4", "gemini-", "claude-3", "claude-4", "claude-sonnet-4",
                // SenseNova (商汤日日新) multimodal flagship & vision models
                "sensenova-6.8", "sensenova-v6", "sensenova-5.5", "sensechat-vision", "kimi-k2.5",
                // Zhipu AI / BigModel (智谱) GLM-V multimodal vision models
                "glm-5v", "glm-4.6v", "glm-4.5v", "glm-4.1v", "glm-4v",
                // Other mainstream vision models
                "pixtral", "llava", "minicpm-v", "internvl",
                "step-1v", "step-1o", "qvq", "qwen2.5-vl", "qwen3-vl", "qwen-vl",
                "doubao-1-5-vision", "yi-vision", "fastvlm", "smolvlm"
            ).any { lower.contains(it) }
        }
    }
}

@Immutable
data class ScenarioRouting(
    val advisorProfileId: String = ApiProfile.BUILTIN_GEMINI_ID,
    val batchParseProfileId: String = ApiProfile.LOCAL_LLM_ID,
    val receiptOcrProfileId: String = ApiProfile.MLKIT_OFFLINE_OCR_ID,
    val autoNotifyProfileId: String = ApiProfile.LOCAL_LLM_ID
) {
    fun profileIdFor(scenario: AiScenario): String = when (scenario) {
        AiScenario.ADVISOR -> advisorProfileId
        AiScenario.BATCH_PARSE -> batchParseProfileId
        AiScenario.RECEIPT_OCR -> receiptOcrProfileId
        AiScenario.AUTO_NOTIFY -> autoNotifyProfileId
    }
}

enum class CloudPoolStrategy(val label: String, val subtitle: String) {
    FAILOVER("故障自动顺延", "优先调用首位模型，遇到 429 限流、超时或报错时自动切到下一个"),
    ROUND_ROBIN("多模型轮番调用", "支持为每个模型设置连续调用次数，用满次数自动切换下一个，报错仍自动顺延");

    companion object {
        fun fromKey(raw: String?): CloudPoolStrategy =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FAILOVER
    }
}

@Immutable
data class CloudModelPoolConfig(
    val enabled: Boolean = false,
    val strategy: CloudPoolStrategy = CloudPoolStrategy.FAILOVER,
    val routeIds: List<String> = emptyList(),
    val usesPerRoute: Map<String, Int> = emptyMap(),
    val visionOverrides: Map<String, Boolean> = emptyMap()
) {
    fun usesFor(routeId: String): Int = (usesPerRoute[routeId] ?: 1).coerceIn(1, 20)

    fun isVisionFor(routeId: String, profile: ApiProfile?): Boolean {
        visionOverrides[routeId]?.let { return it }
        if (profile != null) {
            return profile.modelSupportsVision(profile.modelName)
        }
        val modelId = ApiProfile.extractCloudModelRoute(routeId)?.second ?: routeId
        return ApiProfile.inferModelSupportsVision(modelId)
    }
}

/**
 * Pure-Kotlin deterministic scheduler for Cloud Multi-Model Failover & Weighted Round-Robin pools.
 * - Supports per-model consecutive-use quotas (`usesPerRoute`, e.g., use Model A 3x then advance to Model B 2x).
 * - Automatically skips pure-text models when `requireVision = true` (strict vision filtering).
 */
object CloudModelPoolScheduler {
    private val roundRobinCursor = java.util.concurrent.atomic.AtomicInteger(0)

    fun resetCursorForTest() {
        roundRobinCursor.set(0)
    }

    fun resolveRouteToProfile(
        routeId: String,
        profiles: List<ApiProfile>,
        pool: CloudModelPoolConfig? = null
    ): ApiProfile? {
        val cloudPair = ApiProfile.extractCloudModelRoute(routeId)
        if (cloudPair != null) {
            val (providerId, modelId) = cloudPair
            val provider = profiles.firstOrNull { it.id == providerId && it.engineType == AiEngineType.CUSTOM_CLOUD_API }
                ?: return null
            val supportsVis = pool?.visionOverrides?.get(routeId) ?: provider.modelSupportsVision(modelId)
            return provider.copy(
                modelName = modelId,
                supportsVision = supportsVis
            )
        }
        val direct = profiles.firstOrNull { it.id == routeId && it.engineType == AiEngineType.CUSTOM_CLOUD_API }
            ?: return null
        val supportsVis = pool?.visionOverrides?.get(routeId) ?: direct.modelSupportsVision(direct.modelName)
        return direct.copy(supportsVision = supportsVis)
    }

    /**
     * Builds the ordered list of cloud models to attempt for a single AI request:
     * - Resolves valid `cloud_model::<providerId>::<modelId>` entries from [pool].
     * - When [requireVision] is true, STRICTLY skips text-only models so vision calls never hit pure-text LLMs.
     * - In `ROUND_ROBIN` mode, expands each candidate by its configured `usesPerRoute` quota (e.g. 3 turns for A,
     *   2 turns for B) so each model runs N times before rotating to the next, while still retaining all other
     *   candidates as the failover tail!
     * - In `FAILOVER` mode, preserves user drag-sorted priority order (putting [primaryProfile] first when supplied).
     */
    fun buildAttemptOrder(
        pool: CloudModelPoolConfig,
        profiles: List<ApiProfile>,
        primaryProfile: ApiProfile? = null,
        requireVision: Boolean = false,
        advanceCursor: Boolean = true,
        strictVisionOnly: Boolean = requireVision
    ): List<ApiProfile> {
        data class WeightedCandidate(
            val routeId: String,
            val profile: ApiProfile,
            val isVision: Boolean,
            val uses: Int
        )

        val resolvedPool = pool.routeIds.mapNotNull { rId ->
            val p = resolveRouteToProfile(rId, profiles, pool) ?: return@mapNotNull null
            val vis = pool.isVisionFor(rId, p)
            WeightedCandidate(
                routeId = rId,
                profile = p.copy(supportsVision = vis),
                isVision = vis,
                uses = pool.usesFor(rId)
            )
        }
        val deduped = LinkedHashMap<String, WeightedCandidate>()

        fun putIfAbsent(cand: WeightedCandidate) {
            val key = "${cand.profile.id}::${cand.profile.modelName.trim()}"
            if (key !in deduped && cand.profile.baseUrl.isNotBlank() && cand.profile.modelName.isNotBlank()) {
                deduped[key] = cand
            }
        }

        fun primaryAsCandidate(p: ApiProfile): WeightedCandidate {
            val rId = ApiProfile.cloudModelRouteId(p.id, p.modelName)
            val vis = pool.isVisionFor(rId, p)
            return WeightedCandidate(
                routeId = rId,
                profile = p.copy(supportsVision = vis),
                isVision = vis,
                uses = pool.usesFor(rId)
            )
        }

        if (pool.strategy == CloudPoolStrategy.ROUND_ROBIN && resolvedPool.isNotEmpty()) {
            resolvedPool.forEach(::putIfAbsent)
            if (primaryProfile != null && primaryProfile.engineType == AiEngineType.CUSTOM_CLOUD_API) {
                putIfAbsent(primaryAsCandidate(primaryProfile))
            }
        } else {
            if (primaryProfile != null && primaryProfile.engineType == AiEngineType.CUSTOM_CLOUD_API) {
                putIfAbsent(primaryAsCandidate(primaryProfile))
            }
            resolvedPool.forEach(::putIfAbsent)
        }

        val ordered = deduped.values.toList()
        if (ordered.isEmpty()) return emptyList()

        val filtered = if (requireVision) {
            val visionOnly = ordered.filter { it.isVision }
            if (strictVisionOnly) {
                visionOnly
            } else if (visionOnly.isNotEmpty()) {
                visionOnly + ordered.filterNot { it.isVision }
            } else {
                ordered
            }
        } else {
            ordered
        }
        if (filtered.isEmpty()) return emptyList()

        if (pool.strategy == CloudPoolStrategy.ROUND_ROBIN && filtered.size > 1) {
            // Build weighted slot table: e.g. [idx 0 x uses0, idx 1 x uses1, ...]
            val slots = ArrayList<Int>()
            filtered.forEachIndexed { candIdx, cand ->
                repeat(cand.uses.coerceIn(1, 20)) {
                    slots.add(candIdx)
                }
            }
            val totalSlots = slots.size.coerceAtLeast(1)
            val step = if (advanceCursor) {
                roundRobinCursor.getAndIncrement() and 0x7FFFFFFF
            } else {
                roundRobinCursor.get() and 0x7FFFFFFF
            }
            val startCandIdx = slots[step % totalSlots]
            val rotated = filtered.drop(startCandIdx) + filtered.take(startCandIdx)
            return rotated.map { it.profile }
        }
        return filtered.map { it.profile }
    }
}

enum class DraftMatchOrigin(val badgeLabel: String) {
    CUSTOM_RULE("自定义规则"),
    LEARNED_MEMORY("自学习记忆"),
    BUILTIN_RULE("内置规则"),
    AI_MODEL("AI 解析")
}

@Immutable
data class ParsedTransactionDraft(
    val id: String,
    val type: String, // "EXPENSE", "INCOME", "TRANSFER", or "REFUND"
    val amount: Double,
    val currencyCode: String = "CNY",
    val categoryId: String,
    val accountHint: String = "",
    val toAccountHint: String = "",
    val note: String,
    val reimburseStatus: String = "NONE",
    val splitAmount: Double = 0.0,
    val aaParticipantCount: Int = 0,
    val tags: List<String> = emptyList(),
    val timestampMillis: Long? = null,
    val dateLabel: String = "",
    val matchOrigin: DraftMatchOrigin = DraftMatchOrigin.BUILTIN_RULE,
    val matchedRuleName: String = "",
    val selected: Boolean = true,
    val isRefundedOrder: Boolean = false,
    val orderNo: String = "",
    val matchedOriginalTxId: Long? = null,
    val refundReason: String = ""
)

@Immutable
data class AiParseResult(
    val drafts: List<ParsedTransactionDraft>,
    val engineLabel: String,
    val requiresFirebaseNotice: Boolean = false,
    val infoBanner: String? = null,
    val usedRuleFirst: Boolean = false,
    val elapsedMs: Long = 0L,
    val rawSourceText: String = ""
)

@Immutable
data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val engineLabel: String = "",
    val isPlaceholderSample: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

enum class AdvisorContextScope(
    val label: String,
    val shortHint: String,
    val detailDescription: String
) {
    CURRENT_CYCLE(
        label = "本周期",
        shortHint = "注入当前周期明细摘要与预算",
        detailDescription = "同步当前账单周期收支摘要、分类预算与主要支出明细，适合精准复盘本月。"
    ),
    FULL_YEAR(
        label = "全年总览",
        shortHint = "注入本年度收支趋势与分类结构",
        detailDescription = "同步本年度各月趋势、全年分类结构与心愿储蓄进度，适合中长期财务规划。"
    ),
    MINIMAL(
        label = "轻量隐私",
        shortHint = "仅注入收支汇总与储蓄率",
        detailDescription = "隐私脱敏模式：仅发送收支总额、储蓄率与分类占比，自动隐去所有商户名、备注及单笔流水。"
    );

    companion object {
        fun fromName(raw: String?): AdvisorContextScope =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CURRENT_CYCLE
    }
}

@Immutable
data class AdvisorChatSession(
    val id: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    val scope: AdvisorContextScope = AdvisorContextScope.CURRENT_CYCLE,
    val messages: List<AiChatMessage> = emptyList()
) {
    companion object {
        const val DEFAULT_TITLE = "新财务对话"
        const val MAX_SESSIONS = 30
        const val MAX_MESSAGES_PER_SESSION = 80

        fun autoTitleFromPrompt(prompt: String): String {
            val cleaned = prompt
                .replace('\n', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isBlank()) return DEFAULT_TITLE
            return if (cleaned.length <= 16) cleaned else cleaned.take(15) + "…"
        }

        fun serializeBundle(activeSessionId: String, sessions: List<AdvisorChatSession>): String {
            val root = org.json.JSONObject()
            root.put("activeSessionId", activeSessionId)
            val arr = org.json.JSONArray()
            sessions.take(MAX_SESSIONS).forEach { s ->
                val sObj = org.json.JSONObject()
                sObj.put("id", s.id)
                sObj.put("title", s.title)
                sObj.put("createdAt", s.createdAt)
                sObj.put("updatedAt", s.updatedAt)
                sObj.put("pinned", s.pinned)
                sObj.put("scope", s.scope.name)
                val msgArr = org.json.JSONArray()
                s.messages.takeLast(MAX_MESSAGES_PER_SESSION).forEach { m ->
                    val mObj = org.json.JSONObject()
                    mObj.put("id", m.id)
                    mObj.put("isUser", m.isUser)
                    mObj.put("text", m.text)
                    mObj.put("engineLabel", m.engineLabel)
                    mObj.put("isPlaceholderSample", m.isPlaceholderSample)
                    mObj.put("timestamp", m.timestamp)
                    msgArr.put(mObj)
                }
                sObj.put("messages", msgArr)
                arr.put(sObj)
            }
            root.put("sessions", arr)
            return root.toString()
        }

        fun deserializeBundle(raw: String?): Pair<String, List<AdvisorChatSession>> {
            if (raw.isNullOrBlank()) return "" to emptyList()
            return runCatching {
                val root = org.json.JSONObject(raw)
                val activeId = root.optString("activeSessionId", "")
                val arr = root.optJSONArray("sessions") ?: org.json.JSONArray()
                val sessions = ArrayList<AdvisorChatSession>(arr.length())
                for (i in 0 until arr.length()) {
                    val sObj = arr.optJSONObject(i) ?: continue
                    val id = sObj.optString("id", "").ifBlank { continue }
                    val msgArr = sObj.optJSONArray("messages") ?: org.json.JSONArray()
                    val msgs = ArrayList<AiChatMessage>(msgArr.length())
                    for (j in 0 until msgArr.length()) {
                        val mObj = msgArr.optJSONObject(j) ?: continue
                        val mId = mObj.optString("id", "").ifBlank { continue }
                        msgs.add(
                            AiChatMessage(
                                id = mId,
                                isUser = mObj.optBoolean("isUser", false),
                                text = mObj.optString("text", ""),
                                engineLabel = mObj.optString("engineLabel", ""),
                                isPlaceholderSample = mObj.optBoolean("isPlaceholderSample", false),
                                timestamp = mObj.optLong("timestamp", System.currentTimeMillis())
                            )
                        )
                    }
                    sessions.add(
                        AdvisorChatSession(
                            id = id,
                            title = sObj.optString("title", DEFAULT_TITLE).ifBlank { DEFAULT_TITLE },
                            createdAt = sObj.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = sObj.optLong("updatedAt", System.currentTimeMillis()),
                            pinned = sObj.optBoolean("pinned", false),
                            scope = AdvisorContextScope.fromName(sObj.optString("scope")),
                            messages = msgs
                        )
                    )
                }
                activeId to sessions
            }.getOrDefault("" to emptyList())
        }
    }
}

@Immutable
data class LocalModelRuntimeState(
    val loadedPath: String = "",
    val modelDisplayName: String = "",
    val useGpu: Boolean = false,
    val supportsVision: Boolean = false,
    val isLoading: Boolean = false,
    val isReady: Boolean = false,
    val isSleeping: Boolean = false,
    val lastSpeedTokPerSec: Float = 0f,
    val statusMessage: String = "未加载本地模型（当前由轻量离线规则引擎零延迟兜底）",
    val error: String? = null
)

enum class BackgroundJobStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED
}

@Immutable
data class BackgroundParseJob(
    val id: String,
    val label: String,
    val kind: String, // "TEXT" or "RECEIPT"
    val status: BackgroundJobStatus = BackgroundJobStatus.QUEUED,
    val resultCount: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
