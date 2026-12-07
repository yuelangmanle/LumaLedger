package com.example

import com.example.ai.ApilotAndroidBridge
import com.example.ai.ApilotInteropCodec
import com.example.ai.CloudReceiptEnhancer
import com.example.auto.CustomGestureConfig
import com.example.auto.GestureAppShield
import com.example.auto.NotificationHelper
import com.example.auto.VolumeKeyTriggerMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V281HotfixTest {

    @Test
    fun apilotFlatExtrasParsesPrefixedAndSnakeCaseKeys() {
        val extras = mapOf(
            "com.example.api_manager.extra.api_url" to "api.deepseek.com/v1",
            "com.example.api_manager.extra.api_key" to "sk-test-123456",
            "com.example.api_manager.extra.selected_model" to "deepseek-chat",
            "com.example.api_manager.extra.config_name" to "DeepSeek 官方"
        )
        val res = ApilotAndroidBridge.extractProfilesFromFlatExtras(extras)
        assertTrue("Expected success, got ${res.exceptionOrNull()}", res.isSuccess)
        val profile = res.getOrThrow().first()
        assertEquals("https://api.deepseek.com/v1", profile.baseUrl)
        assertEquals("sk-test-123456", profile.rawApiKey)
        assertEquals("deepseek-chat", profile.defaultModel)
        assertEquals("DeepSeek 官方", profile.name)
    }

    @Test
    fun apilotJsonDecoderUnwrapsArbitraryNestedWrapperObjects() {
        val nestedJson = """
            {
              "code": 0,
              "data": {
                "selectedConfig": {
                  "config_name": "阿里百炼视觉",
                  "api_url": "https://dashscope.aliyuncs.com/compatible-mode/v1",
                  "api_key": "sk-qwen-vl",
                  "model_id": "qwen2.5-vl-72b-instruct"
                }
              }
            }
        """.trimIndent()
        val res = ApilotInteropCodec.decodeIncomingJson(nestedJson)
        assertTrue("Expected nested JSON to parse, got ${res.exceptionOrNull()}", res.isSuccess)
        val profile = res.getOrThrow().first()
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", profile.baseUrl)
        assertEquals("qwen2.5-vl-72b-instruct", profile.defaultModel)
        assertTrue("Vision model should be detected", profile.supportsVision)
    }

    @Test
    fun hyperOsFocusParamJsonFollowsSpecAndSizeLimit() {
        val json = NotificationHelper.buildHyperOsFocusParamJson(
            title = "瑞幸咖啡",
            subtitle = "餐饮 · 微信零钱",
            amountText = "-¥18.50",
            isPositive = false,
            statusBadge = "待确认"
        )
        assertTrue("Payload must be under 3072 bytes", json.toByteArray(Charsets.UTF_8).size < 3072)
        val root = JSONObject(json)
        val paramV2 = root.getJSONObject("param_v2")
        val island = paramV2.getJSONObject("param_island")
        assertEquals(8, island.getInt("islandTimeout"))
        assertEquals(
            "-¥18.50",
            island.getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoRight")
                .getJSONObject("textInfo")
                .getString("title")
        )
        assertEquals(
            "-¥18.50",
            island.getJSONObject("smallIslandArea")
                .getJSONObject("combinePicInfo")
                .getString("title")
        )
    }

    @Test
    fun cloudReceiptEnhancerParsesThinkTagsRefundAndRefundedOrders() {
        val raw = """
            <think>分析拼多多订单列表，第一单已退款，第二单正常实付，第三单为退款到账</think>
            ```json
            {
              "items": [
                {
                  "type": "EXPENSE",
                  "amount": 59.9,
                  "categoryId": "shopping",
                  "accountHint": "微信",
                  "note": "蓝牙耳机（已退款）",
                  "isRefundedOrder": true,
                  "orderNo": "PDD20260401"
                },
                {
                  "type": "EXPENSE",
                  "amount": 128.0,
                  "categoryId": "digital",
                  "accountHint": "招商银行储蓄卡(8821)",
                  "note": "拼多多 机械键盘",
                  "tags": ["拼多多", "数码"],
                  "isRefundedOrder": false,
                  "dateLabel": "2026-04-08 14:20"
                },
                {
                  "type": "REFUND",
                  "amount": 35.5,
                  "categoryId": "shopping",
                  "accountHint": "支付宝",
                  "note": "淘宝 运动鞋退款",
                  "isRefundedOrder": false
                }
              ]
            }
            ```
        """.trimIndent()

        val drafts = CloudReceiptEnhancer.parseCloudDraftsJson(raw)
        assertEquals(3, drafts.size)

        assertTrue(drafts[0].isRefundedOrder)
        assertFalse("Refunded order should default unselected", drafts[0].selected)
        assertEquals("PDD20260401", drafts[0].orderNo)

        assertEquals("EXPENSE", drafts[1].type)
        assertEquals(128.0, drafts[1].amount, 0.001)
        assertEquals("招商银行储蓄卡(8821)", drafts[1].accountHint)
        assertTrue(drafts[1].selected)
        assertTrue(drafts[1].tags.contains("拼多多"))

        assertEquals("REFUND", drafts[2].type)
        assertEquals(35.5, drafts[2].amount, 0.001)
        assertTrue(drafts[2].selected)
    }

    @Test
    fun volumeKeyLongPressDefaultAndDouyinNotAutoBlocked() {
        assertEquals(VolumeKeyTriggerMode.LONG_PRESS_DOWN, VolumeKeyTriggerMode.fromKey("LONG_PRESS_DOWN"))
        assertEquals(VolumeKeyTriggerMode.LONG_PRESS_DOWN, VolumeKeyTriggerMode.fromKey(null))
        val cfg = CustomGestureConfig()
        assertFalse(
            "Douyin Mall should NOT be auto-blocked by default",
            GestureAppShield.isPackageBlocked("com.ss.android.ugc.aweme", cfg)
        )
        assertTrue(
            "Honor of Kings should remain auto-blocked by default",
            GestureAppShield.isPackageBlocked("com.tencent.tmgp.sgame", cfg)
        )
    }
}
