package com.example

import androidx.compose.ui.geometry.Offset
import com.example.ai.LocalNlpParser
import com.example.auto.GestureTrigger
import com.example.auto.ScreenStrokeRecognizer
import com.example.data.MoneyMath
import com.example.update.AppUpdateChecker
import com.example.update.SemVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class CoreLogicUnitTest {

    // --- 1. MoneyMath Precision & Keypad Guard Tests ---
    @Test
    fun moneyMath_eliminatesFloatingPointDrift() {
        assertEquals(0.30, MoneyMath.roundCents(0.1 + 0.2), 0.0001)
        assertEquals(0.30, MoneyMath.evaluateExpression("0.1+0.2"), 0.0001)
        assertEquals(148.55, MoneyMath.evaluateExpression("120.50+38.05-10"), 0.0001)
        assertEquals(0.0, MoneyMath.evaluateExpression("10-25.50"), 0.0001)
        assertEquals(0.0, MoneyMath.evaluateExpression(""), 0.0001)
    }

    @Test
    fun moneyMath_keypadPreventsMalformedTokens() {
        assertEquals("0.", MoneyMath.appendKeypadToken("", "."))
        assertEquals("", MoneyMath.appendKeypadToken("", "+"))
        assertEquals("", MoneyMath.appendKeypadToken("", "-"))
        assertEquals("12.3", MoneyMath.appendKeypadToken("12.3", "."))
        assertEquals("12.34", MoneyMath.appendKeypadToken("12.34", "5"))
        assertEquals("12-", MoneyMath.appendKeypadToken("12+", "-"))
        assertEquals("12+3.4", MoneyMath.appendKeypadToken("12+3.", "4"))
    }

    // --- 2. Semantic Version & Repo Slug Validation Tests ---
    @Test
    fun semVer_comparesVersionsAccurately() {
        assertTrue(SemVer.isNewer("v2.1.0", "2.0.0"))
        assertTrue(SemVer.isNewer("v2.10.0", "v2.2.0"))
        assertTrue(SemVer.isNewer("2.1.0", "2.1.0-beta.1"))
        assertFalse(SemVer.isNewer("v2.1.0", "2.1.0"))
        assertFalse(SemVer.isNewer("1.9.9", "2.1.0"))
        assertEquals(0, SemVer.compare("v2.1.0", "2.1.0"))
    }

    @Test
    fun updateChecker_validatesGitHubRepoSlug() {
        assertTrue(AppUpdateChecker.isValidRepoSlug("yuelangmanle/LumaLedger"))
        assertTrue(AppUpdateChecker.isValidRepoSlug("my-org_1/luma.app"))
        assertFalse(AppUpdateChecker.isValidRepoSlug(""))
        assertFalse(AppUpdateChecker.isValidRepoSlug("onlyowner"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("https://github.com/a/b"))
        assertFalse(AppUpdateChecker.isValidRepoSlug("a/b/c"))
    }

    // --- 3. LocalNlpParser Batch & Payment Notification Tests ---
    @Test
    fun localNlpParser_parsesMultiItemParagraph() {
        val text = "早饭包子豆浆12元微信，坐地铁4块，中午和同事吃火锅AA我付了136支付宝，下午报销差旅费350进储蓄卡，晚上超市买水果54.5"
        val drafts = LocalNlpParser.parseBatchParagraph(text)
        assertEquals(5, drafts.size)
        assertEquals(12.0, drafts[0].amount, 0.01)
        assertEquals("EXPENSE", drafts[0].type)
        assertEquals(4.0, drafts[1].amount, 0.01)
        assertEquals("PENDING_AA", drafts[2].reimburseStatus)
        assertEquals("INCOME", drafts[3].type)
        assertEquals(350.0, drafts[3].amount, 0.01)
        assertEquals(54.5, drafts[4].amount, 0.01)
    }

    @Test
    fun localNlpParser_parsesWeChatPaymentAndRejectsSpam() {
        val payment = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            content = "微信支付：您已向星巴克咖啡支付38.50元"
        )
        assertNotNull(payment)
        assertEquals(38.50, payment!!.amount, 0.01)
        assertEquals("EXPENSE", payment.type)

        val spam = LocalNlpParser.parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "银行短信",
            content = "您的登录验证码是 482910，请勿泄露"
        )
        assertNull(spam)
    }

    // --- 4. ScreenStrokeRecognizer Tests ---
    @Test
    fun screenStrokeRecognizer_classifiesZVOAndIgnoresTinyTap() {
        // Tiny accidental tap -> null
        assertNull(ScreenStrokeRecognizer.classify(listOf(Offset(10f, 10f), Offset(15f, 14f))))

        // 'Z' stroke: top-left -> top-right -> bottom-left -> bottom-right
        val zStroke = buildList {
            for (i in 0..8) add(Offset(20f + i * 25f, 20f))
            for (i in 1..8) add(Offset(220f - i * 25f, 20f + i * 25f))
            for (i in 1..8) add(Offset(20f + i * 25f, 220f))
        }
        assertEquals(GestureTrigger.STROKE_Z, ScreenStrokeRecognizer.classify(zStroke))

        // 'V' stroke: top-left -> bottom-center -> top-right
        val vStroke = buildList {
            for (i in 0..8) add(Offset(20f + i * 12f, 20f + i * 25f))
            for (i in 1..8) add(Offset(116f + i * 12f, 220f - i * 25f))
        }
        assertEquals(GestureTrigger.STROKE_V, ScreenStrokeRecognizer.classify(vStroke))

        // 'O' stroke: closed circle
        val oStroke = (0..32).map { step ->
            val theta = (step / 32.0) * 2.0 * PI
            Offset(150f + (cos(theta) * 90f).toFloat(), 150f + (sin(theta) * 90f).toFloat())
        }
        assertEquals(GestureTrigger.STROKE_O, ScreenStrokeRecognizer.classify(oStroke))
    }
}
