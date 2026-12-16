<div align="center">

<img src="docs/logo.png" width="112" height="112" alt="ww.folio (文文拾光) Logo" />

# ww.folio · 文文拾光

**A local-first native Android personal finance ledger featuring iOS 26 Liquid Glass physics, interactive habit visualizations, a multi-turn Markdown table AI financial advisor, encrypted device-to-device sync, and automated bookkeeping.**

[English](README_EN.md) · [简体中文](README.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

[![Version](https://img.shields.io/badge/Version-v5.4.0%20(Build%2031)-111216?style=for-the-badge)](CHANGELOG.md)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%2B%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Firebase](https://img.shields.io/badge/Firebase-AI%20Logic%20%2B%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com/)
[![CI](https://img.shields.io/github/actions/workflow/status/yuelangmanle/ww.folio/android-ci.yml?style=for-the-badge&label=CI)](https://github.com/yuelangmanle/ww.folio/actions/workflows/android-ci.yml)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## ✨ Key Highlights

### 1. Apple iOS 26 Liquid Glass & 120Hz Tactile Motion
- **1:1 Interactive Liquid Glass Dock (`LumaFloatingDock`)**: Bidirectionally synced with `HorizontalPager` with fluid capsule stretch physics, directional refraction rims, and haptic tab boundaries.
- **Stacked-Deck Multi-Select Reordering & Optical Depth**: Silky spring-driven multi-select group drag for the cloud multi-model pool, Android 12+ hardware `RenderEffect` blur, and modal depth transitions.

### 2. Native Compose Habit Analytics & Interactive Charts
- **Interactive Polar Donut Chart (`LumaInteractiveDonutChart`)**: Canonical category & `#tag` breakdown with spring radial expansion, cross-filtering, and one-tap drill-down sheets.
- **6-Cycle Income vs. Net Expense + Net Savings Curve**, **Payday-Aligned Calendar Heatmap**, **Workday vs. Weekend Insights**, and **Spending Spike Anomaly Alerts (`>= +35%`)**.

### 3. Multi-Turn AI Financial Advisor with Native Markdown & Tables
- **Rich Markdown + GFM Table Renderer (`LumaMarkdownText`)**: Clean headings, bold highlights, lists, callouts, and horizontally scrollable Liquid Glass comparison tables with zero raw syntax leakage.
- **Persistent Multi-Session Memory & Financial Tools**: Full multi-turn conversation memory saved locally, session drawer (search, pin, rename, delete, new chat), context scope selector (`Current Cycle` / `Full Year` / `Minimal Privacy`), and interactive tools like **Pre-Purchase Sanity Check** and **Budget Allocation Tables**.

### 4. Encrypted Dual-Phone Sync, Auto-Bookkeeping & Hybrid AI
- **Dual-Phone Encrypted P2P Sync**: LAN mDNS, exclusive BLE discovery, NFC tap, QR, passcode direct connect, and secure API sync for bills, categories, rules, and AI profiles.
- **Smart Auto-Bookkeeping**: Payment notification & checkout attribution (distinguishing payment accounts from shopping platforms like Pinduoduo/Taobao/Meituan + automatic Breakfast/Lunch/Dinner time tags) and offline PP-OCRv5 receipt parsing.
- **Multi-Model Cloud Pool & On-Device AI**: OpenAI-compatible multi-model failover/round-robin pool, Apilot V2 interop, Firebase AI Logic (Gemini), and LiteRT-LM on-device models.

---

## 📦 Download & Automated Releases

- Grab the latest APK from **[GitHub Releases](https://github.com/yuelangmanle/ww.folio/releases/latest)** or use **Settings → Check for Updates** directly inside the app.
- Pushing a semantic version tag (`v*.*.*`) triggers `.github/workflows/release-apk.yml`, which automatically builds, checksums (`SHA256SUMS.txt`), and publishes `ww.folio-<tag>.apk`.

---

## 🔧 Build Locally

```bash
git clone https://github.com/yuelangmanle/ww.folio.git
cd ww.folio

# Run core logic unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"

# Build debug APK
./gradlew :app:assembleDebug
```

Requirements: **JDK 17+**, **Android SDK (`compileSdk 36`, `minSdk 24`)**.

---

## 📄 License

Distributed under the [MIT License](LICENSE).
