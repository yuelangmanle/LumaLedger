<div align="center">

<img src="docs/logo.png" width="112" height="112" alt="文文拾光 · ww.folio Logo" />

# 文文拾光 · ww.folio

**兼具 Apple iOS 26 液态玻璃光学质感、原生交互式消费习惯可视化、多轮表格 AI 财务顾问、双机零配置加密同步与全场景自动记账的 Android 原生记账应用**

[简体中文](README.md) · [English](README_EN.md) · [更新日志](CHANGELOG.md) · [贡献指南](CONTRIBUTING.md)

[![Version](https://img.shields.io/badge/Version-v5.6.0%20(Build%2033)-111216?style=for-the-badge)](CHANGELOG.md)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%2B%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Firebase](https://img.shields.io/badge/Firebase-AI%20Logic%20%2B%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com/)
[![CI](https://img.shields.io/github/actions/workflow/status/yuelangmanle/ww.folio/android-ci.yml?style=for-the-badge&label=CI)](https://github.com/yuelangmanle/ww.folio/actions/workflows/android-ci.yml)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## ✨ 核心设计理念

**文文拾光（ww.folio）** 以「零视觉噪音的静奢美学」与「重度记账用户的极致效率」为核心原则打磨：

- **本地优先（Local-First）**：所有账单、账户、预算、速记模板与 AI 财务会话均以事务级本地存储保存，无需强制登录即可使用全部核心记账、离线 OCR 与本地规则能力。
- **物理真实感（Tactile Optical Glass）**：从 Android 12+ 硬件高斯模糊、定向高光折边到与 `HorizontalPager` 1:1 跟手同步的液态玻璃底部浮岛导航栏，每一个交互都配有细腻的弹簧物理反馈。

---

## 🚀 核心特性一览

### 1. Apple iOS 26 液态玻璃与 120Hz 顺滑交互
- **1:1 跟手液态玻璃浮岛导航栏 (`LumaFloatingDock`)**：支持**直接按住底部玻璃胶囊左右拖动切换页面**，也支持左右滑动内容页同步驱动液态指示胶囊拉伸、高光折射偏移与越界阻尼回弹。
- **全组件光学磨砂与景深层级**：硬件实时高斯模糊、iOS 景深退后转场，以及零跳动的多选卡片堆叠物理拖动（支持云端多模型池整组编排）。

### 2. 原生 Compose 消费习惯与交互式可视化中心
- **交互式花销组分环形图（分类 / #标签双视图 & 交叉筛选）**：支持在 **「按分类」** 与 **「按 #标签」** 之间一键切换，点击或手指连续滑动扫描扇区触发弹性外扩与悬浮气泡，点击直达账单明细修改、退款冲抵或报销核销。
- **6 周期收支趋势与净储蓄双轴图表**：分组柱状图（收入 vs 净支出）叠加平滑净储蓄曲线，支持横向手指划线准星对比每个周期的盈余情况。
- **消费习惯日历热力图、工作日/周末对比与异常飙升预警**：自动对齐发薪日周期，识别增幅 `≥ +35%` 的分类异常飙升并呈现 MoM/YoY 变化。

### 3. 多轮记忆 AI 财务顾问 & 原生 Markdown 表格渲染
- **原生 Markdown + 金融级数据表格渲染 (`LumaMarkdownText`)**：彻底告别原始 `###` / `**` 符号泄漏，支持标题、加粗、清单、引用块与可横向滚动的液态玻璃对照表格。
- **多轮上下文记忆 & 持久化会话管理**：完整记录多轮追问上下文并持久化保存在本地，支持**新开对话**、**历史会话检索/置顶/重命名/删除**、**数据注入范围切换（本周期 / 全年总览 / 轻量隐私）**，以及**买前冷静评估**、**收支对照表**、**下月预算分配表**等实用财务工具。

### 4. 双机加密同步 & 全平台无感自动记账
- **双机点对点加密同步**：支持局域网 mDNS、BLE 专属发现、NFC 碰一碰、扫码、口令直连与安全 API 通道，支持账单、分类、规则与云端 API 配置同步。
- **全平台自动记账 & 购物来源精准归因**：结合支付通知监听、结账上下文追踪与本地 PP-OCRv5 识别，自动区分支付账户（微信/支付宝/银行卡）并智能附加来源平台标签（如 `#拼多多` `#淘宝` `#美团`）与时段餐食标签（`#早餐` `#午餐` `#晚餐`）。
- **端云多模型路由与故障顺延池**：支持自定义 OpenAI 兼容 API、Apilot V2 双向互联、内置 Gemini 以及 21 款端侧离线 LiteRT-LM 模型，支持多模型轮询 / 故障顺延与视觉多模态自动过滤。

---

## 📦 下载安装与一键更新

1. 前往本仓库 **[Releases](https://github.com/yuelangmanle/ww.folio/releases/latest)** 下载最新的 `ww.folio-v*.apk` 安装包。
2. 安装后可在应用内 **「我的」→「检查更新」** 实时检索 GitHub Releases；发现新版本时，可预览更新日志并调用系统 `DownloadManager` 一键后台下载安装。

> 仓库内置自动发版流水线：推送 `v*.*.*` 标签（或更新 `app/build.gradle.kts` 中的 `versionName` 推送到主分支）后，GitHub Actions 会自动编译测试、生成 `ww.folio-v*.apk` 与 `SHA256SUMS.txt` 并发布至 Releases 页面。

---

## 🔧 本地编译与开发说明

```bash
git clone https://github.com/yuelangmanle/ww.folio.git
cd ww.folio

# 1. 运行核心逻辑 JVM 单元测试
./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"

# 2. 编译 Debug APK
./gradlew :app:assembleDebug
```

环境要求：**JDK 17+**（推荐 JDK 21）、Android SDK `compileSdk = 36` · `minSdk = 24`。

### Firebase、签名与开源安全配置
- **切勿将私密配置文件提交至公开仓库**：`.gitignore` 已默认忽略 `app/google-services.json`、`firebase-applet-config.json`、`*.jks`、`*.keystore` 与 `.env`。
- **自定义云端 API Key**：均在应用内安全输入，由 Android Keystore `AES-GCM` 硬件加密存储，已从系统云备份与换机迁移规则中排除。

---

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。
