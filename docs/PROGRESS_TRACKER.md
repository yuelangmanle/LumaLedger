# 光羽记账（LumaLedger）项目进度书

> 持续记录版本里程碑、已完成项、验证状态与下一阶段规划。  
> **最后更新**：v2.5.0（Build 7）

---

## 1. 版本演进总览

| 版本 | Build | 核心里程碑 | 状态 |
| --- | --- | --- | --- |
| `v1.0.0` | 1 | 基础记账、账户管理、周期统计与暖纸风 Material 3 UI | 已完成 |
| `v2.0.0` | 2 | 引入多模态 AI 记账、消费洞察与多引擎路由框架 | 已完成 |
| `v2.1.0` | 3 | 新增端侧模型商店（LiteRT-LM）、自动记账原型与手势工坊 | 已完成 |
| `v2.2.0` | 4 | 修复二级页返回闪退、移除勋章陈列室、新增外部存储下载与 HF-Mirror 镜像 | 已完成 |
| `v2.3.0` | 5 | AI 并发协程池、端侧推理加速与后台异步队列、自动记账修复与实时诊断、LFM3/Spark-X2.5、6 画符跨应用磁贴/微件、个人中心重构 | 已完成 |
| `v2.4.0` | 6 | 规则优先毫秒秒出、持续自学习纠错记忆、内置 0.1s ML Kit 离线 OCR、9 图多选缩略图条、键盘留白彻底修复、精细单模型场景路由、29 分类 + 36 图标自定义分类、后台非阻塞连续队列 | 已完成 |
| **`v2.5.0`** | **7** | **成熟多模型云端 API 与 Apilot V2 双向互联；21 款端侧模型逐一底层调优；精准中文自动多标签 + 自学习标签记忆；统计花销组分按分类/#标签双视图与交叉筛选；公开仓库安全加固** | **当前版本** |

---

## 2. v2.5.0（Build 7）交付清单

### 云端多模型与 Apilot V2 互联
- [x] **一套 URL + 一套 Key 统一管理多模型**：升级 `ApiProfile` 与 `LocalSecureStore` 持久化多模型列表（`models`）、逐模型视觉标记（`visionModels`）与来源标签（`sourceTag`）；`CloudProviderEditorDialog` 支持 OpenAI `/v1/models` 远程模型一键拉取、搜索筛选批量勾选、手动添加与默认模型切换
- [x] **云端「服务商 + 具体模型」精细场景路由**：新增 `cloud_model::<profileId>::<modelId>` 路由协议，`AiRepository` 与 `AiEngineHubDialog` 支持同一服务商按具体模型分别绑定顾问、批量记账、小票识图与自动记账场景
- [x] **深度对接 Apilot（`github.com/yuelangmanle/Apilot`）双向互传**：实现 `ApilotInteropBridge.kt`、`file_paths.xml` 与 `AndroidManifest.xml` FileProvider / Intent Filter，支持 V2 `apiProfiles` 一次性 `content://` URI 推送（`IMPORT_API_CONFIGS`）、授权读取（`PICK_API_CONFIG`）、本地网关授权（`GRANT_GATEWAY`）及跨端 JSON 文件/剪贴板互传
- [x] **默认零泄漏安全边界**：导出默认不外发 API Key（需用户手动开启）；所有外部来源方案均经 `ApilotImportReviewDialog` 逐条审阅确认后落盘，严格校验 `http://` / `https://` URL 协议与 2MB 体积上限

### 端侧引擎逐模型优化与精准中文自动多标签
- [x] **21 款端侧模型逐一专属调优 (`ModelTuningProfile`)**：覆盖 `Qwen3 / Qwen3.5`（原生 `/no_think` 跳过思考链）、`SmolVLM / FastVLM / LFM2.5-VL`（CPU XNNPACK + 384px 单瓦片防 GPU 编译延迟）、`Qwen2-VL`（28px patch 网格对齐）、`MiniCPM-OCR`（560px / 14px 高清小票）、`Gemma 4 E2B/E4B`、`Liquid LFM3`、`Spark-X2.5`、`DeepSeek-R1`（`<think>` 边界安全早停）、`Phi-4 Mini`；补齐每模型超时保护与 128 条空白归一 LRU 缓存
- [x] **零分配正则引擎 + 精准自动多标签 (`SmartTaggingEngine.kt`)**：`LocalNlpParser`、`UserLearningMemory`、`OnDeviceReceiptOcrEngine` 全部正则表达式预编译为常量；「中午吃了黄焖鸡，10块钱」秒级自动归类「餐饮」并附带 `#吃饭` `#午餐`；强化「给妈妈转500」（支出）与「妈妈转500给我」（收入 + `#家人转账`）双向语义
- [x] **解析草稿即时编标 & 自学习标签记忆**：`ParsedTransactionDraft` 原生承载 `tags`，`QuickEntrySheet` 草稿卡支持 `#标签 ×` 增删并自动回写 `UserLearningEngine` 个人标签偏好；自动记账入账与批量确认同样补齐自动标签与「不记账户」修复
- [x] **花销组分按分类 / #标签双视图与交叉筛选**：`HabitAnalyticsEngine` 新增 `filterByDimension` 与 `computeTagBreakdownAsSlices`；`StatsScreen` 支持按分类、按 `#标签` 或「分类 × #标签」交叉筛选，选中具体分类时自动切换为 `#标签` 细分环形图

### 开源仓库安全审计与加固
- [x] **敏感配置与备份边界加固**：强化 `.gitignore`（忽略 `app/google-services.json`、`firebase-applet-config.json`、`*.jks`、`*.keystore`、`.env` 等），加固 `backup_rules.xml` 与 `data_extraction_rules.xml` 排除加密 `datastore/` 与多 GB 模型目录；完成 `firestore.rules` 与 GitHub Actions 工作流安全审计

---

## 3. v2.4.0（Build 6）交付清单

- [x] **中文语义与方向彻底修复**：修复「爸爸转了200块给我」误判支出及「今天中午吃黄焖鸡米饭，10块钱」跨逗号丢失上下文问题；加入 Post-AI 方向护栏防止小参数本地模型反向误判
- [x] **规则优先 + 自学习持续纠错（越用越好用）**：新增 `UserLearningMemory.kt`，支持规则优先 2ms 秒出与一键「改用 AI 重析」；用户每次修改草稿收支/分类或编辑账单自动沉淀为个人偏好，同步加速本地规则、OCR 与 AI Few-Shot Prompt
- [x] **0.1 秒离线小票 OCR 与端侧 100× 提速**：集成 Google ML Kit 中文端侧 OCR（`OnDeviceReceiptOcrEngine.kt`，优先提取「实付」金额），LiteRT-LM 新增早停 JSON 截断与 LRU 缓存，离线商店新增 `FastVLM-0.5B` / `SmolVLM-256M` / `SmolVLM2-500M` / `Qwen2-VL-2B` / `SmolVLM2-2.2B`（共 21 款）并支持商店分类筛选
- [x] **9 图多选小票与非阻塞多队列**：升级 `PickMultipleVisualMedia(9)`、68dp 横向缩略图条（支持点图放大与单张移除）；后台识别队列支持连续提交第 2/3/N 条任务不阻塞输入
- [x] **彻底消除键盘大片留白与输入框发灰**：`LumaBottomSheet` 设 `SOFT_INPUT_ADJUST_NOTHING` 并将 `imePadding()` 移入玻璃容器内；提亮浅色模式 `LumaTextField` 背景
- [x] **精细单模型场景路由 + 分类/图标/标签扩容**：场景路由支持为每个场景单独挑选具体云端方案、ML Kit OCR 或已下载的单个端侧模型；内置 20 支出（合并「咖啡奶茶」）+ 9 收入分类、自定义分类弹窗（36 图标 × 10 配色）及 22+ 预设标签

---

## 3. v2.3.0（Build 5）交付清单

### AI 性能与稳定性
- [x] 实现 `AiConcurrencyController` 协程池并发控制器（本地并发上限 1 / 排队 4；云端并发上限 3 / 排队 8），防止 OOM 与闪退
- [x] 在 `AiEngineHubDialog` 顶部展示实时并发遥测状态条
- [x] 优化 `LiteRtLmEngineManager`：贪心解码提速、精简结构化 JSON 提示词、多模态图像 512px/JPEG 76 预压缩
- [x] 支持后台异步 AI 识别与识图（可手动转后台，或关闭弹窗自动切后台），完成后进入首页待审核队列并支持「全部一键通过」
- [x] 端侧模型商店新增 4 款新一代权重：`LFM3-VL-2B-LiteRT`、`LFM3-1.7B-LiteRT`、`Spark-X2.5-1.7B`、`Spark-X2.5-4B`（总计 16 款）

### 全平台自动记账与开源借鉴
- [x] 修复支付通知正文缺失与无货币符号纯小数漏识别问题（增强 `PaymentNotificationListenerService` 与 `LocalNlpParser`）
- [x] 借鉴开源记账方案新增「实时通知捕获诊断日志」面板，直观显示监听绑定状态与最近 8 条通知解析/过滤详情
- [x] 新增 Android 快捷设置磁贴（`LumaQuickTileService`：光羽手势记账）
- [x] 新增桌面收支概览与一键记账/手势微件（`LumaSummaryWidgetProvider`）

### 手势与交互体验修复
- [x] 彻底移除背部双击/三击与传感器模拟功能，仅保留精准触控与画符识别
- [x] 修复双指上滑/下滑触发主界面滚动冲突问题（`PointerEventPass.Initial` 双指锁）
- [x] 画符从 3 种扩展至 6 种（`Z / V / O / C / M / S`），可绑定 10 种核心动作
- [x] 新增跨应用半透明画符页（`GestureOverlayActivity`）
- [x] 新增智能屏蔽 22+ 游戏/视频应用开关 + 用户自定义屏蔽应用包名管理

### 记账能力与界面整理
- [x] 记账账户支持选择「不记录账户」（不影响任何账户余额）与内置「其他账户」，AI 草稿入账同样支持一键覆写账户
- [x] 重构「我的」主界面（`ProfileHubScreen`）为 4 分区极简设置页，拆出独立的「自动记账中心」与「账本偏好中心」弹窗，替换原有条状状态条为 2 列精雕状态卡
- [x] 升级版本号至 `v2.3.0 (Build 5)` 并补全 `ChangelogDialog` 更新日志
- [x] 补齐项目三大活文档：`PROJECT_CHARTER.md`、`DEVELOPMENT_GUIDE.md`、`PROGRESS_TRACKER.md`

---

## 3. 已知注意事项（真机测试提示）

1. **厂商后台保活**：国产定制 ROM（MIUI/HyperOS、ColorOS、OriginOS、HarmonyOS）默认会在锁屏后回收通知监听服务，建议在「自动记账与诊断中心」引导下开启电池无限制与自启动。
2. **首次加载端侧大模型**：部分 2B–4B 量化权重首次冷启动编译 NPU/GPU 图耗时约 3–8 秒，后续复用常驻会话或使用后台识别队列即可无感体验。
3. **快捷磁贴添加方式**：下拉手机系统控制中心 -> 编辑磁贴 -> 将「光羽手势记账」拖入常用区即可在任意 App 上方一键呼出画符板。

---

## 4. 下一阶段规划（v2.4.0 Backlog）

- [ ] 支持按商家/关键词自定义自动记账分类规则表（进一步吸收 `AutoAccounting` 规则社区生态）
- [ ] 支持桌面微件深色/浅色自动自适应与本月预算进度条展示
- [ ] 支持多币种汇率自动换算与海外旅行独立账本视图
- [ ] 为端侧模型商店增加按设备 RAM 大小智能推荐标签（如 6GB / 8GB / 12GB+）
