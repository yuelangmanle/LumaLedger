<div align="center">

<img src="app/src/main/res/drawable/ic_launcher_foreground.xml" width="88" height="88" alt="LumaLedger Logo" onerror="this.style.display='none'"/>

# LumaLedger (光羽记账)

**A local-first native Android personal finance ledger featuring iOS 26 Liquid Glass physics, Recharts-inspired interactive habit visualizations, hardware back-tap gestures, and heavy-user workflow engineering.**

[English](README_EN.md) · [简体中文](README.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

[![Version](https://img.shields.io/badge/Version-v2.2.0%20(Build%204)-111216?style=for-the-badge)](CHANGELOG.md)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%2B%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Firebase](https://img.shields.io/badge/Firebase-AI%20Logic%20%2B%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com/)
[![CI](https://img.shields.io/github/actions/workflow/status/yuelangmanle/LumaLedger/android-ci.yml?style=for-the-badge&label=CI)](https://github.com/yuelangmanle/LumaLedger/actions/workflows/android-ci.yml)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## ✨ Key Highlights

### 1. Apple iOS 26 Liquid Glass & Synchronized Pager Motion
- **1:1 Interactive Liquid Glass Dock (`LumaFloatingDock`)**: Bidirectionally synced with `HorizontalPager`. Users can either swipe between pages or drag directly across the bottom frosted dock bar with capsule stretch physics, directional 135° refraction rims, and haptic tab boundaries.
- **Layered Optical Modifiers (`LumaGlassModifiers.kt`)**: Hardware-accelerated Android 12+ `RenderEffect` backdrop blur, specular glass borders, and iOS modal depth transitions (`0.955x` scale + rounded corner recoil + background blur when sheets open).

### 2. Native Compose Recharts-Grade Spending Analytics (`StatsScreen`)
- **Interactive Polar Donut Chart**: Tap or scrub smoothly across slices with spring outer expansion, unfocused dimming, and quadrant-aware Liquid Glass tooltips displaying share %, MoM delta, and drill-down triggers.
- **Click-to-Drill-Down Inspector**: Tap any slice tooltip, ranking row, anomaly alert, or `#tag` chip to open a filtered modal sheet where transactions can be edited, refunded, settled, or deleted inline.
- **6-Cycle Income vs. Net Expense + Net Savings Curve**: Grouped bars paired with a smooth net-savings spline and interactive touch crosshair.
- **Billing-Cycle Spending Heatmap & Workday vs. Weekend Insights**: Quantile-calibrated 5-level heatmap calendar and workday vs. weekend daily average breakdown.
- **Spending Spike Anomaly Alerts & MoM/YoY Badges**: Automatically compares each category against its trailing 3-cycle baseline and flags spikes `>= +35%`.

### 3. Built for Heavy Daily Ledger Users
- **Custom Payday Billing Cycles (`1..28`)**: Shift all hero summaries, daily allowance, budgets, charts, heatmaps, and AI insights to your salary cycle (e.g., 10th to next 9th).
- **Daily Safe-to-Spend & Cross-Cycle Budget Rollover**: Live per-day remaining allowance with optional surplus/deficit carry-over between billing cycles.
- **Refund Offset (`REFUND` via `refundTargetTxId`)**: Credits accounts and offsets `netExpenseCny` cleanly without inflating income or gross spending.
- **Cross-Category `#Tags`**, **2-Second Quick Templates** with a **4s Dynamic Island Undo Toast**, **Multi-Dimensional Filtering & Sorting**, and **Long-Press Multi-Select Batch Operations** (bulk category, atomic account move, tag add, refund-safe delete).
- **Non-Destructive Room v2 (`Migration(1, 2)`)** & **Optional Google Sign-In + Firestore Zero-Trust Sync**.

### 4. Hardware Back-Tap Sensors, Stroke Gestures & Tri-Engine AI
- **Back-Tap & Screen Gesture Studio**: Hardware `TYPE_LINEAR_ACCELERATION` / high-pass accelerometer impulse detection with gyroscope rejection for Back Double/Triple-Tap, two-finger global swipes, and `Z / V / O` single-stroke pads.
- **Hybrid AI Stack**: Built-in **Firebase AI Logic (Gemini)** with zero login walls, **LiteRT-LM** on-device local LLM execution, and **Keystore AES-GCM encrypted** custom OpenAI-compatible API profiles.

---

## 📦 Download & Automated Releases

- Grab the latest APK from **[GitHub Releases](https://github.com/yuelangmanle/LumaLedger/releases/latest)** or use **Settings → Check for Updates** directly inside the app.
- Pushing a semantic version tag (`v*.*.*`) triggers `.github/workflows/release-apk.yml`, which automatically builds, checksums (`SHA256SUMS.txt`), and publishes `LumaLedger-<tag>.apk`.

---

## 🔧 Build Locally

```bash
git clone https://github.com/yuelangmanle/LumaLedger.git
cd LumaLedger

# Run core logic unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"

# Build debug APK
./gradlew :app:assembleDebug
```

Requirements: **JDK 17+**, **Android SDK (`compileSdk 36`, `minSdk 24`)**. Optional Firebase features work automatically once `app/google-services.json` is added; offline builds compile cleanly without it.

---

## 📄 License

Distributed under the [MIT License](LICENSE).
