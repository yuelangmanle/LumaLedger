package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiEngineType
import com.example.ai.ApiProfile
import com.example.ai.ApilotAndroidBridge
import com.example.ai.ApilotTransferProfile
import com.example.ai.PendingApilotImport
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.components.lumaTactilePress
import com.example.ui.theme.LocalLumaColors

/**
 * Bidirectional Apilot Ecosystem Interop Card shown at the top of the Cloud API tab.
 * Supports V2 `apiProfiles` one-time Content URI push/pull, `GRANT_GATEWAY` local gateway auth,
 * and universal JSON file / clipboard exchange for cross-platform (Android + Desktop) Apilot users.
 */
@Composable
fun ApilotBridgeHubCard(
    customProviderCount: Int,
    customApilotPackage: String = "",
    onSaveCustomApilotPackage: (String) -> Unit = {},
    onPickFromApilot: () -> Unit,
    onOpenExportToApilot: () -> Unit,
    onGrantApilotGateway: () -> Unit,
    onOpenJsonTransfer: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var showPackageConfig by remember { mutableStateOf(false) }
    var packageInput by remember(customApilotPackage) { mutableStateOf(customApilotPackage) }
    val detectedPackages = remember(customApilotPackage) {
        ApilotAndroidBridge.detectInstalledApilotPackages(context, customApilotPackage)
    }

    LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Apilot 双向生态互联",
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.champagne.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "V2 协议",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(
                    text = when {
                        detectedPackages.isNotEmpty() -> "已探测到本机包名：${detectedPackages.first()} · 密钥默认不外发"
                        customApilotPackage.isNotBlank() -> "已指定包名：$customApilotPackage · 密钥默认不外发"
                        else -> "支持双向互传多模型方案与本地网关授权 · 密钥默认不外发"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (detectedPackages.isNotEmpty()) luma.incomeGreen else luma.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (showPackageConfig) "收起包名" else "指定包名",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showPackageConfig = !showPackageConfig }
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                        .testTag("apilot_toggle_custom_pkg")
                )
                Text(
                    text = "GitHub ↗",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ApilotAndroidBridge.APILOT_GITHUB_URL)))
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = showPackageConfig,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "若手机已装 Apilot 仍提示未检测到，可手动填写其 Android 包名（可在系统「应用信息」或包名查看器看到）：",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
                LumaTextField(
                    value = packageInput,
                    onValueChange = { packageInput = it },
                    label = "本机 Apilot 包名（留空则自动轮询）",
                    placeholder = "例如 com.apilot 或 com.yuelangmanle.apilot",
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("apilot_custom_pkg_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("com.example.api_manager", "com.apilot", "com.yuelangmanle.apilot").forEach { preset ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (packageInput.trim() == preset) luma.champagne.copy(alpha = 0.20f)
                                    else luma.glassSurface
                                )
                                .border(
                                    0.6.dp,
                                    if (packageInput.trim() == preset) luma.champagne else luma.glassBorderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    packageInput = preset
                                    onSaveCustomApilotPackage(preset)
                                }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = preset.substringAfterLast('.'),
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textPrimary
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.16f))
                            .clickable {
                                onSaveCustomApilotPackage(packageInput.trim())
                                showPackageConfig = false
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("apilot_save_custom_pkg")
                    ) {
                        Text(
                            text = "保存",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.incomeGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ApilotActionTile(
                title = "从 Apilot 导入",
                subtitle = "授权读取配置",
                accent = luma.incomeGreen,
                onClick = onPickFromApilot,
                modifier = Modifier
                    .weight(1f)
                    .testTag("apilot_pick_button")
            )
            ApilotActionTile(
                title = "发送到 Apilot",
                subtitle = if (customProviderCount > 0) "已配 $customProviderCount 个服务商" else "暂无可发方案",
                accent = luma.champagne,
                onClick = onOpenExportToApilot,
                modifier = Modifier
                    .weight(1f)
                    .testTag("apilot_push_button")
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ApilotActionTile(
                title = "接入本地网关",
                subtitle = "GRANT_GATEWAY",
                accent = luma.champagne,
                onClick = onGrantApilotGateway,
                modifier = Modifier
                    .weight(1f)
                    .testTag("apilot_gateway_button")
            )
            ApilotActionTile(
                title = "JSON / 剪贴板",
                subtitle = "跨端文件互传",
                accent = luma.textPrimary,
                onClick = onOpenJsonTransfer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("apilot_json_transfer_button")
            )
        }
    }
}

@Composable
private fun ApilotActionTile(
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val luma = LocalLumaColors.current
    Column(
        modifier = modifier
            .lumaTactilePress(onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(luma.subtleFill)
            .border(0.7.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = luma.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Multi-select Outbound Export Dialog to push selected providers to Apilot (`IMPORT_API_CONFIGS`),
 * share as `.json` file, or copy V2 `apiProfiles` JSON.
 * Security default: `includeApiKeys = false`.
 */
@Composable
fun ApilotExportSelectionDialog(
    profiles: List<ApiProfile>,
    onDismiss: () -> Unit,
    onPushViaIntent: (selectedIds: List<String>, includeApiKeys: Boolean) -> Unit,
    onShareJsonFile: (selectedIds: List<String>, includeApiKeys: Boolean) -> Unit,
    onCopyV2Json: (selectedIds: List<String>, includeApiKeys: Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    val customProfiles = remember(profiles) {
        profiles.filter { !it.isBuiltIn && it.engineType == AiEngineType.CUSTOM_CLOUD_API }
    }
    val selectedMap = remember(customProfiles) {
        mutableStateMapOf<String, Boolean>().apply {
            customProfiles.forEach { put(it.id, true) }
        }
    }
    var includeApiKeys by remember { mutableStateOf(false) }

    val selectedIds = customProfiles.filter { selectedMap[it.id] == true }.map { it.id }

    LumaGlassDialog(
        title = "发送 API 方案至 Apilot",
        eyebrow = "APILOT V2 EXPORT",
        subtitle = "逐条勾选需要传输的服务商，仅发送你明确选中的方案（V2 一次性 Content URI 协议）",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(0.85f)
            )
            LumaPrimaryButton(
                text = "直传 Apilot (${selectedIds.size})",
                enabled = selectedIds.isNotEmpty(),
                onClick = { onPushViaIntent(selectedIds, includeApiKeys) },
                modifier = Modifier
                    .weight(1.35f)
                    .testTag("apilot_confirm_push_button")
            )
        }
    ) {
        if (customProfiles.isEmpty()) {
            Text(
                text = "当前还没有可导出的自定义云端 API 服务商，请先添加一个云端服务商后再发送。",
                style = MaterialTheme.typography.bodySmall,
                color = luma.textSecondary
            )
        } else {
            // Select all / Deselect all bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LumaGlassChip(
                    text = "全选 (${customProfiles.size})",
                    selected = selectedIds.size == customProfiles.size,
                    onClick = { customProfiles.forEach { selectedMap[it.id] = true } }
                )
                LumaGlassChip(
                    text = "全不选",
                    selected = selectedIds.isEmpty(),
                    onClick = { customProfiles.forEach { selectedMap[it.id] = false } }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                customProfiles.forEach { p ->
                    val checked = selectedMap[p.id] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (checked) luma.champagne.copy(alpha = 0.12f) else luma.subtleFill)
                            .clickable { selectedMap[p.id] = !checked }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { selectedMap[p.id] = it }
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${p.name}（${p.effectiveModels.size} 个模型）",
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = p.baseUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Explicit API Key opt-in security gate (defaults to OFF!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (includeApiKeys) luma.warningAmber.copy(alpha = 0.14f)
                        else luma.incomeGreen.copy(alpha = 0.10f)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "携带 API Key 明文（默认关闭）",
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (includeApiKeys) {
                            "注意：将把所选服务商的 API Key 一并写入传输包，请仅传给本机受信任的 Apilot"
                        } else {
                            "安全模式：仅传输地址与全部模型列表，密钥留在本地加密库不外发"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (includeApiKeys) luma.warningAmber else luma.textSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = includeApiKeys,
                    onCheckedChange = { includeApiKeys = it },
                    modifier = Modifier.testTag("apilot_include_keys_switch")
                )
            }

            // Secondary universal delivery options (JSON file / Clipboard)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LumaFrostedButton(
                    text = "分享 .json 文件",
                    enabled = selectedIds.isNotEmpty(),
                    onClick = { onShareJsonFile(selectedIds, includeApiKeys) },
                    modifier = Modifier.weight(1f)
                )
                LumaFrostedButton(
                    text = "复制 V2 JSON",
                    enabled = selectedIds.isNotEmpty(),
                    onClick = { onCopyV2Json(selectedIds, includeApiKeys) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Confirmation & Review Dialog always shown before persisting any externally received Apilot profiles.
 * Allows selecting/deselecting entries, choosing URL-based model merge, and optionally filling missing API Keys.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApilotImportReviewDialog(
    pending: PendingApilotImport,
    existingProfiles: List<ApiProfile>,
    onDismiss: () -> Unit,
    onConfirmImport: (reviewed: List<ApilotTransferProfile>, mergeByBaseUrl: Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    val itemsState = remember(pending) {
        mutableStateMapOf<Int, ApilotTransferProfile>().apply {
            pending.profiles.forEachIndexed { idx, p -> put(idx, p) }
        }
    }
    var mergeByBaseUrl by remember { mutableStateOf(true) }

    val existingUrlSet = remember(existingProfiles) {
        existingProfiles
            .filter { !it.isBuiltIn }
            .map { it.baseUrl.trim().trimEnd('/').lowercase() }
            .toSet()
    }

    val selectedCount = itemsState.values.count { it.selectedForImport }

    LumaGlassDialog(
        title = "确认导入 Apilot 方案",
        eyebrow = "APILOT V2 IMPORT",
        subtitle = "来源：${pending.sourceLabel} · 落盘前请核对服务地址、模型与密钥",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(0.85f)
            )
            LumaPrimaryButton(
                text = "确认导入 ($selectedCount)",
                enabled = selectedCount > 0,
                onClick = {
                    val finalList = pending.profiles.indices.mapNotNull { itemsState[it] }
                    onConfirmImport(finalList, mergeByBaseUrl)
                },
                modifier = Modifier
                    .weight(1.35f)
                    .testTag("apilot_confirm_import_button")
            )
        }
    ) {
        if (!pending.warningNote.isNullOrBlank()) {
            Text(
                text = pending.warningNote,
                style = MaterialTheme.typography.labelSmall,
                color = luma.warningAmber
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.subtleFill)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "相同 Base URL 自动合并模型",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "开启后不产生重复服务商，并保留本机原有加密密钥",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = mergeByBaseUrl, onCheckedChange = { mergeByBaseUrl = it })
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            pending.profiles.indices.forEach { idx ->
                val item = itemsState[idx] ?: return@forEach
                val willMerge = mergeByBaseUrl && item.baseUrl.trim().trimEnd('/').lowercase() in existingUrlSet

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (item.selectedForImport) luma.subtleFill else luma.glassSurface)
                        .border(
                            0.7.dp,
                            if (item.selectedForImport) luma.champagne.copy(alpha = 0.35f) else luma.glassBorderSubtle,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.selectedForImport,
                            onCheckedChange = { checked ->
                                itemsState[idx] = item.copy(selectedForImport = checked)
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (willMerge) luma.champagne.copy(alpha = 0.16f)
                                            else luma.incomeGreen.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (willMerge) "合并模型" else "新增",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (willMerge) luma.champagne else luma.incomeGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = item.baseUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item.effectiveModels.take(8).forEach { modelId ->
                            val isVision = modelId in item.visionModels || ApiProfile.inferModelSupportsVision(modelId)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(luma.glassSurface)
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isVision) "$modelId · 识图" else modelId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                        if (item.effectiveModels.size > 8) {
                            Text(
                                text = "+${item.effectiveModels.size - 8} 个模型",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }

                    if (item.rawApiKey.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = luma.incomeGreen,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "已随包授权 API Key（落盘时将自动通过 Keystore 加密）",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.incomeGreen
                            )
                        }
                    } else if (item.selectedForImport) {
                        LumaTextField(
                            value = item.rawApiKey,
                            onValueChange = { newKey ->
                                itemsState[idx] = item.copy(rawApiKey = newKey)
                            },
                            label = if (willMerge) "补充/替换 API Key（留空保留原有密钥）" else "API Key（对方未外发密钥，可留空稍后补填）",
                            placeholder = "sk-...",
                            visualTransformation = PasswordVisualTransformation()
                        )
                    }
                }
            }
        }
    }
}

/**
 * Universal JSON File / Clipboard Transfer Dialog (works with Android & Desktop Apilot).
 */
@Composable
fun ApilotJsonTransferDialog(
    onDismiss: () -> Unit,
    onPickJsonFile: () -> Unit,
    onParsePastedJson: (String) -> Unit,
    onOpenExportSelection: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var pastedJson by remember { mutableStateOf("") }

    LumaGlassDialog(
        title = "Apilot JSON 文件与剪贴板互传",
        eyebrow = "UNIVERSAL V2 TRANSFER",
        subtitle = "支持导入 Apilot 导出的 V2 apiProfiles / providers JSON，也可一键导出给手机或电脑端 Apilot",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.weight(0.85f)
            )
            LumaPrimaryButton(
                text = "解析并审阅导入",
                enabled = pastedJson.isNotBlank(),
                onClick = { onParsePastedJson(pastedJson) },
                modifier = Modifier
                    .weight(1.35f)
                    .testTag("apilot_parse_pasted_json_button")
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaPrimaryButton(
                text = "选择 .json 文件",
                icon = LumaIcons.CloudDownload,
                onClick = onPickJsonFile,
                modifier = Modifier.weight(1f)
            )
            LumaFrostedButton(
                text = "导出给 Apilot",
                onClick = {
                    onDismiss()
                    onOpenExportSelection()
                },
                modifier = Modifier.weight(1f)
            )
        }

        LumaTextField(
            value = pastedJson,
            onValueChange = { pastedJson = it },
            label = "或直接粘贴 Apilot JSON 配置",
            placeholder = "{ \"schemaVersion\": 2, \"apiProfiles\": [ ... ] }",
            singleLine = false,
            minLines = 4,
            modifier = Modifier.testTag("apilot_json_paste_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            LumaGlassChip(
                text = "从剪贴板粘贴",
                selected = false,
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (clipText.isNotBlank()) {
                        pastedJson = clipText
                    }
                }
            )
        }
    }
}

/**
 * Friendly fallback modal shown only when direct Apilot Intent launch throws ActivityNotFoundException.
 */
@Composable
fun ApilotInstallFallbackDialog(
    reasonMessage: String,
    customApilotPackage: String = "",
    discoveredFilters: List<ApilotAndroidBridge.DiscoveredInteropFilter> = emptyList(),
    onLaunchDiscoveredFilter: ((ApilotAndroidBridge.DiscoveredInteropFilter) -> Unit)? = null,
    onSaveCustomApilotPackageAndRetry: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onOpenJsonFallback: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    var pkgInput by remember(customApilotPackage) { mutableStateOf(customApilotPackage) }
    val detected = remember(customApilotPackage) {
        ApilotAndroidBridge.detectInstalledApilotPackages(context, customApilotPackage)
    }

    LumaGlassDialog(
        title = "未直接唤起本机 Apilot",
        eyebrow = "APILOT COMPANION",
        subtitle = reasonMessage,
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "改用 JSON 互传",
                onClick = {
                    onDismiss()
                    onOpenJsonFallback()
                },
                modifier = Modifier.weight(1f)
            )
            if (onSaveCustomApilotPackageAndRetry != null && pkgInput.isNotBlank()) {
                LumaPrimaryButton(
                    text = "按包名重试",
                    onClick = {
                        val clean = pkgInput.trim()
                        onDismiss()
                        onSaveCustomApilotPackageAndRetry(clean)
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LumaPrimaryButton(
                    text = "下载 Apilot ↗",
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ApilotAndroidBridge.APILOT_GITHUB_URL)))
                        }
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (detected.isNotEmpty()) {
                Text(
                    text = "已检测到本机已安装：${detected.joinToString("、")}。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.Medium
                )
            } else {
                Text(
                    text = "如果你已安装 Apilot（含自编译或改包名版本），可在下方填写它的包名后点击「按包名重试」；也可直接用「改用 JSON 互传」与 Apilot 无缝互通。",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary
                )
            }

            if (discoveredFilters.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.glassSurface)
                        .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "自动扫描到对方开放的跨应用入口（点选可直接尝试唤起）：",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary,
                        fontWeight = FontWeight.SemiBold
                    )
                    discoveredFilters.take(5).forEach { filter ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(luma.champagne.copy(alpha = 0.12f))
                                .clickable { onLaunchDiscoveredFilter?.invoke(filter) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = filter.summaryLabel.ifBlank { filter.activityName.substringAfterLast('.') },
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "尝试 ↗",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else if (detected.isNotEmpty()) {
                Text(
                    text = "扫描该安装包清单未发现额外对外开放的跨应用 Intent Filter，说明当前版本可能需在 Apilot 内导出 JSON 后点下方「改用 JSON 互传」。",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }

            if (onSaveCustomApilotPackageAndRetry != null) {
                LumaTextField(
                    value = pkgInput,
                    onValueChange = { pkgInput = it },
                    label = "手动指定本机 Apilot 包名",
                    placeholder = "如 com.example.api_manager / com.apilot",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

internal fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
