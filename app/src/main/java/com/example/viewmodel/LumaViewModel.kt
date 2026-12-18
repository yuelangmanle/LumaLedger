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
import com.example.ai.AdvisorChatSession
import com.example.ai.AdvisorContextScope
import com.example.ai.AdvisorStreamEvent
import com.example.ai.AiChatMessage
import com.example.ai.AiConcurrencyStats
import com.example.ai.AiParseResult
import com.example.ai.AiRepository
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.CustomLocalRule
import com.example.ai.DraftMatchOrigin
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LiteRtLmEngineManager
import com.example.ai.LocalModelRuntimeState
import com.example.ai.LocalModelStoreManager
import com.example.ai.LocalNlpParser
import com.example.ai.LocalRuleEngine
import com.example.ai.LumaAiRepository
import com.example.ai.ModelMirrorSource
import com.example.ai.ModelStoreUiState
import com.example.ai.OnDeviceModelCatalogItem
import com.example.ai.ParsedTransactionDraft
import com.example.ai.RuleTraceReport
import com.example.auto.CornerHotzoneMode
import com.example.auto.EdgeSide
import com.example.auto.GestureAction
import com.example.auto.GestureCaptureResultMode
import com.example.auto.GestureTrigger
import com.example.auto.NotificationHelper
import com.example.auto.PaymentAccessibilityService
import com.example.auto.VolumeKeyTriggerMode
import com.example.widget.LumaSummaryWidgetProvider
import com.example.firebase.CloudLiveStatus
import com.example.firebase.CloudSyncRepository
import com.example.BuildConfig
import com.example.data.AccountEntity
import com.example.data.AppDatabase
import com.example.data.BudgetEntity
import com.example.data.CustomCategorySpec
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
import com.example.sync.ApiSyncCoordinator
import com.example.sync.ApiSyncUiState
import com.example.sync.DualPhoneSyncCoordinator
import com.example.sync.DualPhoneSyncUiState
import com.example.sync.SyncPairingTicket
import com.example.media.MediaKind
import com.example.media.MediaVaultManager
import com.example.media.TransactionMediaAttachment
import com.example.media.TransactionMediaCodec
import com.example.media.VoiceMemoRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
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
data class PrecomputedDayGroup(
    val dayLabel: String,
    val netExpense: Double,
    val totalIncome: Double,
    val transactions: List<TransactionEntity>
)

@Immutable
data class FinanceDashboardState(
    val ledgers: List<LedgerEntity> = emptyList(),
    val selectedLedgerId: Long = 1L,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val accounts: List<AccountEntity> = emptyList(),
    val accountsById: Map<Long, AccountEntity> = emptyMap(),
    val allTransactions: List<TransactionEntity> = emptyList(),
    val budgets: List<BudgetEntity> = emptyList(),
    val recurringRules: List<RecurringRuleEntity> = emptyList(),
    val savingsGoals: List<SavingsGoalEntity> = emptyList(),
    val savingsChallenges: List<SavingsChallengeEntity> = emptyList(),
    val pendingAutoRecords: List<PendingAutoRecordEntity> = emptyList(),
    val quickTemplates: List<QuickTemplateEntity> = emptyList(),
    val prefs: UserPreferencesState = UserPreferencesState(),
    // Precomputed off-main-thread aggregates for O(1) Compose reads & 120Hz scrolling
    val selectedLedger: LedgerEntity? = null,
    val activeCycle: BillingCycleRange = BillingCycleEngine.cycleFor(
        Calendar.getInstance().get(Calendar.YEAR),
        Calendar.getInstance().get(Calendar.MONTH) + 1,
        1
    ),
    val cycleTransactions: List<TransactionEntity> = emptyList(),
    val precomputedDayGroups: List<PrecomputedDayGroup> = emptyList(),
    val formattedTimesByTxId: Map<Long, String> = emptyMap(),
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
    val categorySpentMap: Map<String, Double> = emptyMap(),
    val selectedDayFilterKey: String? = null,
    val selectedDayFilterMillis: Long? = null,
    val dailySpendByDayKey: Map<String, Double> = emptyMap()
) {
    val monthKey: String get() = activeCycle.cycleKey
    val monthTransactions: List<TransactionEntity> get() = cycleTransactions

    fun spentForCategoryInMonth(categoryId: String): Double = categorySpentMap[categoryId] ?: 0.0

    fun activeProfileFor(scenario: AiScenario): ApiProfile {
        val id = prefs.routing.profileIdFor(scenario)
        if (id == ApiProfile.CLOUD_POOL_ROUTE_ID) {
            val firstPoolId = prefs.cloudModelPool.routeIds.firstOrNull()
            if (firstPoolId != null) {
                com.example.ai.CloudModelPoolScheduler.resolveRouteToProfile(firstPoolId, prefs.apiProfiles)
                    ?.let { return it }
            }
        }
        val cloudPair = ApiProfile.extractCloudModelRoute(id)
        if (cloudPair != null) {
            val (providerId, modelId) = cloudPair
            val provider = prefs.apiProfiles.firstOrNull { it.id == providerId }
            if (provider != null) {
                return provider.copy(
                    modelName = modelId,
                    supportsVision = provider.modelSupportsVision(modelId)
                )
            }
        }
        return prefs.apiProfiles.firstOrNull { it.id == id }
            ?: prefs.apiProfiles.firstOrNull()
            ?: defaultApiProfiles().first()
    }

    fun activeRouteLabel(scenario: AiScenario): String {
        val id = prefs.routing.profileIdFor(scenario)
        return com.example.ui.components.resolveRouteDisplayInfo(id, prefs).fullLabel
    }

    companion object {
        val DEFAULT_KNOWN_TAGS = listOf(
            "吃饭", "早餐", "午餐", "晚餐", "夜宵", "外卖", "聚餐", "奶茶", "咖啡",
            "通勤", "打车", "网购", "超市", "出差", "报销", "AA", "周末", "固定开支",
            "约会", "旅行", "医疗", "学习", "宠物", "会员", "健身", "人情", "买菜"
        )
    }
}

@Immutable
data class AiUiState(
    val messages: List<AiChatMessage> = emptyList(),
    val advisorSessions: List<AdvisorChatSession> = emptyList(),
    val activeAdvisorSessionId: String = "",
    val advisorContextScope: AdvisorContextScope = AdvisorContextScope.CURRENT_CYCLE,
    val advisorLocalRuleMode: Boolean = false,
    val pinnedAdvisorRouteId: String? = null,
    val isAdvisorStreaming: Boolean = false,
    val advisorError: String? = null,
    val isParsing: Boolean = false,
    val parseStartedAtMs: Long = 0L,
    val parseEngineHint: String = "",
    val parseModeLabel: String = "",
    val parseResult: AiParseResult? = null,
    val parseError: String? = null,
    val testingProfileId: String? = null
) {
    val activeAdvisorSession: AdvisorChatSession?
        get() = advisorSessions.firstOrNull { it.id == activeAdvisorSessionId }
}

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
    private val aiRepo: AiRepository = LumaAiRepository(secureStore, localEngineManager, localModelStore)
    private val cloudSyncRepo: CloudSyncRepository by lazy { CloudSyncRepository(application.applicationContext) }

    val mediaVaultManager = MediaVaultManager(application.applicationContext)
    val voiceMemoRecorder = VoiceMemoRecorder(application.applicationContext)
    val voiceIsRecording: StateFlow<Boolean> = voiceMemoRecorder.isRecording
    val voiceElapsedMs: StateFlow<Long> = voiceMemoRecorder.elapsedMs
    val voiceWaveformBars: StateFlow<List<Float>> = voiceMemoRecorder.waveformBars

    private val _isMigratingMediaVault = MutableStateFlow(false)
    val isMigratingMediaVault: StateFlow<Boolean> = _isMigratingMediaVault.asStateFlow()

    data class VaultCompressionProgress(
        val isRunning: Boolean = false,
        val totalCount: Int = 0,
        val completedCount: Int = 0,
        val savedBytes: Long = 0L,
        val currentFileName: String = ""
    )

    private val _vaultCompressionProgress = MutableStateFlow(VaultCompressionProgress())
    val vaultCompressionProgress: StateFlow<VaultCompressionProgress> = _vaultCompressionProgress.asStateFlow()

    private val _fileManagerOpen = MutableStateFlow(false)
    val fileManagerOpen: StateFlow<Boolean> = _fileManagerOpen.asStateFlow()

    fun openFileManager() { _fileManagerOpen.value = true }
    fun closeFileManager() { _fileManagerOpen.value = false }

    private val _cloudLiveStatus = MutableStateFlow<CloudLiveStatus>(CloudLiveStatus.LocalOnly)
    val cloudLiveStatus: StateFlow<CloudLiveStatus> = _cloudLiveStatus.asStateFlow()

    private val _isCloudSyncing = MutableStateFlow(false)
    val isCloudSyncing: StateFlow<Boolean> = _isCloudSyncing.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckUiState>(UpdateCheckUiState.Idle)
    val updateCheckState: StateFlow<UpdateCheckUiState> = _updateCheckState.asStateFlow()

    private val _pendingApilotImport = MutableStateFlow<com.example.ai.PendingApilotImport?>(null)
    val pendingApilotImport: StateFlow<com.example.ai.PendingApilotImport?> = _pendingApilotImport.asStateFlow()

    private val _pendingSharedImages = MutableStateFlow<List<Uri>>(emptyList())
    val pendingSharedImages: StateFlow<List<Uri>> = _pendingSharedImages.asStateFlow()

    private val _pendingSharedBalances = MutableStateFlow<List<com.example.ai.DetectedAccountBalance>>(emptyList())
    val pendingSharedBalances: StateFlow<List<com.example.ai.DetectedAccountBalance>> = _pendingSharedBalances.asStateFlow()

    val dualPhoneSyncCoordinator: DualPhoneSyncCoordinator = DualPhoneSyncCoordinator(
        context = application.applicationContext,
        financeRepo = financeRepo,
        secureStore = secureStore,
        mediaVaultManager = mediaVaultManager,
        scope = viewModelScope,
        onSyncCommitted = { summary ->
            val msg = buildString {
                append("双机同步完成：新增 ${summary.importedTxCount} 笔账单")
                if (summary.updatedMemoryCount > 0) {
                    append(" · 更新 ${summary.updatedMemoryCount} 条最新随笔")
                }
                if (summary.importedMediaFileCount > 0) {
                    append(" · 导入 ${summary.importedMediaFileCount} 份影音")
                }
                if (summary.skippedDuplicateCount > 0) {
                    append(" · 去重 ${summary.skippedDuplicateCount} 笔")
                }
                if (summary.createdAccountCount > 0) {
                    append(" · 新增 ${summary.createdAccountCount} 个账户")
                }
            }
            showToast(msg)
            LumaSummaryWidgetProvider.requestRefresh(getApplication())
        }
    )
    val dualPhoneSyncState: StateFlow<DualPhoneSyncUiState> = dualPhoneSyncCoordinator.state

    private val _dualPhoneSyncOpen = MutableStateFlow(false)
    val dualPhoneSyncOpen: StateFlow<Boolean> = _dualPhoneSyncOpen.asStateFlow()

    val apiSyncCoordinator: ApiSyncCoordinator = ApiSyncCoordinator(
        financeRepo = financeRepo,
        secureStore = secureStore,
        scope = viewModelScope,
        onSyncCommitted = { summary ->
            val msg = buildString {
                append("API 同步完成：新增 ${summary.importedTxCount} 笔账单")
                if (summary.skippedDuplicateCount > 0) {
                    append(" · 智能去重 ${summary.skippedDuplicateCount} 笔")
                }
                if (summary.createdAccountCount > 0) {
                    append(" · 新增 ${summary.createdAccountCount} 个账户")
                }
            }
            showToast(msg)
            LumaSummaryWidgetProvider.requestRefresh(getApplication())
        }
    )
    val apiSyncState: StateFlow<ApiSyncUiState> = apiSyncCoordinator.state

    private val _apiSyncOpen = MutableStateFlow(false)
    val apiSyncOpen: StateFlow<Boolean> = _apiSyncOpen.asStateFlow()

    private var activeParseJob: Job? = null
    private val parseRequestSeq = AtomicLong(0L)

    private var quickEntryCleanupJob: Job? = null

    private var cloudObserveJob: Job? = null

    private val _selectedLedgerId = MutableStateFlow(1L)
    private val _selectedYearMonth = MutableStateFlow(
        Calendar.getInstance().let { it.get(Calendar.YEAR) to (it.get(Calendar.MONTH) + 1) }
    )
    private val _selectedDayMillis = MutableStateFlow<Long?>(null)

    private val _activeTab = MutableStateFlow(MainTab.LEDGER)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _quickEntryVisible = MutableStateFlow(false)
    val quickEntryVisible: StateFlow<Boolean> = _quickEntryVisible.asStateFlow()

    private val _quickEntryTab = MutableStateFlow(QuickEntryTab.MANUAL)
    val quickEntryTab: StateFlow<QuickEntryTab> = _quickEntryTab.asStateFlow()

    private val _quickEntryInitialFlowIdx = MutableStateFlow(0)
    val quickEntryInitialFlowIdx: StateFlow<Int> = _quickEntryInitialFlowIdx.asStateFlow()

    private val _editingTransaction = MutableStateFlow<TransactionEntity?>(null)
    val editingTransaction: StateFlow<TransactionEntity?> = _editingTransaction.asStateFlow()

    private var editingPendingAutoRecordId: Long? = null

    private val _incomingSharedText = MutableStateFlow<String?>(null)
    val incomingSharedText: StateFlow<String?> = _incomingSharedText.asStateFlow()

    private val _incomingSharedImageUri = MutableStateFlow<Uri?>(null)
    val incomingSharedImageUri: StateFlow<Uri?> = _incomingSharedImageUri.asStateFlow()

    private val _toast = MutableStateFlow<ToastBanner?>(null)
    val toast: StateFlow<ToastBanner?> = _toast.asStateFlow()

    private val _aiState = MutableStateFlow(AiUiState())
    val aiState: StateFlow<AiUiState> = _aiState.asStateFlow()

    val localModelState: StateFlow<LocalModelRuntimeState> = aiRepo.localModelState
    val aiConcurrencyStats: StateFlow<AiConcurrencyStats> = aiRepo.concurrencyStats
    val modelStoreState: StateFlow<ModelStoreUiState> = localModelStore.state
    val modelStoreCatalog: List<OnDeviceModelCatalogItem> = localModelStore.catalog
    val ppOcrV4State: StateFlow<com.example.ai.PpOcrV4DownloadState> = com.example.ai.PpOcrModelManager.v4State

    private val _ocrBenchmarkRuns = MutableStateFlow<List<com.example.ai.OcrBenchmarkRun>>(emptyList())
    val ocrBenchmarkRuns: StateFlow<List<com.example.ai.OcrBenchmarkRun>> = _ocrBenchmarkRuns.asStateFlow()

    private val _ocrBenchmarkRunning = MutableStateFlow(false)
    val ocrBenchmarkRunning: StateFlow<Boolean> = _ocrBenchmarkRunning.asStateFlow()

    private val _backgroundParseRunningCount = MutableStateFlow(0)
    val backgroundParseRunningCount: StateFlow<Int> = _backgroundParseRunningCount.asStateFlow()

    @Volatile
    private var lastBookSubmitMs: Long = 0L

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
        _selectedYearMonth,
        _selectedDayMillis
    ) { core, extra, ledgerId, ym, selectedDayMs ->
        // Keep dynamic custom categories synchronized with FinanceCatalog before any analytics/lookups
        FinanceCatalog.setCustomCategories(extra.prefs.customCategories)

        val resolvedLedger = core.ledgers.firstOrNull { it.id == ledgerId } ?: core.ledgers.firstOrNull()
        val resolvedLedgerId = resolvedLedger?.id ?: 1L
        val cycle = BillingCycleEngine.cycleFor(ym.first, ym.second, extra.prefs.paydayStartDay)
        val (prevY, prevM) = BillingCycleEngine.shiftAnchor(ym.first, ym.second, -1)
        val prevCycle = BillingCycleEngine.cycleFor(prevY, prevM, extra.prefs.paydayStartDay)
        val (yearStartMs, yearEndMs) = BillingCycleEngine.yearBoundsMillis(ym.first)

        val cycleStart = cycle.startMillis
        val cycleEnd = cycle.endMillis
        val prevStart = prevCycle.startMillis
        val prevEnd = prevCycle.endMillis

        // Single reusable Calendar + hot day-range cache + zero-allocation CharArray formatters
        // Eliminates SimpleDateFormat + Date allocations across thousands of transactions.
        val cal = Calendar.getInstance()
        val isoBuf = CharArray(10).apply {
            this[4] = '-'
            this[7] = '-'
        }
        val timeBuf = CharArray(5).apply { this[2] = ':' }
        val cnWeekdays = arrayOf("", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")

        fun formatIso(y: Int, m: Int, d: Int): String {
            isoBuf[0] = ('0'.code + (y / 1000) % 10).toChar()
            isoBuf[1] = ('0'.code + (y / 100) % 10).toChar()
            isoBuf[2] = ('0'.code + (y / 10) % 10).toChar()
            isoBuf[3] = ('0'.code + y % 10).toChar()
            isoBuf[5] = ('0'.code + m / 10).toChar()
            isoBuf[6] = ('0'.code + m % 10).toChar()
            isoBuf[8] = ('0'.code + d / 10).toChar()
            isoBuf[9] = ('0'.code + d % 10).toChar()
            return String(isoBuf)
        }

        fun formatHHmm(h: Int, min: Int): String {
            timeBuf[0] = ('0'.code + h / 10).toChar()
            timeBuf[1] = ('0'.code + h % 10).toChar()
            timeBuf[3] = ('0'.code + min / 10).toChar()
            timeBuf[4] = ('0'.code + min % 10).toChar()
            return String(timeBuf)
        }

        val selectedDayKey: String? = selectedDayMs?.let { ms ->
            cal.timeInMillis = ms
            formatIso(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        }

        // 1-slot hot cache for sorted Room timestamps (95%+ hit rate on same-day neighbors)
        var cachedDayStart = Long.MAX_VALUE
        var cachedDayEnd = Long.MIN_VALUE
        var cachedIsoKey = ""
        var cachedDisplayLabel = ""

        fun resolveDayCached(ts: Long) {
            if (ts in cachedDayStart..cachedDayEnd) return
            cal.timeInMillis = ts
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val dow = cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7)
            cachedIsoKey = formatIso(y, m, d)
            cachedDisplayLabel = "${m}月${d}日 ${cnWeekdays[dow]}"
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cachedDayStart = cal.timeInMillis
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            cachedDayEnd = cal.timeInMillis
        }

        class DayGroupAcc(val dayLabel: String) {
            var expCents: Long = 0L
            var incCents: Long = 0L
            val txs = ArrayList<TransactionEntity>(8)
        }

        val cycleTxs = ArrayList<TransactionEntity>(64)
        val yearTxs = ArrayList<TransactionEntity>(256)
        val formattedTimes = HashMap<Long, String>(64)
        val catSpentCents = HashMap<String, Long>(16)
        val dailySpendCents = HashMap<String, Long>(64)
        val groupedLinked = LinkedHashMap<String, DayGroupAcc>(32)
        val knownTagsSet = LinkedHashSet<String>(48)
        knownTagsSet.addAll(extra.prefs.customTags)

        var expenseCents = 0L
        var incomeCents = 0L
        var prevCycleSpentCents = 0L
        var pendingReimburseCents = 0L

        // ONE SINGLE PASS across core.txs builds all slices, totals, tags, calendar dots, HH:mm, and day groups!
        val allTxs = core.txs
        for (i in allTxs.indices) {
            val tx = allTxs[i]
            if (tx.reimburseStatus == "PENDING_REIMBURSE" || tx.reimburseStatus == "PENDING_AA") {
                pendingReimburseCents += MoneyMath.toCents(if (tx.splitAmount > 0.0) tx.splitAmount else tx.amountCny)
            }
            if (tx.tagsCsv.isNotBlank()) {
                knownTagsSet.addAll(tx.parsedTags)
            }
            if (resolvedLedger == null || tx.ledgerId != resolvedLedgerId) continue

            val ts = tx.timestamp
            if (ts in yearStartMs..yearEndMs) {
                yearTxs.add(tx)
            }

            val isExpense = tx.type == "EXPENSE"
            val isIncome = tx.type == "INCOME"
            val netExpCents = if (isExpense) MoneyMath.toCents(tx.netExpenseCny) else 0L
            val incAmtCents = if (isIncome) MoneyMath.toCents(tx.amountCny) else 0L

            if (isExpense && ts in prevStart..prevEnd) {
                prevCycleSpentCents += netExpCents
            }

            val inCycle = ts in cycleStart..cycleEnd
            if (isExpense || inCycle) {
                resolveDayCached(ts)
                if (isExpense) {
                    dailySpendCents[cachedIsoKey] = (dailySpendCents[cachedIsoKey] ?: 0L) + netExpCents
                }
                if (inCycle) {
                    cycleTxs.add(tx)
                    cal.timeInMillis = ts
                    formattedTimes[tx.id] = formatHHmm(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                    if (isExpense) {
                        expenseCents += netExpCents
                        catSpentCents[tx.categoryId] = (catSpentCents[tx.categoryId] ?: 0L) + netExpCents
                    } else if (isIncome) {
                        incomeCents += incAmtCents
                    }
                    if (selectedDayKey == null || cachedIsoKey == selectedDayKey) {
                        val acc = groupedLinked.getOrPut(cachedDisplayLabel) { DayGroupAcc(cachedDisplayLabel) }
                        acc.txs.add(tx)
                        acc.expCents += netExpCents
                        acc.incCents += incAmtCents
                    }
                }
            }
        }

        extra.templates.forEach { tpl ->
            if (tpl.tagsCsv.isNotBlank()) knownTagsSet.addAll(normalizeTagsList(tpl.tagsCsv))
        }
        knownTagsSet.addAll(FinanceDashboardState.DEFAULT_KNOWN_TAGS)

        var assetsCents = 0L
        var liabilitiesCents = 0L
        val accountsById = HashMap<Long, AccountEntity>(core.accounts.size * 2)
        for (i in core.accounts.indices) {
            val acc = core.accounts[i]
            accountsById[acc.id] = acc
            val balCents = MoneyMath.toCents(acc.balance)
            if (acc.isLiability) liabilitiesCents += balCents else assetsCents += balCents
        }

        val dailyAllowance = resolvedLedger?.let {
            BudgetRolloverEngine.calculateDailyAllowanceFromTotals(
                budgets = core.budgets,
                ledgerId = it.id,
                currentCycle = cycle,
                prevCycleKey = prevCycle.cycleKey,
                currentSpentCents = expenseCents,
                prevCycleSpentCents = prevCycleSpentCents,
                globalRolloverEnabled = extra.prefs.budgetRolloverEnabled
            )
        }
        val overallBudget = dailyAllowance?.effectiveBudget ?: resolvedLedger?.let { ledger ->
            core.budgets.firstOrNull {
                it.ledgerId == ledger.id && it.monthKey == cycle.cycleKey && it.categoryId == "ALL"
            }?.limitAmount
        }

        val monthlyExpense = MoneyMath.fromCents(expenseCents)
        val monthlyIncome = MoneyMath.fromCents(incomeCents)
        val catSpentMap = HashMap<String, Double>(catSpentCents.size * 2).apply {
            catSpentCents.forEach { (k, v) -> put(k, MoneyMath.fromCents(v)) }
        }
        val dailySpendAcc = HashMap<String, Double>(dailySpendCents.size * 2).apply {
            dailySpendCents.forEach { (k, v) -> put(k, MoneyMath.fromCents(v)) }
        }
        val precomputedDayGroups = ArrayList<PrecomputedDayGroup>(groupedLinked.size).apply {
            groupedLinked.values.forEach { acc ->
                add(
                    PrecomputedDayGroup(
                        dayLabel = acc.dayLabel,
                        netExpense = MoneyMath.fromCents(acc.expCents),
                        totalIncome = MoneyMath.fromCents(acc.incCents),
                        transactions = acc.txs
                    )
                )
            }
        }

        FinanceDashboardState(
            ledgers = core.ledgers,
            selectedLedgerId = resolvedLedgerId,
            selectedYear = ym.first,
            selectedMonth = ym.second,
            accounts = core.accounts,
            accountsById = accountsById,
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
            precomputedDayGroups = precomputedDayGroups,
            formattedTimesByTxId = formattedTimes,
            yearTransactions = yearTxs,
            monthlyExpense = monthlyExpense,
            monthlyIncome = monthlyIncome,
            monthlyBalance = MoneyMath.fromCents(incomeCents - expenseCents),
            pendingReimburseTotal = MoneyMath.fromCents(pendingReimburseCents),
            totalAssets = MoneyMath.fromCents(assetsCents),
            totalLiabilities = MoneyMath.fromCents(liabilitiesCents),
            netWorth = MoneyMath.fromCents(assetsCents - liabilitiesCents),
            dailyAllowance = dailyAllowance,
            overallMonthlyBudget = overallBudget,
            allKnownTags = knownTagsSet.toList(),
            categorySpentMap = catSpentMap,
            selectedDayFilterKey = selectedDayKey,
            selectedDayFilterMillis = selectedDayMs,
            dailySpendByDayKey = dailySpendAcc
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
                FinanceCatalog.setCustomCategories(prefs.customCategories)
                // Restore persistent AI Advisor sessions and pinned single cloud model without blocking UI
                val (savedActiveId, savedSessions) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    secureStore.loadAdvisorSessionsBundle()
                }
                val savedPinnedRouteId = secureStore.loadPinnedAdvisorRouteId()
                if (savedSessions.isNotEmpty() || savedPinnedRouteId != null) {
                    val sorted = sortAdvisorSessions(savedSessions)
                    val resolvedActive = sorted.firstOrNull { it.id == savedActiveId } ?: sorted.firstOrNull()
                    _aiState.update { ui ->
                        ui.copy(
                            advisorSessions = sorted,
                            activeAdvisorSessionId = resolvedActive?.id.orEmpty(),
                            advisorContextScope = resolvedActive?.scope ?: ui.advisorContextScope,
                            messages = resolvedActive?.messages ?: emptyList(),
                            pinnedAdvisorRouteId = savedPinnedRouteId
                        )
                    }
                }
                // Lazy OCR initialization: do not warm up ONNX native threads on cold launch
                com.example.ai.PpOcrOnnxEngine.initialize(
                    context = getApplication(),
                    config = prefs.localOcrTuning,
                    eagerWarmup = false
                )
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
        _selectedDayMillis.value = null
        _selectedYearMonth.value = BillingCycleEngine.shiftAnchor(y, m, delta)
    }

    fun selectCalendarDay(epochMillis: Long) {
        val payday = dashboard.value.prefs.paydayStartDay
        _selectedYearMonth.value = BillingCycleEngine.currentCycleAnchor(epochMillis, payday)
        _selectedDayMillis.value = epochMillis
    }

    fun clearSelectedCalendarDay() {
        _selectedDayMillis.value = null
    }

    fun openDualPhoneSync() {
        dualPhoneSyncCoordinator.refreshLocalNetwork()
        _dualPhoneSyncOpen.value = true
    }

    fun closeDualPhoneSync() {
        _dualPhoneSyncOpen.value = false
        dualPhoneSyncCoordinator.stopActiveTransports()
    }

    fun openApiSync() {
        apiSyncCoordinator.reloadConfig()
        _apiSyncOpen.value = true
    }

    fun closeApiSync() {
        _apiSyncOpen.value = false
    }

    fun handleIncomingSyncDeepLink(uriString: String) {
        val ticket = SyncPairingTicket.parseFromUriOrText(uriString)
        if (ticket == null) {
            showToast("未能识别双机配对链接，请重新碰一碰或扫码", isWarning = true)
            return
        }
        _dualPhoneSyncOpen.value = true
        dualPhoneSyncCoordinator.connectWithTicket(ticket, sourceLabel = "碰一碰 / 扫码拉起")
    }

    fun openQuickEntry(
        tab: QuickEntryTab = QuickEntryTab.MANUAL,
        editTx: TransactionEntity? = null,
        initialFlowIdx: Int = 0
    ) {
        quickEntryCleanupJob?.cancel()
        editingPendingAutoRecordId = null
        _quickEntryInitialFlowIdx.value = initialFlowIdx.coerceIn(0, 2)
        _editingTransaction.value = editTx
        _quickEntryTab.value = tab
        _quickEntryVisible.value = true
    }

    fun openPendingAutoRecordForEdit(record: PendingAutoRecordEntity) {
        val state = dashboard.value
        val accounts = state.accounts
        val hintTrimmed = record.accountHint.trim()
        val resolvedAccountId = when {
            hintTrimmed == "不记账户" || hintTrimmed == "不记录账户" -> TransactionEntity.NO_ACCOUNT_ID
            else -> accounts.firstOrNull { hintTrimmed.isNotBlank() && it.name.equals(hintTrimmed, ignoreCase = true) }?.id
                ?: com.example.auto.FundingAccountResolver.resolveAccount(
                    fundingHint = hintTrimmed,
                    platformFallback = record.sourceApp,
                    accounts = accounts,
                    bankAliases = state.prefs.accountBankAliases
                )?.id
                ?: accounts.firstOrNull { it.id == state.prefs.lastUsedAccountId }?.id
                ?: accounts.firstOrNull()?.id
                ?: TransactionEntity.NO_ACCOUNT_ID
        }
        val effectiveType = when (record.type.uppercase(Locale.ROOT)) {
            "INCOME", "REFUND" -> "INCOME"
            "TRANSFER" -> "TRANSFER"
            else -> "EXPENSE"
        }
        val resolvedCategoryId = if (effectiveType == "INCOME" && record.categoryId == "other_exp") {
            "other_in"
        } else {
            record.categoryId
        }
        val inferredTags = com.example.ai.SmartTaggingEngine.inferTags(
            rawText = record.merchant,
            categoryId = resolvedCategoryId,
            type = effectiveType,
            timestampMillis = record.createdAt
        )
        val draftTx = TransactionEntity(
            id = 0L,
            ledgerId = state.selectedLedger?.id ?: 1L,
            accountId = resolvedAccountId,
            type = effectiveType,
            amountCny = record.amount,
            originalAmount = record.amount,
            currencyCode = "CNY",
            exchangeRate = 1.0,
            categoryId = resolvedCategoryId,
            note = record.merchant,
            timestamp = record.createdAt,
            entrySource = "AUTO_NOTIFY",
            tagsCsv = normalizeTagsCsv(inferredTags.joinToString(","))
        )
        quickEntryCleanupJob?.cancel()
        editingPendingAutoRecordId = record.id
        _quickEntryInitialFlowIdx.value = when (effectiveType) {
            "INCOME" -> 1
            "TRANSFER" -> 2
            else -> 0
        }
        _editingTransaction.value = draftTx
        _quickEntryTab.value = QuickEntryTab.MANUAL
        _quickEntryVisible.value = true
    }

    fun closeQuickEntry() {
        _quickEntryVisible.value = false
        // Defer state teardown until after the 190ms exit slide finishes so zero recompositions
        // occur mid-animation (eliminates the 1-frame return hitch).
        quickEntryCleanupJob?.cancel()
        quickEntryCleanupJob = viewModelScope.launch {
            delay(240L)
            if (!_quickEntryVisible.value) {
                _editingTransaction.value = null
                _quickEntryInitialFlowIdx.value = 0
                editingPendingAutoRecordId = null
                _incomingSharedText.value = null
                _incomingSharedImageUri.value = null
                val stillRunning = activeParseJob?.isActive == true
                _aiState.update {
                    if (stillRunning) {
                        it.copy(parseResult = null, parseError = null)
                    } else {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = null,
                            parseError = null
                        )
                    }
                }
            }
        }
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
        stageIncomingShareImages(listOf(uri))
    }

    fun stageIncomingShareImages(uris: List<Uri>) {
        val valid = uris.distinct()
        if (valid.isEmpty()) return
        _activeTab.value = MainTab.LEDGER
        _pendingSharedBalances.value = emptyList()
        _pendingSharedImages.value = valid
    }

    fun dismissPendingSharedImages() {
        _pendingSharedImages.value = emptyList()
    }

    fun dismissPendingSharedBalances() {
        _pendingSharedBalances.value = emptyList()
    }

    fun dispatchSharedImagesWithMode(mode: com.example.ai.ReceiptRecognitionMode) {
        val uris = _pendingSharedImages.value
        if (uris.isEmpty()) return
        _pendingSharedImages.value = emptyList()
        _incomingSharedImageUri.value = uris.first()
        _quickEntryTab.value = QuickEntryTab.AI_SINGLE
        _quickEntryVisible.value = true
        parseReceiptUris(
            uris = uris,
            captionHint = "来自系统截图分享",
            forceAi = mode == com.example.ai.ReceiptRecognitionMode.CLOUD_VISION,
            mode = mode
        )
    }

    fun scanSharedImagesForAccountBalances() {
        val uris = _pendingSharedImages.value
        if (uris.isEmpty()) return
        _pendingSharedImages.value = emptyList()
        showToast("正在识别截图中的账户与余额…")
        viewModelScope.launch {
            runCatching {
                val prefs = dashboard.value.prefs
                val accounts = dashboard.value.accounts
                val allLines = mutableListOf<String>()
                for (uri in uris.take(3)) {
                    val bmp = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
                    val ocr = try {
                        com.example.ai.OnDeviceReceiptOcrEngine.recognizeAndExtract(
                            bitmap = bmp,
                            captionHint = "账户余额截图",
                            learnedRules = prefs.learnedRules,
                            customRules = prefs.customRules
                        )
                    } finally {
                        runCatching { if (!bmp.isRecycled) bmp.recycle() }
                    }
                    allLines.addAll(ocr.rawOcrText.lines())
                }
                val detected = com.example.ai.AccountBalanceScreenParser.parseAccountBalanceScreen(
                    lines = allLines,
                    packageName = "",
                    existingAccounts = accounts
                )
                if (detected.isEmpty()) {
                    showToast("未检测到明确的账户余额页，已为你转入普通识图记账", isWarning = true)
                    _incomingSharedImageUri.value = uris.first()
                    _quickEntryTab.value = QuickEntryTab.AI_SINGLE
                    _quickEntryVisible.value = true
                    parseReceiptUris(uris, "来自系统截图分享")
                } else {
                    _pendingSharedBalances.value = detected
                }
            }.onFailure {
                showToast("余额截图读取失败，请重试", isWarning = true)
            }
        }
    }

    fun reconcileSharedAccountBalance(
        targetAccountId: Long?,
        fallbackAccountName: String,
        isLiability: Boolean,
        newBalance: Double,
        recordDiffAsOtherTx: Boolean
    ) {
        _pendingSharedBalances.value = emptyList()
        viewModelScope.launch {
            runCatching {
                val (updatedAcc, adjTx) = financeRepo.reconcileAccountBalance(
                    accountId = targetAccountId,
                    fallbackAccountName = fallbackAccountName,
                    isLiability = isLiability,
                    newBalance = newBalance,
                    recordDifferenceAsOtherTx = recordDiffAsOtherTx,
                    sourceLabel = "截图余额校准"
                )
                val balStr = String.format(Locale.US, "¥%.2f", updatedAcc.balance)
                if (adjTx != null) {
                    val kind = if (adjTx.type == "EXPENSE") "其他支出" else "其他收入"
                    showToast("已同步「${updatedAcc.name}」为 $balStr，并补记$kind ¥${String.format(Locale.US, "%.2f", adjTx.amountCny)}")
                } else {
                    showToast("已直接校准「${updatedAcc.name}」余额为 $balStr（不计入本月收支）")
                }
                LumaSummaryWidgetProvider.requestRefresh(getApplication())
            }.onFailure {
                showToast("余额校准失败，请重试", isWarning = true)
            }
        }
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
            GestureAction.BACKGROUND_CLIPBOARD_PARSE -> {
                val trimmed = clipboardText?.trim().orEmpty()
                if (trimmed.isNotBlank()) {
                    enqueueBackgroundParseText(trimmed)
                } else {
                    openQuickEntry(QuickEntryTab.AI_BATCH)
                    showToast("${trigger.title} · 剪贴板为空，已打开智能记账")
                }
            }
            GestureAction.RECEIPT_OCR -> {
                openQuickEntry(QuickEntryTab.AI_SINGLE)
                showToast("${trigger.title} · 请选择小票或截图识图")
            }
            GestureAction.TOGGLE_PRIVACY -> {
                togglePrivacyMask()
            }
            GestureAction.OPEN_STATS -> {
                selectTab(MainTab.STATS)
                showToast("${trigger.title} · 已直达消费习惯统计")
            }
            GestureAction.OPEN_SAVINGS -> {
                selectTab(MainTab.SAVINGS)
                showToast("${trigger.title} · 已直达储蓄与资产")
            }
            GestureAction.OPEN_AUTO_REVIEW -> {
                selectTab(MainTab.LEDGER)
                val cnt = dashboard.value.pendingAutoRecords.size
                showToast(
                    if (cnt > 0) "${trigger.title} · 顶部有 $cnt 笔待审核记录，可一键通过"
                    else "${trigger.title} · 当前暂无待审核记录"
                )
            }
            GestureAction.OPEN_AI_ADVISOR -> {
                selectTab(MainTab.AI_ADVISOR)
                showToast("${trigger.title} · 已直达私人财务顾问")
            }
            GestureAction.CAPTURE_CURRENT_SCREEN -> {
                val triggered = PaymentAccessibilityService.requestFallbackCaptureFromExternal(delayMs = 150L)
                if (triggered) {
                    showToast("${trigger.title} · 正在智能识别当前页面消费金额…")
                } else {
                    showToast(
                        "请先开启「无障碍服务」，即可在任意 App 中手势触发补记当前页",
                        isWarning = true
                    )
                }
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
        val isUpdatingExisting = originalIfEditing != null && originalIfEditing.id > 0L
        val pendingRecordIdToDismiss = editingPendingAutoRecordId
        val now = System.currentTimeMillis()
        if (!isUpdatingExisting && now - lastBookSubmitMs < 650L) return
        lastBookSubmitMs = now

        viewModelScope.launch {
            if (tx.accountId > 0L) {
                secureStore.setLastUsedAccountId(tx.accountId)
            }
            if (isUpdatingExisting && originalIfEditing != null) {
                financeRepo.updateTransaction(originalIfEditing, tx)
                cleanupOrphanedAttachments(
                    removed = originalIfEditing.parsedMediaAttachments.filter { oldAtt ->
                        tx.parsedMediaAttachments.none { it.vaultFileName == oldAtt.vaultFileName }
                    },
                    excludingTxId = tx.id
                )
                // Continuous self-learning: teach personal memory when user corrects type, category, or tags
                if (tx.type != "TRANSFER" && tx.note.isNotBlank() &&
                    (originalIfEditing.type != tx.type || originalIfEditing.categoryId != tx.categoryId || originalIfEditing.tagsCsv != tx.tagsCsv)
                ) {
                    secureStore.recordLearnedCorrection(
                        sourceText = tx.note,
                        correctedType = tx.type,
                        correctedCategoryId = tx.categoryId,
                        correctedTags = tx.parsedTags
                    )
                    showToast("已更新账单并记住此分类与标签偏好，下次自动更准")
                } else {
                    showToast("已更新账单并同步账户余额")
                }
            } else {
                val (inserted, streakPair) = financeRepo.addTransaction(tx)
                if (pendingRecordIdToDismiss != null) {
                    financeRepo.dismissPendingAutoRecord(pendingRecordIdToDismiss)
                    if (originalIfEditing != null && tx.type != "TRANSFER" && tx.note.isNotBlank() &&
                        (originalIfEditing.type != tx.type || originalIfEditing.categoryId != tx.categoryId || originalIfEditing.tagsCsv != tx.tagsCsv)
                    ) {
                        val chosenAccountName = dashboard.value.accounts.firstOrNull { it.id == tx.accountId }?.name.orEmpty()
                        secureStore.recordLearnedCorrection(
                            sourceText = tx.note,
                            correctedType = tx.type,
                            correctedCategoryId = tx.categoryId,
                            correctedTags = tx.parsedTags,
                            correctedAccountHint = chosenAccountName
                        )
                    }
                }
                val (streak, _) = streakPair
                checkBudgetAlertAfterExpense(inserted)
                showToast(
                    message = if (inserted.type == "TRANSFER") "已记入内部划转（不计收支）" else "已入账 · 连续打卡第 $streak 天",
                    actionLabel = "撤回",
                    onAction = { deleteTransaction(inserted, silent = true) }
                )
            }
            closeQuickEntry()
            LumaSummaryWidgetProvider.requestRefresh(getApplication())
        }
    }

    // --- Rich Transaction Life-Memory & Isolated Media Vault ---
    fun activeMediaVaultDescription(): String {
        return mediaVaultManager.describeVaultLocation(dashboard.value.prefs.mediaVaultTreeUri)
    }

    fun setAndMigrateMediaVaultTree(treeUri: Uri?) {
        if (_isMigratingMediaVault.value) return
        viewModelScope.launch {
            _isMigratingMediaVault.value = true
            try {
                val targetUriStr = if (treeUri != null) {
                    val persisted = mediaVaultManager.persistExternalTreePermission(treeUri)
                    if (persisted.isFailure) {
                        showToast("无法获取该目录的持久读写权限，请重新选择", isWarning = true)
                        return@launch
                    }
                    persisted.getOrThrow()
                } else {
                    ""
                }
                val migratedCount = financeRepo.migrateMediaVaultLocation(mediaVaultManager, targetUriStr)
                val desc = mediaVaultManager.describeVaultLocation(targetUriStr)
                val suffix = if (migratedCount > 0) "（已安全迁移 $migratedCount 份媒体）" else "（已写入 .nomedia 防相册重复隔离）"
                showToast("媒体库位置已切换：$desc$suffix")
            } catch (e: Exception) {
                showToast("切换媒体存储路径失败：${e.localizedMessage}", isWarning = true)
            } finally {
                _isMigratingMediaVault.value = false
            }
        }
    }

    suspend fun ingestMediaUris(uris: List<Uri>): List<TransactionMediaAttachment> {
        if (uris.isEmpty()) return emptyList()
        val treeUriStr = dashboard.value.prefs.mediaVaultTreeUri
        val results = mutableListOf<TransactionMediaAttachment>()
        var failCount = 0
        for (uri in uris) {
            val res = mediaVaultManager.ingestExternalUri(uri, treeUriStr)
            res.onSuccess { results.add(it) }
                .onFailure { failCount++ }
        }
        if (results.isNotEmpty()) {
            val liveCount = results.count { it.isMotionPhoto }
            val hdrCount = results.count { it.hasHdrGainmap }
            val extra = buildList {
                if (liveCount > 0) add("${liveCount} 张实况动图")
                if (hdrCount > 0) add("${hdrCount} 份 HDR")
            }.joinToString(" · ")
            showToast(
                "已独立转存 ${results.size} 份媒体至隔离库" +
                    if (extra.isNotBlank()) "（$extra）" else ""
            )
        }
        if (failCount > 0) {
            showToast("有 $failCount 份媒体未能读取，请重试", isWarning = true)
        }
        return results
    }

    fun createTempCameraCaptureUri(isVideo: Boolean): Pair<File, Uri> {
        return mediaVaultManager.createTempCaptureUri(if (isVideo) "mp4" else "jpg")
    }

    suspend fun ingestCapturedTempFile(tempFile: File, isVideo: Boolean): TransactionMediaAttachment? {
        val treeUriStr = dashboard.value.prefs.mediaVaultTreeUri
        val res = mediaVaultManager.ingestTempFileAndDelete(
            tempFile = tempFile,
            displayName = if (isVideo) "随手拍摄视频.mp4" else "随手拍摄照片.jpg",
            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
            kind = if (isVideo) MediaKind.VIDEO else MediaKind.PHOTO,
            activeTreeUriStr = treeUriStr
        )
        res.onSuccess { att ->
            showToast(
                if (att.isVideo) "视频已存入隔离记忆库"
                else if (att.hasHdrGainmap) "HDR 照片已存入隔离记忆库"
                else "照片已存入隔离记忆库"
            )
        }.onFailure {
            showToast("拍摄媒体转存失败：${it.localizedMessage}", isWarning = true)
        }
        return res.getOrNull()
    }

    fun startVoiceMemoRecording(onError: (String) -> Unit = {}) {
        val destFile = mediaVaultManager.createTempAudioFile()
        voiceMemoRecorder.start(destFile, viewModelScope).onFailure { err ->
            val msg = "无法启动录音：${err.localizedMessage ?: "请检查麦克风权限"}"
            showToast(msg, isWarning = true)
            onError(msg)
        }
    }

    suspend fun stopVoiceMemoRecordingAndIngest(): TransactionMediaAttachment? {
        val pair = voiceMemoRecorder.stopAndReturnFile()
        if (pair == null) {
            showToast("录音时间太短，已自动放弃", isWarning = true)
            return null
        }
        val (file, durationMs) = pair
        val treeUriStr = dashboard.value.prefs.mediaVaultTreeUri
        val res = mediaVaultManager.ingestTempFileAndDelete(
            tempFile = file,
            displayName = "随手语音记事.m4a",
            mimeType = "audio/mp4",
            kind = MediaKind.AUDIO,
            activeTreeUriStr = treeUriStr
        )
        return res.getOrNull()?.let { att ->
            val finalAtt = if (att.durationMs <= 0L && durationMs > 0L) att.copy(durationMs = durationMs) else att
            showToast("语音随笔已独立保存（${finalAtt.formattedDuration()}）")
            finalAtt
        } ?: run {
            showToast("语音转存失败，请重试", isWarning = true)
            null
        }
    }

    fun cancelVoiceMemoRecording() {
        voiceMemoRecorder.cancelAndClean()
    }

    fun updateTransactionMemory(
        tx: TransactionEntity,
        journalBody: String,
        attachments: List<TransactionMediaAttachment>,
        removedAttachments: List<TransactionMediaAttachment>
    ) {
        viewModelScope.launch {
            val json = TransactionMediaCodec.encode(attachments)
            financeRepo.updateTransactionJournalAndMedia(
                txId = tx.id,
                journalBody = journalBody,
                mediaAttachmentsJson = json
            )
            cleanupOrphanedAttachments(removedAttachments, excludingTxId = tx.id)
            showToast("已保存生活随笔与记忆媒体")
        }
    }

    private suspend fun cleanupOrphanedAttachments(
        removed: List<TransactionMediaAttachment>,
        excludingTxId: Long
    ) {
        if (removed.isEmpty()) return
        val otherUsedFileNames = dashboard.value.allTransactions
            .asSequence()
            .filter { it.id != excludingTxId && it.mediaAttachmentsJson.isNotBlank() }
            .flatMap { it.parsedMediaAttachments.asSequence() }
            .map { it.vaultFileName }
            .toSet()
        removed.forEach { att ->
            if (att.vaultFileName !in otherUsedFileNames) {
                mediaVaultManager.deleteAttachment(att)
            }
        }
    }

    fun compressVaultAttachments(
        targetAttachmentIds: List<String>,
        qualityPercent: Int,
        coolingOffDays: Int = 30
    ) {
        if (targetAttachmentIds.isEmpty() || _vaultCompressionProgress.value.isRunning) return
        viewModelScope.launch {
            val allAttachmentsById = dashboard.value.allTransactions
                .asSequence()
                .filter { it.mediaAttachmentsJson.isNotBlank() }
                .flatMap { it.parsedMediaAttachments.asSequence() }
                .associateBy { it.id }

            val targets = targetAttachmentIds.distinct().mapNotNull { allAttachmentsById[it] }
            if (targets.isEmpty()) return@launch

            _vaultCompressionProgress.value = VaultCompressionProgress(
                isRunning = true,
                totalCount = targets.size,
                completedCount = 0,
                savedBytes = 0L,
                currentFileName = targets.first().displayName
            )

            val updatedById = LinkedHashMap<String, TransactionMediaAttachment>()
            var totalSaved = 0L
            var skippedOptimal = 0
            var processed = 0

            try {
                for (att in targets) {
                    _vaultCompressionProgress.value = VaultCompressionProgress(
                        isRunning = true,
                        totalCount = targets.size,
                        completedCount = processed,
                        savedBytes = totalSaved,
                        currentFileName = att.displayName
                    )
                    val srcFile = mediaVaultManager.resolveReadableFile(att)
                    if (srcFile != null) {
                        val cmpRes = com.example.media.MediaCompressionEngine.compressAttachmentToTemp(
                            attachment = att,
                            sourceFile = srcFile,
                            tempDir = mediaVaultManager.captureTempDir(),
                            qualityPercent = qualityPercent
                        )
                        val outcome = cmpRes.getOrNull()
                        val tempOut = outcome?.replacedFile
                        if (outcome != null && !outcome.skippedAlreadyOptimal && tempOut != null) {
                            try {
                                val overwritten = mediaVaultManager.overwriteAttachmentFile(
                                    existing = att,
                                    compressedTempFile = tempOut,
                                    updatedMeta = outcome.attachment,
                                    coolingOffDays = coolingOffDays,
                                    qualityPercent = qualityPercent
                                )
                                overwritten.onSuccess { updatedAtt ->
                                    updatedById[att.id] = updatedAtt
                                    totalSaved += outcome.savedBytes
                                }
                            } finally {
                                tempOut.delete()
                            }
                        } else {
                            skippedOptimal++
                        }
                    }
                    processed++
                }

                if (updatedById.isNotEmpty()) {
                    financeRepo.replaceCompressedAttachments(updatedById)
                }

                val savedMb = totalSaved / (1024.0 * 1024.0)
                val msg = when {
                    updatedById.isNotEmpty() -> buildString {
                        append("已压缩 ${updatedById.size} 份文件，瘦身 ${String.format(java.util.Locale.US, "%.2f", savedMb)} MB")
                        if (coolingOffDays > 0) append("（原画保留 ${coolingOffDays} 天可撤回）")
                        if (skippedOptimal > 0) append("；$skippedOptimal 份已精简跳过")
                    }
                    skippedOptimal > 0 -> "所选文件已处于高压缩率，无需再次压缩"
                    else -> "未找到可压缩的媒体源文件"
                }
                showToast(msg)
            } catch (e: Exception) {
                showToast("媒体压缩出错：${e.localizedMessage}", isWarning = true)
            } finally {
                _vaultCompressionProgress.value = VaultCompressionProgress()
            }
        }
    }

    fun restoreVaultAttachments(targetAttachmentIds: List<String>) {
        if (targetAttachmentIds.isEmpty() || _vaultCompressionProgress.value.isRunning) return
        viewModelScope.launch {
            val allAttachmentsById = dashboard.value.allTransactions
                .asSequence()
                .filter { it.mediaAttachmentsJson.isNotBlank() }
                .flatMap { it.parsedMediaAttachments.asSequence() }
                .associateBy { it.id }

            val targets = targetAttachmentIds.distinct()
                .mapNotNull { allAttachmentsById[it] }
                .filter { it.hasRollbackBackup() }
            if (targets.isEmpty()) {
                showToast("所选文件暂无可还原的原画备份", isWarning = true)
                return@launch
            }

            val restoredMap = LinkedHashMap<String, TransactionMediaAttachment>()
            var failCount = 0
            for (att in targets) {
                val res = mediaVaultManager.restoreOriginalAttachment(att)
                res.onSuccess { restored -> restoredMap[att.id] = restored }
                    .onFailure { failCount++ }
            }
            if (restoredMap.isNotEmpty()) {
                financeRepo.replaceCompressedAttachments(restoredMap)
            }
            val msg = when {
                restoredMap.isNotEmpty() && failCount == 0 -> "已无损还原 ${restoredMap.size} 份原画文件"
                restoredMap.isNotEmpty() -> "已还原 ${restoredMap.size} 份原画（$failCount 份备份不可用）"
                else -> "原画还原失败，备份文件可能已被清理"
            }
            showToast(msg, isWarning = restoredMap.isEmpty())
        }
    }

    fun purgeVaultCompressionBackups(targetAttachmentIds: List<String>? = null) {
        viewModelScope.launch {
            val allAttachments = dashboard.value.allTransactions
                .asSequence()
                .filter { it.mediaAttachmentsJson.isNotBlank() }
                .flatMap { it.parsedMediaAttachments.asSequence() }
                .filter { it.compressedBackupFileName.isNotBlank() }
                .toList()

            val targets = if (targetAttachmentIds == null) {
                allAttachments
            } else {
                val idSet = targetAttachmentIds.toSet()
                allAttachments.filter { it.id in idSet }
            }
            if (targets.isEmpty()) return@launch

            var freedBytes = 0L
            val clearedMap = LinkedHashMap<String, TransactionMediaAttachment>()
            for (att in targets) {
                freedBytes += mediaVaultManager.backupFileSizeBytes(att.compressedBackupFileName)
                clearedMap[att.id] = mediaVaultManager.purgeRollbackBackup(att)
            }
            financeRepo.replaceCompressedAttachments(clearedMap)
            val freedMb = freedBytes / (1024.0 * 1024.0)
            showToast("已清理 ${clearedMap.size} 份原画备份，彻底释放 ${String.format(java.util.Locale.US, "%.2f", freedMb)} MB")
        }
    }

    fun purgeExpiredVaultBackups() {
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val expired = dashboard.value.allTransactions
                .asSequence()
                .filter { it.mediaAttachmentsJson.isNotBlank() }
                .flatMap { it.parsedMediaAttachments.asSequence() }
                .filter { it.isRollbackExpired(nowMs) }
                .toList()
            if (expired.isEmpty()) return@launch
            val clearedMap = LinkedHashMap<String, TransactionMediaAttachment>()
            for (att in expired) {
                clearedMap[att.id] = mediaVaultManager.purgeRollbackBackup(att)
            }
            financeRepo.replaceCompressedAttachments(clearedMap)
        }
    }

    fun deleteVaultAttachments(targetAttachmentIds: List<String>) {
        if (targetAttachmentIds.isEmpty() || _vaultCompressionProgress.value.isRunning) return
        viewModelScope.launch {
            val idSet = targetAttachmentIds.toSet()
            val (removedList, stillUsedFileNames) = financeRepo.deleteAttachmentsByIds(idSet)
            if (removedList.isEmpty()) {
                showToast("未找到需要删除的媒体文件", isWarning = true)
                return@launch
            }
            var freedBytes = 0L
            removedList.forEach { att ->
                freedBytes += att.sizeBytes + mediaVaultManager.backupFileSizeBytes(att.compressedBackupFileName)
                if (att.vaultFileName !in stillUsedFileNames) {
                    mediaVaultManager.deleteAttachment(att)
                }
            }
            val freedMb = freedBytes / (1024.0 * 1024.0)
            showToast("已删除 ${removedList.size} 份媒体文件，释放 ${String.format(java.util.Locale.US, "%.2f", freedMb)} MB")
        }
    }

    fun saveParsedDraftsBatch(
        drafts: List<ParsedTransactionDraft>,
        entrySource: String,
        accountIdOverride: Long? = null
    ) {
        val selected = drafts.filter { it.selected && it.amount > 0.0 }
        if (selected.isEmpty()) {
            showToast("请至少勾选一笔有效明细", isWarning = true)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBookSubmitMs < 650L) return
        lastBookSubmitMs = now

        viewModelScope.launch {
            val state = dashboard.value
            val ledgerId = state.selectedLedger?.id ?: 1L
            val accounts = state.accounts
            val preferredDefaultId = accounts.firstOrNull { it.id == state.prefs.lastUsedAccountId }?.id
                ?: accounts.firstOrNull()?.id
                ?: TransactionEntity.NO_ACCOUNT_ID

            val bankAliases = state.prefs.accountBankAliases
            val refundDrafts = selected.filter { it.type == "REFUND" }
            val standardDrafts = selected.filter { it.type != "REFUND" }

            var refundLinkedCount = 0
            val fallbackIncomeFromUnmatchedRefunds = mutableListOf<TransactionEntity>()

            refundDrafts.forEach { draft ->
                val cur = FinanceCatalog.findCurrency(draft.currencyCode)
                val amtCny = draft.amount * cur.defaultRateToCny
                val hintTrim = draft.accountHint.trim()
                val explicitNoAccount = hintTrim == "不记账户" || hintTrim == "不记录账户"
                val exactHintAccId = accounts.firstOrNull { hintTrim.isNotBlank() && it.name.equals(hintTrim, ignoreCase = true) }?.id
                val receiveAccountId = when {
                    explicitNoAccount -> TransactionEntity.NO_ACCOUNT_ID
                    exactHintAccId != null -> exactHintAccId
                    accountIdOverride != null && accountIdOverride > 0L -> accountIdOverride
                    else -> com.example.auto.FundingAccountResolver.resolveAccount(
                        fundingHint = draft.accountHint,
                        platformFallback = draft.accountHint,
                        accounts = accounts,
                        bankAliases = bankAliases
                    )?.id ?: preferredDefaultId
                }
                val targetId = when (draft.matchedOriginalTxId) {
                    -1L -> null
                    null -> com.example.auto.RefundAutoMatcher.findCandidates(
                        refundAmount = amtCny,
                        merchantOrNote = draft.note,
                        orderNo = draft.orderNo,
                        refundTimestampMs = draft.timestampMillis ?: System.currentTimeMillis(),
                        recentExpenses = state.allTransactions
                    ).firstOrNull()?.expenseTx?.id
                    else -> draft.matchedOriginalTxId
                }

                val offsetOutcome = if (targetId != null) {
                    financeRepo.recordRefundOffsetDetailed(
                        originalExpenseId = targetId,
                        refundAmountCny = amtCny,
                        receiveAccountId = receiveAccountId,
                        note = draft.note,
                        collapseIfFullShortTerm = true,
                        refundTimestampMs = draft.timestampMillis ?: System.currentTimeMillis()
                    )
                } else null

                if (offsetOutcome != null) {
                    refundLinkedCount++
                } else {
                    fallbackIncomeFromUnmatchedRefunds.add(
                        TransactionEntity(
                            ledgerId = ledgerId,
                            accountId = receiveAccountId,
                            type = "INCOME",
                            amountCny = amtCny,
                            originalAmount = draft.amount,
                            currencyCode = cur.code,
                            exchangeRate = cur.defaultRateToCny,
                            categoryId = "reimburse_in",
                            note = draft.note.ifBlank { "退款入账" },
                            timestamp = draft.timestampMillis ?: System.currentTimeMillis(),
                            entrySource = entrySource,
                            tagsCsv = normalizeTagsCsv(draft.tags.joinToString(","))
                        )
                    )
                }
            }

            val txs = standardDrafts.map { draft ->
                val cur = FinanceCatalog.findCurrency(draft.currencyCode)
                val hintTrim = draft.accountHint.trim()
                val explicitNoAccount = hintTrim == "不记账户" || hintTrim == "不记录账户"
                val exactHintAccId = accounts.firstOrNull { hintTrim.isNotBlank() && it.name.equals(hintTrim, ignoreCase = true) }?.id
                val resolvedAccountId = when {
                    explicitNoAccount && draft.type != "TRANSFER" -> TransactionEntity.NO_ACCOUNT_ID
                    exactHintAccId != null -> exactHintAccId
                    accountIdOverride != null && draft.type != "TRANSFER" -> accountIdOverride
                    else -> com.example.auto.FundingAccountResolver.resolveAccount(
                        fundingHint = draft.accountHint,
                        platformFallback = draft.accountHint,
                        accounts = accounts,
                        bankAliases = bankAliases
                    )?.id ?: preferredDefaultId
                }
                val resolvedTargetId = if (draft.type == "TRANSFER") {
                    com.example.auto.FundingAccountResolver.resolveAccount(
                        fundingHint = draft.toAccountHint,
                        platformFallback = draft.toAccountHint,
                        accounts = accounts.filter { it.id != resolvedAccountId },
                        bankAliases = bankAliases
                    )?.id ?: accounts.firstOrNull { it.id != resolvedAccountId }?.id
                } else null

                val effectiveType = if (draft.type == "TRANSFER" && resolvedTargetId == null) "EXPENSE" else draft.type
                TransactionEntity(
                    ledgerId = ledgerId,
                    accountId = resolvedAccountId,
                    targetAccountId = resolvedTargetId,
                    type = effectiveType,
                    amountCny = draft.amount * cur.defaultRateToCny,
                    originalAmount = draft.amount,
                    currencyCode = cur.code,
                    exchangeRate = cur.defaultRateToCny,
                    categoryId = if (effectiveType == "TRANSFER") "transfer" else draft.categoryId,
                    note = draft.note,
                    timestamp = draft.timestampMillis ?: System.currentTimeMillis(),
                    entrySource = entrySource,
                    reimburseStatus = if (effectiveType == "EXPENSE") draft.reimburseStatus else "NONE",
                    splitAmount = if (effectiveType == "EXPENSE") draft.splitAmount * cur.defaultRateToCny else 0.0,
                    tagsCsv = normalizeTagsCsv(draft.tags.joinToString(","))
                )
            } + fallbackIncomeFromUnmatchedRefunds

            if (txs.isEmpty() && refundLinkedCount > 0) {
                showToast("已智能关联原消费并冲抵 $refundLinkedCount 笔退款（自动扣减净支出）")
            } else if (txs.size == 1 && refundLinkedCount == 0) {
                val (inserted, streakPair) = financeRepo.addTransaction(txs.first())
                checkBudgetAlertAfterExpense(inserted)
                val label = when (inserted.type) {
                    "TRANSFER" -> "已记入内部划转 ¥${String.format(Locale.US, "%.2f", inserted.amountCny)}（不计收支）"
                    "INCOME" -> "已秒记收入 +¥${String.format(Locale.US, "%.2f", inserted.amountCny)} · 第 ${streakPair.first} 天"
                    else -> "已秒记支出 ¥${String.format(Locale.US, "%.2f", inserted.amountCny)} · 第 ${streakPair.first} 天"
                }
                showToast(
                    message = label,
                    actionLabel = "撤回",
                    onAction = { deleteTransaction(inserted, silent = true) }
                )
            } else if (txs.isNotEmpty()) {
                val (streak, _) = financeRepo.addTransactionsBatch(txs)
                val suffix = if (refundLinkedCount > 0) "（含 $refundLinkedCount 笔智能冲抵退款）" else ""
                showToast("已批量入账 ${txs.size + refundLinkedCount} 笔$suffix · 连续打卡 ${streak} 天")
            }
            // Record custom rule hits if booked directly from live preview
            val customHitNames = selected
                .filter { it.matchOrigin == DraftMatchOrigin.CUSTOM_RULE && it.matchedRuleName.isNotBlank() }
                .map { it.matchedRuleName }
            if (customHitNames.isNotEmpty()) {
                secureStore.recordCustomRuleHits(customHitNames)
            }
            closeQuickEntry()
            LumaSummaryWidgetProvider.requestRefresh(getApplication())
        }
    }

    fun deleteTransaction(tx: TransactionEntity, silent: Boolean = false) {
        viewModelScope.launch {
            financeRepo.deleteTransaction(tx)
            showToast(if (silent) "已撤回该笔记录并回滚账户余额" else "已删除账单并回滚账户余额")
            LumaSummaryWidgetProvider.requestRefresh(getApplication())
        }
    }

    fun recordRefundOffset(
        originalExpense: TransactionEntity,
        refundAmount: Double,
        receiveAccountId: Long,
        note: String = ""
    ) {
        recordRefundOffsetWithCollapse(
            originalExpense = originalExpense,
            refundAmount = refundAmount,
            receiveAccountId = receiveAccountId,
            note = note,
            collapseIfFullShortTerm = true
        )
    }

    fun recordRefundOffsetWithCollapse(
        originalExpense: TransactionEntity,
        refundAmount: Double,
        receiveAccountId: Long,
        note: String = "",
        collapseIfFullShortTerm: Boolean = true
    ) {
        if (refundAmount <= 0.0) {
            showToast("退款金额必须大于 0", isWarning = true)
            return
        }
        viewModelScope.launch {
            when (
                val outcome = financeRepo.recordRefundOffsetDetailed(
                    originalExpenseId = originalExpense.id,
                    refundAmountCny = refundAmount,
                    receiveAccountId = receiveAccountId,
                    note = note,
                    collapseIfFullShortTerm = collapseIfFullShortTerm
                )
            ) {
                is FinanceRepository.RefundOffsetOutcome.CollapsedShortTermExpense -> {
                    LumaSummaryWidgetProvider.requestRefresh(getApplication())
                    showToast("已全额退款并直接抵消原消费 ¥${String.format(Locale.US, "%.2f", outcome.collapsedAmountCny)}，账户余额已回滚")
                }
                is FinanceRepository.RefundOffsetOutcome.RecordedOffset -> {
                    val created = outcome.refundTx
                    LumaSummaryWidgetProvider.requestRefresh(getApplication())
                    showToast(
                        message = "已冲抵原支出 ¥${String.format(Locale.US, "%.2f", created.amountCny)}（不虚增收支）",
                        actionLabel = "撤回",
                        onAction = { deleteTransaction(created, silent = true) }
                    )
                }
                null -> {
                    showToast("可冲抵金额不足或账单类型不支持退款冲抵", isWarning = true)
                }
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
                if (txId > 0L) {
                    NotificationHelper.showAutoBookedWithUndoNotification(getApplication(), entity, txId)
                    showToast(
                        message = "已自动记账：$sourceApp ¥${String.format(Locale.US, "%.2f", amount)}",
                        actionLabel = "误记撤回",
                        onAction = { undoAutoBookedTransaction(txId) }
                    )
                } else {
                    LumaSummaryWidgetProvider.requestRefresh(getApplication())
                    showToast("已识别短期全额退款并自动抵消原消费 ¥${String.format(Locale.US, "%.2f", amount)}")
                }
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
                LumaSummaryWidgetProvider.requestRefresh(getApplication())
                if (txId > 0L) {
                    showToast(
                        message = "自动/AI 账单已一键入账并同步账户余额",
                        actionLabel = "误记撤回",
                        onAction = { undoAutoBookedTransaction(txId) }
                    )
                } else {
                    showToast("已识别全额退款并直接抵消原消费流水")
                }
            }
        }
    }

    fun confirmAllPendingAutoRecords() {
        viewModelScope.launch {
            val count = financeRepo.confirmAllPendingAutoRecords(ledgerIdOverride = dashboard.value.selectedLedger?.id)
            if (count > 0) {
                LumaSummaryWidgetProvider.requestRefresh(getApplication())
                showToast("已一键通过全部 $count 笔待审核账单")
            }
        }
    }

    fun undoAutoBookedTransaction(txId: Long) {
        viewModelScope.launch {
            val ok = financeRepo.undoAutoBookedTransaction(txId)
            if (ok) {
                LumaSummaryWidgetProvider.requestRefresh(getApplication())
                showToast("已撤回该笔自动记账并恢复账户余额")
            }
        }
    }

    fun dismissPendingAutoRecord(recordId: Long) {
        viewModelScope.launch {
            financeRepo.dismissPendingAutoRecord(recordId)
            showToast("已忽略该条待审核记录")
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

    fun createAccount(
        name: String,
        type: String,
        balance: Double,
        accentHex: Long,
        iconKey: String,
        isLiability: Boolean,
        bankAliases: List<String> = emptyList()
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val newId = financeRepo.createAccount(name, type, balance, accentHex, iconKey, isLiability)
            if (newId > 0L && bankAliases.isNotEmpty()) {
                secureStore.setAccountBankAliases(newId, bankAliases)
            }
            showToast("已添加账户「${name.trim()}」")
        }
    }

    fun updateAccount(account: AccountEntity, bankAliases: List<String>? = null) {
        if (account.name.isBlank()) return
        viewModelScope.launch {
            financeRepo.updateAccount(account)
            if (bankAliases != null) {
                secureStore.setAccountBankAliases(account.id, bankAliases)
            }
            showToast("已更新账户「${account.name.trim()}」")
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
                secureStore.removeAccountBankAliases(account.id)
                showToast("已删除账户「${account.name}」并安全迁移关联账单")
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

    fun addSavingsGoal(
        title: String,
        target: Double,
        accentHex: Long,
        note: String,
        sourceAccountId: Long = 0L,
        targetAccountId: Long = 0L
    ) {
        if (title.isBlank() || target <= 0.0) return
        viewModelScope.launch {
            val newId = financeRepo.addSavingsGoal(title, target, accentHex, note)
            if (newId > 0L && (sourceAccountId > 0L || targetAccountId > 0L)) {
                val cur = dashboard.value.prefs.savingsFundingConfig
                val updatedMap = cur.goalAccountOverrides.toMutableMap()
                updatedMap[newId] = sourceAccountId to targetAccountId
                secureStore.saveSavingsFundingConfig(cur.copy(goalAccountOverrides = updatedMap))
            }
            showToast("已创建心愿储蓄罐「$title」")
        }
    }

    fun updateSavingsGoal(
        goal: SavingsGoalEntity,
        sourceAccountId: Long = 0L,
        targetAccountId: Long = 0L
    ) {
        if (goal.title.isBlank() || goal.targetAmount <= 0.0) return
        viewModelScope.launch {
            financeRepo.updateSavingsGoal(goal)
            val cur = dashboard.value.prefs.savingsFundingConfig
            val updatedMap = cur.goalAccountOverrides.toMutableMap()
            if (sourceAccountId > 0L || targetAccountId > 0L) {
                updatedMap[goal.id] = sourceAccountId to targetAccountId
            } else {
                updatedMap.remove(goal.id)
            }
            secureStore.saveSavingsFundingConfig(cur.copy(goalAccountOverrides = updatedMap))
            showToast("已更新心愿「${goal.title}」")
        }
    }

    fun depositToGoal(goal: SavingsGoalEntity, amount: Double) {
        val state = dashboard.value
        val route = com.example.domain.SavingsFundingResolver.resolve(
            config = state.prefs.savingsFundingConfig,
            accounts = state.accounts,
            lastUsedAccountId = state.prefs.lastUsedAccountId,
            goalId = goal.id
        )
        transferSavingsGoal(
            goal = goal,
            amount = amount,
            isWithdraw = false,
            mode = route.effectiveMode,
            sourceAccountId = route.sourceAccount?.id,
            targetAccountId = route.targetAccount?.id,
            rememberAsDefault = false
        )
    }

    fun transferSavingsGoal(
        goal: SavingsGoalEntity,
        amount: Double,
        isWithdraw: Boolean,
        mode: com.example.domain.SavingsFundingMode,
        sourceAccountId: Long?,
        targetAccountId: Long?,
        rememberAsDefault: Boolean = true
    ) {
        if (amount <= 0.0) return
        viewModelScope.launch {
            val state = dashboard.value
            val ledgerId = state.selectedLedger?.id ?: 1L
            val outcome = financeRepo.transferSavingsGoal(
                goal = goal,
                amount = amount,
                isWithdraw = isWithdraw,
                mode = mode,
                sourceAccountId = sourceAccountId,
                targetAccountId = targetAccountId,
                ledgerId = ledgerId
            )
            if (rememberAsDefault) {
                val cur = state.prefs.savingsFundingConfig
                val updatedOverrides = cur.goalAccountOverrides.toMutableMap()
                if ((sourceAccountId ?: 0L) > 0L || (targetAccountId ?: 0L) > 0L) {
                    updatedOverrides[goal.id] = (sourceAccountId ?: 0L) to (targetAccountId ?: 0L)
                }
                secureStore.saveSavingsFundingConfig(
                    cur.copy(
                        mode = mode,
                        defaultSourceAccountId = sourceAccountId ?: cur.defaultSourceAccountId,
                        defaultTargetAccountId = targetAccountId ?: cur.defaultTargetAccountId,
                        goalAccountOverrides = updatedOverrides
                    )
                )
            }
            val amtLabel = String.format(Locale.US, "%.2f", amount)
            when {
                outcome.newlyAchieved -> showToast("恭喜达成心愿「${goal.title}」！(${outcome.flowSummary})")
                isWithdraw -> showToast("已从「${goal.title}」取出 ¥$amtLabel · ${outcome.flowSummary}")
                else -> showToast("已存入「${goal.title}」¥$amtLabel · ${outcome.flowSummary}")
            }
        }
    }

    fun deleteSavingsGoal(goal: SavingsGoalEntity) {
        viewModelScope.launch {
            financeRepo.deleteSavingsGoal(goal)
            val cur = dashboard.value.prefs.savingsFundingConfig
            if (goal.id in cur.goalAccountOverrides) {
                secureStore.saveSavingsFundingConfig(
                    cur.copy(goalAccountOverrides = cur.goalAccountOverrides - goal.id)
                )
            }
            showToast("已删除心愿储蓄罐")
        }
    }

    fun updateSavingsFundingConfig(config: com.example.domain.SavingsFundingConfig) {
        viewModelScope.launch {
            secureStore.saveSavingsFundingConfig(config)
            showToast("已保存默认存钱账户流向")
        }
    }

    fun createDedicatedSavingsAccount(name: String = "心愿小金库") {
        viewModelScope.launch {
            val acc = financeRepo.createDedicatedSavingsAccount(name)
            val cur = dashboard.value.prefs.savingsFundingConfig
            secureStore.saveSavingsFundingConfig(
                cur.copy(
                    mode = com.example.domain.SavingsFundingMode.TRANSFER,
                    defaultTargetAccountId = acc.id
                )
            )
            showToast("已创建专用存钱账户「${acc.name}」并设为默认存钱目标")
        }
    }

    fun toggleChallengeStep(
        challenge: SavingsChallengeEntity,
        stepIndex: Int,
        modeOverride: com.example.domain.SavingsFundingMode? = null,
        sourceAccountIdOverride: Long? = null,
        targetAccountIdOverride: Long? = null
    ) {
        viewModelScope.launch {
            val state = dashboard.value
            val route = com.example.domain.SavingsFundingResolver.resolve(
                config = state.prefs.savingsFundingConfig,
                accounts = state.accounts,
                lastUsedAccountId = state.prefs.lastUsedAccountId
            )
            val finalMode = modeOverride ?: route.effectiveMode
            val finalSrc = sourceAccountIdOverride ?: route.sourceAccount?.id
            val finalDst = targetAccountIdOverride ?: route.targetAccount?.id
            val outcome = financeRepo.toggleChallengeStepWithFunding(
                challenge = challenge,
                stepIndex = stepIndex,
                mode = finalMode,
                sourceAccountId = finalSrc,
                targetAccountId = finalDst,
                ledgerId = state.selectedLedger?.id ?: 1L
            )
            val amtLabel = String.format(Locale.US, "%.0f", outcome.stepAmount)
            if (outcome.isNowCompleted) {
                showToast("打卡成功 +¥$amtLabel · ${outcome.flowSummary}")
            } else {
                showToast("已撤销打卡 ¥$amtLabel · ${outcome.flowSummary}")
            }
        }
    }

    fun addCustomChallenge(
        title: String,
        kind: com.example.domain.ChallengePresetKind,
        steps: Int,
        unitAmount: Int
    ) {
        if (title.isBlank() || steps <= 0 || unitAmount <= 0) return
        viewModelScope.launch {
            val amounts = com.example.domain.SavingsChallengeFactory.generateStepAmounts(kind, steps, unitAmount)
            val total = amounts.sum()
            val subtitle = "${kind.label} · 共 ${amounts.size} 格 · 满格可攒 ¥$total"
            financeRepo.addSavingsChallenge(
                SavingsChallengeEntity(
                    title = title.trim(),
                    subtitle = subtitle,
                    templateType = kind.code,
                    totalSteps = amounts.size,
                    completedStepsCsv = "",
                    stepAmountsCsv = amounts.joinToString(","),
                    totalSaved = 0.0
                )
            )
            showToast("已创建存钱挑战「${title.trim()}」")
        }
    }

    fun resetSavingsChallenge(challenge: SavingsChallengeEntity) {
        viewModelScope.launch {
            financeRepo.resetSavingsChallenge(challenge)
            showToast("已重置「${challenge.title}」打卡进度")
        }
    }

    fun deleteSavingsChallenge(challenge: SavingsChallengeEntity) {
        viewModelScope.launch {
            financeRepo.deleteSavingsChallenge(challenge)
            showToast("已删除挑战「${challenge.title}」")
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
    fun setScreenGesturesEnabled(enabled: Boolean) = viewModelScope.launch {
        secureStore.setScreenGesturesEnabled(enabled)
        showToast(if (enabled) "已开启双指防误滑与 6 种一笔画手势" else "已关闭屏幕自定义手势")
    }
    fun setSmartBlockGamesAndVideo(enabled: Boolean) = viewModelScope.launch {
        secureStore.setSmartBlockGamesAndVideo(enabled)
        showToast(if (enabled) "已开启游戏与视频软件智能防打扰屏蔽" else "已关闭智能游戏/视频屏蔽")
    }
    fun toggleBlockedAppPackage(pkg: String) = viewModelScope.launch {
        secureStore.toggleBlockedAppPackage(pkg)
    }
    fun addCustomBlockedApp(pkg: String) = viewModelScope.launch {
        if (pkg.isBlank()) return@launch
        secureStore.addBlockedAppPackage(pkg)
        showToast("已将「$pkg」加入防打扰屏蔽名单")
    }
    fun setGestureBinding(trigger: GestureTrigger, action: GestureAction) = viewModelScope.launch {
        secureStore.setGestureBinding(trigger, action)
        showToast("「${trigger.title}」已绑定至「${action.label}」")
    }
    fun setEdgeStripConfig(
        enabled: Boolean? = null,
        side: EdgeSide? = null,
        verticalFraction: Float? = null,
        heightDp: Int? = null,
        widthDp: Int? = null,
        longPressCapture: Boolean? = null,
        swipeDownCapture: Boolean? = null,
        volumeKeyMode: VolumeKeyTriggerMode? = null,
        cornerHotzoneMode: CornerHotzoneMode? = null,
        qsTileDirectCapture: Boolean? = null,
        resultMode: GestureCaptureResultMode? = null
    ) = viewModelScope.launch {
        secureStore.setEdgeStripConfig(
            enabled = enabled,
            side = side,
            verticalFraction = verticalFraction,
            heightDp = heightDp,
            widthDp = widthDp,
            longPressCapture = longPressCapture,
            swipeDownCapture = swipeDownCapture,
            volumeKeyMode = volumeKeyMode,
            cornerHotzoneMode = cornerHotzoneMode,
            qsTileDirectCapture = qsTileDirectCapture,
            resultMode = resultMode
        )
        when {
            enabled == true -> showToast("已开启侧边防冲突隐形补记条（下滑/向内轻滑/长按原地补记）")
            enabled == false -> showToast("已关闭跨应用侧边补记条")
            side != null -> showToast("热区已切换至${side.label}，边缘将高亮预览位置")
            swipeDownCapture != null -> showToast(
                if (swipeDownCapture) "已开启侧边轻滑（下滑/向内滑）直接原地补记" else "已关闭侧边滑动补记"
            )
            longPressCapture != null -> showToast(
                if (longPressCapture) "已开启长按侧边热区原地补记" else "已关闭长按侧边热区补记"
            )
            volumeKeyMode != null -> showToast("实体音量键触发已设为「${volumeKeyMode.label}」")
            qsTileDirectCapture != null -> showToast(
                if (qsTileDirectCapture) "快捷磁贴点击将直接原地识别当前页" else "快捷磁贴点击将呼出自由手势画板"
            )
            resultMode != null -> showToast("补记入账方式已设为「${resultMode.label}」")
        }
    }
    fun setReceiptCloudVisionFallback(enabled: Boolean) = viewModelScope.launch {
        secureStore.setReceiptCloudVisionFallbackEnabled(enabled)
        showToast(
            if (enabled) "已开启小票低置信度自动升级云端视觉识别"
            else "已关闭云端视觉兜底，小票仅使用本地离线识别"
        )
    }
    fun setApilotCustomPackageName(packageName: String) = viewModelScope.launch {
        val clean = packageName.trim()
        secureStore.setApilotCustomPackageName(clean)
        showToast(
            if (clean.isNotBlank()) "已保存自定义 Apilot 包名：$clean"
            else "已恢复自动探测 Apilot 包名"
        )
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

    @Volatile
    private var activeCloudUid: String? = null

    @Volatile
    private var isAppInForeground: Boolean = true

    // --- Optional Firebase Cloud Sync (Strictly Gated Behind Authenticated UID) ---
    fun bindAuthenticatedCloudObserver(uid: String?) {
        activeCloudUid = uid?.takeIf { it.isNotBlank() }
        cloudObserveJob?.cancel()
        cloudObserveJob = null
        val targetUid = activeCloudUid
        if (targetUid == null) {
            _cloudLiveStatus.value = CloudLiveStatus.LocalOnly
            return
        }
        if (!isAppInForeground) return
        cloudObserveJob = viewModelScope.launch {
            cloudSyncRepo.observeRemoteTransactionCount(targetUid).collect { status ->
                _cloudLiveStatus.value = status
            }
        }
    }

    /**
     * Deep battery guard called from MainActivity.onStop():
     * pauses Firestore live socket observer & releases idle native ONNX sessions while backgrounded.
     */
    fun onAppBackgrounded() {
        isAppInForeground = false
        cloudObserveJob?.cancel()
        cloudObserveJob = null
        com.example.ai.PpOcrOnnxEngine.releaseAllSessions()
    }

    /**
     * Called from MainActivity.onStart() to restore Firestore live observer cleanly.
     */
    fun onAppForegrounded() {
        val wasBg = !isAppInForeground
        isAppInForeground = true
        val uid = activeCloudUid
        if (wasBg && uid != null && cloudObserveJob == null) {
            bindAuthenticatedCloudObserver(uid)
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

    // --- AI Engine, Custom Categories, Tags & Self-Learning Memory ---
    fun setRuleFirstEnabled(enabled: Boolean) = viewModelScope.launch {
        secureStore.setRuleFirstEnabled(enabled)
        showToast(if (enabled) "已开启规则优先 · 常见语句与小票毫秒秒出" else "已关闭规则优先 · 所有输入将直连所选 AI 引擎")
    }

    fun createCustomCategory(name: String, type: String, iconKey: String, colorHex: Long) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val spec = CustomCategorySpec(
                id = "custom_${UUID.randomUUID().toString().take(8)}",
                name = clean,
                type = if (type == "INCOME") "INCOME" else "EXPENSE",
                iconKey = iconKey,
                colorHex = colorHex
            )
            secureStore.saveCustomCategory(spec)
            showToast("已新增自定义分类「$clean」")
        }
    }

    fun deleteCustomCategory(categoryId: String) = viewModelScope.launch {
        secureStore.deleteCustomCategory(categoryId)
        showToast("已删除自定义分类")
    }

    fun addCustomTags(tags: List<String>) = viewModelScope.launch {
        secureStore.addCustomTags(tags)
    }

    fun deleteLearnedRule(patternKey: String) = viewModelScope.launch {
        secureStore.deleteLearnedRule(patternKey)
        showToast("已移除纠错记忆「$patternKey」")
    }

    fun clearAllLearnedRules() = viewModelScope.launch {
        secureStore.clearAllLearnedRules()
        showToast("已清空全部自学习纠错记忆")
    }

    // --- Visual Local Rule Studio & Live 0ms Preview ---
    fun previewLocalRules(rawText: String): RuleTraceReport {
        val state = dashboard.value
        val prefs = state.prefs
        return LocalRuleEngine.evaluateWithTrace(
            rawInput = rawText,
            customRules = prefs.customRules,
            learnedRules = prefs.learnedRules,
            knownAccountNames = state.accounts.map { it.name },
            knownTags = state.allKnownTags
        )
    }

    fun saveCustomRule(rule: CustomLocalRule) = viewModelScope.launch {
        if (rule.name.isBlank() || rule.keywords.isEmpty()) {
            showToast("请填写规则名称与至少一个关键词", isWarning = true)
            return@launch
        }
        if (rule.matchMode == com.example.ai.RuleMatchMode.REGEX && !LocalRuleEngine.isSafeCustomRegex(rule.keywords.first())) {
            showToast("正则表达式语法无效或存在回溯风险，请简化后再试", isWarning = true)
            return@launch
        }
        secureStore.saveCustomRule(rule)
        showToast("已保存本地规则「${rule.name}」（立即生效）")
    }

    fun toggleCustomRule(ruleId: String, enabled: Boolean) = viewModelScope.launch {
        secureStore.toggleCustomRule(ruleId, enabled)
    }

    fun deleteCustomRule(ruleId: String) = viewModelScope.launch {
        secureStore.deleteCustomRule(ruleId)
        showToast("已删除该本地规则")
    }

    fun promoteLearnedRule(learned: LearnedCorrectionRule) = viewModelScope.launch {
        val promoted = LocalRuleEngine.promoteLearnedToCustomRule(learned)
        secureStore.saveCustomRule(promoted)
        showToast("已将「${learned.pattern}」转正为固定高优规则")
    }

    fun exportCustomRulesJson(): String = LocalRuleEngine.serializeCustomRules(dashboard.value.prefs.customRules)

    fun importCustomRulesJson(rawJson: String) = viewModelScope.launch {
        val count = secureStore.importCustomRulesJson(rawJson)
        if (count > 0) {
            showToast("已成功导入 $count 条本地规则并实时编译生效")
        } else {
            showToast("未解析到有效的光羽规则包 JSON", isWarning = true)
        }
    }

    fun setScenarioRouting(scenario: AiScenario, profileId: String) = viewModelScope.launch {
        secureStore.setScenarioRouting(scenario, profileId)
        val cloudModelRoute = ApiProfile.extractCloudModelRoute(profileId)
        val displayLabel = when {
            profileId == ApiProfile.MLKIT_OFFLINE_OCR_ID ->
                "离线本地 OCR (${dashboard.value.prefs.localOcrTuning.engineMode.shortLabel})"
            ApiProfile.extractLocalModelId(profileId) != null -> {
                val modelId = ApiProfile.extractLocalModelId(profileId)!!
                val name = LocalModelStoreManager.CATALOG.firstOrNull { it.id == modelId }?.name ?: modelId
                "端侧 · $name"
            }
            profileId == ApiProfile.CLOUD_POOL_ROUTE_ID -> "云端多模型轮询/顺延池"
            cloudModelRoute != null -> {
                val (providerId, modelId) = cloudModelRoute
                val providerName = dashboard.value.prefs.apiProfiles.firstOrNull { it.id == providerId }?.name ?: "云端服务商"
                "$providerName · $modelId"
            }
            else -> dashboard.value.prefs.apiProfiles.firstOrNull { it.id == profileId }?.name ?: "已更新"
        }
        showToast("已将「${scenario.displayName}」路由至 $displayLabel")
    }

    fun updateCloudModelPool(config: com.example.ai.CloudModelPoolConfig) = viewModelScope.launch {
        secureStore.saveCloudModelPool(config)
    }

    fun applyCloudPoolToAllScenarios() = viewModelScope.launch {
        val pool = dashboard.value.prefs.cloudModelPool
        if (pool.routeIds.isEmpty()) {
            showToast("请先向多模型池添加至少 1 个云端模型", isWarning = true)
            return@launch
        }
        if (!pool.enabled) {
            secureStore.saveCloudModelPool(pool.copy(enabled = true))
        }
        AiScenario.entries.forEach { scenario ->
            secureStore.setScenarioRouting(scenario, ApiProfile.CLOUD_POOL_ROUTE_ID)
        }
        showToast("已为全部 AI 场景启用云端多模型${pool.strategy.label}（${pool.routeIds.size} 个模型）")
    }

    fun updateLocalOcrTuning(config: com.example.ai.LocalOcrTuningConfig) = viewModelScope.launch {
        val norm = config.normalized()
        if (norm.engineMode == com.example.ai.LocalOcrEngineMode.PP_OCR_V4 &&
            !com.example.ai.PpOcrModelManager.isV4Installed(getApplication())
        ) {
            showToast("请先下载 PP-OCRv4 轻快模型包（约 15.6 MB）后再切换", isWarning = true)
            return@launch
        }
        com.example.ai.PpOcrOnnxEngine.updateConfig(norm)
        secureStore.saveLocalOcrTuning(norm)
    }

    fun resetLocalOcrTuning() = viewModelScope.launch {
        val currentMode = dashboard.value.prefs.localOcrTuning.engineMode
        val reset = com.example.ai.LocalOcrTuningConfig(engineMode = currentMode)
        com.example.ai.PpOcrOnnxEngine.updateConfig(reset)
        secureStore.saveLocalOcrTuning(reset)
        showToast("已恢复 ${currentMode.shortLabel} 推荐默认调优参数")
    }

    fun downloadPpOcrV4Models() = viewModelScope.launch {
        val source = modelStoreState.value.selectedSource
        val ok = com.example.ai.PpOcrModelManager.downloadV4Models(getApplication(), source)
        if (ok) {
            showToast("PP-OCRv4 轻快离线模型已下载就绪，可随时切换或实图对比")
        } else {
            val err = ppOcrV4State.value.error ?: "下载失败"
            showToast("PP-OCRv4 下载未完成：$err", isWarning = true)
        }
    }

    fun deletePpOcrV4Models() = viewModelScope.launch {
        com.example.ai.PpOcrModelManager.deleteV4Models(getApplication())
        val cur = dashboard.value.prefs.localOcrTuning
        if (cur.engineMode == com.example.ai.LocalOcrEngineMode.PP_OCR_V4) {
            val fallback = cur.copy(engineMode = com.example.ai.LocalOcrEngineMode.PP_OCR_V5)
            com.example.ai.PpOcrOnnxEngine.updateConfig(fallback)
            secureStore.saveLocalOcrTuning(fallback)
        }
        showToast("已清理 PP-OCRv4 模型文件，当前使用内置 PP-OCRv5")
    }

    fun runOcrTuningBenchmark(uri: Uri, compareAll: Boolean) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        if (_ocrBenchmarkRunning.value) return@launch
        _ocrBenchmarkRunning.value = true
        try {
            val ctx = getApplication<Application>()
            val bitmap = decodeUriToBitmapForOcr(ctx, uri)
            if (bitmap == null) {
                showToast("无法读取所选截图，请重试", isWarning = true)
                return@launch
            }
            try {
                val tuning = dashboard.value.prefs.localOcrTuning.normalized()
                com.example.ai.PpOcrOnnxEngine.initialize(ctx, tuning)
                val modes = if (compareAll) {
                    buildList {
                        add(com.example.ai.LocalOcrEngineMode.PP_OCR_V5)
                        if (com.example.ai.PpOcrModelManager.isV4Installed(ctx)) {
                            add(com.example.ai.LocalOcrEngineMode.PP_OCR_V4)
                        }
                        add(com.example.ai.LocalOcrEngineMode.ML_KIT_V2)
                    }
                } else {
                    listOf(tuning.engineMode)
                }
                val results = mutableListOf<com.example.ai.OcrBenchmarkRun>()
                for (mode in modes) {
                    results.add(com.example.ai.PpOcrOnnxEngine.runBenchmark(bitmap, mode, tuning))
                    _ocrBenchmarkRuns.value = results.toList()
                }
            } finally {
                if (!bitmap.isRecycled) runCatching { bitmap.recycle() }
            }
        } catch (e: Exception) {
            showToast("OCR 实图对比失败：${e.message ?: "未知错误"}", isWarning = true)
        } finally {
            _ocrBenchmarkRunning.value = false
        }
    }

    fun clearOcrBenchmarkRuns() {
        _ocrBenchmarkRuns.value = emptyList()
    }

    private fun decodeUriToBitmapForOcr(context: android.content.Context, uri: Uri): android.graphics.Bitmap? {
        return runCatching {
            val boundsOpts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val w = boundsOpts.outWidth.coerceAtLeast(1)
            val h = boundsOpts.outHeight.coerceAtLeast(1)
            var sample = 1
            while ((w / sample) > 2200 || (h / sample) > 4800) {
                sample *= 2
            }
            val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }.getOrNull()
    }

    fun saveCustomProvider(
        id: String?,
        name: String,
        baseUrl: String,
        defaultModel: String,
        models: List<String>,
        visionModels: Set<String>,
        providerType: String,
        rawApiKey: String,
        applyToAllScenarios: Boolean = false
    ) {
        val cleanName = name.trim()
        val cleanUrl = baseUrl.trim()
        val normalizedModels = buildList {
            if (defaultModel.isNotBlank()) add(defaultModel.trim())
            models.forEach { m ->
                val clean = m.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }
        if (cleanName.isBlank() || cleanUrl.isBlank() || normalizedModels.isEmpty()) {
            showToast("请完整填写服务商名称、Base URL 和至少一个模型 ID", isWarning = true)
            return
        }
        if (!com.example.ai.OpenAiCompatibleClient.isSafeHttpBaseUrl(cleanUrl)) {
            showToast("Base URL 必须以 http:// 或 https:// 开头", isWarning = true)
            return
        }
        viewModelScope.launch {
            val finalId = id ?: "custom_${UUID.randomUUID().toString().take(8)}"
            val primaryModel = normalizedModels.first()
            val resolvedVision = visionModels.filter { it in normalizedModels }.toMutableSet().apply {
                normalizedModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
            }
            val existingSource = dashboard.value.prefs.apiProfiles.firstOrNull { it.id == finalId }?.sourceTag
                ?: ApiProfile.SOURCE_LOCAL
            val profile = ApiProfile(
                id = finalId,
                name = cleanName,
                engineType = com.example.ai.AiEngineType.CUSTOM_CLOUD_API,
                baseUrl = cleanUrl,
                modelName = primaryModel,
                models = normalizedModels,
                visionModels = resolvedVision,
                providerType = providerType.ifBlank { com.example.ai.ApilotInteropCodec.inferProviderType(cleanUrl, cleanName) },
                sourceTag = existingSource,
                supportsVision = resolvedVision.isNotEmpty(),
                isBuiltIn = false
            )
            secureStore.saveCustomProfile(profile, rawApiKey.takeIf { it.isNotBlank() })
            if (applyToAllScenarios) {
                val primaryRoute = ApiProfile.cloudModelRouteId(finalId, primaryModel)
                secureStore.setScenarioRouting(AiScenario.ADVISOR, primaryRoute)
                secureStore.setScenarioRouting(AiScenario.BATCH_PARSE, primaryRoute)
                secureStore.setScenarioRouting(AiScenario.AUTO_NOTIFY, primaryRoute)
                val firstVisionModel = normalizedModels.firstOrNull { it in resolvedVision }
                if (firstVisionModel != null) {
                    secureStore.setScenarioRouting(
                        AiScenario.RECEIPT_OCR,
                        ApiProfile.cloudModelRouteId(finalId, firstVisionModel)
                    )
                }
                showToast("已保存「${profile.name}」（${normalizedModels.size} 个模型）并设为默认 AI 引擎")
            } else {
                showToast("已保存云端服务商「${profile.name}」（共挂载 ${normalizedModels.size} 个模型，密钥已加密）")
            }
        }
    }

    fun setProfileDefaultModel(profileId: String, modelId: String) = viewModelScope.launch {
        secureStore.setProfileDefaultModel(profileId, modelId)
        showToast("已切换默认模型为 $modelId")
    }

    suspend fun fetchProviderModels(
        baseUrl: String,
        rawApiKey: String,
        existingProfileId: String? = null
    ): Result<List<String>> = aiRepo.fetchProviderModels(baseUrl, rawApiKey, existingProfileId)

    fun encodeApilotExportJson(selectedIds: List<String>, includeApiKeys: Boolean): String {
        val idSet = selectedIds.toSet()
        val chosen = dashboard.value.prefs.apiProfiles.filter { it.id in idSet }
        if (chosen.isEmpty()) return ""
        return com.example.ai.ApilotInteropCodec.encodeToV2Json(
            profiles = chosen,
            decryptKey = { enc -> secureStore.decryptSecret(enc) },
            includeApiKeys = includeApiKeys,
            sourcePackage = getApplication<Application>().packageName
        )
    }

    fun stageApilotImportFromIntent(
        intent: android.content.Intent?,
        sourceLabel: String,
        defaultSourceTag: String
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                com.example.ai.ApilotAndroidBridge.extractProfilesFromIntent(
                    context = getApplication(),
                    intent = intent,
                    defaultSourceTag = defaultSourceTag
                )
            }
            res.onSuccess { list ->
                _pendingApilotImport.value = com.example.ai.PendingApilotImport(
                    sourceLabel = sourceLabel,
                    profiles = list
                )
            }.onFailure { err ->
                showToast(err.message ?: "无法解析 Apilot 返回数据", isWarning = true)
            }
        }
    }

    fun stageApilotImportFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                com.example.ai.ApilotAndroidBridge.readBoundedUtf8FromUri(getApplication(), uri)
                    .fold(
                        onSuccess = { json -> com.example.ai.ApilotInteropCodec.decodeIncomingJson(json, ApiProfile.SOURCE_APILOT_JSON) },
                        onFailure = { Result.failure(it) }
                    )
            }
            res.onSuccess { list ->
                _pendingApilotImport.value = com.example.ai.PendingApilotImport(
                    sourceLabel = "Apilot JSON 文件",
                    profiles = list
                )
            }.onFailure { err ->
                showToast(err.message ?: "读取 Apilot 配置文件失败", isWarning = true)
            }
        }
    }

    fun stageApilotImportFromJson(rawJson: String, sourceLabel: String = "剪贴板 / JSON 粘贴") {
        val res = com.example.ai.ApilotInteropCodec.decodeIncomingJson(rawJson, ApiProfile.SOURCE_APILOT_JSON)
        res.onSuccess { list ->
            _pendingApilotImport.value = com.example.ai.PendingApilotImport(
                sourceLabel = sourceLabel,
                profiles = list
            )
        }.onFailure { err ->
            showToast(err.message ?: "JSON 解析失败", isWarning = true)
        }
    }

    fun confirmPendingApilotImport(
        reviewed: List<com.example.ai.ApilotTransferProfile>,
        mergeByBaseUrl: Boolean
    ) {
        viewModelScope.launch {
            val (added, updated) = secureStore.importApilotProfiles(reviewed, mergeByBaseUrl)
            _pendingApilotImport.value = null
            when {
                added > 0 && updated > 0 -> showToast("已导入 $added 个新服务商，并合并更新 $updated 个服务商的模型列表")
                added > 0 -> showToast("已从 Apilot 成功导入 $added 个云端服务商（密钥已本地加密）")
                updated > 0 -> showToast("已合并更新 $updated 个现有服务商的模型与配置")
                else -> showToast("未选择需要导入的服务商", isWarning = true)
            }
        }
    }

    fun dismissPendingApilotImport() {
        _pendingApilotImport.value = null
    }

    fun deleteCustomApiProfile(profileId: String) = viewModelScope.launch {
        secureStore.deleteCustomProfile(profileId)
        showToast("已删除该云端服务商")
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

    // --- AI Advisor Multi-Session & Persistent Context ---
    private fun sortAdvisorSessions(list: List<AdvisorChatSession>): List<AdvisorChatSession> =
        list.sortedWith(
            compareByDescending<AdvisorChatSession> { it.pinned }
                .thenByDescending { it.updatedAt }
        ).take(AdvisorChatSession.MAX_SESSIONS)

    private fun persistAdvisorStateAsync(activeId: String, sessions: List<AdvisorChatSession>) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            secureStore.saveAdvisorSessionsBundle(activeId, sessions)
        }
    }

    fun startNewAdvisorSession() {
        advisorJob?.cancel()
        val now = System.currentTimeMillis()
        val current = _aiState.value
        val existingEmpty = current.advisorSessions.firstOrNull { it.messages.isEmpty() && !it.pinned }
        if (existingEmpty != null) {
            val updatedList = sortAdvisorSessions(
                current.advisorSessions.map {
                    if (it.id == existingEmpty.id) it.copy(updatedAt = now, scope = current.advisorContextScope) else it
                }
            )
            _aiState.update {
                it.copy(
                    advisorSessions = updatedList,
                    activeAdvisorSessionId = existingEmpty.id,
                    messages = emptyList(),
                    isAdvisorStreaming = false,
                    advisorError = null
                )
            }
            persistAdvisorStateAsync(existingEmpty.id, updatedList)
            showToast("已开启新对话")
            return
        }
        val fresh = AdvisorChatSession(
            id = UUID.randomUUID().toString(),
            title = AdvisorChatSession.DEFAULT_TITLE,
            createdAt = now,
            updatedAt = now,
            scope = current.advisorContextScope,
            messages = emptyList()
        )
        val updatedList = sortAdvisorSessions(listOf(fresh) + current.advisorSessions)
        _aiState.update {
            it.copy(
                advisorSessions = updatedList,
                activeAdvisorSessionId = fresh.id,
                messages = emptyList(),
                isAdvisorStreaming = false,
                advisorError = null
            )
        }
        persistAdvisorStateAsync(fresh.id, updatedList)
        showToast("已开启新对话")
    }

    fun selectAdvisorSession(sessionId: String) {
        val target = _aiState.value.advisorSessions.firstOrNull { it.id == sessionId } ?: return
        advisorJob?.cancel()
        _aiState.update {
            it.copy(
                activeAdvisorSessionId = target.id,
                advisorContextScope = target.scope,
                messages = target.messages,
                isAdvisorStreaming = false,
                advisorError = null
            )
        }
        persistAdvisorStateAsync(target.id, _aiState.value.advisorSessions)
    }

    fun renameAdvisorSession(sessionId: String, newTitle: String) {
        val clean = newTitle.trim().take(28)
        if (clean.isBlank()) return
        val updated = _aiState.value.advisorSessions.map {
            if (it.id == sessionId) it.copy(title = clean, updatedAt = System.currentTimeMillis()) else it
        }
        val sorted = sortAdvisorSessions(updated)
        _aiState.update { it.copy(advisorSessions = sorted) }
        persistAdvisorStateAsync(_aiState.value.activeAdvisorSessionId, sorted)
        showToast("会话名称已更新")
    }

    fun togglePinAdvisorSession(sessionId: String) {
        val updated = _aiState.value.advisorSessions.map {
            if (it.id == sessionId) it.copy(pinned = !it.pinned) else it
        }
        val sorted = sortAdvisorSessions(updated)
        _aiState.update { it.copy(advisorSessions = sorted) }
        persistAdvisorStateAsync(_aiState.value.activeAdvisorSessionId, sorted)
    }

    fun deleteAdvisorSession(sessionId: String) {
        val current = _aiState.value
        if (current.activeAdvisorSessionId == sessionId) {
            advisorJob?.cancel()
        }
        val remaining = current.advisorSessions.filterNot { it.id == sessionId }
        val nextActive = if (current.activeAdvisorSessionId == sessionId) {
            remaining.firstOrNull()
        } else {
            remaining.firstOrNull { it.id == current.activeAdvisorSessionId } ?: remaining.firstOrNull()
        }
        _aiState.update {
            it.copy(
                advisorSessions = remaining,
                activeAdvisorSessionId = nextActive?.id.orEmpty(),
                advisorContextScope = nextActive?.scope ?: it.advisorContextScope,
                messages = nextActive?.messages ?: emptyList(),
                isAdvisorStreaming = false,
                advisorError = null
            )
        }
        persistAdvisorStateAsync(nextActive?.id.orEmpty(), remaining)
        showToast("已删除该会话")
    }

    fun clearAllAdvisorSessions() {
        advisorJob?.cancel()
        _aiState.update {
            it.copy(
                advisorSessions = emptyList(),
                activeAdvisorSessionId = "",
                messages = emptyList(),
                isAdvisorStreaming = false,
                advisorError = null
            )
        }
        persistAdvisorStateAsync("", emptyList())
        showToast("已清空全部历史会话")
    }

    fun pinAdvisorCloudModel(routeId: String?) {
        val clean = routeId?.trim()?.takeIf {
            it.isNotBlank() && it != com.example.ai.ApiProfile.CLOUD_POOL_ROUTE_ID
        }
        secureStore.savePinnedAdvisorRouteId(clean)
        _aiState.update {
            it.copy(
                pinnedAdvisorRouteId = clean,
                advisorLocalRuleMode = if (clean != null) false else it.advisorLocalRuleMode,
                advisorError = null
            )
        }
        if (clean != null) {
            val label = com.example.ui.components.resolveRouteDisplayInfo(clean, dashboard.value.prefs).modelLabel
            showToast("已固定云端模型「$label」· 多轮对话不再轮换")
        } else {
            showToast("已解除模型固定，恢复按场景路由")
        }
    }

    fun setAdvisorContextScope(scope: AdvisorContextScope) {
        val current = _aiState.value
        val activeId = current.activeAdvisorSessionId
        val updated = if (activeId.isNotBlank()) {
            current.advisorSessions.map {
                if (it.id == activeId) it.copy(scope = scope) else it
            }
        } else current.advisorSessions
        _aiState.update { it.copy(advisorContextScope = scope, advisorSessions = updated) }
        if (updated.isNotEmpty()) {
            persistAdvisorStateAsync(activeId, updated)
        }
    }

    fun toggleAdvisorLocalRuleMode(enabled: Boolean? = null) {
        val next = enabled ?: !_aiState.value.advisorLocalRuleMode
        _aiState.update { it.copy(advisorLocalRuleMode = next, advisorError = null) }
        showToast(if (next) "已切至「极速本地规则」· 0ms 离线直出表格分析" else "已切回 AI 云端/本地模型深度对话")
    }

    fun stopAdvisorStreaming() {
        if (!_aiState.value.isAdvisorStreaming) return
        advisorJob?.cancel()
        val now = System.currentTimeMillis()
        var persistedActiveId = ""
        var persistedSessions: List<AdvisorChatSession> = emptyList()
        _aiState.update { ui ->
            val cleanedMsgs = ui.messages.filterNot { !it.isUser && it.text.isBlank() }
            val updatedSessions = ui.advisorSessions.map { s ->
                if (s.id == ui.activeAdvisorSessionId) s.copy(messages = cleanedMsgs, updatedAt = now) else s
            }
            persistedActiveId = ui.activeAdvisorSessionId
            persistedSessions = sortAdvisorSessions(updatedSessions)
            ui.copy(
                isAdvisorStreaming = false,
                messages = cleanedMsgs,
                advisorSessions = persistedSessions
            )
        }
        persistAdvisorStateAsync(persistedActiveId, persistedSessions)
        showToast("已停止生成")
    }

    fun regenerateLastAdvisorReply() {
        val current = _aiState.value
        if (current.isAdvisorStreaming || current.messages.isEmpty()) return
        val lastUserIdx = current.messages.indexOfLast { it.isUser }
        if (lastUserIdx < 0) return
        val lastPrompt = current.messages[lastUserIdx].text
        val trimmedBeforeLastUser = current.messages.take(lastUserIdx)
        val activeId = current.activeAdvisorSessionId
        val updatedSessions = current.advisorSessions.map { s ->
            if (s.id == activeId) s.copy(messages = trimmedBeforeLastUser) else s
        }
        _aiState.update {
            it.copy(
                messages = trimmedBeforeLastUser,
                advisorSessions = updatedSessions,
                advisorError = null
            )
        }
        sendAdvisorPrompt(lastPrompt)
    }

    fun sendAdvisorPrompt(prompt: String) {
        val clean = prompt.trim()
        if (clean.isBlank() || _aiState.value.isAdvisorStreaming) return
        advisorJob?.cancel()

        val now = System.currentTimeMillis()
        val snapshot = _aiState.value
        val existingSession = snapshot.advisorSessions.firstOrNull { it.id == snapshot.activeAdvisorSessionId }
        val priorHistory = existingSession?.messages ?: snapshot.messages
        val targetSessionId = existingSession?.id ?: UUID.randomUUID().toString()
        val targetScope = existingSession?.scope ?: snapshot.advisorContextScope

        val userMsg = AiChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = clean,
            timestamp = now
        )
        val replyId = UUID.randomUUID().toString()
        val placeholderReply = AiChatMessage(
            id = replyId,
            isUser = false,
            text = "",
            timestamp = now + 1L
        )
        val newMessages = (priorHistory + userMsg + placeholderReply)
            .takeLast(AdvisorChatSession.MAX_MESSAGES_PER_SESSION)

        val updatedSession = if (existingSession != null) {
            val resolvedTitle = if (
                existingSession.title == AdvisorChatSession.DEFAULT_TITLE ||
                existingSession.messages.isEmpty()
            ) AdvisorChatSession.autoTitleFromPrompt(clean) else existingSession.title
            existingSession.copy(
                title = resolvedTitle,
                updatedAt = now,
                scope = targetScope,
                messages = newMessages
            )
        } else {
            AdvisorChatSession(
                id = targetSessionId,
                title = AdvisorChatSession.autoTitleFromPrompt(clean),
                createdAt = now,
                updatedAt = now,
                scope = targetScope,
                messages = newMessages
            )
        }

        val nextSessions = sortAdvisorSessions(
            listOf(updatedSession) + snapshot.advisorSessions.filterNot { it.id == targetSessionId }
        )

        _aiState.update {
            it.copy(
                advisorSessions = nextSessions,
                activeAdvisorSessionId = targetSessionId,
                advisorContextScope = targetScope,
                messages = newMessages,
                isAdvisorStreaming = true,
                advisorError = null
            )
        }
        persistAdvisorStateAsync(targetSessionId, nextSessions)

        val state = dashboard.value

        // Fast 0ms deterministic local financial analyst mode (no remote API call)
        if (snapshot.advisorLocalRuleMode) {
            val localReply = com.example.ai.LocalFinancialAdvisorEngine.generateReply(
                userPrompt = clean,
                state = state,
                scope = targetScope
            )
            val finishedAt = System.currentTimeMillis()
            var sessionsToSave: List<AdvisorChatSession> = emptyList()
            _aiState.update { ui ->
                val finalMsgs = ui.messages.map { msg ->
                    if (msg.id == replyId) msg.copy(
                        text = localReply,
                        engineLabel = "本地智能规则引擎 · 0ms 离线直出",
                        isPlaceholderSample = false
                    ) else msg
                }
                sessionsToSave = sortAdvisorSessions(
                    ui.advisorSessions.map { s ->
                        if (s.id == targetSessionId) s.copy(
                            messages = finalMsgs,
                            updatedAt = finishedAt
                        ) else s
                    }
                )
                ui.copy(
                    isAdvisorStreaming = false,
                    messages = finalMsgs,
                    advisorSessions = sessionsToSave,
                    advisorError = null
                )
            }
            persistAdvisorStateAsync(targetSessionId, sessionsToSave)
            return
        }

        val summary = buildLedgerSummaryContext(state, targetScope)
        val pinnedRouteId = snapshot.pinnedAdvisorRouteId?.takeIf { it.isNotBlank() }
        val effectivePrefs = if (pinnedRouteId != null) {
            state.prefs.copy(
                routing = state.prefs.routing.copy(advisorProfileId = pinnedRouteId)
            )
        } else {
            state.prefs
        }

        advisorJob = viewModelScope.launch {
            val sb = StringBuilder()
            try {
                aiRepo.streamFinancialAdvice(
                    userPrompt = clean,
                    ledgerSummaryContext = summary,
                    prefs = effectivePrefs,
                    history = priorHistory
                ).collect { event ->
                    when (event) {
                        is AdvisorStreamEvent.Chunk -> {
                            sb.append(event.delta)
                            _aiState.update { ui ->
                                val liveMsgs = ui.messages.map { msg ->
                                    if (msg.id == replyId) msg.copy(
                                        text = sb.toString(),
                                        engineLabel = event.engineLabel,
                                        isPlaceholderSample = event.isPlaceholderSample
                                    ) else msg
                                }
                                ui.copy(
                                    messages = liveMsgs,
                                    advisorSessions = ui.advisorSessions.map { s ->
                                        if (s.id == targetSessionId) s.copy(messages = liveMsgs) else s
                                    }
                                )
                            }
                        }
                        is AdvisorStreamEvent.Done -> {
                            val finishedAt = System.currentTimeMillis()
                            var sessionsToSave: List<AdvisorChatSession> = emptyList()
                            _aiState.update { ui ->
                                val finalMsgs = ui.messages.map { msg ->
                                    if (msg.id == replyId) msg.copy(
                                        engineLabel = event.engineLabel,
                                        isPlaceholderSample = event.isPlaceholderSample
                                    ) else msg
                                }
                                sessionsToSave = sortAdvisorSessions(
                                    ui.advisorSessions.map { s ->
                                        if (s.id == targetSessionId) s.copy(
                                            messages = finalMsgs,
                                            updatedAt = finishedAt
                                        ) else s
                                    }
                                )
                                ui.copy(
                                    isAdvisorStreaming = false,
                                    messages = finalMsgs,
                                    advisorSessions = sessionsToSave
                                )
                            }
                            persistAdvisorStateAsync(targetSessionId, sessionsToSave)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                var sessionsToSave: List<AdvisorChatSession> = emptyList()
                _aiState.update { ui ->
                    val cleanedMsgs = ui.messages.filterNot { it.id == replyId && it.text.isBlank() }
                    sessionsToSave = sortAdvisorSessions(
                        ui.advisorSessions.map { s ->
                            if (s.id == targetSessionId) s.copy(messages = cleanedMsgs) else s
                        }
                    )
                    ui.copy(
                        isAdvisorStreaming = false,
                        advisorError = e.localizedMessage ?: "AI 财务分析请求失败，请检查 API 方案设置",
                        messages = cleanedMsgs,
                        advisorSessions = sessionsToSave
                    )
                }
                persistAdvisorStateAsync(targetSessionId, sessionsToSave)
            }
        }
    }

    fun clearAdvisorChat() {
        advisorJob?.cancel()
        val current = _aiState.value
        val activeId = current.activeAdvisorSessionId
        val updated = current.advisorSessions.map { s ->
            if (s.id == activeId) s.copy(
                title = AdvisorChatSession.DEFAULT_TITLE,
                messages = emptyList(),
                updatedAt = System.currentTimeMillis()
            ) else s
        }
        _aiState.update {
            it.copy(
                messages = emptyList(),
                advisorSessions = updated,
                isAdvisorStreaming = false,
                advisorError = null
            )
        }
        if (updated.isNotEmpty()) {
            persistAdvisorStateAsync(activeId, updated)
        }
    }

    fun cancelActiveParse() {
        parseRequestSeq.incrementAndGet()
        activeParseJob?.cancel()
        activeParseJob = null
        _aiState.update {
            it.copy(
                isParsing = false,
                parseStartedAtMs = 0L,
                parseEngineHint = "",
                parseModeLabel = "",
                parseError = null
            )
        }
        showToast("已取消本次识别")
    }

    fun parseNaturalLanguageLocalOnly(text: String) {
        parseNaturalLanguage(text = text, forceAi = false, localOnly = true)
    }

    fun parseNaturalLanguage(text: String, forceAi: Boolean = false, localOnly: Boolean = false) {
        val clean = text.trim()
        if (clean.isBlank()) {
            showToast("请先输入一句话，例如：微信花了35买瑞幸", isWarning = true)
            return
        }
        // Supersede any hung or stale prior parse so tapping AI Parse ALWAYS responds immediately.
        activeParseJob?.cancel()
        val reqId = parseRequestSeq.incrementAndGet()
        val state = dashboard.value
        val engineHint = if (localOnly) {
            "本机极速中文引擎"
        } else {
            state.activeRouteLabel(AiScenario.BATCH_PARSE)
        }
        val modeLabel = if (localOnly) "LOCAL" else "AI"
        val startedAt = System.currentTimeMillis()
        _aiState.update {
            it.copy(
                isParsing = true,
                parseStartedAtMs = startedAt,
                parseEngineHint = engineHint,
                parseModeLabel = modeLabel,
                parseResult = null,
                parseError = null
            )
        }

        activeParseJob = viewModelScope.launch {
            try {
                val timedRes = withTimeoutOrNull(35_000L) {
                    aiRepo.parseNaturalLanguageBatch(
                        text = clean,
                        prefs = state.prefs,
                        forceAi = forceAi,
                        knownAccountNames = state.accounts.map { it.name },
                        knownTags = state.allKnownTags,
                        localOnly = localOnly
                    )
                }
                val res = timedRes ?: run {
                    val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val fallbackDrafts = LocalNlpParser.parseBatchParagraph(
                        rawInput = clean,
                        learnedRules = state.prefs.learnedRules,
                        customRules = state.prefs.customRules,
                        knownAccountNames = state.accounts.map { it.name },
                        knownTags = state.allKnownTags
                    )
                    AiParseResult(
                        drafts = fallbackDrafts,
                        engineLabel = "本机极速兜底（AI 超时自动接管）",
                        infoBanner = "当前所选 AI 模型超过 35 秒未返回，已自动切换本机中文规则引擎完成拆解，可检查网络或更换模型线路。",
                        usedRuleFirst = true,
                        elapsedMs = elapsed,
                        rawSourceText = clean
                    )
                }

                if (reqId != parseRequestSeq.get()) return@launch

                if (!_quickEntryVisible.value && res.drafts.isNotEmpty()) {
                    val savedCount = saveDraftsToReviewQueue(res.drafts, "AI 后台识别（${res.engineLabel.take(12)}）")
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = null,
                            parseError = null
                        )
                    }
                    if (savedCount > 0) {
                        showToast("后台识别已完成：$savedCount 笔账单已进入顶部待审队列，可一键通过")
                    }
                    return@launch
                }
                if (res.drafts.isEmpty()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = res,
                            parseError = "未识别到明确金额，试试写明数字如「微信花了35买瑞幸 #下午茶，微信收入200副业」"
                        )
                    }
                } else {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = res,
                            parseError = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                if (reqId == parseRequestSeq.get()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = ""
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                if (reqId == parseRequestSeq.get()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseError = e.localizedMessage ?: "解析失败，请检查所选 AI 方案配置"
                        )
                    }
                }
            }
        }
    }

    fun parseReceiptUri(
        uri: Uri,
        captionHint: String = "",
        forceAi: Boolean = false,
        mode: com.example.ai.ReceiptRecognitionMode = com.example.ai.ReceiptRecognitionMode.CONFIGURED_ROUTE
    ) {
        parseReceiptUris(listOf(uri), captionHint, forceAi, mode)
    }

    fun parseReceiptUris(
        uris: List<Uri>,
        captionHint: String = "",
        forceAi: Boolean = false,
        mode: com.example.ai.ReceiptRecognitionMode = com.example.ai.ReceiptRecognitionMode.CONFIGURED_ROUTE
    ) {
        if (uris.isEmpty()) {
            showToast("请先选择小票或支付截图", isWarning = true)
            return
        }
        activeParseJob?.cancel()
        val reqId = parseRequestSeq.incrementAndGet()
        val state = dashboard.value
        val engineHint = when (mode) {
            com.example.ai.ReceiptRecognitionMode.FAST_OFFLINE -> "极速离线 OCR"
            com.example.ai.ReceiptRecognitionMode.CLOUD_VISION -> "云端视觉精析"
            com.example.ai.ReceiptRecognitionMode.CONFIGURED_ROUTE -> state.activeRouteLabel(AiScenario.RECEIPT_OCR)
        }
        val startMs = System.currentTimeMillis()
        _aiState.update {
            it.copy(
                isParsing = true,
                parseStartedAtMs = startMs,
                parseEngineHint = "$engineHint（${uris.size}张图）",
                parseModeLabel = "OCR",
                parseResult = null,
                parseError = null
            )
        }
        activeParseJob = viewModelScope.launch {
            try {
                val allDrafts = mutableListOf<ParsedTransactionDraft>()
                var lastEngineLabel = ""
                var lastBanner: String? = null
                var anyRuleFirst = false
                val rawSources = mutableListOf<String>()

                val perImageTimeoutMs = 45_000L
                val totalTimeoutMs = (perImageTimeoutMs * uris.size).coerceAtMost(180_000L)
                val completed = withTimeoutOrNull(totalTimeoutMs) {
                    for (uri in uris) {
                        val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
                        val res = try {
                            aiRepo.parseReceiptImage(bitmap, captionHint, dashboard.value.prefs, forceAi = forceAi, mode = mode)
                        } finally {
                            runCatching { if (!bitmap.isRecycled) bitmap.recycle() }
                        }
                        allDrafts.addAll(res.drafts)
                        if (res.engineLabel.isNotBlank()) lastEngineLabel = res.engineLabel
                        if (!res.infoBanner.isNullOrBlank()) lastBanner = res.infoBanner
                        if (res.usedRuleFirst) anyRuleFirst = true
                        if (res.rawSourceText.isNotBlank()) rawSources.add(res.rawSourceText)
                    }
                    true
                }

                if (reqId != parseRequestSeq.get()) return@launch

                if (completed == null && allDrafts.isEmpty()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseError = "识图响应超时，请切换离线 OCR 或检查网络后重试"
                        )
                    }
                    return@launch
                }

                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val merged = AiParseResult(
                    drafts = allDrafts,
                    engineLabel = if (uris.size > 1) "$lastEngineLabel · 共${uris.size}张" else lastEngineLabel,
                    infoBanner = if (completed == null) "部分图片识图超时，已展示已完成的 ${allDrafts.size} 笔结果。" else lastBanner,
                    usedRuleFirst = anyRuleFirst,
                    elapsedMs = elapsed,
                    rawSourceText = rawSources.joinToString("\n")
                )

                if (!_quickEntryVisible.value && merged.drafts.isNotEmpty()) {
                    val savedCount = saveDraftsToReviewQueue(merged.drafts, "后台批量识图")
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = null,
                            parseError = null
                        )
                    }
                    if (savedCount > 0) {
                        showToast("后台小票识图已完成：$savedCount 笔已加入顶部待审队列")
                    }
                    return@launch
                }
                if (merged.drafts.isEmpty()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = merged,
                            parseError = "未在所选图片中识别出明确实付金额，可点「改用 AI 重析」或更换清晰截图"
                        )
                    }
                } else {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseResult = merged,
                            parseError = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                if (reqId == parseRequestSeq.get()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = ""
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                if (reqId == parseRequestSeq.get()) {
                    _aiState.update {
                        it.copy(
                            isParsing = false,
                            parseStartedAtMs = 0L,
                            parseEngineHint = "",
                            parseModeLabel = "",
                            parseError = e.localizedMessage ?: "小票识别失败"
                        )
                    }
                }
            }
        }
    }

    /**
     * Non-blocking concurrent background queue: does NOT close the sheet or block the user,
     * allowing rapid submission of 2nd, 3rd, Nth text or receipt batches back-to-back!
     */
    fun enqueueBackgroundParseText(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val nextRunning = _backgroundParseRunningCount.value + 1
        showToast("已加入后台队列（当前 $nextRunning 项并行处理中，可继续追加）")
        viewModelScope.launch {
            _backgroundParseRunningCount.update { it + 1 }
            try {
                val state = dashboard.value
                val res = aiRepo.parseNaturalLanguageBatch(
                    text = clean,
                    prefs = state.prefs,
                    forceAi = false,
                    knownAccountNames = state.accounts.map { it.name },
                    knownTags = state.allKnownTags
                )
                val savedCount = saveDraftsToReviewQueue(res.drafts, "AI 后台识别")
                if (savedCount > 0) {
                    showToast("后台识别完成：$savedCount 笔账单已入首页待审区，可一键通过")
                } else {
                    showToast("后台识别未发现明确金额，可重新输入", isWarning = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("后台识别失败：${e.localizedMessage ?: "并发队列繁忙"}", isWarning = true)
            } finally {
                _backgroundParseRunningCount.update { (it - 1).coerceAtLeast(0) }
            }
        }
    }

    fun enqueueBackgroundParseReceipts(uris: List<Uri>, captionHint: String = "") {
        if (uris.isEmpty()) return
        val count = uris.size
        val nextRunning = _backgroundParseRunningCount.value + 1
        showToast("已将 $count 张小票加入后台队列（当前 $nextRunning 项并行中，可继续追加）")
        viewModelScope.launch {
            _backgroundParseRunningCount.update { it + 1 }
            try {
                val allDrafts = mutableListOf<ParsedTransactionDraft>()
                for (uri in uris) {
                    val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
                    val res = try {
                        aiRepo.parseReceiptImage(bitmap, captionHint, dashboard.value.prefs, forceAi = false)
                    } finally {
                        runCatching { if (!bitmap.isRecycled) bitmap.recycle() }
                    }
                    allDrafts.addAll(res.drafts)
                }
                val savedCount = saveDraftsToReviewQueue(allDrafts, "AI 后台识图")
                if (savedCount > 0) {
                    showToast("后台识图完成：$savedCount 笔明细已入首页待审区")
                } else {
                    showToast("小票后台识图未检测到有效金额", isWarning = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("后台识图失败：${e.localizedMessage ?: "请检查视觉模型"}", isWarning = true)
            } finally {
                _backgroundParseRunningCount.update { (it - 1).coerceAtLeast(0) }
            }
        }
    }

    private suspend fun saveDraftsToReviewQueue(
        drafts: List<ParsedTransactionDraft>,
        sourceLabel: String
    ): Int {
        var count = 0
        drafts.filter { it.amount > 0.0 }.forEach { draft ->
            val cur = FinanceCatalog.findCurrency(draft.currencyCode)
            val entity = PendingAutoRecordEntity(
                sourceApp = sourceLabel,
                accountHint = draft.accountHint.ifBlank { "不记账户" },
                merchant = draft.note.ifBlank { FinanceCatalog.findCategory(draft.categoryId).name },
                amount = MoneyMath.roundCents(draft.amount * cur.defaultRateToCny),
                type = if (draft.type == "INCOME") "INCOME" else "EXPENSE",
                categoryId = draft.categoryId,
                rawText = draft.note,
                createdAt = System.currentTimeMillis()
            )
            val insertedId = financeRepo.enqueuePendingAutoRecord(entity)
            if (count == 0) {
                NotificationHelper.showConfirmationNotification(getApplication(), entity.copy(id = insertedId))
            }
            count++
        }
        return count
    }

    fun updateParsedDraft(updated: ParsedTransactionDraft, userCorrected: Boolean = false) {
        val currentResult = _aiState.value.parseResult
        _aiState.update { ui ->
            val current = ui.parseResult ?: return@update ui
            ui.copy(
                parseResult = current.copy(
                    drafts = current.drafts.map { if (it.id == updated.id) updated else it }
                )
            )
        }
        if (userCorrected) {
            val learnSource = updated.note.ifBlank { currentResult?.rawSourceText.orEmpty() }
            if (learnSource.isNotBlank()) {
                viewModelScope.launch {
                    secureStore.recordLearnedCorrection(
                        sourceText = learnSource,
                        correctedType = updated.type,
                        correctedCategoryId = updated.categoryId,
                        correctedAccountHint = updated.accountHint,
                        correctedTags = updated.tags
                    )
                    showToast("已记住你的分类与标签偏好，下次识别自动更准")
                }
            }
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

    // --- v6.0.0: Credit Card Billing Cycle Config ---
    fun saveCreditCardCycle(config: com.example.domain.CreditCardCycleConfig) {
        viewModelScope.launch {
            secureStore.saveCreditCardCycle(config)
            com.example.widget.LumaSummaryWidgetProvider.requestRefresh(getApplication())
            showToast("已保存信用卡账单日（每月 ${config.statementDay} 日出账 / ${config.repaymentDay} 日还款）")
        }
    }

    fun removeCreditCardCycle(accountId: Long) {
        viewModelScope.launch {
            secureStore.removeCreditCardCycle(accountId)
            showToast("已移除该账户的账单日提醒")
        }
    }

    // --- v6.0.0: Encrypted Full Backup (.luma.bak, PBKDF2 + AES-256-GCM) ---
    fun exportEncryptedBackupToUri(uri: Uri, passphrase: String, includeMedia: Boolean) {
        viewModelScope.launch {
            if (passphrase.length < 4) {
                showToast("备份密码至少需要 4 位字符", isWarning = true)
                return@launch
            }
            try {
                showToast(if (includeMedia) "正在打包账单与加密舱媒体…" else "正在生成 AES-256-GCM 加密备份…")
                val stats = withContext(Dispatchers.IO) {
                    val json = financeRepo.buildJsonBackup()
                    val mediaPairs = mutableListOf<Pair<String, java.io.File>>()
                    if (includeMedia) {
                        val seenNames = HashSet<String>()
                        val allTxs = dashboard.value.allTransactions
                        for (tx in allTxs) {
                            if (tx.mediaAttachmentsJson.isBlank()) continue
                            for (att in tx.parsedMediaAttachments) {
                                if (att.vaultFileName.isBlank() || !seenNames.add(att.vaultFileName)) continue
                                val resolved = mediaVaultManager.resolveReadableFile(att)
                                if (resolved != null && resolved.exists() && resolved.length() > 0L) {
                                    mediaPairs.add(att.vaultFileName to resolved)
                                }
                            }
                        }
                    }
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        com.example.data.EncryptedFullBackupEngine.writeEncryptedBackup(
                            ledgerSnapshotJson = json,
                            mediaFiles = mediaPairs,
                            passphrase = passphrase,
                            output = out
                        )
                    } ?: throw IllegalStateException("无法写入加密备份文件")
                }
                val sizeKb = (stats.totalEncryptedBytes / 1024L).coerceAtLeast(1L)
                val sizeLabel = if (sizeKb >= 1024L) {
                    String.format(Locale.US, "%.1f MB", sizeKb / 1024.0)
                } else {
                    "$sizeKb KB"
                }
                val mediaHint = if (stats.mediaFilesPacked > 0) "（含 ${stats.mediaFilesPacked} 份影像/语音，$sizeLabel）" else "（$sizeLabel）"
                showToast("已导出 AES-256 加密全量备份$mediaHint")
            } catch (e: Exception) {
                showToast("加密备份失败：${e.localizedMessage}", isWarning = true)
            }
        }
    }

    fun restoreEncryptedBackupFromUri(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            if (passphrase.length < 4) {
                showToast("请输入正确的备份密码（至少 4 位）", isWarning = true)
                return@launch
            }
            val app = getApplication<Application>()
            val extractDir = java.io.File(app.cacheDir, "ebak_restore_${System.currentTimeMillis()}")
            try {
                showToast("正在校验并解密备份包…")
                val (restoredTxCount, restoredMediaCount) = withContext(Dispatchers.IO) {
                    val payload = app.contentResolver.openInputStream(uri)?.use { input ->
                        com.example.data.EncryptedFullBackupEngine.readEncryptedBackup(
                            input = input,
                            passphrase = passphrase,
                            mediaExtractDir = extractDir
                        )
                    } ?: throw IllegalStateException("无法读取加密备份文件")

                    val activeTreeUri = dashboard.value.prefs.mediaVaultTreeUri
                    val extractedByName = payload.restoredMediaFiles.associateBy { it.name }
                    val remappedMap = mutableMapOf<String, com.example.media.TransactionMediaAttachment>()

                    if (extractedByName.isNotEmpty()) {
                        val rootObj = org.json.JSONObject(payload.ledgerSnapshotJson)
                        val txArr = rootObj.optJSONArray("transactions")
                        if (txArr != null) {
                            for (i in 0 until txArr.length()) {
                                val txObj = txArr.optJSONObject(i) ?: continue
                                val rawMedia = txObj.optString("mediaAttachmentsJson", "")
                                if (rawMedia.isBlank()) continue
                                val atts = com.example.media.TransactionMediaCodec.decode(rawMedia)
                                for (att in atts) {
                                    if (att.vaultFileName.isBlank() || remappedMap.containsKey(att.vaultFileName)) continue
                                    val safeName = com.example.sync.SyncFramedChannel.sanitizeMediaFileName(att.vaultFileName)
                                    val staged = extractedByName[safeName] ?: extractedByName[att.vaultFileName] ?: continue
                                    mediaVaultManager.importSyncedMediaFile(
                                        stagedFile = staged,
                                        remoteAttachment = att,
                                        activeTreeUriStr = activeTreeUri
                                    ).onSuccess { importedAtt ->
                                        remappedMap[att.vaultFileName] = importedAtt
                                    }
                                }
                            }
                        }
                    }

                    val txCount = financeRepo.restoreFromJsonBackup(
                        jsonStr = payload.ledgerSnapshotJson,
                        remappedMediaByFileName = remappedMap
                    )
                    txCount to remappedMap.size
                }
                com.example.widget.LumaSummaryWidgetProvider.requestRefresh(app)
                val mediaHint = if (restoredMediaCount > 0) "及 $restoredMediaCount 份影像/语音" else ""
                showToast("解密恢复成功：共导入 $restoredTxCount 笔账单$mediaHint")
            } catch (e: Exception) {
                showToast("加密备份恢复失败：${e.localizedMessage ?: "密码错误或文件损坏"}", isWarning = true)
            } finally {
                withContext(Dispatchers.IO) {
                    runCatching { extractDir.deleteRecursively() }
                }
            }
        }
    }

    // --- v6.1.0: Native Android A4 PDF Financial Statement with Embedded Photos & Live Preview ---
    private suspend fun collectPdfEmbeddedPhotos(
        targetTxs: List<TransactionEntity>,
        maxCount: Int = 6
    ): List<com.example.data.MonthlyPdfStatementExporter.PdfEmbeddedPhoto> = withContext(Dispatchers.IO) {
        val dateFmt = java.text.SimpleDateFormat("MM-dd", java.util.Locale.US)
        val out = ArrayList<com.example.data.MonthlyPdfStatementExporter.PdfEmbeddedPhoto>(maxCount)
        for (tx in targetTxs.sortedByDescending { it.timestamp }) {
            if (out.size >= maxCount) break
            val visualAtts = tx.parsedMediaAttachments.filter { it.kind != com.example.media.MediaKind.AUDIO }
            for (att in visualAtts) {
                if (out.size >= maxCount) break
                val bmp = runCatching {
                    mediaVaultManager.loadSoftwareThumbnail(att, maxDimensionPx = 520)
                }.getOrNull() ?: continue
                val catName = FinanceCatalog.findCategoryForType(tx.categoryId, tx.type).name
                val firstJournalLine = tx.journalBody.trim().lineSequence().firstOrNull().orEmpty()
                val caption = tx.note.ifBlank { firstJournalLine.ifBlank { catName } }
                val sign = when (tx.type) {
                    "INCOME" -> "+"
                    "EXPENSE" -> "-"
                    else -> ""
                }
                val dispAmt = if (tx.type == "EXPENSE") tx.netExpenseCny else tx.amountCny
                val amtLabel = "$sign¥${String.format(java.util.Locale.US, "%.0f", dispAmt)}"
                out += com.example.data.MonthlyPdfStatementExporter.PdfEmbeddedPhoto(
                    bitmap = bmp,
                    dateLabel = dateFmt.format(java.util.Date(tx.timestamp)),
                    caption = caption,
                    amountLabel = amtLabel
                )
            }
        }
        out
    }

    suspend fun generatePdfPreviewFile(
        fullYear: Boolean = false,
        includePhotos: Boolean = true
    ): Result<Pair<java.io.File, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val state = dashboard.value
            val ledgerName = state.selectedLedger?.name ?: "日常账本"
            val targetTxs = if (fullYear) state.yearTransactions else state.cycleTransactions
            val periodTitle = if (fullYear) "${state.selectedYear}年 全年财务账单" else state.activeCycle.displayTitle
            val shortRange = if (fullYear) "${state.selectedYear}.01.01 - ${state.selectedYear}.12.31" else state.activeCycle.shortRangeLabel
            val forecast = if (!fullYear) {
                com.example.domain.CashflowForecastEngine.computeForecast(
                    allTransactions = state.allTransactions,
                    ledgerId = state.selectedLedgerId,
                    activeCycle = state.activeCycle,
                    dailyAllowance = state.dailyAllowance
                )
            } else null
            val accountsById = state.accounts.associateBy { it.id }
            val photos = if (includePhotos) collectPdfEmbeddedPhotos(targetTxs, maxCount = 6) else emptyList()

            val pdfDir = java.io.File(getApplication<Application>().cacheDir, "shared_pdfs").apply { mkdirs() }
            val scopeTag = if (fullYear) "year_${state.selectedYear}" else "cycle_${state.monthKey}"
            val outFile = java.io.File(pdfDir, "ww_folio_statement_${scopeTag}.pdf")
            try {
                val pages = java.io.FileOutputStream(outFile).use { fos ->
                    com.example.data.MonthlyPdfStatementExporter.writeMonthlyStatementPdf(
                        ledgerName = ledgerName,
                        periodTitle = periodTitle,
                        shortRange = shortRange,
                        transactions = targetTxs,
                        accountsById = accountsById,
                        streakDays = state.prefs.currentStreak,
                        forecast = forecast,
                        output = fos,
                        photoEntries = photos,
                        isFullYear = fullYear
                    )
                }
                outFile to pages
            } finally {
                photos.forEach { runCatching { it.bitmap.recycle() } }
            }
        }
    }

    fun exportMonthlyPdfToUri(
        uri: Uri,
        fullYear: Boolean = false,
        includePhotos: Boolean = true
    ) {
        viewModelScope.launch {
            try {
                val state = dashboard.value
                val ledgerName = state.selectedLedger?.name ?: "日常账本"
                val targetTxs = if (fullYear) state.yearTransactions else state.cycleTransactions
                val periodTitle = if (fullYear) "${state.selectedYear}年 全年财务账单" else state.activeCycle.displayTitle
                val shortRange = if (fullYear) "${state.selectedYear}.01.01 - ${state.selectedYear}.12.31" else state.activeCycle.shortRangeLabel
                val forecast = if (!fullYear) {
                    com.example.domain.CashflowForecastEngine.computeForecast(
                        allTransactions = state.allTransactions,
                        ledgerId = state.selectedLedgerId,
                        activeCycle = state.activeCycle,
                        dailyAllowance = state.dailyAllowance
                    )
                } else null
                val accountsById = state.accounts.associateBy { it.id }

                val (pages, photoCount) = withContext(Dispatchers.IO) {
                    val photos = if (includePhotos) collectPdfEmbeddedPhotos(targetTxs, maxCount = 6) else emptyList()
                    try {
                        val p = getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                            com.example.data.MonthlyPdfStatementExporter.writeMonthlyStatementPdf(
                                ledgerName = ledgerName,
                                periodTitle = periodTitle,
                                shortRange = shortRange,
                                transactions = targetTxs,
                                accountsById = accountsById,
                                streakDays = state.prefs.currentStreak,
                                forecast = forecast,
                                output = out,
                                photoEntries = photos,
                                isFullYear = fullYear
                            )
                        } ?: throw IllegalStateException("无法写入 PDF 文件")
                        p to photos.size
                    } finally {
                        photos.forEach { runCatching { it.bitmap.recycle() } }
                    }
                }
                val photoSuffix = if (photoCount > 0) " · 含 $photoCount 张影像" else ""
                showToast("已导出 PDF 财务账单（共 $pages 页 · ${targetTxs.size} 笔$photoSuffix）")
            } catch (e: Exception) {
                showToast("PDF 导出失败：${e.localizedMessage}", isWarning = true)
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

    private fun buildLedgerSummaryContext(
        state: FinanceDashboardState,
        scope: AdvisorContextScope = AdvisorContextScope.CURRENT_CYCLE
    ): String {
        val ledgerName = state.selectedLedger?.name ?: "日常账本"
        val savingsRate = if (state.monthlyIncome > 0.01) {
            ((state.monthlyBalance / state.monthlyIncome) * 100.0).coerceIn(-200.0, 100.0)
        } else null
        val savingsRateText = savingsRate?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "暂无收入基线"

        if (scope == AdvisorContextScope.MINIMAL) {
            return """
                - 数据注入模式：轻量隐私模式（仅聚合汇总）
                - 当前周期：${state.activeCycle.displayTitle}
                - 净支出：¥${String.format(Locale.US, "%.2f", state.monthlyExpense)}，收入：¥${String.format(Locale.US, "%.2f", state.monthlyIncome)}，结余：¥${String.format(Locale.US, "%.2f", state.monthlyBalance)}（储蓄率：$savingsRateText）
                - 账户净资产：¥${String.format(Locale.US, "%.2f", state.netWorth)}
            """.trimIndent()
        }

        val targetTxs = if (scope == AdvisorContextScope.FULL_YEAR) state.yearTransactions else state.cycleTransactions
        val expTxs = targetTxs.filter { it.type == "EXPENSE" }
        val totalScopedExp = expTxs.sumOf { it.netExpenseCny }.coerceAtLeast(0.0)
        val totalScopedInc = targetTxs.filter { it.type == "INCOME" }.sumOf { it.amountCny }

        val topCats = expTxs
            .groupBy { FinanceCatalog.findCategoryForType(it.categoryId, "EXPENSE").id }
            .mapValues { (_, list) -> list.sumOf { it.netExpenseCny } to list.size }
            .entries.sortedByDescending { it.value.first }
            .take(8)
            .joinToString("；") { (catId, pair) ->
                val (sum, cnt) = pair
                val share = if (totalScopedExp > 0.01) (sum / totalScopedExp * 100.0) else 0.0
                "${FinanceCatalog.findCategoryForType(catId, "EXPENSE").name} ¥${String.format(Locale.US, "%.2f", sum)}(${String.format(Locale.US, "%.1f", share)}%, ${cnt}笔)"
            }.ifBlank { "暂无支出记录" }

        val topTags = expTxs
            .flatMap { tx -> tx.parsedTags.map { it to tx.netExpenseCny } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, vals) -> vals.sum() to vals.size }
            .entries.sortedByDescending { it.value.first }
            .take(6)
            .joinToString("；") { (tag, pair) ->
                "#$tag ¥${String.format(Locale.US, "%.2f", pair.first)}(${pair.second}笔)"
            }.ifBlank { "暂无常用标签" }

        val goalsText = state.savingsGoals.take(4).joinToString("；") { g ->
            val pct = if (g.targetAmount > 0.01) (g.currentAmount / g.targetAmount * 100.0).coerceIn(0.0, 100.0) else 0.0
            "${g.title}(¥${String.format(Locale.US, "%.0f", g.currentAmount)}/¥${String.format(Locale.US, "%.0f", g.targetAmount)}, ${String.format(Locale.US, "%.0f", pct)}%)"
        }.ifBlank { "暂无心愿罐" }

        val forecast = com.example.domain.CashflowForecastEngine.computeForecast(
            allTransactions = state.allTransactions,
            ledgerId = state.selectedLedgerId,
            activeCycle = state.activeCycle,
            dailyAllowance = state.dailyAllowance
        )
        val forecastLine = buildString {
            append("- 月末智能预测（${forecast.trafficLight.badgeLabel}）：")
            append("预计月末总支出 ¥${String.format(Locale.US, "%.0f", forecast.projectedMonthExpense)}")
            append("，预计结余 ¥${String.format(Locale.US, "%.0f", forecast.projectedMonthBalance)}")
            append("，日均消费 ¥${String.format(Locale.US, "%.1f", forecast.dailyBurnRate)}")
            if ((forecast.effectiveBudget ?: 0.0) > 0.01) {
                append("，剩余 ${forecast.remainingDays} 天安全日均额度 ¥${String.format(Locale.US, "%.0f", forecast.safeDailyLimit)}")
            }
        }

        val billRadar = com.example.domain.BillRadarEngine.computeRadar(
            accounts = state.accounts,
            creditCycles = state.prefs.creditCardCycles,
            recurringRules = state.recurringRules
        )
        val upcomingLine = if (billRadar.upcomingBills.isNotEmpty()) {
            val preview = billRadar.upcomingBills.take(4).joinToString("；") { item ->
                val dayText = if (item.daysUntilDue == 0) "今天" else "${item.daysUntilDue}天后"
                val amt = item.amount ?: 0.0
                val amtText = if (amt > 0.01) " ¥${String.format(Locale.US, "%.0f", amt)}" else ""
                "${item.title}($dayText$amtText)"
            }
            "- 近期账单与订阅雷达（固定月耗 ¥${String.format(Locale.US, "%.0f", billRadar.monthlyFixedExpenseTotal)}）：$preview"
        } else ""

        val memoryCount = targetTxs.count { it.hasRichMemory }
        val memoryLine = if (memoryCount > 0) "- 本范围生活随笔/影像记忆：共 $memoryCount 条" else ""

        val dailyTip = state.dailyAllowance?.let { d ->
            "- 剩余预算日均可用：¥${String.format(Locale.US, "%.2f", d.dailyAllowance)}/天（剩余 ${d.remainingDays} 天，月预算 ¥${String.format(Locale.US, "%.0f", d.effectiveBudget)}）"
        }.orEmpty()

        val periodHeader = if (scope == AdvisorContextScope.FULL_YEAR) {
            "${state.selectedYear}年全年（共 ${targetTxs.size} 笔）"
        } else {
            "${state.activeCycle.displayTitle}（共 ${targetTxs.size} 笔）"
        }

        return listOf(
            "- 当前账本：$ledgerName · 统计范围：$periodHeader",
            "- 范围内净支出：¥${String.format(Locale.US, "%.2f", totalScopedExp)}，收入：¥${String.format(Locale.US, "%.2f", totalScopedInc)}，净结余：¥${String.format(Locale.US, "%.2f", totalScopedInc - totalScopedExp)}（本周期储蓄率：$savingsRateText）",
            forecastLine,
            dailyTip,
            upcomingLine,
            memoryLine,
            "- 账户净资产：¥${String.format(Locale.US, "%.2f", state.netWorth)}（总资产 ¥${String.format(Locale.US, "%.2f", state.totalAssets)}，负债 ¥${String.format(Locale.US, "%.2f", state.totalLiabilities)}）",
            "- 待报销/AA待收：¥${String.format(Locale.US, "%.2f", state.pendingReimburseTotal)}",
            "- 支出分类结构（Top8）：$topCats",
            "- 高频消费标签：$topTags",
            "- 心愿储蓄罐：$goalsText"
        ).filter { it.isNotBlank() }.joinToString("\n")
    }

    override fun onCleared() {
        super.onCleared()
        voiceMemoRecorder.cancelAndClean()
        dualPhoneSyncCoordinator.shutdown()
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
