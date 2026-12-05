# Changelog

All notable changes to **光羽记账 (LumaLedger)** are documented in this file.

## [2.1.0] - Build 3 (2026-12)

### iOS Optical Frosted Glass & Layered Depth Motion
- **Custom Compose Blur & Frosted Glass Modifiers (`LumaGlassModifiers.kt`)**: Added hardware-accelerated Android 12+ `RenderEffect.createBlurEffect` (`Modifier.lumaBackdropBlur`), multi-layer optical frosted glass surfaces (`Modifier.lumaFrostedGlass`) with directional specular light refraction rims, and hierarchical iOS modal depth transitions (`Modifier.lumaDepthLayer`) that smoothly scale (`0.955x`), round (`22.dp`), and Gaussian-blur the underlying viewport whenever any sheet or dialog opens.
- **Unified Apple Editorial Design Language Across All 5 Screens**: Harmonized all 17 categories, 8 achievement badges, and seed accounts/ledgers to a curated Swiss/Apple muted mineral palette; unified page headers (`LumaScreenHeader`), monochrome ink primary buttons (`LumaPrimaryButton`), frosted secondary buttons (`LumaFrostedButton`), tactile spring press physics, and subtle haptic feedback.

### In-App Update Checker & One-Tap Download
- **GitHub Releases Update Engine (`AppUpdateChecker.kt`)**: Added live semantic version comparison (`SemVer`) against configurable GitHub Releases (`owner/repo`), release notes preview, and Play-Policy-compliant one-tap download via system `DownloadManager` (with browser fallback).
- **Settings Changelog & Check for Updates**: Added dedicated「更新日志」and「检查更新」controls in「我的」settings.

### Principal Engineering Audit & Edge-Case Hardening
- **Atomic Room Transactions (`db.withTransaction`)**: Eliminated multi-step balance drift and partial writes across transaction CRUD, batch imports, recurring bill execution, auto-record confirmation, reimbursement settlement, ledger/account deletion, backup restore, and cloud merge.
- **Exact Integer-Cent Math (`MoneyMath.kt`)**: Replaced raw floating-point arithmetic in calculator expression evaluation and account balance updates with cent-precision rounding (`roundCents`) and hardened keypad token guards (blocking double decimals, >2 decimal digits, and consecutive operators).
- **Idempotency & Referential Integrity**: Guarded reimbursement settlement against double-credit races, blocked same-account transfers and deleting the last remaining account, migrated orphan transactions cleanly on ledger/account deletion, upgraded JSON backup to v2 (ledgers + accounts + deduplicated transactions), and remapped cloud-restored ledger/account foreign keys across devices.
- **Sensor & Notification Concurrency Fixes**: Fixed cold-start gravity spike on fallback `TYPE_ACCELEROMETER` in `BackTapSensorDetector`, and replaced unsynchronized notification dedup variables with a `Mutex`-protected 10-second expiring signature window.

## [2.0.0] - Build 2 (2026-12)

### Design & Craft Overhaul
- **Quiet-Luxury Editorial Aesthetic**: Replaced high-saturation aurora gradients and neon badges with a warm museum-porcelain light mode (`#F5F4F0` / `#FFFFFF` ceramic cards with `0.65dp` stone hairlines) and brushed obsidian dark mode (`#0D0D0F` / `#17171A` titanium cards).
- **Matte Obsidian Architectural Hero Cards**: Upgraded balance, net-worth, and check-in streak hero surfaces with subtle metallic diagonal sheen, champagne rim highlights, and tabular numerals (`tnum`).
- **Monochrome Tactile Controls**: Replaced the glowing quick-add orb with a sculpted monochrome `+ 记一笔` capsule and restrained architectural 5-tab floating dock.

### Firebase AI Logic & Optional Cloud Sync (Local-First)
- **Built-in Gemini AI via Firebase AI Logic + App Check (No Login Required)**: Streaming financial advisor insights, one-sentence/batch natural language structured JSON parsing, and multimodal receipt OCR now run directly through `Firebase.ai` with automatic model failover and zero sign-in friction.
- **Optional Google Sign-In & Firestore Cloud Sync**: Guests continue using the full local Room database offline with zero login walls. Signed-in users (Jetpack `CredentialManager` + `GetSignInWithGoogleOption`) can push local ledgers, accounts, transactions, savings goals, and budgets to Firestore and restore/merge across devices.
- **Zero-Trust Security Rules**: Strict owner-scoped Firestore rules validated against local emulator tests.

### Hardware Sensor & Custom Screen Gesture Engine
- **Removed Shake-to-Record**: Replaced shake detection with a precision **Back-Tap Sensor Engine** (`BackTapSensorDetector`) using `TYPE_LINEAR_ACCELERATION` (or high-pass `TYPE_ACCELEROMETER`) Z-axis impulse analysis combined with `TYPE_GYROSCOPE` rotation rejection.
- **Back Double-Tap & Back Triple-Tap**: Independent disambiguation timer with 3-tier sensitivity calibration (`低 / 标准 / 灵敏`) and built-in simulator triggers.
- **Custom Screen Gestures & Stroke Pad**: Added global two-finger vertical swipe detection (up/down) and an interactive single-stroke drawing pad recognizing `Z`, `V`, and `O`.
- **Full 7-Trigger Action Studio**: Freely map all 7 hardware & screen gestures to Manual Entry, Clipboard/Smart Parse, Batch Organizer, Receipt OCR, Privacy Mask Toggle, AI Advisor, or Disabled.

### Packaging & Performance
- Enabled legacy compressed JNI packaging (`useLegacyPackaging = true`), reducing debug APK size by ~37% for faster emulator loading and installation.

## [1.0.0] - Build 1 (2026-12)
- Initial release of LumaLedger with 5-tab navigation (`明细`, `统计`, `AI顾问`, `存钱`, `我的`), multi-ledger management, LiteRT-LM on-device LLM import, custom OpenAI-compatible API profile routing, payment notification listener auto-bookkeeping, liquid savings jars, savings challenges, budget traffic lights, recurring bills, multi-currency support, reimbursement/AA settlement, biometric lock, and CSV/JSON export & restore.
