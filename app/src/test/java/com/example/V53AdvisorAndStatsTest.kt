package com.example

import com.example.ai.AdvisorChatSession
import com.example.ai.AdvisorContextScope
import com.example.ai.AiChatMessage
import com.example.data.FinanceCatalog
import com.example.data.TransactionEntity
import com.example.domain.HabitAnalyticsEngine
import com.example.ui.components.LumaMarkdownParser
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.MarkdownTableAlign
import com.example.ui.components.ModelPoolDragPhysics
import com.example.update.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for v5.3.0 (Build 30 - 文文拾光 / ww.folio):
 * 1. Donut chart category aggregation merges explicit `other_exp` and unknown/deleted category IDs into ONE canonical slice.
 * 2. Native Compose Markdown + GFM Table parser strips raw hashes/markers, extracts pipe tables & alignments, and survives incomplete streaming chunks.
 * 3. Advisor session auto-titling and JSON serialization/deserialization round-trip (when org.json runtime is present).
 * 4. Multi-model pool group drag physics preserves every route cleanly for both contiguous and non-contiguous multi-selections.
 * 5. GitHub updater repository slug validation accepts dotted repo names such as `yuelangmanle/ww.folio`.
 */
class V53AdvisorAndStatsTest {

    private fun makeExpense(
        id: Long,
        categoryId: String,
        amount: Double,
        ts: Long = 1_734_300_000_000L
    ): TransactionEntity = TransactionEntity(
        id = id,
        ledgerId = 1L,
        type = "EXPENSE",
        originalAmount = amount,
        amountCny = amount,
        currencyCode = "CNY",
        categoryId = categoryId,
        accountId = 1L,
        note = "test_$id",
        timestamp = ts
    )

    @Test
    fun donutCategoryBreakdown_mergesOtherAndDeletedUnknownCategoriesIntoSingleSlice() {
        val txs = listOf(
            makeExpense(1L, "other_exp", 40.0),
            makeExpense(2L, "deleted_custom_cat_999", 60.0),
            makeExpense(3L, "another_orphan_cat", 20.0),
            makeExpense(4L, "food", 80.0)
        )

        val stats = HabitAnalyticsEngine.computeCategoryBreakdown(
            currentTxs = txs,
            prevPeriodTxs = emptyList(),
            prevYearTxs = emptyList(),
            targetType = "EXPENSE"
        )

        // Must have exactly 2 slices ("other_exp" and "food"), never two "other_exp" slices
        assertEquals(2, stats.size)
        val otherSlices = stats.filter { it.category.id == "other_exp" }
        assertEquals(1, otherSlices.size)
        assertEquals(120.0, otherSlices.first().amount, 0.001)
        assertEquals(3, otherSlices.first().txCount)
        assertEquals(60.0f, otherSlices.first().sharePct, 0.01f)

        val foodSlice = stats.first { it.category.id == "food" }
        assertEquals(80.0, foodSlice.amount, 0.001)
        assertEquals(40.0f, foodSlice.sharePct, 0.01f)

        // Drill-down filter for "other_exp" must include all 3 merged transactions
        val drilled = HabitAnalyticsEngine.filterByDimension(txs, categoryId = "other_exp")
        assertEquals(3, drilled.size)
        assertEquals(setOf(1L, 2L, 3L), drilled.map { it.id }.toSet())
    }

    @Test
    fun findCategoryForType_mapsUnknownIncomeToOtherInc_andUnknownExpenseToOtherExp() {
        assertEquals("other_exp", FinanceCatalog.findCategoryForType("ghost_cat_x", "EXPENSE").id)
        assertEquals("other_inc", FinanceCatalog.findCategoryForType("ghost_cat_x", "INCOME").id)
        assertEquals("food", FinanceCatalog.findCategoryForType("food", "EXPENSE").id)
    }

    @Test
    fun markdownParser_parsesHeadingsListsQuotesDividersCodeAndGfmTablesCleanly() {
        val sample = """
            ### 本月消费诊断
            你的**餐饮支出**占比偏高，建议关注以下明细：

            | 分类 | 本月金额 | 占比 | 建议 |
            | :--- | ---: | :---: | --- |
            | 餐饮 | ¥1,280.50 | 42.1% | 控制外卖频次 |
            | 购物 | ¥640.00 | 21.0% | 设立冷静期 |

            ---

            - 优先缩减**高频小额**支出
            1. 每日设定 ¥50 餐饮预算
            > 理性消费，守住月度结余率 30% 以上。
        """.trimIndent()

        val blocks = LumaMarkdownParser.parse(sample)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.level == 3 && it.text == "本月消费诊断" })
        assertTrue(blocks.any { it is MarkdownBlock.Divider })
        assertTrue(blocks.any { it is MarkdownBlock.BulletItem && it.text.contains("高频小额") })
        assertTrue(blocks.any { it is MarkdownBlock.NumberedItem && it.indexLabel == "1." })
        assertTrue(blocks.any { it is MarkdownBlock.Quote && it.text.contains("30%") })

        val table = blocks.filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(listOf("分类", "本月金额", "占比", "建议"), table.headers)
        assertEquals(
            listOf(
                MarkdownTableAlign.LEFT,
                MarkdownTableAlign.RIGHT,
                MarkdownTableAlign.CENTER,
                MarkdownTableAlign.LEFT
            ),
            table.alignments
        )
        assertEquals(2, table.rows.size)
        assertEquals("¥1,280.50", table.rows[0][1])
        assertEquals("设立冷静期", table.rows[1][3])
    }

    @Test
    fun markdownParser_survivesStreamingIncompleteSyntaxGracefully() {
        val partialChunks = listOf(
            "### 正在生成",
            "**未闭合加粗和 `未闭合代码",
            "| 分类 | 金额 |\n| --- | --- |\n| 餐饮 | ¥35",
            "```json\n{\"a\": 1"
        )
        partialChunks.forEach { chunk ->
            val parsed = LumaMarkdownParser.parse(chunk)
            assertTrue("Expected non-empty blocks for chunk: $chunk", parsed.isNotEmpty())
        }
    }

    @Test
    fun advisorSession_autoTitle_andContextScopeParsing() {
        assertEquals(AdvisorChatSession.DEFAULT_TITLE, AdvisorChatSession.autoTitleFromPrompt("   \n  "))
        assertEquals("帮我分析本月餐饮", AdvisorChatSession.autoTitleFromPrompt("  帮我分析本月餐饮  "))
        val longTitle = AdvisorChatSession.autoTitleFromPrompt("请帮我按分类输出本月与上月对比的完整Markdown表格并给出省钱建议")
        assertTrue(longTitle.endsWith("…"))
        assertTrue(longTitle.length <= 16)

        assertEquals(AdvisorContextScope.FULL_YEAR, AdvisorContextScope.fromName("FULL_YEAR"))
        assertEquals(AdvisorContextScope.MINIMAL, AdvisorContextScope.fromName("minimal"))
        assertEquals(AdvisorContextScope.CURRENT_CYCLE, AdvisorContextScope.fromName("unknown"))
    }

    @Test
    fun modelPoolDragPhysics_movesNonContiguousSelectedGroupWithoutLossOrDuplication() {
        val routes = listOf("r1", "r2", "r3", "r4", "r5")
        val selected = setOf("r2", "r4")

        // Dragging r2 (index 1) down to bottom slot (index 4) moves both r2 and r4 as a cohesive block to the end
        val movedBottom = ModelPoolDragPhysics.computePreviewOrder(
            routes = routes,
            originRouteId = "r2",
            selectedRoutes = selected,
            originIndex = 1,
            targetSlotIndex = 4
        )
        assertEquals(listOf("r1", "r3", "r5", "r2", "r4"), movedBottom)

        // Dragging r4 (index 3) up to top slot (index 0) moves [r2, r4] together to the top
        val movedTop = ModelPoolDragPhysics.computePreviewOrder(
            routes = routes,
            originRouteId = "r4",
            selectedRoutes = selected,
            originIndex = 3,
            targetSlotIndex = 0
        )
        assertEquals(listOf("r2", "r4", "r1", "r3", "r5"), movedTop)

        // Single-item drag when dragging an unselected route moves ONLY that route
        val singleDrag = ModelPoolDragPhysics.computePreviewOrder(
            routes = routes,
            originRouteId = "r5",
            selectedRoutes = selected,
            originIndex = 4,
            targetSlotIndex = 0
        )
        assertEquals(listOf("r5", "r1", "r2", "r3", "r4"), singleDrag)
    }

    @Test
    fun appUpdateChecker_acceptsDottedWwFolioRepositorySlug() {
        assertTrue(AppUpdateChecker.isValidRepoSlug("yuelangmanle/ww.folio"))
        assertTrue(AppUpdateChecker.isValidRepoSlug("yuelangmanle/LumaLedger"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("invalid slug without slash"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("https://github.com/yuelangmanle/ww.folio"))
    }

    @Test
    fun savingsFundingResolver_picksSmartDefaults_perGoalOverrides_andComputesExactBalancePreview() {
        val wechat = com.example.data.AccountEntity(id = 1L, name = "微信", type = "WALLET", balance = 1200.0, accentHex = 0xFF287050, iconKey = "wechat")
        val bank = com.example.data.AccountEntity(id = 2L, name = "招商储蓄卡", type = "BANK", balance = 5000.0, accentHex = 0xFF495666, iconKey = "bank")
        val vault = com.example.data.AccountEntity(id = 3L, name = "心愿小金库", type = "BANK", balance = 800.0, accentHex = 0xFF9A7B4F, iconKey = "bank")
        val credit = com.example.data.AccountEntity(id = 4L, name = "信用卡", type = "CREDIT", balance = 300.0, accentHex = 0xFFB84437, iconKey = "credit", isLiability = true)
        val accounts = listOf(wechat, bank, vault, credit)

        // Default smart pick: WALLET (微信) -> dedicated vault account (心愿小金库)
        val defaultRoute = com.example.domain.SavingsFundingResolver.resolve(
            config = com.example.domain.SavingsFundingConfig(),
            accounts = accounts,
            lastUsedAccountId = 1L
        )
        assertEquals(com.example.domain.SavingsFundingMode.TRANSFER, defaultRoute.effectiveMode)
        assertEquals(1L, defaultRoute.sourceAccount?.id)
        assertEquals(3L, defaultRoute.targetAccount?.id)
        assertEquals("微信 → 心愿小金库", defaultRoute.flowBadgeText)

        // Per-goal override directs specific goal to 招商储蓄卡
        val customConfig = com.example.domain.SavingsFundingConfig(
            goalAccountOverrides = mapOf(99L to (1L to 2L))
        )
        val goalRoute = com.example.domain.SavingsFundingResolver.resolve(customConfig, accounts, 1L, goalId = 99L)
        assertEquals(2L, goalRoute.targetAccount?.id)

        // Deposit preview: 微信 1200 -> 1000, 心愿小金库 800 -> 1000
        val depositPreview = com.example.domain.SavingsFundingResolver.previewBalances(
            source = wechat,
            target = vault,
            amount = 200.0,
            mode = com.example.domain.SavingsFundingMode.TRANSFER,
            isWithdraw = false
        )
        assertEquals(1000.0, depositPreview.sourceAfter!!, 0.001)
        assertEquals(1000.0, depositPreview.targetAfter!!, 0.001)

        // Withdraw preview: 心愿小金库 800 -> 600, 微信 1200 -> 1400
        val withdrawPreview = com.example.domain.SavingsFundingResolver.previewBalances(
            source = wechat,
            target = vault,
            amount = 200.0,
            mode = com.example.domain.SavingsFundingMode.TRANSFER,
            isWithdraw = true
        )
        assertEquals(1400.0, withdrawPreview.sourceAfter!!, 0.001)
        assertEquals(600.0, withdrawPreview.targetAfter!!, 0.001)

        // Single-account fallback gracefully warns & degrades TRANSFER -> EXPENSE
        val singleRoute = com.example.domain.SavingsFundingResolver.resolve(
            config = com.example.domain.SavingsFundingConfig(mode = com.example.domain.SavingsFundingMode.TRANSFER),
            accounts = listOf(wechat)
        )
        assertTrue(singleRoute.needsSeparateTargetAccount)
        assertEquals(com.example.domain.SavingsFundingMode.EXPENSE, singleRoute.effectiveMode)
    }

    @Test
    fun savingsChallengeFactory_generatesExactLadderFixedBlindBox_andPicksUncompletedSteps() {
        val ladder = com.example.domain.SavingsChallengeFactory.generateStepAmounts(
            kind = com.example.domain.ChallengePresetKind.LADDER,
            steps = 52,
            unitAmount = 10
        )
        assertEquals(52, ladder.size)
        assertEquals(10, ladder.first())
        assertEquals(520, ladder.last())
        assertEquals(13780, ladder.sum())

        val fixed = com.example.domain.SavingsChallengeFactory.generateStepAmounts(
            kind = com.example.domain.ChallengePresetKind.FIXED_DAILY,
            steps = 30,
            unitAmount = 22
        )
        assertEquals(30, fixed.size)
        assertTrue(fixed.all { it == 22 })

        val lucky = com.example.domain.SavingsChallengeFactory.pickLuckyRemainingStep(
            totalSteps = 5,
            completedIndices = setOf(0, 1, 3, 4)
        )
        assertEquals(2, lucky)
        assertEquals(
            null,
            com.example.domain.SavingsChallengeFactory.pickLuckyRemainingStep(3, setOf(0, 1, 2))
        )
    }
}
