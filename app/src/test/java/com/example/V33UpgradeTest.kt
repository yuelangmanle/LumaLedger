package com.example

import com.example.ai.AiEngineType
import com.example.ai.ApiProfile
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudModelPoolScheduler
import com.example.ai.CloudPoolStrategy
import com.example.ai.OcrSpatialLine
import com.example.auto.FundingAccountResolver
import com.example.auto.PaymentScreenNodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying v3.3.0 accuracy & multi-model pool scheduling guarantees:
 * 1. Real Pinduoduo order detail page (split decimals ¥7 + .6, masked mobile 199****1241, logistics trajectory noise).
 * 2. Multi-model pool strict vision-only auto-skipping of pure-text models + per-model "use N times" quota rotation.
 */
class V33UpgradeTest {

    @Test
    fun pinduoduoOrderDetail_stitchesSplitDecimal_ignoresMaskedPhoneAndLogisticsNoise() {
        val pageW = 1080f
        val pageH = 2400f
        val lines = listOf(
            OcrSpatialLine("运输中 预计明天送达", 240f, 160f, 820f, 220f, pageW, pageH),
            OcrSpatialLine("您的快件离开【南昌转运中心】，已发往...", 140f, 290f, 960f, 355f, pageW, pageH),
            OcrSpatialLine("今天 17:36:11", 140f, 365f, 360f, 405f, pageW, pageH),
            OcrSpatialLine("刘思文 199****1241 宜春市高安市", 140f, 470f, 880f, 520f, pageW, pageH),
            OcrSpatialLine("八景镇公立幼儿园", 140f, 535f, 480f, 585f, pageW, pageH),
            OcrSpatialLine("鹰金钱腊味旗舰店", 120f, 675f, 430f, 720f, pageW, pageH),
            OcrSpatialLine("品牌认证", 450f, 675f, 590f, 720f, pageW, pageH),
            OcrSpatialLine("旗舰店", 610f, 675f, 720f, 720f, pageW, pageH),
            OcrSpatialLine("【鹰金钱】金润腊肠五五肥瘦广式糖酒风味腊...", 300f, 760f, 920f, 855f, pageW, pageH),
            OcrSpatialLine("¥16.89", 930f, 760f, 1050f, 810f, pageW, pageH),
            OcrSpatialLine("×1", 990f, 815f, 1050f, 855f, pageW, pageH),
            OcrSpatialLine("7天价保>", 295f, 920f, 460f, 960f, pageW, pageH),
            OcrSpatialLine("7天无理由退货>", 475f, 920f, 740f, 960f, pageW, pageH),
            OcrSpatialLine("分享商品", 315f, 1050f, 520f, 1110f, pageW, pageH),
            OcrSpatialLine("联系商家", 545f, 1050f, 750f, 1110f, pageW, pageH),
            OcrSpatialLine("申请退款", 785f, 1050f, 1020f, 1110f, pageW, pageH),
            OcrSpatialLine("补贴后共优惠¥9.29", 30f, 1190f, 360f, 1245f, pageW, pageH),
            // Split font-size spans on the same row: "实付: ¥" + "7" + ".6" + "(免运费)"
            OcrSpatialLine("实付: ¥", 710f, 1192f, 810f, 1242f, pageW, pageH),
            OcrSpatialLine("7", 812f, 1185f, 845f, 1246f, pageW, pageH),
            OcrSpatialLine(".6", 846f, 1196f, 885f, 1242f, pageW, pageH),
            OcrSpatialLine("(免运费)", 892f, 1192f, 1045f, 1242f, pageW, pageH),
            OcrSpatialLine("订单号：261207-075413666153187", 30f, 1285f, 640f, 1335f, pageW, pageH),
            OcrSpatialLine("商品快照：发生交易争议时，可作为判断依据>", 30f, 1360f, 820f, 1410f, pageW, pageH),
            OcrSpatialLine("券后¥11.41", 30f, 2120f, 230f, 2170f, pageW, pageH),
            OcrSpatialLine("最后6分钟¥5.73", 560f, 2120f, 830f, 2170f, pageW, pageH)
        )

        val result = PaymentScreenNodeParser.parseUserTriggeredScreen(
            packageName = "com.xunmeng.pinduoduo",
            spatialLines = lines
        )
        assertNotNull("Should parse Pinduoduo order detail cleanly", result)
        val (record, _) = result!!

        assertEquals(7.60, record.amount, 0.001)
        assertEquals("EXPENSE", record.type)
        assertFalse("Merchant must NOT be logistics noise: ${record.merchant}", record.merchant.contains("物流"))
        assertFalse("Merchant must NOT be courier noise: ${record.merchant}", record.merchant.contains("快件"))
        assertTrue(
            "Merchant should capture store or product name, got: ${record.merchant}",
            record.merchant.contains("鹰金钱") || record.merchant.contains("金润腊肠")
        )
        assertFalse("Account must NOT confuse mobile 199****1241 as bank tail: ${record.accountHint}", record.accountHint.contains("1241"))
        assertFalse("Account must NOT contain 尾号124: ${record.accountHint}", record.accountHint.contains("124"))

        // Also directly check FundingAccountResolver with masked mobile vs real masked bank card
        assertNull(FundingAccountResolver.extractFundingHint("刘思文 199****1241 宜春市高安市"))
        assertEquals("招商银行储蓄卡(8821)", FundingAccountResolver.extractFundingHint("支付方式：招商银行储蓄卡(8821)"))
        assertEquals("尾号6632", FundingAccountResolver.extractFundingHint("付款方式 尾号6632"))
    }

    @Test
    fun multiModelPool_strictVisionAutoSkip_andPerModelUseQuota() {
        val senseProfile = ApiProfile(
            id = "p_sense",
            name = "商汤日日新",
            engineType = AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://api.sensenova.cn/compatible-mode/v2",
            modelName = "sensenova-6.8-flash-lite",
            models = listOf("deepseek-flash", "sensenova-6.8-flash-lite"),
            providerType = "sensenova"
        )
        val zhipuProfile = ApiProfile(
            id = "p_zhipu",
            name = "智谱",
            engineType = AiEngineType.CUSTOM_CLOUD_API,
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            modelName = "glm-4.6v",
            models = listOf("glm-5.3-flashx-legal", "glm-4.6", "glm-4.6v", "glm-5v-turbo"),
            providerType = "zhipu"
        )
        val profiles = listOf(senseProfile, zhipuProfile)

        val rText1 = ApiProfile.cloudModelRouteId("p_sense", "deepseek-flash")
        val rVision1 = ApiProfile.cloudModelRouteId("p_sense", "sensenova-6.8-flash-lite")
        val rText2 = ApiProfile.cloudModelRouteId("p_zhipu", "glm-5.3-flashx-legal")
        val rVision2 = ApiProfile.cloudModelRouteId("p_zhipu", "glm-4.6v")
        val rVision3 = ApiProfile.cloudModelRouteId("p_zhipu", "glm-5v-turbo")

        // Verify capability inference matches real multimodal vs pure-text models
        assertFalse(ApiProfile.inferModelSupportsVision("deepseek-flash"))
        assertFalse(ApiProfile.inferModelSupportsVision("glm-5.3-flashx-legal"))
        assertFalse(ApiProfile.inferModelSupportsVision("glm-4.6"))
        assertTrue(ApiProfile.inferModelSupportsVision("sensenova-6.8-flash-lite"))
        assertTrue(ApiProfile.inferModelSupportsVision("glm-4.6v"))
        assertTrue(ApiProfile.inferModelSupportsVision("glm-5v-turbo"))

        val pool = CloudModelPoolConfig(
            enabled = true,
            strategy = CloudPoolStrategy.ROUND_ROBIN,
            routeIds = listOf(rText1, rVision1, rText2, rVision2, rVision3),
            usesPerRoute = mapOf(
                rVision1 to 3, // sensenova-6.8-flash-lite handles 3 consecutive calls
                rVision2 to 2, // glm-4.6v handles 2 consecutive calls
                rVision3 to 1  // glm-5v-turbo handles 1 call
            )
        )

        // 1. Strict vision mode MUST skip both pure-text models (deepseek-flash & glm-5.3-flashx-legal)
        CloudModelPoolScheduler.resetCursorForTest()
        val visionAttempt0 = CloudModelPoolScheduler.buildAttemptOrder(
            pool = pool,
            profiles = profiles,
            requireVision = true,
            advanceCursor = false,
            strictVisionOnly = true
        )
        assertEquals(3, visionAttempt0.size)
        assertEquals(
            listOf("sensenova-6.8-flash-lite", "glm-4.6v", "glm-5v-turbo"),
            visionAttempt0.map { it.modelName }
        )

        // 2. Verify weighted per-model rotation across 7 consecutive calls: [A, A, A, B, B, C] -> wraps to A!
        CloudModelPoolScheduler.resetCursorForTest()
        val primarySequence = (0..6).map {
            CloudModelPoolScheduler.buildAttemptOrder(
                pool = pool,
                profiles = profiles,
                requireVision = true,
                advanceCursor = true,
                strictVisionOnly = true
            ).first().modelName
        }
        assertEquals(
            listOf(
                "sensenova-6.8-flash-lite",
                "sensenova-6.8-flash-lite",
                "sensenova-6.8-flash-lite",
                "glm-4.6v",
                "glm-4.6v",
                "glm-5v-turbo",
                "sensenova-6.8-flash-lite"
            ),
            primarySequence
        )

        // 3. Text-only pool returns EMPTY list when strictVisionOnly = true (never sends image to text model!)
        val textOnlyPool = CloudModelPoolConfig(
            enabled = true,
            strategy = CloudPoolStrategy.FAILOVER,
            routeIds = listOf(rText1, rText2)
        )
        val strictEmpty = CloudModelPoolScheduler.buildAttemptOrder(
            pool = textOnlyPool,
            profiles = profiles,
            requireVision = true,
            strictVisionOnly = true
        )
        assertTrue("Text-only pool must yield 0 vision candidates", strictEmpty.isEmpty())

        // 4. Manual visionOverride lets user calibrate a custom model as multimodal
        val overriddenPool = textOnlyPool.copy(visionOverrides = mapOf(rText2 to true))
        val overriddenVision = CloudModelPoolScheduler.buildAttemptOrder(
            pool = overriddenPool,
            profiles = profiles,
            requireVision = true,
            strictVisionOnly = true
        )
        assertEquals(listOf("glm-5.3-flashx-legal"), overriddenVision.map { it.modelName })
    }
}
