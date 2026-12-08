package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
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
 * Pure-Kotlin official-doc-aligned request parameter tuner for SenseNova (商汤日日新),
 * DeepSeek Official (`api.deepseek.com`), Zhipu AI / BigModel (`open.bigmodel.cn`),
 * and all OpenAI-compatible gateways.
 *
 * Key official constraints handled automatically:
 * 1. Mandatory-thinking models (`sensenova-6.8-flash`, `glm-5.4`, `glm-5.3*`, `deepseek-reasoner`):
 *    - NEVER send `thinking.type = "disabled"` (throws HTTP 400 on SenseNova/Zhipu!).
 *    - Allocate generous `max_tokens` (>= 4096) because thinking + final answer share the budget.
 *    - Use `reasoning_effort = "low"` on JSON extraction for fast turnaround without truncating JSON.
 * 2. Optional-thinking fast models (`sensenova-6.8-flash-lite`, `deepseek-flash`, `kimi-k3`, `glm-4.7/4.6/4.5v/4.6v/5v-turbo`):
 *    - Disable thinking (`thinking.type = "disabled"` / `reasoning_effort = "none"`) on JSON/OCR tasks for 1-2s speed!
 * 3. `kimi-k3` (hosted on SenseNova):
 *    - Uses `max_completion_tokens`, fixed `temperature = 1.0`, `top_p = 0.95`, NO `detail` in `image_url`, NO penalties.
 * 4. Zhipu GLM temperature constraint:
 *    - Strictly `(0.0, 1.0]` on GLM endpoints -> NEVER send `0.0`; use `do_sample = false` (or `temperature = 0.15`) for deterministic JSON!
 * 5. Vision `image_url` compatibility:
 *    - SenseNova / Kimi / Zhipu reject or ignore extra `"detail"` keys on some models -> send clean `{"url": "data:image/jpeg;base64,..."}`.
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

            // Temperature & deterministic sampling per provider official rules
            if (!isKimiK3 && !isDeepSeekReasoner && taskKind != CloudTaskKind.PING) {
                when {
                    isGlm -> {
                        // Zhipu/GLM strictly requires temperature in (0.0, 1.0] — NEVER 0.0!
                        if (taskKind == CloudTaskKind.STRUCTURED_JSON) {
                            put("do_sample", false)
                            put("temperature", 0.15)
                        } else {
                            put("temperature", 0.65)
                        }
                    }
                    family == CloudProviderFamily.SENSENOVA -> {
                        // SenseNova 6.8 Flash / GLM-5.3 accept temperature in [0, 1]
                        put("temperature", if (taskKind == CloudTaskKind.STRUCTURED_JSON) 0.15 else 0.7)
                    }
                    family == CloudProviderFamily.DEEPSEEK -> {
                        // DeepSeek official recommends temperature = 0.0 for data extraction
                        put("temperature", if (taskKind == CloudTaskKind.STRUCTURED_JSON) 0.0 else 0.7)
                    }
                    else -> {
                        if (taskKind == CloudTaskKind.STRUCTURED_JSON) {
                            put("temperature", 0.0)
                        }
                    }
                }
            }

            // Thinking / reasoning_effort tuning
            when {
                mandatoryThinking && !isDeepSeekReasoner -> {
                    // Mandatory thinking models on SenseNova (sensenova-6.8-flash, glm-5.3) & Zhipu (glm-5.4, glm-5.3*)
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
                    // Fast structured extraction / receipt OCR / ping -> skip redundant thinking for 1-2s latency!
                    put("thinking", JSONObject().put("type", "disabled"))
                    if (family == CloudProviderFamily.SENSENOVA) {
                        put("reasoning_effort", "none")
                    }
                }
            }
        }
    }

    /**
     * Minimal pure OpenAI fallback payload used if a custom third-party proxy rejects
     * provider-specific fields (`thinking`, `reasoning_effort`, `do_sample`, `max_completion_tokens`).
     */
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

        /**
         * Parses OpenAI `{ "data": [ { "id": "...", "input_modalities": ["text", "image"] } ] }` responses
         * and returns BOTH ordered model IDs and any vision-capable model IDs detected via metadata.
         */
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

            // Prioritize chat/vision LLMs over image-gen/embedding/tts/moderation utility models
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

        /**
         * Safely extracts answer content from OpenAI / SenseNova / DeepSeek / Zhipu Chat Completions JSON,
         * handling string content, array content parts, and gracefully surfacing error details when empty.
         */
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

            // Fallback: if a reasoning model exhausted max_tokens before emitting `content`,
            // check `reasoning` (SenseNova) or `reasoning_content` (DeepSeek/Zhipu) for embedded JSON.
            val reasoning = message.optString("reasoning", "")
                .ifBlank { message.optString("reasoning_content", "") }
                .trim()
            if (reasoning.contains("[") && reasoning.contains("]")) {
                return reasoning
            }
            return ""
        }
    }

    /**
     * Queries `GET {baseUrl}/models` to dynamically discover all models available under a single URL + API Key.
     */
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
                        return@withContext Result.failure(
                            RuntimeException("拉取模型列表失败 (HTTP ${resp.code})：${body.take(160)}")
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
                val firstAttempt = executePost(baseUrl, apiKey, primaryBody)
                if (firstAttempt.isSuccess) {
                    return@withContext Result.success((System.currentTimeMillis() - start).coerceAtLeast(1L))
                }
                // Automatic minimal OpenAI fallback on HTTP 400 (for custom relays rejecting thinking/effort fields)
                if (firstAttempt.code == 400) {
                    val fallbackBody = ProviderModelProfileTuner.buildMinimalFallbackBody(
                        modelName = modelName,
                        messages = messages,
                        taskKind = CloudTaskKind.PING,
                        stream = false
                    )
                    val retry = executePost(baseUrl, apiKey, fallbackBody)
                    if (retry.isSuccess) {
                        return@withContext Result.success((System.currentTimeMillis() - start).coerceAtLeast(1L))
                    }
                    return@withContext Result.failure(RuntimeException("HTTP ${retry.code}: ${retry.body.take(180)}"))
                }
                Result.failure(RuntimeException("HTTP ${firstAttempt.code}: ${firstAttempt.body.take(180)}"))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun streamChat(
        baseUrl: String,
        modelName: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): Flow<String> = flow {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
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

        var response = client.newCall(buildRequest(bodyJson)).execute()
        if (response.code == 400) {
            response.close()
            val fallbackPayload = ProviderModelProfileTuner.buildMinimalFallbackBody(
                modelName = modelName,
                messages = messages,
                taskKind = CloudTaskKind.STREAM_CHAT,
                stream = true
            )
            response = client.newCall(buildRequest(fallbackPayload)).execute()
        }

        response.use { resp ->
            if (!resp.isSuccessful) {
                val err = resp.body?.string()?.take(200).orEmpty()
                throw RuntimeException("云端 API 请求失败 (HTTP ${resp.code}): $err")
            }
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
    }.flowOn(Dispatchers.IO)

    suspend fun completeJson(
        baseUrl: String,
        modelName: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        bitmap: Bitmap? = null
    ): String = withContext(Dispatchers.IO) {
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

        var res = executePost(baseUrl, apiKey, tunedBody)
        if (!res.isSuccess && res.code == 400) {
            val minimalBody = ProviderModelProfileTuner.buildMinimalFallbackBody(
                modelName = modelName,
                messages = messages,
                taskKind = CloudTaskKind.STRUCTURED_JSON,
                stream = false
            )
            res = executePost(baseUrl, apiKey, minimalBody)
        }
        if (!res.isSuccess) {
            throw RuntimeException("云端 API 请求失败 (HTTP ${res.code}): ${res.body.take(220)}")
        }
        extractMessageContent(res.body)
    }

    private data class HttpPostOutcome(val isSuccess: Boolean, val code: Int, val body: String)

    private fun executePost(baseUrl: String, apiKey: String, payload: JSONObject): HttpPostOutcome {
        val reqBuilder = Request.Builder()
            .url(resolveChatEndpoint(baseUrl))
            .post(payload.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        return client.newCall(reqBuilder.build()).execute().use { resp ->
            HttpPostOutcome(resp.isSuccessful, resp.code, resp.body?.string().orEmpty())
        }
    }

    private fun encodeBitmap(bitmap: Bitmap): String {
        // Preserve crisp Chinese text on tall mobile screenshots (e.g. 1080x2400) while bounding huge camera photos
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
