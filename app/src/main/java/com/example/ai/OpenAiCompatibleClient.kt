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

    private fun resolveChatEndpoint(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed
            trimmed.endsWith("/openai") -> "$trimmed/chat/completions"
            VERSIONED_BASE_REGEX.matches(trimmed) -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    companion object {
        private val VERSIONED_BASE_REGEX = Regex(".*/v\\d+$")
    }

    suspend fun testConnectivity(baseUrl: String, modelName: String, apiKey: String): Result<Long> =
        withContext(Dispatchers.IO) {
            try {
                if (baseUrl.isBlank() || modelName.isBlank()) {
                    return@withContext Result.failure(IllegalArgumentException("请填写完整的 Base URL 和模型名称"))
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
            put("max_tokens", 1024)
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
        val maxDim = 768
        val scale = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        try {
            resized.compress(Bitmap.CompressFormat.JPEG, 78, out)
        } finally {
            if (resized !== bitmap) runCatching { resized.recycle() }
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
