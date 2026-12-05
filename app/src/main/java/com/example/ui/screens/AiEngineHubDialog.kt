package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.LocalModelRuntimeState
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState

@Composable
fun AiEngineHubDialog(
    state: FinanceDashboardState,
    aiState: AiUiState,
    localModelState: LocalModelRuntimeState,
    onDismiss: () -> Unit,
    onSetScenarioRoute: (AiScenario, String) -> Unit,
    onSaveCustomProfile: (String?, String, String, String, String, Boolean, Boolean) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onTestProfile: (ApiProfile) -> Unit,
    onImportLocalModel: (Uri, Boolean) -> Unit,
    onToggleLocalGpu: (Boolean) -> Unit,
    onClearLocalModel: () -> Unit
) {
    val luma = LocalLumaColors.current
    var editingProfile by remember { mutableStateOf<ApiProfile?>(null) }
    var showAddProfileModal by remember { mutableStateOf(false) }

    val modelFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalModel(uri, state.prefs.localModelUseGpu)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("AI 引擎与 API 方案中心", style = MaterialTheme.typography.headlineMedium, color = luma.textPrimary)
                            Text("按 4 大功能场景自由指定本地大模型或云端 API", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = luma.textPrimary)
                        }
                    }
                }

                // 1. 4-Scenario Free Routing Matrix
                item {
                    LumaGlassCard {
                        Text("按功能场景自由路由", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AiScenario.entries.forEach { scenario ->
                                var menuExpanded by remember { mutableStateOf(false) }
                                val current = state.activeProfileFor(scenario)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.hairline.copy(alpha = 0.4f))
                                        .clickable { menuExpanded = true }
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(scenario.displayName, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                        Text(scenario.subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(luma.sapphire.copy(alpha = 0.14f))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = current.name.take(12),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = luma.sapphire,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false }
                                        ) {
                                            state.prefs.apiProfiles.forEach { p ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Column {
                                                            Text(p.name, fontWeight = if (p.id == current.id) FontWeight.Bold else FontWeight.Normal)
                                                            Text(p.modelName, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                                        }
                                                    },
                                                    onClick = {
                                                        onSetScenarioRoute(scenario, p.id)
                                                        menuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Local On-Device LLM (LiteRT-LM)
                item {
                    LumaGlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(LumaIcons.Memory, contentDescription = null, tint = luma.incomeGreen)
                            Text("端侧本地大模型（LiteRT-LM）", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "推荐导入 Qwen 2.5 1.5B（中文口语账单极佳）或 Gemma 3 1B 的 .litertlm 模型文件，实现 100% 离线隐私解析与对话；未导入时自动由零延迟离线规则引擎兜底。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background((if (localModelState.isReady) luma.incomeGreen else luma.sapphire).copy(alpha = 0.12f))
                                .padding(10.dp)
                        ) {
                            Column {
                                Text(
                                    text = localModelState.statusMessage,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (localModelState.isReady) luma.incomeGreen else luma.sapphire
                                )
                                if (localModelState.modelDisplayName.isNotBlank()) {
                                    Text("模型文件：${localModelState.modelDisplayName}", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                }
                                localModelState.error?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = luma.expenseCoral)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("优先使用 GPU 加速推理（不支持时自动回退 CPU）", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary, modifier = Modifier.weight(1f))
                            Switch(
                                checked = state.prefs.localModelUseGpu,
                                onCheckedChange = onToggleLocalGpu
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { modelFileLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_local_model_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = luma.incomeGreen)
                            ) {
                                Icon(LumaIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("导入 .litertlm 模型")
                            }
                            if (state.prefs.localModelPath.isNotBlank()) {
                                OutlinedButton(
                                    onClick = onClearLocalModel,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("卸载")
                                }
                            }
                        }
                    }
                }

                // 3. Cloud API Profiles Library
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("API 方案库（端内 Keystore 加密）", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                        Button(
                            onClick = { showAddProfileModal = true },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = luma.fabContainer,
                                contentColor = luma.fabContent
                            ),
                            modifier = Modifier.testTag("add_api_profile_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("新增方案")
                        }
                    }
                }

                items(state.prefs.apiProfiles, key = { it.id }) { profile ->
                    val isTesting = aiState.testingProfileId == profile.id
                    LumaGlassCard(contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(profile.name, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    if (!profile.isBuiltIn) {
                                        Icon(Icons.Rounded.Lock, contentDescription = "已加密", tint = luma.incomeGreen, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text("模型：${profile.modelName}", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                                Text("地址：${profile.baseUrl}", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                                if (profile.engineType == AiEngineType.BUILTIN_GEMINI) {
                                    Text("Firebase AI Logic + App Check 实时驱动 · 免登录可用", style = MaterialTheme.typography.labelSmall, color = luma.incomeGreen)
                                }
                                profile.lastLatencyMs?.let { ms ->
                                    Text("上次测速：${ms}ms", style = MaterialTheme.typography.labelSmall, color = luma.incomeGreen)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = { onTestProfile(profile) },
                                    enabled = !isTesting,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    if (isTesting) {
                                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(LumaIcons.Speed, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("测速")
                                    }
                                }
                                if (!profile.isBuiltIn) {
                                    IconButton(onClick = { editingProfile = profile }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "编辑", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteCustomProfile(profile.id) }) {
                                        Icon(LumaIcons.DeleteOutline, contentDescription = "删除", tint = luma.expenseCoral, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddProfileModal || editingProfile != null) {
        val editing = editingProfile
        var name by remember(editing) { mutableStateOf(editing?.name ?: "") }
        var baseUrl by remember(editing) { mutableStateOf(editing?.baseUrl ?: "https://api.deepseek.com/v1") }
        var modelName by remember(editing) { mutableStateOf(editing?.modelName ?: "deepseek-chat") }
        var rawApiKey by remember(editing) { mutableStateOf("") }
        var enableThinking by remember(editing) { mutableStateOf(editing?.enableThinking ?: false) }
        var supportsVision by remember(editing) { mutableStateOf(editing?.supportsVision ?: false) }

        AlertDialog(
            onDismissRequest = {
                showAddProfileModal = false
                editingProfile = null
            },
            title = { Text(if (editing != null) "编辑云端 API 方案" else "新增云端 API 方案") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Quick provider presets
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            Triple("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
                            Triple("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
                            Triple("SiliconFlow", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct")
                        ).forEach { (presetName, url, model) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(luma.sapphire.copy(alpha = 0.12f))
                                    .clickable {
                                        name = presetName
                                        baseUrl = url
                                        modelName = model
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(presetName, style = MaterialTheme.typography.labelSmall, color = luma.sapphire)
                            }
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("方案名称") }, singleLine = true)
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL (OpenAI 兼容)") }, singleLine = true)
                    OutlinedTextField(value = modelName, onValueChange = { modelName = it }, label = { Text("Model ID") }, singleLine = true)
                    OutlinedTextField(
                        value = rawApiKey,
                        onValueChange = { rawApiKey = it },
                        label = { Text(if (editing != null) "API Key（留空保持原加密密钥）" else "API Key（Android Keystore 加密存储）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("支持小票图片视觉识图", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveCustomProfile(editing?.id, name, baseUrl, modelName, rawApiKey, enableThinking, supportsVision)
                    showAddProfileModal = false
                    editingProfile = null
                }) { Text("加密保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddProfileModal = false
                    editingProfile = null
                }) { Text("取消") }
            }
        )
    }
}
