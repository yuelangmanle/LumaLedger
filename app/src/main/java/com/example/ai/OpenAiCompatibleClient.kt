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
import java.util.concurrent.TimeUnit

/**
 * Real OpenAI-compatible HTTP client for user-configured third-party Cloud API profiles
 * (DeepSeek, Qwen/DashScope, Kimi/Moonshot, SiliconFlow, OpenRouter, custom endpoints).
 */
class OpenAiCompatibleClient {

    private val client = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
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
            val lower = trimmed.lowercase()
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
         * Parses OpenAI `{ "data": [ { "id": "..." } ] }`, `{ "models": [...] }`, or plain string array responses.
         */
        fun parseModelsListJson(rawBody: String): List<String> {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return emptyList()
            val results = LinkedHashSet<String>()
            runCatching {
                if (trimmed.startsWith("[")) {
                    val arr = JSONArray(trimmed)
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        val id = when (item) {
                            is String -> item.trim()
                            is JSONObject -> item.optString("id").ifBlank { item.optString("name") }.trim()
                            else -> ""
                        }
                        if (id.isNotBlank()) results.add(id.removePrefix("models/"))
                    }
                } else {
                    val root = JSONObject(trimmed)
                    val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.opt(i)
                            val id = when (item) {
                                is String -> item.trim()
                                is JSONObject -> item.optString("id")
                                    .ifBlank { item.optString("name") }
                                    .ifBlank { item.optString("model") }
                                    .trim()
                                else -> ""
                            }
                            if (id.isNotBlank()) results.add(id.removePrefix("models/"))
                        }
                    }
                }
            }
            // Prioritize chat/vision LLMs over embedding/tts/moderation utility models
            val lowPriorityTokens = listOf("embedding", "embed", "rerank", "tts", "whisper", "dall-e", "moderation", "bge-", "speech")
            return results.toList().sortedWith(
                compareBy<String> { id ->
                    val lower = id.lowercase()
                    if (lowPriorityTokens.any { lower.contains(it) }) 1 else 0
                }.thenBy { it.lowercase() }
            )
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
                val bodyJson = JSONObject().apply {
                    put("model", modelName)
                    put("max_tokens", 16)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", "hi")
                        })
                    })
                }
                val reqBuilder = Request.Builder()
                    .url(resolveChatEndpoint(baseUrl))
                    .post(bodyJson.toString().toRequestBody(jsonMediaType))
                if (apiKey.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer $apiKey")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val elapsed = System.currentTimeMillis() - start
                    if (resp.isSuccessful) {
                        Result.success(elapsed)
                    } else {
                        val errBody = resp.body?.string()?.take(180).orEmpty()
                        Result.failure(RuntimeException("HTTP ${resp.code}: $errBody"))
                    }
                }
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
        val bodyJson = JSONObject().apply {
            put("model", modelName)
            put("stream", true)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }
        val reqBuilder = Request.Builder()
            .url(resolveChatEndpoint(baseUrl))
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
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
                            put("detail", "high")
                        })
                    })
                })
            } else {
                put("content", userPrompt)
            }
        }
        val bodyJson = JSONObject().apply {
            put("model", modelName)
            put("temperature", 0.0)
            put("max_tokens", 1536)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                put(userMessage)
            })
        }
        val reqBuilder = Request.Builder()
            .url(resolveChatEndpoint(baseUrl))
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw RuntimeException("云端 API 请求失败 (HTTP ${resp.code}): ${raw.take(200)}")
            }
            val root = JSONObject(raw)
            root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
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
