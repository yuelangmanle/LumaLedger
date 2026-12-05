package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AdvisorStreamEvent
import com.example.ai.AiChatMessage
import com.example.ai.AiParseResult
import com.example.ai.AiRepository
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.LiteRtLmEngineManager
import com.example.ai.LocalModelRuntimeState
import com.example.ai.LocalModelStoreManager
import com.example.ai.LocalNlpParser
import com.example.ai.LumaAiRepository
import com.example.ai.ModelMirrorSource
import com.example.ai.ModelStoreUiState
import com.example.ai.OnDeviceModelCatalogItem
import com.example.ai.ParsedTransactionDraft
import com.example.auto.BackTapSensitivity
import com.example.auto.GestureAction
import com.example.auto.GestureTrigger
import com.example.auto.NotificationHelper
import com.example.firebase.CloudLiveStatus
import com.example.firebase.CloudSyncRepository
import com.example.BuildConfig
import com.example.data.AccountEntity
import com.example.data.AppDatabase
import com.example.data.BudgetEntity
import com.example.data.FinanceCatalog
import com.example.data.FinanceRepository
import com.example.data.LedgerEntity
import com.example.data.LocalSecureStore
import com.example.data.MoneyMath
import com.example.data.PendingAutoRecordEntity
import com.example.data.QuickTemplateEntity
import com.example.data.RecurringRuleEntity
import com.example.data.SavingsChallengeEntity
import com.example.data.SavingsGoalEntity
import com.example.data.TransactionEntity
import com.example.data.UserPreferencesState
import com.example.data.defaultApiProfiles
import com.example.data.normalizeTagsCsv
import com.example.data.normalizeTagsList
import com.example.domain.BillingCycleEngine
import com.example.domain.BillingCycleRange
import com.example.domain.BudgetRolloverEngine
import com.example.domain.DailyBudgetAllowance
import com.example.update.AppUpdateChecker
import com.example.update.ReleaseInfo
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class MainTab(val title: String) {
    LEDGER("明细"),
    STATS("统计"),
    AI_ADVISOR("AI顾问"),
    SAVINGS("存钱"),
    PROFILE("我的")
}

enum class QuickEntryTab(val title: String) {
    MANUAL("极速手写"),
    AI_SINGLE("一句话/小票"),
    AI_BATCH("一段话整理")
}

data class ToastBanner(
    val id: String = UUID.randomUUID().toString(),
    val message: String,
    val isWarning: Boolean = false,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Immutable
data class FinanceDashboardState(
    val ledgers: List<LedgerEntity> = emptyList(),
    val selectedLedgerId: Long = 1L,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val accounts: List<AccountEntity> = emptyList(),
    val allTransactions: List<TransactionEntity> = emptyList(),
    val budgets: List<BudgetEntity> = emptyList(),
    val recurringRules: List<RecurringRuleEntity> = emptyList(),
    val savingsGoals: List<SavingsGoalEntity> = emptyList(),
    val savingsChallenges: List<SavingsChallengeEntity> = emptyList(),
    val pendingAutoRecords: List<PendingAutoRecordEntity> = emptyList(),
    val quickTemplates: List<QuickTemplateEntity> = emptyList(),
    val prefs: UserPreferencesState = UserPreferencesState(),
    // Precomputed off-main-thread aggregates for O(1) Compose reads
    val selectedLedger: LedgerEntity? = null,
    val activeCycle: BillingCycleRange = BillingCycleEngine.cycleFor(
        Calendar.getInstance().get(Calendar.YEAR),
        Calendar.getInstance().get(Calendar.MONTH) + 1,
        1
    ),
    val cycleTransactions: List<TransactionEntity> = emptyList(),
    val yearTransactions: List<TransactionEntity> = emptyList(),
    val monthlyExpense: Double = 0.0,
    val monthlyIncome: Double = 0.0,
    val monthlyBalance: Double = 0.0,
    val pendingReimburseTotal: Double = 0.0,
    val totalAssets: Double = 0.0,
    val totalLiabilities: Double = 0.0,
    val netWorth: Double = 0.0,
    val dailyAllowance: DailyBudgetAllowance? = null,
    val overallMonthlyBudget: Double? = null,
    val allKnownTags: List<String> = DEFAULT_KNOWN_TAGS,
    val categorySpentMap: Map<String, Double> = emptyMap()
) {
    val monthKey: String get() = activeCycle.cycleKey
    val monthTransactions: List<TransactionEntity> get() = cycleTransactions

    fun spentForCategoryInMonth(categoryId: String): Double = categorySpentMap[categoryId] ?: 0.0

    fun activeProfileFor(scenario: AiScenario): ApiProfile {
        val id = prefs.routing.profileIdFor(scenario)
        return prefs.apiProfiles.firstOrNull { it.id == id }
            ?: prefs.apiProfiles.firstOrNull()
            ?: defaultApiProfiles().first()
    }

    companion object {
        val DEFAULT_KNOWN_TAGS = listOf("出差", "报销", "装修", "通勤", "周末", "固定开支", "聚餐")
    }
}

@Immutable
data class AiUiState(
    val messages: List<AiChatMessage> = emptyList(),
    val isAdvisorStreaming: Boolean = false,
    val advisorError: String? = null,
    val isParsing: Boolean = false,
    val parseResult: AiParseResult? = null,
    val parseError: String? = null,
    val testingProfileId: String? = null
)

sealed class UpdateCheckUiState {
    data object Idle : UpdateCheckUiState()
    data object Checking : UpdateCheckUiState()
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckUiState()
    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateCheckUiState()
    data class NoReleasePublished(val repoSlug: String) : UpdateCheckUiState()
    data class Error(val message: String) : UpdateCheckUiState()
}

class LumaViewModel(application: Application) : AndroidViewModel(application) {

    private val secureStore = LocalSecureStore(application.applicationContext)
    private val db = AppDatabase.getInstance(application.applicationContext)
    private val financeRepo = FinanceRepository(db, secureStore)
    private val localEngineManager = LiteRtLmEngineManager(application.applicationContext)
    private val localModelStore = LocalModelStoreManager(application.applicationContext)
    private val aiRepo: AiRepository = LumaAiRepository(secureStore, localEngineManager)
    private val cloudSyncRepo: CloudSyncRepository by lazy { CloudSyncRepository(application.applicationContext) }

    private val _cloudLiveStatus = MutableStateFlow<CloudLiveStatus>(CloudLiveStatus.LocalOnly)
    val cloudLiveStatus: StateFlow<CloudLiveStatus> = _cloudLiveStatus.asStateFlow()

    private val _isCloudSyncing = MutableStateFlow(false)
    val isCloudSyncing: StateFlow<Boolean> = _isCloudSyncing.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckUiState>(UpdateCheckUiState.Idle)
    val updateCheckState: StateFlow<UpdateCheckUiState> = _updateCheckState.asStateFlow()

    private var cloudObserveJob: Job? = null

    private val _selectedLedgerId = MutableStateFlow(1L)
    private val _selectedYearMonth = MutableStateFlow(
        Calendar.getInstance().let { it.get(Calendar.YEAR) to (it.get(Calendar.MONTH) + 1) }
    )

    private val _activeTab = MutableStateFlow(MainTab.LEDGER)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _quickEntryVisible = MutableStateFlow(false)
    val quickEntryVisible: StateFlow<Boolean> = _quickEntryVisible.asStateFlow()

    private val _quickEntryTab = MutableStateFlow(QuickEntryTab.MANUAL)
    val quickEntryTab: StateFlow<QuickEntryTab> = _quickEntryTab.asStateFlow()

    private val _editingTransaction = MutableStateFlow<TransactionEntity?>(null)
    val editingTransaction: StateFlow<TransactionEntity?> = _editingTransaction.asStateFlow()

    private val _incomingSharedText = MutableStateFlow<String?>(null)
    val incomingSharedText: StateFlow<String?> = _incomingSharedText.asStateFlow()

    private val _incomingSharedImageUri = MutableStateFlow<Uri?>(null)
    val incomingSharedImageUri: StateFlow<Uri?> = _incomingSharedImageUri.asStateFlow()

    private val _toast = MutableStateFlow<ToastBanner?>(null)
    val toast: StateFlow<ToastBanner?> = _toast.asStateFlow()

    private val _aiState = MutableStateFlow(AiUiState())
    val aiState: StateFlow<AiUiState> = _aiState.asStateFlow()

    val localModelState: StateFlow<LocalModelRuntimeState> = aiRepo.localModelState
    val modelStoreState: StateFlow<ModelStoreUiState> = localModelStore.state
    val modelStoreCatalog: List<OnDeviceModelCatalogItem> = localModelStore.catalog

    private var advisorJob: Job? = null

    private val coreDataFlow = combine(
        financeRepo.ledgers,
        financeRepo.accounts,
        financeRepo.transactions,
        financeRepo.budgets,
        financeRepo.recurringRules
    ) { ledgers, accounts, txs, budgets, rules ->
        CoreBundle(ledgers, accounts, txs, budgets, rules)
    }

    private val extraDataFlow = combine(
        financeRepo.savingsGoals,
        financeRepo.savingsChallenges,
        financeRepo.pendingAutoRecords,
        financeRepo.quickTemplates,
        financeRepo.preferences
    ) { goals, challenges, pending, templates, prefs ->
        ExtraBundle(goals, challenges, pending, templates, prefs)
    }

    val dashboard: StateFlow<FinanceDashboardState> = combine(
        coreDataFlow,
        extraDataFlow,
        _selectedLedgerId,
        _selectedYearMonth
    ) { core, extra, ledgerId, ym ->
        val resolvedLedger = core.ledgers.firstOrNull { it.id == ledgerId } ?: core.ledgers.firstOrNull()
        val resolvedLedgerId = resolvedLedger?.id ?: 1L
        val cycle = BillingCycleEngine.cycleFor(ym.first, ym.second, extra.prefs.paydayStartDay)
        val cycleTxs = if (resolvedLedger != null) {
            BillingCycleEngine.filterTransactionsInCycle(core.txs, resolvedLedger.id, cycle)
        } else emptyList()
        val yearTxs = if (resolvedLedger != null) {
            BillingCycleEngine.filterTransactionsInYear(core.txs, resolvedLedger.id, ym.first)
        } else emptyList()

        var expenseSum = 0.0
        var incomeSum = 0.0
        val catSpentAcc = HashMap<String, Double>(16)
        cycleTxs.forEach { tx ->
            if (tx.type == "EXPENSE") {
                val net = tx.netExpenseCny
                expenseSum += net
                catSpentAcc[tx.categoryId] = (catSpentAcc[tx.categoryId] ?: 0.0) + net
            } else if (tx.type == "INCOME") {
                incomeSum += tx.amountCny
            }
        }
        val monthlyExpense = MoneyMath.roundCents(expenseSum)
        val monthlyIncome = MoneyMath.roundCents(incomeSum)
        val catSpentMap = catSpentAcc.mapValues { MoneyMath.roundCents(it.value) }

        var pendingReimburse = 0.0
        val knownTagsSet = LinkedHashSet<String>(32)
        core.txs.forEach { tx ->
            if (tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA") {
                pendingReimburse += if (tx.splitAmount > 0.0) tx.splitAmount else tx.amountCny
            }
            if (tx.tagsCsv.isNotBlank()) {
                knownTagsSet.addAll(tx.parsedTags)
            }
        }
        extra.templates.forEach { tpl ->
            if (tpl.tagsCsv.isNotBlank()) knownTagsSet.addAll(normalizeTagsList(tpl.tagsCsv))
        }
        knownTagsSet.addAll(FinanceDashboardState.DEFAULT_KNOWN_TAGS)

        var assets = 0.0
        var liabilities = 0.0
        core.accounts.forEach { acc ->
            if (acc.isLiability) liabilities += acc.balance else assets += acc.balance
        }

        val dailyAllowance = resolvedLedger?.let {
            BudgetRolloverEngine.calculateDailyAllowance(
                allTransactions = core.txs,
                budgets = core.budgets,
                ledgerId = it.id,
                currentCycle = cycle,
                globalRolloverEnabled = extra.prefs.budgetRolloverEnabled
            )
        }
        val overallBudget = dailyAllowance?.effectiveBudget ?: resolvedLedger?.let { ledger ->
            core.budgets.firstOrNull {
                it.ledgerId == ledger.id && it.monthKey == cycle.cycleKey && it.categoryId == "ALL"
            }?.limitAmount
        }

        FinanceDashboardState(
            ledgers = core.ledgers,
            selectedLedgerId = resolvedLedgerId,
            selectedYear = ym.first,
            selectedMonth = ym.second,
            accounts = core.accounts,
            allTransactions = core.txs,
            budgets = core.budgets,
            recurringRules = core.rules,
            savingsGoals = extra.goals,
            savingsChallenges = extra.challenges,
            pendingAutoRecords = extra.pending,
            quickTemplates = extra.templates,
            prefs = extra.prefs,
            selectedLedger = resolvedLedger,
            activeCycle = cycle,
            cycleTransactions = cycleTxs,
            yearTransactions = yearTxs,
            monthlyExpense = monthlyExpense,
            monthlyIncome = monthlyIncome,
            monthlyBalance = MoneyMath.roundCents(monthlyIncome - monthlyExpense),
            pendingReimburseTotal = MoneyMath.roundCents(pendingReimburse),
            totalAssets = MoneyMath.roundCents(assets),
            totalLiabilities = MoneyMath.roundCents(liabilities),
            netWorth = MoneyMath.roundCents(assets - liabilities),
            dailyAllowance = dailyAllowance,
            overallMonthlyBudget = overallBudget,
            allKnownTags = knownTagsSet.toList(),
            categorySpentMap = catSpentMap
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = FinanceDashboardState()
        )

    init {
        viewModelScope.launch {
            runCatching {
                financeRepo.ensureSeedData()
                val executed = financeRepo.processDueRecurringRules()
                if (executed > 0) {
                    showToast("已自动执行 $executed 笔到期周期固定账单")
                }
                val prefs = secureStore.getPreferencesOnce()
                _selectedYearMonth.value = BillingCycleEngine.currentCycleAnchor(
                    System.currentTimeMillis(),
                    prefs.paydayStartDay
                )
                if (prefs.modelStorageTreeUri.isNotBlank()) {
                    localModelStore.applyPersistedStorageTreeUri(prefs.modelStorageTreeUri)
                }
                if (prefs.localModelPath.isNotBlank()) {
                    aiRepo.loadLocalModel(
                        path = prefs.localModelPath,
                        displayName = prefs.localModelName,
                        useGpu = prefs.localModelUseGpu,
                        expectVision = prefs.localModelSupportsVision
                    )
                }
            }.onFailure { err ->
                android.util.Log.e("LumaViewModel", "Startup initialization warning", err)
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun selectLedger(ledgerId: Long) {
        _selectedLedgerId.value = ledgerId
    }

    fun shiftMonth(delta: Int) {
        val (y, m) = _selectedYearMonth.value
        _selectedYearMonth.value = BillingCycleEngine.shiftAnchor(y, m, delta)
    }

    fun openQuickEntry(tab: QuickEntryTab = QuickEntryTab.MANUAL, editTx: TransactionEntity? = null) {
        _editingTransaction.value = editTx
        _quickEntryTab.value = tab
        _quickEntryVisible.value = true
    }

    fun closeQuickEntry() {
        _quickEntryVisible.value = false
        _editingTransaction.value = null
        _incomingSharedText.value = null
        _incomingSharedImageUri.value = null
        _aiState.update { it.copy(parseResult = null, parseError = null) }
    }

    fun handleIncomingShareText(text: String) {
        _activeTab.value = MainTab.LEDGER
        _incomingSharedText.value = text
        _quickEntryTab.value = if (text.length > 36 || text.contains("\n") || text.contains("，")) {
            QuickEntryTab.AI_BATCH
        } else {
            QuickEntryTab.AI_SINGLE
        }
        _quickEntryVisible.value = true
        parseNaturalLanguage(text)
    }

    fun handleIncomingShareImage(uri: Uri) {
        _activeTab.value = MainTab.LEDGER
        _incomingSharedImageUri.value = uri
        _quickEntryTab.value = QuickEntryTab.AI_SINGLE
        _quickEntryVisible.value = true
        parseReceiptUri(uri, "来自系统分享的付款截图")
    }

    fun handleGestureTriggered(trigger: GestureTrigger, clipboardText: String?) {
        val action = dashboard.value.prefs.gestureConfig.actionFor(trigger)
        if (action == GestureAction.NONE) return
        when (action) {
            GestureAction.NONE -> Unit
            GestureAction.QUICK_MANUAL -> {
                openQuickEntry(QuickEntryTab.MANUAL)
                showToast("${trigger.title} · 已唤起极速记账")
            }
            GestureAction.AI_SINGLE_CLIPBOARD -> {
                val trimmed = clipboardText?.trim().orEmpty()
                val maybeBill = trimmed.isNotBlank() && LocalNlpParser.parseSingleClause(trimmed) != null
                if (maybeBill) {
                    _incomingSharedText.value = trimmed
                    _quickEntryTab.value = QuickEntryTab.AI_SINGLE
                    _quickEntryVisible.value = true
                    showToast("${trigger.title} · 已捕获剪贴板账单并解析")
                    parseNaturalLanguage(trimmed)
                } else {
                    openQuickEntry(QuickEntryTab.AI_SINGLE)
                    showToast("${trigger.title} · 已打开一句话智能记账")
                }
            }
            GestureAction.AI_BATCH -> {
                openQuickEntry(QuickEntryTab.AI_BATCH)
                showToast("${trigger.title} · 已打开一段话批量整理")
            }
            GestureAction.RECEIPT_OCR -> {
                openQuickEntry(QuickEntryTab.AI_SINGLE)
                showToast("${trigger.title} · 请选择小票或截图识图")
            }
            GestureAction.TOGGLE_PRIVACY -> {
                togglePrivacyMask()
            }
            GestureAction.OPEN_AI_ADVISOR -> {
                selectTab(MainTab.AI_ADVISOR)
                showToast("${trigger.title} · 已直达私人财务顾问")
            }
        }
    }

    fun showToast(
        message: String,
        isWarning: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        _toast.value = ToastBanner(
            message = message,
            isWarning = isWarning,
            actionLabel = actionLabel,
            onAction = onAction
        )
    }

    fun clearToast() {
        _toast.value = null
    }

    // --- Transactions ---
    fun saveTransaction(tx: TransactionEntity, originalIfEditing: TransactionEntity? = null) {
        if (tx.type == "TRANSFER" && (tx.targetAccountId == null || tx.targetAccountId == tx.accountId)) {
            showToast("转出账户和转入账户不能相同", isWarning = true)
            return
        }
        viewModelScope.launch {
            if (originalIfEditing != null) {
                financeRepo.updateTransaction(originalIfEditing, tx)
                showToast("已更新账单并同步账户余额")
            } else {
                val (inserted, streakPair) = financeRepo.addTransaction(tx)
                val (streak, _) = streakPair
                checkBudgetAlertAfterExpense(inserted)
                showToast(
                    message = "已入账 · 连续打卡第 $streak 天",
                    actionLabel = "撤回",
                    onAction = { deleteTransaction(inserted, silent = true) }
                )
            }
            closeQuickEntry()
        }
    }

    fun saveParsedDraftsBatch(drafts: List<ParsedTransactionDraft>, entrySource: String) {
        val selected = drafts.filter { it.selected && it.amount > 0.0 }
        if (selected.isEmpty()) {
            showToast("请至少勾选一笔有效明细", isWarning = true)
            return
        }
        viewModelScope.launch {
            val state = dashboard.value
            val ledgerId = state.selectedLedger?.id ?: 1L
            val accounts = state.accounts
            val defaultAccountId = accounts.firstOrNull()?.id ?: 1L
            val txs = selected.map { draft ->
                val cur = FinanceCatalog.findCurrency(draft.currencyCode)
                val matchedAcc = accounts.firstOrNull { acc ->
                    draft.accountHint.isNotBlank() && acc.name.contains(draft.accountHint, ignoreCase = true)
                }?.id ?: defaultAccountId
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = matchedAcc,
                    type = draft.type,
                    amountCny = draft.amount * cur.defaultRateToCny,
                    originalAmount = draft.amount,
                    currencyCode = cur.code,
                    exchangeRate = cur.defaultRateToCny,
                    categoryId = draft.categoryId,
                    note = draft.note,
                    timestamp = System.currentTimeMillis(),
                    entrySource = entrySource,
                    reimburseStatus = draft.reimburseStatus,
                    splitAmount = draft.splitAmount * cur.defaultRateToCny
                )
            }
            val (streak, _) = financeRepo.addTransactionsBatch(txs)
            showToast("已批量入账 ${txs.size} 笔 · 连续打卡 ${streak} 天")
            closeQuickEntry()
        }
    }

    fun deleteTransaction(tx: TransactionEntity, silent: Boolean = false) {
        viewModelScope.launch {
            financeRepo.deleteTransaction(tx)
            showToast(if (silent) "已撤回该笔记录并回滚账户余额" else "已删除账单并回滚账户余额")
        }
    }

    fun recordRefundOffset(
        originalExpense: TransactionEntity,
        refundAmount: Double,
        receiveAccountId: Long,
        note: String = ""
    ) {
        if (refundAmount <= 0.0) {
            showToast("退款金额必须大于 0", isWarning = true)
            return
        }
        viewModelScope.launch {
            val created = financeRepo.recordRefundOffset(
                originalExpenseId = originalExpense.id,
                refundAmountCny = refundAmount,
                receiveAccountId = receiveAccountId,
                note = note
            )
            if (created != null) {
                showToast(
                    message = "已冲抵原支出 ¥${String.format(Locale.US, "%.2f", created.amountCny)}（不虚增收支）",
                    actionLabel = "撤回",
                    onAction = { deleteTransaction(created, silent = true) }
                )
            } else {
                showToast("可冲抵金额不足或账单类型不支持退款冲抵", isWarning = true)
            }
        }
    }

    // --- Quick Templates (2-Second One-Tap Recording) ---
    fun executeQuickTemplate(template: QuickTemplateEntity) {
        viewModelScope.launch {
            val state = dashboard.value
            val ledgerId = state.selectedLedger?.id ?: template.ledgerId
            val result = financeRepo.executeQuickTemplate(template, ledgerId)
            if (result != null) {
                val (createdTx, _) = result
                showToast(
                    message = "极速入账「${template.title}」¥${String.format(Locale.US, "%.2f", createdTx.amountCny)}",
                    actionLabel = "撤回",
                    onAction = { deleteTransaction(createdTx, silent = true) }
                )
            }
        }
    }

    fun saveQuickTemplate(
        title: String,
        type: String,
        amount: Double,
        currencyCode: String,
        categoryId: String,
        accountId: Long,
        tagsCsv: String,
        note: String
    ) {
        if (amount <= 0.0) return
        viewModelScope.launch {
            val state = dashboard.value
            financeRepo.addQuickTemplate(
                QuickTemplateEntity(
                    title = title.ifBlank { FinanceCatalog.findCategory(categoryId).name },
                    ledgerId = state.selectedLedger?.id ?: 1L,
                    accountId = accountId,
                    type = type,
                    amount = amount,
                    currencyCode = currencyCode,
                    categoryId = categoryId,
                    tagsCsv = normalizeTagsCsv(tagsCsv),
                    note = note
                )
            )
            showToast("已保存常用速记模板「${title.ifBlank { FinanceCatalog.findCategory(categoryId).name }}」")
        }
    }

    fun deleteQuickTemplate(template: QuickTemplateEntity) {
        viewModelScope.launch {
            financeRepo.deleteQuickTemplate(template)
            showToast("已删除速记模板「${template.title}」")
        }
    }

    // --- Heavy-User Batch Operations ---
    fun bulkUpdateCategory(txIds: Set<Long>, categoryId: String) {
        if (txIds.isEmpty()) return
        viewModelScope.launch {
            val updated = financeRepo.bulkUpdateCategory(txIds.toList(), categoryId)
            showToast("已批量修改 $updated 笔账单分类为「${FinanceCatalog.findCategory(categoryId).name}」")
        }
    }

    fun bulkMoveAccount(txIds: Set<Long>, accountId: Long) {
        if (txIds.isEmpty()) return
        viewModelScope.launch {
            val accName = dashboard.value.accounts.firstOrNull { it.id == accountId }?.name ?: "目标账户"
            val updated = financeRepo.bulkMoveAccount(txIds.toList(), accountId)
            showToast("已批量迁移 $updated 笔账单至「$accName」并重算余额")
        }
    }

    fun bulkAddTags(txIds: Set<Long>, tags: List<String>) {
        if (txIds.isEmpty() || tags.isEmpty()) return
        viewModelScope.launch {
            val updated = financeRepo.bulkAddTags(txIds.toList(), tags)
            showToast("已为 $updated 笔账单添加标签 ${tags.joinToString(" ") { "#$it" }}")
        }
    }

    fun bulkDeleteTransactions(txIds: Set<Long>) {
        if (txIds.isEmpty()) return
        viewModelScope.launch {
            val deleted = financeRepo.bulkDeleteTransactions(txIds.toList())
            showToast("已批量删除 $deleted 笔账单并回滚账户余额")
        }
    }

    fun settleReimbursement(tx: TransactionEntity, receiveAccountId: Long) {
        viewModelScope.launch {
            val settled = financeRepo.settleReimbursement(tx, receiveAccountId)
            if (settled) {
                showToast("已一键核销回款并更新账户余额")
            } else {
                showToast("该笔账单已完成核销，无需重复操作", isWarning = true)
            }
        }
    }

    private fun checkBudgetAlertAfterExpense(tx: TransactionEntity) {
        if (tx.type != "EXPENSE") return
        val state = dashboard.value
        val catBudget = state.budgets.firstOrNull {
            it.ledgerId == tx.ledgerId && it.monthKey == state.monthKey && it.categoryId == tx.categoryId
        }
        if (catBudget != null && catBudget.limitAmount > 0) {
            val spent = state.spentForCategoryInMonth(tx.categoryId) + tx.amountCny
            val ratio = spent / catBudget.limitAmount
            if (ratio >= 0.95) {
                val catName = FinanceCatalog.findCategory(tx.categoryId).name
                showToast("红灯预警：「$catName」本月预算已达 ${(ratio * 100).toInt()}%", isWarning = true)
            }
        }
    }

    // --- Pending Auto Records & Simulation ---
    fun simulatePaymentNotification(sourceApp: String, merchant: String, amount: Double, type: String = "EXPENSE") {
        viewModelScope.launch {
            val fakeText = if (type == "INCOME") {
                "$sourceApp：收到来自$merchant 的收款${String.format(Locale.US, "%.2f", amount)}元"
            } else {
                "$sourceApp：您已向$merchant 支付${String.format(Locale.US, "%.2f", amount)}元"
            }
            val parsed = LocalNlpParser.parsePaymentNotification("", sourceApp, fakeText)
            val entity = PendingAutoRecordEntity(
                sourceApp = parsed?.sourceApp ?: sourceApp,
                accountHint = parsed?.accountHint ?: sourceApp,
                merchant = parsed?.merchant ?: merchant,
                amount = parsed?.amount ?: amount,
                type = parsed?.type ?: type,
                categoryId = parsed?.categoryId ?: FinanceCatalog.guessCategory(merchant, type).id,
                rawText = fakeText
            )
            if (dashboard.value.prefs.autoBookImmediately) {
                val txId = financeRepo.bookAutoRecordDirectly(entity, ledgerIdOverride = dashboard.value.selectedLedger?.id)
                NotificationHelper.showAutoBookedWithUndoNotification(getApplication(), entity, txId)
                showToast(
                    message = "已自动记账：$sourceApp ¥${String.format(Locale.US, "%.2f", amount)}",
                    actionLabel = "误记撤回",
                    onAction = { undoAutoBookedTransaction(txId) }
                )
            } else {
                val id = financeRepo.enqueuePendingAutoRecord(entity)
                NotificationHelper.showConfirmationNotification(getApplication(), entity.copy(id = id))
                showToast("已触发自动记账监测：$sourceApp ¥${String.format(Locale.US, "%.2f", amount)}")
            }
        }
    }

    fun confirmPendingAutoRecord(recordId: Long) {
        viewModelScope.launch {
            val res = financeRepo.confirmPendingAutoRecordReturningTx(recordId, ledgerIdOverride = dashboard.value.selectedLedger?.id)
            if (res != null) {
                val txId = res.first.first
                showToast(
                    message = "自动账单已一键入账并同步账户余额",
                    actionLabel = "误记撤回",
                    onAction = { undoAutoBookedTransaction(txId) }
                )
            }
        }
    }

    fun undoAutoBookedTransaction(txId: Long) {
        viewModelScope.launch {
            val ok = financeRepo.undoAutoBookedTransaction(txId)
            if (ok) {
                showToast("已撤回该笔自动记账并恢复账户余额")
            }
        }
    }

    fun dismissPendingAutoRecord(recordId: Long) {
        viewModelScope.launch {
            financeRepo.dismissPendingAutoRecord(recordId)
            showToast("已忽略该条待确认通知")
        }
    }

    // --- Ledgers, Accounts, Budgets, Recurring, Savings ---
    fun createLedger(name: String, accentHex: Long, iconKey: String, defaultCurrency: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            financeRepo.createLedger(name, accentHex, iconKey, defaultCurrency)
            showToast("已创建新账本「$name」")
        }
    }

    fun deleteLedger(ledger: LedgerEntity) {
        viewModelScope.launch {
            financeRepo.deleteLedger(ledger)
            showToast("已删除账本「${ledger.name}」")
        }
    }

    fun createAccount(name: String, type: String, balance: Double, accentHex: Long, iconKey: String, isLiability: Boolean) {
        if (name.isBlank()) return
        viewModelScope.launch {
            financeRepo.createAccount(name, type, balance, accentHex, iconKey, isLiability)
            showToast("已添加账户「$name」")
        }
    }

    fun updateAccountBalance(account: AccountEntity, newBalance: Double) {
        viewModelScope.launch {
            financeRepo.updateAccountBalance(account, newBalance)
            showToast("已校准「${account.name}」余额")
        }
    }

    fun deleteAccount(account: AccountEntity) {
        viewModelScope.launch {
            val deleted = financeRepo.deleteAccount(account)
            if (deleted) {
                showToast("已移除账户「${account.name}」并迁移关联账单")
            } else {
                showToast("至少需要保留一个资金账户", isWarning = true)
            }
        }
    }

    fun saveBudget(categoryId: String, limitAmount: Double, rolloverEnabled: Boolean = false) {
        if (limitAmount <= 0.0) return
        viewModelScope.launch {
            val state = dashboard.value
            financeRepo.upsertBudget(
                ledgerId = state.selectedLedger?.id ?: 1L,
                monthKey = state.monthKey,
                categoryId = categoryId,
                limitAmount = limitAmount,
                rolloverEnabled = rolloverEnabled
            )
            showToast("周期预算已保存")
        }
    }

    fun deleteBudget(budget: BudgetEntity) {
        viewModelScope.launch {
            financeRepo.deleteBudget(budget)
            showToast("已删除该分类预算")
        }
    }

    fun addRecurringRule(
        title: String,
        type: String,
        amount: Double,
        categoryId: String,
        accountId: Long,
        dayOfMonth: Int,
        autoLog: Boolean
    ) {
        if (title.isBlank() || amount <= 0.0) return
        viewModelScope.launch {
            financeRepo.addRecurringRule(
                RecurringRuleEntity(
                    title = title.trim(),
                    ledgerId = dashboard.value.selectedLedger?.id ?: 1L,
                    accountId = accountId,
                    type = type,
                    amount = amount,
                    categoryId = categoryId,
                    dayOfMonth = dayOfMonth.coerceIn(1, 28),
                    autoLog = autoLog
                )
            )
            showToast("已添加周期账单「$title」")
        }
    }

    fun triggerRecurringRuleNow(rule: RecurringRuleEntity) {
        viewModelScope.launch {
            financeRepo.addTransaction(
                TransactionEntity(
                    ledgerId = rule.ledgerId,
                    accountId = rule.accountId,
                    type = rule.type,
                    amountCny = rule.amount,
                    originalAmount = rule.amount,
                    categoryId = rule.categoryId,
                    note = "[周期入账] ${rule.title}",
                    entrySource = "RECURRING"
                )
            )
            val currentMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
            financeRepo.updateRecurringRule(rule.copy(lastTriggeredMonth = currentMonth))
            showToast("已立即入账「${rule.title}」")
        }
    }

    fun deleteRecurringRule(rule: RecurringRuleEntity) {
        viewModelScope.launch {
            financeRepo.deleteRecurringRule(rule)
            showToast("已删除周期计划")
        }
    }

    fun addSavingsGoal(title: String, target: Double, accentHex: Long, note: String) {
        if (title.isBlank() || target <= 0.0) return
        viewModelScope.launch {
            financeRepo.addSavingsGoal(title, target, accentHex, note)
            showToast("已创建心愿储蓄罐「$title」")
        }
    }

    fun depositToGoal(goal: SavingsGoalEntity, amount: Double) {
        if (amount <= 0.0) return
        viewModelScope.launch {
            val reached = financeRepo.depositToGoal(goal, amount)
            if (reached) showToast("恭喜达成心愿「${goal.title}」！")
            else showToast("已向「${goal.title}」注入 ¥${String.format(Locale.US, "%.2f", amount)}")
        }
    }

    fun deleteSavingsGoal(goal: SavingsGoalEntity) {
        viewModelScope.launch {
            financeRepo.deleteSavingsGoal(goal)
            showToast("已删除心愿储蓄罐")
        }
    }

    fun toggleChallengeStep(challenge: SavingsChallengeEntity, stepIndex: Int) {
        viewModelScope.launch {
            financeRepo.toggleChallengeStep(challenge, stepIndex)
        }
    }

    // --- Preferences & Security ---
    fun setDarkMode(enabled: Boolean) = viewModelScope.launch { secureStore.setDarkMode(enabled) }
    fun togglePrivacyMask() = viewModelScope.launch {
        val next = !dashboard.value.prefs.privacyMask
        secureStore.setPrivacyMask(next)
        showToast(if (next) "已开启隐私金额掩码" else "已恢复金额显示")
    }
    fun setBiometricLock(enabled: Boolean) = viewModelScope.launch {
        secureStore.setBiometricLock(enabled)
        showToast(if (enabled) "已开启指纹/面容应用安全锁" else "已关闭应用安全锁")
    }
    fun setBackTapEnabled(enabled: Boolean) = viewModelScope.launch {
        secureStore.setBackTapEnabled(enabled)
        showToast(if (enabled) "已开启手机背部轻敲传感器识别" else "已关闭背部轻敲触发")
    }
    fun setScreenGesturesEnabled(enabled: Boolean) = viewModelScope.launch {
        secureStore.setScreenGesturesEnabled(enabled)
        showToast(if (enabled) "已开启屏幕双指与自定义画板手势" else "已关闭屏幕自定义手势")
    }
    fun setBackTapSensitivity(sensitivity: BackTapSensitivity) = viewModelScope.launch {
        secureStore.setBackTapSensitivity(sensitivity)
        showToast("背部敲击灵敏度已调整为「${sensitivity.label}」")
    }
    fun setGestureBinding(trigger: GestureTrigger, action: GestureAction) = viewModelScope.launch {
        secureStore.setGestureBinding(trigger, action)
        showToast("「${trigger.title}」已绑定至「${action.label}」")
    }
    fun setAutoListenSources(
        wechat: Boolean,
        alipay: Boolean,
        bank: Boolean,
        allApps: Boolean = dashboard.value.prefs.autoListenAllApps,
        autoBookImmediately: Boolean = dashboard.value.prefs.autoBookImmediately
    ) = viewModelScope.launch {
        secureStore.setAutoListenSources(wechat, alipay, bank, allApps, autoBookImmediately)
    }
    fun setPaydayStartDay(day: Int) = viewModelScope.launch {
        val safeDay = day.coerceIn(1, 28)
        secureStore.setPaydayStartDay(safeDay)
        _selectedYearMonth.value = BillingCycleEngine.currentCycleAnchor(System.currentTimeMillis(), safeDay)
        showToast(if (safeDay == 1) "已恢复自然月周期（每月 1 日起算）" else "已将发薪日周期设为每月 ${safeDay} 日起算")
    }
    fun setBudgetRolloverEnabled(enabled: Boolean) = viewModelScope.launch {
        secureStore.setBudgetRolloverEnabled(enabled)
        showToast(if (enabled) "已开启跨周期预算结转（上周期余缺自动结入）" else "已关闭预算结转")
    }

    // --- GitHub Releases Live Update Checker & One-Tap Download ---
    fun checkForAppUpdate(repoSlugOverride: String? = null) {
        viewModelScope.launch {
            _updateCheckState.value = UpdateCheckUiState.Checking
            val slug = (repoSlugOverride ?: dashboard.value.prefs.updateRepoSlug).trim()
            val result = AppUpdateChecker.checkLatestRelease(
                repoSlug = slug,
                currentVersion = BuildConfig.VERSION_NAME
            )
            _updateCheckState.value = when (result) {
                is UpdateCheckResult.UpdateAvailable -> UpdateCheckUiState.UpdateAvailable(result.release)
                is UpdateCheckResult.UpToDate -> UpdateCheckUiState.UpToDate(result.currentVersion, result.latestTag)
                is UpdateCheckResult.NoReleasePublished -> UpdateCheckUiState.NoReleasePublished(result.repoSlug)
                is UpdateCheckResult.Error -> UpdateCheckUiState.Error(result.message)
            }
        }
    }

    fun saveUpdateRepoAndCheck(repoSlug: String) {
        val clean = repoSlug.trim()
        if (!AppUpdateChecker.isValidRepoSlug(clean)) {
            showToast("仓库格式无效，请输入 owner/repo", isWarning = true)
            return
        }
        viewModelScope.launch {
            secureStore.setUpdateRepoSlug(clean)
            checkForAppUpdate(clean)
        }
    }

    fun downloadLatestUpdate(release: ReleaseInfo) {
        val msg = AppUpdateChecker.startDownloadOrOpenRelease(getApplication(), release)
        showToast(msg)
    }

    // --- Optional Firebase Cloud Sync (Strictly Gated Behind Authenticated UID) ---
    fun bindAuthenticatedCloudObserver(uid: String?) {
        cloudObserveJob?.cancel()
        cloudObserveJob = null
        if (uid.isNullOrBlank()) {
            _cloudLiveStatus.value = CloudLiveStatus.LocalOnly
            return
        }
        cloudObserveJob = viewModelScope.launch {
            cloudSyncRepo.observeRemoteTransactionCount(uid).collect { status ->
                _cloudLiveStatus.value = status
            }
        }
    }

    fun pushLocalDataToCloud() {
        if (_isCloudSyncing.value) return
        viewModelScope.launch {
            _isCloudSyncing.value = true
            val state = dashboard.value
            val result = cloudSyncRepo.pushSnapshotToCloud(
                ledgers = state.ledgers,
                accounts = state.accounts,
                transactions = state.allTransactions,
                goals = state.savingsGoals,
                budgets = state.budgets,
                quickTemplates = state.quickTemplates
            )
            _isCloudSyncing.value = false
            result.onSuccess { summary ->
                showToast("云端备份完成 · ${summary.transactionsSynced} 笔账单与 ${summary.templatesSynced} 个模板已同步")
            }.onFailure { err ->
                showToast("云端同步失败：${err.localizedMessage ?: "请先登录 Google 账号"}", isWarning = true)
            }
        }
    }

    fun pullCloudDataToLocal() {
        if (_isCloudSyncing.value) return
        viewModelScope.launch {
            _isCloudSyncing.value = true
            val result = cloudSyncRepo.pullSnapshotFromCloud()
            result.onSuccess { bundle ->
                val merged = financeRepo.mergeCloudSnapshot(bundle)
                _isCloudSyncing.value = false
                showToast("云端恢复完成 · 新增合并 $merged 笔历史账单")
            }.onFailure { err ->
                _isCloudSyncing.value = false
                showToast("云端拉取失败：${err.localizedMessage ?: "请先登录 Google 账号"}", isWarning = true)
            }
        }
    }

    // --- AI Engine & API Profile Manager ---
    fun setScenarioRouting(scenario: AiScenario, profileId: String) = viewModelScope.launch {
        secureStore.setScenarioRouting(scenario, profileId)
        val profileName = dashboard.value.prefs.apiProfiles.firstOrNull { it.id == profileId }?.name ?: "已更新"
        showToast("已将「${scenario.displayName}」路由至 $profileName")
    }

    fun saveCustomApiProfile(
        id: String?,
        name: String,
        baseUrl: String,
        modelName: String,
        rawApiKey: String,
        enableThinking: Boolean,
        supportsVision: Boolean,
        applyToAllScenarios: Boolean = false
    ) {
        if (name.isBlank() || baseUrl.isBlank() || modelName.isBlank()) {
            showToast("请完整填写方案名称、Base URL 和模型 ID", isWarning = true)
            return
        }
        viewModelScope.launch {
            val finalId = id ?: "custom_${UUID.randomUUID().toString().take(8)}"
            val profile = ApiProfile(
                id = finalId,
                name = name.trim(),
                engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
                baseUrl = baseUrl.trim(),
                modelName = modelName.trim(),
                enableThinking = enableThinking,
                supportsVision = supportsVision,
                isBuiltIn = false
            )
            secureStore.saveCustomProfile(profile, rawApiKey.takeIf { it.isNotBlank() })
            if (applyToAllScenarios) {
                secureStore.setAllScenariosRouting(finalId, includeVision = supportsVision)
                showToast("已保存「${profile.name}」并设为默认 AI 引擎")
            } else {
                showToast("已保存云端 API 方案「${profile.name}」（密钥已本地加密）")
            }
        }
    }

    fun deleteCustomApiProfile(profileId: String) = viewModelScope.launch {
        secureStore.deleteCustomProfile(profileId)
        showToast("已删除该 API 方案")
    }

    fun testApiProfile(profile: ApiProfile) {
        viewModelScope.launch {
            _aiState.update { it.copy(testingProfileId = profile.id) }
            val result = aiRepo.testApiProfile(profile)
            _aiState.update { it.copy(testingProfileId = null) }
            result.onSuccess { ms ->
                showToast("连通成功：${profile.name}（延迟 ${ms}ms）")
            }.onFailure { err ->
                showToast(err.message ?: "连通测试失败", isWarning = true)
            }
        }
    }

    fun importLocalModelFromUri(uri: Uri, useGpu: Boolean) {
        viewModelScope.launch {
            try {
                showToast("正在复制端侧模型至外部模型目录，请稍候…")
                val (destPath, displayName) = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val cr = app.contentResolver
                    var name = "local_model.litertlm"
                    cr.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) {
                            name = cursor.getString(idx) ?: name
                        }
                    }
                    val modelsDir = (app.getExternalFilesDir("LumaModels") ?: File(app.filesDir, "LumaModels")).apply { mkdirs() }
                    val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val target = File(modelsDir, safeName)
                    cr.openInputStream(uri)?.use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("无法读取所选模型文件")
                    target.absolutePath to name
                }
                val vision = LiteRtLmEngineManager.inferVisionCapable(displayName, destPath)
                secureStore.setLocalModel(destPath, displayName, useGpu, vision)
                aiRepo.loadLocalModel(destPath, displayName, useGpu, vision)
                localModelStore.refreshStorageSnapshot()
                showToast("已导入端侧模型「$displayName」，正在加载引擎")
            } catch (e: Exception) {
                showToast("模型导入失败：${e.localizedMessage}", isWarning = true)
            }
        }
    }

    fun toggleLocalModelGpu(useGpu: Boolean) {
        viewModelScope.launch {
            val prefs = dashboard.value.prefs
            secureStore.setLocalModel(prefs.localModelPath, prefs.localModelName, useGpu, prefs.localModelSupportsVision)
            if (prefs.localModelPath.isNotBlank()) {
                aiRepo.loadLocalModel(prefs.localModelPath, prefs.localModelName, useGpu, prefs.localModelSupportsVision)
            }
        }
    }

    fun setProfileAsDefaultForAll(profile: ApiProfile) = viewModelScope.launch {
        secureStore.setAllScenariosRouting(profile.id, includeVision = profile.supportsVision)
        showToast("已将「${profile.name}」设为默认 AI 引擎")
    }

    fun selectModelMirrorSource(source: ModelMirrorSource) {
        localModelStore.selectMirrorSource(source)
    }

    fun selectCustomModelFolder(treeUri: Uri) {
        viewModelScope.launch {
            val ok = localModelStore.selectCustomStorageTree(treeUri)
            if (ok) {
                secureStore.setModelStorageTreeUri(treeUri.toString())
                showToast("已切换外部模型保存目录，后续下载将直接存入该文件夹")
            } else {
                showToast("目录授权失败，请重新选择一个外部文件夹", isWarning = true)
            }
        }
    }

    fun resetModelFolderToDefault() {
        viewModelScope.launch {
            localModelStore.resetToDefaultExternalStorage()
            secureStore.setModelStorageTreeUri("")
            showToast("已恢复默认外部存储目录（Android/data/.../LumaModels）")
        }
    }

    fun cleanupModelCache() {
        viewModelScope.launch {
            val activePath = dashboard.value.prefs.localModelPath
            val freedBytes = localModelStore.cleanupRedundantCache(activePath)
            val freedMb = freedBytes / (1024.0 * 1024.0)
            if (freedBytes > 0L) {
                showToast(String.format(Locale.US, "已清理冗余缓存与临时文件，释放 %.1f MB 空间", freedMb))
            } else {
                showToast("当前存储很干净，暂无多余临时文件")
            }
        }
    }

    fun downloadStoreModel(item: OnDeviceModelCatalogItem) {
        val hasPartial = localModelStore.state.value.partialDownloads.containsKey(item.id)
        showToast(
            if (hasPartial) "正在断点续传 ${item.name}…"
            else "开始下载 ${item.name}（${localModelStore.state.value.selectedSource.label}）"
        )
        localModelStore.startDownload(item) { loadPath, catalogItem ->
            viewModelScope.launch {
                val useGpu = dashboard.value.prefs.localModelUseGpu
                secureStore.setLocalModel(loadPath, catalogItem.name, useGpu, catalogItem.supportsVision)
                aiRepo.loadLocalModel(loadPath, catalogItem.name, useGpu, catalogItem.supportsVision)
                showToast("「${catalogItem.name}」校验完成，正在加载端侧引擎")
            }
        }
    }

    fun pauseStoreModelDownload(modelId: String) {
        localModelStore.pauseDownload(modelId)
        showToast("已暂停下载并保留断点，随时可继续续传")
    }

    fun cancelStoreModelDownload(modelId: String) {
        localModelStore.cancelDownload(modelId)
        showToast("已取消模型下载并清理临时文件")
    }

    fun activateDownloadedStoreModel(item: OnDeviceModelCatalogItem) {
        val record = localModelStore.state.value.downloadedRecords[item.id]
        if (record == null) {
            showToast("未找到已下载的模型文件，请重新下载", isWarning = true)
            return
        }
        viewModelScope.launch {
            showToast("正在准备并加载端侧模型「${item.name}」…")
            val loadPath = localModelStore.resolveLoadableFilePath(record)
            if (loadPath.isNullOrBlank()) {
                showToast("读取外部目录中的模型文件失败，请重新授权目录或重新下载", isWarning = true)
                return@launch
            }
            val useGpu = dashboard.value.prefs.localModelUseGpu
            secureStore.setLocalModel(loadPath, item.name, useGpu, item.supportsVision)
            aiRepo.loadLocalModel(loadPath, item.name, useGpu, item.supportsVision)
            localModelStore.refreshStorageSnapshot()
        }
    }

    fun deleteDownloadedStoreModel(item: OnDeviceModelCatalogItem) {
        val currentLoaded = dashboard.value.prefs.localModelPath
        val record = localModelStore.state.value.downloadedRecords[item.id]
        localModelStore.deleteDownloadedModel(item.id)
        if (record != null && (currentLoaded == record.localFilePath || currentLoaded.endsWith("/${record.fileName}"))) {
            clearLocalModel()
        } else {
            showToast("已彻底删除「${item.name}」并释放存储空间")
        }
    }

    fun clearLocalModel() {
        viewModelScope.launch {
            aiRepo.unloadLocalModel()
            secureStore.setLocalModel("", "", false, false)
            showToast("已卸载本地大模型，切换为轻量离线规则引擎")
        }
    }

    // --- AI Advisor & Parsing ---
    fun sendAdvisorPrompt(prompt: String) {
        val clean = prompt.trim()
        if (clean.isBlank() || _aiState.value.isAdvisorStreaming) return
        advisorJob?.cancel()

        val userMsg = AiChatMessage(id = UUID.randomUUID().toString(), isUser = true, text = clean)
        val replyId = UUID.randomUUID().toString()
        val placeholderReply = AiChatMessage(id = replyId, isUser = false, text = "")

        _aiState.update {
            it.copy(
                messages = it.messages + userMsg + placeholderReply,
                isAdvisorStreaming = true,
                advisorError = null
            )
        }

        val state = dashboard.value
        val summary = buildLedgerSummaryContext(state)

        advisorJob = viewModelScope.launch {
            val sb = StringBuilder()
            try {
                aiRepo.streamFinancialAdvice(clean, summary, state.prefs).collect { event ->
                    when (event) {
                        is AdvisorStreamEvent.Chunk -> {
                            sb.append(event.delta)
                            _aiState.update { ui ->
                                ui.copy(
                                    messages = ui.messages.map { msg ->
                                        if (msg.id == replyId) msg.copy(
                                            text = sb.toString(),
                                            engineLabel = event.engineLabel,
                                            isPlaceholderSample = event.isPlaceholderSample
                                        ) else msg
                                    }
                                )
                            }
                        }
                        is AdvisorStreamEvent.Done -> {
                            _aiState.update { ui ->
                                ui.copy(
                                    isAdvisorStreaming = false,
                                    messages = ui.messages.map { msg ->
                                        if (msg.id == replyId) msg.copy(
                                            engineLabel = event.engineLabel,
                                            isPlaceholderSample = event.isPlaceholderSample
                                        ) else msg
                                    }
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiState.update { ui ->
                    ui.copy(
                        isAdvisorStreaming = false,
                        advisorError = e.localizedMessage ?: "AI 财务分析请求失败，请检查 API 方案设置",
                        messages = ui.messages.filterNot { it.id == replyId && it.text.isBlank() }
                    )
                }
            }
        }
    }

    fun clearAdvisorChat() {
        advisorJob?.cancel()
        _aiState.update { it.copy(messages = emptyList(), isAdvisorStreaming = false, advisorError = null) }
    }

    fun parseNaturalLanguage(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _aiState.update { it.copy(isParsing = true, parseError = null) }
            try {
                val res = aiRepo.parseNaturalLanguageBatch(text, dashboard.value.prefs)
                if (res.drafts.isEmpty()) {
                    _aiState.update {
                        it.copy(isParsing = false, parseResult = res, parseError = "未识别到明确金额，试试写明数字如「午饭38元，地铁4块」")
                    }
                } else {
                    _aiState.update { it.copy(isParsing = false, parseResult = res, parseError = null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiState.update {
                    it.copy(isParsing = false, parseError = e.localizedMessage ?: "解析失败，请检查所选 AI 方案配置")
                }
            }
        }
    }

    fun parseReceiptUri(uri: Uri, captionHint: String = "") {
        viewModelScope.launch {
            _aiState.update { it.copy(isParsing = true, parseError = null) }
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
                val res = aiRepo.parseReceiptImage(bitmap, captionHint, dashboard.value.prefs)
                _aiState.update { it.copy(isParsing = false, parseResult = res, parseError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiState.update {
                    it.copy(isParsing = false, parseError = e.localizedMessage ?: "小票识别失败")
                }
            }
        }
    }

    fun updateParsedDraft(updated: ParsedTransactionDraft) {
        _aiState.update { ui ->
            val current = ui.parseResult ?: return@update ui
            ui.copy(
                parseResult = current.copy(
                    drafts = current.drafts.map { if (it.id == updated.id) updated else it }
                )
            )
        }
    }

    // --- CSV & JSON Backup via zero-permission SAF ---
    fun exportCsvToUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = financeRepo.buildCsvExport()
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                showToast("已成功导出 Excel 兼容 CSV 账单文件")
            } catch (e: Exception) {
                showToast("CSV 导出失败：${e.localizedMessage}", isWarning = true)
            }
        }
    }

    fun exportJsonBackupToUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val json = financeRepo.buildJsonBackup()
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                showToast("已导出全量 JSON 本地备份")
            } catch (e: Exception) {
                showToast("备份导出失败：${e.localizedMessage}", isWarning = true)
            }
        }
    }

    fun restoreJsonBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("无法读取备份文件")
                }
                val count = financeRepo.restoreFromJsonBackup(json)
                showToast("已成功恢复 $count 笔历史账单")
            } catch (e: Exception) {
                showToast("备份恢复失败：${e.localizedMessage}", isWarning = true)
            }
        }
    }

    private fun decodeBitmapFromUri(uri: Uri): Bitmap {
        val cr = getApplication<Application>().contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(cr, uri)
        }
    }

    private fun buildLedgerSummaryContext(state: FinanceDashboardState): String {
        val ledgerName = state.selectedLedger?.name ?: "日常账本"
        val topCats = state.cycleTransactions
            .filter { it.type == "EXPENSE" }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.netExpenseCny } }
            .entries.sortedByDescending { it.value }
            .take(5)
            .joinToString("；") { (catId, sum) ->
                "${FinanceCatalog.findCategory(catId).name} ¥${String.format(Locale.US, "%.2f", sum)}"
            }.ifBlank { "暂无支出记录" }
        val goalsText = state.savingsGoals.take(3).joinToString("；") { g ->
            "${g.title}(${String.format(Locale.US, "%.0f", g.currentAmount)}/${String.format(Locale.US, "%.0f", g.targetAmount)})"
        }.ifBlank { "暂无心愿罐" }
        val dailyTip = state.dailyAllowance?.let { d ->
            "- 剩余预算日均可用：¥${String.format(Locale.US, "%.2f", d.dailyAllowance)}/天（剩 ${d.remainingDays} 天）"
        }.orEmpty()

        return """
            - 当前账本：$ledgerName（${state.activeCycle.displayTitle}）
            - 本周期净支出：¥${String.format(Locale.US, "%.2f", state.monthlyExpense)}，收入：¥${String.format(Locale.US, "%.2f", state.monthlyIncome)}，结余：¥${String.format(Locale.US, "%.2f", state.monthlyBalance)}
            $dailyTip
            - 账户净资产：¥${String.format(Locale.US, "%.2f", state.netWorth)}（总资产 ¥${String.format(Locale.US, "%.2f", state.totalAssets)}，负债 ¥${String.format(Locale.US, "%.2f", state.totalLiabilities)}）
            - 待报销/AA待收：¥${String.format(Locale.US, "%.2f", state.pendingReimburseTotal)}
            - Top 支出分类：$topCats
            - 心愿储蓄罐：$goalsText
        """.trimIndent()
    }

    override fun onCleared() {
        super.onCleared()
        localModelStore.shutdown()
        localEngineManager.shutdown()
    }

    private data class CoreBundle(
        val ledgers: List<LedgerEntity>,
        val accounts: List<AccountEntity>,
        val txs: List<TransactionEntity>,
        val budgets: List<BudgetEntity>,
        val rules: List<RecurringRuleEntity>
    )

    private data class ExtraBundle(
        val goals: List<SavingsGoalEntity>,
        val challenges: List<SavingsChallengeEntity>,
        val pending: List<PendingAutoRecordEntity>,
        val templates: List<QuickTemplateEntity>,
        val prefs: UserPreferencesState
    )
}
