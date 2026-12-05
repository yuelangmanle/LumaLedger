package com.example.ui.sheets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.AiScenario
import com.example.ai.ParsedTransactionDraft
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.TransactionEntity
import com.example.data.normalizeTagsCsv
import com.example.data.normalizeTagsList
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.QuickEntryTab
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickEntrySheet(
    state: FinanceDashboardState,
    aiState: AiUiState,
    initialTab: QuickEntryTab,
    editingTx: TransactionEntity?,
    incomingText: String?,
    incomingImageUri: Uri?,
    onDismiss: () -> Unit,
    onSaveSingle: (TransactionEntity, TransactionEntity?) -> Unit,
    onSaveQuickTemplate: ((title: String, type: String, amount: Double, currencyCode: String, categoryId: String, accountId: Long, tagsCsv: String, note: String) -> Unit)? = null,
    onParseNaturalText: (String) -> Unit,
    onParseReceiptUri: (Uri, String) -> Unit,
    onUpdateDraft: (ParsedTransactionDraft) -> Unit,
    onSaveBatchDrafts: (List<ParsedTransactionDraft>, String) -> Unit
) {
    val luma = LocalLumaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTabIdx by remember(initialTab) { mutableIntStateOf(QuickEntryTab.entries.indexOf(initialTab)) }

    // Manual Entry State
    var flowIdx by remember(editingTx) {
        mutableIntStateOf(
            when (editingTx?.type) {
                "INCOME" -> 1
                "TRANSFER" -> 2
                else -> 0
            }
        )
    }
    var amountExpr by remember(editingTx) {
        mutableStateOf(editingTx?.originalAmount?.let { String.format(Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') } ?: "")
    }
    var selectedCategoryId by remember(editingTx, flowIdx) {
        mutableStateOf(
            editingTx?.categoryId ?: if (flowIdx == 1) "salary" else "food"
        )
    }
    var selectedAccountId by remember(editingTx, state.accounts) {
        mutableLongStateOf(editingTx?.accountId ?: state.accounts.firstOrNull()?.id ?: 1L)
    }
    var targetAccountId by remember(editingTx, state.accounts) {
        mutableLongStateOf(
            editingTx?.targetAccountId ?: state.accounts.drop(1).firstOrNull()?.id ?: state.accounts.firstOrNull()?.id ?: 1L
        )
    }
    var currencyCode by remember(editingTx, state.selectedLedger) {
        mutableStateOf(editingTx?.currencyCode ?: state.selectedLedger?.defaultCurrency ?: "CNY")
    }
    var note by remember(editingTx) { mutableStateOf(editingTx?.note ?: "") }
    var reimburseMode by remember(editingTx) { mutableStateOf(editingTx?.reimburseStatus ?: "NONE") }
    var aaPeopleCount by remember { mutableIntStateOf(2) }

    // Multi-Tag & Quick Template State
    var selectedTags by remember(editingTx) {
        mutableStateOf(editingTx?.parsedTags?.toSet() ?: emptySet())
    }
    var customTagInput by remember(editingTx) { mutableStateOf("") }
    var saveAsTemplate by remember(editingTx) { mutableStateOf(false) }
    var templateTitle by remember(editingTx) { mutableStateOf("") }

    // AI Single / Receipt & Batch State
    var aiSingleInput by remember(incomingText) { mutableStateOf(incomingText ?: "") }
    var aiBatchInput by remember(incomingText) { mutableStateOf(incomingText ?: "") }
    var pickedPhotoUri by remember(incomingImageUri) { mutableStateOf<Uri?>(incomingImageUri) }

    LaunchedEffect(incomingText) {
        if (!incomingText.isNullOrBlank()) {
            aiSingleInput = incomingText
            aiBatchInput = incomingText
        }
    }

    // Zero-permission Android Photo Picker (Google Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedPhotoUri = uri
            onParseReceiptUri(uri, aiSingleInput)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = luma.canvasBackground,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (editingTx != null) "编辑账单" else "光羽极速记账",
                    style = MaterialTheme.typography.titleLarge,
                    color = luma.textPrimary
                )
                IconButton(onClick = onDismiss) {
                    Icon(LumaIcons.Close, contentDescription = "关闭", tint = luma.textSecondary)
                }
            }

            if (editingTx == null) {
                LumaSegmentedControl(
                    items = QuickEntryTab.entries.map { it.title },
                    selectedIndex = activeTabIdx,
                    onSelect = { activeTabIdx = it }
                )
            }

            when (QuickEntryTab.entries[activeTabIdx]) {
                // ============ 1. MANUAL ENTRY WITH CALCULATOR, TAGS, TEMPLATE & MULTI-CURRENCY ============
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
                        }
                    )

                    // Live Amount Display + Currency Selector
                    val cur = FinanceCatalog.findCurrency(currencyCode)
                    val evalValue = MoneyMath.evaluateExpression(amountExpr)
                    LumaGlassCard(contentPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${cur.symbol}${amountExpr.ifBlank { "0.00" }}",
                                    style = LumaMoneyLargeStyle,
                                    color = when (flowIdx) {
                                        1 -> luma.incomeGreen
                                        2 -> luma.champagne
                                        else -> luma.textPrimary
                                    }
                                )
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
                        // Multi-currency quick strip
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

                    // Category Grid (hidden for transfer)
                    if (flowIdx != 2) {
                        val cats = if (flowIdx == 1) FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            cats.forEach { cat ->
                                val sel = selectedCategoryId == cat.id
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (sel) cat.color else luma.glassSurface)
                                        .border(0.7.dp, if (sel) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(14.dp))
                                        .clickable { selectedCategoryId = cat.id }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(cat.icon, contentDescription = null, tint = if (sel) Color.White else cat.color, modifier = Modifier.size(16.dp))
                                    Text(cat.name, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else luma.textPrimary)
                                }
                            }
                        }
                    }

                    // Account Selector (+ Target Account for Transfer)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (flowIdx == 2) "转出账户" else "资金账户",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    // Multi-Tag Selector Strip (#出差 #装修 etc.)
                    if (flowIdx != 2) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(LumaIcons.Label, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(15.dp))
                                Text("账单多标签（支持跨分类统计）", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(state.allKnownTags) { tag ->
                                    val active = tag in selectedTags
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (active) luma.champagne else luma.glassSurface)
                                            .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(11.dp))
                                            .clickable {
                                                selectedTags = if (active) selectedTags - tag else selectedTags + tag
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = "#$tag",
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
                                OutlinedTextField(
                                    value = customTagInput,
                                    onValueChange = { customTagInput = it },
                                    placeholder = { Text("自定义标签，如：京都、宠物") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    enabled = customTagInput.isNotBlank(),
                                    onClick = {
                                        val parsed = normalizeTagsList(customTagInput)
                                        if (parsed.isNotEmpty()) {
                                            selectedTags = selectedTags + parsed
                                            customTagInput = ""
                                        }
                                    }
                                ) {
                                    Text("+ 添加标签")
                                }
                            }
                        }
                    }

                    // Reimburse / AA Split Toggle (for Expense)
                    if (flowIdx == 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("NONE" to "普通消费", "PENDING_REIMBURSE" to "待报销", "PENDING_AA" to "AA垫付").forEach { (code, label) ->
                                val active = reimburseMode == code
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) luma.warningAmber else luma.glassSurface)
                                        .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                        .clickable { reimburseMode = code }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) Color.White else luma.textSecondary)
                                }
                            }
                            if (reimburseMode == "PENDING_AA") {
                                TextButton(onClick = { aaPeopleCount = if (aaPeopleCount >= 6) 2 else aaPeopleCount + 1 }) {
                                    Text("${aaPeopleCount}人AA")
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("添加备注（如：和朋友吃火锅、打车去机场）") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_note_input")
                    )

                    // Optional "Save as 2-Second Quick Template" toggle on new Expense/Income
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
                            OutlinedTextField(
                                value = templateTitle,
                                onValueChange = { templateTitle = it },
                                placeholder = { Text("模板短名（留空默认用备注或分类名）") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Tactile Calculator Keypad (exact integer-cent precision via MoneyMath)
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
                                val mergedTagsCsv = if (type == "TRANSFER") "" else normalizeTagsCsv((selectedTags + pendingCustomTags).joinToString(","))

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
                                    timestamp = editingTx?.timestamp ?: System.currentTimeMillis(),
                                    entrySource = editingTx?.entrySource ?: "MANUAL",
                                    reimburseStatus = if (type == "EXPENSE") reimburseMode else "NONE",
                                    splitAmount = splitCny,
                                    tagsCsv = mergedTagsCsv,
                                    refundTargetTxId = editingTx?.refundTargetTxId,
                                    refundedAmountCny = editingTx?.refundedAmountCny ?: 0.0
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

                // ============ 2. ONE-SENTENCE & RECEIPT PHOTO AI PARSER ============
                QuickEntryTab.AI_SINGLE -> {
                    val activeOcr = state.activeProfileFor(AiScenario.RECEIPT_OCR)
                    val activeBatch = state.activeProfileFor(AiScenario.BATCH_PARSE)
                    Text(
                        text = "当前路由：文本「${activeBatch.name}」 · 识图「${activeOcr.name}」",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.sapphire
                    )

                    OutlinedTextField(
                        value = aiSingleInput,
                        onValueChange = { aiSingleInput = it },
                        label = { Text("说/输入一句话（如：昨晚打车回酒店46块微信付的）") },
                        minLines = 2,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_single_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        LumaPrimaryButton(
                            text = "AI 一句话解析",
                            icon = LumaIcons.AutoAwesome,
                            enabled = aiSingleInput.isNotBlank() && !aiState.isParsing,
                            onClick = { onParseNaturalText(aiSingleInput) },
                            modifier = Modifier.weight(1f)
                        )
                        LumaFrostedButton(
                            text = "选小票/截图",
                            icon = LumaIcons.PhotoLibrary,
                            enabled = !aiState.isParsing,
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_receipt_photo_button")
                        )
                    }

                    pickedPhotoUri?.let { uri ->
                        AsyncImage(
                            model = uri,
                            contentDescription = "已选小票图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                    }

                    ParsedDraftsPreviewSection(
                        aiState = aiState,
                        onUpdateDraft = onUpdateDraft,
                        onConfirmSave = { drafts -> onSaveBatchDrafts(drafts, "AI_SINGLE") }
                    )
                }

                // ============ 3. BATCH NATURAL LANGUAGE ORGANIZER ============
                QuickEntryTab.AI_BATCH -> {
                    val activeBatch = state.activeProfileFor(AiScenario.BATCH_PARSE)
                    Text(
                        text = "一段话智能整理所有支出与收入 · 当前路由：${activeBatch.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.aiViolet
                    )
                    OutlinedTextField(
                        value = aiBatchInput,
                        onValueChange = { aiBatchInput = it },
                        label = { Text("输入一整天或整趟旅行的收支流水…") },
                        placeholder = { Text("例：早饭包子豆浆12元微信，坐地铁4块，中午和同事吃火锅AA我付了136支付宝，下午报销差旅费350进储蓄卡，晚上超市买水果54.5") },
                        minLines = 4,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_batch_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        LumaFrostedButton(
                            text = "示例段落",
                            onClick = {
                                aiBatchInput = "早饭包子豆浆12元微信，坐地铁4块，中午和同事吃火锅AA我付了136支付宝，下午报销差旅费350进储蓄卡，晚上超市买水果54.5"
                            }
                        )
                        LumaPrimaryButton(
                            text = "一键整理出全部明细",
                            icon = LumaIcons.AutoAwesome,
                            enabled = aiBatchInput.isNotBlank() && !aiState.isParsing,
                            onClick = { onParseNaturalText(aiBatchInput) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_batch_parse_button")
                        )
                    }

                    ParsedDraftsPreviewSection(
                        aiState = aiState,
                        onUpdateDraft = onUpdateDraft,
                        onConfirmSave = { drafts -> onSaveBatchDrafts(drafts, "AI_BATCH") }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ParsedDraftsPreviewSection(
    aiState: AiUiState,
    onUpdateDraft: (ParsedTransactionDraft) -> Unit,
    onConfirmSave: (List<ParsedTransactionDraft>) -> Unit
) {
    val luma = LocalLumaColors.current
    if (aiState.isParsing) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("正在智能拆解收支明细…", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
        }
    }

    aiState.parseError?.let { err ->
        Text(err, style = MaterialTheme.typography.bodyMedium, color = luma.expenseCoral)
    }

    aiState.parseResult?.let { result ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "解析引擎：${result.engineLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = if (result.requiresFirebaseNotice) luma.warningAmber else luma.sapphire
            )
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

            result.drafts.forEach { draft ->
                val cat = FinanceCatalog.findCategory(draft.categoryId)
                LumaGlassCard(cornerRadius = 18.dp, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = draft.selected,
                            onCheckedChange = { onUpdateDraft(draft.copy(selected = it)) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (draft.type == "INCOME") "收入" else "支出",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (draft.type == "INCOME") luma.incomeGreen else luma.expenseCoral,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background((if (draft.type == "INCOME") luma.incomeGreen else luma.expenseCoral).copy(alpha = 0.14f))
                                        .clickable {
                                            val flipped = if (draft.type == "INCOME") "EXPENSE" else "INCOME"
                                            val newCat = FinanceCatalog.guessCategory(draft.note, flipped).id
                                            onUpdateDraft(draft.copy(type = flipped, categoryId = newCat))
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Text(cat.name, style = MaterialTheme.typography.labelMedium, color = cat.color)
                                if (draft.accountHint.isNotBlank()) {
                                    Text("· ${draft.accountHint}", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                                }
                            }
                            Text(draft.note, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        }
                        val cur = FinanceCatalog.findCurrency(draft.currencyCode)
                        Text(
                            text = "${if (draft.type == "INCOME") "+" else "-"}${cur.symbol}${String.format(Locale.US, "%.2f", draft.amount)}",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (draft.type == "INCOME") luma.incomeGreen else luma.textPrimary
                        )
                    }
                }
            }

            val selectedCount = result.drafts.count { it.selected && it.amount > 0 }
            if (selectedCount > 0) {
                LumaPrimaryButton(
                    text = "一键全部入账 ($selectedCount 笔)",
                    icon = Icons.Rounded.Check,
                    onClick = { onConfirmSave(result.drafts) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_batch_save_button")
                )
            }
        }
    }
}

@Composable
private fun CalculatorKeypad(
    onKey: (String) -> Unit,
    onConfirm: () -> Unit
) {
    val luma = LocalLumaColors.current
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
                            )
                            .clickable { if (isSave) onConfirm() else onKey(key) },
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
