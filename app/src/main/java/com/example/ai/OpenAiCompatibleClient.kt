package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class CloudProviderFamily {
    SENSENOVA,
    DEEPSEEK,
    ZHIPU,
    GENERIC_OPENAI
}

enum class CloudTaskKind {
    PING,
    STRUCTURED_JSON,
    STREAM_CHAT
}

/**
 * Pure-Kotlin rate-limit & quota classifier for SenseNova (商汤日日新), DeepSeek, Zhipu, and OpenAI gateways.
 * Distinguishes transient concurrency / RPM HTTP 429 (retryable!) from hard quota exhaustion (stop retrying immediately).
 */
object CloudRateLimitClassifier {

    private val HARD_QUOTA_MARKERS = listOf(
        "free_quota_exhausted",
        "insufficient_quota",
        "quota_exceeded",
        "exceeded your current quota",
        "insufficient_balance",
        "account_balance_not_enough",
        "balance is insufficient",
        "余额不足",
        "额度已用完",
        "免费额度"
    )

    fun isHardQuotaExhausted(body: String): Boolean {
        val lower = body.lowercase(Locale.US)
        return HARD_QUOTA_MARKERS.any { lower.contains(it) }
    }

    fun isTransientRetryable(code: Int, body: String): Boolean {
        if (code == 429) return !isHardQuotaExhausted(body)
        return code == 503 || code == 504 || code == 529
    }

    fun parseRetryAfterMs(headerValue: String?): Long? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        raw.toDoubleOrNull()?.let { seconds ->
            return (seconds * 1000.0).toLong().coerceIn(400L, 12_000L)
        }
        return null
    }

    fun computeBackoffMs(attemptIndex: Int, retryAfterHeader: String?): Long {
        parseRetryAfterMs(retryAfterHeader)?.let { return it }
        val base = when (attemptIndex) {
            0 -> 1200L
            1 -> 2800L
            else -> 4500L
        }
        val jitter = Random.nextLong(150L, 520L)
        return base + jitter
    }

    fun resolveSenseNovaFallbackModel(family: CloudProviderFamily, modelName: String): String? {
        if (family != CloudProviderFamily.SENSENOVA) return null
        val lower = modelName.trim().lowercase(Locale.US)
        return if (lower == "sensenova-6.8-flash") "sensenova-6.8-flash-lite" else null
    }

    fun formatFriendlyHttpError(family: CloudProviderFamily, code: Int, body: String): String {
        val compact = body.replace("\n", " ").trim().take(160)
        return when {
            code == 429 && isHardQuotaExhausted(body) -> {
                if (family == CloudProviderFamily.SENSENOVA) {
                    "商汤 Token Plan 周期额度已达上限 (HTTP 429)：请等待 5 小时滚动额度重置，或一键切换到 DeepSeek / 智谱 / 本地文字引擎"
                } else {
                    "云端账户额度不足或已耗尽 (HTTP 429)：请检查余额或切换其他模型（$compact）"
                }
            }
            code == 429 -> {
                if (family == CloudProviderFamily.SENSENOVA) {
                    "商汤日日新并发/频率限流 (HTTP 429)：已自动串行退避重试，请稍候 2 秒再试，或切换至 sensenova-6.8-flash-lite / 其他服务商"
                } else {
                    "云端 API 触发限流 (HTTP 429)：请稍候再试或切换模型（$compact）"
                }
            }
            code == 401 || code == 403 -> "API Key 鉴权失败 (HTTP $code)：请检查密钥是否有效或是否具备该模型权限"
            code == 404 -> "模型 ID 或接口地址不存在 (HTTP 404)：请核对 Base URL 与模型名称"
            code >= 500 -> "云端服务暂时繁忙 (HTTP $code)：已自动重试，请稍后再试或切回本地引擎"
            else -> "云端 API 请求失败 (HTTP $code): $compact"
        }
    }
}

/**
 * Pure-Kotlin official-doc-aligned request parameter tuner for SenseNova (商汤日日新),
 * DeepSeek Official (`api.deepseek.com`), Zhipu AI / BigModel (`open.bigmodel.cn`),
 * and all OpenAI-compatible gateways.
 */
object ProviderModelProfileTuner {

    fun detectProviderFamily(baseUrl: String, modelName: String): CloudProviderFamily {
        val url = baseUrl.lowercase(Locale.US)
        val m = modelName.lowercase(Locale.US)
        return when {
            url.contains("sensenova.cn") || m.startsWith("sensenova-") -> CloudProviderFamily.SENSENOVA
            url.contains("bigmodel.cn") || url.contains("zhipuai") || m.startsWith("glm-") -> CloudProviderFamily.ZHIPU
            url.contains("deepseek.com") || m.startsWith("deepseek-") -> CloudProviderFamily.DEEPSEEK
            else -> CloudProviderFamily.GENERIC_OPENAI
        }
    }

    fun isMandatoryThinkingModel(modelName: String, family: CloudProviderFamily): Boolean {
        val m = modelName.lowercase(Locale.US)
        return when {
            m == "sensenova-6.8-flash" || (m.startsWith("sensenova-6.8-flash") && !m.contains("lite")) -> true
            m.startsWith("glm-5.4") || m.startsWith("glm-5.3") -> true
            m.contains("deepseek-reasoner") || m.contains("deepseek-r1") -> true
            else -> false
        }
    }

    fun supportsOptionalThinkingDisable(modelName: String, family: CloudProviderFamily): Boolean {
        val m = modelName.lowercase(Locale.US)
        return when {
            m.contains("sensenova-6.8-flash-lite") -> true
            m.contains("deepseek-flash") -> true
            m.contains("kimi-k3") -> true
            m.startsWith("glm-5v") || m.startsWith("glm-4.7") || m.startsWith("glm-4.6") || m.startsWith("glm-4.5") -> true
            else -> false
        }
    }

    fun shouldOmitImageDetailField(baseUrl: String, modelName: String): Boolean {
        val family = detectProviderFamily(baseUrl, modelName)
        val m = modelName.lowercase(Locale.US)
        return family == CloudProviderFamily.SENSENOVA ||
            family == CloudProviderFamily.ZHIPU ||
            m.contains("kimi-k3") ||
            m.contains("deepseek-flash")
    }

    fun buildRequestBody(
        baseUrl: String,
        modelName: String,
        messages: JSONArray,
        taskKind: CloudTaskKind,
        stream: Boolean = false
    ): JSONObject {
        val family = detectProviderFamily(baseUrl, modelName)
        val m = modelName.lowercase(Locale.US)
        val isKimiK3 = m.contains("kimi-k3")
        val isDeepSeekReasoner = m.contains("deepseek-reasoner") || m.contains("deepseek-r1")
        val isGlm = m.startsWith("glm-") || family == CloudProviderFamily.ZHIPU
        val mandatoryThinking = isMandatoryThinkingModel(modelName, family)
        val optionalDisable = supportsOptionalThinkingDisable(modelName, family)

        return JSONObject().apply {
            put("model", modelName.trim())
            if (stream) put("stream", true)
            put("messages", messages)

            val tokenBudget = when (taskKind) {
                CloudTaskKind.PING -> if (mandatoryThinking) 256 else 32
                CloudTaskKind.STRUCTURED_JSON -> when {
                    isDeepSeekReasoner -> 6144
                    mandatoryThinking -> 4096
                    else -> 2048
                }
                CloudTaskKind.STREAM_CHAT -> when {
                    isDeepSeekReasoner -> 6144
                    mandatoryThinking -> 4096
                    else -> 2048
                }
            }

            if (isKimiK3) {
                put("max_completion_tokens", tokenBudget)
                put("temperature", 1.0)
                put("top_p", 0.95)
            } else {
                put("max_tokens", tokenBudget)
            }

            if (!isKimiK3 && !isDeepSeekReasoner && taskKind != CloudTaskKind.PING) {
                when {
                    isGlm -> {
                        if (taskKind == CloudTaskKind.STRUCTURED_JSON) {
                            put("do_sample", false)
                            put("temperature", 0.15)
                        } else {
                            put("temperature", 0.65)
                        }
                    }
                    family == CloudProviderFamily.SENSENOVA -> {
                        put("temperature", if (taskKind == CloudTaskKind.STRUCTURED_JSON) 0.15 else 0.7)
                    }
                    family == CloudProviderFamily.DEEPSEEK -> {
                        put("temperature", if (taskKind == CloudTaskKind.STRUCTURED_JSON) 0.0 else 0.7)
                    }
                    else -> {
                        if (taskKind == CloudTaskKind.STRUCTURED_JSON) {
                            put("temperature", 0.0)
                        }
                    }
                }
            }

            when {
                mandatoryThinking && !isDeepSeekReasoner -> {
                    put("thinking", JSONObject().put("type", "enabled"))
                    if (family == CloudProviderFamily.SENSENOVA || isGlm) {
                        put(
                            "reasoning_effort",
                            when (taskKind) {
                                CloudTaskKind.PING -> "low"
                                CloudTaskKind.STRUCTURED_JSON -> "low"
                                CloudTaskKind.STREAM_CHAT -> "medium"
                            }
                        )
                    }
                }
                optionalDisable && taskKind != CloudTaskKind.STREAM_CHAT -> {
                    put("thinking", JSONObject().put("type", "disabled"))
                    if (family == CloudProviderFamily.SENSENOVA) {
                        put("reasoning_effort", "none")
                    }
                }
            }
        }
    }

    fun buildMinimalFallbackBody(
        modelName: String,
        messages: JSONArray,
        taskKind: CloudTaskKind,
        stream: Boolean = false
    ): JSONObject = JSONObject().apply {
        put("model", modelName.trim())
        if (stream) put("stream", true)
        put("max_tokens", if (taskKind == CloudTaskKind.PING) 64 else 4096)
        put("messages", messages)
    }
}

/**
 * Real OpenAI-compatible HTTP client tuned for SenseNova (商汤日日新), DeepSeek,
 * Zhipu AI / BigModel (智谱), Qwen/DashScope, Kimi, SiliconFlow, OpenRouter, and custom proxies.
 *
 * Includes per-provider concurrency throttling (strict 1-in-flight serialization + 350ms pacing for SenseNova),
 * automatic Retry-After + jittered backoff on transient HTTP 429/503/504, and automatic fallback from
 * `sensenova-6.8-flash` to `sensenova-6.8-flash-lite` on transient overload.
 */
class OpenAiCompatibleClient {

    private val client = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun semaphoreFor(family: CloudProviderFamily): Semaphore = when (family) {
        CloudProviderFamily.SENSENOVA -> senseNovaSemaphore
        CloudProviderFamily.ZHIPU -> zhipuSemaphore
        CloudProviderFamily.DEEPSEEK -> deepSeekSemaphore
        CloudProviderFamily.GENERIC_OPENAI -> genericSemaphore
    }

    private suspend fun paceSenseNovaIfNeeded(family: CloudProviderFamily) {
        if (family != CloudProviderFamily.SENSENOVA) return
        val now = System.currentTimeMillis()
        val prev = lastSenseNovaRequestAt.get()
        val elapsed = now - prev
        if (prev > 0L && elapsed in 0 until SENSENOVA_MIN_GAP_MS) {
            delay(SENSENOVA_MIN_GAP_MS - elapsed)
        }
        lastSenseNovaRequestAt.set(System.currentTimeMillis())
    }

    internal fun resolveChatEndpoint(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed
            trimmed.endsWith("/openai") -> "$trimmed/chat/completions"
            VERSIONED_BASE_REGEX.matches(trimmed) -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    internal fun resolveModelsEndpoint(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed.removeSuffix("/chat/completions") + "/models"
            trimmed.endsWith("/models") -> trimmed
            trimmed.endsWith("/openai") -> "$trimmed/models"
            VERSIONED_BASE_REGEX.matches(trimmed) -> "$trimmed/models"
            else -> "$trimmed/v1/models"
        }
    }

    companion object {
        private val VERSIONED_BASE_REGEX = Regex(".*/v\\d+(?:beta)?(?:/openai)?$", RegexOption.IGNORE_CASE)
        private const val SENSENOVA_MIN_GAP_MS = 380L
        private const val MAX_TRANSIENT_RETRIES = 2

        // Shared process-wide per-provider concurrency guards to prevent SenseNova Token Plan burst 429s
        private val senseNovaSemaphore = Semaphore(1)
        private val zhipuSemaphore = Semaphore(2)
        private val deepSeekSemaphore = Semaphore(3)
        private val genericSemaphore = Semaphore(3)
        private val lastSenseNovaRequestAt = AtomicLong(0L)

        fun isSafeHttpBaseUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.length > 512) return false
            val lower = trimmed.lowercase(Locale.US)
            if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
            if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return false
            return true
        }

        fun resolveModelsEndpointUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return when {
                trimmed.endsWith("/chat/completions") -> trimmed.removeSuffix("/chat/completions") + "/models"
                trimmed.endsWith("/models") -> trimmed
                trimmed.endsWith("/openai") -> "$trimmed/models"
                VERSIONED_BASE_REGEX.matches(trimmed) -> "$trimmed/models"
                else -> "$trimmed/v1/models"
            }
        }

        fun parseModelsWithVisionJson(rawBody: String): Pair<List<String>, Set<String>> {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return emptyList<String>() to emptySet()
            val results = LinkedHashSet<String>()
            val detectedVision = LinkedHashSet<String>()

            fun inspectObj(obj: JSONObject) {
                val id = obj.optString("id")
                    .ifBlank { obj.optString("name") }
                    .ifBlank { obj.optString("model") }
                    .trim()
                    .removePrefix("models/")
                if (id.isBlank()) return
                results.add(id)
                val modalities = obj.optJSONArray("input_modalities") ?: obj.optJSONArray("modalities")
                var hasImageModality = false
                if (modalities != null) {
                    for (mIdx in 0 until modalities.length()) {
                        val mod = modalities.optString(mIdx, "").lowercase(Locale.US)
                        if (mod == "image" || mod == "vision") {
                            hasImageModality = true
                            break
                        }
                    }
                }
                if (hasImageModality || ApiProfile.inferModelSupportsVision(id)) {
                    detectedVision.add(id)
                }
            }

            runCatching {
                if (trimmed.startsWith("[")) {
                    val arr = JSONArray(trimmed)
                    for (i in 0 until arr.length()) {
                        when (val item = arr.opt(i)) {
                            is String -> {
                                val id = item.trim().removePrefix("models/")
                                if (id.isNotBlank()) {
                                    results.add(id)
                                    if (ApiProfile.inferModelSupportsVision(id)) detectedVision.add(id)
                                }
                            }
                            is JSONObject -> inspectObj(item)
                        }
                    }
                } else {
                    val root = JSONObject(trimmed)
                    val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            when (val item = arr.opt(i)) {
                                is String -> {
                                    val id = item.trim().removePrefix("models/")
                                    if (id.isNotBlank()) {
                                        results.add(id)
                                        if (ApiProfile.inferModelSupportsVision(id)) detectedVision.add(id)
                                    }
                                }
                                is JSONObject -> inspectObj(item)
                            }
                        }
                    }
                }
            }

            val lowPriorityTokens = listOf(
                "embedding", "embed", "rerank", "tts", "whisper", "dall-e",
                "moderation", "bge-", "speech", "sensenova-u1", "cogview", "cogvideo"
            )
            val sorted = results.toList().sortedWith(
                compareBy<String> { id ->
                    val lower = id.lowercase(Locale.US)
                    if (lowPriorityTokens.any { lower.contains(it) }) 1 else 0
                }.thenBy { it.lowercase(Locale.US) }
            )
            return sorted to detectedVision
        }

        fun parseModelsListJson(rawBody: String): List<String> =
            parseModelsWithVisionJson(rawBody).first

        fun extractMessageContent(rawResponseJson: String): String {
            val root = JSONObject(rawResponseJson)
            val choices = root.optJSONArray("choices") ?: return ""
            if (choices.length() == 0) return ""
            val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return ""

            val rawContent = message.opt("content")
            val directText = when (rawContent) {
                is String -> rawContent.trim()
                is JSONArray -> buildString {
                    for (i in 0 until rawContent.length()) {
                        val part = rawContent.optJSONObject(i) ?: continue
                        val t = part.optString("text", "")
                        if (t.isNotBlank()) append(t)
                    }
                }.trim()
                else -> ""
            }
            if (directText.isNotBlank()) return directText

            val reasoning = message.optString("reasoning", "")
                .ifBlank { message.optString("reasoning_content", "") }
                .trim()
            if (reasoning.contains("[") && reasoning.contains("]")) {
                return reasoning
            }
            return ""
        }
    }

    suspend fun fetchAvailableModels(baseUrl: String, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                if (!isSafeHttpBaseUrl(baseUrl)) {
                    return@withContext Result.failure(IllegalArgumentException("Base URL 必须以 http:// 或 https:// 开头"))
                }
                val endpoint = resolveModelsEndpoint(baseUrl)
                val reqBuilder = Request.Builder()
                    .url(endpoint)
                    .get()
                    .header("Accept", "application/json")
                if (apiKey.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val family = ProviderModelProfileTuner.detectProviderFamily(baseUrl, "")
                        return@withContext Result.failure(
                            RuntimeException(CloudRateLimitClassifier.formatFriendlyHttpError(family, resp.code, body))
                        )
                    }
                    val models = parseModelsListJson(body)
                    if (models.isEmpty()) {
                        Result.failure(RuntimeException("接口连接成功，但未返回可用模型 ID，请手动输入模型名"))
                    } else {
                        Result.success(models)
                    }
                }
            } catch (e: Exception) {
                Result.failure(RuntimeException("拉取模型失败：${e.localizedMessage ?: "网络不可达"}"))
            }
        }

    suspend fun testConnectivity(baseUrl: String, modelName: String, apiKey: String): Result<Long> =
        withContext(Dispatchers.IO) {
            try {
                if (!isSafeHttpBaseUrl(baseUrl) || modelName.isBlank()) {
                    return@withContext Result.failure(IllegalArgumentException("请填写合法的 Base URL（http/https）和模型名称"))
                }
                val family = ProviderModelProfileTuner.detectProviderFamily(baseUrl, modelName)
                val start = System.currentTimeMillis()
                val messages = JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", "hi")
                    })
                }
                val primaryBody = ProviderModelProfileTuner.buildRequestBody(
                    baseUrl = baseUrl,
                    modelName = modelName,
                    messages = messages,
                    taskKind = CloudTaskKind.PING,
                    stream = false
                )
                var outcome = executePostWithRetry(baseUrl, apiKey, primaryBody, family)
                if (!outcome.isSuccess && outcome.code == 400) {
                    val fallbackBody = ProviderModelProfileTuner.buildMinimalFallbackBody(
                        modelName = modelName,
                        messages = messages,
                        taskKind = CloudTaskKind.PING,
                        stream = false
                    )
                    outcome = executePostWithRetry(baseUrl, apiKey, fallbackBody, family)
                }
                if (outcome.isSuccess) {
                    return@withContext Result.success((System.currentTimeMillis() - start).coerceAtLeast(1L))
                }
                Result.failure(
                    RuntimeException(
                        CloudRateLimitClassifier.formatFriendlyHttpError(family, outcome.code, outcome.body)
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun streamChat(
        baseUrl: String,
        modelName: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        history: List<AiChatMessage> = emptyList()
    ): Flow<String> = flow {
        val family = ProviderModelProfileTuner.detectProviderFamily(baseUrl, modelName)
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            history
                .filter { it.text.isNotBlank() }
                .takeLast(12)
                .forEach { turn ->
                    put(JSONObject().apply {
                        put("role", if (turn.isUser) "user" else "assistant")
                        put("content", turn.text.take(2400))
                    })
                }
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }
        val bodyJson = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = modelName,
            messages = messages,
            taskKind = CloudTaskKind.STREAM_CHAT,
            stream = true
        )

        fun buildRequest(payload: JSONObject): Request {
            val reqBuilder = Request.Builder()
                .url(resolveChatEndpoint(baseUrl))
                .post(payload.toString().toRequestBody(jsonMediaType))
            if (apiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
            }
            return reqBuilder.build()
        }

        semaphoreFor(family).withPermit {
            var activePayload = bodyJson
            var attempt = 0
            var response: okhttp3.Response? = null

            while (true) {
                paceSenseNovaIfNeeded(family)
                val resp = client.newCall(buildRequest(activePayload)).execute()
                if (resp.isSuccessful) {
                    response = resp
                    break
                }
                val errBody = resp.body?.string().orEmpty()
                val retryAfter = resp.header("Retry-After")
                val code = resp.code
                resp.close()

                if (code == 400 && activePayload === bodyJson) {
                    activePayload = ProviderModelProfileTuner.buildMinimalFallbackBody(
                        modelName = modelName,
                        messages = messages,
                        taskKind = CloudTaskKind.STREAM_CHAT,
                        stream = true
                    )
                    continue
                }
                if (CloudRateLimitClassifier.isTransientRetryable(code, errBody) && attempt < MAX_TRANSIENT_RETRIES) {
                    delay(CloudRateLimitClassifier.computeBackoffMs(attempt, retryAfter))
                    attempt++
                    continue
                }
                throw RuntimeException(CloudRateLimitClassifier.formatFriendlyHttpError(family, code, errBody))
            }

            response!!.use { resp ->
                val source = resp.body?.source() ?: throw RuntimeException("云端 API 返回空响应")
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (line.startsWith("data:")) {
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isBlank()) continue
                        try {
                            val chunk = JSONObject(data)
                            val choices = chunk.optJSONArray("choices") ?: continue
                            if (choices.length() == 0) continue
                            val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue
                            val content = delta.optString("content", "")
                            if (content.isNotEmpty()) emit(content)
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun completeJson(
        baseUrl: String,
        modelName: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        bitmap: Bitmap? = null
    ): String = withContext(Dispatchers.IO) {
        val family = ProviderModelProfileTuner.detectProviderFamily(baseUrl, modelName)
        val omitDetail = ProviderModelProfileTuner.shouldOmitImageDetailField(baseUrl, modelName)
        val userMessage = JSONObject().apply {
            put("role", "user")
            if (bitmap != null) {
                val b64 = encodeBitmap(bitmap)
                put("content", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", userPrompt)
                    })
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply {
                            put("url", "data:image/jpeg;base64,$b64")
                            if (!omitDetail) {
                                put("detail", "high")
                            }
                        })
                    })
                })
            } else {
                put("content", userPrompt)
            }
        }
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(userMessage)
        }
        val tunedBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = modelName,
            messages = messages,
            taskKind = CloudTaskKind.STRUCTURED_JSON,
            stream = false
        )

        var res = executePostWithRetry(baseUrl, apiKey, tunedBody, family)
        if (!res.isSuccess && res.code == 400) {
            val minimalBody = ProviderModelProfileTuner.buildMinimalFallbackBody(
                modelName = modelName,
                messages = messages,
                taskKind = CloudTaskKind.STRUCTURED_JSON,
                stream = false
            )
            res = executePostWithRetry(baseUrl, apiKey, minimalBody, family)
        }
        // SenseNova transient 429 auto-degrade: sensenova-6.8-flash -> sensenova-6.8-flash-lite
        if (!res.isSuccess && res.code == 429 && !CloudRateLimitClassifier.isHardQuotaExhausted(res.body)) {
            val liteModel = CloudRateLimitClassifier.resolveSenseNovaFallbackModel(family, modelName)
            if (liteModel != null) {
                val liteBody = ProviderModelProfileTuner.buildRequestBody(
                    baseUrl = baseUrl,
                    modelName = liteModel,
                    messages = messages,
                    taskKind = CloudTaskKind.STRUCTURED_JSON,
                    stream = false
                )
                val liteRes = executePostWithRetry(baseUrl, apiKey, liteBody, family, maxRetries = 1)
                if (liteRes.isSuccess) {
                    return@withContext extractMessageContent(liteRes.body)
                }
            }
        }
        if (!res.isSuccess) {
            throw RuntimeException(CloudRateLimitClassifier.formatFriendlyHttpError(family, res.code, res.body))
        }
        extractMessageContent(res.body)
    }

    private data class HttpPostOutcome(
        val isSuccess: Boolean,
        val code: Int,
        val body: String,
        val retryAfterHeader: String? = null
    )

    private suspend fun executePostWithRetry(
        baseUrl: String,
        apiKey: String,
        payload: JSONObject,
        family: CloudProviderFamily,
        maxRetries: Int = MAX_TRANSIENT_RETRIES
    ): HttpPostOutcome {
        return semaphoreFor(family).withPermit {
            var attempt = 0
            while (true) {
                paceSenseNovaIfNeeded(family)
                val outcome = executePostRaw(baseUrl, apiKey, payload)
                if (outcome.isSuccess) return@withPermit outcome
                if (CloudRateLimitClassifier.isTransientRetryable(outcome.code, outcome.body) && attempt < maxRetries) {
                    delay(CloudRateLimitClassifier.computeBackoffMs(attempt, outcome.retryAfterHeader))
                    attempt++
                    continue
                }
                return@withPermit outcome
            }
            @Suppress("UNREACHABLE_CODE")
            HttpPostOutcome(false, 500, "unexpected retry exit")
        }
    }

    private fun executePostRaw(baseUrl: String, apiKey: String, payload: JSONObject): HttpPostOutcome {
        val reqBuilder = Request.Builder()
            .url(resolveChatEndpoint(baseUrl))
            .post(payload.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        return client.newCall(reqBuilder.build()).execute().use { resp ->
            HttpPostOutcome(
                isSuccess = resp.isSuccessful,
                code = resp.code,
                body = resp.body?.string().orEmpty(),
                retryAfterHeader = resp.header("Retry-After")
            )
        }
    }

    private fun encodeBitmap(bitmap: Bitmap): String {
        val maxW = 1280f
        val maxH = 2560f
        val scaleW = maxW / bitmap.width.coerceAtLeast(1)
        val scaleH = maxH / bitmap.height.coerceAtLeast(1)
        val scale = minOf(1f, scaleW, scaleH)
        val resized = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        try {
            resized.compress(Bitmap.CompressFormat.JPEG, 86, out)
        } finally {
            if (resized !== bitmap) runCatching { resized.recycle() }
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

