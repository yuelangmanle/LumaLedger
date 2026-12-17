package com.example

import com.example.ai.AccountBalanceScreenParser
import com.example.ai.AdvisorContextScope
import com.example.ai.LocalFinancialAdvisorEngine
import com.example.auto.OemIslandBrand
import com.example.auto.OemLiveIslandAdapter
import com.example.data.AccountEntity
import com.example.data.SavingsGoalEntity
import com.example.data.TransactionEntity
import com.example.viewmodel.FinanceDashboardState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V54FeaturesTest {

    private fun sampleState(): FinanceDashboardState {
        val now = System.currentTimeMillis()
        val accounts = listOf(
            AccountEntity(id = 1L, name = "微信钱包", type = "EWALLET", balance = 1280.50, iconKey = "wechat", accentHex = 0xFF22C55E),
            AccountEntity(id = 2L, name = "支付宝", type = "EWALLET", balance = 4320.00, iconKey = "alipay", accentHex = 0xFF0EA5E9),
            AccountEntity(id = 3L, name = "招行信用卡", type = "CREDIT", balance = 1650.00, isLiability = true, iconKey = "credit", accentHex = 0xFFF59E0B)
        )
        val txs = listOf(
            TransactionEntity(id = 1L, ledgerId = 1L, accountId = 2L, type = "INCOME", amountCny = 12000.0, originalAmount = 12000.0, categoryId = "salary", note = "月薪入账", timestamp = now),
            TransactionEntity(id = 2L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 36.0, originalAmount = 36.0, categoryId = "drink", note = "星巴克精品拿铁", timestamp = now, tagsCsv = "外卖,咖啡"),
            TransactionEntity(id = 3L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 18.0, originalAmount = 18.0, categoryId = "drink", note = "瑞幸生椰拿铁", timestamp = now, tagsCsv = "咖啡"),
            TransactionEntity(id = 4L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 320.0, originalAmount = 320.0, categoryId = "food", note = "海底捞聚餐", timestamp = now, tagsCsv = "晚餐"),
            TransactionEntity(id = 5L, ledgerId = 1L, accountId = 2L, type = "EXPENSE", amountCny = 269.0, originalAmount = 269.0, categoryId = "shopping", note = "拼多多春季外套", timestamp = now, tagsCsv = "拼多多,服饰")
        )
        val goals = listOf(
            SavingsGoalEntity(id = 1L, title = "日本京都旅行基金", targetAmount = 10000.0, currentAmount = 4200.0)
        )
        return FinanceDashboardState(
            accounts = accounts,
            cycleTransactions = txs,
            allTransactions = txs,
            yearTransactions = txs,
            savingsGoals = goals,
            monthlyIncome = 12000.0,
            monthlyExpense = 643.0,
            monthlyBalance = 11357.0,
            netWorth = 3950.50,
            totalAssets = 5600.50,
            totalLiabilities = 1650.00
        )
    }

    @Test
    fun localAdvisor_overviewGeneratesMarkdownTableAndHidesMerchantsInMinimalScope() {
        val state = sampleState()
        val normalReply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "帮我总结本周期收支对照表",
            state = state,
            scope = AdvisorContextScope.CURRENT_CYCLE
        )
        assertTrue(normalReply.contains("| 核心指标 |"))
        assertTrue(normalReply.contains("12,000.00") || normalReply.contains("12000"))

        val minimalReply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "排查隐形漏财和零碎消费",
            state = state,
            scope = AdvisorContextScope.MINIMAL
        )
        assertFalse("Minimal scope must hide merchant titles", minimalReply.contains("星巴克精品拿铁"))
        assertFalse("Must not use confusing Latte Factor jargon", minimalReply.contains("拿铁因子"))
        assertTrue(minimalReply.contains("小额高频"))
        assertTrue(minimalReply.contains("每月可无痛多存"))
        assertTrue(minimalReply.contains("|"))
    }

    @Test
    fun localAdvisor_leakageFiltersGenericPaymentNoiseAndAvoidsDoubleCounting() {
        val now = System.currentTimeMillis()
        val base = sampleState()
        val noisyTxs = base.cycleTransactions + listOf(
            TransactionEntity(id = 20L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 15.0, originalAmount = 15.0, categoryId = "food", note = "微信支付", timestamp = now, tagsCsv = "午餐"),
            TransactionEntity(id = 21L, ledgerId = 1L, accountId = 1L, type = "EXPENSE", amountCny = 18.0, originalAmount = 18.0, categoryId = "food", note = "微信支付", timestamp = now, tagsCsv = "晚餐"),
            TransactionEntity(id = 22L, ledgerId = 1L, accountId = 2L, type = "EXPENSE", amountCny = 22.0, originalAmount = 22.0, categoryId = "shopping", note = "支付宝", timestamp = now)
        )
        val noisyState = base.copy(
            cycleTransactions = noisyTxs,
            allTransactions = noisyTxs,
            yearTransactions = noisyTxs
        )
        val reply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "排查我的小额高频和隐形漏财",
            state = noisyState,
            scope = AdvisorContextScope.CURRENT_CYCLE
        )
        assertFalse("Generic payment channel titles should not pollute recurring merchants", reply.contains("**微信支付**"))
        assertFalse("Must not contain Latte Factor jargon", reply.contains("拿铁因子"))
        assertTrue(reply.contains("小额高频与隐形漏财体检"))
        assertTrue(reply.contains("日常正餐小单"))
        assertTrue(reply.contains("外卖 / 配送订单"))
        assertTrue(reply.contains("每月可无痛多存"))
    }

    @Test
    fun localAdvisor_purchaseCheckExtractsPriceAndReturnsVerdict() {
        val reply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "买前冷静评估：我想买一副 1899 元的降噪耳机值不值得买？",
            state = sampleState(),
            scope = AdvisorContextScope.CURRENT_CYCLE
        )
        assertTrue(reply.contains("1,899") || reply.contains("1899"))
        assertTrue(reply.contains("|"))
    }

    @Test
    fun localAdvisor_savingsRoadmapAndBudgetPlanWorkOffline() {
        val state = sampleState()
        val savingsReply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "帮我制定存钱达标路线图",
            state = state,
            scope = AdvisorContextScope.CURRENT_CYCLE
        )
        assertTrue(savingsReply.contains("日本京都旅行基金"))
        assertTrue(savingsReply.contains("|"))

        val budgetReply = LocalFinancialAdvisorEngine.generateReply(
            userPrompt = "生成下周期预算分配表",
            state = state,
            scope = AdvisorContextScope.CURRENT_CYCLE
        )
        assertTrue(budgetReply.contains("|"))
    }

    @Test
    fun balanceParser_detectsWeChatAlipayAndBankAndRejectsReceipts() {
        val accounts = sampleState().accounts

        val wechatLines = listOf("我的零钱", "¥1,580.25", "零钱通", "¥8,200.00", "充值", "提现")
        val wechatRes = AccountBalanceScreenParser.parseAccountBalanceScreen(
            lines = wechatLines,
            packageName = "com.tencent.mm",
            existingAccounts = accounts
        )
        assertTrue(wechatRes.isNotEmpty())
        val wallet = wechatRes.first { it.detectedName.contains("微信钱包") }
        assertEquals(1580.25, wallet.balance, 0.001)
        assertEquals(1L, wallet.matchedAccountId)

        val alipayLines = listOf("支付宝余额", "¥4,100.00", "花呗", "本月应还", "¥1,820.50")
        val alipayRes = AccountBalanceScreenParser.parseAccountBalanceScreen(
            lines = alipayLines,
            packageName = "com.eg.android.AlipayGphone",
            existingAccounts = accounts
        )
        assertTrue(alipayRes.any { it.detectedName == "支付宝" && it.balance == 4100.0 })
        assertTrue(alipayRes.any { it.detectedName == "花呗" && it.isLiability && it.balance == 1820.50 })

        // Strictly reject payment receipts
        val receiptLines = listOf("支付成功", "星巴克", "实付金额", "¥36.00", "交易单号 202612160001", "微信支付")
        assertTrue(
            AccountBalanceScreenParser.parseAccountBalanceScreen(receiptLines, "com.tencent.mm", accounts).isEmpty()
        )

        // Strictly reject payment password pages
        val pwdLines = listOf("请输入支付密码", "我的零钱", "¥1,580.25")
        assertTrue(
            AccountBalanceScreenParser.parseAccountBalanceScreen(pwdLines, "com.tencent.mm", accounts).isEmpty()
        )
    }

    @Test
    fun balanceParser_reconciliationPlanHandlesAssetAndLiabilitySigns() {
        // Asset drop: 1000 -> 850 => EXPENSE other_exp 150
        val assetDrop = AccountBalanceScreenParser.buildReconciliationPlan(1000.0, 850.0, isLiability = false, accountName = "微信钱包")
        assertEquals("EXPENSE", assetDrop.adjustmentTxType)
        assertEquals("other_exp", assetDrop.adjustmentCategoryId)
        assertEquals(150.0, assetDrop.adjustmentAmount, 0.001)

        // Asset rise: 1000 -> 1250 => INCOME other_inc 250
        val assetRise = AccountBalanceScreenParser.buildReconciliationPlan(1000.0, 1250.0, isLiability = false, accountName = "微信钱包")
        assertEquals("INCOME", assetRise.adjustmentTxType)
        assertEquals("other_inc", assetRise.adjustmentCategoryId)
        assertEquals(250.0, assetRise.adjustmentAmount, 0.001)

        // Liability rise (owed more): 1000 -> 1300 => EXPENSE other_exp 300
        val liabRise = AccountBalanceScreenParser.buildReconciliationPlan(1000.0, 1300.0, isLiability = true, accountName = "花呗")
        assertEquals("EXPENSE", liabRise.adjustmentTxType)
        assertEquals("other_exp", liabRise.adjustmentCategoryId)
        assertEquals(300.0, liabRise.adjustmentAmount, 0.001)

        // Liability drop (owed less): 1000 -> 600 => INCOME other_inc 400
        val liabDrop = AccountBalanceScreenParser.buildReconciliationPlan(1000.0, 600.0, isLiability = true, accountName = "花呗")
        assertEquals("INCOME", liabDrop.adjustmentTxType)
        assertEquals("other_inc", liabDrop.adjustmentCategoryId)
        assertEquals(400.0, liabDrop.adjustmentAmount, 0.001)

        // No change
        val unchanged = AccountBalanceScreenParser.buildReconciliationPlan(500.0, 500.0, isLiability = false, accountName = "支付宝")
        assertNull(unchanged.adjustmentTxType)
        assertEquals(0.0, unchanged.adjustmentAmount, 0.001)
    }

    @Test
    fun oemLiveIslandAdapter_detectsBrandsAndBuildsProtocolPayloads() {
        assertEquals(OemIslandBrand.XIAOMI_HYPEROS, OemLiveIslandAdapter.detectBrand("Xiaomi", "Xiaomi"))
        assertEquals(OemIslandBrand.XIAOMI_HYPEROS, OemLiveIslandAdapter.detectBrand("Redmi", "Xiaomi"))
        assertEquals(OemIslandBrand.OPPO_COLOROS, OemLiveIslandAdapter.detectBrand("OPPO", "OPPO"))
        assertEquals(OemIslandBrand.OPPO_COLOROS, OemLiveIslandAdapter.detectBrand("OnePlus", "OnePlus"))
        assertEquals(OemIslandBrand.OPPO_COLOROS, OemLiveIslandAdapter.detectBrand("realme", "realme"))
        assertEquals(OemIslandBrand.VIVO_ORIGINOS, OemLiveIslandAdapter.detectBrand("vivo", "vivo"))
        assertEquals(OemIslandBrand.VIVO_ORIGINOS, OemLiveIslandAdapter.detectBrand("iQOO", "vivo"))
        assertEquals(OemIslandBrand.HONOR_MAGICOS, OemLiveIslandAdapter.detectBrand("HONOR", "HONOR"))
        assertEquals(OemIslandBrand.MEIZU_FLYME, OemLiveIslandAdapter.detectBrand("meizu", "Meizu"))
        assertEquals(OemIslandBrand.ANDROID_16_GENERIC, OemLiveIslandAdapter.detectBrand("google", "Google", sdkInt = 36))
        assertEquals(OemIslandBrand.UNIVERSAL_OVERLAY, OemLiveIslandAdapter.detectBrand("samsung", "samsung", sdkInt = 34))

        val flymePayload = OemLiveIslandAdapter.buildOemLivePayloadMap(
            brand = OemIslandBrand.MEIZU_FLYME,
            title = "瑞幸咖啡",
            subtitle = "饮品 · 微信支付",
            chipText = "-¥16.80",
            accentColorInt = 0xFF1E293B.toInt()
        )
        assertEquals(true, flymePayload["is_live"])
        assertEquals(1, flymePayload["flyme.notification.live.type"])
        assertEquals("-¥16.80", flymePayload["notification_live_capsule_title"])

        val vivoPayload = OemLiveIslandAdapter.buildOemLivePayloadMap(
            brand = OemIslandBrand.VIVO_ORIGINOS,
            title = "瑞幸咖啡",
            subtitle = "饮品 · 微信支付",
            chipText = "-¥16.80",
            accentColorInt = 0xFF1E293B.toInt()
        )
        assertEquals(0, vivoPayload["notification.superx.operation"])
        assertEquals("FINANCE", vivoPayload["notification.superx.scene"])
        assertEquals(true, vivoPayload["notification.superx.showNotify"])

        val honorPayload = OemLiveIslandAdapter.buildOemLivePayloadMap(
            brand = OemIslandBrand.HONOR_MAGICOS,
            title = "瑞幸咖啡",
            subtitle = "饮品 · 微信支付",
            chipText = "-¥16.80",
            accentColorInt = 0xFF1E293B.toInt()
        )
        assertEquals(0, honorPayload["notification.live.operation"])
        assertEquals(true, honorPayload["com.hihonor.liveview.capsule"])

        val oppoPayload = OemLiveIslandAdapter.buildOemLivePayloadMap(
            brand = OemIslandBrand.OPPO_COLOROS,
            title = "瑞幸咖啡",
            subtitle = "饮品 · 微信支付",
            chipText = "-¥16.80",
            accentColorInt = 0xFF1E293B.toInt()
        )
        assertEquals(1, oppoPayload["oplus.capsule.status"])
        assertEquals(true, oppoPayload["android.requestPromotedOngoing"])
        assertEquals("-¥16.80", oppoPayload["android.shortCriticalText"])
    }
}
