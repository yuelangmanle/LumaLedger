package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ai.LiteRtLmEngineManager
import com.example.ai.LocalModelStoreManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches localized title`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("光羽记账", appName)
    }

    @Test
    fun `model store initializes cleanly without startup crash and supports multimodal catalog`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LocalModelStoreManager(context)
        assertTrue(store.catalog.size >= 8)
        assertTrue(store.catalog.any { it.id == "gemma4_e2b" && it.supportsVision })
        assertTrue(store.catalog.any { it.id == "qwen35_4b" })
        assertTrue(LiteRtLmEngineManager.inferVisionCapable("Gemma 4 E2B IT", "gemma4_e2b.litertlm"))
        store.refreshStorageSnapshot()
        assertTrue(store.state.value.storageDisplayPath.isNotBlank())
        val freed = store.cleanupRedundantCache("")
        assertTrue(freed >= 0L)
        store.shutdown()
    }

    @Test
    fun `main activity launches, opens and dismisses quick entry, and navigates across all five tabs`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_ledger").assertExists()

        // Open QuickEntrySheet and dismiss it (guards against bottom-sheet dismissal crashes)
        composeTestRule.onNodeWithTag("quick_add_orb").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("关闭").performClick()
        composeTestRule.waitForIdle()

        // Navigate across all 5 tabs
        composeTestRule.onNodeWithTag("nav_tab_stats").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_ai_advisor").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_savings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_profile").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_ledger").performClick()
        composeTestRule.waitForIdle()
    }
}
