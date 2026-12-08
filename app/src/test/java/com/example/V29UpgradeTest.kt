package com.example

import com.example.ai.ApiProfile
import com.example.ai.CloudProviderFamily
import com.example.ai.CloudTaskKind
import com.example.ai.OcrSpatialLine
import com.example.ai.OpenAiCompatibleClient
import com.example.ai.ProviderModelProfileTuner
import com.example.auto.NotificationHelper
import com.example.auto.PaymentScreenNodeParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V29UpgradeTest {

    private fun sampleMessages(): JSONArray = JSONArray().apply {
        put(JSONObject().put("role", "user").put("content", "午饭黄焖鸡28元"))
    }

    @Test
    fun senseNovaModels_followOfficialThinkingAndTokenRules() {
        val baseUrl = "https://token.sensenova.cn/v1"

        // 1. sensenova-6.8-flash: mandatory thinking -> NEVER disabled, >= 4096 tokens, low reasoning effort on JSON
        val flashBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = "sensenova-6.8-flash",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals(CloudProviderFamily.SENSENOVA, ProviderModelProfileTuner.detectProviderFamily(baseUrl, "sensenova-6.8-flash"))
        assertEquals(4096, flashBody.getInt("max_tokens"))
        assertEquals("enabled", flashBody.getJSONObject("thinking").getString("type"))
        assertEquals("low", flashBody.getString("reasoning_effort"))

        // 2. sensenova-6.8-flash-lite & deepseek-flash: optional thinking disabled for fast JSON
        val liteBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = "sensenova-6.8-flash-lite",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals("disabled", liteBody.getJSONObject("thinking").getString("type"))
        assertEquals("none", liteBody.getString("reasoning_effort"))

        val dsFlashBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = "deepseek-flash",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals("disabled", dsFlashBody.getJSONObject("thinking").getString("type"))
        assertEquals("none", dsFlashBody.getString("reasoning_effort"))

        // 3. kimi-k3: max_completion_tokens + temperature=1.0 + top_p=0.95
        val kimiBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = "kimi-k3",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertTrue(kimiBody.has("max_completion_tokens"))
        assertFalse(kimiBody.has("max_tokens"))
        assertEquals(1.0, kimiBody.getDouble("temperature"), 0.001)
        assertEquals(0.95, kimiBody.getDouble("top_p"), 0.001)

        // 4. glm-5.3 on SenseNova: mandatory thinking + do_sample=false + non-zero temperature
        val glm53Body = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = baseUrl,
            modelName = "glm-5.3",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals("enabled", glm53Body.getJSONObject("thinking").getString("type"))
        assertFalse(glm53Body.getBoolean("do_sample"))
        assertTrue(glm53Body.getDouble("temperature") > 0.0)
        assertTrue(ProviderModelProfileTuner.shouldOmitImageDetailField(baseUrl, "sensenova-6.8-flash-lite"))
    }

    @Test
    fun zhipuAndDeepSeekModels_followOfficialTemperatureAndThinkingConstraints() {
        val zhipuUrl = "https://open.bigmodel.cn/api/paas/v4"
        // glm-5.4 mandatory thinking + never temperature=0.0
        val glm54Body = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = zhipuUrl,
            modelName = "glm-5.4",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals(4096, glm54Body.getInt("max_tokens"))
        assertEquals("enabled", glm54Body.getJSONObject("thinking").getString("type"))
        assertFalse(glm54Body.getBoolean("do_sample"))
        assertTrue(glm54Body.getDouble("temperature") > 0.0)

        // glm-4.5v fast vision extraction -> thinking disabled + non-zero temperature
        val glm45vBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = zhipuUrl,
            modelName = "glm-4.5v",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals("disabled", glm45vBody.getJSONObject("thinking").getString("type"))
        assertTrue(glm45vBody.getDouble("temperature") > 0.0)
        assertTrue(ProviderModelProfileTuner.shouldOmitImageDetailField(zhipuUrl, "glm-4.5v"))

        // DeepSeek Official: deepseek-chat temperature=0.0, deepseek-reasoner omits temperature & 6144 tokens
        val dsUrl = "https://api.deepseek.com/v1"
        val dsChatBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = dsUrl,
            modelName = "deepseek-chat",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals(0.0, dsChatBody.getDouble("temperature"), 0.0001)

        val dsReasonerBody = ProviderModelProfileTuner.buildRequestBody(
            baseUrl = dsUrl,
            modelName = "deepseek-reasoner",
            messages = sampleMessages(),
            taskKind = CloudTaskKind.STRUCTURED_JSON
        )
        assertEquals(6144, dsReasonerBody.getInt("max_tokens"))
        assertFalse(dsReasonerBody.has("temperature"))
    }

    @Test
    fun parseModelsWithVisionJson_detectsInputModalitiesAndDeprioritizesImageGenModels() {
        val raw = """
            {
              "data": [
                { "id": "sensenova-u1.6-lite", "input_modalities": ["text"] },
                { "id": "sensenova-6.8-flash-lite", "input_modalities": ["text", "image"] },
                { "id": "deepseek-flash", "input_modalities": ["text", "image"] },
                { "id": "glm-5.4", "input_modalities": ["text", "image"] },
                { "id": "deepseek-chat", "input_modalities": ["text"] }
              ]
            }
        """.trimIndent()
        val (models, visionModels) = OpenAiCompatibleClient.parseModelsWithVisionJson(raw)
        assertEquals("sensenova-u1.6-lite", models.last())
        assertTrue("sensenova-6.8-flash-lite" in visionModels)
        assertTrue("deepseek-flash" in visionModels)
        assertTrue("glm-5.4" in visionModels)
        assertFalse("deepseek-chat" in visionModels)
        assertFalse(ApiProfile.inferModelSupportsVision("sensenova-u1.6-lite"))
        assertTrue(ApiProfile.inferModelSupportsVision("glm-5v-turbo"))
    }

    @Test
    fun extractMessageContent_fallsBackToReasoningJsonWhenContentEmpty() {
        val resp = """
            {
              "choices": [
                {
                  "message": {
                    "content": "",
                    "reasoning_content": "分析完成，结果：[{\"type\":\"EXPENSE\",\"amount\":28.0,\"categoryId\":\"food\",\"note\":\"黄焖鸡\"}]"
                  }
                }
              ]
            }
        """.trimIndent()
        val extracted = OpenAiCompatibleClient.extractMessageContent(resp)
        assertTrue(extracted.contains("黄焖鸡"))
        assertTrue(extracted.contains("28.0"))
    }

    @Test
    fun hyperOsSuperIslandFocusJson_conformsToOfficialSchemaAndSizeLimit() {
        val jsonStr = NotificationHelper.buildHyperOsFocusParamJson(
            title = "瑞幸咖啡 · 生椰拿铁",
            subtitle = "饮品 · 微信支付",
            amountText = "-¥16.80",
            isPositive = false,
            statusBadge = "已记账",
            primaryActionLabel = "误记撤回",
            secondaryActionLabel = "忽略"
        )
        assertTrue("Payload must stay under Xiaomi 3072-byte limit", jsonStr.toByteArray().size < 3072)

        val root = JSONObject(jsonStr)
        val paramV2 = root.getJSONObject("param_v2")
        assertEquals("lumaledger_auto_book", paramV2.getString("business"))
        assertEquals("miui.focus.pic_app", paramV2.getString("tickerPic"))
        assertEquals(2, paramV2.getJSONArray("actions").length())

        val island = paramV2.getJSONObject("param_island")
        assertEquals(1, island.getInt("islandProperty"))
        assertTrue(island.getBoolean("islandOrder"))
        assertEquals(
            "-¥16.80",
            island.getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoRight")
                .getJSONObject("textInfo")
                .getString("title")
        )
        assertEquals(
            "-¥16.80",
            island.getJSONObject("smallIslandArea")
                .getJSONObject("combinePicInfo")
                .getString("title")
        )
    }

    @Test
    fun paymentScreenNodeParser_stripsUiNoiseAndCalibratesGenericMerchantConfidence() {
        assertEquals("", PaymentScreenNodeParser.sanitizeMerchantName("立即评价"))
        assertEquals("", PaymentScreenNodeParser.sanitizeMerchantName("查看物流"))
        assertEquals("", PaymentScreenNodeParser.sanitizeMerchantName("已签收"))
        assertEquals(
            "苹果 AirPods Pro 2",
            PaymentScreenNodeParser.sanitizeMerchantName("【百亿补贴】苹果 AirPods Pro 2 官方旗舰店")
        )
        assertTrue(PaymentScreenNodeParser.isGenericOrNoisyMerchant("拼多多消费", "拼多多"))
        assertTrue(PaymentScreenNodeParser.isGenericOrNoisyMerchant("申请售后", "淘宝"))
        assertFalse(PaymentScreenNodeParser.isGenericOrNoisyMerchant("瑞幸咖啡", "微信支付"))

        val genericLines = listOf(
            OcrSpatialLine("支付成功", left = 100f, top = 220f, right = 400f, bottom = 270f, pageWidth = 1080f, pageHeight = 2400f),
            OcrSpatialLine("¥39.90", left = 240f, top = 340f, right = 680f, bottom = 440f, pageWidth = 1080f, pageHeight = 2400f),
            OcrSpatialLine("查看物流", left = 120f, top = 560f, right = 360f, bottom = 610f, pageWidth = 1080f, pageHeight = 2400f),
            OcrSpatialLine("立即评价", left = 420f, top = 560f, right = 660f, bottom = 610f, pageWidth = 1080f, pageHeight = 2400f)
        )
        val parsed = PaymentScreenNodeParser.parseUserTriggeredScreen(
            packageName = "com.xunmeng.pinduoduo",
            spatialLines = genericLines
        )
        assertNotNull(parsed)
        assertEquals(39.90, parsed!!.first.amount, 0.001)
        assertEquals("拼多多消费", parsed.first.merchant)
        assertTrue("Generic fallback merchant must lower confidence so Stage 2/3 can enrich", parsed.second <= 0.62f)
    }

    @Test
    fun hyperOs4Capability_recognizesProtocol4AndAndroid16LiveUpdates() {
        val os4Whitelisted = com.example.auto.HyperOsIslandCapability(
            isXiaomiDevice = true,
            protocolVersion = 4,
            hasSuperIslandFeature = true,
            canShowSystemFocus = true,
            supportsAndroid16LiveUpdates = true,
            canPostPromotedUpdates = true
        )
        assertTrue(os4Whitelisted.isHyperOs4OrLater)
        assertTrue(os4Whitelisted.badgeLabel.contains("澎湃 OS 4"))
        assertTrue(os4Whitelisted.statusSummary.contains("三岛并存"))

        val os4WithA16Promoted = com.example.auto.HyperOsIslandCapability(
            isXiaomiDevice = true,
            protocolVersion = 4,
            hasSuperIslandFeature = true,
            canShowSystemFocus = false,
            supportsAndroid16LiveUpdates = true,
            canPostPromotedUpdates = true
        )
        assertTrue(os4WithA16Promoted.isHyperOs4OrLater)
        assertTrue(os4WithA16Promoted.badgeLabel.contains("OS 4 实况胶囊"))
        assertTrue(os4WithA16Promoted.statusSummary.contains("Android 16"))

        val nonXiaomiA16 = com.example.auto.HyperOsIslandCapability(
            isXiaomiDevice = false,
            protocolVersion = 0,
            hasSuperIslandFeature = false,
            canShowSystemFocus = false,
            supportsAndroid16LiveUpdates = true,
            canPostPromotedUpdates = true
        )
        assertFalse(nonXiaomiA16.isHyperOs4OrLater)
        assertTrue(nonXiaomiA16.badgeLabel.contains("Android 16"))
    }
}
