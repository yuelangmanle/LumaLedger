# 光羽记账（LumaLedger）项目开发书

> 面向后续接手开发者、协作者与自动化 CI 的工程手册。

---

## 1. 技术栈与运行环境

- **开发语言**：Kotlin（100% Jetpack Compose，仅桌面微件使用轻量 XML RemoteViews）
- **UI 体系**：Material Design 3 + 自定义暖纸质感配色主题（`Theme.kt`）
- **状态管理**：MVVM（`LumaViewModel` + `StateFlow` / `collectAsStateWithLifecycle`）
- **本地数据库**：AndroidX Room（SQLite 持久化账本、账户、交易、自动待审记录、模板等）
- **配置存储**：`LocalSecureStore`（SharedPreferences / 安全配置封装）
- **网络与序列化**：OkHttp + `kotlinx.serialization`
- **端侧推理引擎**：Google LiteRT-LM（`LiteRtLmEngineManager`）
- **云端 AI 能力**：Firebase AI Logic（内置免填 Key 模式） + 自定义 OpenAI 兼容 REST API + 用户自带 Gemini API Key
- **单元测试**：JUnit 4 + Kotlin Coroutines Test（无需模拟器，JVM 直接运行）

---

## 2. 目录结构与核心模块地图

```text
app/src/main/java/com/example/
├── MainActivity.kt                        # 主入口、底部悬浮导航、全局弹窗调度、Intent 模式路由
├── ai/
│   ├── AiConcurrencyController.kt         # AI 并发协程池（本地 max=1/队列4，云端 max=3/队列8）
│   ├── AiRepository.kt                    # 场景路由、统一云/端调用入口、流式响应并发保护
│   ├── LiteRtLmEngineManager.kt           # 端侧模型加载、贪心解码加速、图片 512px 压缩、视觉能力探测
│   ├── LocalModelStoreManager.kt          # 16 款 .litertlm 端侧模型目录、断点续传、HF-Mirror 加速
│   └── LocalNlpParser.kt                  # 零延迟中文规则解析引擎与支付通知提取器
├── auto/
│   ├── PaymentNotificationListenerService.kt # 全平台支付通知监听 + 实时捕获诊断环形缓冲
│   ├── GestureEngine.kt                   # 6 画符识别器 (O/M/V/C/Z/S)、10 动作枚举、游戏视频智能屏蔽表
│   ├── GestureOverlayActivity.kt          # 半透明跨应用画符唤起页（供磁贴/桌面微件调用）
│   └── LumaQuickTileService.kt            # Android 快捷设置磁贴（TileService）
├── widget/
│   └── LumaSummaryWidgetProvider.kt       # 桌面收支概览与一键记账/手势微件（AppWidgetProvider）
├── data/
│   ├── Entities.kt                        # Room 实体定义（TransactionEntity.NO_ACCOUNT_ID = -1L）
│   ├── FinanceDao.kt                      # Room DAO 查询与事务操作
│   ├── FinanceRepository.kt               # 账本核心仓储（含不记账户保护与批量待审入账）
│   └── LocalSecureStore.kt                # AI 方案、路由、手势映射、屏蔽包名、周期偏好存储
├── viewmodel/
│   └── LumaViewModel.kt                   # 全局状态汇总、后台异步 AI 识别队列、微件刷新触发
└── ui/
    ├── screens/
    │   ├── LedgerScreen.kt                # 账本明细页（含后台识别进度条、待审队列、一键全通过）
    │   ├── ProfileHubScreen.kt            # 4 分区极简「我的」设置总控台
    │   ├── AiEngineHubDialog.kt           # AI 引擎中心、并发遥测条与模型商店入口
    │   ├── AutoAccountingHubDialog.kt     # 自动记账 2 列状态卡与实时捕获诊断控制台
    │   ├── GestureStudioDialog.kt         # 手势工坊、防滚动冲突双指修饰符、屏蔽清单管理
    │   ├── LedgerPreferencesDialog.kt     # 记账周期、快捷模板、多账本与同步中心
    │   └── ChangelogDialog.kt             # 版本更新日志弹窗
    └── sheets/
        ├── QuickEntrySheet.kt             # 极速记账面板（含「不记录账户」、后台识别切换、账户覆写条）
        └── LedgerSheets.kt                # 交易编辑、账户管理与详情底栏
```

---

## 3. 核心架构设计要点

### 3.1 AI 并发控制器（`AiConcurrencyController`）
- **目的**：避免同时拉起多个 1GB+ 端侧权重或高频云端请求造成手机发烫、内存暴涨与崩溃。
- **配额**：
  - `LOCAL` 通道：最多 `1` 个执行中任务，排队队列上限 `4`。
  - `CLOUD` 通道：最多 `3` 个执行中任务，排队队列上限 `8`。
- **超限行为**：立即抛出 `AiConcurrencyLimitException`，向 UI 返回清晰提示而不阻塞主线程。
- **遥测状态**：通过 `StateFlow<AiConcurrencyStats>` 在 `AiEngineHubDialog` 中实时展示本地/云端活跃与排队数。

### 3.2 端侧推理提速与后台识别队列
- **推理提速**：`LiteRtLmEngineManager` 对结构化 JSON 记账采用确定性贪心解码（`topK = 4, topP = 0.8, temperature = 0.0`），并缩短系统提示词；多模态图片在进入视觉编码器前自动压缩至最长边 `512px`、JPEG 质量 `76`，大幅降低首字延迟与显存占用。
- **后台异步入队**：用户在 `QuickEntrySheet` 中可主动点击「转为后台识别/识图」，或正在识别时直接下滑关闭面板自动切入后台。解析完成后写入 `pending_auto_records` 表，回到首页顶部卡片可单笔确认或点击「全部一键通过」。

### 3.3 端侧模型商店与新模型接入规范
- 所有端侧模型均定义于 `LocalModelStoreManager.CATALOG`，目前已内置 16 款（含 Liquid AI `LFM3-VL-2B-LiteRT`、`LFM3-1.7B-LiteRT` 及讯飞星火 `Spark-X2.5-1.7B`、`Spark-X2.5-4B`）。
- 下载器使用 HTTP `Range` 请求头实现断点续传，并支持官方源与 `hf-mirror.com` 一键切换，允许指定外部可管理目录并清理残留临时文件。

### 3.4 全平台自动记账与实时诊断
- `PaymentNotificationListenerService` 同时聚合 `EXTRA_TITLE`、`EXTRA_TEXT`、`EXTRA_BIG_TEXT`、`EXTRA_SUB_TEXT`、`EXTRA_SUMMARY_TEXT`、`EXTRA_TEXT_LINES` 与 `tickerText`，彻底解决微信/支付宝/银行折叠通知漏读正文的问题。
- `LocalNlpParser.parsePaymentNotification` 支持无货币符号的纯小数金额提取（例如 `已支付15.00`、`花呗消费 28.50`）。
- 每次收到通知均记录到 `NotificationCaptureDiagnostics`（容量 8 条的内存环形缓冲区），方便真机排查为什么某条支付提醒未触发入账。

### 3.5 双指手势防冲突与跨应用唤起
- `Modifier.lumaTwoFingerSwipeGesture` 在 `PointerEventPass.Initial` 阶段检测到 `pressed.size >= 2` 后立即锁定并消费所有指针移动事件，彻底阻断底层 `LazyColumn` / `HorizontalPager` 的误滚动。
- 跨应用唤起通过 `LumaQuickTileService`（下拉状态栏磁贴）与 `LumaSummaryWidgetProvider`（桌面微件）拉起透明背景的 `GestureOverlayActivity`，在手势识别完成后通过 Intent Extra 路由回 `MainActivity` 执行对应动作。

### 3.6 「不记录账户」与「其他账户」约定
- 常量 `TransactionEntity.NO_ACCOUNT_ID = -1L` 表示该笔流水不归属任何资金账户。
- `FinanceRepository.applyBalanceDelta` 对 `accountId <= 0L` 直接短路返回，保证不改动任何账户余额；UI 与 CSV 导出统一渲染为「不记账户」。
- 默认初始化账本会自动种子化一个「其他账户」供杂项资金归集。

---

## 4. 构建、测试与开源交接指南

### 4.1 本地命令行验证
```bash
# 编译 Debug APK
gradle :app:assembleDebug

# 运行核心业务逻辑单元测试（推荐强制 UTC 避免跨时区日期偏差）
TZ=UTC gradle :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"
```
> 注意：不要手动修改 `app/build.gradle.kts` 中的 `signingConfigs` 或生成 `local.properties`（环境变量 `ANDROID_SDK_ROOT` 已接管 SDK 路径）。

### 4.2 免填 Key 内置 Gemini 与接手防滥用说明
- 仓库默认**不包含**私有 `app/google-services.json` 与个人签名密钥，防止开源后他人消耗原作者的 Firebase / Gemini 配额。
- 后续自有构建或 GitHub Actions 自动发包，只需在仓库 Secrets 中维护 `GOOGLE_SERVICES_JSON_B64` 与签名密钥即可延续内置免填 Key 能力；外部开源使用者编译后可直接配置自己的 Gemini API Key、国内中转 API 或端侧离线模型。
