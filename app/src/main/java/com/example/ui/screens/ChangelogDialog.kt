package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.theme.LocalLumaColors

private data class ReleaseNoteEntry(
    val version: String,
    val buildLabel: String,
    val date: String,
    val headline: String,
    val highlights: List<String>
)

@Composable
fun ChangelogDialog(
    onCheckForUpdate: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val releases = listOf(
        ReleaseNoteEntry(
            version = "v2.2.0",
            buildLabel = "Build 4 · Liquid Glass 与 Recharts 全能统计版",
            date = "2026-12",
            headline = "引入 Apple iOS 26 液态玻璃交互导航栏、原生 Recharts 全套消费习惯图表、发薪日周期与跨周期预算结转，以及重度效率工作流",
            highlights = listOf(
                "Apple 液态玻璃五页导航与控件：底部 LumaFloatingDock 支持直接手指横滑揉搓 + HorizontalPager 1:1 实时联动，透镜胶囊随滑速弹性拉伸并放大选中图标；分段控制器、筛选胶囊与图表浮窗全面升级为光学折射玻璃材质。",
                "原生 Recharts 消费习惯交互图表：支持环形图扇区直接触摸/拖拽划选、弹性外扩聚焦与四象限智能悬浮卡；点击任意分类或 #标签 即可下钻查看并现场编辑、退款冲抵或删除该类全部明细。",
                "消费习惯洞察套件：新增近 6 个周期双柱+净储蓄趋势图（支持十字准星划动读数）、周期消费日历热力图、工作日 vs 周末日均对比卡片，以及近 3 周期 ≥35% 异常飙升预警与同环比波动徽章。",
                "重度记账效率体系：新增每月 N 日（1-28日）自定义发薪日周期、今日动态剩余可花额度（日预算随剩余天数与跨周期余缺结转实时重算）、#多标签聚合统计、退款冲抵原支出（不虚增收支）、2 秒速记模板 + 4 秒一键撤回 Toast、多维组合筛选以及长按多选批量改分类/移账户/贴标签/删除。",
                "开源 GitHub 仓库与自动发版流：内置完整 README、MIT 协议、CI 单元测试与 Tag 触发的 APK 自动构建发布工作流，打通应用内一键检查更新与下载闭环。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.1.0",
            buildLabel = "Build 3 · iOS 光学磨砂与工程精工版",
            date = "2026-12",
            headline = "引入硬件高斯模糊与 iOS 磨砂玻璃层级动效、五页视觉完全统一、新增 GitHub 检查更新与一键下载、底层数据与传感器全面加固",
            highlights = listOf(
                "iOS 光学磨砂与层级景深动效：新增自定义 Compose Modifier（lumaBackdropBlur / lumaFrostedGlass / lumaDepthLayer），在 Android 12+ 启用硬件级 RenderEffect 高斯模糊与定向高光折射描边，弹出任意面板时底层界面丝滑缩放至 0.955 倍并叠加实时景深虚化。",
                "全应用苹果级视觉统一：重构 17 个分类、8 枚成就徽章与默认账本的矿物低饱和色盘，五页全部统一采用 LumaScreenHeader、统一 22dp 磨砂玻璃卡片与黑白极简触觉主按钮。",
                "检查更新与一键下载：设置页新增「检查更新」与「更新日志」双入口，直连可配置的 GitHub Releases 接口进行语义化版本比对，发现新版可预览日志并通过系统下载管理器一键下载。",
                "首席工程师级底层加固：全部核心账务读写升级为 Room 原子事务（withTransaction）杜绝余额漂移；引入整数分精度计算引擎 MoneyMath 彻底修复浮点误差与连点小数点边界；拦截同账户互转、禁止删除最后一个账户、修复报销并发重复入账、升级 v2 全量去重备份恢复，并修复加速度计冷启动重力误触发。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.0.0",
            buildLabel = "Build 2 · 静奢工艺与云智双擎版",
            date = "2026-12",
            headline = "彻底重构高级极简视觉、接入真实 Firebase AI Logic 与可选云同步、升级硬件背部敲击与屏幕手势引擎",
            highlights = listOf(
                "视觉升维：告别高饱和荧光渐变，全新打造「温润宣瓷白 × 曜石拉丝黑」静奢私人财富美学，哑光黑金总览卡与 0.5dp 精雕描边。",
                "真实内置 Gemini AI（免登录可用）：正式启用 Firebase AI Logic 与 App Check，免登录即享流式财务复盘、一句话/一段话结构化整理与多模态小票识图。",
                "本地优先 × 可选 Google 云端同步：未登录用户零门槛享受完整本地账本；登录 Google 账号后可一键备份至 Firestore 或跨设备恢复合并。",
                "传感器与自定义手势中心（移除摇一摇）：基于线性加速度计 Z 轴脉冲 + 陀螺仪防误触的「手机背部双击 / 三击」硬件识别，叠加双指滑动与「Z / V / O」画板，7 种触发全部自由重绑。"
            )
        ),
        ReleaseNoteEntry(
            version = "v1.0.0",
            buildLabel = "Build 1 · 光羽初版",
            date = "2026-12",
            headline = "全功能私人智能记账架构首发",
            highlights = listOf(
                "五页架构（明细、统计、AI 顾问、存钱、我的）与多场景独立账本。",
                "支持 LiteRT-LM 端侧离线本地大模型导入与自定义 OpenAI 兼容云端 API 方案路由。",
                "支付通知监听自动记账队列、心愿液态储蓄罐、52 周存钱挑战、预算红绿灯、周期账单、多币种换算与报销/AA 核销。",
                "生物识别安全锁、金额隐私掩码、CSV 导出与全量 JSON 备份恢复。"
            )
        )
    )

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
                            Text(
                                text = "RELEASE NOTES",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("版本与更新日志", style = MaterialTheme.typography.headlineMedium, color = luma.textPrimary)
                            Text(
                                text = "当前安装版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textSecondary
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_changelog_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = luma.textPrimary)
                        }
                    }
                }

                if (onCheckForUpdate != null) {
                    item {
                        LumaPrimaryButton(
                            text = "立即检查 GitHub 新版本",
                            icon = LumaIcons.SystemUpdate,
                            onClick = {
                                onDismiss()
                                onCheckForUpdate()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                releases.forEach { rel ->
                    item {
                        LumaGlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(luma.champagne.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = rel.version,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(rel.buildLabel, style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                                }
                                Text(rel.date, style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(rel.headline, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rel.highlights.forEach { bullet ->
                                    Text(
                                        text = "· $bullet",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = luma.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
