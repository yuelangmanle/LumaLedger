# Contributing to LumaLedger (光羽记账)

感谢你对 **光羽记账 (LumaLedger)** 的关注！欢迎提交 Issue、设计改进与 Pull Request。

## 🛠 开发环境准备

1. **JDK 17+** 与 **Android Studio Narwhal / Ladybug+**
2. Android SDK `compileSdk = 36`、`minSdk = 24`、`targetSdk = 36`
3. 克隆仓库后直接编译，无需额外 API Key（离线构建默认读取 `.env.example` 并在缺失 `google-services.json` 时优雅降级）。

## 🧪 提交前必跑验证

请确保所有核心逻辑与安全规则测试通过：

```bash
# 1. 核心账务、周期、结转、分析与手势单元测试
./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"

# 2. Kotlin 编译检查
./gradlew :app:compileDebugKotlin

# 3. 若修改了 firestore.rules，请运行本地模拟器规则测试
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

## 📐 编码与架构约定

- **整数分精度**：所有涉及余额变动与统计累加必须使用 `MoneyMath.roundCents(...)`，禁止直接用未经舍入的 `Double` 做账户余额叠加。
- **Room 数据库安全**：禁止使用 `fallbackToDestructiveMigration()`；涉及 Schema 变更请递增版本号并编写显式 `Migration(from, to)`。
- **多步写原子性**：凡涉及同时修改账单与账户余额的操作，必须包裹在 `db.withTransaction { ... }` 中。
- **UI 风格与资源**：所有 Compose 组件请复用 `LumaLiquidGlass`、`LumaGlassModifiers` 与 `MaterialTheme.colorScheme` 主题色板，并为交互组件提供 `Modifier.testTag(...)` 与无障碍 `contentDescription`。

## 🚀 发版流程（Maintainers）

仓库配置了 `.github/workflows/release-apk.yml` 自动发版流水线：

1. 更新 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`。
2. 同步更新 `CHANGELOG.md` 与 `app/src/main/java/com/example/ui/screens/ChangelogDialog.kt`。
3. 推送语义化版本标签即可自动触发构建并发布 GitHub Release 安装包：

```bash
git tag -a v2.2.0 -m "Release v2.2.0"
git push origin v2.2.0
```

> 若在 GitHub 仓库 Secrets 中配置了 `KEYSTORE_BASE64`、`STORE_PASSWORD`、`KEY_PASSWORD`（以及可选的 `GOOGLE_SERVICES_JSON_BASE64`），流水线会自动构建正式签名 Release APK；未配置时也会构建可直接安装测试的 Debug 签名 APK 并附带 `SHA256SUMS.txt`。
