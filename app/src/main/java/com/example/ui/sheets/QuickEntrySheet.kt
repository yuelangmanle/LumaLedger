package com.example.ui.sheets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.DraftMatchOrigin
import com.example.ai.LocalRuleEngine
import com.example.ai.ParsedTransactionDraft
import com.example.ai.RuleTraceReport
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import com.example.data.normalizeTagsList
import com.example.ui.components.LocalLumaDismiss
import com.example.ui.components.LumaBottomSheet
import com.example.ui.components.LumaCalendarDatePickerDialog
import com.example.ui.components.LumaCompactGlassActionPill
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaFrostedCloseButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.QuickModelTriggerBar
import com.example.ui.components.epochMillisToDayKey
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.media.TransactionMediaAttachment
import com.example.media.TransactionMediaCodec
import com.example.ui.components.MemoryVaultUiBridge
import com.example.ui.components.TransactionMemorySection
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.QuickEntryTab
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickEntrySheet(
    state: FinanceDashboardState,
    aiState: AiUiState,
    initialTab: QuickEntryTab,
    initialManualFlowIdx: Int = 0,
    editingTx: TransactionEntity?,
    incomingText: String?,
    incomingImageUri: Uri?,
    backgroundParseRunningCount: Int = 0,
    onDismiss: () -> Unit,
    onSaveSingle: (TransactionEntity, TransactionEntity?) -> Unit,
    onSaveQuickTemplate: ((title: String, type: String, amount: Double, currencyCode: String, categoryId: String, accountId: Long, tagsCsv: String, note: String) -> Unit)? = null,
    onCreateCustomCategory: (name: String, type: String, iconKey: String, colorHex: Long) -> Unit = { _, _, _, _ -> },
    onDeleteCustomCategory: (String) -> Unit = {},
    onAddCustomTags: (List<String>) -> Unit = {},
    onParseNaturalText: (String, Boolean) -> Unit,
    onParseLocalTextOnly: (String) -> Unit = { onParseNaturalText(it, false) },
    onParseReceiptUris: (List<Uri>, String, Boolean) -> Unit,
    onCancelActiveParse: () -> Unit = {},
    onEnqueueBackgroundParseText: (String) -> Unit = {},
    onEnqueueBackgroundParseReceipts: (List<Uri>, String) -> Unit = { _, _ -> },
    onUpdateDraft: (ParsedTransactionDraft, Boolean) -> Unit,
    onSaveBatchDrafts: (List<ParsedTransactionDraft>, String, Long?) -> Unit,
    onPreviewLocalRules: (String) -> RuleTraceReport = { LocalRuleEngine.evaluateWithTrace(it) },
    onOpenRuleStudio: () -> Unit = {},
    onSetReceiptCloudVisionFallback: (Boolean) -> Unit = {},
    onSetScenarioRoute: (AiScenario, String) -> Unit = { _, _ -> },
    memoryBridge: MemoryVaultUiBridge? = null,
    wrapInDialogSheet: Boolean = true
) {
    val luma = LocalLumaColors.current
    var activeTabIdx by remember(initialTab) { mutableIntStateOf(QuickEntryTab.entries.indexOf(initialTab).coerceAtLeast(0)) }

    // Manual Entry State
    var flowIdx by remember(editingTx, initialManualFlowIdx) {
        mutableIntStateOf(
            when (editingTx?.type) {
                "INCOME" -> 1
                "TRANSFER" -> 2
                "EXPENSE" -> 0
                else -> initialManualFlowIdx.coerceIn(0, 2)
            }
        )
    }
    var amountExpr by remember(editingTx) {
        mutableStateOf(editingTx?.originalAmount?.let { String.format(Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') } ?: "")
    }
    var selectedCategoryId by remember(editingTx, flowIdx) {
        val validPool = if (flowIdx == 1) FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
        val candidate = editingTx?.categoryId
        val resolved = if (candidate != null && validPool.any { it.id == candidate }) {
            candidate
        } else {
            if (flowIdx == 1) "salary" else "food"
        }
        mutableStateOf(resolved)
    }
    // Remember last-used account for heavy users so they never have to re-pick it every time!
    var selectedAccountId by remember(editingTx, state.accounts, state.prefs.lastUsedAccountId) {
        val preferred = state.prefs.lastUsedAccountId.takeIf { id ->
            id == TransactionEntity.NO_ACCOUNT_ID || (id > 0L && state.accounts.any { it.id == id })
        }
        mutableLongStateOf(editingTx?.accountId ?: preferred ?: state.accounts.firstOrNull()?.id ?: 1L)
    }
    var targetAccountId by remember(editingTx, state.accounts) {
        mutableLongStateOf(
            editingTx?.targetAccountId ?: state.accounts.drop(1).firstOrNull()?.id ?: state.accounts.firstOrNull()?.id ?: 1L
        )
    }
    LaunchedEffect(flowIdx, state.accounts) {
        if (flowIdx == 2 && state.accounts.isNotEmpty()) {
            if (selectedAccountId <= 0L || state.accounts.none { it.id == selectedAccountId }) {
                selectedAccountId = state.accounts.first().id
            }
            if (targetAccountId <= 0L || targetAccountId == selectedAccountId || state.accounts.none { it.id == targetAccountId }) {
                targetAccountId = state.accounts.firstOrNull { it.id != selectedAccountId }?.id ?: selectedAccountId
            }
        }
    }
    var currencyCode by remember(editingTx, state.selectedLedger) {
        mutableStateOf(editingTx?.currencyCode ?: state.selectedLedger?.defaultCurrency ?: "CNY")
    }
    var note by remember(editingTx) { mutableStateOf(editingTx?.note ?: "") }
    var reimburseMode by remember(editingTx) { mutableStateOf(editingTx?.reimburseStatus ?: "NONE") }
    var aaPeopleCount by remember { mutableIntStateOf(2) }
    var selectedDateMillis by remember(editingTx, state.selectedDayFilterMillis) {
        mutableLongStateOf(editingTx?.timestamp ?: state.selectedDayFilterMillis ?: System.currentTimeMillis())
    }
    var showManualCalendarPicker by remember { mutableStateOf(false) }
    var showCustomCategoryCreator by remember { mutableStateOf(false) }

    // Multi-Tag & Quick Template State
    var selectedTags by remember(editingTx) {
        mutableStateOf(editingTx?.parsedTags?.toSet() ?: emptySet())
    }
    var autoAppliedMealTag by remember(editingTx) { mutableStateOf<String?>(null) }
    var userDismissedAutoMealTag by remember(editingTx) { mutableStateOf(false) }
    LaunchedEffect(flowIdx, selectedCategoryId, selectedDateMillis, editingTx) {
        if (editingTx != null) return@LaunchedEffect
        val isFoodExpense = flowIdx == 0 && selectedCategoryId == "food"
        if (isFoodExpense) {
            if (!userDismissedAutoMealTag) {
                val expectedMealTag = com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(selectedDateMillis)
                val hasOtherManualMealTag = selectedTags.any {
                    it in com.example.ai.SmartTaggingEngine.MEAL_TIME_TAGS && it != autoAppliedMealTag
                }
                if (!hasOtherManualMealTag) {
                    val cleaned = autoAppliedMealTag?.let { selectedTags - it } ?: selectedTags
                    selectedTags = cleaned + expectedMealTag
                    autoAppliedMealTag = expectedMealTag
                }
            }
        } else {
            val prevAuto = autoAppliedMealTag
            if (prevAuto != null) {
                selectedTags = selectedTags - prevAuto
                autoAppliedMealTag = null
            }
        }
    }
    var customTagInput by remember(editingTx) { mutableStateOf("") }
    var journalBody by remember(editingTx) { mutableStateOf(editingTx?.journalBody ?: "") }
    var mediaAttachments by remember(editingTx) {
        mutableStateOf(editingTx?.parsedMediaAttachments ?: emptyList())
    }
    var saveAsTemplate by remember(editingTx) { mutableStateOf(false) }
    var templateTitle by remember(editingTx) { mutableStateOf("") }

    // AI Single / Multi-Receipt & Batch State
    var aiSingleInput by remember(incomingText) { mutableStateOf(incomingText ?: "") }
    var aiBatchInput by remember(incomingText) { mutableStateOf(incomingText ?: "") }
    var pickedPhotoUris by remember(incomingImageUri) {
        mutableStateOf<List<Uri>>(listOfNotNull(incomingImageUri))
    }
    var previewPhotoUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(incomingText) {
        if (!incomingText.isNullOrBlank()) {
            aiSingleInput = incomingText
            aiBatchInput = incomingText
        }
    }
    LaunchedEffect(incomingImageUri) {
        if (incomingImageUri != null && incomingImageUri !in pickedPhotoUris) {
            pickedPhotoUris = pickedPhotoUris + incomingImageUri
        }
    }

    // Zero-permission Android Multi-Photo Picker (Google Play Policy compliant, up to 9 receipts at once)
    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9)
    ) { uris ->
        if (uris.isNotEmpty()) {
            pickedPhotoUris = (pickedPhotoUris + uris).distinct().take(9)
        }
    }

    val sheetScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    LaunchedEffect(aiState.parseResult, aiState.parseError) {
        val currentTab = QuickEntryTab.entries.getOrElse(activeTabIdx) { QuickEntryTab.MANUAL }
        if ((currentTab == QuickEntryTab.AI_SINGLE || currentTab == QuickEntryTab.AI_BATCH) &&
            (aiState.parseResult != null || aiState.parseError != null)
        ) {
            delay(80L)
            if (sheetScrollState.maxValue > 0) {
                sheetScrollState.animateScrollTo((sheetScrollState.value + 360).coerceAtMost(sheetScrollState.maxValue))
            }
        }
    }

    val sheetBody: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .verticalScroll(sheetScrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sheet Header + Live Background Queue Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = when {
                            editingTx != null && editingTx.id > 0L -> "编辑账单"
                            editingTx != null -> "编辑待审账单"
                            else -> "文文拾光极速记账"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (backgroundParseRunningCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(luma.champagne.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(10.dp),
                                strokeWidth = 1.6.dp,
                                color = luma.champagne
                            )
                            Text(
                                text = "后台队列 $backgroundParseRunningCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (editingTx == null) {
                        Box(
                            modifier = Modifier
                                .testTag("quick_entry_rule_studio_chip")
                                .clip(RoundedCornerShape(11.dp))
                                .background(luma.champagne.copy(alpha = 0.14f))
                                .border(0.7.dp, luma.champagne.copy(alpha = 0.40f), RoundedCornerShape(11.dp))
                                .clickable { onOpenRuleStudio() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "规则工坊",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    val smoothDismiss = LocalLumaDismiss.current ?: onDismiss
                    LumaFrostedCloseButton(onClick = smoothDismiss)
                }
            }

            if (editingTx == null) {
                LumaSegmentedControl(
                    items = QuickEntryTab.entries.map { it.title },
                    selectedIndex = activeTabIdx,
                    onSelect = { activeTabIdx = it }
                )
            }

            AnimatedContent(
                targetState = QuickEntryTab.entries[activeTabIdx],
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val dir = if (forward) 1 else -1
                    (fadeIn(animationSpec = tween(190)) + slideInHorizontally(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                        initialOffsetX = { dir * (it / 7) }
                    )) togetherWith (fadeOut(animationSpec = tween(140)) + slideOutHorizontally(
                        animationSpec = tween(160),
                        targetOffsetX = { -dir * (it / 9) }
                    ))
                },
                label = "quick_entry_tab_content"
            ) { currentEntryTab ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                when (currentEntryTab) {
                // ============ 1. MANUAL ENTRY WITH EXPANDED/CUSTOM CATEGORIES, TAGS & CALCULATOR ============
                QuickEntryTab.MANUAL -> {
                    LumaSegmentedControl(
                        items = listOf("支出", "收入", "账户转账"),
                        selectedIndex = flowIdx,
                        onSelect = {
                            flowIdx = it
                            if (it == 1 && FinanceCatalog.incomeCategories.none { c -> c.id == selectedCategoryId }) {
                                selectedCategoryId = "salary"
                            } else if (it == 0 && FinanceCatalog.expenseCategories.none { c -> c.id == selectedCategoryId }) {
                                selectedCategoryId = "food"
                            }
                            if (it == 2 && selectedAccountId <= 0L) {
                                selectedAccountId = state.accounts.firstOrNull()?.id ?: 1L
                            }
                        }
                    )

                    // Live Amount Display + Expression Evaluation Preview + Currency Selector
                    val cur = FinanceCatalog.findCurrency(currencyCode)
                    val evalValue = MoneyMath.evaluateExpression(amountExpr)
                    val hasMathOperator = remember(amountExpr) {
                        amountExpr.any { it == '+' || it == '-' || it == '*' || it == '/' || it == '×' || it == '÷' }
                    }
                    LumaGlassCard(contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${cur.symbol}${amountExpr.ifBlank { "0.00" }}",
                                    style = LumaMoneyLargeStyle,
                                    color = when (flowIdx) {
                                        1 -> luma.incomeGreen
                                        2 -> luma.champagne
                                        else -> luma.textPrimary
                                    }
                                )
                                if (hasMathOperator && evalValue > 0.0) {
                                    Text(
                                        text = "= ${cur.symbol}${String.format(Locale.US, "%.2f", evalValue)}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("manual_expr_eval_preview")
                                    )
                                }
                                if (currencyCode != "CNY" && evalValue > 0) {
                                    Text(
                                        text = "约合人民币 ¥${String.format(Locale.US, "%.2f", MoneyMath.roundCents(evalValue * cur.defaultRateToCny))} (汇率 ${cur.defaultRateToCny})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(FinanceCatalog.currencies) { c ->
                                val active = c.code == currencyCode
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) luma.fabContainer else luma.hairline)
                                        .clickable { currencyCode = c.code }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${c.code} ${c.symbol}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) luma.fabContent else luma.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    // Expanded Category Grid + Time-of-Day Smart Quick Pick + Custom Category Creator (hidden for transfer)
                    if (flowIdx != 2) {
                        val cats = remember(flowIdx, state.prefs.customCategories) {
                            if (flowIdx == 1) FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                        }
                        if (editingTx == null && flowIdx == 0) {
                            val timeSmartSuggestions = remember(cats) {
                                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                                val (slotLabel, ids) = when (hour) {
                                    in 6..9 -> "清晨通勤" to listOf("food", "transport", "coffee")
                                    in 10..14 -> "午间高频" to listOf("food", "coffee", "shopping")
                                    in 15..17 -> "下午茶歇" to listOf("coffee", "food", "shopping")
                                    in 18..20 -> "晚归用餐" to listOf("food", "transport", "grocery")
                                    else -> "夜间高频" to listOf("shopping", "entertainment", "food")
                                }
                                slotLabel to ids.mapNotNull { id -> cats.firstOrNull { it.id == id } }
                            }
                            if (timeSmartSuggestions.second.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${timeSmartSuggestions.first}:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textTertiary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    timeSmartSuggestions.second.forEach { quickCat ->
                                        val isQuickSel = selectedCategoryId == quickCat.id
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isQuickSel) quickCat.color.copy(alpha = 0.22f) else luma.subtleFill)
                                                .border(
                                                    0.6.dp,
                                                    if (isQuickSel) quickCat.color.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable { selectedCategoryId = quickCat.id }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(quickCat.icon, contentDescription = null, tint = quickCat.color, modifier = Modifier.size(12.dp))
                                            Text(
                                                text = quickCat.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isQuickSel) quickCat.color else luma.textSecondary,
                                                fontWeight = if (isQuickSel) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            cats.forEach { cat ->
                                val sel = selectedCategoryId == cat.id
                                Row(
                                    modifier = Modifier
                                        .lumaTactilePress(pressedScale = 0.94f) {
                                            selectedCategoryId = cat.id
                                        }
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(if (sel) cat.color else luma.glassSurface)
                                        .border(0.7.dp, if (sel) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(13.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(cat.icon, contentDescription = null, tint = if (sel) Color.White else cat.color, modifier = Modifier.size(15.dp))
                                    Text(cat.name, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else luma.textPrimary)
                                    if (cat.isCustom && sel) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "删除自定义分类",
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clickable {
                                                    onDeleteCustomCategory(cat.id)
                                                    selectedCategoryId = if (flowIdx == 1) "salary" else "food"
                                                }
                                        )
                                    }
                                }
                            }
                            // "+ 自定义" Pill
                            Row(
                                modifier = Modifier
                                    .testTag("add_custom_category_chip")
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(luma.champagne.copy(alpha = 0.14f))
                                    .border(0.8.dp, luma.champagne.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                                    .clickable { showCustomCategoryCreator = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(15.dp))
                                Text("自定义", style = MaterialTheme.typography.labelMedium, color = luma.champagne, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Account Selector (+ Target Account for Transfer)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (flowIdx == 2) "转出账户" else "资金账户（可选不记录账户）",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (flowIdx != 2) {
                                item(key = "acc_none") {
                                    val sel = selectedAccountId == TransactionEntity.NO_ACCOUNT_ID
                                    Box(
                                        modifier = Modifier
                                            .testTag("account_pill_none")
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (sel) luma.fabContainer else luma.glassSurface)
                                            .border(0.7.dp, if (sel) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                            .clickable { selectedAccountId = TransactionEntity.NO_ACCOUNT_ID }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = "不记录账户",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (sel) luma.fabContent else luma.textSecondary,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            items(state.accounts) { acc ->
                                val sel = acc.id == selectedAccountId
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (sel) Color(acc.accentHex) else luma.glassSurface)
                                        .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                        .clickable {
                                            selectedAccountId = acc.id
                                            if (flowIdx == 2 && targetAccountId == acc.id) {
                                                state.accounts.firstOrNull { it.id != acc.id }?.let { alt ->
                                                    targetAccountId = alt.id
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(acc.name, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else luma.textPrimary)
                                }
                            }
                        }
                        if (flowIdx == 2) {
                            Text("转入账户（不能与转出账户相同）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                            val distinctTargets = state.accounts.filter { it.id != selectedAccountId }
                            if (distinctTargets.isEmpty()) {
                                Text("请先在「存钱 → 资产账户」新增至少两个账户后再互转。", style = MaterialTheme.typography.labelSmall, color = luma.warningAmber)
                            } else {
                                if (targetAccountId == selectedAccountId) {
                                    targetAccountId = distinctTargets.first().id
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(distinctTargets) { acc ->
                                        val sel = acc.id == targetAccountId
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (sel) Color(acc.accentHex) else luma.glassSurface)
                                                .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                                .clickable { targetAccountId = acc.id }
                                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                        ) {
                                            Text(acc.name, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else luma.textPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Rich Multi-Tag Selector Strip (22+ presets + persistent custom tags)
                    if (flowIdx != 2) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(LumaIcons.Label, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(15.dp))
                                    Text("账单标签（可多选，自动记忆新标签）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                                }
                                if (autoAppliedMealTag != null && autoAppliedMealTag in selectedTags) {
                                    Text(
                                        text = "已按时间自动打 #$autoAppliedMealTag · 轻点取消",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne
                                    )
                                }
                            }
                            val displayTags = remember(selectedTags, state.allKnownTags) {
                                (selectedTags.toList() + state.allKnownTags).distinct()
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(displayTags, key = { it }) { tag ->
                                    val active = tag in selectedTags
                                    Box(
                                        modifier = Modifier
                                            .testTag("manual_tag_chip_$tag")
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (active) luma.champagne else luma.glassSurface)
                                            .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(11.dp))
                                            .clickable {
                                                if (active) {
                                                    selectedTags = selectedTags - tag
                                                    if (tag == autoAppliedMealTag) {
                                                        userDismissedAutoMealTag = true
                                                        autoAppliedMealTag = null
                                                    }
                                                } else {
                                                    selectedTags = selectedTags + tag
                                                    if (tag in com.example.ai.SmartTaggingEngine.MEAL_TIME_TAGS) {
                                                        userDismissedAutoMealTag = false
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (active) "#$tag ×" else "#$tag",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (active) Color.White else luma.textSecondary,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LumaTextField(
                                    value = customTagInput,
                                    onValueChange = { customTagInput = it },
                                    label = "自定义标签",
                                    placeholder = "如：京都、宠物、健身",
                                    modifier = Modifier.weight(1f)
                                )
                                LumaCompactGlassActionPill(
                                    text = "添加",
                                    icon = Icons.Rounded.Add,
                                    filled = customTagInput.isNotBlank(),
                                    onClick = {
                                        val parsed = normalizeTagsList(customTagInput)
                                        if (parsed.isNotEmpty()) {
                                            selectedTags = selectedTags + parsed
                                            onAddCustomTags(parsed)
                                            customTagInput = ""
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Reimburse / AA Split Toggle (for Expense)
                    if (flowIdx == 0) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("NONE" to "普通消费", "PENDING_REIMBURSE" to "待报销", "PENDING_AA" to "AA垫付").forEach { (code, label) ->
                                val active = reimburseMode == code
                                Box(
                                    modifier = Modifier
                                        .lumaTactilePress(onClick = { reimburseMode = code })
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) luma.warningAmber else luma.glassSurface)
                                        .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) Color.White else luma.textSecondary,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                            if (reimburseMode == "PENDING_AA") {
                                val liveTotal = MoneyMath.evaluateExpression(amountExpr)
                                val perPerson = if (liveTotal > 0.0) liveTotal / aaPeopleCount.toDouble() else 0.0
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(luma.champagne.copy(alpha = 0.14f))
                                        .border(0.7.dp, luma.champagne.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(luma.glassSurface)
                                            .lumaTactilePress(onClick = { if (aaPeopleCount > 2) aaPeopleCount -= 1 })
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                            .testTag("aa_stepper_minus"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "−",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (aaPeopleCount > 2) luma.champagne else luma.textTertiary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = if (perPerson > 0.0) {
                                            "${aaPeopleCount}人AA · 人均¥${String.format(Locale.US, "%.2f", perPerson)}"
                                        } else {
                                            "${aaPeopleCount}人AA"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = luma.champagne,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(luma.glassSurface)
                                            .lumaTactilePress(onClick = { if (aaPeopleCount < 20) aaPeopleCount += 1 })
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                            .testTag("aa_stepper_plus"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "+",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (aaPeopleCount < 20) luma.champagne else luma.textTertiary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Full Calendar Date Selector (available for BOTH new & edited transactions!)
                    val todayKey = remember { epochMillisToDayKey(System.currentTimeMillis()) }
                    val yesterdayKey = remember {
                        epochMillisToDayKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis)
                    }
                    val beforeYesterdayKey = remember {
                        epochMillisToDayKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -2) }.timeInMillis)
                    }
                    val selectedDayKey = remember(selectedDateMillis) { epochMillisToDayKey(selectedDateMillis) }
                    val isCustomDate = selectedDayKey != todayKey && selectedDayKey != yesterdayKey && selectedDayKey != beforeYesterdayKey
                    val customDateLabel = remember(selectedDateMillis) {
                        SimpleDateFormat("M月d日", Locale.CHINA).format(Date(selectedDateMillis))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("记账日期", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(
                                items = listOf(
                                    Triple(0, "今天", todayKey),
                                    Triple(1, "昨天", yesterdayKey),
                                    Triple(2, "前天", beforeYesterdayKey)
                                ),
                                key = { "date_opt_${it.first}" }
                            ) { (offset, label, key) ->
                                val active = selectedDayKey == key
                                Box(
                                    modifier = Modifier
                                        .lumaTactilePress(
                                            onClick = {
                                                selectedDateMillis = Calendar.getInstance().apply {
                                                    if (offset > 0) add(Calendar.DAY_OF_YEAR, -offset)
                                                }.timeInMillis
                                            }
                                        )
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) luma.fabContainer else luma.subtleFill)
                                        .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) luma.fabContent else luma.textSecondary,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                }
                            }
                            item(key = "date_opt_calendar") {
                                Box(
                                    modifier = Modifier
                                        .testTag("manual_calendar_date_button")
                                        .lumaTactilePress(onClick = { showManualCalendarPicker = true })
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isCustomDate) luma.champagne else luma.subtleFill)
                                        .border(
                                            0.7.dp,
                                            if (isCustomDate) Color.Transparent else luma.champagne.copy(alpha = 0.40f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (isCustomDate) "$customDateLabel ▾" else "选日期 ▾",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCustomDate) Color.White else luma.champagne,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    LumaTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = "账单备注",
                        placeholder = "如：黄焖鸡米饭、和朋友喝奶茶",
                        modifier = Modifier.testTag("manual_note_input")
                    )

                    if (memoryBridge != null) {
                        TransactionMemorySection(
                            journalBody = journalBody,
                            onJournalBodyChange = { journalBody = it },
                            attachments = mediaAttachments,
                            onAttachmentsChange = { next, _ -> mediaAttachments = next },
                            bridge = memoryBridge
                        )
                    }

                    if (editingTx == null && flowIdx != 2 && onSaveQuickTemplate != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.glassSurface)
                                .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(LumaIcons.BookmarkAdd, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(17.dp))
                                Text("同时存为常用速记模板", style = MaterialTheme.typography.labelLarge, color = luma.textPrimary)
                            }
                            Switch(checked = saveAsTemplate, onCheckedChange = { saveAsTemplate = it })
                        }
                        if (saveAsTemplate) {
                            LumaTextField(
                                value = templateTitle,
                                onValueChange = { templateTitle = it },
                                label = "模板短名",
                                placeholder = "留空默认用备注或分类名"
                            )
                        }
                    }

                    // Live Calculator Expression & Result Readout Bar (always visible right above the keypad!)
                    val curSymbol = FinanceCatalog.findCurrency(currencyCode).symbol
                    val liveEvaluated = MoneyMath.evaluateExpression(amountExpr)
                    val hasOperator = amountExpr.contains('+') || amountExpr.contains('-')
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_keypad_live_display")
                            .clip(RoundedCornerShape(16.dp))
                            .background(luma.subtleFill)
                            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = if (hasOperator) "计算算式" else "当前金额",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textTertiary
                            )
                            Text(
                                text = if (amountExpr.isBlank()) "${curSymbol}0.00" else "$curSymbol$amountExpr",
                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                color = if (amountExpr.isBlank()) luma.textTertiary else luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasOperator && liveEvaluated > 0.0) {
                                Text(
                                    text = "= $curSymbol${String.format(Locale.US, "%.2f", liveEvaluated)}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    color = when (flowIdx) {
                                        1 -> luma.incomeGreen
                                        2 -> luma.champagne
                                        else -> luma.expenseCoral
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (amountExpr.isNotEmpty()) {
                                Text(
                                    text = "清零",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(luma.glassSurface)
                                        .clickable { amountExpr = "" }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    CalculatorKeypad(
                        onKey = { key ->
                            amountExpr = when (key) {
                                "DEL" -> amountExpr.dropLast(1)
                                "=" -> {
                                    val v = MoneyMath.evaluateExpression(amountExpr)
                                    if (v > 0.0) String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.') else ""
                                }
                                else -> MoneyMath.appendKeypadToken(amountExpr, key)
                            }
                        },
                        onConfirm = {
                            val rawAmt = MoneyMath.evaluateExpression(amountExpr)
                            if (rawAmt > 0.0) {
                                val type = when (flowIdx) {
                                    1 -> "INCOME"
                                    2 -> "TRANSFER"
                                    else -> "EXPENSE"
                                }
                                if (type == "TRANSFER" && selectedAccountId == targetAccountId) {
                                    return@CalculatorKeypad
                                }
                                val c = FinanceCatalog.findCurrency(currencyCode)
                                val cnyAmt = MoneyMath.roundCents(rawAmt * c.defaultRateToCny)
                                val splitCny = when (reimburseMode) {
                                    "PENDING_REIMBURSE" -> cnyAmt
                                    "PENDING_AA" -> MoneyMath.roundCents(cnyAmt * (aaPeopleCount - 1).toDouble() / aaPeopleCount.toDouble())
                                    else -> 0.0
                                }
                                val pendingCustomTags = normalizeTagsList(customTagInput)
                                if (pendingCustomTags.isNotEmpty()) onAddCustomTags(pendingCustomTags)
                                val mergedTagsCsv = if (type == "TRANSFER") "" else normalizeTagsCsv((selectedTags + pendingCustomTags).joinToString(","))

                                val resolvedManualTimestamp = selectedDateMillis

                                val tx = TransactionEntity(
                                    id = editingTx?.id ?: 0L,
                                    ledgerId = editingTx?.ledgerId ?: state.selectedLedger?.id ?: 1L,
                                    accountId = selectedAccountId,
                                    targetAccountId = if (type == "TRANSFER") targetAccountId else null,
                                    type = type,
                                    amountCny = cnyAmt,
                                    originalAmount = MoneyMath.roundCents(rawAmt),
                                    currencyCode = c.code,
                                    exchangeRate = c.defaultRateToCny,
                                    categoryId = if (type == "TRANSFER") "other_exp" else selectedCategoryId,
                                    note = note.trim(),
                                    timestamp = resolvedManualTimestamp,
                                    entrySource = editingTx?.entrySource ?: "MANUAL",
                                    reimburseStatus = if (type == "EXPENSE") reimburseMode else "NONE",
                                    splitAmount = splitCny,
                                    tagsCsv = mergedTagsCsv,
                                    refundTargetTxId = editingTx?.refundTargetTxId,
                                    refundedAmountCny = editingTx?.refundedAmountCny ?: 0.0,
                                    journalBody = journalBody.trim(),
                                    mediaAttachmentsJson = TransactionMediaCodec.encode(mediaAttachments)
                                )
                                onSaveSingle(tx, editingTx)

                                if (editingTx == null && saveAsTemplate && type != "TRANSFER" && onSaveQuickTemplate != null) {
                                    val resolvedTitle = templateTitle.trim().ifBlank {
                                        note.trim().ifBlank { FinanceCatalog.findCategory(selectedCategoryId).name }
                                    }
                                    onSaveQuickTemplate(
                                        resolvedTitle,
                                        type,
                                        MoneyMath.roundCents(rawAmt),
                                        c.code,
                                        selectedCategoryId,
                                        selectedAccountId,
                                        mergedTagsCsv,
                                        note.trim()
                                    )
                                }
                            }
                        }
                    )
                }

                // ============ 2. ONE-SENTENCE & MULTI-RECEIPT PHOTO PARSER ============
                QuickEntryTab.AI_SINGLE -> {
                    val activeScenario = if (pickedPhotoUris.isNotEmpty()) AiScenario.RECEIPT_OCR else AiScenario.BATCH_PARSE
                    QuickModelTriggerBar(
                        prefs = state.prefs,
                        scenario = activeScenario,
                        onSelectRoute = { routeId -> onSetScenarioRoute(activeScenario, routeId) }
                    )

                    LumaTextField(
                        value = aiSingleInput,
                        onValueChange = { aiSingleInput = it },
                        label = "说 / 输入一句话记账（自动识别账户、收支与 #标签）",
                        placeholder = "如：微信花了35买瑞幸 #下午茶 / 微信收入200副业 #兼职 / 爸爸转了200",
                        singleLine = false,
                        minLines = 2,
                        modifier = Modifier.testTag("ai_single_input")
                    )

                    // 0ms Live Rule Preview Bar while typing (instant 1-tap save without waiting for AI!)
                    if (pickedPhotoUris.isEmpty() && aiSingleInput.isNotBlank()) {
                        LiveRulePreviewBar(
                            rawInput = aiSingleInput,
                            rulesRevisionKey = state.prefs.customRules.hashCode() * 31 + state.prefs.learnedRules.hashCode(),
                            isParsing = aiState.isParsing,
                            onPreviewLocalRules = onPreviewLocalRules,
                            onInstantSave = { drafts ->
                                dismissKeyboard()
                                onSaveBatchDrafts(drafts, "RULE_INSTANT", null)
                                aiSingleInput = ""
                            },
                            onEscalateToAi = {
                                dismissKeyboard()
                                onParseNaturalText(aiSingleInput, true)
                            }
                        )
                    }

                    // Sleek 68dp horizontal multi-photo thumbnail strip (supports up to 9 receipts!)
                    if (pickedPhotoUris.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已选 ${pickedPhotoUris.size} 张小票/截图（点缩略图可放大）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                                Text(
                                    text = "清空",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.expenseCoral,
                                    modifier = Modifier.clickable { pickedPhotoUris = emptyList() }
                                )
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items(pickedPhotoUris, key = { it.toString() }) { uri ->
                                    Box(modifier = Modifier.size(68.dp)) {
                                        AsyncImage(
                                            model = uri,
                                            contentDescription = "已选小票缩略图",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(68.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                                .clickable { previewPhotoUri = uri }
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.65f))
                                                .clickable { pickedPhotoUris = pickedPhotoUris - uri },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "移除此图片",
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                                if (pickedPhotoUris.size < 9) {
                                    item(key = "add_more_photos") {
                                        Box(
                                            modifier = Modifier
                                                .size(68.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(luma.glassSurface)
                                                .border(1.dp, luma.champagne.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                                .clickable {
                                                    multiPhotoPickerLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Icon(Icons.Rounded.Add, contentDescription = "继续加图", tint = luma.champagne, modifier = Modifier.size(20.dp))
                                                Text("加图", style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val hasPhotos = pickedPhotoUris.isNotEmpty()
                    val isAiModeBusy = aiState.isParsing && aiState.parseModeLabel != "LOCAL"
                    val isLocalModeBusy = aiState.isParsing && aiState.parseModeLabel == "LOCAL"
                    if (hasPhotos) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            LumaPrimaryButton(
                                text = if (isAiModeBusy) "识图中…" else "立即识图 (${pickedPhotoUris.size}张)",
                                icon = LumaIcons.AutoAwesome,
                                enabled = !aiState.isParsing,
                                isLoading = isAiModeBusy,
                                onClick = {
                                    dismissKeyboard()
                                    onParseReceiptUris(pickedPhotoUris, aiSingleInput, false)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("ai_single_parse_button")
                            )
                            LumaFrostedButton(
                                text = "多选图片(${pickedPhotoUris.size}/9)",
                                icon = LumaIcons.PhotoLibrary,
                                horizontalPadding = 10.dp,
                                onClick = {
                                    multiPhotoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_receipt_photo_button")
                            )
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            LumaFrostedButton(
                                text = if (isLocalModeBusy) "极速解析中…" else "本地文字极速",
                                icon = LumaIcons.Bolt,
                                horizontalPadding = 10.dp,
                                enabled = aiSingleInput.isNotBlank() && !isLocalModeBusy,
                                onClick = {
                                    dismissKeyboard()
                                    onParseLocalTextOnly(aiSingleInput)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("ai_single_local_parse_button")
                            )
                            LumaPrimaryButton(
                                text = if (isAiModeBusy) "AI 识别中…" else "AI 深度整理",
                                icon = LumaIcons.AutoAwesome,
                                enabled = !isAiModeBusy,
                                isLoading = isAiModeBusy,
                                onClick = {
                                    dismissKeyboard()
                                    onParseNaturalText(aiSingleInput, true)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("ai_single_parse_button")
                            )
                        }
                        LumaFrostedButton(
                            text = "多选小票 / 支付截图识图（最多 9 张）",
                            icon = LumaIcons.PhotoLibrary,
                            onClick = {
                                multiPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_receipt_photo_button")
                        )
                    }

                    // Above-the-fold live progress + elapsed timer + 1-tap cancel banner
                    if (aiState.isParsing) {
                        ActiveParseStatusBanner(
                            aiState = aiState,
                            onCancel = onCancelActiveParse
                        )
                    }

                    // Inline Cloud Vision fallback switch for receipt/screenshot recognition
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.glassSurface)
                            .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                            .clickable {
                                onSetReceiptCloudVisionFallback(!state.prefs.receiptCloudVisionFallbackEnabled)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("quick_entry_cloud_vision_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.prefs.receiptCloudVisionFallbackEnabled) {
                                "智能云端识图增强：已开启（优先高清视觉/大模型，无网自动离线）"
                            } else {
                                "智能云端识图增强：已关闭（100% 纯离线 2D OCR）"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.prefs.receiptCloudVisionFallbackEnabled) luma.incomeGreen else luma.textSecondary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.prefs.receiptCloudVisionFallbackEnabled) "切换离线" else "开启增强",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Non-blocking multi-queue submit button: never disabled, clears input immediately so user can queue 2nd, 3rd, Nth!
                    if (aiSingleInput.isNotBlank() || pickedPhotoUris.isNotEmpty()) {
                        LumaFrostedButton(
                            text = if (pickedPhotoUris.isNotEmpty()) {
                                "加入后台队列识图（${pickedPhotoUris.size}张 · 可继续追加）"
                            } else {
                                "加入后台队列识别（不等待 · 可连续提交下一条）"
                            },
                            icon = LumaIcons.Speed,
                            onClick = {
                                val urisSnapshot = pickedPhotoUris
                                val textSnapshot = aiSingleInput.trim()
                                if (urisSnapshot.isNotEmpty()) {
                                    onEnqueueBackgroundParseReceipts(urisSnapshot, textSnapshot)
                                    pickedPhotoUris = emptyList()
                                    aiSingleInput = ""
                                } else if (textSnapshot.isNotBlank()) {
                                    onEnqueueBackgroundParseText(textSnapshot)
                                    aiSingleInput = ""
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bg_parse_single_button")
                        )
                    }

                    ParsedDraftsPreviewSection(
                        state = state,
                        aiState = aiState,
                        onForceAiReparse = {
                            if (pickedPhotoUris.isNotEmpty()) {
                                onParseReceiptUris(pickedPhotoUris, aiSingleInput, true)
                            } else {
                                val raw = aiState.parseResult?.rawSourceText?.takeIf { it.isNotBlank() } ?: aiSingleInput
                                if (raw.isNotBlank()) onParseNaturalText(raw, true)
                            }
                        },
                        onUpdateDraft = onUpdateDraft,
                        onConfirmSave = { drafts, accOverride -> onSaveBatchDrafts(drafts, "AI_SINGLE", accOverride) }
                    )
                }

                // ============ 3. BATCH NATURAL LANGUAGE ORGANIZER ============
                QuickEntryTab.AI_BATCH -> {
                    QuickModelTriggerBar(
                        prefs = state.prefs,
                        scenario = AiScenario.BATCH_PARSE,
                        onSelectRoute = { routeId -> onSetScenarioRoute(AiScenario.BATCH_PARSE, routeId) },
                        trailingLabel = "填入示例",
                        onTrailingClick = {
                            aiBatchInput = "微信花了35买瑞幸 #下午茶，微信收入200副业 #兼职，昨天早饭12元支付宝，中午3人火锅AA我付了180，爸爸转了500"
                        }
                    )
                    LumaTextField(
                        value = aiBatchInput,
                        onValueChange = { aiBatchInput = it },
                        label = "输入一整天流水（自动识别账户收支、分类与 #标签）",
                        placeholder = "例：微信花了35买瑞幸 #下午茶，微信收入200副业 #兼职，支付宝早饭12，储蓄卡还信用卡2000",
                        singleLine = false,
                        minLines = 4,
                        modifier = Modifier.testTag("ai_batch_input")
                    )

                    if (aiBatchInput.isNotBlank()) {
                        LiveRulePreviewBar(
                            rawInput = aiBatchInput,
                            rulesRevisionKey = state.prefs.customRules.hashCode() * 31 + state.prefs.learnedRules.hashCode(),
                            isParsing = aiState.isParsing,
                            onPreviewLocalRules = onPreviewLocalRules,
                            onInstantSave = { drafts ->
                                dismissKeyboard()
                                onSaveBatchDrafts(drafts, "RULE_INSTANT", null)
                                aiBatchInput = ""
                            },
                            onEscalateToAi = {
                                dismissKeyboard()
                                onParseNaturalText(aiBatchInput, true)
                            }
                        )
                    }

                    val isBatchAiBusy = aiState.isParsing && aiState.parseModeLabel != "LOCAL"
                    val isBatchLocalBusy = aiState.isParsing && aiState.parseModeLabel == "LOCAL"
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LumaFrostedButton(
                            text = if (isBatchLocalBusy) "极速解析中…" else "本地文字极速",
                            icon = LumaIcons.Bolt,
                            horizontalPadding = 10.dp,
                            enabled = aiBatchInput.isNotBlank() && !isBatchLocalBusy,
                            onClick = {
                                dismissKeyboard()
                                onParseLocalTextOnly(aiBatchInput)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_batch_local_parse_button")
                        )
                        LumaPrimaryButton(
                            text = if (isBatchAiBusy) "AI 整理中…" else "AI 整理全部明细",
                            icon = LumaIcons.AutoAwesome,
                            enabled = !isBatchAiBusy,
                            isLoading = isBatchAiBusy,
                            onClick = {
                                dismissKeyboard()
                                onParseNaturalText(aiBatchInput, true)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_batch_parse_button")
                        )
                    }

                    if (aiState.isParsing) {
                        ActiveParseStatusBanner(
                            aiState = aiState,
                            onCancel = onCancelActiveParse
                        )
                    }

                    if (aiBatchInput.isNotBlank()) {
                        LumaFrostedButton(
                            text = "加入后台队列（不清空弹窗，可继续输入下一段）",
                            icon = LumaIcons.Speed,
                            onClick = {
                                val textSnapshot = aiBatchInput.trim()
                                if (textSnapshot.isNotBlank()) {
                                    onEnqueueBackgroundParseText(textSnapshot)
                                    aiBatchInput = ""
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bg_parse_batch_button")
                        )
                    }

                    ParsedDraftsPreviewSection(
                        state = state,
                        aiState = aiState,
                        onForceAiReparse = {
                            val raw = aiState.parseResult?.rawSourceText?.takeIf { it.isNotBlank() } ?: aiBatchInput
                            if (raw.isNotBlank()) onParseNaturalText(raw, true)
                        },
                        onUpdateDraft = onUpdateDraft,
                        onConfirmSave = { drafts, accOverride -> onSaveBatchDrafts(drafts, "AI_BATCH", accOverride) }
                    )
                }
            }
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (wrapInDialogSheet) {
        LumaBottomSheet(onDismiss = onDismiss, content = sheetBody)
    } else {
        Column(modifier = Modifier.fillMaxWidth(), content = sheetBody)
    }

    // Manual Entry Full Calendar Day Picker
    if (showManualCalendarPicker) {
        LumaCalendarDatePickerDialog(
            selectedDateMillis = selectedDateMillis,
            onSelectDate = { millis -> selectedDateMillis = millis },
            onDismiss = { showManualCalendarPicker = false },
            title = "选择记账日期",
            eyebrow = "ENTRY DATE",
            subtitle = "支持补记历史任意日期或修改当前账单日期",
            dailySpendMap = state.dailySpendByDayKey
        )
    }

    // Custom Category Creator Modal (36+ icons & 10 curated Morandi colors)
    if (showCustomCategoryCreator) {
        CustomCategoryCreatorDialog(
            initialType = if (flowIdx == 1) "INCOME" else "EXPENSE",
            onDismiss = { showCustomCategoryCreator = false },
            onSave = { name, type, iconKey, colorHex ->
                onCreateCustomCategory(name, type, iconKey, colorHex)
                showCustomCategoryCreator = false
            }
        )
    }

    // Full-size Receipt Image Preview Modal
    previewPhotoUri?.let { uri ->
        LumaGlassDialog(
            title = "小票原图预览",
            eyebrow = "RECEIPT PREVIEW",
            onDismiss = { previewPhotoUri = null }
        ) {
            AsyncImage(
                model = uri,
                contentDescription = "小票大图预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
            Spacer(Modifier.height(10.dp))
            LumaFrostedButton(
                text = "移除此图片",
                icon = LumaIcons.DeleteOutline,
                onClick = {
                    pickedPhotoUris = pickedPhotoUris - uri
                    previewPhotoUri = null
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

    // QuickModelSwitcherBar replaced by reusable searchable QuickModelTriggerBar in ModelRoutePickerDialog.kt

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomCategoryCreatorDialog(
    initialType: String,
    onDismiss: () -> Unit,
    onSave: (name: String, type: String, iconKey: String, colorHex: Long) -> Unit
) {
    val luma = LocalLumaColors.current
    var name by remember { mutableStateOf("") }
    var typeIdx by remember(initialType) { mutableIntStateOf(if (initialType == "INCOME") 1 else 0) }
    var selectedIconKey by remember { mutableStateOf("star") }
    var selectedColorHex by remember { mutableLongStateOf(FinanceCatalog.customColorPalette.first()) }

    LumaGlassDialog(
        title = "新建自定义分类",
        eyebrow = "CUSTOM CATEGORY",
        subtitle = "支持 36 款专属图标与 10 种低饱和配色",
        onDismiss = onDismiss
    ) {
        LumaSegmentedControl(
            items = listOf("支出分类", "收入分类"),
            selectedIndex = typeIdx,
            onSelect = { typeIdx = it }
        )
        Spacer(Modifier.height(10.dp))
        LumaTextField(
            value = name,
            onValueChange = { if (it.length <= 8) name = it },
            label = "分类名称（2–6 字最佳）",
            placeholder = "如：育儿、追星、摄影、车贷",
            modifier = Modifier.testTag("custom_cat_name_input")
        )
        Spacer(Modifier.height(10.dp))

        Text("选择配色", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FinanceCatalog.customColorPalette.forEach { hex ->
                val active = selectedColorHex == hex
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(
                            width = if (active) 2.5.dp else 0.dp,
                            color = if (active) luma.textPrimary else Color.Transparent,
                            shape = CircleShape
                        )
                        .clickable { selectedColorHex = hex },
                    contentAlignment = Alignment.Center
                ) {
                    if (active) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("选择图标（共 ${LumaIcons.categoryIconRegistry.size} 款）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaIcons.categoryIconRegistry.forEach { (key, iconVec) ->
                val active = selectedIconKey == key
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Color(selectedColorHex) else luma.glassSurface)
                        .border(0.75.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                        .clickable { selectedIconKey = key },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconVec,
                        contentDescription = key,
                        tint = if (active) Color.White else luma.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        LumaPrimaryButton(
            text = "保存分类",
            icon = Icons.Rounded.Check,
            enabled = name.trim().isNotEmpty(),
            onClick = {
                onSave(
                    name.trim(),
                    if (typeIdx == 1) "INCOME" else "EXPENSE",
                    selectedIconKey,
                    selectedColorHex
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_custom_category_button")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParsedDraftsPreviewSection(
    state: FinanceDashboardState,
    aiState: AiUiState,
    onForceAiReparse: () -> Unit,
    onUpdateDraft: (ParsedTransactionDraft, Boolean) -> Unit,
    onConfirmSave: (List<ParsedTransactionDraft>, Long?) -> Unit
) {
    val luma = LocalLumaColors.current
    var draftAccountOverride by remember { mutableStateOf<Long?>(null) }
    var editingTypeDraftId by remember { mutableStateOf<String?>(null) }
    var editingCategoryDraftId by remember { mutableStateOf<String?>(null) }
    var editingAccountDraftId by remember { mutableStateOf<String?>(null) }
    var editingRefundDraftId by remember { mutableStateOf<String?>(null) }
    var editingTagsDraftId by remember { mutableStateOf<String?>(null) }
    var editingAmountDraft by remember { mutableStateOf<ParsedTransactionDraft?>(null) }
    var editingDateDraft by remember { mutableStateOf<ParsedTransactionDraft?>(null) }

    aiState.parseError?.let { err ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.expenseCoral.copy(alpha = 0.09f))
                .border(0.75.dp, luma.expenseCoral.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(err, style = MaterialTheme.typography.bodySmall, color = luma.expenseCoral)
        }
    }

    aiState.parseResult?.let { result ->
        var showRawOcrText by remember(result.rawSourceText) { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "解析引擎：${result.engineLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (result.requiresFirebaseNotice) luma.warningAmber else luma.sapphire,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (result.rawSourceText.isNotBlank()) {
                        Text(
                            text = if (showRawOcrText) "收起原文" else "识别原文",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(luma.subtleFill)
                                .clickable { showRawOcrText = !showRawOcrText }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    if (!aiState.isParsing) {
                        Text(
                            text = "云端重析",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(luma.champagne.copy(alpha = 0.14f))
                                .clickable(onClick = onForceAiReparse)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            if (showRawOcrText && result.rawSourceText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.subtleFill)
                        .padding(10.dp)
                ) {
                    Text(
                        text = result.rawSourceText.take(600),
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }
            result.infoBanner?.let { banner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.warningAmber.copy(alpha = 0.12f))
                        .padding(10.dp)
                ) {
                    Text(banner, style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                }
            }

            // Optional account override row for AI batch entries
            Text("入账资金账户（点草稿「收支/划转」「分类」「日期」「金额」或「#标签」均可即点即改）", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                item(key = "ai_acc_auto") {
                    val sel = draftAccountOverride == null
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) luma.fabContainer else luma.glassSurface)
                            .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                            .clickable { draftAccountOverride = null }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("智能匹配", style = MaterialTheme.typography.labelSmall, color = if (sel) luma.fabContent else luma.textPrimary)
                    }
                }
                item(key = "ai_acc_none") {
                    val sel = draftAccountOverride == TransactionEntity.NO_ACCOUNT_ID
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) luma.fabContainer else luma.glassSurface)
                            .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                            .clickable { draftAccountOverride = TransactionEntity.NO_ACCOUNT_ID }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("不记录账户", style = MaterialTheme.typography.labelSmall, color = if (sel) luma.fabContent else luma.textSecondary)
                    }
                }
                items(state.accounts, key = { "ai_acc_${it.id}" }) { acc ->
                    val sel = draftAccountOverride == acc.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) Color(acc.accentHex) else luma.glassSurface)
                            .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                            .clickable { draftAccountOverride = acc.id }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(acc.name, style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else luma.textPrimary)
                    }
                }
            }

            result.drafts.forEach { draft ->
                val cat = FinanceCatalog.findCategory(draft.categoryId)
                val typePickerOpen = editingTypeDraftId == draft.id
                val catPickerOpen = editingCategoryDraftId == draft.id
                val accountPickerOpen = editingAccountDraftId == draft.id
                val refundPickerOpen = editingRefundDraftId == draft.id
                val tagPickerOpen = editingTagsDraftId == draft.id
                val isTransfer = draft.type == "TRANSFER"
                val isRefund = draft.type == "REFUND"
                val isIncome = draft.type == "INCOME"
                val typeColor = when {
                    isRefund || isIncome -> luma.incomeGreen
                    isTransfer -> luma.champagne
                    else -> luma.expenseCoral
                }
                val typeLabel = when {
                    isRefund -> "退款冲抵"
                    isIncome -> "收入"
                    isTransfer -> "划转"
                    else -> "支出"
                }
                val originBadge = when (draft.matchOrigin) {
                    DraftMatchOrigin.CUSTOM_RULE -> "⚡ 自定义规则"
                    DraftMatchOrigin.LEARNED_MEMORY -> "🧠 自学习"
                    DraftMatchOrigin.BUILTIN_RULE -> "⚡ 内置规则"
                    DraftMatchOrigin.AI_MODEL -> "✨ AI 解析"
                }
                val refundCandidates = remember(
                    draft.id,
                    draft.type,
                    draft.amount,
                    draft.note,
                    draft.orderNo,
                    state.allTransactions
                ) {
                    if (draft.type == "REFUND") {
                        com.example.auto.RefundAutoMatcher.findCandidates(
                            refundAmount = draft.amount,
                            merchantOrNote = draft.note,
                            orderNo = draft.orderNo,
                            refundTimestampMs = draft.timestampMillis ?: System.currentTimeMillis(),
                            recentExpenses = state.allTransactions
                        )
                    } else {
                        emptyList()
                    }
                }
                val activeRefundMatch = remember(refundCandidates, draft.matchedOriginalTxId) {
                    when {
                        draft.matchedOriginalTxId == -1L -> null
                        draft.matchedOriginalTxId != null -> refundCandidates.firstOrNull { it.expenseTx.id == draft.matchedOriginalTxId }
                            ?: refundCandidates.firstOrNull()
                        else -> refundCandidates.firstOrNull()
                    }
                }

                LumaGlassCard(cornerRadius = 18.dp, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = draft.selected,
                            onCheckedChange = { onUpdateDraft(draft.copy(selected = it), false) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // 1-tap expandable Type Picker pill (no blind cycling!)
                                Text(
                                    text = "$typeLabel ▾",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = typeColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(typeColor.copy(alpha = if (typePickerOpen) 0.24f else 0.14f))
                                        .clickable {
                                            editingTypeDraftId = if (typePickerOpen) null else draft.id
                                            editingCategoryDraftId = null
                                            editingAccountDraftId = null
                                            editingRefundDraftId = null
                                            editingTagsDraftId = null
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                if (!isTransfer) {
                                    Text(
                                        text = "${cat.name} ▾",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cat.color,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(cat.color.copy(alpha = if (catPickerOpen) 0.22f else 0.12f))
                                            .clickable {
                                                editingCategoryDraftId = if (catPickerOpen) null else draft.id
                                                editingTypeDraftId = null
                                                editingAccountDraftId = null
                                                editingRefundDraftId = null
                                                editingTagsDraftId = null
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    val draftAccountLabel = when {
                                        draft.accountHint.isNotBlank() -> draft.accountHint
                                        draftAccountOverride == TransactionEntity.NO_ACCOUNT_ID -> "不记账户"
                                        draftAccountOverride != null -> state.accounts.firstOrNull { it.id == draftAccountOverride }?.name ?: "默认账户"
                                        else -> "智能账户"
                                    }
                                    Text(
                                        text = "$draftAccountLabel ▾",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.sapphire,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(luma.sapphire.copy(alpha = if (accountPickerOpen) 0.22f else 0.12f))
                                            .clickable {
                                                editingAccountDraftId = if (accountPickerOpen) null else draft.id
                                                editingTypeDraftId = null
                                                editingCategoryDraftId = null
                                                editingRefundDraftId = null
                                                editingTagsDraftId = null
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                } else {
                                    Text(
                                        text = "${draft.accountHint.ifBlank { "源账户" }} → ${draft.toAccountHint.ifBlank { "目标账户" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(luma.champagne.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                // Full Calendar Date Pill (tap to open monthly calendar picker!)
                                val displayDate = draft.dateLabel.ifBlank { "今天" }
                                Text(
                                    text = "$displayDate ▾",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (draft.dateLabel.isNotBlank()) luma.sapphire else luma.textTertiary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (draft.dateLabel.isNotBlank()) luma.sapphire.copy(alpha = 0.12f)
                                            else luma.subtleFill
                                        )
                                        .clickable { editingDateDraft = draft }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Text(
                                    text = originBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary
                                )
                            }

                            Spacer(Modifier.height(3.dp))
                            Text(draft.note, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)

                            // Refunded e-commerce order guard: unchecked by default with 1-tap convert to refund offset
                            if (draft.isRefundedOrder && !isRefund) {
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.warningAmber.copy(alpha = 0.12f))
                                        .border(0.6.dp, luma.warningAmber.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "已退款 · 默认不计支出",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.warningAmber,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "转为退款冲抵",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.incomeGreen,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .testTag("convert_refunded_order_${draft.id}")
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(luma.incomeGreen.copy(alpha = 0.14f))
                                            .clickable {
                                                onUpdateDraft(
                                                    draft.copy(
                                                        type = "REFUND",
                                                        categoryId = "reimburse_in",
                                                        selected = true,
                                                        isRefundedOrder = false,
                                                        matchedOriginalTxId = null
                                                    ),
                                                    false
                                                )
                                            }
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            // Smart original-expense linkage banner for REFUND drafts (tap to expand visual candidate list!)
                            if (isRefund) {
                                Spacer(Modifier.height(4.dp))
                                val dateFmt = remember { SimpleDateFormat("M/d", Locale.CHINA) }
                                val matchBannerText = when {
                                    activeRefundMatch != null -> {
                                        val exp = activeRefundMatch.expenseTx
                                        val dStr = dateFmt.format(Date(exp.timestamp))
                                        "智能关联原单：${exp.note.take(14)} ($dStr · 可退¥${String.format(Locale.US, "%.2f", activeRefundMatch.remainingRefundable)})"
                                    }
                                    draft.matchedOriginalTxId == -1L -> "已设为不关联原单 · 将按退款收入入账"
                                    else -> "未命中近 45 天原支出 · 将按退款收入入账（可点账户标签自选）"
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("refund_match_banner_${draft.id}")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.incomeGreen.copy(alpha = if (refundPickerOpen) 0.18f else 0.11f))
                                        .border(0.6.dp, luma.incomeGreen.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                        .clickable(enabled = refundCandidates.isNotEmpty()) {
                                            editingRefundDraftId = if (refundPickerOpen) null else draft.id
                                            editingTypeDraftId = null
                                            editingCategoryDraftId = null
                                            editingAccountDraftId = null
                                            editingTagsDraftId = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (refundCandidates.isNotEmpty()) "$matchBannerText ▾" else matchBannerText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.incomeGreen,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            // AA Split Breakdown Badge when applicable
                            if (draft.aaParticipantCount >= 2 || draft.splitAmount > 0.0) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = buildString {
                                        if (draft.aaParticipantCount >= 2) append("${draft.aaParticipantCount}人AA")
                                        else append("AA分摊")
                                        if (draft.splitAmount > 0.0) {
                                            append(" · 待收 ¥${String.format(Locale.US, "%.2f", draft.splitAmount)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.warningAmber,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            // Auto-inferred editable #Tag chips (hidden for TRANSFER)
                            if (!isTransfer) {
                                Spacer(Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    draft.tags.forEach { tag ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(luma.champagne.copy(alpha = 0.14f))
                                                .border(0.6.dp, luma.champagne.copy(alpha = 0.34f), RoundedCornerShape(8.dp))
                                                .clickable {
                                                    val next = draft.tags - tag
                                                    onUpdateDraft(draft.copy(tags = next), true)
                                                }
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "#$tag ×",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.champagne,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(luma.subtleFill)
                                            .clickable {
                                                editingTagsDraftId = if (tagPickerOpen) null else draft.id
                                                editingTypeDraftId = null
                                                editingCategoryDraftId = null
                                                editingAccountDraftId = null
                                                editingRefundDraftId = null
                                            }
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (tagPickerOpen) "收起标签" else "+ 标签",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                        val cur = FinanceCatalog.findCurrency(draft.currencyCode)
                        val sign = when {
                            isIncome || isRefund -> "+"
                            isTransfer -> "⇄"
                            else -> "-"
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(luma.subtleFill)
                                .clickable { editingAmountDraft = draft }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "$sign${cur.symbol}${String.format(Locale.US, "%.2f", draft.amount)}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                color = when {
                                    isIncome || isRefund -> luma.incomeGreen
                                    isTransfer -> luma.champagne
                                    else -> luma.textPrimary
                                }
                            )
                        }
                    }

                    // Inline 1-tap Type Picker (no blind cycling!)
                    if (typePickerOpen) {
                        Spacer(Modifier.height(8.dp))
                        val typeOptions = listOf(
                            Triple("EXPENSE", "支出", luma.expenseCoral),
                            Triple("INCOME", "收入", luma.incomeGreen),
                            Triple("REFUND", "退款冲抵", luma.incomeGreen),
                            Triple("TRANSFER", "划转", luma.champagne)
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            typeOptions.forEach { (code, label, tint) ->
                                val active = draft.type == code
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) tint else luma.subtleFill)
                                        .border(
                                            0.6.dp,
                                            if (active) Color.Transparent else tint.copy(alpha = 0.28f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            when (code) {
                                                "TRANSFER" -> onUpdateDraft(
                                                    draft.copy(
                                                        type = "TRANSFER",
                                                        categoryId = "transfer",
                                                        toAccountHint = draft.toAccountHint.ifBlank { "信用卡" },
                                                        tags = emptyList(),
                                                        matchedOriginalTxId = null
                                                    ),
                                                    false
                                                )
                                                "REFUND" -> onUpdateDraft(
                                                    draft.copy(
                                                        type = "REFUND",
                                                        categoryId = "reimburse_in",
                                                        isRefundedOrder = false,
                                                        matchedOriginalTxId = null
                                                    ),
                                                    false
                                                )
                                                else -> {
                                                    val newCat = FinanceCatalog.guessCategory(draft.note, code).id
                                                    val newTags = com.example.ai.SmartTaggingEngine.inferTags(
                                                        rawText = draft.note,
                                                        categoryId = newCat,
                                                        type = code,
                                                        timestampMillis = draft.timestampMillis ?: System.currentTimeMillis()
                                                    )
                                                    onUpdateDraft(
                                                        draft.copy(
                                                            type = code,
                                                            categoryId = newCat,
                                                            tags = newTags,
                                                            matchedOriginalTxId = null
                                                        ),
                                                        true
                                                    )
                                                }
                                            }
                                            editingTypeDraftId = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.White else tint,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    // Inline visual multi-row FlowRow Category Picker (shows all categories at a glance!)
                    if (catPickerOpen && !isTransfer) {
                        Spacer(Modifier.height(8.dp))
                        val candidates = if (isIncome || isRefund) FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            candidates.forEach { option ->
                                val active = option.id == draft.categoryId
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) option.color else luma.subtleFill)
                                        .clickable {
                                            val updatedTags = if (option.id == "food" && draft.type == "EXPENSE" &&
                                                draft.tags.none { it in com.example.ai.SmartTaggingEngine.MEAL_TIME_TAGS }
                                            ) {
                                                val mealTag = com.example.ai.SmartTaggingEngine.inferMealTagForTimestamp(
                                                    draft.timestampMillis ?: System.currentTimeMillis()
                                                )
                                                (draft.tags + mealTag).distinct().take(5)
                                            } else {
                                                draft.tags
                                            }
                                            onUpdateDraft(draft.copy(categoryId = option.id, tags = updatedTags), true)
                                            editingCategoryDraftId = null
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (active) Color.White else option.color)
                                    )
                                    Text(
                                        text = option.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.White else luma.textPrimary,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }

                    // Inline per-draft Account Picker FlowRow
                    if (accountPickerOpen && !isTransfer) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val autoSel = draft.accountHint.isBlank()
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (autoSel) luma.sapphire else luma.subtleFill)
                                    .clickable {
                                        onUpdateDraft(draft.copy(accountHint = ""), false)
                                        editingAccountDraftId = null
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "跟随顶部/智能",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (autoSel) Color.White else luma.textSecondary
                                )
                            }
                            val noneSel = draft.accountHint == "不记账户"
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (noneSel) luma.fabContainer else luma.subtleFill)
                                    .clickable {
                                        onUpdateDraft(draft.copy(accountHint = "不记账户"), false)
                                        editingAccountDraftId = null
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "不记账户",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (noneSel) luma.fabContent else luma.textSecondary
                                )
                            }
                            state.accounts.forEach { acc ->
                                val active = draft.accountHint.equals(acc.name, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) Color(acc.accentHex) else luma.subtleFill)
                                        .clickable {
                                            onUpdateDraft(draft.copy(accountHint = acc.name), false)
                                            editingAccountDraftId = null
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = acc.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.White else luma.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Inline visual Refund Original-Expense Candidate Selector
                    if (refundPickerOpen && isRefund && refundCandidates.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        val dateFmt = remember { SimpleDateFormat("M月d日", Locale.CHINA) }
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            refundCandidates.forEach { candidate ->
                                val exp = candidate.expenseTx
                                val active = activeRefundMatch?.expenseTx?.id == exp.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) luma.incomeGreen.copy(alpha = 0.16f) else luma.subtleFill)
                                        .border(
                                            0.6.dp,
                                            if (active) luma.incomeGreen.copy(alpha = 0.45f) else Color.Transparent,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            onUpdateDraft(draft.copy(matchedOriginalTxId = exp.id), false)
                                            editingRefundDraftId = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${exp.note.ifBlank { FinanceCatalog.findCategory(exp.categoryId).name }} · ${dateFmt.format(Date(exp.timestamp))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) luma.incomeGreen else luma.textPrimary,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "可退 ¥${String.format(Locale.US, "%.2f", candidate.remainingRefundable)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.incomeGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            val unlinkedActive = draft.matchedOriginalTxId == -1L
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (unlinkedActive) luma.warningAmber.copy(alpha = 0.16f) else luma.subtleFill)
                                    .clickable {
                                        onUpdateDraft(draft.copy(matchedOriginalTxId = -1L), false)
                                        editingRefundDraftId = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "不关联原单（按独立退款收入入账）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (unlinkedActive) luma.warningAmber else luma.textSecondary,
                                    fontWeight = if (unlinkedActive) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    // Inline quick tag toggle strip (multi-row FlowRow, auto-learns tag preferences!)
                    if (tagPickerOpen && !isTransfer) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.allKnownTags.forEach { candidateTag ->
                                val active = candidateTag in draft.tags
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) luma.champagne else luma.subtleFill)
                                        .clickable {
                                            val next = if (active) draft.tags - candidateTag else (draft.tags + candidateTag).distinct().take(5)
                                            onUpdateDraft(draft.copy(tags = next), true)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "#$candidateTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.White else luma.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val selectedCount = result.drafts.count { it.selected && it.amount > 0 }
            if (selectedCount > 0) {
                LumaPrimaryButton(
                    text = "一键全部入账 ($selectedCount 笔)",
                    icon = Icons.Rounded.Check,
                    onClick = { onConfirmSave(result.drafts, draftAccountOverride) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_batch_save_button")
                )
            }
        }
    }

    // Inline Draft Amount & Note Quick Editor Dialog (fixes misread OCR / voice amounts in 1 tap)
    editingAmountDraft?.let { target ->
        var amountInput by remember(target.id) {
            mutableStateOf(String.format(Locale.US, "%.2f", target.amount).trimEnd('0').trimEnd('.'))
        }
        var noteInput by remember(target.id) { mutableStateOf(target.note) }
        LumaGlassDialog(
            title = "修正草稿金额与备注",
            eyebrow = "INLINE DRAFT EDIT",
            onDismiss = { editingAmountDraft = null }
        ) {
            LumaTextField(
                value = amountInput,
                onValueChange = { amountInput = it },
                label = "金额（支持加减式如 18+5）",
                placeholder = "如：28.5",
                modifier = Modifier.testTag("draft_inline_amount_input")
            )
            Spacer(Modifier.height(8.dp))
            LumaTextField(
                value = noteInput,
                onValueChange = { noteInput = it },
                label = "备注",
                placeholder = "账单说明"
            )
            Spacer(Modifier.height(12.dp))
            LumaPrimaryButton(
                text = "保存修改",
                icon = Icons.Rounded.Check,
                enabled = MoneyMath.evaluateExpression(amountInput) > 0.0,
                onClick = {
                    val eval = MoneyMath.roundCents(MoneyMath.evaluateExpression(amountInput))
                    if (eval > 0.0) {
                        onUpdateDraft(target.copy(amount = eval, note = noteInput.trim().ifBlank { target.note }), false)
                        editingAmountDraft = null
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    editingDateDraft?.let { target ->
        LumaCalendarDatePickerDialog(
            selectedDateMillis = target.timestampMillis ?: System.currentTimeMillis(),
            onSelectDate = { millis ->
                val label = SimpleDateFormat("M月d日", Locale.CHINA).format(Date(millis))
                onUpdateDraft(target.copy(dateLabel = label, timestampMillis = millis), false)
                editingDateDraft = null
            },
            onDismiss = { editingDateDraft = null },
            title = "修改草稿日期",
            eyebrow = "DRAFT DATE",
            subtitle = "选择此笔账单的准确发生日期"
        )
    }
}

/**
 * 0ms Live Rule Preview Bar while typing:
 * Runs compiled Aho-Corasick local rules with 30ms debounce and lets users book in 1 tap without waiting for AI.
 */
@Composable
private fun ActiveParseStatusBanner(
    aiState: AiUiState,
    onCancel: () -> Unit
) {
    val luma = LocalLumaColors.current
    var elapsedSec by remember(aiState.parseStartedAtMs) { mutableIntStateOf(0) }
    LaunchedEffect(aiState.isParsing, aiState.parseStartedAtMs) {
        if (!aiState.isParsing) return@LaunchedEffect
        val origin = if (aiState.parseStartedAtMs > 0L) aiState.parseStartedAtMs else System.currentTimeMillis()
        while (true) {
            elapsedSec = (((System.currentTimeMillis() - origin).coerceAtLeast(0L)) / 1000L).toInt()
            delay(500L)
        }
    }
    val engineName = aiState.parseEngineHint.ifBlank { "智能解析引擎" }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_ai_parse_banner")
            .clip(RoundedCornerShape(16.dp))
            .background(luma.champagne.copy(alpha = 0.12f))
            .border(0.9.dp, luma.champagne.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.2.dp,
            color = luma.champagne
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "正在调用 $engineName 深度识别…",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (elapsedSec >= 6) {
                    "已耗时 ${elapsedSec}s · 超过 35s 将自动降级本机引擎，也可点击取消"
                } else {
                    "已耗时 ${elapsedSec}s · 关闭弹窗将自动转后台队列完成"
                },
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .testTag("cancel_ai_parse_button")
                .clip(RoundedCornerShape(10.dp))
                .background(luma.glassSurface)
                .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                .clickable(onClick = onCancel)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = "取消",
                style = MaterialTheme.typography.labelSmall,
                color = luma.expenseCoral,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun LiveRulePreviewBar(
    rawInput: String,
    rulesRevisionKey: Int,
    isParsing: Boolean = false,
    onPreviewLocalRules: (String) -> RuleTraceReport,
    onInstantSave: (List<ParsedTransactionDraft>) -> Unit,
    onEscalateToAi: () -> Unit
) {
    val luma = LocalLumaColors.current
    var report by remember { mutableStateOf<RuleTraceReport?>(null) }

    LaunchedEffect(rawInput, rulesRevisionKey) {
        if (rawInput.isBlank()) {
            report = null
            return@LaunchedEffect
        }
        delay(30)
        report = onPreviewLocalRules(rawInput)
    }

    val current = report ?: return
    if (current.drafts.isEmpty()) return

    val highConf = current.shouldBypassAi
    val accent = if (highConf) luma.incomeGreen else luma.champagne

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_rule_preview_bar")
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.09f))
            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (highConf) {
                        "⚡ 本地规则秒解 · ${current.elapsedLabel} · ${current.drafts.size} 笔"
                    } else {
                        "✨ 规则预判 ${current.drafts.size} 笔 · 复杂语句可交 AI"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            if (highConf) {
                Box(
                    modifier = Modifier
                        .testTag("live_rule_instant_save_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.fabContainer)
                        .clickable { onInstantSave(current.drafts) }
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "一键秒记",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.fabContent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .testTag("live_rule_escalate_ai_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.champagne.copy(alpha = if (isParsing) 0.24f else 0.16f))
                        .clickable(enabled = !isParsing, onClick = onEscalateToAi)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isParsing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.6.dp,
                            color = luma.champagne
                        )
                    }
                    Text(
                        text = if (isParsing) "AI 解析中…" else "交 AI 精析",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        current.drafts.take(3).forEach { d ->
            val cat = FinanceCatalog.findCategory(d.categoryId)
            val sign = when (d.type) {
                "INCOME" -> "+"
                "TRANSFER" -> "⇄"
                else -> "-"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        if (d.dateLabel.isNotBlank()) append("[${d.dateLabel}] ")
                        if (d.type == "TRANSFER") {
                            append("划转 ${d.accountHint.ifBlank { "源" }}→${d.toAccountHint.ifBlank { "目标" }}")
                        } else {
                            append(cat.name)
                            if (d.tags.isNotEmpty()) append(" ${d.tags.take(2).joinToString(" ") { "#$it" }}")
                        }
                        if (d.aaParticipantCount >= 2) append(" · ${d.aaParticipantCount}人AA")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$sign¥${String.format(Locale.US, "%.2f", d.amount)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = when (d.type) {
                        "INCOME" -> luma.incomeGreen
                        "TRANSFER" -> luma.champagne
                        else -> luma.textPrimary
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (current.drafts.size > 3) {
            Text(
                text = "…还有 ${current.drafts.size - 3} 笔，点「一键秒记」全部入账",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary
            )
        }
    }
}

@Composable
private fun CalculatorKeypad(
    onKey: (String) -> Unit,
    onConfirm: () -> Unit
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val rows = listOf(
        listOf("7", "8", "9", "+"),
        listOf("4", "5", "6", "-"),
        listOf("1", "2", "3", "DEL"),
        listOf(".", "0", "=", "SAVE")
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { key ->
                    val isSave = key == "SAVE"
                    val isOp = key in listOf("+", "-", "=", "DEL")
                    val shape = RoundedCornerShape(16.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag(if (isSave) "keypad_save_button" else "keypad_key_$key")
                            .lumaTactilePress(
                                pressedScale = 0.94f,
                                onClick = {
                                    if (isSave) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onConfirm()
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onKey(key)
                                    }
                                }
                            )
                            .then(
                                if (isSave) {
                                    Modifier
                                        .clip(shape)
                                        .background(luma.fabContainer)
                                } else {
                                    Modifier.lumaLiquidGlass(
                                        shape = shape,
                                        elevation = 2.dp,
                                        tintAlpha = if (isOp) (if (luma.isDark) 0.65f else 0.72f) else null,
                                        borderWidth = 0.75.dp
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        when (key) {
                            "DEL" -> Icon(LumaIcons.Backspace, contentDescription = "退格", tint = luma.champagne, modifier = Modifier.size(20.dp))
                            "SAVE" -> Text("入账", style = MaterialTheme.typography.titleMedium, color = luma.fabContent, fontWeight = FontWeight.SemiBold)
                            else -> Text(
                                text = key,
                                style = MaterialTheme.typography.titleLarge,
                                color = if (isOp) luma.champagne else luma.textPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
