package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sync.AccountBalanceMergePolicy
import com.example.sync.ApiSyncAuthMode
import com.example.sync.ApiSyncCoordinator
import com.example.sync.ApiSyncEndpointValidator
import com.example.sync.ApiSyncHttpWriteMethod
import com.example.sync.ApiSyncPhase
import com.example.sync.ApiSyncProtocol
import com.example.sync.ApiSyncUiState
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaImeBottomPadding
import com.example.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ApiSyncScreen(
    syncState: ApiSyncUiState,
    coordinator: ApiSyncCoordinator,
    onShowToast: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
        ApiSyncEmbeddedPane(
            syncState = syncState,
            coordinator = coordinator,
            onShowToast = onShowToast,
            showHeader = true,
            onDismiss = onDismiss,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .lumaImeBottomPadding()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiSyncEmbeddedPane(
    syncState: ApiSyncUiState,
    coordinator: ApiSyncCoordinator,
    onShowToast: (String, Boolean) -> Unit,
    showHeader: Boolean = false,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val cfg = syncState.config

    var protocol by remember(cfg.protocol) { mutableStateOf(cfg.protocol) }
    var endpointUrl by remember(cfg.endpointUrl) { mutableStateOf(cfg.endpointUrl) }
    var writeMethod by remember(cfg.writeMethod) { mutableStateOf(cfg.writeMethod) }
    var authMode by remember(cfg.authMode) { mutableStateOf(cfg.authMode) }
    var customHeaderName by remember(cfg.customHeaderName) { mutableStateOf(cfg.customHeaderName) }
    var basicUsername by remember(cfg.basicUsername) { mutableStateOf(cfg.basicUsername) }

    // Write-only secret edit buffers (never display decrypted stored secrets in plain text by default)
    var authTokenInput by remember { mutableStateOf("") }
    var basicPasswordInput by remember { mutableStateOf("") }
    var hmacSecretInput by remember { mutableStateOf("") }
    var e2eePassphraseInput by remember { mutableStateOf("") }
    var clearHmacSecret by remember { mutableStateOf(false) }
    var clearE2eePassphrase by remember { mutableStateOf(false) }
    var showSecrets by remember { mutableStateOf(false) }

    var allowPrivateLanHttp by remember(cfg.allowPrivateLanHttp) { mutableStateOf(cfg.allowPrivateLanHttp) }
    var verifyServerHmac by remember(cfg.verifyServerHmacWhenPresent) { mutableStateOf(cfg.verifyServerHmacWhenPresent) }
    var includeCategoriesAndTags by remember(cfg.includeCategoriesAndTags) { mutableStateOf(cfg.includeCategoriesAndTags) }
    var includeRulesAndMemory by remember(cfg.includeRulesAndMemory) { mutableStateOf(cfg.includeRulesAndMemory) }
    var balancePolicy by remember(cfg.balancePolicy) { mutableStateOf(cfg.balancePolicy) }
    var showProtocolSpec by remember { mutableStateOf(false) }

    val urlValidation = remember(endpointUrl, allowPrivateLanHttp) {
        ApiSyncEndpointValidator.validate(endpointUrl, allowPrivateLanHttp)
    }

    LaunchedEffect(cfg.encryptedAuthToken, cfg.encryptedBasicPassword, cfg.encryptedHmacSecret, cfg.encryptedE2eePassphrase) {
        clearHmacSecret = false
        clearE2eePassphrase = false
    }

    val saveCurrentForm: ((Boolean) -> Unit) -> Unit = { onSaved ->
        coordinator.saveConfig(
            protocol = protocol,
            endpointUrl = endpointUrl,
            writeMethod = writeMethod,
            authMode = authMode,
            customHeaderName = customHeaderName,
            basicUsername = basicUsername,
            newAuthTokenPlain = authTokenInput.takeIf { it.isNotBlank() },
            newBasicPasswordPlain = basicPasswordInput.takeIf { it.isNotBlank() },
            newHmacSecretPlain = hmacSecretInput.takeIf { it.isNotBlank() },
            newE2eePassphrasePlain = e2eePassphraseInput.takeIf { it.isNotBlank() },
            clearHmacSecret = clearHmacSecret,
            clearE2eePassphrase = clearE2eePassphrase,
            allowPrivateLanHttp = allowPrivateLanHttp,
            verifyServerHmacWhenPresent = verifyServerHmac,
            includeCategoriesAndTags = includeCategoriesAndTags,
            includeRulesAndMemory = includeRulesAndMemory,
            balancePolicy = balancePolicy
        ) { ok, msg ->
            onShowToast(msg, !ok)
            if (ok) {
                authTokenInput = ""
                basicPasswordInput = ""
                hmacSecretInput = ""
                e2eePassphraseInput = ""
                clearHmacSecret = false
                clearE2eePassphrase = false
            }
            onSaved(ok)
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, top = if (showHeader) 14.dp else 6.dp, end = 16.dp, bottom = 56.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (showHeader) {
            item {
                LumaModalHeader(
                    eyebrow = "ENCRYPTED API SYNC",
                    title = "API 安全同步中心",
                    subtitle = "自定义 REST API 与 WebDAV 双向去重同步 · 全程端到端加密可选",
                    onDismiss = onDismiss
                )
            }
        }

            // 1. Security Posture Hero Card
            item {
                LumaAuroraHeroCard(accentPrimary = if (cfg.hasE2eeEnabled) luma.incomeGreen else luma.sapphire) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = syncState.statusHeadline,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color(0xFFF6F5F1),
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = syncState.statusDetail,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.74f)
                            )
                        }
                        if (syncState.isBusy) {
                            Spacer(Modifier.width(10.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.2.dp,
                                color = Color(0xFFD4B98C)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SecurityPostureBadge(
                            label = if (urlValidation.isHttps || endpointUrl.isBlank()) "HTTPS/TLS 强校验" else "内网私网通道",
                            active = true
                        )
                        SecurityPostureBadge(label = "Keystore 硬件加密凭证", active = true)
                        SecurityPostureBadge(label = "防重定向令牌防泄漏", active = true)
                        SecurityPostureBadge(
                            label = if (cfg.hasHmacEnabled || hmacSecretInput.isNotBlank()) "HMAC-SHA256 签名已开" else "HMAC 签名可选",
                            active = cfg.hasHmacEnabled || hmacSecretInput.isNotBlank()
                        )
                        SecurityPostureBadge(
                            label = if (cfg.hasE2eeEnabled || e2eePassphraseInput.isNotBlank()) "AES-256-GCM 零知识加密" else "E2EE 加密可选",
                            active = cfg.hasE2eeEnabled || e2eePassphraseInput.isNotBlank()
                        )
                    }

                    if (cfg.lastSyncedAtMs > 0L) {
                        val timeText = remember(cfg.lastSyncedAtMs) {
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(cfg.lastSyncedAtMs))
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "上次同步：$timeText · ${cfg.lastSyncSummary.ifBlank { "已完成" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD4B98C)
                        )
                    }
                }
            }

            // 2. Active Diff Preview Card (Preview-before-write safety gate!)
            if (syncState.phase == ApiSyncPhase.DIFF_PREVIEW && syncState.diffReport != null) {
                item {
                    val diff = syncState.diffReport
                    LumaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("双向差异与去重预览", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Text(
                                text = "取消",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary,
                                modifier = Modifier.clickable { coordinator.clearPreviewOrError() }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DiffMetricTile(
                                title = "本机新增账单",
                                value = "+${diff.newTransactions.size}",
                                color = luma.incomeGreen,
                                modifier = Modifier.weight(1f)
                            )
                            DiffMetricTile(
                                title = "自动去重跳过",
                                value = "${diff.totalDuplicateTxCount}",
                                color = luma.sapphire,
                                modifier = Modifier.weight(1f)
                            )
                            DiffMetricTile(
                                title = "新增账户/账本",
                                value = "+${diff.newAccounts.size + diff.newLedgers.size}",
                                color = luma.champagne,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (diff.exactDuplicateTxCount > 0 || diff.fuzzyDuplicateTxCount > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "双层去重详情：精确哈希跳过 ${diff.exactDuplicateTxCount} 笔 · ±120秒同笔支付智能去重 ${diff.fuzzyDuplicateTxCount} 笔",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Text("已有账户余额合并策略", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        LumaSegmentedControl(
                            items = listOf("对齐对端余额", "按流水调账", "不改余额"),
                            selectedIndex = when (balancePolicy) {
                                AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES -> 0
                                AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA -> 1
                                AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES -> 2
                            },
                            onSelect = { idx ->
                                balancePolicy = when (idx) {
                                    0 -> AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES
                                    1 -> AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA
                                    else -> AccountBalanceMergePolicy.KEEP_EXISTING_BALANCES
                                }
                            }
                        )

                        Spacer(Modifier.height(12.dp))
                        LumaPrimaryButton(
                            text = if (syncState.pendingPushAfterMerge) "确认合并并安全推送至 API" else "确认仅合并至本机",
                            icon = LumaIcons.CheckCircleOutline,
                            onClick = { coordinator.confirmAndCommitPreview(balancePolicy) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_sync_confirm_commit_button")
                        )
                    }
                }
            }

            // 3. Quick Sync Actions Card
            item {
                LumaGlassCard {
                    Text("执行同步操作", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "推荐始终使用「双向安全同步」，先拉取并预览差异与去重数量，确认后再原子合并并回推。",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    LumaPrimaryButton(
                        text = if (syncState.phase == ApiSyncPhase.PULLING) "正在拉取与去重比对…" else "双向安全同步（先预览差异）",
                        icon = LumaIcons.Sync,
                        isLoading = syncState.phase == ApiSyncPhase.PULLING || syncState.phase == ApiSyncPhase.COMMITTING,
                        enabled = !syncState.isBusy && urlValidation.isValid,
                        onClick = {
                            saveCurrentForm { ok ->
                                if (ok) coordinator.startSyncPreview(pushAfterMerge = true)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_sync_bidirectional_button")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LumaFrostedButton(
                            text = "仅拉取预览",
                            icon = LumaIcons.CloudDownload,
                            horizontalPadding = 10.dp,
                            enabled = !syncState.isBusy && urlValidation.isValid,
                            onClick = {
                                saveCurrentForm { ok ->
                                    if (ok) coordinator.startSyncPreview(pushAfterMerge = false)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("api_sync_pull_only_button")
                        )
                        LumaFrostedButton(
                            text = "直接推送快照",
                            icon = LumaIcons.CloudUpload,
                            horizontalPadding = 10.dp,
                            enabled = !syncState.isBusy && urlValidation.isValid,
                            onClick = {
                                saveCurrentForm { ok ->
                                    if (ok) coordinator.pushDirectSnapshot()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("api_sync_push_direct_button")
                        )
                    }

                    syncState.errorMessage?.let { err ->
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.expenseCoral.copy(alpha = 0.12f))
                                .border(0.7.dp, luma.expenseCoral.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        ) {
                            Text(err, style = MaterialTheme.typography.labelMedium, color = luma.expenseCoral)
                        }
                    }

                    syncState.checkResult?.let { chk ->
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.incomeGreen.copy(alpha = 0.11f))
                                .border(0.7.dp, luma.incomeGreen.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        ) {
                            Text(chk.message, style = MaterialTheme.typography.labelMedium, color = luma.incomeGreen)
                        }
                    }
                }
            }

            // 4. Endpoint, Auth & Security Encryption Configuration
            item {
                LumaGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("接口地址与安全凭证", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Text(
                            text = if (showSecrets) "隐藏输入" else "显示输入",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { showSecrets = !showSecrets }
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    Text("同步协议类型", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    LumaSegmentedControl(
                        items = ApiSyncProtocol.entries.map { it.label },
                        selectedIndex = ApiSyncProtocol.entries.indexOf(protocol).coerceAtLeast(0),
                        onSelect = { idx ->
                            val picked = ApiSyncProtocol.entries[idx]
                            protocol = picked
                            if (picked == ApiSyncProtocol.WEBDAV_FILE && authMode == ApiSyncAuthMode.BEARER_TOKEN) {
                                authMode = ApiSyncAuthMode.BASIC_AUTH
                            }
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(protocol.subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)

                    Spacer(Modifier.height(10.dp))
                    LumaTextField(
                        value = endpointUrl,
                        onValueChange = { endpointUrl = it },
                        label = if (protocol == ApiSyncProtocol.WEBDAV_FILE) "WebDAV 文件 HTTPS 地址" else "REST 同步接口 HTTPS 地址",
                        placeholder = if (protocol == ApiSyncProtocol.WEBDAV_FILE) {
                            "https://dav.example.com/dav/ww.folio/sync.json"
                        } else {
                            "https://sync.example.com/api/v1/luma-sync"
                        },
                        modifier = Modifier.testTag("api_sync_endpoint_input")
                    )

                    if (endpointUrl.isNotBlank()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = if (urlValidation.isValid) {
                                if (urlValidation.isHttps) "✓ 已通过 HTTPS 安全地址校验"
                                else "✓ 已通过局域网私网地址校验（建议生产环境升级 HTTPS）"
                            } else {
                                "⚠ ${urlValidation.errorMessage}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (urlValidation.isValid) luma.incomeGreen else luma.expenseCoral
                        )
                    }

                    if (protocol == ApiSyncProtocol.REST_JSON) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("推送 HTTP 方法", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                            Box(modifier = Modifier.width(150.dp)) {
                                LumaSegmentedControl(
                                    items = listOf("PUT", "POST"),
                                    selectedIndex = if (writeMethod == ApiSyncHttpWriteMethod.PUT) 0 else 1,
                                    onSelect = { writeMethod = if (it == 0) ApiSyncHttpWriteMethod.PUT else ApiSyncHttpWriteMethod.POST }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("鉴权方式（所有密钥仅存于 Android Keystore）", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    LumaSegmentedControl(
                        items = ApiSyncAuthMode.entries.map { it.label },
                        selectedIndex = ApiSyncAuthMode.entries.indexOf(authMode).coerceAtLeast(0),
                        onSelect = { authMode = ApiSyncAuthMode.entries[it] }
                    )

                    Spacer(Modifier.height(10.dp))
                    val maskTransform = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()
                    when (authMode) {
                        ApiSyncAuthMode.BEARER_TOKEN -> {
                            LumaTextField(
                                value = authTokenInput,
                                onValueChange = { authTokenInput = it },
                                label = if (cfg.encryptedAuthToken.isNotBlank()) "Bearer Token（已加密保存，留空保持不变）" else "Bearer Token",
                                placeholder = if (cfg.encryptedAuthToken.isNotBlank()) "••••••••（输入新令牌可覆盖）" else "输入服务端颁发的 API Token",
                                visualTransformation = maskTransform,
                                modifier = Modifier.testTag("api_sync_token_input")
                            )
                        }
                        ApiSyncAuthMode.CUSTOM_HEADER -> {
                            LumaTextField(
                                value = customHeaderName,
                                onValueChange = { customHeaderName = it },
                                label = "自定义鉴权请求头名称",
                                placeholder = "X-API-Key",
                                modifier = Modifier.testTag("api_sync_header_name_input")
                            )
                            Spacer(Modifier.height(8.dp))
                            LumaTextField(
                                value = authTokenInput,
                                onValueChange = { authTokenInput = it },
                                label = if (cfg.encryptedAuthToken.isNotBlank()) "密钥值（已加密保存，留空保持不变）" else "请求头密钥值",
                                placeholder = if (cfg.encryptedAuthToken.isNotBlank()) "••••••••（输入新密钥可覆盖）" else "输入 API Key",
                                visualTransformation = maskTransform,
                                modifier = Modifier.testTag("api_sync_token_input")
                            )
                        }
                        ApiSyncAuthMode.BASIC_AUTH -> {
                            LumaTextField(
                                value = basicUsername,
                                onValueChange = { basicUsername = it },
                                label = "WebDAV / Basic 用户名",
                                placeholder = "如邮箱或 NAS 用户名",
                                modifier = Modifier.testTag("api_sync_basic_user_input")
                            )
                            Spacer(Modifier.height(8.dp))
                            LumaTextField(
                                value = basicPasswordInput,
                                onValueChange = { basicPasswordInput = it },
                                label = if (cfg.encryptedBasicPassword.isNotBlank()) "应用专用密码（已加密保存，留空不变）" else "应用专用密码",
                                placeholder = if (cfg.encryptedBasicPassword.isNotBlank()) "••••••••（输入新密码可覆盖）" else "建议使用独立应用密码",
                                visualTransformation = maskTransform,
                                modifier = Modifier.testTag("api_sync_basic_pass_input")
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = luma.hairline)
                    Spacer(Modifier.height(12.dp))

                    Text("高阶安全加固（推荐开启）", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                    Spacer(Modifier.height(8.dp))

                    // Zero-Knowledge E2EE Passphrase
                    LumaTextField(
                        value = e2eePassphraseInput,
                        onValueChange = {
                            e2eePassphraseInput = it
                            if (it.isNotEmpty()) clearE2eePassphrase = false
                        },
                        label = when {
                            clearE2eePassphrase -> "端到端加密口令（保存后将关闭 E2EE）"
                            cfg.hasE2eeEnabled -> "端到端加密口令 AES-256-GCM（已开启，留空不变）"
                            else -> "端到端加密口令（可选，≥6位，开启后服务端零知情）"
                        },
                        placeholder = if (cfg.hasE2eeEnabled) "••••••••（两台手机填相同口令即可互通解密）" else "设置后账单在本机先加密再上传",
                        visualTransformation = maskTransform,
                        modifier = Modifier.testTag("api_sync_e2ee_input")
                    )
                    if (cfg.hasE2eeEnabled && !clearE2eePassphrase) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "清除已保存的 E2EE 加密口令",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.expenseCoral,
                            modifier = Modifier.clickable { clearE2eePassphrase = true }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // Optional HMAC-SHA256 Signing Secret
                    LumaTextField(
                        value = hmacSecretInput,
                        onValueChange = {
                            hmacSecretInput = it
                            if (it.isNotEmpty()) clearHmacSecret = false
                        },
                        label = when {
                            clearHmacSecret -> "HMAC-SHA256 签名密钥（保存后将关闭）"
                            cfg.hasHmacEnabled -> "HMAC-SHA256 请求签名密钥（已开启，留空不变）"
                            else -> "HMAC-SHA256 防篡改签名密钥（可选）"
                        },
                        placeholder = if (cfg.hasHmacEnabled) "••••••••（已启用防重放与完整性签名）" else "自建 API 防重放校验密钥",
                        visualTransformation = maskTransform,
                        modifier = Modifier.testTag("api_sync_hmac_input")
                    )
                    if (cfg.hasHmacEnabled && !clearHmacSecret) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "清除已保存的 HMAC 签名密钥",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.expenseCoral,
                            modifier = Modifier.clickable { clearHmacSecret = true }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    ApiSyncToggleRow(
                        title = "校验服务端响应 HMAC 签名",
                        subtitle = "当服务端返回 X-Luma-Signature 时强制验证签名与 ±300 秒时间戳",
                        checked = verifyServerHmac,
                        onCheckedChange = { verifyServerHmac = it }
                    )
                    ApiSyncToggleRow(
                        title = "允许局域网内网 HTTP（仅限私网 IP）",
                        subtitle = "仅放行 192.168.x.x / 10.x.x.x / 172.16-31.x.x / localhost；公网永远强制 HTTPS",
                        checked = allowPrivateLanHttp,
                        onCheckedChange = { allowPrivateLanHttp = it }
                    )
                    ApiSyncToggleRow(
                        title = "同步自定义分类与常用 #标签",
                        subtitle = "跨设备保持自定义消费分类图标、配色与标签一致",
                        checked = includeCategoriesAndTags,
                        onCheckedChange = { includeCategoriesAndTags = it }
                    )
                    ApiSyncToggleRow(
                        title = "同步本地规则与自学习纠错记忆",
                        subtitle = "将规则工坊与商户外号纠错偏好一并加密同步",
                        checked = includeRulesAndMemory,
                        onCheckedChange = { includeRulesAndMemory = it }
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LumaFrostedButton(
                            text = "加密保存配置",
                            icon = LumaIcons.CheckCircleOutline,
                            horizontalPadding = 10.dp,
                            enabled = !syncState.isBusy && urlValidation.isValid,
                            onClick = { saveCurrentForm {} },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("api_sync_save_config_button")
                        )
                        LumaPrimaryButton(
                            text = if (syncState.phase == ApiSyncPhase.TESTING) "测试中…" else "测试安全连接",
                            icon = LumaIcons.CloudDone,
                            isLoading = syncState.phase == ApiSyncPhase.TESTING,
                            enabled = !syncState.isBusy && urlValidation.isValid,
                            onClick = {
                                saveCurrentForm { ok ->
                                    if (ok) coordinator.testConnection()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("api_sync_test_connection_button")
                        )
                    }
                }
            }

            // 5. Expandable Protocol Spec Card for Self-Hosters
            item {
                LumaGlassCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showProtocolSpec = !showProtocolSpec },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("自建同步 API 接口规范（开发者参考）", style = MaterialTheme.typography.titleSmall, color = luma.textPrimary)
                            Text("查看请求头、HMAC 签名算法与 GET/PUT 契约", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                        }
                        Text(
                            text = if (showProtocolSpec) "收起" else "展开",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    AnimatedVisibility(visible = showProtocolSpec) {
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(luma.subtleFill)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = ApiSyncCoordinator.PROTOCOL_SPEC_TEMPLATE.trim(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            LumaFrostedButton(
                                text = "复制接口安全协议规范",
                                icon = LumaIcons.ContentCopy,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("LumaApiSyncSpec", ApiSyncCoordinator.PROTOCOL_SPEC_TEMPLATE.trim()))
                                    onShowToast("已复制 API 同步协议规范到剪贴板", false)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

@Composable
private fun SecurityPostureBadge(label: String, active: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (active) Color(0xFF4ADE80).copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.08f)
            )
            .border(
                width = 0.6.dp,
                color = if (active) Color(0xFF4ADE80).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(9.dp)
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) Color(0xFFBBF7D0) else Color.White.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiffMetricTile(
    title: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.10f))
            .border(0.6.dp, color.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = color,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ApiSyncToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
