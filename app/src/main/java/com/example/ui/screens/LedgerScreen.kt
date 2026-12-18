package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.LocalRuleEngine
import com.example.ai.ParsedTransactionDraft
import com.example.ai.RuleTraceReport
import com.example.auto.NotificationCaptureDiagnostics
import com.example.auto.NotificationHelper
import com.example.data.FinanceCatalog
import com.example.data.MoneyMath
import com.example.data.PendingAutoRecordEntity
import com.example.data.QuickTemplateEntity
import com.example.data.TransactionEntity
import com.example.domain.LedgerFilterCriteria
import com.example.domain.LedgerFilterResult
import com.example.domain.LedgerSortOrder
import com.example.domain.LedgerTypeFilter
import com.example.domain.MultiFilterEngine
import com.example.ui.components.LumaAnimatedProgressBar
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaCalendarDatePickerDialog
import com.example.ui.components.LumaConfirmDialog
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaGlassOptionPickerDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPickerOption
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.RollingMoneyText
import com.example.ui.components.epochMillisToDayKey
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaImeBottomPadding
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.sheets.BatchActionFloatingDock
import kotlinx.coroutines.launch
import com.example.ui.sheets.BulkCategoryDialog
import com.example.ui.sheets.BulkMoveAccountDialog
import com.example.ui.sheets.BulkTagDialog
import com.example.ui.sheets.MultiFilterBottomSheet
import com.example.ui.sheets.QuickTemplateManagerSheet
import com.example.ui.sheets.RefundOffsetDialog
import com.example.media.TransactionMediaAttachment
import com.example.ui.components.MemoryVaultUiBridge
import com.example.ui.components.TransactionMemorySection
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaMoneyLargeStyle
import com.example.ui.theme.LumaMoneySmallStyle
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.PrecomputedDayGroup
import com.example.viewmodel.QuickEntryTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LedgerScreen(
    state: FinanceDashboardState,
    onSelectLedger: (Long) -> Unit,
    onShiftMonth: (Int) -> Unit,
    onSelectCalendarDay: (Long) -> Unit = {},
    onClearSelectedCalendarDay: () -> Unit = {},
    onOpenLedgerPreferences: () -> Unit = {},
    onTogglePrivacy: () -> Unit,
    onOpenQuickEntry: (QuickEntryTab, TransactionEntity?) -> Unit,
    onExecuteQuickTemplate: (QuickTemplateEntity) -> Unit,
    onSaveQuickTemplate: (String, String, Double, String, String, Long, String, String) -> Unit,
    onDeleteQuickTemplate: (QuickTemplateEntity) -> Unit,
    onDeleteTx: (TransactionEntity) -> Unit,
    onRefundOffset: (TransactionEntity, Double, Long, String) -> Unit,
    onRefundOffsetWithCollapse: ((TransactionEntity, Double, Long, String, Boolean) -> Unit)? = null,
    onBulkUpdateCategory: (Set<Long>, String) -> Unit,
    onBulkMoveAccount: (Set<Long>, Long) -> Unit,
    onBulkAddTags: (Set<Long>, List<String>) -> Unit,
    onBulkDeleteTransactions: (Set<Long>) -> Unit,
    onSettleReimburse: (TransactionEntity, Long) -> Unit,
    onConfirmAutoRecord: (Long) -> Unit,
    onConfirmAllAutoRecords: () -> Unit = {},
    onEditAutoRecord: (PendingAutoRecordEntity) -> Unit = {},
    onDismissAutoRecord: (Long) -> Unit,
    backgroundParseRunningCount: Int = 0,
    onSimulateAutoNotify: () -> Unit,
    onBatchModeChanged: (Boolean) -> Unit = {},
    onPreviewLocalRules: (String) -> RuleTraceReport = { LocalRuleEngine.evaluateWithTrace(it) },
    onInstantBookDrafts: (List<ParsedTransactionDraft>) -> Unit = {},
    onOpenAutoAccountingHub: () -> Unit = {},
    onRepeatTx: (TransactionEntity) -> Unit = {},
    memoryBridge: MemoryVaultUiBridge? = null,
    onUpdateTransactionMemory: (TransactionEntity, String, List<TransactionMediaAttachment>, List<TransactionMediaAttachment>) -> Unit = { _, _, _, _ -> }
) {
    val luma = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var ledgerMenuOpen by remember { mutableStateOf(false) }
    var calendarPickerOpen by remember { mutableStateOf(false) }
    var showMemoryTimeline by remember { mutableStateOf(false) }
    var filterCriteria by remember { mutableStateOf(LedgerFilterCriteria()) }
    var showMultiFilterSheet by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }

    val ledgerMemoryCount = remember(state.allTransactions, state.selectedLedgerId) {
        val lId = state.selectedLedger?.id ?: 1L
        state.allTransactions.count { it.ledgerId == lId && it.hasRichMemory }
    }

    BackHandler(enabled = showMemoryTimeline) {
        showMemoryTimeline = false
    }

    var inspectingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var refundTargetTx by remember { mutableStateOf<TransactionEntity?>(null) }

    // Zero-wait Clipboard Instant-Parse Pill state (checked quietly on ON_RESUME)
    var clipboardSuggestion by remember { mutableStateOf<Pair<String, RuleTraceReport>?>(null) }
    var dismissedClipboardText by remember { mutableStateOf<String?>(null) }

    // Live Auto-Accounting Guardian Status (refreshed cleanly on ON_RESUME + live Service Flows)
    var guardianResumeTick by remember { mutableStateOf(0) }
    val notifBound by NotificationCaptureDiagnostics.isServiceBound.collectAsStateWithLifecycle()
    val a11yBound by NotificationCaptureDiagnostics.isAccessibilityBound.collectAsStateWithLifecycle()
    val notifEnabled = remember(context, guardianResumeTick, notifBound) {
        notifBound || NotificationHelper.isNotificationListenerEnabled(context)
    }
    val a11yEnabled = remember(context, guardianResumeTick, a11yBound) {
        a11yBound || NotificationHelper.isAccessibilityServiceEnabled(context)
    }

    DisposableEffect(lifecycleOwner, state.prefs.customRules, state.prefs.learnedRules) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                guardianResumeTick += 1
                val clipText = runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                }.getOrNull()
                if (!clipText.isNullOrBlank() && clipText.length in 3..180 && clipText != dismissedClipboardText) {
                    val report = onPreviewLocalRules(clipText)
                    if (report.shouldBypassAi && report.drafts.isNotEmpty()) {
                        clipboardSuggestion = clipText to report
                    } else if (clipboardSuggestion?.first != clipText) {
                        clipboardSuggestion = null
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Long-press multi-select batch mode
    var batchMode by remember { mutableStateOf(false) }
    var selectedTxIds by remember { mutableStateOf(emptySet<Long>()) }
    var showBulkCategoryDialog by remember { mutableStateOf(false) }
    var showBulkMoveDialog by remember { mutableStateOf(false) }
    var showBulkTagDialog by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }

    LaunchedEffect(batchMode) {
        onBatchModeChanged(batchMode)
        if (!batchMode) selectedTxIds = emptySet()
    }

    BackHandler(enabled = batchMode) {
        batchMode = false
    }

    val accountsMap = state.accountsById
    val activeDayKey = state.selectedDayFilterKey
    val isDefaultUnfiltered = remember(filterCriteria) { filterCriteria == LedgerFilterCriteria() }
    val baseTransactions = remember(state.cycleTransactions, state.precomputedDayGroups, activeDayKey) {
        if (activeDayKey == null) state.cycleTransactions
        else state.precomputedDayGroups.flatMap { it.transactions }
    }

    val filterResult = remember(
        baseTransactions,
        filterCriteria,
        isDefaultUnfiltered,
        activeDayKey,
        state.monthlyExpense,
        state.monthlyIncome,
        state.precomputedDayGroups
    ) {
        if (isDefaultUnfiltered) {
            if (activeDayKey == null) {
                LedgerFilterResult(
                    transactions = baseTransactions,
                    netExpense = state.monthlyExpense,
                    totalIncome = state.monthlyIncome,
                    totalRefund = 0.0
                )
            } else {
                var expCents = 0L
                var incCents = 0L
                for (i in state.precomputedDayGroups.indices) {
                    val g = state.precomputedDayGroups[i]
                    expCents += MoneyMath.toCents(g.netExpense)
                    incCents += MoneyMath.toCents(g.totalIncome)
                }
                LedgerFilterResult(
                    transactions = baseTransactions,
                    netExpense = MoneyMath.fromCents(expCents),
                    totalIncome = MoneyMath.fromCents(incCents),
                    totalRefund = 0.0
                )
            }
        } else {
            MultiFilterEngine.filterAndSort(baseTransactions, filterCriteria)
        }
    }
    val filteredTransactions = filterResult.transactions

    val dayFormat = remember { SimpleDateFormat("M月d日 EEEE", Locale.CHINA) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    // 120Hz fast-path: reuse off-main-thread precomputed day groups whenever unfiltered (both full cycle and single-day calendar filter!)
    val dayGroups: List<PrecomputedDayGroup> = remember(
        isDefaultUnfiltered,
        state.precomputedDayGroups,
        filteredTransactions,
        filterCriteria.sortOrder
    ) {
        if (isDefaultUnfiltered) {
            state.precomputedDayGroups
        } else if (filterCriteria.sortOrder == LedgerSortOrder.TIME_DESC || filterCriteria.sortOrder == LedgerSortOrder.TIME_ASC) {
            filteredTransactions.groupBy { tx -> dayFormat.format(Date(tx.timestamp)) }
                .map { (label, list) ->
                    var expCents = 0L
                    var incCents = 0L
                    for (i in list.indices) {
                        val t = list[i]
                        if (t.type == "EXPENSE") expCents += MoneyMath.toCents(t.netExpenseCny)
                        else if (t.type == "INCOME") incCents += MoneyMath.toCents(t.amountCny)
                    }
                    PrecomputedDayGroup(
                        dayLabel = label,
                        transactions = list,
                        netExpense = MoneyMath.fromCents(expCents),
                        totalIncome = MoneyMath.fromCents(incCents)
                    )
                }
        } else {
            listOf(
                PrecomputedDayGroup(
                    dayLabel = "按金额排序结果 (${filteredTransactions.size} 笔)",
                    transactions = filteredTransactions,
                    netExpense = filterResult.netExpense,
                    totalIncome = filterResult.totalIncome
                )
            )
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier = Modifier.fillMaxSize()) {
        if (showMemoryTimeline) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaScreenHeader(
                        eyebrow = "WW.FOLIO · SHIGUANG JOURNAL",
                        title = "拾光手账",
                        trailing = {
                            val privacyInteraction = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .lumaTactilePress(privacyInteraction, pressedScale = 0.93f)
                                    .size(42.dp)
                                    .lumaLiquidGlass(shape = CircleShape, elevation = 3.dp)
                                    .clickable(interactionSource = privacyInteraction, indication = null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onTogglePrivacy()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.prefs.privacyMask) LumaIcons.VisibilityOff else LumaIcons.Visibility,
                                    contentDescription = "隐私隐藏金额",
                                    tint = luma.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    )
                    com.example.ui.components.LumaSegmentedControl(
                        items = listOf(
                            "账单明细",
                            if (ledgerMemoryCount > 0) "拾光手账 ($ledgerMemoryCount)" else "拾光手账"
                        ),
                        selectedIndex = 1,
                        onSelect = { idx ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showMemoryTimeline = idx == 1
                        }
                    )
                }
                MemoryTimelineContent(
                    state = state,
                    mediaVaultManager = memoryBridge?.mediaVaultManager,
                    onOpenTransactionDetail = { tx -> inspectingTx = tx },
                    onCreateMemoryTx = { onOpenQuickEntry(QuickEntryTab.MANUAL, null) },
                    onShowToast = { msg, isWarn ->
                        if (isWarn) memoryBridge?.onShowWarningToast?.invoke(msg)
                        else android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = navBottomPadding + 180.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            // 1. Unified Editorial Header + Frosted Ledger Controls
            item(key = "ledger_header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumaScreenHeader(
                        eyebrow = "WW.FOLIO · ${state.activeCycle.shortRangeLabel}",
                        title = "账本明细",
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val guardianInteraction = remember { MutableInteractionSource() }
                                val dualGuardian = notifEnabled && a11yEnabled
                                val singleGuardian = notifEnabled || a11yEnabled
                                val guardianDotColor = when {
                                    dualGuardian -> luma.incomeGreen
                                    singleGuardian -> luma.champagne
                                    else -> luma.warningAmber
                                }
                                val guardianLabel = when {
                                    dualGuardian -> "双通道守护"
                                    singleGuardian -> "单通道"
                                    else -> "开启无感"
                                }
                                Row(
                                    modifier = Modifier
                                        .testTag("home_auto_guardian_pill")
                                        .lumaTactilePress(guardianInteraction, pressedScale = 0.94f)
                                        .height(42.dp)
                                        .lumaLiquidGlass(shape = CircleShape, elevation = 3.dp)
                                        .clickable(interactionSource = guardianInteraction, indication = null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onOpenAutoAccountingHub()
                                        }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(guardianDotColor)
                                    )
                                    Text(
                                        text = guardianLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (dualGuardian) luma.textPrimary else guardianDotColor,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }

                                val privacyInteraction = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .testTag("privacy_mask_toggle")
                                        .lumaTactilePress(privacyInteraction, pressedScale = 0.93f)
                                        .size(42.dp)
                                        .lumaLiquidGlass(shape = CircleShape, elevation = 3.dp)
                                        .clickable(interactionSource = privacyInteraction, indication = null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onTogglePrivacy()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (state.prefs.privacyMask) LumaIcons.VisibilityOff else LumaIcons.Visibility,
                                        contentDescription = "隐私隐藏金额",
                                        tint = if (state.prefs.privacyMask) luma.champagne else luma.textSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    )

                    com.example.ui.components.LumaSegmentedControl(
                        items = listOf(
                            "账单明细",
                            if (ledgerMemoryCount > 0) "拾光手账 ($ledgerMemoryCount)" else "拾光手账"
                        ),
                        selectedIndex = 0,
                        onSelect = { idx ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showMemoryTimeline = idx == 1
                        },
                        modifier = Modifier.testTag("ledger_mode_switch")
                    )

                    // Zero-Wait Clipboard Instant-Parse Pill (appears only when clipboard contains a high-confidence bill)
                    clipboardSuggestion?.let { (rawClip, report) ->
                        val firstDraft = report.drafts.first()
                        val cat = FinanceCatalog.findCategory(firstDraft.categoryId)
                        val sign = when (firstDraft.type) {
                            "INCOME" -> "+"
                            "TRANSFER" -> "⇄"
                            else -> "-"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clipboard_instant_parse_pill")
                                .clip(RoundedCornerShape(16.dp))
                                .background(luma.incomeGreen.copy(alpha = 0.11f))
                                .border(0.8.dp, luma.incomeGreen.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "⚡ 剪贴板秒解 (${report.drafts.size}笔 · ${report.elapsedLabel})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.incomeGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = buildString {
                                        if (firstDraft.dateLabel.isNotBlank()) append("[${firstDraft.dateLabel}] ")
                                        if (firstDraft.type == "TRANSFER") {
                                            append("${firstDraft.accountHint.ifBlank { "源" }}→${firstDraft.toAccountHint.ifBlank { "目标" }} ")
                                        } else {
                                            append("${cat.name} ")
                                        }
                                        append("$sign¥${String.format(Locale.US, "%.2f", firstDraft.amount)}")
                                        if (report.drafts.size > 1) append(" 等${report.drafts.size}笔")
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(luma.fabContainer)
                                        .clickable {
                                            onInstantBookDrafts(report.drafts)
                                            dismissedClipboardText = rawClip
                                            clipboardSuggestion = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "一键秒记",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.fabContent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "忽略",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary,
                                    modifier = Modifier
                                        .clickable {
                                            dismissedClipboardText = rawClip
                                            clipboardSuggestion = null
                                        }
                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(end = 10.dp)
                        ) {
                            val ledger = state.selectedLedger
                            val ledgerColor = Color(ledger?.accentHex ?: 0xFF9A7B4F)
                            val ledgerInteraction = remember { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .testTag("ledger_switcher_button")
                                    .lumaTactilePress(ledgerInteraction, pressedScale = 0.96f)
                                    .lumaLiquidGlass(shape = RoundedCornerShape(18.dp), elevation = 3.dp)
                                    .clickable(interactionSource = ledgerInteraction, indication = null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ledgerMenuOpen = true
                                    }
                                    .padding(horizontal = 13.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(ledgerColor)
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = ledger?.name ?: "日常账本",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    softWrap = false,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "切换账本",
                                    tint = luma.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .lumaLiquidGlass(shape = RoundedCornerShape(18.dp), elevation = 3.dp)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onShiftMonth(-1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(LumaIcons.ChevronLeft, contentDescription = "上个周期", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { calendarPickerOpen = true }
                                    .padding(horizontal = 6.dp, vertical = 5.dp)
                                    .testTag("ledger_calendar_trigger"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val dayLabel = remember(state.selectedDayFilterMillis, state.activeCycle.displayTitle) {
                                    state.selectedDayFilterMillis?.let {
                                        SimpleDateFormat("M月d日", Locale.CHINA).format(Date(it))
                                    } ?: state.activeCycle.displayTitle
                                }
                                Text(
                                    text = dayLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = if (state.selectedDayFilterMillis != null) luma.champagne else luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "选择日期",
                                    tint = if (state.selectedDayFilterMillis != null) luma.champagne else luma.textSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            IconButton(
                                onClick = { onShiftMonth(1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(LumaIcons.ChevronRight, contentDescription = "下个周期", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // Active single-day filter banner with 1-tap reset back to full month
                    AnimatedVisibility(
                        visible = state.selectedDayFilterMillis != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        state.selectedDayFilterMillis?.let { filterMillis ->
                            val dayTitle = remember(filterMillis) {
                                SimpleDateFormat("yyyy年M月d日 EEEE", Locale.CHINA).format(Date(filterMillis))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lumaLiquidGlass(shape = RoundedCornerShape(14.dp), elevation = 2.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已筛选：$dayTitle · 共 ${filteredTransactions.size} 笔",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "查看整月 ×",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onClearSelectedCalendarDay() }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                        .testTag("clear_day_filter_btn")
                                )
                            }
                        }
                    }
                }
            }

            // 2. Background AI Progress & Pending Auto-Bookkeeping Review Queue
            if (backgroundParseRunningCount > 0) {
                item(key = "bg_ai_running") {
                    LumaGlassCard(cornerRadius = 18.dp, contentPadding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(LumaIcons.AutoAwesome, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(18.dp))
                            Text(
                                text = "AI 后台正在识别 $backgroundParseRunningCount 项账单，完成后将自动出现在待审核区…",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            if (state.pendingAutoRecords.size >= 2) {
                item(key = "pending_review_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "待审核自动 / AI 账单（${state.pendingAutoRecords.size} 笔）",
                            style = MaterialTheme.typography.labelLarge,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = onConfirmAllAutoRecords,
                            modifier = Modifier.testTag("confirm_all_pending_records_btn")
                        ) {
                            Icon(LumaIcons.DoneAll, contentDescription = null, tint = luma.incomeGreen, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("全部一键通过", color = luma.incomeGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            items(state.pendingAutoRecords, key = { "auto_${it.id}" }, contentType = { "pending_auto" }) { pending ->
                PendingAutoRecordBanner(
                    record = pending,
                    privacyMask = state.prefs.privacyMask,
                    onConfirm = { onConfirmAutoRecord(pending.id) },
                    onEdit = { onEditAutoRecord(pending) },
                    onDismiss = { onDismissAutoRecord(pending.id) }
                )
            }

            // 3. Cycle Hero Card with Daily Safe-to-Spend Allowance & Rollover Badge
            item(key = "ledger_hero_card", contentType = "hero_card") {
                val ledgerAccent = Color(state.selectedLedger?.accentHex ?: 0xFF9A7B4F)
                LumaAuroraHeroCard(
                    accentPrimary = ledgerAccent,
                    accentSecondary = luma.indigo,
                    accentTertiary = luma.cyan
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${state.activeCycle.displayTitle} 结余 (${state.selectedLedger?.name ?: "日常账本"})",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.pendingReimburseTotal > 0.0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.2f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "待收/报销 ${formatMoney(state.pendingReimburseTotal, state.prefs.privacyMask)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    RollingMoneyText(
                        amount = state.monthlyBalance,
                        privacyMask = state.prefs.privacyMask,
                        style = LumaMoneyLargeStyle,
                        color = Color.White
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text("周期净支出", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                            Spacer(Modifier.height(2.dp))
                            RollingMoneyText(
                                amount = state.monthlyExpense,
                                privacyMask = state.prefs.privacyMask,
                                style = LumaMoneySmallStyle,
                                color = Color.White
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text("周期收入", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                            Spacer(Modifier.height(2.dp))
                            RollingMoneyText(
                                amount = state.monthlyIncome,
                                privacyMask = state.prefs.privacyMask,
                                style = LumaMoneySmallStyle,
                                color = Color.White
                            )
                        }
                    }

                    // Dynamic Daily Allowance + Budget Rollover Bar
                    state.dailyAllowance?.let { allowance ->
                        if (allowance.effectiveBudget > 0.0) {
                            Spacer(Modifier.height(14.dp))
                            val ratio = (allowance.currentSpent / allowance.effectiveBudget).toFloat().coerceIn(0f, 1.2f)
                            val statusColor = when {
                                allowance.isOverBudget || ratio >= 0.95f -> Color(0xFFE06D5E)
                                ratio >= 0.75f -> Color(0xFFDAA44A)
                                else -> Color(0xFF4BA87D)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (allowance.isOverBudget) {
                                        "已超出预算 ${formatMoney(-allowance.remainingBudget, state.prefs.privacyMask)}"
                                    } else {
                                        "今日剩余可花 ${formatMoney(allowance.dailyAllowance, state.prefs.privacyMask)}/天 · 剩 ${allowance.remainingDays} 天"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (allowance.isOverBudget) Color(0xFFFFB2A6) else Color(0xFFF3D59B),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${(ratio * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = statusColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (allowance.rolloverActive && allowance.carryInRollover != 0.0) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = if (allowance.carryInRollover > 0) {
                                        "含上周期结余结转 +${formatMoney(allowance.carryInRollover, state.prefs.privacyMask)}（有效预算 ${formatMoney(allowance.effectiveBudget, state.prefs.privacyMask)}）"
                                    } else {
                                        "已抵扣上周期超支 ${formatMoney(allowance.carryInRollover, state.prefs.privacyMask)}（有效预算 ${formatMoney(allowance.effectiveBudget, state.prefs.privacyMask)}）"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.74f)
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            LumaAnimatedProgressBar(
                                progress = ratio.coerceIn(0f, 1f),
                                color = statusColor,
                                trackColor = Color.White.copy(alpha = 0.20f),
                                height = 6.dp
                            )
                        }
                    }
                }
            }

            // 4. 2-Second Quick Templates Horizontal Rail
            item(key = "ledger_quick_templates", contentType = "quick_templates") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(state.quickTemplates, key = { "qt_${it.id}" }) { tpl ->
                        val cat = FinanceCatalog.findCategory(tpl.categoryId)
                        val tplInteraction = remember(tpl.id) { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .testTag("quick_template_chip_${tpl.id}")
                                .lumaTactilePress(tplInteraction, pressedScale = 0.95f)
                                .lumaLiquidGlass(
                                    shape = RoundedCornerShape(16.dp),
                                    elevation = 2.dp,
                                    tintAlpha = if (luma.isDark) 0.68f else 0.84f,
                                    borderWidth = 0.7.dp
                                )
                                .clickable(interactionSource = tplInteraction, indication = null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onExecuteQuickTemplate(tpl)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(cat.icon, contentDescription = null, tint = cat.color, modifier = Modifier.size(15.dp))
                            Text(
                                text = tpl.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = formatMoney(tpl.amount, state.prefs.privacyMask),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .testTag("manage_quick_templates_chip")
                                .clip(RoundedCornerShape(16.dp))
                                .background(luma.champagne.copy(alpha = 0.13f))
                                .border(0.65.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                .clickable { showTemplateManager = true }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(14.dp))
                            Text("速记模板", style = MaterialTheme.typography.labelMedium, color = luma.champagne, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 5. Search, Type Filter Pills, Multi-Filter Sheet Trigger & Filtered Net Summary
            item(key = "ledger_search_filters", contentType = "search_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(
                        value = filterCriteria.searchQuery,
                        onValueChange = { filterCriteria = filterCriteria.copy(searchQuery = it) },
                        placeholder = { Text("搜索商户、备注、分类或 #标签…", color = luma.textTertiary) },
                        leadingIcon = { Icon(LumaIcons.Search, contentDescription = null, tint = luma.textSecondary, modifier = Modifier.size(19.dp)) },
                        trailingIcon = {
                            if (filterCriteria.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { filterCriteria = filterCriteria.copy(searchQuery = "") }) {
                                    Icon(LumaIcons.Close, contentDescription = "清除", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = luma.glassSurface,
                            unfocusedContainerColor = luma.glassSurface,
                            focusedBorderColor = luma.champagne.copy(alpha = 0.65f),
                            unfocusedBorderColor = luma.glassBorderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LedgerTypeFilter.entries) { filter ->
                            val active = filterCriteria.typeFilter == filter
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (active) {
                                            Modifier
                                                .clip(RoundedCornerShape(15.dp))
                                                .background(luma.fabContainer)
                                        } else {
                                            Modifier.lumaLiquidGlass(
                                                shape = RoundedCornerShape(15.dp),
                                                elevation = 2.dp,
                                                borderWidth = 0.65.dp
                                            )
                                        }
                                    )
                                    .clickable { filterCriteria = filterCriteria.copy(typeFilter = filter) }
                                    .padding(horizontal = 13.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = filter.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) luma.fabContent else luma.textSecondary,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }

                        item {
                            val dimCount = filterCriteria.activeDimensionCount
                            Row(
                                modifier = Modifier
                                    .testTag("open_multi_filter_button")
                                    .then(
                                        if (dimCount > 0) {
                                            Modifier
                                                .clip(RoundedCornerShape(15.dp))
                                                .background(luma.sapphire)
                                        } else {
                                            Modifier.lumaLiquidGlass(
                                                shape = RoundedCornerShape(15.dp),
                                                elevation = 2.dp,
                                                borderWidth = 0.65.dp
                                            )
                                        }
                                    )
                                    .clickable { showMultiFilterSheet = true }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    LumaIcons.FilterList,
                                    contentDescription = null,
                                    tint = if (dimCount > 0) Color.White else luma.textSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (dimCount > 0) "多维筛选($dimCount)" else "多维筛选",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (dimCount > 0) Color.White else luma.textSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier
                                    .testTag("quick_batch_organize_chip")
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(luma.champagne.copy(alpha = 0.12f))
                                    .border(0.65.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(15.dp))
                                    .clickable { onOpenQuickEntry(QuickEntryTab.AI_BATCH, null) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(LumaIcons.AutoAwesome, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(14.dp))
                                Text("一段话整理", style = MaterialTheme.typography.labelMedium, color = luma.champagne)
                            }
                        }
                    }

                    if (filterCriteria.activeDimensionCount > 0 || filterCriteria.searchQuery.isNotBlank() || filterCriteria.typeFilter != LedgerTypeFilter.ALL) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.sapphire.copy(alpha = 0.09f))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "命中 ${filteredTransactions.size} 笔 · 净支出 ${formatMoney(filterResult.netExpense, state.prefs.privacyMask)} · 收入 ${formatMoney(filterResult.totalIncome, state.prefs.privacyMask)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = luma.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "重置",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.sapphire,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { filterCriteria = LedgerFilterCriteria() }
                            )
                        }
                    }
                }
            }

            // 6. Empty State or Daily Grouped Glass Cards (120Hz precomputed + Long-Press Multi-Select)
            if (dayGroups.isEmpty()) {
                item(key = "ledger_empty_state", contentType = "empty_state") {
                    LumaGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = 22.dp
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_ledger_1796430618036),
                                contentDescription = "空账单插画",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(165.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "当前周期账单轻如羽翼",
                                style = MaterialTheme.typography.titleLarge,
                                color = luma.textPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "点上方速记模板 2 秒入账、点击下方「+ 记一笔」，或长按任意历史账单进入批量整理模式。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textSecondary
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LumaPrimaryButton(
                                    text = "一段话整理记账",
                                    onClick = { onOpenQuickEntry(QuickEntryTab.AI_BATCH, null) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("empty_batch_ai_button")
                                )
                                LumaFrostedButton(
                                    text = "模拟支付通知",
                                    onClick = onSimulateAutoNotify,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("empty_sim_auto_button")
                                )
                            }
                        }
                    }
                }
            } else {
                items(
                    items = dayGroups,
                    key = { "day_${it.dayLabel}" },
                    contentType = { "day_group" }
                ) { group ->
                    val dayLabel = group.dayLabel
                    val dayList = group.transactions
                    val dayNetExp = group.netExpense
                    val dayInc = group.totalIncome
                    LumaGlassCard(
                        contentPadding = 14.dp,
                        modifier = Modifier.animateItem()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = luma.textSecondary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (dayNetExp > 0) {
                                    Text(
                                        text = "支 ${formatMoney(dayNetExp, state.prefs.privacyMask)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = luma.textSecondary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                if (dayInc > 0) {
                                    Text(
                                        text = "收 +${formatMoney(dayInc, state.prefs.privacyMask)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = luma.incomeGreen,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        dayList.forEachIndexed { idx, tx ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 52.dp, top = 4.dp, bottom = 4.dp),
                                    thickness = 0.5.dp,
                                    color = luma.hairline
                                )
                            }
                            val isSelected = tx.id in selectedTxIds
                            TransactionRowItem(
                                tx = tx,
                                accountName = if (tx.accountId <= 0L) "不记账户" else (accountsMap[tx.accountId]?.name ?: "其他账户"),
                                timeLabel = state.formattedTimesByTxId[tx.id] ?: timeFormat.format(Date(tx.timestamp)),
                                privacyMask = state.prefs.privacyMask,
                                batchMode = batchMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (batchMode) {
                                        selectedTxIds = if (isSelected) selectedTxIds - tx.id else selectedTxIds + tx.id
                                    } else {
                                        inspectingTx = tx
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (!batchMode) {
                                        batchMode = true
                                        selectedTxIds = setOf(tx.id)
                                    } else {
                                        selectedTxIds = if (isSelected) selectedTxIds - tx.id else selectedTxIds + tx.id
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
        }

        // Batch Multi-Select Action Dock
        BatchActionFloatingDock(
            visible = batchMode,
            selectedCount = selectedTxIds.size,
            allSelected = filteredTransactions.isNotEmpty() && selectedTxIds.size >= filteredTransactions.size,
            onToggleSelectAll = {
                selectedTxIds = if (selectedTxIds.size >= filteredTransactions.size) {
                    emptySet()
                } else {
                    filteredTransactions.map { it.id }.toSet()
                }
            },
            onEditCategory = { showBulkCategoryDialog = true },
            onMoveAccount = { showBulkMoveDialog = true },
            onAddTag = { showBulkTagDialog = true },
            onDeleteSelected = { confirmBulkDelete = true },
            onExit = { batchMode = false },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    // Transaction Detail / Edit / Refund Offset / Delete / Settle Reimbursement Modal
    // Unified 120Hz Spring Morphing Liquid Glass Dialog -> Fullscreen (smooth open, morph & dismiss!)
    inspectingTx?.let { rawTx ->
        val tx = remember(rawTx.id, state.allTransactions) {
            state.allTransactions.firstOrNull { it.id == rawTx.id } ?: rawTx
        }
        val cat = FinanceCatalog.findCategory(tx.categoryId)
        val accName = if (tx.accountId <= 0L) "不记账户" else (accountsMap[tx.accountId]?.name ?: "其他账户")
        val isPendingReimburse = tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA"
        var detailJournalBody by remember(tx.id) { mutableStateOf(tx.journalBody) }
        var detailAttachments by remember(tx.id, tx.mediaAttachmentsJson) {
            mutableStateOf(tx.parsedMediaAttachments)
        }
        var isInspectFullscreen by remember(tx.id) { mutableStateOf(false) }
        val hasUnsavedJournal = detailJournalBody.trim() != tx.journalBody.trim()

        androidx.compose.ui.window.Dialog(
            onDismissRequest = {
                if (hasUnsavedJournal) {
                    onUpdateTransactionMemory(tx, detailJournalBody, detailAttachments, emptyList())
                }
                inspectingTx = null
            },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect()
            val detailScope = rememberCoroutineScope()
            val openProgress = remember(tx.id) { androidx.compose.animation.core.Animatable(0f) }
            var isDismissing by remember(tx.id) { mutableStateOf(false) }

            val fsProgress by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (isInspectFullscreen) 1f else 0f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 320f),
                label = "tx_detail_fs_morph"
            )

            LaunchedEffect(tx.id) {
                openProgress.animateTo(1f, com.example.ui.components.LumaMotionSpecs.ModalSpring)
            }

            fun animateDismissDetail(afterDismiss: (() -> Unit)? = null) {
                if (isDismissing) return
                isDismissing = true
                if (hasUnsavedJournal) {
                    onUpdateTransactionMemory(tx, detailJournalBody, detailAttachments, emptyList())
                }
                detailScope.launch {
                    openProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = 190,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing
                        )
                    )
                    inspectingTx = null
                    afterDismiss?.invoke()
                }
            }

            BackHandler {
                if (isInspectFullscreen) {
                    isInspectFullscreen = false
                } else {
                    animateDismissDetail()
                }
            }

            val density = androidx.compose.ui.platform.LocalDensity.current
            val composeStatusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val composeNavBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val (actTopDp, actBottomDp) = remember(context, density) {
                var cur: android.content.Context? = context
                var act: android.app.Activity? = null
                while (cur is android.content.ContextWrapper) {
                    if (cur is android.app.Activity) { act = cur; break }
                    cur = cur.baseContext
                }
                val rootInsets = act?.window?.decorView?.let { androidx.core.view.ViewCompat.getRootWindowInsets(it) }
                val topPx = rootInsets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
                val botPx = rootInsets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                with(density) { topPx.toDp() to botPx.toDp() }
            }
            val safeStatusTop = maxOf(composeStatusTop, actTopDp, 14.dp)
            val safeNavBottom = maxOf(composeNavBottom, actBottomDp, 26.dp)

            val p = openProgress.value.coerceIn(0f, 1.05f)
            val pClamped = p.coerceIn(0f, 1f)
            val morph = fsProgress.coerceIn(0f, 1f)
            val scrimAlpha = (if (luma.isDark) 0.58f else 0.34f) * pClamped * (1f - morph * 0.2f)
            val cornerDp = (28f * (1f - morph)).dp
            val widthFrac = 0.92f + 0.08f * morph
            val verticalPad = (16f * (1f - morph)).dp

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (!isInspectFullscreen) animateDismissDetail()
                    },
                contentAlignment = Alignment.Center
            ) {
                val maxModalHeight = (maxHeight * 0.84f).coerceAtLeast(360.dp)
                val targetHeight = maxModalHeight + (maxHeight - maxModalHeight) * morph
                val minTargetHeight = (maxHeight * morph).coerceAtMost(targetHeight)
                val cardShape = RoundedCornerShape(cornerDp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth(widthFrac)
                        .heightIn(min = minTargetHeight, max = targetHeight)
                        .padding(vertical = verticalPad)
                        .graphicsLayer {
                            val baseScale = 0.92f + 0.08f * p
                            scaleX = baseScale
                            scaleY = baseScale
                            alpha = pClamped
                            translationY = (1f - pClamped) * 36f
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .lumaLiquidGlass(
                            shape = cardShape,
                            elevation = (24f * (1f - morph)).dp,
                            highlightBias = 0.42f,
                            tintAlpha = if (luma.isDark) (0.91f + 0.08f * morph) else (0.95f + 0.04f * morph),
                            borderWidth = (1.35f * (1f - morph)).dp,
                            isActiveLens = true
                        )
                        .padding(top = safeStatusTop * morph, bottom = safeNavBottom * morph)
                        .lumaImeBottomPadding()
                        .padding(horizontal = (20f - 4f * morph).dp, vertical = (18f - 4f * morph).dp)
                ) {
                    // Morphing Editorial Header (Category icon, title, Fullscreen Morph button & Smooth Close)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(cat.color.copy(alpha = 0.14f))
                                    .border(0.6.dp, cat.color.copy(alpha = 0.28f), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = cat.icon,
                                    contentDescription = null,
                                    tint = cat.color,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "TRANSACTION DETAIL · ${cat.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tx.note.ifBlank { cat.name },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "账户：$accName · ${entrySourceLabel(tx.entrySource)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(luma.sapphire.copy(alpha = if (isInspectFullscreen) 0.18f else 0.11f))
                                    .border(0.75.dp, luma.sapphire.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        isInspectFullscreen = !isInspectFullscreen
                                    }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                                    .testTag("tx_detail_fullscreen_toggle")
                            ) {
                                Icon(
                                    imageVector = if (isInspectFullscreen) LumaIcons.CloseFullscreen else LumaIcons.OpenInFull,
                                    contentDescription = if (isInspectFullscreen) "收起弹窗" else "全屏展开",
                                    tint = luma.sapphire,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isInspectFullscreen) "收起" else "全屏",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.sapphire,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            com.example.ui.components.LumaFrostedCloseButton(
                                onClick = { animateDismissDetail() },
                                contentDescription = "关闭账单详情"
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        item(key = "amount_card") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(luma.subtleFill)
                                    .padding(14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = when (tx.type) {
                                            "REFUND" -> "退款冲抵  +${formatMoney(tx.amountCny, state.prefs.privacyMask)}"
                                            "INCOME" -> "+${formatMoney(tx.amountCny, state.prefs.privacyMask)}"
                                            "TRANSFER" -> "账户互转  ${formatMoney(tx.amountCny, state.prefs.privacyMask)}"
                                            else -> if (tx.refundedAmountCny > 0.0) {
                                                "净支 ${formatMoney(tx.netExpenseCny, state.prefs.privacyMask)}"
                                            } else {
                                                "-${formatMoney(tx.amountCny, state.prefs.privacyMask)}"
                                            }
                                        },
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when (tx.type) {
                                            "INCOME", "REFUND" -> luma.incomeGreen
                                            "TRANSFER" -> luma.champagne
                                            else -> luma.textPrimary
                                        }
                                    )
                                    if (tx.type == "EXPENSE" && tx.refundedAmountCny > 0.0) {
                                        Text(
                                            text = "原支出 ${formatMoney(tx.amountCny, state.prefs.privacyMask)} · 已冲抵退款 ${formatMoney(tx.refundedAmountCny, state.prefs.privacyMask)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = luma.incomeGreen
                                        )
                                    }
                                    if (tx.currencyCode != "CNY") {
                                        Text(
                                            text = "原币种：${tx.currencyCode} ${String.format(Locale.US, "%.2f", tx.originalAmount)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = luma.textSecondary
                                        )
                                    }
                                    val formattedFullDate = remember(tx.timestamp) {
                                        SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(tx.timestamp))
                                    }
                                    Text(
                                        text = "时间：$formattedFullDate",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = luma.textSecondary
                                    )
                                }
                            }
                        }

                        if (tx.parsedTags.isNotEmpty()) {
                            item(key = "tags_row") {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tx.parsedTags.forEach { t ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(luma.champagne.copy(alpha = 0.14f))
                                                .border(0.6.dp, luma.champagne.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text("#$t", style = MaterialTheme.typography.labelSmall, color = luma.champagne, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        if (isPendingReimburse) {
                            item(key = "reimburse_banner") {
                                val pendingAmt = if (tx.splitAmount > 0) tx.splitAmount else tx.amountCny
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.warningAmber.copy(alpha = 0.12f))
                                        .border(0.6.dp, luma.warningAmber.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = "当前处于「${if (tx.reimburseStatus == "PENDING_AA") "AA待收" else "待报销"}」状态，待回款 ${formatMoney(pendingAmt, state.prefs.privacyMask)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = luma.warningAmber,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        if (memoryBridge != null) {
                            item(key = "memory_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TransactionMemorySection(
                                        journalBody = detailJournalBody,
                                        onJournalBodyChange = { detailJournalBody = it },
                                        attachments = detailAttachments,
                                        onAttachmentsChange = { next, removed ->
                                            detailAttachments = next
                                            onUpdateTransactionMemory(tx, detailJournalBody, next, removed)
                                        },
                                        bridge = memoryBridge,
                                        onOpenFullscreen = if (!isInspectFullscreen) {
                                            { isInspectFullscreen = true }
                                        } else null
                                    )
                                    if (hasUnsavedJournal) {
                                        LumaPrimaryButton(
                                            text = "保存随笔内容",
                                            icon = Icons.Rounded.Check,
                                            onClick = {
                                                onUpdateTransactionMemory(tx, detailJournalBody, detailAttachments, emptyList())
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("tx_detail_save_journal_btn")
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "action_buttons") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (isPendingReimburse) {
                                    LumaPrimaryButton(
                                        text = "一键核销回款",
                                        icon = LumaIcons.CheckCircleOutline,
                                        onClick = {
                                            onSettleReimburse(tx, tx.accountId)
                                            animateDismissDetail()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    LumaPrimaryButton(
                                        text = "编辑账单",
                                        icon = LumaIcons.Edit,
                                        onClick = {
                                            animateDismissDetail {
                                                onOpenQuickEntry(QuickEntryTab.MANUAL, tx)
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    LumaFrostedButton(
                                        text = "再记一笔",
                                        icon = LumaIcons.Repeat,
                                        tint = luma.sapphire,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onRepeatTx(tx)
                                            animateDismissDetail()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tx_detail_repeat_btn")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (tx.type == "EXPENSE" && tx.netExpenseCny > 0.0) {
                                        LumaFrostedButton(
                                            text = "退款冲抵",
                                            icon = LumaIcons.Undo,
                                            tint = luma.champagne,
                                            onClick = {
                                                animateDismissDetail {
                                                    refundTargetTx = tx
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    LumaFrostedButton(
                                        text = "删除账单",
                                        icon = LumaIcons.DeleteOutline,
                                        tint = luma.expenseCoral,
                                        onClick = {
                                            onDeleteTx(tx)
                                            animateDismissDetail()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Auxiliary Heavy-User Modals & Sheets
    if (showMultiFilterSheet) {
        MultiFilterBottomSheet(
            criteria = filterCriteria,
            accounts = state.accounts,
            knownTags = state.allKnownTags,
            onApply = { filterCriteria = it },
            onDismiss = { showMultiFilterSheet = false }
        )
    }

    if (ledgerMenuOpen) {
        LumaGlassOptionPickerDialog(
            title = "切换账本",
            eyebrow = "LEDGER SWITCHER",
            subtitle = "不同场景独立核算预算与流水",
            options = state.ledgers.map { item ->
                LumaPickerOption(
                    value = item.id,
                    title = item.name,
                    subtitle = if (item.isDefault) "默认主账本 · 本位币 ${item.defaultCurrency}" else "独立场景账本 · 本位币 ${item.defaultCurrency}",
                    dotColor = Color(item.accentHex),
                    badge = item.defaultCurrency
                )
            },
            selectedValue = state.selectedLedgerId,
            onSelect = { onSelectLedger(it) },
            onDismiss = { ledgerMenuOpen = false },
            footerActionText = "管理 / 新建账本",
            onFooterAction = onOpenLedgerPreferences
        )
    }

    if (calendarPickerOpen) {
        val anchorMillis = remember(state.selectedDayFilterMillis, state.selectedYear, state.selectedMonth) {
            state.selectedDayFilterMillis ?: java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.YEAR, state.selectedYear)
                set(java.util.Calendar.MONTH, (state.selectedMonth - 1).coerceIn(0, 11))
            }.timeInMillis
        }
        LumaCalendarDatePickerDialog(
            selectedDateMillis = anchorMillis,
            onSelectDate = { millis -> onSelectCalendarDay(millis) },
            onDismiss = { calendarPickerOpen = false },
            title = "按日期查看账单",
            eyebrow = "CALENDAR FILTER",
            subtitle = "红点标记当日有消费，点选日期可精确查看或记账",
            dailySpendMap = state.dailySpendByDayKey,
            showAllMonthOption = true,
            onSelectAllMonth = onClearSelectedCalendarDay
        )
    }

    if (showTemplateManager) {
        QuickTemplateManagerSheet(
            templates = state.quickTemplates,
            accounts = state.accounts,
            knownTags = state.allKnownTags,
            privacyMask = state.prefs.privacyMask,
            onCreateTemplate = onSaveQuickTemplate,
            onDeleteTemplate = onDeleteQuickTemplate,
            onExecuteTemplate = onExecuteQuickTemplate,
            onDismiss = { showTemplateManager = false }
        )
    }

    refundTargetTx?.let { expTx ->
        RefundOffsetDialog(
            expenseTx = expTx,
            accounts = state.accounts,
            privacyMask = state.prefs.privacyMask,
            onConfirmRefund = { amt, accId, noteStr -> onRefundOffset(expTx, amt, accId, noteStr) },
            onConfirmRefundWithCollapse = onRefundOffsetWithCollapse?.let { cb ->
                { amt, accId, noteStr, collapse -> cb(expTx, amt, accId, noteStr, collapse) }
            },
            onDismiss = { refundTargetTx = null }
        )
    }

    if (showBulkCategoryDialog) {
        BulkCategoryDialog(
            selectedCount = selectedTxIds.size,
            onConfirm = { catId ->
                onBulkUpdateCategory(selectedTxIds, catId)
                batchMode = false
            },
            onDismiss = { showBulkCategoryDialog = false }
        )
    }

    if (showBulkMoveDialog) {
        BulkMoveAccountDialog(
            selectedCount = selectedTxIds.size,
            accounts = state.accounts,
            onConfirm = { accId ->
                onBulkMoveAccount(selectedTxIds, accId)
                batchMode = false
            },
            onDismiss = { showBulkMoveDialog = false }
        )
    }

    if (showBulkTagDialog) {
        BulkTagDialog(
            selectedCount = selectedTxIds.size,
            knownTags = state.allKnownTags,
            onConfirm = { tags ->
                onBulkAddTags(selectedTxIds, tags)
                batchMode = false
            },
            onDismiss = { showBulkTagDialog = false }
        )
    }

    if (confirmBulkDelete) {
        LumaConfirmDialog(
            title = "确认批量删除 ${selectedTxIds.size} 笔账单？",
            message = "删除后将自动回滚所选账单对应的账户余额与关联退款冲抵状态，操作不可恢复。",
            confirmText = "确认删除",
            isDestructive = true,
            onConfirm = {
                onBulkDeleteTransactions(selectedTxIds)
                confirmBulkDelete = false
                batchMode = false
            },
            onDismiss = { confirmBulkDelete = false }
        )
    }
}

@Composable
private fun PendingAutoRecordBanner(
    record: PendingAutoRecordEntity,
    privacyMask: Boolean,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cat = FinanceCatalog.findCategory(record.categoryId)
    val accountHintLabel = record.accountHint.trim().takeIf { it.isNotBlank() }
    val sourceSubtitle = if (accountHintLabel != null && !accountHintLabel.equals(record.sourceApp, ignoreCase = true)) {
        "自动捕获 · ${record.sourceApp} · $accountHintLabel"
    } else {
        "自动捕获 · ${record.sourceApp}"
    }
    LumaGlassCard(
        cornerRadius = 22.dp,
        contentPadding = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, luma.sapphire.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(luma.sapphire.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(LumaIcons.NotificationsActive, contentDescription = null, tint = luma.sapphire, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = sourceSubtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.sapphire,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${record.merchant} · ${cat.name}",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "${if (record.type == "INCOME") "+" else "-"}${formatMoney(record.amount, privacyMask)}",
                style = LumaMoneySmallStyle,
                color = if (record.type == "INCOME") luma.incomeGreen else luma.expenseCoral
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LumaFrostedButton(
                text = "忽略",
                horizontalPadding = 10.dp,
                onClick = onDismiss,
                modifier = Modifier.weight(0.72f)
            )
            LumaFrostedButton(
                text = "编辑",
                horizontalPadding = 10.dp,
                onClick = onEdit,
                modifier = Modifier
                    .weight(0.78f)
                    .testTag("edit_auto_record_${record.id}")
            )
            LumaPrimaryButton(
                text = "一键入账",
                icon = Icons.Rounded.Check,
                onClick = onConfirm,
                modifier = Modifier
                    .weight(1.30f)
                    .testTag("confirm_auto_record_${record.id}")
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TransactionRowItem(
    tx: TransactionEntity,
    accountName: String,
    timeLabel: String,
    privacyMask: Boolean,
    batchMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cat = FinanceCatalog.findCategory(tx.categoryId)
    val isIncome = tx.type == "INCOME"
    val isTransfer = tx.type == "TRANSFER"
    val isRefund = tx.type == "REFUND"
    val amountColor = when {
        isIncome || isRefund -> luma.incomeGreen
        isTransfer -> luma.sapphire
        else -> luma.textPrimary
    }
    val sign = when {
        isIncome || isRefund -> "+"
        isTransfer -> "⇄"
        else -> "-"
    }
    val displayAmount = if (tx.type == "EXPENSE" && tx.refundedAmountCny > 0.0) tx.netExpenseCny else tx.amountCny

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) luma.champagne.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (batchMode) {
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) luma.champagne else luma.hairline)
                    .border(1.dp, if (isSelected) luma.champagne else luma.textTertiary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Rounded.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }

        val iconShape = TransactionRowIconShape
        val iconFillBrush = remember(cat.color, luma.isDark) {
            Brush.verticalGradient(
                listOf(
                    cat.color.copy(alpha = if (luma.isDark) 0.28f else 0.24f),
                    cat.color.copy(alpha = if (luma.isDark) 0.12f else 0.09f)
                )
            )
        }
        val iconBorderBrush = remember(cat.color, luma.isDark) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (luma.isDark) 0.34f else 0.88f),
                    cat.color.copy(alpha = 0.24f)
                )
            )
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(iconShape)
                .background(iconFillBrush)
                .border(
                    width = 0.9.dp,
                    brush = iconBorderBrush,
                    shape = iconShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(cat.icon, contentDescription = cat.name, tint = cat.color, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = tx.note.ifBlank { cat.name },
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isRefund) {
                    MiniBadge("退款冲抵", luma.incomeGreen)
                } else if (tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA") {
                    MiniBadge(if (tx.reimburseStatus == "PENDING_AA") "AA待收" else "待报销", luma.warningAmber)
                } else if (tx.reimburseStatus == "REIMBURSED" || tx.reimburseStatus == "AA_SETTLED") {
                    MiniBadge("已核销", luma.incomeGreen)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${cat.name} · $accountName · $timeLabel" +
                    if (tx.entrySource != "MANUAL") " · ${entrySourceLabel(tx.entrySource)}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val txAttachments = remember(tx.mediaAttachmentsJson) { tx.parsedMediaAttachments }
            val visualCount = remember(txAttachments) { txAttachments.count { it.isVisualMedia } }
            val liveCount = remember(txAttachments) { txAttachments.count { it.isMotionPhoto } }
            val audioCount = remember(txAttachments) { txAttachments.count { it.isAudio } }
            val hasJournal = tx.journalBody.isNotBlank()
            if (tx.refundedAmountCny > 0.0 || tx.parsedTags.isNotEmpty() || tx.hasRichMemory) {
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (tx.refundedAmountCny > 0.0) {
                        MiniBadge("已退 ${formatMoney(tx.refundedAmountCny, privacyMask)}", luma.incomeGreen)
                    }
                    if (hasJournal) {
                        MiniBadge("随笔", luma.sapphire)
                    }
                    if (visualCount > 0) {
                        val suffix = if (liveCount > 0) " · 实况" else ""
                        MiniBadge("影像 $visualCount$suffix", luma.champagne)
                    }
                    if (audioCount > 0) {
                        MiniBadge("语音 $audioCount", luma.warningAmber)
                    }
                    tx.parsedTags.take(3).forEach { tag ->
                        MiniBadge("#$tag", luma.champagne)
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "$sign${formatMoney(displayAmount, privacyMask)}",
                style = LumaMoneySmallStyle,
                color = amountColor
            )
            if (tx.type == "EXPENSE" && tx.refundedAmountCny > 0.0) {
                Text(
                    text = "原 ${formatMoney(tx.amountCny, privacyMask)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            } else if (tx.currencyCode != "CNY") {
                val cur = FinanceCatalog.findCurrency(tx.currencyCode)
                Text(
                    text = "${cur.symbol}${String.format(Locale.US, "%.1f", tx.originalAmount)} ${cur.code}",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textTertiary
                )
            }
        }
    }
}

private val TransactionRowIconShape = RoundedCornerShape(14.dp)
private val MiniBadgeShape = RoundedCornerShape(6.dp)

@Composable
private fun MiniBadge(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(MiniBadgeShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun entrySourceLabel(source: String): String = when (source) {
    "AUTO_NOTIFY" -> "通知自动"
    "ACCESSIBILITY", "AUTO_ACCESSIBILITY" -> "无障碍直读"
    "CLIPBOARD_INSTANT" -> "剪贴板秒记"
    "BACK_TAP" -> "背部敲击"
    "GESTURE" -> "屏幕补记"
    "SHARE" -> "分享直达"
    "AI_SINGLE" -> "智能速记"
    "AI_BATCH" -> "批量整理"
    "RECURRING" -> "周期自动"
    "REIMBURSE_SETTLE" -> "报销核销"
    "TEMPLATE" -> "模板速记"
    "REFUND_OFFSET" -> "退款冲抵"
    else -> "手动记账"
}
