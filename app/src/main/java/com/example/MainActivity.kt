package com.example

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auto.GestureTrigger
import com.example.auto.NotificationHelper
import com.example.firebase.attemptSilentGoogleSignIn
import com.example.firebase.configureAppCheck
import com.example.firebase.safeCurrentFirebaseUser
import com.example.firebase.safeFirebaseAuth
import com.example.firebase.signInWithGoogleInteractive
import com.example.firebase.signOutGoogle
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaBottomSheetOverlay
import com.example.ui.components.LumaDynamicToast
import com.example.ui.components.LumaFloatingDock
import com.example.ui.components.LumaFullScreenPageOverlay
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaMotionSpecs
import com.example.ui.components.LumaQuickAddOrb
import com.example.ui.components.lumaDepthLayer
import com.example.ui.screens.AiAdvisorScreen
import com.example.ui.screens.AiEngineHubDialog
import com.example.ui.screens.ApiSyncScreen
import com.example.ui.screens.AutoAccountingHubDialog
import com.example.ui.screens.ChangelogDialog
import com.example.ui.screens.DualPhoneSyncScreen
import com.example.ui.screens.GestureStudioDialog
import com.example.ui.screens.LedgerPreferencesDialog
import com.example.ui.screens.LedgerScreen
import com.example.ui.screens.ProfileHubScreen
import com.example.ui.screens.SavingsAssetsScreen
import com.example.ui.screens.StatsScreen
import com.example.ui.screens.UpdateCheckDialog
import com.example.ui.sheets.QuickEntrySheet
import com.example.ui.theme.LocalLumaColors
import com.example.ui.theme.LumaLedgerTheme
import com.example.viewmodel.FinanceDashboardState
import com.example.viewmodel.LumaViewModel
import com.example.viewmodel.MainTab
import com.example.viewmodel.QuickEntryTab
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : FragmentActivity() {

    private val viewModel: LumaViewModel by viewModels()
    private lateinit var credentialManager: CredentialManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // CRITICAL: Configure Firebase App Check FIRST before any Firebase.ai or Firestore usage
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window)
        credentialManager = CredentialManager.create(this)
        NotificationHelper.ensureChannel(this)
        com.example.auto.LumaKeepAliveService.startIfEnabled(this)
        handleIncomingIntent(intent)

        setContent {
            val rootComposeView = androidx.compose.ui.platform.LocalView.current
            LaunchedEffect(rootComposeView) {
                com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window, rootComposeView)
            }
            // Only root-level structural state is collected here; high-frequency streams
            // (AI token streaming, voice waveform ticks, P2P sync progress, compression progress, toasts)
            // are isolated inside dedicated leaf hosts so they NEVER recompose unrelated tabs!
            val dashboard by viewModel.dashboard.collectAsStateWithLifecycle()
            val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
            val quickEntryVisible by viewModel.quickEntryVisible.collectAsStateWithLifecycle()
            val pendingApilotImport by viewModel.pendingApilotImport.collectAsStateWithLifecycle()
            val dualPhoneSyncOpen by viewModel.dualPhoneSyncOpen.collectAsStateWithLifecycle()
            val apiSyncOpen by viewModel.apiSyncOpen.collectAsStateWithLifecycle()
            val pendingSharedImages by viewModel.pendingSharedImages.collectAsStateWithLifecycle()
            val pendingSharedBalances by viewModel.pendingSharedBalances.collectAsStateWithLifecycle()
            val fileManagerOpen by viewModel.fileManagerOpen.collectAsStateWithLifecycle()

            val vaultLocationDesc = remember(dashboard.prefs.mediaVaultTreeUri) {
                viewModel.activeMediaVaultDescription()
            }

            val scope = rememberCoroutineScope()
            var apiHubOpen by remember { mutableStateOf(false) }
            var ruleStudioOpen by remember { mutableStateOf(false) }
            var autoAccountingHubOpen by remember { mutableStateOf(false) }
            var ledgerPreferencesOpen by remember { mutableStateOf(false) }
            var gestureStudioOpen by remember { mutableStateOf(false) }
            var changelogOpen by remember { mutableStateOf(false) }
            var updateDialogOpen by remember { mutableStateOf(false) }
            var biometricUnlocked by remember { mutableStateOf(false) }
            var ledgerBatchMode by remember { mutableStateOf(false) }
            var currentUser by remember { mutableStateOf(safeCurrentFirebaseUser(this@MainActivity)) }

            val pagerState = rememberPagerState(
                initialPage = activeTab.ordinal,
                pageCount = { MainTab.entries.size }
            )
            var isDockDragging by remember { mutableStateOf(false) }

            // Sync pager -> ViewModel when user finishes swiping across pages
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }
                    .distinctUntilChanged()
                    .collect { settled ->
                        val tab = MainTab.entries.getOrElse(settled) { MainTab.LEDGER }
                        if (viewModel.activeTab.value != tab) {
                            viewModel.selectTab(tab)
                        }
                    }
            }

            // Sync ViewModel -> pager when activeTab changes via gestures, shortcuts, or BackHandler
            LaunchedEffect(activeTab) {
                if (!isDockDragging && pagerState.currentPage != activeTab.ordinal) {
                    pagerState.animateScrollToPage(activeTab.ordinal)
                }
            }

            // Observe FirebaseAuth state changes cleanly (safe when google-services.json is absent)
            DisposableEffect(Unit) {
                val auth = safeFirebaseAuth(this@MainActivity)
                if (auth == null) {
                    onDispose {}
                } else {
                    val listener = FirebaseAuth.AuthStateListener { a ->
                        currentUser = a.currentUser
                    }
                    auth.addAuthStateListener(listener)
                    onDispose { auth.removeAuthStateListener(listener) }
                }
            }

            // Optional silent Google Sign-In for returning cloud users (never blocks local-first guests)
            LaunchedEffect(Unit) {
                attemptSilentGoogleSignIn(
                    context = this@MainActivity,
                    credentialManager = credentialManager,
                    scope = scope,
                    onSignedIn = { currentUser = safeCurrentFirebaseUser(this@MainActivity) },
                    onNotSignedIn = { /* Stay seamlessly in local-first mode */ }
                )
            }

            // Gate Firestore cloud live observer strictly behind authenticated UID
            LaunchedEffect(currentUser?.uid) {
                viewModel.bindAuthenticatedCloudObserver(currentUser?.uid)
            }

            val gestureConfig = dashboard.prefs.gestureConfig

            // BackHandler returns to Home Ledger tab from secondary pager tabs
            BackHandler(enabled = activeTab != MainTab.LEDGER) {
                viewModel.selectTab(MainTab.LEDGER)
                scope.launch { pagerState.animateScrollToPage(MainTab.LEDGER.ordinal) }
            }

            LumaLedgerTheme(darkTheme = dashboard.prefs.darkMode) {
                val requiresLock = dashboard.prefs.biometricLockEnabled && !biometricUnlocked

                if (requiresLock) {
                    BiometricLockGate(
                        onRequestUnlock = {
                            launchBiometricAuth(
                                onSuccess = { biometricUnlocked = true },
                                onUnavailable = {
                                    biometricUnlocked = true
                                    viewModel.showToast("当前设备未录入生物特征，已自动放行", isWarning = true)
                                }
                            )
                        }
                    )
                } else {
                    val anyFullScreenOpen = apiHubOpen || ruleStudioOpen || autoAccountingHubOpen ||
                        ledgerPreferencesOpen || gestureStudioOpen || changelogOpen ||
                        dualPhoneSyncOpen || apiSyncOpen || fileManagerOpen
                    val anyModalOpen = quickEntryVisible || updateDialogOpen ||
                        pendingApilotImport != null || pendingSharedImages.isNotEmpty() ||
                        pendingSharedBalances.isNotEmpty() || anyFullScreenOpen
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0A0A0C))
                    ) {
                        LumaAmbientBackdrop(
                            modifier = Modifier.lumaDepthLayer(
                                isModalActive = anyModalOpen,
                                isFullScreenPush = anyFullScreenOpen
                            )
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize()
                            ) {
                                HorizontalPager(
                                    state = pagerState,
                                    beyondViewportPageCount = 1,
                                    userScrollEnabled = !ledgerBatchMode,
                                    flingBehavior = PagerDefaults.flingBehavior(
                                        state = pagerState,
                                        snapAnimationSpec = LumaMotionSpecs.PagerSnap
                                    ),
                                    modifier = Modifier.fillMaxSize()
                                ) { pageIdx ->
                                    val tab = MainTab.entries[pageIdx]
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                val signedOffset = (pagerState.currentPage - pageIdx) + pagerState.currentPageOffsetFraction
                                                val pageOffset = abs(signedOffset).coerceIn(0f, 1f)
                                                val scale = 1f - 0.032f * pageOffset
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = 1f - 0.16f * pageOffset
                                                translationX = signedOffset * size.width * 0.04f
                                            }
                                    ) {
                                        when (tab) {
                                            MainTab.LEDGER -> LedgerTabHost(
                                                viewModel = viewModel,
                                                dashboard = dashboard,
                                                vaultLocationDesc = vaultLocationDesc,
                                                onOpenLedgerPreferences = { ledgerPreferencesOpen = true },
                                                onBatchModeChanged = { ledgerBatchMode = it },
                                                onOpenAutoAccountingHub = { autoAccountingHubOpen = true }
                                            )

                                            MainTab.STATS -> StatsScreen(
                                                state = dashboard,
                                                onEditTx = { tx -> viewModel.openQuickEntry(QuickEntryTab.MANUAL, tx) },
                                                onDeleteTx = viewModel::deleteTransaction,
                                                onRefundOffset = viewModel::recordRefundOffset,
                                                onSettleReimburse = viewModel::settleReimbursement,
                                                onRefundOffsetWithCollapse = viewModel::recordRefundOffsetWithCollapse
                                            )

                                            MainTab.AI_ADVISOR -> AiAdvisorTabHost(
                                                viewModel = viewModel,
                                                dashboard = dashboard,
                                                onOpenApiHub = { apiHubOpen = true }
                                            )

                                            MainTab.SAVINGS -> SavingsAssetsScreen(
                                                state = dashboard,
                                                onAddGoal = viewModel::addSavingsGoal,
                                                onUpdateGoal = viewModel::updateSavingsGoal,
                                                onTransferGoal = viewModel::transferSavingsGoal,
                                                onDeleteGoal = viewModel::deleteSavingsGoal,
                                                onUpdateFundingConfig = viewModel::updateSavingsFundingConfig,
                                                onCreateDedicatedSavingsAccount = { viewModel.createDedicatedSavingsAccount() },
                                                onToggleChallengeStep = viewModel::toggleChallengeStep,
                                                onAddCustomChallenge = viewModel::addCustomChallenge,
                                                onResetChallenge = viewModel::resetSavingsChallenge,
                                                onDeleteChallenge = viewModel::deleteSavingsChallenge,
                                                onSaveBudget = viewModel::saveBudget,
                                                onDeleteBudget = viewModel::deleteBudget,
                                                onAddRecurring = viewModel::addRecurringRule,
                                                onTriggerRecurringNow = viewModel::triggerRecurringRuleNow,
                                                onDeleteRecurring = viewModel::deleteRecurringRule,
                                                onCreateAccount = viewModel::createAccount,
                                                onUpdateAccount = viewModel::updateAccount,
                                                onDeleteAccount = viewModel::deleteAccount,
                                                onSaveCreditCardCycle = viewModel::saveCreditCardCycle,
                                                onRemoveCreditCardCycle = viewModel::removeCreditCardCycle,
                                                onOpenTransferEntry = { viewModel.openQuickEntry(QuickEntryTab.MANUAL, initialFlowIdx = 2) }
                                            )

                                            MainTab.PROFILE -> ProfileTabHost(
                                                viewModel = viewModel,
                                                dashboard = dashboard,
                                                currentUser = currentUser,
                                                vaultLocationDesc = vaultLocationDesc,
                                                onOpenApiHub = { apiHubOpen = true },
                                                onOpenRuleStudio = { ruleStudioOpen = true },
                                                onOpenAutoAccountingHub = { autoAccountingHubOpen = true },
                                                onOpenGestureStudio = { gestureStudioOpen = true },
                                                onOpenLedgerPreferences = { ledgerPreferencesOpen = true },
                                                onOpenChangelog = { changelogOpen = true },
                                                onCheckForUpdate = {
                                                    updateDialogOpen = true
                                                    viewModel.checkForAppUpdate()
                                                }
                                            )
                                        }
                                    }
                                }

                                // Isolated bottom chrome host: reads pager offset & IME insets locally without recomposing root
                                LumaBottomChromeHost(
                                    activeTab = activeTab,
                                    ledgerBatchMode = ledgerBatchMode,
                                    pagerState = pagerState,
                                    isDockDragging = isDockDragging,
                                    onDragStateChanged = { isDockDragging = it },
                                    onSelectTab = { tab ->
                                        if (viewModel.activeTab.value != tab) {
                                            viewModel.selectTab(tab)
                                        }
                                    },
                                    onQuickAddClick = { viewModel.openQuickEntry(QuickEntryTab.MANUAL) },
                                    onQuickAddLongClick = {
                                        val clip = readClipboardText()
                                        if (!clip.isNullOrBlank()) {
                                            viewModel.handleIncomingShareText(clip)
                                        } else {
                                            viewModel.openQuickEntry(QuickEntryTab.AI_BATCH)
                                        }
                                    }
                                )

                                // Isolated Dynamic-Island Toast host
                                LumaToastHost(
                                    viewModel = viewModel,
                                    modifier = Modifier.align(Alignment.TopCenter)
                                )
                            }
                        }

                        // Full-bleed in-window Level-2 overlays (zero flat top seam + 120Hz push/pop animations)
                        LumaFullScreenPageOverlay(visible = ruleStudioOpen) {
                            com.example.ui.screens.RuleStudioDialog(
                                state = dashboard,
                                onDismiss = { ruleStudioOpen = false },
                                onPreviewRules = viewModel::previewLocalRules,
                                onSaveCustomRule = viewModel::saveCustomRule,
                                onToggleCustomRule = viewModel::toggleCustomRule,
                                onDeleteCustomRule = viewModel::deleteCustomRule,
                                onPromoteLearnedRule = viewModel::promoteLearnedRule,
                                onDeleteLearnedRule = viewModel::deleteLearnedRule,
                                onClearAllLearnedRules = viewModel::clearAllLearnedRules,
                                onExportCustomRulesJson = viewModel::exportCustomRulesJson,
                                onImportCustomRulesJson = viewModel::importCustomRulesJson
                            )
                        }

                        LumaFullScreenPageOverlay(visible = apiHubOpen) {
                            AiEngineHubOverlayHost(
                                viewModel = viewModel,
                                dashboard = dashboard,
                                pendingApilotImport = pendingApilotImport,
                                onDismiss = { apiHubOpen = false }
                            )
                        }

                        LumaFullScreenPageOverlay(visible = autoAccountingHubOpen) {
                            AutoAccountingHubDialog(
                                state = dashboard,
                                onDismiss = { autoAccountingHubOpen = false },
                                onSetAutoListenSources = viewModel::setAutoListenSources,
                                onSimulatePaymentNotify = viewModel::simulatePaymentNotification
                            )
                        }

                        LumaFullScreenPageOverlay(visible = ledgerPreferencesOpen) {
                            LedgerPreferencesOverlayHost(
                                viewModel = viewModel,
                                dashboard = dashboard,
                                currentUser = currentUser,
                                onDismiss = { ledgerPreferencesOpen = false },
                                onSignInGoogle = {
                                    signInWithGoogleInteractive(
                                        activity = this@MainActivity,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSuccess = {
                                            currentUser = safeCurrentFirebaseUser(this@MainActivity)
                                            viewModel.showToast("Google 登录成功 · 可随时备份或恢复云端账本")
                                        },
                                        onError = { msg ->
                                            viewModel.showToast("Google 登录失败：$msg", isWarning = true)
                                        }
                                    )
                                },
                                onSignOutGoogle = {
                                    signOutGoogle(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = {
                                            currentUser = null
                                            viewModel.showToast("已退出 Google 账号 · 保持本地模式运行")
                                        }
                                    )
                                }
                            )
                        }

                        LumaFullScreenPageOverlay(visible = gestureStudioOpen) {
                            GestureStudioDialog(
                                config = gestureConfig,
                                onDismiss = { gestureStudioOpen = false },
                                onSetScreenGesturesEnabled = viewModel::setScreenGesturesEnabled,
                                onSetBinding = viewModel::setGestureBinding,
                                onSetSmartBlockGamesAndVideo = viewModel::setSmartBlockGamesAndVideo,
                                onToggleBlockedApp = viewModel::toggleBlockedAppPackage,
                                onAddCustomBlockedApp = viewModel::addCustomBlockedApp,
                                onSetEdgeStripConfig = viewModel::setEdgeStripConfig,
                                onOpenStrokePad = {}
                            )
                        }

                        LumaFullScreenPageOverlay(visible = changelogOpen) {
                            ChangelogDialog(
                                onCheckForUpdate = {
                                    updateDialogOpen = true
                                    viewModel.checkForAppUpdate()
                                },
                                onDismiss = { changelogOpen = false }
                            )
                        }

                        LumaFullScreenPageOverlay(visible = dualPhoneSyncOpen) {
                            DualPhoneSyncOverlayHost(
                                activity = this@MainActivity,
                                viewModel = viewModel
                            )
                        }

                        LumaFullScreenPageOverlay(visible = apiSyncOpen) {
                            ApiSyncOverlayHost(viewModel = viewModel)
                        }

                        LumaFullScreenPageOverlay(visible = fileManagerOpen) {
                            MediaVaultOverlayHost(
                                viewModel = viewModel,
                                allTransactions = dashboard.allTransactions,
                                vaultLocationDesc = vaultLocationDesc
                            )
                        }

                        // Zero-hitch in-window Quick Entry Sheet (isolated StateFlow host)
                        LumaBottomSheetOverlay(
                            visible = quickEntryVisible,
                            onDismiss = viewModel::closeQuickEntry
                        ) {
                            QuickEntryOverlayHost(
                                viewModel = viewModel,
                                dashboard = dashboard,
                                vaultLocationDesc = vaultLocationDesc,
                                onOpenRuleStudio = {
                                    viewModel.closeQuickEntry()
                                    ruleStudioOpen = true
                                }
                            )
                        }

                        // System Screenshot Share Fast Engine Picker Sheet
                        LumaBottomSheetOverlay(
                            visible = pendingSharedImages.isNotEmpty(),
                            onDismiss = viewModel::dismissPendingSharedImages
                        ) {
                            com.example.ui.sheets.ShareImageDispatchSheet(
                                uris = pendingSharedImages,
                                configuredRouteLabel = dashboard.activeRouteLabel(com.example.ai.AiScenario.RECEIPT_OCR),
                                onSelectMode = viewModel::dispatchSharedImagesWithMode,
                                onDetectAccountBalance = viewModel::scanSharedImagesForAccountBalances,
                                onDismiss = viewModel::dismissPendingSharedImages
                            )
                        }

                        // Shared Screenshot Account Balance Reconciliation Sheet
                        LumaBottomSheetOverlay(
                            visible = pendingSharedBalances.isNotEmpty(),
                            onDismiss = viewModel::dismissPendingSharedBalances
                        ) {
                            com.example.ui.sheets.AccountBalanceReconcileSheet(
                                detectedList = pendingSharedBalances,
                                accounts = dashboard.accounts,
                                onReconcile = viewModel::reconcileSharedAccountBalance,
                                onDismiss = viewModel::dismissPendingSharedBalances
                            )
                        }
                    }

                    if (!apiHubOpen && pendingApilotImport != null) {
                        com.example.ui.screens.ApilotImportReviewDialog(
                            pending = pendingApilotImport!!,
                            existingProfiles = dashboard.prefs.apiProfiles,
                            onDismiss = viewModel::dismissPendingApilotImport,
                            onConfirmImport = viewModel::confirmPendingApilotImport
                        )
                    }

                    if (updateDialogOpen) {
                        UpdateDialogOverlayHost(
                            viewModel = viewModel,
                            repoSlug = dashboard.prefs.updateRepoSlug,
                            onOpenChangelog = {
                                updateDialogOpen = false
                                changelogOpen = true
                            },
                            onDismiss = { updateDialogOpen = false }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window, window?.decorView)
    }

    override fun onResume() {
        super.onResume()
        com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window, window?.decorView)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            com.example.ui.theme.DisplayRefreshRateHelper.applyHighRefreshRate(window, window?.decorView)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackgrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val launchMode = intent.getStringExtra(EXTRA_LAUNCH_MODE)
        if (!launchMode.isNullOrBlank()) {
            when (launchMode) {
                LAUNCH_MODE_MANUAL -> viewModel.openQuickEntry(QuickEntryTab.MANUAL)
                LAUNCH_MODE_AI_SINGLE -> viewModel.openQuickEntry(QuickEntryTab.AI_SINGLE)
                LAUNCH_MODE_AI_BATCH -> viewModel.openQuickEntry(QuickEntryTab.AI_BATCH)
                LAUNCH_MODE_GESTURE_TRIGGER -> {
                    val triggerName = intent.getStringExtra(EXTRA_GESTURE_TRIGGER)
                    val trigger = GestureTrigger.entries.firstOrNull { it.name == triggerName }
                    if (trigger != null) {
                        viewModel.handleGestureTriggered(trigger, readClipboardText())
                    }
                }
            }
            return
        }

        val action = intent.action.orEmpty()
        val mime = intent.type.orEmpty()
        val dataUri = intent.data

        // 0. Handle Dual-Phone Sync QR deep link (NFC is strictly in-app only to avoid transit/door card triggers)
        if (action == Intent.ACTION_VIEW &&
            dataUri != null &&
            dataUri.scheme.equals("luma", ignoreCase = true) &&
            dataUri.host.equals("sync", ignoreCase = true)
        ) {
            viewModel.handleIncomingSyncDeepLink(dataUri.toString())
            return
        }

        // 1. Handle direct incoming Apilot V2 IMPORT_API_CONFIGS or JSON file share/open
        if (action.endsWith("IMPORT_API_CONFIGS") ||
            ((action == Intent.ACTION_SEND || action == Intent.ACTION_VIEW) && mime.contains("json", ignoreCase = true))
        ) {
            viewModel.stageApilotImportFromIntent(
                intent = intent,
                sourceLabel = if (action.endsWith("IMPORT_API_CONFIGS")) "Apilot 直接推送" else "外部 JSON 分享",
                defaultSourceTag = com.example.ai.ApiProfile.SOURCE_APILOT_JSON
            )
            return
        }

        if (action == Intent.ACTION_SEND_MULTIPLE && mime.startsWith("image/")) {
            val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            }
            val resolved = uris.ifEmpty { extractUrisFromClipData(intent) }
            if (resolved.isNotEmpty()) {
                viewModel.stageIncomingShareImages(resolved)
            }
            return
        }

        if (action != Intent.ACTION_SEND) return
        when {
            mime.startsWith("text/") -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    val trimmed = sharedText.trim()
                    if ((trimmed.startsWith("{") || trimmed.startsWith("[")) &&
                        (trimmed.contains("apiProfiles") || trimmed.contains("baseUrl") || trimmed.contains("providers"))
                    ) {
                        viewModel.stageApilotImportFromJson(trimmed, sourceLabel = "外部文本 JSON 分享")
                    } else {
                        viewModel.handleIncomingShareText(sharedText)
                    }
                }
            }
            mime.startsWith("image/") -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                } ?: extractUrisFromClipData(intent).firstOrNull()
                if (uri != null) {
                    viewModel.stageIncomingShareImages(listOf(uri))
                }
            }
        }
    }

    private fun extractUrisFromClipData(intent: Intent): List<Uri> {
        val clip = intent.clipData ?: return emptyList()
        return buildList {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { add(it) }
            }
        }
    }

    companion object {
        const val EXTRA_LAUNCH_MODE = "extra_luma_launch_mode"
        const val EXTRA_GESTURE_TRIGGER = "extra_luma_gesture_trigger"
        const val LAUNCH_MODE_MANUAL = "MANUAL"
        const val LAUNCH_MODE_AI_SINGLE = "AI_SINGLE"
        const val LAUNCH_MODE_AI_BATCH = "AI_BATCH"
        const val LAUNCH_MODE_GESTURE_TRIGGER = "GESTURE_TRIGGER"
    }

    private fun readClipboardText(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun launchBiometricAuth(onSuccess: () -> Unit, onUnavailable: () -> Unit) {
        runCatching {
            val bm = BiometricManager.from(this)
            val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            } else {
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            }
            if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
                onUnavailable()
                return
            }
            val executor = ContextCompat.getMainExecutor(this)
            val prompt = BiometricPrompt(
                this,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        onSuccess()
                    }
                }
            )
            val builder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.biometric_title))
                .setSubtitle(getString(R.string.biometric_subtitle))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(authenticators)
            } else {
                builder.setNegativeButtonText("取消")
            }
            prompt.authenticate(builder.build())
        }.onFailure {
            onUnavailable()
        }
    }
}

@Composable
private fun BoxScope.LumaBottomChromeHost(
    activeTab: MainTab,
    ledgerBatchMode: Boolean,
    pagerState: PagerState,
    isDockDragging: Boolean,
    onDragStateChanged: (Boolean) -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onQuickAddClick: () -> Unit,
    onQuickAddLongClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    var dockScrubPos by remember { mutableFloatStateOf(activeTab.ordinal.toFloat()) }
    var dockScrubJob by remember { mutableStateOf<Job?>(null) }

    AnimatedVisibility(
        visible = activeTab == MainTab.LEDGER && !ledgerBatchMode && !isImeVisible,
        enter = fadeIn() + scaleIn(
            initialScale = 0.88f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
        ) + slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        ),
        exit = fadeOut() + scaleOut(targetScale = 0.90f) + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 90.dp)
    ) {
        LumaQuickAddOrb(
            onClick = onQuickAddClick,
            onLongClick = onQuickAddLongClick
        )
    }

    if (!ledgerBatchMode && !isImeVisible) {
        val liveDockPosition = if (isDockDragging) {
            dockScrubPos
        } else {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (MainTab.entries.size - 1).toFloat())
        }

        LumaFloatingDock(
            selectedTab = activeTab,
            dockPosition = liveDockPosition,
            onScrubPosition = { crossedPos ->
                val targetIdx = crossedPos.roundToInt().coerceIn(0, MainTab.entries.lastIndex)
                dockScrubPos = targetIdx.toFloat()
                val targetTab = MainTab.entries[targetIdx]
                onSelectTab(targetTab)
                if (pagerState.currentPage != targetIdx) {
                    dockScrubJob?.cancel()
                    dockScrubJob = scope.launch {
                        runCatching { pagerState.scrollToPage(targetIdx) }
                    }
                }
            },
            onSelectTab = { tab ->
                dockScrubJob?.cancel()
                onSelectTab(tab)
                scope.launch {
                    runCatching { pagerState.animateScrollToPage(tab.ordinal) }
                }
            },
            onDragStateChanged = onDragStateChanged,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun BiometricLockGate(onRequestUnlock: () -> Unit) {
    val luma = LocalLumaColors.current
    LaunchedEffect(Unit) { onRequestUnlock() }
    LumaAmbientBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            LumaGlassCard(contentPadding = 28.dp) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = LumaIcons.Fingerprint,
                        contentDescription = "指纹面容解锁",
                        tint = luma.champagne,
                        modifier = Modifier.size(52.dp)
                    )
                    Text("文文拾光已锁定", style = MaterialTheme.typography.headlineMedium, color = luma.textPrimary)
                    Text("请使用指纹、面容或设备密码解锁以查看您的私人账本。", style = MaterialTheme.typography.bodyMedium, color = luma.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onRequestUnlock,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = luma.fabContainer,
                            contentColor = luma.fabContent
                        )
                    ) {
                        Text("验证解锁")
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberScopedMemoryBridge(
    viewModel: LumaViewModel,
    vaultLocationDesc: String
): com.example.ui.components.MemoryVaultUiBridge {
    val voiceIsRecording by viewModel.voiceIsRecording.collectAsStateWithLifecycle()
    val voiceElapsedMs by viewModel.voiceElapsedMs.collectAsStateWithLifecycle()
    val voiceWaveformBars by viewModel.voiceWaveformBars.collectAsStateWithLifecycle()
    return remember(vaultLocationDesc, voiceIsRecording, voiceElapsedMs, voiceWaveformBars) {
        com.example.ui.components.MemoryVaultUiBridge(
            mediaVaultManager = viewModel.mediaVaultManager,
            vaultLocationDesc = vaultLocationDesc,
            isVoiceRecording = voiceIsRecording,
            voiceElapsedMs = voiceElapsedMs,
            voiceWaveformBars = voiceWaveformBars,
            onIngestUris = viewModel::ingestMediaUris,
            onCreateTempCameraCaptureUri = viewModel::createTempCameraCaptureUri,
            onIngestCapturedTempFile = viewModel::ingestCapturedTempFile,
            onStartVoiceRecording = { viewModel.startVoiceMemoRecording() },
            onStopVoiceRecordingAndIngest = viewModel::stopVoiceMemoRecordingAndIngest,
            onCancelVoiceRecording = viewModel::cancelVoiceMemoRecording,
            onPickVaultTreeUri = viewModel::setAndMigrateMediaVaultTree,
            onShowWarningToast = { msg -> viewModel.showToast(msg, isWarning = true) }
        )
    }
}

@Composable
private fun LedgerTabHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    vaultLocationDesc: String,
    onOpenLedgerPreferences: () -> Unit,
    onBatchModeChanged: (Boolean) -> Unit,
    onOpenAutoAccountingHub: () -> Unit
) {
    val backgroundParseRunningCount by viewModel.backgroundParseRunningCount.collectAsStateWithLifecycle()
    val memoryBridge = rememberScopedMemoryBridge(viewModel, vaultLocationDesc)
    LedgerScreen(
        state = dashboard,
        onSelectLedger = viewModel::selectLedger,
        onShiftMonth = viewModel::shiftMonth,
        onSelectCalendarDay = viewModel::selectCalendarDay,
        onClearSelectedCalendarDay = viewModel::clearSelectedCalendarDay,
        onOpenLedgerPreferences = onOpenLedgerPreferences,
        onTogglePrivacy = viewModel::togglePrivacyMask,
        onOpenQuickEntry = { qTab, edit -> viewModel.openQuickEntry(qTab, edit) },
        onExecuteQuickTemplate = viewModel::executeQuickTemplate,
        onSaveQuickTemplate = viewModel::saveQuickTemplate,
        onDeleteQuickTemplate = viewModel::deleteQuickTemplate,
        onDeleteTx = viewModel::deleteTransaction,
        onRefundOffset = viewModel::recordRefundOffset,
        onRefundOffsetWithCollapse = viewModel::recordRefundOffsetWithCollapse,
        onBulkUpdateCategory = viewModel::bulkUpdateCategory,
        onBulkMoveAccount = viewModel::bulkMoveAccount,
        onBulkAddTags = viewModel::bulkAddTags,
        onBulkDeleteTransactions = viewModel::bulkDeleteTransactions,
        onSettleReimburse = viewModel::settleReimbursement,
        onConfirmAutoRecord = viewModel::confirmPendingAutoRecord,
        onConfirmAllAutoRecords = viewModel::confirmAllPendingAutoRecords,
        onEditAutoRecord = viewModel::openPendingAutoRecordForEdit,
        onDismissAutoRecord = viewModel::dismissPendingAutoRecord,
        backgroundParseRunningCount = backgroundParseRunningCount,
        onSimulateAutoNotify = {
            viewModel.simulatePaymentNotification("微信支付", "星巴克精品拿铁", 38.0, "EXPENSE")
        },
        onBatchModeChanged = onBatchModeChanged,
        onPreviewLocalRules = viewModel::previewLocalRules,
        onInstantBookDrafts = { drafts ->
            viewModel.saveParsedDraftsBatch(drafts, "CLIPBOARD_INSTANT", null)
        },
        onOpenAutoAccountingHub = onOpenAutoAccountingHub,
        onRepeatTx = { tx ->
            viewModel.saveTransaction(
                tx.copy(
                    id = 0L,
                    timestamp = System.currentTimeMillis(),
                    entrySource = "MANUAL",
                    reimburseStatus = "NONE",
                    splitAmount = 0.0,
                    refundedAmountCny = 0.0,
                    refundTargetTxId = null
                ),
                null
            )
        },
        memoryBridge = memoryBridge,
        onUpdateTransactionMemory = viewModel::updateTransactionMemory
    )
}

@Composable
private fun AiAdvisorTabHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    onOpenApiHub: () -> Unit
) {
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    AiAdvisorScreen(
        state = dashboard,
        aiState = aiState,
        onSendPrompt = viewModel::sendAdvisorPrompt,
        onStopStreaming = viewModel::stopAdvisorStreaming,
        onRegenerateLast = viewModel::regenerateLastAdvisorReply,
        onStartNewSession = viewModel::startNewAdvisorSession,
        onSelectSession = viewModel::selectAdvisorSession,
        onRenameSession = viewModel::renameAdvisorSession,
        onTogglePinSession = viewModel::togglePinAdvisorSession,
        onDeleteSession = viewModel::deleteAdvisorSession,
        onClearAllSessions = viewModel::clearAllAdvisorSessions,
        onChangeContextScope = viewModel::setAdvisorContextScope,
        onToggleLocalRuleMode = { enabled -> viewModel.toggleAdvisorLocalRuleMode(enabled) },
        onPinCloudModel = viewModel::pinAdvisorCloudModel,
        onCopyMessageToast = { msg -> viewModel.showToast(msg) },
        onOpenApiHub = onOpenApiHub,
        onOpenBatchOrganizer = { viewModel.openQuickEntry(QuickEntryTab.AI_BATCH) },
        onSelectAdvisorRoute = { routeId ->
            viewModel.setScenarioRouting(com.example.ai.AiScenario.ADVISOR, routeId)
        }
    )
}

@Composable
private fun ProfileTabHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    currentUser: com.google.firebase.auth.FirebaseUser?,
    vaultLocationDesc: String,
    onOpenApiHub: () -> Unit,
    onOpenRuleStudio: () -> Unit,
    onOpenAutoAccountingHub: () -> Unit,
    onOpenGestureStudio: () -> Unit,
    onOpenLedgerPreferences: () -> Unit,
    onOpenChangelog: () -> Unit,
    onCheckForUpdate: () -> Unit
) {
    val localModelState by viewModel.localModelState.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    val apiSyncState by viewModel.apiSyncState.collectAsStateWithLifecycle()
    val isMigratingMediaVault by viewModel.isMigratingMediaVault.collectAsStateWithLifecycle()
    ProfileHubScreen(
        state = dashboard,
        localModelState = localModelState,
        currentUser = currentUser,
        updateCheckState = updateCheckState,
        onOpenApiHub = onOpenApiHub,
        onOpenRuleStudio = onOpenRuleStudio,
        onOpenAutoAccountingHub = onOpenAutoAccountingHub,
        onOpenGestureStudio = onOpenGestureStudio,
        onOpenDualPhoneSync = viewModel::openDualPhoneSync,
        apiSyncConfig = apiSyncState.config,
        onOpenApiSync = viewModel::openApiSync,
        onOpenLedgerPreferences = onOpenLedgerPreferences,
        onOpenChangelog = onOpenChangelog,
        onCheckForUpdate = onCheckForUpdate,
        onSetDarkMode = viewModel::setDarkMode,
        onTogglePrivacyMask = viewModel::togglePrivacyMask,
        onSetBiometricLock = viewModel::setBiometricLock,
        onExportCsv = viewModel::exportCsvToUri,
        onExportBackup = viewModel::exportJsonBackupToUri,
        onRestoreBackup = viewModel::restoreJsonBackupFromUri,
        onExportEncryptedBackup = viewModel::exportEncryptedBackupToUri,
        onRestoreEncryptedBackup = viewModel::restoreEncryptedBackupFromUri,
        onExportMonthlyPdf = viewModel::exportMonthlyPdfToUri,
        onGeneratePdfPreview = viewModel::generatePdfPreviewFile,
        onShowMessage = { msg, warn -> viewModel.showToast(msg, isWarning = warn) },
        vaultLocationDesc = vaultLocationDesc,
        isMigratingMediaVault = isMigratingMediaVault,
        onChangeVaultTreeUri = viewModel::setAndMigrateMediaVaultTree,
        onOpenFileManager = viewModel::openFileManager
    )
}

@Composable
private fun LumaToastHost(
    viewModel: LumaViewModel,
    modifier: Modifier = Modifier
) {
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    LumaDynamicToast(
        toast = toast,
        onDismiss = viewModel::clearToast,
        modifier = modifier
    )
}

@Composable
private fun AiEngineHubOverlayHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    pendingApilotImport: com.example.ai.PendingApilotImport?,
    onDismiss: () -> Unit
) {
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val localModelState by viewModel.localModelState.collectAsStateWithLifecycle()
    val aiConcurrencyStats by viewModel.aiConcurrencyStats.collectAsStateWithLifecycle()
    val modelStoreState by viewModel.modelStoreState.collectAsStateWithLifecycle()
    val ppOcrV4State by viewModel.ppOcrV4State.collectAsStateWithLifecycle()
    val ocrBenchmarkRuns by viewModel.ocrBenchmarkRuns.collectAsStateWithLifecycle()
    val ocrBenchmarkRunning by viewModel.ocrBenchmarkRunning.collectAsStateWithLifecycle()
    AiEngineHubDialog(
        state = dashboard,
        aiState = aiState,
        localModelState = localModelState,
        aiConcurrencyStats = aiConcurrencyStats,
        modelStoreState = modelStoreState,
        modelStoreCatalog = viewModel.modelStoreCatalog,
        pendingApilotImport = pendingApilotImport,
        onDismiss = onDismiss,
        onSetScenarioRoute = viewModel::setScenarioRouting,
        onSetProfileAsDefault = viewModel::setProfileAsDefaultForAll,
        onSetProfileDefaultModel = viewModel::setProfileDefaultModel,
        onSaveCustomProvider = viewModel::saveCustomProvider,
        onFetchProviderModels = viewModel::fetchProviderModels,
        onDeleteCustomProfile = viewModel::deleteCustomApiProfile,
        onTestProfile = viewModel::testApiProfile,
        onEncodeApilotExportJson = viewModel::encodeApilotExportJson,
        onStageApilotImportFromIntent = viewModel::stageApilotImportFromIntent,
        onStageApilotImportFromUri = viewModel::stageApilotImportFromUri,
        onStageApilotImportFromJson = { json -> viewModel.stageApilotImportFromJson(json) },
        onConfirmApilotImport = viewModel::confirmPendingApilotImport,
        onDismissApilotImport = viewModel::dismissPendingApilotImport,
        onShowMessage = { msg, warn -> viewModel.showToast(msg, isWarning = warn) },
        onSelectMirrorSource = viewModel::selectModelMirrorSource,
        onSelectModelFolder = viewModel::selectCustomModelFolder,
        onResetModelFolder = viewModel::resetModelFolderToDefault,
        onCleanupModelCache = viewModel::cleanupModelCache,
        onDownloadStoreModel = viewModel::downloadStoreModel,
        onPauseStoreDownload = viewModel::pauseStoreModelDownload,
        onCancelStoreDownload = viewModel::cancelStoreModelDownload,
        onActivateStoreModel = viewModel::activateDownloadedStoreModel,
        onDeleteStoreModel = viewModel::deleteDownloadedStoreModel,
        onImportLocalModel = viewModel::importLocalModelFromUri,
        onToggleLocalGpu = viewModel::toggleLocalModelGpu,
        onClearLocalModel = viewModel::clearLocalModel,
        onSetRuleFirstEnabled = viewModel::setRuleFirstEnabled,
        onSetReceiptCloudVisionFallback = viewModel::setReceiptCloudVisionFallback,
        onSaveCustomApilotPackage = viewModel::setApilotCustomPackageName,
        onDeleteLearnedRule = viewModel::deleteLearnedRule,
        onClearAllLearnedRules = viewModel::clearAllLearnedRules,
        ppOcrV4State = ppOcrV4State,
        ocrBenchmarkRuns = ocrBenchmarkRuns,
        ocrBenchmarkRunning = ocrBenchmarkRunning,
        onUpdateLocalOcrTuning = viewModel::updateLocalOcrTuning,
        onResetLocalOcrTuning = viewModel::resetLocalOcrTuning,
        onDownloadPpOcrV4 = viewModel::downloadPpOcrV4Models,
        onDeletePpOcrV4 = viewModel::deletePpOcrV4Models,
        onRunOcrBenchmark = viewModel::runOcrTuningBenchmark,
        onClearOcrBenchmarks = viewModel::clearOcrBenchmarkRuns,
        onUpdateCloudModelPool = viewModel::updateCloudModelPool,
        onApplyCloudPoolToAllScenarios = viewModel::applyCloudPoolToAllScenarios
    )
}

@Composable
private fun LedgerPreferencesOverlayHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    currentUser: com.google.firebase.auth.FirebaseUser?,
    onDismiss: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit
) {
    val cloudLiveStatus by viewModel.cloudLiveStatus.collectAsStateWithLifecycle()
    val isCloudSyncing by viewModel.isCloudSyncing.collectAsStateWithLifecycle()
    LedgerPreferencesDialog(
        state = dashboard,
        currentUser = currentUser,
        cloudLiveStatus = cloudLiveStatus,
        isCloudSyncing = isCloudSyncing,
        onDismiss = onDismiss,
        onSignInGoogle = onSignInGoogle,
        onSignOutGoogle = onSignOutGoogle,
        onPushToCloud = viewModel::pushLocalDataToCloud,
        onPullFromCloud = viewModel::pullCloudDataToLocal,
        onCreateLedger = viewModel::createLedger,
        onDeleteLedger = viewModel::deleteLedger,
        onSetPaydayStartDay = viewModel::setPaydayStartDay,
        onSetBudgetRolloverEnabled = viewModel::setBudgetRolloverEnabled,
        onSaveQuickTemplate = viewModel::saveQuickTemplate,
        onDeleteQuickTemplate = viewModel::deleteQuickTemplate,
        onExecuteQuickTemplate = viewModel::executeQuickTemplate
    )
}

@Composable
private fun DualPhoneSyncOverlayHost(
    activity: FragmentActivity,
    viewModel: LumaViewModel
) {
    val dualPhoneSyncState by viewModel.dualPhoneSyncState.collectAsStateWithLifecycle()
    DualPhoneSyncScreen(
        activity = activity,
        syncState = dualPhoneSyncState,
        coordinator = viewModel.dualPhoneSyncCoordinator,
        onShowToast = { msg, warn -> viewModel.showToast(msg, isWarning = warn) },
        onDismiss = viewModel::closeDualPhoneSync
    )
}

@Composable
private fun ApiSyncOverlayHost(viewModel: LumaViewModel) {
    val apiSyncState by viewModel.apiSyncState.collectAsStateWithLifecycle()
    ApiSyncScreen(
        syncState = apiSyncState,
        coordinator = viewModel.apiSyncCoordinator,
        onShowToast = { msg, warn -> viewModel.showToast(msg, isWarning = warn) },
        onDismiss = viewModel::closeApiSync
    )
}

@Composable
private fun MediaVaultOverlayHost(
    viewModel: LumaViewModel,
    allTransactions: List<com.example.data.TransactionEntity>,
    vaultLocationDesc: String
) {
    val vaultCompressionProgress by viewModel.vaultCompressionProgress.collectAsStateWithLifecycle()
    com.example.ui.screens.MediaVaultManagerScreen(
        allTransactions = allTransactions,
        mediaVaultManager = viewModel.mediaVaultManager,
        vaultLocationDesc = vaultLocationDesc,
        compressionProgress = vaultCompressionProgress,
        onCompressAttachments = viewModel::compressVaultAttachments,
        onRestoreAttachments = viewModel::restoreVaultAttachments,
        onPurgeBackups = viewModel::purgeVaultCompressionBackups,
        onPurgeExpiredBackups = viewModel::purgeExpiredVaultBackups,
        onDeleteAttachments = viewModel::deleteVaultAttachments,
        onDismiss = viewModel::closeFileManager
    )
}

@Composable
private fun QuickEntryOverlayHost(
    viewModel: LumaViewModel,
    dashboard: com.example.viewmodel.FinanceDashboardState,
    vaultLocationDesc: String,
    onOpenRuleStudio: () -> Unit
) {
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val quickEntryTab by viewModel.quickEntryTab.collectAsStateWithLifecycle()
    val quickEntryInitialFlowIdx by viewModel.quickEntryInitialFlowIdx.collectAsStateWithLifecycle()
    val editingTx by viewModel.editingTransaction.collectAsStateWithLifecycle()
    val incomingText by viewModel.incomingSharedText.collectAsStateWithLifecycle()
    val incomingImage by viewModel.incomingSharedImageUri.collectAsStateWithLifecycle()
    val backgroundParseRunningCount by viewModel.backgroundParseRunningCount.collectAsStateWithLifecycle()
    val memoryBridge = rememberScopedMemoryBridge(viewModel, vaultLocationDesc)
    QuickEntrySheet(
        state = dashboard,
        aiState = aiState,
        initialTab = quickEntryTab,
        initialManualFlowIdx = quickEntryInitialFlowIdx,
        editingTx = editingTx,
        incomingText = incomingText,
        incomingImageUri = incomingImage,
        backgroundParseRunningCount = backgroundParseRunningCount,
        onDismiss = viewModel::closeQuickEntry,
        onSaveSingle = viewModel::saveTransaction,
        onSaveQuickTemplate = viewModel::saveQuickTemplate,
        onCreateCustomCategory = viewModel::createCustomCategory,
        onDeleteCustomCategory = viewModel::deleteCustomCategory,
        onAddCustomTags = viewModel::addCustomTags,
        onParseNaturalText = viewModel::parseNaturalLanguage,
        onParseLocalTextOnly = viewModel::parseNaturalLanguageLocalOnly,
        onParseReceiptUris = { uris, caption, forceAi ->
            viewModel.parseReceiptUris(uris, caption, forceAi)
        },
        onCancelActiveParse = viewModel::cancelActiveParse,
        onEnqueueBackgroundParseText = viewModel::enqueueBackgroundParseText,
        onEnqueueBackgroundParseReceipts = viewModel::enqueueBackgroundParseReceipts,
        onUpdateDraft = viewModel::updateParsedDraft,
        onSaveBatchDrafts = viewModel::saveParsedDraftsBatch,
        onPreviewLocalRules = viewModel::previewLocalRules,
        onOpenRuleStudio = onOpenRuleStudio,
        onSetReceiptCloudVisionFallback = viewModel::setReceiptCloudVisionFallback,
        onSetScenarioRoute = viewModel::setScenarioRouting,
        memoryBridge = memoryBridge,
        wrapInDialogSheet = false
    )
}

@Composable
private fun UpdateDialogOverlayHost(
    viewModel: LumaViewModel,
    repoSlug: String,
    onOpenChangelog: () -> Unit,
    onDismiss: () -> Unit
) {
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    UpdateCheckDialog(
        state = updateCheckState,
        repoSlug = repoSlug,
        onSaveRepoAndCheck = viewModel::saveUpdateRepoAndCheck,
        onRetryCheck = { viewModel.checkForAppUpdate() },
        onDownloadUpdate = viewModel::downloadLatestUpdate,
        onOpenChangelog = onOpenChangelog,
        onDismiss = onDismiss
    )
}
