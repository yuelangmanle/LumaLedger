<div align="center">

<img src="app/src/main/res/drawable/ic_launcher_foreground.xml" width="88" height="88" alt="LumaLedger Logo" onerror="this.style.display='none'"/>

# 光羽记账 · LumaLedger

**兼具 Apple iOS 26 液态玻璃光学质感、原生交互式消费习惯可视化、硬件传感器手势与重度记账工作流的 Android 原生记账应用**

[简体中文](README.md) · [English](README_EN.md) · [更新日志](CHANGELOG.md) · [贡献指南](CONTRIBUTING.md)

[![Version](https://img.shields.io/badge/Version-v2.2.0%20(Build%204)-111216?style=for-the-badge)](CHANGELOG.md)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%2B%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Firebase](https://img.shields.io/badge/Firebase-AI%20Logic%20%2B%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com/)
[![CI](https://img.shields.io/github/actions/workflow/status/yuelangmanle/LumaLedger/android-ci.yml?style=for-the-badge&label=CI)](https://github.com/yuelangmanle/LumaLedger/actions/workflows/android-ci.yml)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## ✨ 核心设计理念

**光羽记账（LumaLedger）** 以「零视觉噪音的静奢美学」与「重度记账用户的极致效率」为核心原则重构：

- **本地优先（Local-First）**：所有账单、账户、预算与速记模板均以 Room v2 事务级存储于本地，无需强制登录即可使用全部核心与 Gemini AI 能力。
- **物理真实感（Tactile Optical Glass）**：从 Android 12+ 硬件高斯模糊、定向高光折边到与 `HorizontalPager` 1:1 跟手同步的 iOS 26 液态玻璃底部导航栏，每一个交互都配有真实的弹簧物理反馈。

---

## 🚀 核心特性一览

### 1. Apple iOS 26 液态玻璃与统一交互动效
- **1:1 跟手液态玻璃浮岛导航栏 (`LumaFloatingDock`)**：支持**直接按住底部玻璃胶囊左右拖动切换页面**，也支持左右滑动内容页同步驱动液态指示胶囊拉伸、高光折射偏移与越界阻尼回弹，并配有清脆的触觉震动刻度。
- **全组件光学磨砂与景深层级**：
  - `Modifier.lumaLiquidGlass`：135° 高光新月轮廓描边 + 动态光学折边渐变 + 硬件实时高斯模糊。
  - `Modifier.lumaDepthLayer`：弹出记账、筛选、图表明细或设置弹窗时，底层主界面平滑缩放（`0.955x`）、收圆（`22.dp`）并产生景深虚化退后动效。
  - **液态玻璃分段器 & 悬浮气泡**：分类切换、图表 Hover 悬浮窗、常用模板胶囊全部统一为极简高透质感。

### 2. 原生 Compose 消费习惯与交互式可视化中心（对标 Recharts）
- **交互式分类环形图 (`LumaInteractiveDonutChart`)**：
  - 直接点击或手指连续滑动扫描任意扇区，触发 **弹性外扩** 与非焦点扇区降对比度，智能象限避让的液态玻璃悬浮气泡实时显示占比、金额与环比波动。
  - **点击扇区 / 排行 / 预警直接下钻 (`CategoryOrTagDrillDownSheet`)**：在详情浮层内直接修改账单、记录退款冲抵、核销报销或删除。
- **6 周期收支趋势与净储蓄双轴图表**：分组柱状图（收入 vs 净支出）叠加平滑净储蓄曲线，支持横向手指划线准星（Crosshair）对比每个周期的盈余情况。
- **消费习惯日历热力图 & 工作日/周末对比**：按当前发薪日周期生成 5 档分位数热力日历；自动计算工作日 vs 周末日均消费差值与偏好洞察。
- **异常飙升预警与同环比体系**：自动比对近 3 个周期均值，识别增幅 **`≥ +35%`** 的分类支出异常飙升；完整呈现本月对比上月（MoM）与去年同期（YoY）。

### 3. 专为每天记多笔账的重度用户打磨
| 效率能力 | 详细说明 |
| :--- | :--- |
| **自定义发薪日周期 (`1..28`)** | 全局支持如 `每月 10 日发薪（10号 - 次月9号）`，Hero 汇总、今日可花、预算统计、热力图与 AI 复盘自动对齐发薪周期。 |
| **今日动态剩余可花 & 预算结转** | 实时计算当前周期剩余天数下的每日安全消费额度，支持将上个周期的预算节余或超支自动结转到本周期。 |
| **退款冲抵机制 (`REFUND`)** | 为历史消费记录全额或部分退款（关联 `refundTargetTxId`），账户余额自动回升且净支出精准冲减，绝不虚增收支总额。 |
| **跨分类多标签 (`#Tags`)** | 支持如 `#出差` `#装修` `#咖啡` `#聚餐` 多标签交叉统计，突破传统单一分类限制。 |
| **常用消费模板 2 秒速记** | 记账时可一键存为模板；明细页顶部胶囊点击 2 秒入账，配合灵动岛 **4 秒「撤回」Toast** 防误触。 |
| **多维组合筛选 & 长按批量管理** | 支持按「账户 × 币种 × 标签 × 金额区间 × 4种排序」组合过滤并汇总净支出；长按任意账单进入批量多选，一键修改分类、原子迁移账户、追加标签或退款安全删除。 |

### 4. 传感器、手势自动化与 AI 多引擎能力
- **后背敲击与屏幕手势引擎**：抛弃易误触的摇一摇，基于加速度计 + 陀螺仪旋转抑制实现**手机后背双击 / 三击**识别，以及全局**双指上/下滑**与画板单笔 **`Z / V / O` 手势**，7 大手势可自由映射至极速记账、剪贴板识别、隐私遮罩或 AI 顾问。
- **支付通知自动入账**：监听微信、支付宝、银行短信支付通知（并发 `Mutex` 10 秒防重），状态栏静默落库待确认草稿。
- **三引擎混合 AI 财务中心**：
  - **Firebase AI Logic (Gemini)**：开箱即用，无需填 Key 或登录即可使用一句话记账、一段话多笔拆单、发票小票 OCR 与深度财务复盘。
  - **LiteRT-LM 端侧本地大模型**：支持导入 `.litertlm` 模型离线推理。
  - **自定义 OpenAI 兼容路由**：API Key 使用 Android Keystore `AES-GCM` 硬件加密本地存储。
- **可选 Google 登录与零信任云同步**：基于 Jetpack Credential Manager 与 Firestore，游客完全离线可用；登录后可安全跨设备合并与同步账本、账户、模板与预算。

---

## 🛠 技术栈与项目结构

- **语言与 UI**：Kotlin 2.4 · Jetpack Compose (Material 3 + Custom `RenderEffect` Blur & Canvas Charts)
- **架构与持久化**：MVVM · Kotlin Coroutines / StateFlow · Room Database v2 (`Migration(1, 2)`) · DataStore Preferences
- **云端与 AI**：Firebase AI Logic · Firebase App Check · Firebase Auth (Google Sign-In) · Cloud Firestore · LiteRT-LM · OkHttp
- **工程保障**：整数分精度算术 (`MoneyMath`) · Room `withTransaction` 原子事务 · GitHub Releases `SemVer` 热更新检测

```text
app/src/main/java/com/example/
├── ai/          # 本地 NLP 拆单、LiteRT-LM、Firebase AI Logic 与自定义 API 路由
├── auto/        # 后背敲击传感器、屏幕手势识别器、通知监听自动入账
├── data/        # Room v2 实体/迁移、DAO、原子事务仓库、MoneyMath、EncryptedPrefs
├── domain/      # 发薪周期引擎、预算结转、Recharts 习惯分析引擎、多维组合筛选
├── firebase/    # CredentialManager 登录与 Firestore 跨设备同步
├── ui/
│   ├── components/  # LumaLiquidGlass、1:1 Dock、原生交互式图表、LumaIcons
│   ├── screens/     # 明细、统计、AI顾问、存钱资产、我的设置、更新日志
│   ├── sheets/      # 极速记账面板、多维筛选/批量管理/钻取/模板管理浮层
│   └── theme/       # 陶瓷白 / 曜石黑双色系静奢主题系统
├── update/      # GitHub Releases 语义化版本比对与 DownloadManager 一键更新
└── viewmodel/   # 统一单向数据流 StateHolder 与撤销栈管理
```

---

## 📦 下载安装与一键更新

1. 前往本仓库 **[Releases](https://github.com/yuelangmanle/LumaLedger/releases/latest)** 下载最新的 `LumaLedger-v*.apk` 安装包。
2. 安装后可在应用内 **「我的」→「检查更新」** 实时检索 GitHub Releases；发现新版本时，可预览完整 Markdown 更新日志并调用系统 `DownloadManager` 一键后台下载安装。

> 仓库内置自动发版流水线：每当向仓库推送 `v*.*.*` 标签（如 `git tag v2.2.0 && git push origin v2.2.0`），GitHub Actions 会自动编译测试、生成 `LumaLedger-v2.2.0.apk` 与 `SHA256SUMS.txt` 并发布至 Releases 页面。

---

## 🔧 本地编译与开发说明

### 环境要求
- Android Studio Narwhal / Ladybug 或更高版本
- **JDK 17+**（AGP 9.1.1 / Gradle 9.3.1）
- Android SDK `compileSdk = 36` · `minSdk = 24`

### 快速运行
```bash
git clone https://github.com/yuelangmanle/LumaLedger.git
cd LumaLedger

# 1. 运行核心逻辑 JVM 单元测试
./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"

# 2. 编译 Debug APK
./gradlew :app:assembleDebug
```

### Firebase 与密钥配置（可选）
- 本项目使用 `secrets-gradle-plugin`，默认读取 `.env.example` 即可直接离线编译。
- 若需开启你自己的 Firebase AI Logic 与 Firestore 云同步，请在 Firebase 控制台创建项目并将 `google-services.json` 放入 `app/` 目录，同时部署仓库根目录的 `firestore.rules`。
- 自定义第三方 LLM Key 均在应用内**安全输入并使用 Android Keystore AES-GCM 加密**，无需写入源代码或 `.env`。

---

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。
