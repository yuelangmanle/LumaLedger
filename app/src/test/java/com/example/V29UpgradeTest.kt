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

    @Test
    fun senseNova429Classifier_distinguishesQuotaExhaustedFromTransientAndResolvesFallback() {
        val transientBody = """{"error":{"code":"rate_limit_exceeded","message":"RPM limit exceeded"}}"""
        assertFalse(com.example.ai.CloudRateLimitClassifier.isHardQuotaExhausted(transientBody))
        assertTrue(com.example.ai.CloudRateLimitClassifier.isTransientRetryable(429, transientBody))
        assertEquals(2000L, com.example.ai.CloudRateLimitClassifier.parseRetryAfterMs("2"))
        assertEquals(
            "sensenova-6.8-flash-lite",
            com.example.ai.CloudRateLimitClassifier.resolveSenseNovaFallbackModel(
                CloudProviderFamily.SENSENOVA,
                "sensenova-6.8-flash"
            )
        )
        assertEquals(
            null,
            com.example.ai.CloudRateLimitClassifier.resolveSenseNovaFallbackModel(
                CloudProviderFamily.SENSENOVA,
                "sensenova-6.8-flash-lite"
            )
        )

        val quotaBody = """{"error":{"code":"free_quota_exhausted","message":"免费额度已耗尽"}}"""
        assertTrue(com.example.ai.CloudRateLimitClassifier.isHardQuotaExhausted(quotaBody))
        assertFalse(com.example.ai.CloudRateLimitClassifier.isTransientRetryable(429, quotaBody))
        val msg = com.example.ai.CloudRateLimitClassifier.formatFriendlyHttpError(
            CloudProviderFamily.SENSENOVA,
            429,
            quotaBody
        )
        assertTrue(msg.contains("Token Plan") || msg.contains("额度"))
    }

    @Test
    fun localNlpParser_recognizesAccountPolarityCustomAccountsAndExplicitTags() {
        val accounts = listOf("微信", "支付宝", "招行储蓄卡", "校园卡")
        val knownTags = listOf("下午茶", "报销", "兼职")

        // 1. Account-anchored expense + explicit hashtag
        val d1 = com.example.ai.LocalNlpParser.parseBatchParagraph(
            rawInput = "微信花了35买瑞幸咖啡 #下午茶",
            knownAccountNames = accounts,
            knownTags = knownTags
        )
        assertEquals(1, d1.size)
        assertEquals("EXPENSE", d1[0].type)
        assertEquals(35.0, d1[0].amount, 0.001)
        assertEquals("微信", d1[0].accountHint)
        assertTrue("下午茶" in d1[0].tags)
        assertFalse(d1[0].note.contains("#下午茶"))

        // 2. Account-anchored income + explicit hashtag
        val d2 = com.example.ai.LocalNlpParser.parseBatchParagraph(
            rawInput = "微信收入200副业稿费 #兼职",
            knownAccountNames = accounts,
            knownTags = knownTags
        )
        assertEquals(1, d2.size)
        assertEquals("INCOME", d2[0].type)
        assertEquals(200.0, d2[0].amount, 0.001)
        assertEquals("微信", d2[0].accountHint)
        assertTrue("兼职" in d2[0].tags)

        // 3. Custom account name + Chinese label syntax ("标签：报销")
        val d3 = com.example.ai.LocalNlpParser.parseBatchParagraph(
            rawInput = "校园卡支出18.5食堂午饭 标签：报销",
            knownAccountNames = accounts,
            knownTags = knownTags
        )
        assertEquals(1, d3.size)
        assertEquals("EXPENSE", d3[0].type)
        assertEquals(18.5, d3[0].amount, 0.001)
        assertEquals("校园卡", d3[0].accountHint)
        assertTrue("报销" in d3[0].tags)

        // 4. Multi-line batch with refund
        val d4 = com.example.ai.LocalNlpParser.parseBatchParagraph(
            rawInput = "拼多多退货退款45到微信\n支付宝到账88.8闲鱼卖书",
            knownAccountNames = accounts,
            knownTags = knownTags
        )
        assertEquals(2, d4.size)
        assertEquals("REFUND", d4[0].type)
        assertEquals(45.0, d4[0].amount, 0.001)
        assertEquals("微信", d4[0].accountHint)
        assertEquals("INCOME", d4[1].type)
        assertEquals(88.8, d4[1].amount, 0.001)
        assertEquals("支付宝", d4[1].accountHint)
    }

    @Test
    fun receiptOcrEnhancements_fixHomoglyphsDecimalsCurrencyAndPickBetterPass() {
        assertEquals("¥39.90", com.example.ai.ReceiptOcrTextParser.normalizeOcrToken("Y39,90"))
        assertEquals("实付款 ¥29.90", com.example.ai.ReceiptOcrTextParser.normalizeOcrToken("实付教 Y 29·90"))
        assertEquals("微信支付", com.example.ai.ReceiptOcrTextParser.normalizeOcrToken("微倍支付"))
        assertEquals("支付宝", com.example.ai.ReceiptOcrTextParser.normalizeOcrToken("支村宝"))
        assertEquals("合计 ¥1,200.00", com.example.ai.ReceiptOcrTextParser.normalizeOcrToken("合汁 ¥1,200.00"))

        val pass1Generic = com.example.ai.ReceiptSpatialResult(
            drafts = listOf(
                com.example.ai.ParsedTransactionDraft(
                    id = "1",
                    type = "EXPENSE",
                    amount = 39.9,
                    currencyCode = "CNY",
                    categoryId = "shopping",
                    accountHint = "",
                    note = "扫码消费"
                )
            ),
            confidence = 0.68f,
            templateLabel = "2D 空间布局 OCR"
        )
        val pass2Specific = com.example.ai.ReceiptSpatialResult(
            drafts = listOf(
                com.example.ai.ParsedTransactionDraft(
                    id = "2",
                    type = "EXPENSE",
                    amount = 39.9,
                    currencyCode = "CNY",
                    categoryId = "food",
                    accountHint = "微信",
                    note = "瑞幸咖啡生椰拿铁"
                )
            ),
            confidence = 0.89f,
            templateLabel = "2D 空间布局 OCR"
        )
        val (winner, pass2Won) = com.example.ai.ReceiptOcrTextParser.chooseBetterSpatialResult(pass1Generic, pass2Specific)
        assertTrue(pass2Won)
        assertEquals("瑞幸咖啡生椰拿铁", winner.drafts.first().note)
    }

    @Test
    fun ppOcrMathUtils_decodesCtcAndExtractsUnclippedDbBoxesAccurately() {
        // 1. DBNet resize dims must stay multiples of 32 and respect detLimitSideLen
        val (rw, rh) = com.example.ai.PpOcrMathUtils.computeDetResizeDims(1080, 2400, 960)
        assertEquals(0, rw % 32)
        assertEquals(0, rh % 32)
        assertEquals(960, rh)

        // 2. Probability map with two text lines -> extracted, unclipped, and sorted top-to-bottom
        val mapW = 128
        val mapH = 128
        val prob = FloatArray(mapW * mapH)
        for (y in 20..28) {
            for (x in 15..75) prob[y * mapW + x] = 0.88f
        }
        for (y in 70..78) {
            for (x in 30..90) prob[y * mapW + x] = 0.84f
        }
        val boxes = com.example.ai.PpOcrMathUtils.extractBoxesFromDbProbMap(
            probMap = prob,
            mapW = mapW,
            mapH = mapH,
            origW = 512,
            origH = 512,
            dbThresh = 0.30f,
            boxThresh = 0.50f,
            unclipRatio = 1.65f,
            paddingPx = 4
        )
        assertEquals(2, boxes.size)
        assertTrue("First box must be above second box", boxes[0].top < boxes[1].top)
        // Unclipping should expand original 20..28 (*4 = 80..112) outward
        assertTrue(boxes[0].top < 80)
        assertTrue(boxes[0].bottom > 112)

        // 3. CTC greedy decoding: blank=0, dict=['¥','3','9','.','0'], trailing space=6 -> total 7 classes
        val table = com.example.ai.PpOcrMathUtils.buildCtcCharTable(listOf("¥", "3", "9", ".", "0"))
        assertEquals(7, table.size)
        assertEquals("", table[0])
        assertEquals("¥", table[1])
        assertEquals(" ", table[6])

        // Simulate 8 timesteps: [blank, ¥, ¥, 3, blank, 9, ., 0] -> "¥39.0"
        val steps = intArrayOf(0, 1, 1, 2, 0, 3, 4, 5)
        val numClasses = 7
        val scores = FloatArray(steps.size * numClasses) { 0.01f }
        for (t in steps.indices) {
            scores[t * numClasses + steps[t]] = 0.94f
        }
        val decoded = com.example.ai.PpOcrMathUtils.decodeCtcGreedy(scores, 0, steps.size, numClasses, table)
        assertEquals("¥39.0", decoded.text)
        assertTrue(decoded.confidence > 0.90f)

        // 4. Tuning config normalization clamps out-of-range values cleanly
        val norm = com.example.ai.LocalOcrTuningConfig(
            detLimitSideLen = 9999,
            detDbThresh = 0.01f,
            detUnclipRatio = 9.0f,
            cpuThreads = 99
        ).normalized()
        assertEquals(1600, norm.detLimitSideLen)
        assertEquals(0.12f, norm.detDbThresh, 0.001f)
        assertEquals(2.40f, norm.detUnclipRatio, 0.001f)
        assertEquals(8, norm.cpuThreads)
    }

    @Test
    fun cloudModelPoolScheduler_supportsFailoverRoundRobinAndVisionPriority() {
        com.example.ai.CloudModelPoolScheduler.resetCursorForTest()
        val senseNova = ApiProfile(
            id = "p_sense",
            name = "商汤日日新",
            engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://token.sensenova.cn/v1",
            modelName = "sensenova-6.8-flash-lite",
            models = listOf("sensenova-6.8-flash-lite", "sensenova-6.8-flash"),
            visionModels = setOf("sensenova-6.8-flash-lite", "sensenova-6.8-flash"),
            encryptedApiKey = "sk-sense-123"
        )
        val deepSeek = ApiProfile(
            id = "p_ds",
            name = "DeepSeek",
            engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://api.deepseek.com/v1",
            modelName = "deepseek-chat",
            models = listOf("deepseek-chat", "deepseek-reasoner"),
            visionModels = emptySet(),
            encryptedApiKey = "sk-ds-123"
        )
        val profiles = listOf(senseNova, deepSeek)
        val routeA = ApiProfile.cloudModelRouteId("p_ds", "deepseek-chat")
        val routeB = ApiProfile.cloudModelRouteId("p_sense", "sensenova-6.8-flash-lite")
        val routeC = ApiProfile.cloudModelRouteId("p_sense", "sensenova-6.8-flash")

        // 1. FAILOVER preserves exact priority order
        val failoverPool = com.example.ai.CloudModelPoolConfig(
            enabled = true,
            strategy = com.example.ai.CloudPoolStrategy.FAILOVER,
            routeIds = listOf(routeA, routeB, routeC)
        )
        val failoverOrder = com.example.ai.CloudModelPoolScheduler.buildAttemptOrder(
            pool = failoverPool,
            profiles = profiles,
            primaryProfile = null,
            requireVision = false
        )
        assertEquals(listOf("deepseek-chat", "sensenova-6.8-flash-lite", "sensenova-6.8-flash"), failoverOrder.map { it.modelName })

        // 2. ROUND_ROBIN rotates starting model across consecutive invocations while keeping full fallback tail
        val rrPool = failoverPool.copy(strategy = com.example.ai.CloudPoolStrategy.ROUND_ROBIN)
        val firstRun = com.example.ai.CloudModelPoolScheduler.buildAttemptOrder(rrPool, profiles)
        val secondRun = com.example.ai.CloudModelPoolScheduler.buildAttemptOrder(rrPool, profiles)
        val thirdRun = com.example.ai.CloudModelPoolScheduler.buildAttemptOrder(rrPool, profiles)
        assertEquals(listOf("deepseek-chat", "sensenova-6.8-flash-lite", "sensenova-6.8-flash"), firstRun.map { it.modelName })
        assertEquals(listOf("sensenova-6.8-flash-lite", "sensenova-6.8-flash", "deepseek-chat"), secondRun.map { it.modelName })
        assertEquals(listOf("sensenova-6.8-flash", "deepseek-chat", "sensenova-6.8-flash-lite"), thirdRun.map { it.modelName })

        // 3. requireVision = true lifts vision-capable models ahead of text-only models
        val visionOrder = com.example.ai.CloudModelPoolScheduler.buildAttemptOrder(
            pool = failoverPool,
            profiles = profiles,
            primaryProfile = null,
            requireVision = true
        )
        assertEquals("sensenova-6.8-flash-lite", visionOrder.first().modelName)
        assertEquals("deepseek-chat", visionOrder.last().modelName)
    }

    @Test
    fun resolveRouteDisplayInfo_showsActualCloudModelAndPoolInsteadOfBuiltInGemini() {
        val senseNova = ApiProfile(
            id = "p_sense",
            name = "商汤日日新",
            engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://token.sensenova.cn/v1",
            modelName = "sensenova-6.8-flash-lite",
            models = listOf("sensenova-6.8-flash-lite"),
            visionModels = setOf("sensenova-6.8-flash-lite"),
            encryptedApiKey = "sk-sense-123"
        )
        val routeId = ApiProfile.cloudModelRouteId("p_sense", "sensenova-6.8-flash-lite")
        val prefs = com.example.data.UserPreferencesState(
            apiProfiles = listOf(senseNova),
            cloudModelPool = com.example.ai.CloudModelPoolConfig(
                enabled = true,
                strategy = com.example.ai.CloudPoolStrategy.ROUND_ROBIN,
                routeIds = listOf(routeId)
            )
        )

        val directInfo = com.example.ui.components.resolveRouteDisplayInfo(routeId, prefs)
        assertFalse(directInfo.fullLabel.contains("Gemini"))
        assertTrue(directInfo.fullLabel.contains("商汤日日新"))
        assertTrue(directInfo.fullLabel.contains("sensenova-6.8-flash-lite"))
        assertFalse(directInfo.isPool)

        val poolInfo = com.example.ui.components.resolveRouteDisplayInfo(ApiProfile.CLOUD_POOL_ROUTE_ID, prefs)
        assertTrue(poolInfo.isPool)
        assertTrue(poolInfo.fullLabel.contains("轮番调用"))
        assertTrue(poolInfo.fullLabel.contains("1"))
    }

    @Test
    fun hyperOsSuperIslandFocusJson_includesProgressInfoForBudgetWarningScenario() {
        val jsonStr = NotificationHelper.buildHyperOsFocusParamJson(
            title = "餐饮预算已用 86%",
            subtitle = "剩余 ¥140 · 建议控制本周频次",
            amountText = "86%",
            isPositive = false,
            statusBadge = "预算预警",
            primaryActionLabel = "查看预算",
            secondaryActionLabel = "知道了",
            progressPercent = 86,
            islandTimeoutSec = 10
        )
        assertTrue("Payload must stay under Xiaomi 3072-byte limit", jsonStr.toByteArray().size < 3072)
        val paramV2 = JSONObject(jsonStr).getJSONObject("param_v2")
        val paramIsland = paramV2.getJSONObject("param_island")
        assertEquals(10, paramIsland.getInt("islandTimeout"))
        assertEquals(86, paramV2.getJSONObject("progressInfo").getInt("progress"))
        assertEquals("#F59E0B", paramV2.getJSONObject("progressInfo").getString("colorProgress"))
    }
}
