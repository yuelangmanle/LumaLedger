package com.example

import com.example.ai.AiEngineType
import com.example.ai.ApiProfile
import com.example.ai.ApilotInteropCodec
import com.example.ai.OpenAiCompatibleClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ApilotInteropRobolectricTest {

    @Test
    fun apilotV2Codec_roundTripsMultiModelProfilesAndOmitsKeysByDefault() {
        val provider = ApiProfile(
            id = "prov_sf",
            name = "硅基流动 SiliconFlow",
            engineType = AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://api.siliconflow.cn/v1",
            modelName = "deepseek-ai/DeepSeek-V3",
            models = listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-VL-72B-Instruct"),
            visionModels = setOf("Qwen/Qwen2.5-VL-72B-Instruct"),
            providerType = "siliconflow",
            encryptedApiKey = "ENC_SECRET_123",
            supportsVision = true
        )

        // Default export MUST NOT leak API key
        val safeJson = ApilotInteropCodec.encodeToV2Json(
            profiles = listOf(provider),
            decryptKey = { "sk-live-secret-token" },
            includeApiKeys = false
        )
        assertFalse(safeJson.contains("sk-live-secret-token"))
        assertTrue(safeJson.contains("\"schemaVersion\": 2"))
        assertTrue(safeJson.contains("\"apiProfiles\""))

        val decodedSafe = ApilotInteropCodec.decodeIncomingJson(safeJson).getOrThrow()
        assertEquals(1, decodedSafe.size)
        assertEquals("硅基流动 SiliconFlow", decodedSafe.first().name)
        assertEquals("https://api.siliconflow.cn/v1", decodedSafe.first().baseUrl)
        assertEquals(listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-VL-72B-Instruct"), decodedSafe.first().effectiveModels)
        assertEquals("", decodedSafe.first().rawApiKey)
        assertTrue(decodedSafe.first().visionModels.contains("Qwen/Qwen2.5-VL-72B-Instruct"))

        // Explicit opt-in includes key
        val withKeyJson = ApilotInteropCodec.encodeToV2Json(
            profiles = listOf(provider),
            decryptKey = { "sk-live-secret-token" },
            includeApiKeys = true
        )
        assertTrue(withKeyJson.contains("sk-live-secret-token"))
        val decodedWithKey = ApilotInteropCodec.decodeIncomingJson(withKeyJson).getOrThrow()
        assertEquals("sk-live-secret-token", decodedWithKey.first().rawApiKey)
    }

    @Test
    fun apilotV2Codec_parsesProviderMapAndRejectsUnsafeSchemes() {
        val providerMapJson = """
            {
              "providers": {
                "aliyun": {
                  "baseUrl": "https://dashscope.aliyuncs.com/compatible-mode/v1",
                  "models": [
                    { "id": "qwen-plus", "enabled": true },
                    { "id": "qwen-vl-max", "enabled": true, "supportsVision": true },
                    { "id": "disabled-model", "enabled": false }
                  ]
                },
                "malicious": {
                  "baseUrl": "javascript:alert(1)",
                  "models": ["bad"]
                }
              }
            }
        """.trimIndent()

        val parsed = ApilotInteropCodec.decodeIncomingJson(providerMapJson).getOrThrow()
        assertEquals(1, parsed.size)
        assertEquals("aliyun", parsed.first().name)
        assertEquals(listOf("qwen-plus", "qwen-vl-max"), parsed.first().effectiveModels)
        assertTrue(parsed.first().visionModels.contains("qwen-vl-max"))

        // Purely malicious payload must fail
        val badRes = ApilotInteropCodec.decodeIncomingJson("""{"baseUrl":"file:///data/data/secret","model":"x"}""")
        assertTrue(badRes.isFailure)
    }

    @Test
    fun openAiClient_parsesRemoteModelsJsonAndPrioritizesChatModels() {
        val responseJson = """
            {
              "object": "list",
              "data": [
                { "id": "text-embedding-3-large" },
                { "id": "deepseek-chat" },
                { "id": "Qwen/Qwen2.5-VL-72B-Instruct" },
                { "id": "whisper-1" }
              ]
            }
        """.trimIndent()
        val parsed = OpenAiCompatibleClient.parseModelsListJson(responseJson)
        assertEquals(4, parsed.size)
        // Chat/vision models come before embedding/whisper utilities
        assertTrue(parsed.indexOf("deepseek-chat") < parsed.indexOf("text-embedding-3-large"))
        assertTrue(parsed.indexOf("Qwen/Qwen2.5-VL-72B-Instruct") < parsed.indexOf("whisper-1"))
    }
}
