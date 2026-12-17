# Changelog

All notable changes to **文文拾光 (ww.folio)** (formerly 光羽记账 / LumaLedger) are documented in this file.

## [5.7.0] - Build 34 (2026-12)

### Transaction Life-Memory Vault (Journal + Photo / Cross-OEM Motion Photo / Video / Voice Memo + HDR Lightbox), Duplicate-Free `.nomedia` Isolated Storage, Continuous Streak Sync & Full-App Tactile Physics Overhaul
- **Transaction Rich Memory Capsules (`TransactionMediaModels.kt` / `TransactionMemorySection.kt` / `QuickEntrySheet.kt` / `LedgerScreen.kt`)**:
  - Extended `TransactionEntity` (Room v4 non-destructive `MIGRATION_3_4`) with `journalBody` and `mediaAttachmentsJson`, enabling free-form life notes/rants plus up to multiple **Photos**, **Motion/Live Photos**, **Videos**, and **`.m4a` Voice Memos** directly inside both Manual Entry and the Transaction Detail Editor.
  - Added an inline `VoiceMemoRecorder` with live 24-bar audio amplitude metering and interactive in-card playback controls.
- **Duplicate-Free `.nomedia` Media Vault & Custom External SAF Storage (`MediaVaultManager.kt` / `ProfileHubScreen.kt` / `AndroidManifest.xml`)**:
  - Imported visual media uses the zero-permission Android Photo Picker (`PickMultipleVisualMedia`) and copies raw bytes **1:1** into an isolated `.nomedia`-protected vault (`ww_folio_media_vault` or any user-selected SAF `OpenDocumentTree` folder outside `/Android/data/...` with 1-tap lossless migration). Temp camera captures are deleted immediately after ingestion so Gallery and WeChat never display duplicate media.
- **Cross-OEM Motion Photo Compatibility & HDR Lightbox Viewer (`MotionPhotoAndHdrParser.kt` / `MediaLightboxViewer.kt`)**:
  - Added pure raw-byte Motion/Live Photo detection across Google Pixel (`MicroVideoOffset` / XMP v2 `Container:Directory`), Samsung (`MotionPhoto_Data`), Xiaomi, OPPO/realme (`OLive`), and vivo/Honor JPEG/HEIC+`ftyp` trailers.
  - Built an immersive HDR-enabled Lightbox viewer (`COLOR_MODE_HDR` API 26+, `Bitmap.hasGainmap()` API 34+) supporting `HorizontalPager` swiping, double-tap spring zoom, pinch/pan, swipe-to-dismiss, live Motion Photo MP4 trailer playback, and inline MP4 scrubber controls.
- **Continuous Check-In Streak Sync (`StreakMergeCalculator` / `LocalSecureStore.kt` / `FinanceRepository.kt` / `SyncModelsAndDiffEngine.kt` / `ApiSyncEngine.kt`)**:
  - Retained 365 days of check-in history and synchronized `currentStreak`, `bestStreak`, `lastRecordDate`, `checkInDates`, and `unlockedBadges` across Dual-Phone Sync, API/WebDAV Sync, and JSON backups using deterministic date-union merge and streak recalculation.
- **Full-App 120Hz Physics & Tactile Feedback (`LumaGlassModifiers.kt` / All 5 Screens + Sheets)**:
  - Unified staggered elastic entrances (`lumaElasticEntrance`), `animateItem()` placement physics, spring press scales, and tactile `HapticFeedbackType` feedback across Ledger, Stats, AI Advisor, Savings & Goals, Profile Hub, and Quick Entry.

## [5.6.0] - Build 33 (2026-12)

### Dual-Device Multiset Sync & Exact Balance Alignment, 5-Mode Animated 3D Rich Charts Studio, Status Bar Quick-Capture + Full-Screen Edge Light-Wave Dynamic Island Linkage & AI Advisor Soft Feathered Viewport
- **Dual-Device Sync Income & Account Balance Convergence (`SyncModelsAndDiffEngine.kt` / `FinanceRepository.kt` / `DualPhoneSyncCoordinator.kt` / `DualPhoneSyncCards.kt` / `ApiSyncScreen.kt`)**:
  - Replaced single-set transaction deduplication with a strict 1-to-1 **Consumable Multiset Index** (exact-hash pass first, then ±120s fuzzy pass) and removed intra-batch `seenHashes` collapsing in `FinanceRepository.applySyncMerge`, fixing the bug where two legitimate same-minute identical-amount incomes/transfers deduplicated against each other during sync.
  - Added `AccountBalanceMergePolicy.ALIGN_TO_PEER_BALANCES` (`对齐对端余额`), automatically detecting baseline balance mismatches across matched accounts and computing `alignedTargetBalance = peerBalance + localOnlyDeltaCny` so both synced phones converge to the exact same cent even when initial/manually-calibrated baselines differed or zero new transactions remain.
- **5-Mode Animated Rich Charts Studio (`LumaRichChartsStudio.kt` / `StatsScreen.kt`)**:
  - Built a native Compose Canvas 5-mode visualization studio featuring **环形图 (Donut)**, **3D 立体饼图 (360° interactive orbit extruded 3D Pie with radial + Z-axis levitation pop-out)**, **立体柱状图 (Staggered elastic 3D beveled Bars)**, **趋势折线图 (Smooth Bézier area curve with pulsing beacon & magnetic scrubbing crosshair)**, and **玫瑰图 (Staggered bloom Nightingale Rose)** with fluid spring `AnimatedContent` morphing and shared floating drill-down tooltips.
- **Status Bar Persistent Notification Quick Capture + Luminous Edge Light-Wave & Dynamic Island Animation (`LumaKeepAliveService.kt` / `LumaQuickTileService.kt` / `CrossAppEdgeOverlayManager.kt` / `PaymentAccessibilityCapture.kt`)**:
  - Upgraded the silent persistent notification to **文文拾光自动记账守护中** with a 1-tap **⚡ 识屏补记** action button that collapses the shade in-place without launching an Activity and scans the underlying app immediately.
  - Added a GPU-accelerated full-screen non-touchable **Edge Light-Wave + glass scanline sweep** (`LumaEdgeLightWaveView`) synchronized with an orbital-ring **Dynamic Island scanning pill** (`LumaOrbitalScanRingView`) and OEM Live Island pulse, automatically hidden during silent screenshots so captures remain pristine.
- **AI Advisor Soft Feathered Viewport & Brand Polish (`AiAdvisorScreen.kt` / `LedgerScreen.kt` / `QuickEntrySheet.kt`)**:
  - Eliminated the harsh horizontal clipping edge above the AI Advisor input capsule using a `24.dp` rounded viewport with vertical offscreen alpha-feathering, softened bubble corners, `animateItem` spring message entrances, Liquid Glass follow-up pills, and cleaned remaining legacy brand strings (`LUMALEDGER` → `WW.FOLIO`, `光羽` → `文文拾光`).

## [5.5.0] - Build 32 (2026-12)

### Bespoke Duotone-Glass Vector Icon System, AI Advisor Fixed Cloud Model Lock, Unclipped Top-Layer Badge + Clear All Sessions, High-Contrast Scope Banner & Smarter Local Small-Expense Analytics
- **Complete Bespoke Vector Icon Redraw (`LumaIcons.kt`)**:
  - Redrew all 70+ built-in icons (including the 5 bottom-dock navigation icons, category icons, AI/sync controls, and new `Lock`/`LockOpen` icons) in a unified iOS 26 Duotone-Glass Rounded-Stroke vector language (`fillAlpha = 0.14–0.22` dynamically inheriting Compose tint + crisp `1.85–2.0dp` rounded optical strokes).
- **AI Advisor Fixed Single Cloud Model Lock & Unclipped Header Badge (`AiAdvisorScreen.kt` / `AdvisorToolsSheets.kt` / `ModelRoutePickerDialog.kt` / `LocalSecureStore.kt` / `LumaViewModel.kt`)**:
  - Added a dedicated **固定云端模型** button (persisted via `LocalSecureStore`) so multi-turn conversations can stay pinned to a single chosen cloud model or Built-in Gemini without multi-model pool rotation breaking context, with 1-tap **解锁轮换** to return to global scenario routing.
  - Rebuilt `AdvisorHeaderCircleButton` using an unclipped `48.dp` outer container with the numeric session badge on a top-layer `.zIndex(10f)` sibling, completely eliminating Material 3 `IconButton` clipping; added **清空** with confirmation dialog inside `AdvisorSessionManagerSheet` to reset all history sessions and badge count to zero.
  - Fixed the unreadable dark-on-dark scope explanation banner under **本周期 / 全年总览** with tinted high-contrast surfaces, split the engine card into 2 spacious rows to eliminate `本地智能规则 · 0...` truncation, and upgraded `LumaMarkdownTableCard` to auto-fill available card width proportionally with tabular numerals.
- **Plain-Language Local Small-Expense Analytics (`LocalFinancialAdvisorEngine.kt`)**:
  - Replaced confusing "拿铁因子" jargon with **小额高频与隐形漏财体检**, filtered generic payment channel noise (`微信支付` / `支付宝` / `银行卡`) out of recurring merchant alerts, and switched to mutually exclusive bucketing so overlapping small expenses are never double-counted in monthly/annual savings estimates.

## [5.4.0] - Build 31 (2026-12)

### AI Advisor Polish & 0ms Smart Local Engine, Active Account Balance Island Reconciliation, System Screenshot Share Target & Multi-OEM Dynamic Island Adaptation
- **AI Financial Advisor Polish & 0ms Local Rule Engine (`AiAdvisorScreen.kt` / `LocalFinancialAdvisorEngine.kt` / `LumaGlassModifiers.kt` / `AiModels.kt` / `LumaViewModel.kt`)**:
  - Eliminated the large keyboard gap above the IME in `AiAdvisorScreen` by collapsing dock bottom clearance when the soft keyboard opens; fixed the bottom white glare crescent on circular glass header buttons and the clipped history count badge.
  - Added clear human-readable data scope explanations beneath **本周期 / 全年总览 / 轻量隐私**, redesigned the 5-row vertical stack into an airy 2×2 Bento Glass Grid + featured savings roadmap strip, and added a 1-tap **⚡ 本地速算** mode powered by `LocalFinancialAdvisorEngine` outputting Markdown + GFM tables offline in 0ms.
- **Active Account Balance Recognition & Super Island Reconciliation (`AccountBalanceScreenParser.kt` / `FinanceRepository.kt` / `CrossAppEdgeOverlayManager.kt` / `PaymentAccessibilityCapture.kt`)**:
  - Extended active capture triggers (volume chord, double-press, edge strip, QS tile) to recognize WeChat Wallet/零钱通, Alipay/余额宝/花呗, and major bank balance screens (strictly rejecting payment receipts and password pages) and pop an interactive balance calibration Super Island offering **仅改余额** (direct balance update) or **差额记「其他」** (atomic `other_exp`/`other_inc` adjustment transaction keeping cashflow and balance 100% aligned for both assets and liabilities).
- **System Screenshot Share Target with Fast Engine Choice (`AndroidManifest.xml` / `strings.xml` / `ShareImageDispatchSheet.kt` / `AiRepository.kt` / `MainActivity.kt`)**:
  - Registered **文文拾光 · 识图记账** for `ACTION_SEND` & `ACTION_SEND_MULTIPLE` (`image/*` + `clipData` fallback) so Android floating screenshot previews share directly into a 1-tap engine selector (**按预设路由识别** | **极速离线识别** | **云端视觉精析** | **识别为账户余额截图校准**).
- **Multi-OEM Dynamic Island / Live Notification Adaptation (`OemLiveIslandAdapter.kt` / `NotificationHelper.kt` / `AutoAccountingHubDialog.kt`)**:
  - Added native live-capsule protocol support for **OPPO / OnePlus / realme ColorOS 流体云**, **vivo / iQOO OriginOS 原子岛**, **Honor MagicOS 灵动胶囊**, and **Meizu Flyme 实况通知** alongside Xiaomi HyperOS Super Island and Android 16 Live Updates, complete with device auto-detection and 1-tap demo testing in the Auto Accounting Hub.

## [5.3.0] - Build 30 (2026-12)

### Brand Renewal to 文文拾光 (`ww.folio`) + Seamless Custom Icon, Donut Chart Duplicate-Slice Fix, AI Advisor Markdown Tables & Multi-Session Memory, and Model Pool Physical Deck Drag Overhaul
- **Brand Upgrade to `文文拾光` (`ww.folio`) & Seamless Watercolor App Icon (`metadata.json` / `strings.xml` / `res/drawable/` / `res/mipmap-*` / `README*.md` / `.github/workflows/`)**:
  - Officially rebranded the app to **文文拾光** (`ww.folio`), migrating GitHub release updater default repo slug to `yuelangmanle/ww.folio` (with automatic seamless upgrade for existing installs) and updating CI/release APK naming to `ww.folio-v*.apk`.
  - Crafted a seamless full-bleed cream/sage watercolor adaptive icon (`ic_wwfolio_foreground_art.png`) and all 5 density mipmaps (`mdpi`–`xxxhdpi`) from the custom artwork with zero corner seams, and replaced the broken XML README logo with a crisp transparent-squircle `docs/logo.png`.
- **Category Donut Chart Duplicate "其他" Slice Fix (`FinanceAnalyticsEngines.kt` / `Categories.kt` / `StatsScreen.kt` / `LumaInteractiveCharts.kt`)**:
  - Normalized every transaction's category ID through `FinanceCatalog.findCategoryForType(tx.categoryId, targetType)` before aggregation in `sumByCategoryCents`, `computeCategoryBreakdown`, `detectSpendingAnomalies`, and `filterByDimension`, plus defensive ID deduplication in `LumaInteractiveDonutChart`. Unknown or deleted custom categories now merge cleanly into ONE canonical `"其他"` slice instead of producing two disconnected highlighted arcs.
- **AI Financial Advisor Overhaul — Native Markdown + Tables, Multi-Turn Context & Persistent Session Manager (`LumaMarkdownText.kt` / `AiAdvisorScreen.kt` / `AdvisorToolsSheets.kt` / `AiModels.kt` / `AiRepository.kt` / `OpenAiCompatibleClient.kt` / `LocalSecureStore.kt` / `LumaViewModel.kt`)**:
  - Built a streaming-safe native Compose Markdown & GFM Table renderer (`LumaMarkdownParser` + `LumaMarkdownText`) eliminating raw `###`, `**`, `*`, and `---` syntax while rendering structured financial Markdown tables in horizontally scrollable Liquid Glass cards; updated the AI advisor system prompt to explicitly allow and encourage structured tables.
  - Added true multi-turn conversation memory (passing up to 12 prior turns across Cloud Pool, Custom Cloud API, Built-in Gemini, and Local LiteRT-LM) with atomic local JSON persistence (`advisor_sessions_v1.json`) surviving app restarts, plus a full **会话管理** bottom sheet (new chat, search, pin, rename, delete).
  - Added practical personal finance tools: live financial health strip, 3-tier context privacy scope selector (**本周期** / **全年总览** / **轻量隐私**), interactive **买前冷静评估** dialog, 1-tap structured table analysis prompts, copy/regenerate actions, and streaming cancel.
- **Multi-Model Pool Visual Artifact Elimination & Fluid Stacked-Deck Multi-Select Drag (`MultiModelPoolCard.kt`)**:
  - Eliminated the abrupt inner rectangle shadow artifact during drag, release, and rest by replacing `Modifier.shadow` over translucent surfaces with opaque color-blended card surfaces and `RoundedCornerShape(15.dp)` clipped `graphicsLayer` elevation.
  - Rebuilt multi-select drag with `ModelPoolDragPhysics` and `positionInParent()` coordinates so all selected companion cards magnetically glide and fan into a physical card deck onto the dragged card while unselected cards smoothly part by the exact multi-slot group height.

## [5.2.0] - Build 29 (2026-12)

### Keyboard Inset Fix, Origin Platform + Item + Meal Multi-Tagging, Concise Sentence Titles, Super Island Tag Search/Add & 120Hz Foreground Scroll Optimization
- **Global Keyboard Inset & Modal Spacing Fix (`AndroidManifest.xml` / `LumaDialogComponents.kt` / `MainActivity.kt` / `AiAdvisorScreen.kt` / Screen Dialogs)**:
  - Set `android:windowSoftInputMode="adjustResize"` on `MainActivity` to stop `adjustPan` from double-lifting DecorView alongside Compose `WindowInsets.ime`.
  - Introduced unified `Modifier.lumaImeBottomPadding()` (`WindowInsets.ime.union(WindowInsets.navigationBars)`) across dialogs and screens, fixed `LumaBottomSheetOverlay` / `LumaBottomSheet` with `.statusBarsPadding().imePadding()` + `navigationBars.exclude(ime)`, and auto-hid `LumaFloatingDock` / `LumaQuickAddOrb` while the IME is open.
- **Origin Platform Attribution, Multi-Dimensional Auto-Tagging & Self-Learning Pollution Guard (`CheckoutContextAndAccountResolver.kt` / `SmartTaggingEngine.kt` / `PaymentAccessibilityCapture.kt` / `PaymentNotificationListenerService.kt` / `UserLearningMemory.kt` / `LocalRuleEngine.kt`)**:
  - Unified all active/passive accessibility and notification captures through `CheckoutContextCache.calibrateCapturedRecord(...)` with 180s `RecentOriginApp` tracking across 23 commerce/lifestyle apps: keeps payment account accurately bound to `微信`/`支付宝` while automatically appending origin platform tags (`#拼多多`, `#淘宝`, `#抖音`, `#美团`, etc.), rich item sub-tags (`#网购`, `#购物`, `#服饰`, `#买菜`, `#水果`, `#零食`, `#美妆`, `#数码`, `#日用`), and time-based meal tags (`#早餐`/`#午餐`/`#晚餐` with guaranteed `forceSlot` preservation).
  - Hardened `UserLearningEngine` with `GENERIC_UNLEARNABLE_PATTERNS` + `isLearnablePattern(...)` across learning, matching, and JSON loading so generic tokens like `"支付"` or `"微信支付"` can never hijack category classification.
- **Concise Core Titles for Sentence & AI Entry (`LocalNlpParser.kt` / `AiRepository.kt` / `UserLearningMemory.kt`)**:
  - Added `LocalNlpParser.distillConciseTitle(...)` and upgraded AI system/compact prompts so conversational sentences like `"拼多多用微信支付买了双棉鞋，11.95 元。"` distill cleanly to `"棉鞋"` and `"美团月付 23 块钱买了晚饭。"` to `"晚饭"`, while preserving real merchant/store names verbatim.
- **Super Island Fast Tag Search & Instant Creation (`CrossAppEdgeOverlayManager.kt` / `PaymentAccessibilityCapture.kt`)**:
  - Added a `"TAG"` mode to the Super Island visual grid picker (accessible via `# 标签 ▾` on the quick bar or `+ 查找/新增` inside Edit Panel) with live search, multi-select grid (up to 6 tags), and 1-tap `+ 创建并打上「#xxx」` creation persisted to `LocalSecureStore`.
- **120Hz Foreground Scroll Smoothness (`MainActivity.kt` / `LumaGlassModifiers.kt` / `GlassComponents.kt` / `LedgerScreen.kt`)**:
  - Isolated `LumaBottomChromeHost` so reading `pagerState.currentPageOffsetFraction` and `WindowInsets.ime` never recomposes the root tree; lowered `HorizontalPager` `beyondViewportPageCount` to `1`; eliminated per-frame RenderThread hardware shadows on non-elevated scrolling glass cards and low-elevation chips; skipped `MutableInteractionSource` on non-clickable `LumaGlassCard`s; memoized `TransactionRowItem` gradient brushes and replaced multi-pass `FlowRow` with lightweight single-pass `Row`.

## [5.1.0] - Build 28 (2026-12)

### Dual-Stack BLE L2CAP Bluetooth Fix, 1-Tap PIN-Free Direct Connect (ECDH P-256), Time-Based Food Meal Auto-Tags & Deep Background Battery Optimization
- **Dual-Stack Bluetooth Sync — BLE L2CAP CoC First + Classic RFCOMM Fallback (`NearFieldSyncTransports.kt` / `LumaBleDiscoveryEngine.kt` / `SyncModelsAndDiffEngine.kt` / `DualPhoneSyncCoordinator.kt`)**:
  - Solved real-device Bluetooth connection failures on Android 10–16 / HyperOS where Classic Bluetooth MAC is masked (`02:00:00:00:00:00`) and phones are not Classic-discoverable.
  - Host now opens a BLE L2CAP Connection-Oriented Channel (`listenUsingInsecureL2capChannel`) alongside Classic RFCOMM and publishes its dynamic `psm` in Luma's exclusive BLE GATT metadata and pairing tickets; Client pauses BLE scanning to eliminate HyperOS radio contention and connects directly over BLE L2CAP CoC with zero system pairing dialogs, falling back cleanly to Classic RFCOMM when needed.
- **1-Tap PIN-Free Direct Connect with Ephemeral ECDH P-256 (`SyncModelsAndDiffEngine.kt` / `DualPhoneSyncCoordinator.kt` / `DualPhoneSyncScreen.kt` / `DualPhoneSyncCards.kt`)**:
  - Tapping any discovered nearby Luma phone (or magnetic proximity banner) now connects directly without typing a 6-digit PIN or link.
  - Upgraded `SyncFramedChannel` to Protocol v3 ephemeral **ECDH P-256** key agreement + **AES-256-GCM** + dynamic **HMAC-SHA256** + 4-digit **SAS verification code** shown on both devices for Host 1-tap approval (and zero-prompt instant reconnect for already-trusted devices), while keeping 100% compatibility with Protocol v2 PIN/QR/NFC tickets.
- **Time-Based Auto Meal Tags for Food Category (`SmartTaggingEngine.kt` / `LocalNlpParser.kt` / `UserLearningMemory.kt` / `FinanceRepository.kt` / `QuickEntrySheet.kt` / `CrossAppEdgeOverlayManager.kt`)**:
  - Transactions categorized as `food` (餐饮) across manual entry, single/batch AI parsing, and auto-capture / Super Island automatically receive `#早餐` (`04:00–10:29`), `#午餐` (`10:30–15:59`), or `#晚餐` (`16:00–03:59`) based on transaction time (skipping when an explicit meal tag is already present or for grocery-only bills), with 1-tap `#tag ×` cancellation everywhere.
- **Deep Background Battery & Wakeup Optimization (`PaymentAccessibilityCapture.kt` / `payment_accessibility_config.xml` / `PpOcrOnnxEngine.kt` / `DualPhoneSyncCoordinator.kt` / `LumaViewModel.kt` / `MainActivity.kt` / `luma_summary_widget_info.xml`)**:
  - Dynamically scopes `PaymentAccessibilityService` `eventTypes` so `TYPE_WINDOW_CONTENT_CHANGED` is ONLY active while inside allowlisted payment apps with screen on (~95% fewer background Binder IPC wakeups), strips `FLAG_REQUEST_FILTER_KEY_EVENTS` when volume trigger is OFF, adds `ACTION_SCREEN_OFF`/`ACTION_SCREEN_ON` sleep receiver, caches prefs/PowerManager, and throttles passive content scans to 2.6s.
  - Switched `PpOcrOnnxEngine` to lazy-only initialization (stopping background ONNX native warmup on boot/launch) and releases native ONNX sessions on screen-off / background; pauses Firestore live observer on `MainActivity.onStop()`; pauses Dual-Phone Sync BLE/NFC/LAN/Wi-Fi Direct radios immediately on background with 12s BLE power step-down and 5-minute idle auto-sleep; raised widget `updatePeriodMillis` from 30m to 6h.

## [5.0.0] - Build 27 (2026-12)

### Dual-Phone Sync Engine v5 Overhaul: P2P AI API Encrypted Sync, True Offline QR Decoding, Exclusive Luma Radar, Dual-Engine Tap & Hyper-Kinetic Liquid Glass Animations
- **Phone-to-Phone Encrypted AI API Configuration Sync (`SyncModelsAndDiffEngine.kt` / `LocalSecureStore.kt` / `FinanceRepository.kt` / `DualPhoneSyncCoordinator.kt` / `DualPhoneSyncScreen.kt` / `DualPhoneSyncCards.kt`)**:
  - Added first-class P2P dual-phone sync for custom AI API profiles (provider name, BaseURL, API key, model list, vision flags, plus optional scenario routing & cloud multi-model pool) with 1-tap content presets (**账单与账户** | **账单 + API** | **仅同步 API**).
  - Enforced strict Protocol v2 **AES-256-GCM + HMAC-SHA256** transport whenever API profiles are transmitted (refusing plaintext downgrade), added smart deduplication & update diffing with masked API key preview (`sk-a1••••f9`) before commit, and re-encrypts every imported API key immediately under the receiving device's own Android Keystore key.
- **Pure-Kotlin Offline QR Code Decoder (`LumaQrCodeDecoder.kt` / `DualPhoneOpticalScannerDialog.kt`)**:
  - Built a zero-dependency ISO/IEC 18004 QR decoder (Versions 1–10, HybridBinarizer + Otsu fallback, 1:1:3:1:1 finder detection, alignment refinement, 3×3 perspective homography, BCH format decode, and full GF(256) Reed-Solomon error correction) decoding full multi-channel `luma://sync?v=2&...` tickets directly from CameraX YUV frames and gallery screenshots.
- **Exclusive Luma-Only Deduplicated Radar & Direct 6-Digit PIN Connect (`LumaBleDiscoveryEngine.kt` / `NearFieldSyncTransports.kt` / `DualPhoneSyncCoordinator.kt`)**:
  - Added exclusive 128-bit BLE Service UUID (`9a7b4f00-4c55-4d41-5359-4e4300000001`) + GATT endpoint metadata (never broadcasting plaintext PINs), exclusive Wi-Fi Direct DNS-SD (`_lumaledger._tcp`) with Android 10+ deterministic custom Group Owner & strict `192.168.49.x` P2P socket routing, and strict `wlan*`/`ap*` Wi-Fi allowlist filtering (rejecting cellular `rmnet*`/`ccmni*` & VPN `tun*` IPs).
  - Deduplicates multi-channel discoveries by `deviceId` into unified peer cards and supports direct 6-digit PIN auto-matching via non-reversible `pinHash` across LAN/BLE/Wi-Fi Direct with zero IP typing.
- **Dual-Engine "碰一碰" & Hyper-Kinetic Liquid Glass Animations (`LumaNfcHceService.kt` / `DualPhoneSyncAnimations.kt` / `DualPhoneTransferAnimation.kt`)**:
  - Added lock-free in-place HCE ticket URI updates + Android 15 `setDiscoveryTechnology(FLAG_READER_DISABLE, FLAG_LISTEN_NFC_PASSIVE_A)` alongside a BLE Ultra-Close Magnetic Proximity (`RSSI >= -48 dBm`) second engine to eliminate HyperOS transit-card hijacking.
  - Reimagined both `NfcMagneticTapStage` and `SyncTransferBeamStage` with dark luminous Liquid Glass canvases, swirling dual-aurora nebulae, braided plasma ribbons, 18 comet-tailed energy orbs, double-helix DNA dedup vortex, supernova burst, and live `MB/s` throughput telemetry.

## [4.4.0] - Build 26 (2026-12)

### Bank-Grade Custom REST / WebDAV API Sync & One-Sentence AI Parse Responsiveness Overhaul
- **Zero-Knowledge Encrypted REST / WebDAV API Sync Center (`ApiSyncEngine.kt` / `ApiSyncScreen.kt` / `LocalSecureStore.kt` / `ProfileHubScreen.kt`)**:
  - Added full-screen **API 加密同步中心** supporting both Standard REST API (`GET` pull / `PUT` or `POST` push) and WebDAV single-file sync (`GET` / `PUT` with `If-Match` optimistic concurrency) plus Bearer Token, Custom Header (`X-API-Key`), and Basic Auth modes.
  - Hardened transport and storage security: enforces HTTPS/TLS for all public hosts (private LAN `http://` requires explicit opt-in), blocks cloud link-local metadata addresses (`169.254.x.x`), embedded URL credentials, header injection, and cross-origin HTTP redirects (`followRedirects = false`), stores all tokens/passphrases encrypted via **AndroidKeyStore AES-256-GCM**, supports optional zero-knowledge **PBKDF2-HMAC-SHA256 (120k iters) + AES-256-GCM** end-to-end encryption (`luma-e2ee-v1`) and mutual **HMAC-SHA256** request/response signing with 128-bit nonce and ±300s replay-window protection, enforces 16MB wire / 32MB GZIP decompression caps, and runs $O(N+M)$ preview-before-write deduplication before committing.
- **One-Sentence & Batch AI Recognition Responsiveness & Live UX Overhaul (`LumaViewModel.kt` / `QuickEntrySheet.kt` / `GlassComponents.kt` / `AiRepository.kt`)**:
  - Fixed all root causes behind 「一句话识别 / AI 深度整理」 occasionally appearing unresponsive: tracked `activeParseJob` with monotonic `parseRequestSeq` so new taps cleanly supersede any stale/hung prior request instead of staying locked, added a 35-second timeout ceiling with automatic local Chinese NLP fallback banner, added 1-tap `cancelActiveParse()`, and ensured reopening the sheet never inherits a stuck `isParsing = true` state.
  - Upgraded `QuickEntrySheet` & `LumaPrimaryButton` with instant soft-keyboard dismissal on tap, inline button spinner (`AI 识别中…`), a prominent **above-the-fold live progress card** displaying active engine name, live elapsed seconds (`已耗时 Xs`), and a 1-tap 「取消」 button, plus automatic smooth scroll to generated drafts.

## [4.3.0] - Build 25 (2026-12)

### Principal Architecture Audit: 100x Algorithmic & Database Acceleration + Financial Integrity Hardening
- **100x Faster Sync Diff, Catalog & Single-Pass Dashboard Pipeline (`SyncModelsAndDiffEngine.kt` / `Categories.kt` / `FinanceAnalyticsEngines.kt` / `LumaViewModel.kt` / `LedgerScreen.kt`)**:
  - Replaced $O(N \times M)$ nested fuzzy matching in `SyncDiffEngine.computeDiff` with an $O(N + M)$ bucket index keyed by `(amountCents, type)` and `120s` time buckets (`ThreadLocal<MessageDigest>` + hex table hashing), accelerating 5,000 × 5,000 dual-phone diffs from >15 seconds to ~50 ms.
  - Replaced per-lookup 5-list allocations in `FinanceCatalog.findCategory` with an atomic `@Volatile CatalogSnapshot` $O(1)$ `HashMap` + pre-lowercased keyword table.
  - Collapsed `LumaViewModel.dashboard` from 5+ full-history passes and per-bill `SimpleDateFormat` calls into **one single pass** with reusable `Calendar`, hot day-range cache, zero-allocation `CharArray` date/time formatters, and exact integer-cent accumulators; extended `LedgerScreen` 120Hz precomputed day-group reuse to calendar day filters.
  - Converted `filterTransactionsInYear` to $O(1)$ year epoch bounds, and upgraded `computeSixMonthTrend`, `detectSpendingAnomalies`, `computeCalendarHeatmap`, and `MultiFilterEngine.filterAndSort` to single-pass integer-cent scans.
- **SQLite Composite Indexing (`MIGRATION_2_3`), Batch Writes & Chunked Queries (`Entities.kt` / `AppDatabase.kt` / `FinanceDao.kt` / `FinanceRepository.kt`)**:
  - Added 8 named composite B-tree SQLite indices via non-destructive Room `MIGRATION_2_3`, added batch `@Insert`/`@Update` DAO methods with aggregated per-account integer-cent balance updates (1 SQLite `UPDATE` per account instead of $N$), and added 500-item SQL `IN (...)` chunking to eliminate `SQLiteException: too many SQL variables` when bulk-editing >999 bills.
- **8 Critical Financial Integrity, Edge-Case & Concurrency Bug Fixes (`MoneyMath.kt` / `FinanceRepository.kt` / `FinanceAnalyticsEngines.kt` / `DualPhoneSyncCoordinator.kt` / `StatsScreen.kt`)**:
  - Fixed JSON backup restore double-applying imported transaction deltas on newly restored accounts (and preserved `NO_ACCOUNT_ID`).
  - Fixed dual-phone sync failing to increment `refundedAmountCny` on pre-existing local `EXPENSE` rows when importing linked `REFUND` bills.
  - Fixed `deleteAccount` leaving orphaned `recurring_rules` and degenerate `A → A` self-transfers.
  - Fixed monthly recurring rules on day 29–31 silently skipping February/short months (clamped to month max day) and implemented ISO-week `WEEKLY` recurring execution.
  - Fixed DST spring-forward/fall-back day-count off-by-one errors in `BillingCycleRange`, IEEE-754 `-0.0` (`-¥0.00`) and `Long` overflow in `MoneyMath`, stale `StatsScreen` cache on `paydayStartDay`/`customCategories` changes, and added an `AtomicBoolean` double-tap commit guard in `DualPhoneSyncCoordinator`.

## [4.2.2] - Build 24 (2026-12)

### Real-Time Send/Receive Transfer Beam Animation, 120B Chunked NFC HCE Fix & Transport Stability Overhaul
- **Real-Time Directional Send & Receive Energy Beam Animation (`DualPhoneTransferAnimation.kt` / `DualPhoneSyncScreen.kt` / `DualPhoneSyncCoordinator.kt`)**: Replaced the generic progress spinner during sync with a 120Hz sculpted Liquid Glass dual-phone kinetic conduit driven by live 4KB chunk byte telemetry — glowing **Champagne-Gold light droplets** stream Left → Right while sending local bills, **Emerald-Green energy particles** stream Right → Left with absorption ripples while receiving peer snapshots, twin-helix particles converge into a deduplication prism while diffing, and phase transitions trigger crisp tactile haptics alongside live KB & percentage progress.
- **NFC Tap ("碰一碰") Chunked HCE Protocol & Proximity Detection Fix (`LumaNfcHceService.kt` / `DualPhoneSyncScreen.kt`)**: Solved silent NFC APDU truncation on real Android phones by splitting multi-channel pairing tickets into <=120-byte ISO 7816-4 chunks (`<=125B` per APDU response, backward-compatible with v4.2.1); explicitly calls `disableReaderMode` before `registerAidsForService` + `setPreferredService` for HyperOS/MIUI/ColorOS HCE routing; sets `EXTRA_READER_PRESENCE_CHECK_DELAY = 2000ms`; and detects idle peers (`6A82`) with immediate UI + toast guidance plus an explicit 「发射主机 vs 感应接收端」 role pill.
- **LAN Wi-Fi, Wi-Fi Direct & Bluetooth Real-Device Stability Overhaul (`NearFieldSyncTransports.kt` / `SyncModelsAndDiffEngine.kt`)**: Added a dual-engine **UDP Broadcast Beacon (port 39484)** alongside NSD for instant LAN discovery across OEM routers/hotspots, explicit `TRANSPORT_WIFI` `Network.socketFactory` & `192.168.49.x` P2P interface socket binding to prevent Cellular 4G/5G split-routing timeouts, Android 10+ zero-popup `WifiP2pConfig.Builder().setNetworkName(ssid).setPassphrase(pass)` fast-join with masked `02:00:00:00:00:00` MAC filtering, 4KB L2CAP-safe chunked framing, a 3-step Insecure→Secure→Retry Bluetooth RFCOMM ladder with `250ms` post-discovery settle delay and 1-tap 「开启蓝牙可被发现（300秒）」 helper, and persistent multi-accept host server loops so retries never kill the host.

## [4.2.1] - Build 23 (2026-12)

### Dual-Phone Sync Architecture Overhaul: Trigger/Transport Separation, In-App NFC Lock, Trusted Devices & Physical Animations
- **Trigger Layer vs. Transport Layer Separation with Auto-Failover (`DualPhoneSyncScreen.kt` / `DualPhoneSyncCoordinator.kt` / `NearFieldSyncTransports.kt`)**: Rebuilt the Dual-Phone Sync Hub around 3 parallel pairing triggers (**NFC 碰一碰** default | **二维码扫码** | **口令 / 发现**) cleanly decoupled from the 3 selectable underlying transport channels (**局域网 Wi-Fi** | **Wi-Fi 直连** | **蓝牙离线**); hosts concurrently open available fallback listeners sharing one 6-digit HMAC-SHA256 session PIN, and clients automatically fail over along the deterministic channel chain (e.g. `局域网 → Wi-Fi直连 → 蓝牙`) when the preferred channel is unreachable, hardened with `SO_REUSEADDR`, `WifiManager.MulticastLock`, autonomous P2P group discovery, and zero-pairing-popup Insecure RFCOMM + BT name discovery.
- **Strictly In-App NFC Anti-Mis-Trigger & Zero-Leak Trusted Device Protection (`LumaNfcHceService.kt` / `luma_nfc_apduservice.xml` / `AndroidManifest.xml` / `LocalSecureStore.kt` / `SyncModelsAndDiffEngine.kt`)**: Removed public NDEF AID `D2760000850101` and background `ACTION_NDEF_DISCOVERED` so NFC triggers ONLY inside the Sync Hub via LumaLedger's private AID (`F04C554D4153594E43`) with silent `FLAG_READER_NO_PLATFORM_SOUNDS`—never colliding with subway gates, smart door locks, or system wallets. Added persistent `TrustedSyncDevice` storage keyed by stable `deviceId` (automatically merging LAN, Wi-Fi Direct, and Bluetooth endpoints into ONE unified device entry) plus a 2-phase `HELLO` stranger gate (`FRAME_REJECTED`) that never leaks ledger snapshots to untrusted devices and supports strict 「仅限已信任设备」 auto-blocking.
- **Physical Magnetic NFC, Laser QR & Spring 6-Digit PIN Animations (`DualPhoneSyncAnimations.kt` / `DualPhoneOpticalScannerDialog.kt`)**: Added a bespoke Compose Canvas magnetic NFC stage with gliding translucent glass phone silhouettes, staggered induction ripples, and a haptic lock-in shockwave burst on handshake; upgraded QR display with optical sheen + sculpted 6-digit PIN tiles, CameraX scanner with an animated laser scanline & pulsing corner brackets, and a spring-animated 6-box segmented PIN input.

## [4.2.0] - Build 22 (2026-12)

### Zero-Hitch Quick Entry Return & Dual-Phone Near-Field Bidirectional Sync Hub
- **Zero-Hitch 1-Frame Return Fix on Quick Entry (`LumaDialogComponents.kt` / `QuickEntrySheet.kt` / `MainActivity.kt` / `LumaViewModel.kt`)**: Migrated `QuickEntrySheet` from a standalone Android `Dialog` window into an in-window full-height `LumaBottomSheetOverlay` with full-height exit travel (`slideOutVertically` to 100% height + `0f` alpha) and deferred post-exit state cleanup (`240ms`), completely eliminating the 1-frame visual hitch/jump when closing 「记一笔」 via Back, Close, Swipe-down, or Save; also upgraded dialog-backed `LumaBottomSheet` to measure true container height via `onSizeChanged`.
- **Dual-Phone Near-Field Bidirectional Sync Hub (`DualPhoneSyncScreen.kt` / `DualPhoneSyncCoordinator.kt` / `NearFieldSyncTransports.kt` / `LumaNfcHceService.kt`)**: Added a full App-to-App dual-phone sync center supporting all 4 near-field transports — **NFC Tap-to-Pair** (Android 8–16 HCE Type 4 NDEF + private AID `<40ms` ReaderMode handshake + `luma://sync` deep link), **Wi-Fi LAN** (NSD `_lumasync._tcp.` auto-discovery + high-speed HMAC-SHA256 authenticated TCP), **Wi-Fi Direct** (`WifiP2pManager` routerless P2P), and **Bluetooth Classic RFCOMM** offline fallback — plus a pure-Kotlin ISO/IEC 18004 **QR Code generator** (`LumaQrCodeGenerator.kt`) and built-in **CameraX + ML Kit optical scanner** (`DualPhoneOpticalScannerDialog.kt`) with 6-digit PIN and clipboard paste pairing.
- **2-Tier Smart Deduplication & Visual Bidirectional Diff Preview (`SyncModelsAndDiffEngine.kt` / `FinanceRepository.kt` / `LocalSecureStore.kt`)**: Before writing anything to disk, both phones exchange GZIP-compressed snapshots and compute an exact SHA-256 + ±120s fuzzy same-payment deduplication diff showing new bills, skipped duplicates, merged/new accounts, and peer expected additions; supports choosing between 「按新增流水自动调账（推荐）」 and 「仅补流水，不改已有余额」 plus optional toggles for Custom Categories/Tags and Local Custom Rules/Self-Learning Memory before atomic Room + DataStore commit.

## [4.1.3] - Build 21 (2026-12)

### Super Island Visual Grid Pickers & End-to-End Interaction Friction Overhaul
- **Super Island Visual Category & Account Grid Pickers (`CrossAppEdgeOverlayManager.kt` / `PaymentAccessibilityCapture.kt` / `FinanceRepository.kt`)**: Completely replaced tedious one-by-one `↻` tap-cycling on the auto-accounting Super Island with smooth in-island expandable visual grid pickers (`分类 ▾` 4-column color-coded grid for all built-in + custom categories; `账户 ▾` 3-column grid with `不记账户` + all user accounts), automatic keyword search bar when options exceed a dozen, automatic 18s timer pause while picking, and inline `#标签` chips inside `✎ 编辑`; fixed persistence so manual Super Island account selections (`不记账户` or exact account name) and edited tags are never overwritten by raw-text fallback heuristics.
- **Zero Blind Cycling in Quick Entry & Batch AI Drafts (`QuickEntrySheet.kt` / `LumaViewModel.kt`)**: Replaced `2人AA ↻` cycling (previously capped at 6) with a crisp `−  N人AA  +` stepper (2–20 people) with live per-person amount preview; replaced blind 4-way Type cycling and Refund candidate cycling in batch AI draft cards with 1-tap expandable visual selectors; upgraded batch Category & Tag pickers from narrow horizontal strips to full multi-row `FlowRow` grids with category color dots; added per-draft Account Picker chips; fixed Edit-Mode category validation when switching between Expense and Income.
- **Pending Auto-Record Editing, Transaction Detail Timestamp & Direct Transfer Flow (`LedgerScreen.kt` / `SavingsAssetsScreen.kt` / `MainActivity.kt` / `LumaViewModel.kt`)**: Added an `编辑` action and account hint display directly on `PendingAutoRecordBanner` so users can tweak amount/category/account/tags before booking (automatically clearing the pending card and teaching self-learning memory on save); added formatted `yyyy年M月d日 HH:mm` date & time inside the Transaction Detail modal; fixed `账户互转` in Assets so it opens directly on the `互转` tab with valid distinct source/target accounts pre-selected, and unified Assets account icons with frosted crystal medallions.

## [4.1.2] - Build 20 (2026-12)

### 120Hz Silky Transitions, Seamless Edge-to-Edge Settings Overlays, Donut Chart Haptic Fix & App-Wide Frontend Craft
- **Zero-Lag Return & Full-Chain Exit Animations (`LumaGlassModifiers.kt` / `LumaDialogComponents.kt` / `UpdateCheckDialog.kt` / `ModelRoutePickerDialog.kt`)**: Eliminated the expensive per-frame full-screen GPU `BlurEffect` re-rasterization in `lumaDepthLayer` that caused noticeable lag when closing transaction details or modals, replacing it with locked-120Hz pure `graphicsLayer` depth recoil & push-parallax; added smooth animated exit transitions across all Level-2 full-screen pages, Level-3 dialogs, model pickers, and bottom sheets (`LocalLumaDismiss`).
- **Seamless Full-Bleed Settings Level-2 Screens (`MainActivity.kt` + 6 Settings Sub-Screens)**: Migrated all 6 full-screen Settings sub-screens (`AiEngineHubDialog`, `RuleStudioDialog`, `AutoAccountingHubDialog`, `LedgerPreferencesDialog`, `GestureStudioDialog`, `ChangelogDialog`) from standalone `Dialog` windows to in-window edge-to-edge `LumaFullScreenPageOverlay` layers—completely removing the flat straight top-edge seam exposing Level-1 on HyperOS / Android 14–16, while upgrading `LumaModalHeader` with a sculpted circular frosted Back button.
- **Interactive Donut Chart Haptic & Tap-to-Reset Fix (`LumaInteractiveCharts.kt`)**: Fixed stale-closure drag tracking in `LumaInteractiveDonutChart` and `LumaInteractive6MonthTrendChart` with `rememberUpdatedState`, per-slice transition gating, and a 45ms haptic cooldown so sliding within a single slice produces zero continuous buzz and crossing into a new slice delivers one crisp detent tick; tapping the center hole, outer whitespace, or the active slice now smoothly resets the chart to its balanced resting ring.
- **Cohesive Frosted Crystal UI Polish (`ProfileHubScreen.kt` / `StatsScreen.kt` / `SavingsAssetsScreen.kt` / `AiAdvisorScreen.kt`)**: Unified category and settings icon medallions with frosted vertical crystal gradients and specular top bevels, replaced remaining stock Material buttons (`存入一笔`, `核销回款`) with tactile Liquid Glass pills, and upgraded the AI Advisor bottom composer into a floating frosted glass capsule.

## [4.1.1] - Build 19 (2026-12)

### Unmistakable Apple iOS 26 Liquid Glass Visual Overhaul (Atmospheric Studio Canvas & True-Translucent Optics)
- **Atmospheric Studio Light Canvas (`Color.kt` / `GlassComponents.kt`)**: Replaced the flat near-beige background with a cool-pearl mist canvas (`#E9EEF5` Light / `#080B12` Dark) illuminated by four soft zero-idle-cost studio light fields (glacier azure, sunlit champagne, mineral jade, iris pearl), giving translucent Liquid Glass cards real ambient color and luminance to refract.
- **True-Translucent Glass Surfaces & `dp`-Scaled Fresnel Bevels (`LumaGlassModifiers.kt`)**: Lowered glass card opacity from near-opaque white (`0.85–0.94`) to authentic frosted translucency (`0.66–0.78` Light / `0.58–0.72` Dark), converted all sub-pixel `1.4px` optical highlights to crisp density-aware `1.15–1.35dp` 135° prismatic bevels, top Fresnel lips, and bottom caustic rims so glass edges shine unmistakably on 450–520ppi screens.
- **Smoked-Sapphire Crystal Hero Card & Resting Liquid Glass Dock (`GlassComponents.kt` / `LedgerScreen.kt`)**: Upgraded the Obsidian Hero Card with an upper-left sapphire crystal specular lens reflection and delicate watchmaking guilloché arcs; upgraded the 5-tab Floating Dock to translucent optical glass with a sculpted mini Liquid Glass crystal droplet even at rest, and refined transaction category badges into frosted crystal medallions.

## [4.1.0] - Build 18 (2026-12)

### Liquid Glass Optical Refraction, Multi-Tier Card Depth & 120Hz Spring Gesture Physics
- **Size-Aware Optical Refraction Engine (`LumaGlassModifiers`)**: Upgraded `lumaLiquidGlass` and `lumaFrostedGlass` with dynamically cached 135° Fresnel catchlights, subtle inner bevel dispersion, and bottom caustic light-exit rims that scale cleanly from compact pills to full-width dialogs with zero per-frame shader allocation; added genuine Android 12+ GPU `BlurEffect` depth recession behind active dialogs and bottom sheets.
- **3D Touch-Reactive Hero Card & Multi-Tier Elevation (`GlassComponents`)**: Added zero-idle-cost touch-reactive 3D optical tilt and specular spotlight tracking (`lumaOpticalTilt`) to the Obsidian Hero Card alongside elevated floating glass hierarchy tiers.
- **120Hz Volume-Conserving Liquid Gestures (`LumaFloatingDock`, `LumaSegmentedControl`, `LumaBottomSheet`, `LumaDynamicToast`, `MainActivity`)**: Added velocity-driven liquid squash-and-stretch physics to the 5-tab dock droplet and segmented capsule, interactive drag-to-dismiss with upward rubber-band resistance and velocity fling on Bottom Sheets and Dynamic Toasts, plus high-damping 120Hz spring snapping and subtle depth parallax on the main `HorizontalPager`.
- **ONNX Runtime Telemetry Stability Fix**: Stripped `onnxruntime-android`'s broken auto-registered `TelemetryInitializer` provider via manifest merger and disabled ORT telemetry on startup, eliminating missing-JNI and `FinalizerDaemon` `unregisterReceiver(null)` errors.

## [4.0.0] - Build 17 (2026-12)

### Cross-Generational 4.0 Performance Engine (10x–100x Hot-Path Acceleration)
- **Zero-Allocation LUT & Reusable Canvas OCR Pipeline (`PpOcrMathUtils` / `PpOcrOnnxEngine`)**: Precomputed 256-entry RGB/REC normalization lookup tables replace millions of per-pixel float divisions; eliminated per-box Bitmap/Matrix allocations via a single reusable scratch canvas + IntArray + FloatArray batch buffer (`REC_BATCH_SIZE = 10`); enabled ONNX Runtime `memoryPatternOptimization` + `CPUArenaAllocator` + non-blocking background `warmUpAsync` on launch; pruned tall-screen phone status bars before SVTR inference and added a 64-bit FNV-1a 16-entry LRU cache (<0.05ms repeat-scan hits).
- **Sub-Millisecond NLP & Rule Engine Acceleration (`LocalRuleEngine`)**: Precompiled hot-path whitespace regexes and added a 64-entry thread-safe LRU trace cache so repeated clipboard/live-preview parsing returns in microseconds with zero redundant scans.
- **Ultra-Low-Power Background Notification Pipeline (`PaymentNotificationListenerService`)**: Eliminated per-notification DataStore disk reads via an in-memory preference cache and added a zero-allocation digit/money cue pre-filter before coroutine dispatch (~90% fewer background wakeups).

### Complex-Scene Recognition & Natural-Language Intelligence Leap
- **Delivery, Ride-Hailing & Foreign Currency Receipt Parsing (`ReceiptOcrTextParser`)**: Accurately isolates `订单实付` / `车费实付` while ignoring delivery/packing/voucher/estimated-fare distractions (`配送费`, `打包费`, `准时宝`, `神券`, `预估车费`); automatically detects foreign currencies (`USD/$`, `HKD/HK$`, `EUR/€`, `GBP/£`, `JPY/JP¥`) and propagates the detected currency code into transaction drafts.
- **Compound-Clause Splitting, Inline Math & Bank SMS Balance Stripping (`LocalNlpParser`)**: Splits multi-item sentences like `午饭25和奶茶15` or `打车18+咖啡22` into separate bills while preserving single-item inline math (`打车12+15` -> `¥27`, `3杯奶茶每杯18` -> `¥54`, `原价50优惠8块` -> `¥42`, `午饭35减5块券` -> `¥30`); strips `可用余额/账户余额/可用额度` so bank SMS balances are never misread as transaction amounts; expands auto-renewal, NFC, Apple/Mi/Huawei Pay, e-CNY, credit repayment (`招行卡给花呗还款2000`), and refund/compensation cues.

### Merchant-Aware Dual-Channel Deduplication & Unified Budget Alerts
- **Smart Cross-Channel & Same-Channel Deduplication (`AutoCaptureDeduplicator`)**: Cross-channel (Notification + Accessibility) still deduplicates cleanly on `(type, cents)`, while same-channel now preserves rapid back-to-back purchases at distinct merchants (e.g., `蜜雪冰城 ¥15` followed 10 seconds later by `7-Eleven ¥15`) without dropping real bills.
- **Unified Monthly Budget Alerts (`AutoCaptureBudgetHelper`)**: Shared budget progress calculation across both Notification and Accessibility auto-booking paths so HyperOS Super Island budget warnings stay 100% consistent.

### Heavy-User Zero-Friction 4.0 Experience & Visual Craft
- **Home Live Auto-Accounting Guardian Pill**: One-glance dual-channel guardian status (`双通道守护` / `单通道` / `开启无感`) right in the Ledger header with live `ON_RESUME` & service-binding sync; 1-tap access to Auto-Accounting Hub if the OS pauses Accessibility.
- **1-Tap Repeat Transaction (`再记一笔`)**: Instantly duplicate any historical bill with today's timestamp right from the Transaction Detail modal.
- **Live Calculator Preview & Time-of-Day Smart Category Strip**: Real-time `= ¥xx.xx` preview while typing arithmetic expressions in Manual Entry, plus a subtle time-of-day quick category row for new expenses.

## [3.3.0] - Build 16 (2026-12)

### Side Edge Strip Direct-Capture Upgrade & Tunable Hotzone Geometry
- **Zero Accidental Gesture Pad**: Completely detached the legacy Stroke Pad (`光羽手势画板`) from the side edge strip; downward flick, inward flick, and `0.24s` hold on the side strip now all reliably trigger direct in-place bookkeeping with `900ms` anti-bounce protection.
- **Adjustable Hotzone Range (`位置 / 长度 / 感应宽度`)**: Added live sliders for vertical position (`12%–70%`), strip length (`96–280dp`), and touch width (`18–48dp`) with instant real-size Champagne Gold edge preview overlays showing exact dimensions.

### Major Page Recognition Accuracy Fixes (Pinduoduo / E-Commerce Orders)
- **Split-Decimal Stitching (`¥7` + `.6` -> `¥7.60`)**: Fixed spatial row clustering and split-span merging so styled decimal prices like `实付: ¥` + `7` + `.6` + `(免运费)` never truncate to `¥7.00`.
- **Masked Phone Number Exclusion**: Fixed `FundingAccountResolver` so recipient phone numbers like `199****1241` are stripped prior to card-tail detection and never misclassified as bank card `尾号1241`.
- **Logistics & Order-Chrome Filtering**: Expanded noise filters across both 2D OCR and Accessibility node parsers to exclude logistics trajectories (`物流轨迹`, `您的快件离开…`, `转运中心`), recipient addresses, `7天价保`, `品牌认证`, and action buttons, accurately extracting the store/product name.

### Interactive Super Island Capsule: On-the-Fly Model/Mode Switching & Inline Edit
- **Quick Re-Scan Mode/Model Switcher**: Added compact `离线OCR` / `✦ 云端视觉` / `⇄ 换模型` pills right inside the expanded confirmation island to re-recognize the cached screen with another engine or the next multimodal cloud model without dismissing the capsule.
- **In-Capsule Inline Editing (`✎ 编辑`)**: Tap `✎ 编辑` directly on the expanded island to edit Expense/Income/Refund direction, merchant/note, and amount in place (dynamically toggling window focus & IME) before booking and teaching 0ms self-learning memory.

### Multi-Model Pool: Multimodal Auto-Skip, Per-Model Quotas & Group Drag Reordering
- **Multimodal vs. Pure-Text Badges & Vision Auto-Skip**: Each model in the pool displays a tappable `✦ 视觉多模态` or `Aa 纯文本` capability badge (supporting manual calibration), and visual recognition tasks strictly skip pure-text models automatically.
- **Per-Model Rotation Quota (`用 N 次切换`)**: Configure how many consecutive calls each model handles (`1–20` uses) before rotating to the next model in Round-Robin mode.
- **Long-Press & Multi-Select Group Drag-to-Reorder**: Replaced static up/down arrows with spring-animated long-press dragging and a `多选拖动` mode allowing multi-selected models to be dragged together as a stacked deck or sent to top/bottom with tactile haptic feedback.

## [3.2.0] - Build 15 (2026-12)

### Lingering Top-Corner Hotzone Eliminated & Clean 1–2–3 Trigger Numbering
- **Permanent Corner Hotzone Removal**: Force-disabled legacy saved `cornerHotzoneMode` (`TOP_RIGHT`/`TOP_LEFT`) in both `LocalSecureStore` and `CrossAppEdgeOverlayManager`, immediately detaching any stale top-right overlay so buttons like Pinduoduo's top-right Share icon are never blocked or accidentally long-pressed.
- **Clean 3-Trigger Numbering**: Renumbered「下拉控制中心磁贴」from `方式 4` to `方式 3` so all three cross-app capture methods (`方式 1 / 方式 2 / 方式 3`) align cleanly.

### Native Long-Press Continuous Volume Ramping Preserved
- **Full Hold-to-Ramp Volume Recovery**: Rebuilt `PaymentAccessibilityService.onKeyEvent` so **`同时按上下键（推荐）`** and **`双击音量减`** detect single-key holds (`> 195–240ms` or `repeatCount > 0`) and seamlessly trigger smooth `85ms` continuous `AudioManager` volume ramping until key release — completely preserving native long-press fast volume adjustment while still blocking the volume bar when the bookkeeping shortcut fires.

### Battery Optimization, High-Contrast Segmented Control & Self-Learning Polish
- **Major Battery Drain Reduction**: Removed the continuous 120Hz `rememberInfiniteTransition` GPU shimmer on `LumaAuroraHeroCard` (replaced with zero-idle `drawWithCache` metallic sheen), raised Accessibility `notificationTimeout` from `250ms` to `450ms`, added a screen-off `PowerManager.isInteractive` guard, and throttled passive scroll `TYPE_WINDOW_CONTENT_CHANGED` tree walks to `>= 1.4s` cooldown while keeping instant detection on page transitions.
- **High-Contrast `LumaSegmentedControl`**: Upgraded the recessed track and sculpted obsidian/ivory active thumb so toggles like「故障自动顺延 / 多模型轮番调用」pop unmistakably in both Light and Dark mode.
- **In-Island 0ms Self-Learning Memory**: Tweaking a category or account on the quick-confirm capsule now immediately saves a `LearnedCorrectionRule` for that merchant so future captures become smarter automatically, paired with a clear 3-stage capture guide (Accessibility tree first -> silent memory screenshot OCR fallback -> optional cloud refinement).

## [3.1.0] - Build 14 (2026-12)

### Real Xiaomi HyperOS 3/4 Super Island & Android 16 System Live Updates
- **Native System Super Island Restored (Zero Competing Overlays)**: Removed the duplicate floating fake overlay on auto-booked notifications and restored the genuine Xiaomi HyperOS 3/4 Super Island (`miui.focus.param` with `param_v2` + `param_island`, `miui.focus.pics`, `miui.focus.actions`, `progressInfo`, `timeout`) paired with Android 16 Live Updates (`android.requestPromotedOngoing`, `android.shortCriticalText`).
- **4 Live Super Island Scenarios & Instant Preview**: Supports auto-booked confirmation with 1-tap Undo, real-time scanning/parsing progress capsule, cross-app e-commerce calibration, refund offset, and monthly budget progress warning (e.g., 86% amber progress island), all testable directly from「小米超级岛、保活与跨应用补记」.

### Cloud Multi-Model Failover & Round-Robin Pool
- **Multi-Model Scheduling Pool (`CloudModelPoolConfig` & `CloudModelPoolScheduler`)**: Configure an ordered pool of cloud models across providers (e.g., SenseNova, DeepSeek, Zhipu GLM, Gemini) with two scheduling modes: **故障顺延 (Failover)** — automatically falls through to the next healthy model on 429/timeout/network failure; **轮番调用 (Round-Robin)** — rotates the primary model across consecutive requests to balance rate limits while still failing over on errors.
- **Vision-Aware Ordering**: Receipt/screenshot parsing automatically prioritizes vision-capable models in the pool before falling back to OCR + text models.

### Searchable Provider-Grouped Quick Model Picker & Advisor Display Fix
- **One-Tap Searchable Grouped Picker (`ModelRoutePickerDialog`)**: Replaced cramped horizontal chip scrolling in Quick Entry (一句话 / 一段话整理), AI Advisor, and AI Engine Hub with a compact active-engine trigger bar opening a full-screen searchable, provider-grouped model picker with `识图` vision badges and one-tap Cloud Pool selection.
- **Private Financial Advisor Active Model Display Fix**: Fixed `FinanceDashboardState.activeProfileFor` and `AiAdvisorScreen` so switching to any cloud model (e.g. `商汤日日新 · sensenova-6.8-flash-lite`) or Multi-Model Pool accurately renders the real active engine in both the top eyebrow and hero pill instead of falling back to "内置 Gemini".

### UI Hierarchy Polish, Advanced Gesture Cleanup & Spring Motion
- **Home Screen Ledger Switcher Fix**: Removed the competing `Spacer(Modifier.weight(1f))` beside the ledger pill so ledger names like `日常账本 ▾` always display in full without collapsing to `• ... ▾`.
- **Advanced Gestures Removed**: Completely removed the unused "进阶手势" (2-finger swipe, 6-letter stroke pad, top-corner hotzone, and top-right stroke pad button) for a cleaner, calmer interface.
- **Elevated Level 1–4 Motion & Tactile Craft**: Added smooth iOS spring entrance & `animateContentSize` physics across all Level-2/3/4 dialogs and bottom sheets (`LumaGlassDialog`, `LumaBottomSheet`), directional spring `AnimatedContent` tab transitions inside `QuickEntrySheet`, and tactile press scales across option pickers.

## [3.0.0] - Build 13 (2026-12)

### Built-in PP-OCRv5 Mobile Offline Engine, Optional PP-OCRv4 & Tuning Workbench
- **Bundled PP-OCRv5 Mobile (`PaddleOcrEngine.kt`)**: Integrated RapidOCR / PaddleOCR v5 Mobile ONNX models directly into the APK assets with full 2D bounding-box spatial parsing, alongside optional on-demand PP-OCRv4 download & engine switching.
- **Offline OCR Tuning Panel & Benchmark**: Added live tuning controls (detection threshold, unclip ratio, max side length, enhancement pipeline) and real-time benchmark comparison right inside AI Engine Hub.
- **SenseNova 429 Hardening & Keep-Alive Guardian**: Added SenseNova rate-limit resilience, `LumaKeepAliveService` foreground accessibility anti-kill guardian, quick local-text engine organize button, and account/tag recognition during natural-language parsing.
- **CI/CD Stability**: Fixed GitHub Actions release build packaging and Node 24 runner compatibility.

## [2.9.0] - Build 12 (2026-12)
- Fixed hardware volume key event filtering (`canRequestFilterKeyEvents`) with zero system volume bar interference, upgraded side hotzone sensitivity, enhanced multi-platform LLM parameter tuning for SenseNova / DeepSeek / Zhipu BigModel, and added ON_RESUME live permission refresh.

## [2.6.0 - 2.8.1] - Builds 8–11 (2026-12)
- Introduced 0ms Aho-Corasick local rule engine & visual Rule Studio, 2D spatial offline OCR, cross-app e-commerce checkout calibration & bank card tail binding, refund original-order linking, Apilot runtime intent discovery, and edge-to-edge inset fixes across all screens.

## [2.2.0] - Build 4 (2026-12)

### Apple iOS 26 Liquid Glass Navigation & Interactive Polish
- **Fluid Liquid Glass 5-Tab Dock & `HorizontalPager` 1:1 Sync**: Upgraded `LumaFloatingDock` with `Modifier.lumaLiquidGlass` (135° specular crescent rim, dynamic highlight refraction bias, and velocity-responsive capsule stretching). Users can both swipe between the 5 screens and scrub directly across the bottom glass bar with haptic boundary ticks.
- **Liquid Glass Interactive Controls**: Upgraded `LumaSegmentedControl` with direct drag-to-slide refraction physics, floating chart tooltips, quick template pills, and unified frosted headers across all 5 screens.

### Native Compose Recharts-Equivalent Habit Visualization Suite
- **Interactive Polar Donut Chart (`LumaInteractiveDonutChart`)**: Direct tap and continuous drag scrubbing on slices, spring radial outer expansion (`dampingRatio = 0.65f`), unfocused slice dimming, and quadrant-aware Liquid Glass tooltips showing share %, MoM variance, and click-to-drill-down entry.
- **Click-to-Drill-Down Category & `#Tag` Inspector**: Tap any slice tooltip, ranking row, anomaly alert, or `#tag` pill to inspect, edit, refund-offset, settle, or delete matching transactions inline.
- **Habit & Cashflow Analytics (`HabitAnalyticsEngine`)**: Interactive 6-cycle grouped Income vs. Net Expense bars + smooth Net Savings curve with crosshair scrubbing, Billing-Cycle Spending Calendar Heatmap (5 quantile intensity levels), Workday vs. Weekend Daily Habit Card, Spending Spike Anomaly Alerts (`>= +35%` vs. trailing 3-cycle average), and MoM / YoY badges.

### Heavy-User Efficiency & Non-Destructive Room Schema v2
- **Payday Billing Cycle (`1..28`)**: Configure custom salary start day globally across hero summary, daily allowance, budgets, stats, heatmap, and AI context.
- **Daily Safe-to-Spend Allowance & Cross-Cycle Rollover**: Live calculation of `今日剩余可花` and optional budget surplus/deficit carry-over across billing cycles.
- **Multi-Tag System (`#Tags`) & Refund Offset**: Tag any transaction across categories; record partial or full `"REFUND"` offsets linked via `refundTargetTxId` that credit accounts and reduce `netExpenseCny` without inflating income or gross spending.
- **2-Second Quick Templates, Undo Toast, Multi-Filter & Long-Press Batch Mode**: One-tap starter/custom templates with Dynamic Island 4s `"撤回"` Undo toast; multi-dimensional filtering (account, currency, tags, min/max CNY, 4 sort orders); long-press multi-select batch edit category, atomic move account, add tags, and refund-aware delete.
- **Non-Destructive Room `Migration(1, 2)` & Firestore Cloud Sync Parity**: Upgraded `AppDatabase`, `CloudAuthAndSync`, `firestore.rules`, and `firestore.test.js` with owner-scoped `/quickTemplates` and v2.2 transaction/budget fields.

### Open-Source GitHub Showcase & Automated Release Pipeline
- Added bilingual repository documentation (`README.md`, `README_EN.md`), MIT `LICENSE`, `CONTRIBUTING.md`, issue/PR templates, GitHub Actions CI (`android-ci.yml`), and automated tag-triggered APK release workflow (`release-apk.yml`).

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
