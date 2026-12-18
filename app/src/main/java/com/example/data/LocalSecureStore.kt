package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudPoolStrategy
import com.example.ai.CustomLocalRule
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalOcrEngineMode
import com.example.ai.LocalOcrTuningConfig
import com.example.ai.LocalRuleEngine
import com.example.ai.ScenarioRouting
import com.example.ai.UserLearningEngine
import com.example.auto.CornerHotzoneMode
import com.example.auto.CustomGestureConfig
import com.example.auto.EdgeSide
import com.example.auto.GestureAction
import com.example.auto.GestureCaptureResultMode
import com.example.auto.GestureTrigger
import com.example.auto.VolumeKeyTriggerMode
import androidx.datastore.preferences.core.floatPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.lumaDataStore: DataStore<Preferences> by preferencesDataStore(name = "luma_secure_prefs")

@Immutable
data class UserPreferencesState(
    val darkMode: Boolean = false,
    val privacyMask: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val gestureConfig: CustomGestureConfig = CustomGestureConfig(),
    val autoListenWeChat: Boolean = true,
    val autoListenAlipay: Boolean = true,
    val autoListenBank: Boolean = true,
    val autoListenAllApps: Boolean = true,
    val autoBookImmediately: Boolean = false,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val lastRecordDate: String = "",
    val recentCheckInDates: Set<String> = emptySet(),
    val unlockedBadges: Set<String> = emptySet(),
    val localModelPath: String = "",
    val localModelName: String = "",
    val localModelUseGpu: Boolean = false,
    val localModelSupportsVision: Boolean = false,
    val modelStorageTreeUri: String = "",
    val mediaVaultTreeUri: String = "",
    val apiProfiles: List<ApiProfile> = defaultApiProfiles(),
    val routing: ScenarioRouting = ScenarioRouting(),
    val updateRepoSlug: String = LocalSecureStore.DEFAULT_UPDATE_REPO_SLUG,
    val paydayStartDay: Int = 1,
    val budgetRolloverEnabled: Boolean = false,
    val ruleFirstEnabled: Boolean = true,
    val customCategories: List<CustomCategorySpec> = emptyList(),
    val customTags: List<String> = emptyList(),
    val learnedRules: List<LearnedCorrectionRule> = emptyList(),
    val customRules: List<CustomLocalRule> = LocalRuleEngine.defaultStarterCustomRules(),
    val lastUsedAccountId: Long = 0L,
    val apilotCustomPackageName: String = "",
    val receiptCloudVisionFallbackEnabled: Boolean = true,
    val accountBankAliases: Map<Long, List<String>> = emptyMap(),
    val localOcrTuning: LocalOcrTuningConfig = LocalOcrTuningConfig(),
    val cloudModelPool: CloudModelPoolConfig = CloudModelPoolConfig(),
    val savingsFundingConfig: com.example.domain.SavingsFundingConfig = com.example.domain.SavingsFundingConfig(),
    val creditCardCycles: Map<Long, com.example.domain.CreditCardCycleConfig> = emptyMap()
)

fun defaultApiProfiles(): List<ApiProfile> = listOf(
    ApiProfile(
        id = ApiProfile.BUILTIN_GEMINI_ID,
        name = "内置 Gemini（Firebase AI Logic · 免登录）",
        engineType = AiEngineType.BUILTIN_GEMINI,
        baseUrl = "firebase://ai-logic",
        modelName = "gemini-4-hydrogen / gemini-3.5-flash-lite",
        encryptedApiKey = "",
        enableThinking = true,
        supportsVision = true,
        lastLatencyMs = null,
        isBuiltIn = true
    ),
    ApiProfile(
        id = ApiProfile.LOCAL_LLM_ID,
        name = "端侧本地大模型（LiteRT-LM 离线商店）",
        engineType = AiEngineType.LOCAL_LITERT_LM,
        baseUrl = "local://litert-lm",
        modelName = "当前激活端侧模型",
        encryptedApiKey = "",
        enableThinking = false,
        supportsVision = true,
        lastLatencyMs = null,
        isBuiltIn = true
    )
)

class LocalSecureStore(private val context: Context) {

    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val PRIVACY_MASK = booleanPreferencesKey("privacy_mask")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val SCREEN_GESTURES_ENABLED = booleanPreferencesKey("screen_gestures_enabled")
        val ACTION_TWO_FINGER_DOWN = stringPreferencesKey("action_two_finger_down")
        val ACTION_TWO_FINGER_UP = stringPreferencesKey("action_two_finger_up")
        val ACTION_STROKE_Z = stringPreferencesKey("action_stroke_z")
        val ACTION_STROKE_V = stringPreferencesKey("action_stroke_v")
        val ACTION_STROKE_O = stringPreferencesKey("action_stroke_o")
        val ACTION_STROKE_C = stringPreferencesKey("action_stroke_c")
        val ACTION_STROKE_M = stringPreferencesKey("action_stroke_m")
        val ACTION_STROKE_S = stringPreferencesKey("action_stroke_s")
        val SMART_BLOCK_GAMES_VIDEO = booleanPreferencesKey("smart_block_games_video")
        val BLOCKED_APP_PACKAGES_CSV = stringPreferencesKey("blocked_app_packages_csv")
        val LISTEN_WECHAT = booleanPreferencesKey("listen_wechat")
        val LISTEN_ALIPAY = booleanPreferencesKey("listen_alipay")
        val LISTEN_BANK = booleanPreferencesKey("listen_bank")
        val LISTEN_ALL_APPS = booleanPreferencesKey("listen_all_apps")
        val AUTO_BOOK_IMMEDIATELY = booleanPreferencesKey("auto_book_immediately")
        val CURRENT_STREAK = intPreferencesKey("current_streak")
        val BEST_STREAK = intPreferencesKey("best_streak")
        val LAST_RECORD_DATE = stringPreferencesKey("last_record_date")
        val RECENT_DATES_CSV = stringPreferencesKey("recent_dates_csv")
        val BADGES_CSV = stringPreferencesKey("badges_csv")
        val LOCAL_MODEL_PATH = stringPreferencesKey("local_model_path")
        val LOCAL_MODEL_NAME = stringPreferencesKey("local_model_name")
        val LOCAL_MODEL_GPU = booleanPreferencesKey("local_model_gpu")
        val LOCAL_MODEL_VISION = booleanPreferencesKey("local_model_vision")
        val MODEL_STORAGE_TREE_URI = stringPreferencesKey("model_storage_tree_uri")
        val MEDIA_VAULT_TREE_URI = stringPreferencesKey("media_vault_tree_uri")
        val API_PROFILES_JSON = stringPreferencesKey("api_profiles_json")
        val ROUTING_ADVISOR = stringPreferencesKey("routing_advisor")
        val ROUTING_BATCH = stringPreferencesKey("routing_batch")
        val ROUTING_RECEIPT = stringPreferencesKey("routing_receipt")
        val ROUTING_NOTIFY = stringPreferencesKey("routing_notify")
        val UPDATE_REPO_SLUG = stringPreferencesKey("update_repo_slug")
        val PAYDAY_START_DAY = intPreferencesKey("payday_start_day")
        val BUDGET_ROLLOVER_ENABLED = booleanPreferencesKey("budget_rollover_enabled")
        val RULE_FIRST_ENABLED = booleanPreferencesKey("rule_first_enabled")
        val CUSTOM_CATEGORIES_JSON = stringPreferencesKey("custom_categories_json")
        val CUSTOM_TAGS_CSV = stringPreferencesKey("custom_tags_csv")
        val LEARNED_RULES_JSON = stringPreferencesKey("learned_rules_json")
        val CUSTOM_RULES_JSON = stringPreferencesKey("custom_rules_json")
        val LAST_USED_ACCOUNT_ID = stringPreferencesKey("last_used_account_id")
        val APILOT_CUSTOM_PACKAGE = stringPreferencesKey("apilot_custom_package")
        val RECEIPT_CLOUD_VISION_FALLBACK = booleanPreferencesKey("receipt_cloud_vision_fallback")
        val EDGE_STRIP_ENABLED = booleanPreferencesKey("edge_strip_enabled")
        val EDGE_SIDE = stringPreferencesKey("edge_side")
        val EDGE_VERTICAL_FRACTION = floatPreferencesKey("edge_vertical_fraction")
        val EDGE_HEIGHT_DP = intPreferencesKey("edge_height_dp")
        val EDGE_WIDTH_DP = intPreferencesKey("edge_width_dp")
        val EDGE_LONG_PRESS_CAPTURE = booleanPreferencesKey("edge_long_press_capture")
        val EDGE_SWIPE_DOWN_CAPTURE = booleanPreferencesKey("edge_swipe_down_capture")
        val VOLUME_KEY_TRIGGER_MODE = stringPreferencesKey("volume_key_trigger_mode")
        val CORNER_HOTZONE_MODE = stringPreferencesKey("corner_hotzone_mode")
        val QS_TILE_DIRECT_CAPTURE = booleanPreferencesKey("qs_tile_direct_capture")
        val CAPTURE_RESULT_MODE = stringPreferencesKey("capture_result_mode")
        val ACCOUNT_BANK_ALIASES_JSON = stringPreferencesKey("account_bank_aliases_json")
        val LOCAL_OCR_TUNING_JSON = stringPreferencesKey("local_ocr_tuning_json")
        val CLOUD_MODEL_POOL_JSON = stringPreferencesKey("cloud_model_pool_json")
        val LOCAL_SYNC_DEVICE_ID = stringPreferencesKey("local_sync_device_id")
        val TRUSTED_SYNC_DEVICES_JSON = stringPreferencesKey("trusted_sync_devices_json")
        val STRICT_TRUSTED_ONLY_MODE = booleanPreferencesKey("strict_trusted_only_mode")
        val API_SYNC_CONFIG_JSON = stringPreferencesKey("api_sync_config_json")
        val SAVINGS_FUNDING_CONFIG_JSON = stringPreferencesKey("savings_funding_config_json")
        val CREDIT_CARD_CYCLES_JSON = stringPreferencesKey("credit_card_cycles_json")
    }

    val preferencesFlow: Flow<UserPreferencesState> = context.lumaDataStore.data
        .catch { err ->
            Log.e(TAG, "DataStore read error; falling back to defaults", err)
            emit(emptyPreferences())
        }
        .map { prefs ->
            val customProfiles = parseCustomProfiles(prefs[Keys.API_PROFILES_JSON])
            val allProfiles = defaultApiProfiles() + customProfiles
            val defaultGesture = CustomGestureConfig()
            val customCats = CustomCategorySpec.deserializeList(prefs[Keys.CUSTOM_CATEGORIES_JSON])
            val customTags = (prefs[Keys.CUSTOM_TAGS_CSV] ?: "")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val learnedRules = UserLearningEngine.deserializeRules(prefs[Keys.LEARNED_RULES_JSON])
            val rawCustomRulesJson = prefs[Keys.CUSTOM_RULES_JSON]
            val customRules = if (rawCustomRulesJson == null) {
                LocalRuleEngine.defaultStarterCustomRules()
            } else {
                LocalRuleEngine.deserializeCustomRules(rawCustomRulesJson)
            }
            val lastUsedAccountId = prefs[Keys.LAST_USED_ACCOUNT_ID]?.toLongOrNull() ?: 0L
            UserPreferencesState(
                darkMode = prefs[Keys.DARK_MODE] ?: false,
                privacyMask = prefs[Keys.PRIVACY_MASK] ?: false,
                biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
                gestureConfig = CustomGestureConfig(
                    screenGesturesEnabled = prefs[Keys.SCREEN_GESTURES_ENABLED] ?: defaultGesture.screenGesturesEnabled,
                    twoFingerDownAction = prefs[Keys.ACTION_TWO_FINGER_DOWN]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.twoFingerDownAction,
                    twoFingerUpAction = prefs[Keys.ACTION_TWO_FINGER_UP]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.twoFingerUpAction,
                    strokeZAction = prefs[Keys.ACTION_STROKE_Z]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeZAction,
                    strokeVAction = prefs[Keys.ACTION_STROKE_V]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeVAction,
                    strokeOAction = prefs[Keys.ACTION_STROKE_O]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeOAction,
                    strokeCAction = prefs[Keys.ACTION_STROKE_C]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeCAction,
                    strokeMAction = prefs[Keys.ACTION_STROKE_M]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeMAction,
                    strokeSAction = prefs[Keys.ACTION_STROKE_S]?.let { GestureAction.fromKey(it) }
                        ?: defaultGesture.strokeSAction,
                    smartBlockGamesAndVideo = prefs[Keys.SMART_BLOCK_GAMES_VIDEO] ?: defaultGesture.smartBlockGamesAndVideo,
                    blockedAppPackages = (prefs[Keys.BLOCKED_APP_PACKAGES_CSV] ?: "")
                        .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet(),
                    edgeStripEnabled = prefs[Keys.EDGE_STRIP_ENABLED] ?: defaultGesture.edgeStripEnabled,
                    edgeSide = EdgeSide.fromKey(prefs[Keys.EDGE_SIDE]),
                    edgeVerticalFraction = (prefs[Keys.EDGE_VERTICAL_FRACTION] ?: defaultGesture.edgeVerticalFraction).coerceIn(0.10f, 0.72f),
                    edgeHeightDp = (prefs[Keys.EDGE_HEIGHT_DP] ?: defaultGesture.edgeHeightDp).coerceIn(88, 280),
                    edgeWidthDp = (prefs[Keys.EDGE_WIDTH_DP] ?: defaultGesture.edgeWidthDp).coerceIn(18, 48),
                    edgeLongPressCapture = prefs[Keys.EDGE_LONG_PRESS_CAPTURE] ?: defaultGesture.edgeLongPressCapture,
                    edgeSwipeDownCapture = prefs[Keys.EDGE_SWIPE_DOWN_CAPTURE] ?: defaultGesture.edgeSwipeDownCapture,
                    volumeKeyTriggerMode = VolumeKeyTriggerMode.fromKey(prefs[Keys.VOLUME_KEY_TRIGGER_MODE]),
                    cornerHotzoneMode = CornerHotzoneMode.OFF,
                    qsTileDirectCapture = prefs[Keys.QS_TILE_DIRECT_CAPTURE] ?: defaultGesture.qsTileDirectCapture,
                    captureResultMode = GestureCaptureResultMode.fromKey(prefs[Keys.CAPTURE_RESULT_MODE])
                ),
                autoListenWeChat = prefs[Keys.LISTEN_WECHAT] ?: true,
                autoListenAlipay = prefs[Keys.LISTEN_ALIPAY] ?: true,
                autoListenBank = prefs[Keys.LISTEN_BANK] ?: true,
                autoListenAllApps = prefs[Keys.LISTEN_ALL_APPS] ?: true,
                autoBookImmediately = prefs[Keys.AUTO_BOOK_IMMEDIATELY] ?: false,
                currentStreak = prefs[Keys.CURRENT_STREAK] ?: 0,
                bestStreak = prefs[Keys.BEST_STREAK] ?: 0,
                lastRecordDate = prefs[Keys.LAST_RECORD_DATE] ?: "",
                recentCheckInDates = (prefs[Keys.RECENT_DATES_CSV] ?: "")
                    .split(",").filter { it.isNotBlank() }.toSet(),
                unlockedBadges = (prefs[Keys.BADGES_CSV] ?: "")
                    .split(",").filter { it.isNotBlank() }.toSet(),
                localModelPath = prefs[Keys.LOCAL_MODEL_PATH] ?: "",
                localModelName = prefs[Keys.LOCAL_MODEL_NAME] ?: "",
                localModelUseGpu = prefs[Keys.LOCAL_MODEL_GPU] ?: false,
                localModelSupportsVision = prefs[Keys.LOCAL_MODEL_VISION] ?: false,
                modelStorageTreeUri = prefs[Keys.MODEL_STORAGE_TREE_URI] ?: "",
                mediaVaultTreeUri = prefs[Keys.MEDIA_VAULT_TREE_URI] ?: "",
                apiProfiles = allProfiles,
                routing = ScenarioRouting(
                    advisorProfileId = prefs[Keys.ROUTING_ADVISOR] ?: ApiProfile.BUILTIN_GEMINI_ID,
                    batchParseProfileId = prefs[Keys.ROUTING_BATCH] ?: ApiProfile.LOCAL_LLM_ID,
                    receiptOcrProfileId = prefs[Keys.ROUTING_RECEIPT] ?: ApiProfile.MLKIT_OFFLINE_OCR_ID,
                    autoNotifyProfileId = prefs[Keys.ROUTING_NOTIFY] ?: ApiProfile.LOCAL_LLM_ID
                ),
                updateRepoSlug = prefs[Keys.UPDATE_REPO_SLUG]
                    ?.takeIf { it.isNotBlank() && !it.equals(LEGACY_UPDATE_REPO_SLUG, ignoreCase = true) }
                    ?: DEFAULT_UPDATE_REPO_SLUG,
                paydayStartDay = (prefs[Keys.PAYDAY_START_DAY] ?: 1).coerceIn(1, 28),
                budgetRolloverEnabled = prefs[Keys.BUDGET_ROLLOVER_ENABLED] ?: false,
                ruleFirstEnabled = prefs[Keys.RULE_FIRST_ENABLED] ?: true,
                customCategories = customCats,
                customTags = customTags,
                learnedRules = learnedRules,
                customRules = customRules,
                lastUsedAccountId = lastUsedAccountId,
                apilotCustomPackageName = prefs[Keys.APILOT_CUSTOM_PACKAGE] ?: "",
                receiptCloudVisionFallbackEnabled = prefs[Keys.RECEIPT_CLOUD_VISION_FALLBACK] ?: true,
                accountBankAliases = parseAccountBankAliases(prefs[Keys.ACCOUNT_BANK_ALIASES_JSON]),
                localOcrTuning = parseLocalOcrTuning(prefs[Keys.LOCAL_OCR_TUNING_JSON]),
                cloudModelPool = parseCloudModelPool(prefs[Keys.CLOUD_MODEL_POOL_JSON]),
                savingsFundingConfig = parseSavingsFundingConfig(prefs[Keys.SAVINGS_FUNDING_CONFIG_JSON]),
                creditCardCycles = com.example.domain.CreditCardCycleConfig.deserializeMap(prefs[Keys.CREDIT_CARD_CYCLES_JSON])
            )
        }

    suspend fun getPreferencesOnce(): UserPreferencesState = preferencesFlow.first()

    suspend fun setRuleFirstEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.RULE_FIRST_ENABLED] = enabled }
    }

    suspend fun setReceiptCloudVisionFallbackEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.RECEIPT_CLOUD_VISION_FALLBACK] = enabled }
    }

    suspend fun saveLocalOcrTuning(config: LocalOcrTuningConfig) {
        val norm = config.normalized()
        val json = JSONObject().apply {
            put("engineMode", norm.engineMode.id)
            put("detLimitSideLen", norm.detLimitSideLen)
            put("detDbThresh", norm.detDbThresh.toDouble())
            put("detBoxThresh", norm.detBoxThresh.toDouble())
            put("detUnclipRatio", norm.detUnclipRatio.toDouble())
            put("recScoreThresh", norm.recScoreThresh.toDouble())
            put("boxPaddingPx", norm.boxPaddingPx)
            put("enableDualPassPriceBoost", norm.enableDualPassPriceBoost)
            put("cpuThreads", norm.cpuThreads)
        }.toString()
        context.lumaDataStore.edit { it[Keys.LOCAL_OCR_TUNING_JSON] = json }
    }

    suspend fun saveCloudModelPool(config: CloudModelPoolConfig) {
        val cleanRoutes = config.routeIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(16)
        val cleanUses = JSONObject().apply {
            config.usesPerRoute.forEach { (k, v) ->
                if (k in cleanRoutes && v > 1) put(k, v.coerceIn(1, 20))
            }
        }
        val cleanVision = JSONObject().apply {
            config.visionOverrides.forEach { (k, v) ->
                if (k in cleanRoutes) put(k, v)
            }
        }
        val json = JSONObject().apply {
            put("enabled", config.enabled)
            put("strategy", config.strategy.name)
            put("routeIds", JSONArray(cleanRoutes))
            put("usesPerRoute", cleanUses)
            put("visionOverrides", cleanVision)
        }.toString()
        context.lumaDataStore.edit { it[Keys.CLOUD_MODEL_POOL_JSON] = json }
    }

    suspend fun saveCreditCardCycle(config: com.example.domain.CreditCardCycleConfig) {
        context.lumaDataStore.edit { prefs ->
            val current = com.example.domain.CreditCardCycleConfig
                .deserializeMap(prefs[Keys.CREDIT_CARD_CYCLES_JSON])
                .toMutableMap()
            current[config.accountId] = config
            prefs[Keys.CREDIT_CARD_CYCLES_JSON] = com.example.domain.CreditCardCycleConfig.serializeMap(current)
        }
    }

    suspend fun removeCreditCardCycle(accountId: Long) {
        context.lumaDataStore.edit { prefs ->
            val current = com.example.domain.CreditCardCycleConfig
                .deserializeMap(prefs[Keys.CREDIT_CARD_CYCLES_JSON])
                .toMutableMap()
            current.remove(accountId)
            prefs[Keys.CREDIT_CARD_CYCLES_JSON] = com.example.domain.CreditCardCycleConfig.serializeMap(current)
        }
    }

    suspend fun saveSavingsFundingConfig(config: com.example.domain.SavingsFundingConfig) {
        val overridesObj = JSONObject().apply {
            config.goalAccountOverrides.forEach { (goalId, pair) ->
                if (goalId > 0L) {
                    put(
                        goalId.toString(),
                        JSONObject().apply {
                            put("src", pair.first)
                            put("dst", pair.second)
                        }
                    )
                }
            }
        }
        val json = JSONObject().apply {
            put("mode", config.mode.name)
            put("defaultSourceAccountId", config.defaultSourceAccountId)
            put("defaultTargetAccountId", config.defaultTargetAccountId)
            put("challengeAutoBook", config.challengeAutoBook)
            put("goalAccountOverrides", overridesObj)
        }.toString()
        context.lumaDataStore.edit { it[Keys.SAVINGS_FUNDING_CONFIG_JSON] = json }
    }

    private fun parseSavingsFundingConfig(raw: String?): com.example.domain.SavingsFundingConfig {
        if (raw.isNullOrBlank()) return com.example.domain.SavingsFundingConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val overrides = mutableMapOf<Long, Pair<Long, Long>>()
            obj.optJSONObject("goalAccountOverrides")?.let { gObj ->
                val keys = gObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val goalId = k.toLongOrNull() ?: continue
                    val pairObj = gObj.optJSONObject(k) ?: continue
                    val src = pairObj.optLong("src", 0L)
                    val dst = pairObj.optLong("dst", 0L)
                    if (src > 0L || dst > 0L) overrides[goalId] = src to dst
                }
            }
            com.example.domain.SavingsFundingConfig(
                mode = com.example.domain.SavingsFundingMode.fromKey(obj.optString("mode")),
                defaultSourceAccountId = obj.optLong("defaultSourceAccountId", 0L),
                defaultTargetAccountId = obj.optLong("defaultTargetAccountId", 0L),
                challengeAutoBook = obj.optBoolean("challengeAutoBook", true),
                goalAccountOverrides = overrides
            )
        }.getOrDefault(com.example.domain.SavingsFundingConfig())
    }

    private fun parseCloudModelPool(raw: String?): CloudModelPoolConfig {
        if (raw.isNullOrBlank()) return CloudModelPoolConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("routeIds")
            val routes = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotBlank()) add(s)
                    }
                }
            }.distinct()
            val usesMap = mutableMapOf<String, Int>()
            obj.optJSONObject("usesPerRoute")?.let { uObj ->
                val keys = uObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = uObj.optInt(k, 1).coerceIn(1, 20)
                    if (v > 1) usesMap[k] = v
                }
            }
            val visionMap = mutableMapOf<String, Boolean>()
            obj.optJSONObject("visionOverrides")?.let { vObj ->
                val keys = vObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    visionMap[k] = vObj.optBoolean(k, false)
                }
            }
            CloudModelPoolConfig(
                enabled = obj.optBoolean("enabled", false),
                strategy = CloudPoolStrategy.fromKey(obj.optString("strategy", CloudPoolStrategy.FAILOVER.name)),
                routeIds = routes,
                usesPerRoute = usesMap,
                visionOverrides = visionMap
            )
        }.getOrDefault(CloudModelPoolConfig())
    }

    private fun parseLocalOcrTuning(raw: String?): LocalOcrTuningConfig {
        if (raw.isNullOrBlank()) return LocalOcrTuningConfig()
        return runCatching {
            val obj = JSONObject(raw)
            LocalOcrTuningConfig(
                engineMode = LocalOcrEngineMode.fromId(obj.optString("engineMode", LocalOcrEngineMode.PP_OCR_V5.id)),
                detLimitSideLen = obj.optInt("detLimitSideLen", 960),
                detDbThresh = obj.optDouble("detDbThresh", 0.30).toFloat(),
                detBoxThresh = obj.optDouble("detBoxThresh", 0.52).toFloat(),
                detUnclipRatio = obj.optDouble("detUnclipRatio", 1.65).toFloat(),
                recScoreThresh = obj.optDouble("recScoreThresh", 0.45).toFloat(),
                boxPaddingPx = obj.optInt("boxPaddingPx", 4),
                enableDualPassPriceBoost = obj.optBoolean("enableDualPassPriceBoost", true),
                cpuThreads = obj.optInt("cpuThreads", 4)
            ).normalized()
        }.getOrDefault(LocalOcrTuningConfig())
    }

    suspend fun setApilotCustomPackageName(packageName: String) {
        context.lumaDataStore.edit { it[Keys.APILOT_CUSTOM_PACKAGE] = packageName.trim() }
    }

    suspend fun setLastUsedAccountId(accountId: Long) {
        if (accountId <= 0L) return
        context.lumaDataStore.edit { it[Keys.LAST_USED_ACCOUNT_ID] = accountId.toString() }
    }

    suspend fun saveCustomRule(rule: CustomLocalRule) {
        context.lumaDataStore.edit { prefs ->
            val current = if (prefs[Keys.CUSTOM_RULES_JSON] == null) {
                LocalRuleEngine.defaultStarterCustomRules().toMutableList()
            } else {
                LocalRuleEngine.deserializeCustomRules(prefs[Keys.CUSTOM_RULES_JSON]).toMutableList()
            }
            val idx = current.indexOfFirst { it.id == rule.id }
            val stamped = rule.copy(updatedAt = System.currentTimeMillis())
            if (idx >= 0) current[idx] = stamped else current.add(0, stamped)
            val sorted = current.sortedWith(compareByDescending<CustomLocalRule> { it.priority }.thenByDescending { it.updatedAt })
            prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(sorted)
        }
    }

    suspend fun toggleCustomRule(ruleId: String, enabled: Boolean) {
        context.lumaDataStore.edit { prefs ->
            val current = if (prefs[Keys.CUSTOM_RULES_JSON] == null) {
                LocalRuleEngine.defaultStarterCustomRules()
            } else {
                LocalRuleEngine.deserializeCustomRules(prefs[Keys.CUSTOM_RULES_JSON])
            }
            val updated = current.map { if (it.id == ruleId) it.copy(enabled = enabled, updatedAt = System.currentTimeMillis()) else it }
            prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(updated)
        }
    }

    suspend fun deleteCustomRule(ruleId: String) {
        context.lumaDataStore.edit { prefs ->
            val current = if (prefs[Keys.CUSTOM_RULES_JSON] == null) {
                LocalRuleEngine.defaultStarterCustomRules()
            } else {
                LocalRuleEngine.deserializeCustomRules(prefs[Keys.CUSTOM_RULES_JSON])
            }
            val updated = current.filterNot { it.id == ruleId }
            prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(updated)
        }
    }

    suspend fun recordCustomRuleHits(matchedNames: List<String>) {
        if (matchedNames.isEmpty()) return
        val nameSet = matchedNames.toSet()
        context.lumaDataStore.edit { prefs ->
            val current = if (prefs[Keys.CUSTOM_RULES_JSON] == null) {
                LocalRuleEngine.defaultStarterCustomRules()
            } else {
                LocalRuleEngine.deserializeCustomRules(prefs[Keys.CUSTOM_RULES_JSON])
            }
            var changed = false
            val updated = current.map { r ->
                if (r.name in nameSet) {
                    changed = true
                    r.copy(hitCount = r.hitCount + 1)
                } else r
            }
            if (changed) {
                prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(updated)
            }
        }
    }

    suspend fun importCustomRulesJson(rawJson: String): Int {
        val incoming = LocalRuleEngine.deserializeCustomRules(rawJson)
        if (incoming.isEmpty()) return 0
        var importedCount = 0
        context.lumaDataStore.edit { prefs ->
            val current = if (prefs[Keys.CUSTOM_RULES_JSON] == null) {
                LocalRuleEngine.defaultStarterCustomRules().toMutableList()
            } else {
                LocalRuleEngine.deserializeCustomRules(prefs[Keys.CUSTOM_RULES_JSON]).toMutableList()
            }
            incoming.forEach { rule ->
                val idx = current.indexOfFirst { it.id == rule.id || it.name.equals(rule.name, ignoreCase = true) }
                if (idx >= 0) current[idx] = rule else current.add(0, rule)
                importedCount++
            }
            val sorted = current.sortedWith(compareByDescending<CustomLocalRule> { it.priority }.thenByDescending { it.updatedAt })
            prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(sorted)
        }
        return importedCount
    }

    suspend fun saveCustomCategory(spec: CustomCategorySpec) {
        context.lumaDataStore.edit { prefs ->
            val current = CustomCategorySpec.deserializeList(prefs[Keys.CUSTOM_CATEGORIES_JSON]).toMutableList()
            val idx = current.indexOfFirst { it.id == spec.id }
            if (idx >= 0) current[idx] = spec else current.add(spec)
            prefs[Keys.CUSTOM_CATEGORIES_JSON] = CustomCategorySpec.serializeList(current)
        }
    }

    suspend fun deleteCustomCategory(categoryId: String) {
        context.lumaDataStore.edit { prefs ->
            val updated = CustomCategorySpec.deserializeList(prefs[Keys.CUSTOM_CATEGORIES_JSON])
                .filterNot { it.id == categoryId }
            prefs[Keys.CUSTOM_CATEGORIES_JSON] = CustomCategorySpec.serializeList(updated)
        }
    }

    suspend fun addCustomTags(tags: List<String>) {
        val clean = tags.map { it.trim().removePrefix("#") }.filter { it.isNotBlank() && it.length <= 16 }
        if (clean.isEmpty()) return
        context.lumaDataStore.edit { prefs ->
            val current = (prefs[Keys.CUSTOM_TAGS_CSV] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
            clean.forEach { t -> if (t !in current) current.add(t) }
            prefs[Keys.CUSTOM_TAGS_CSV] = current.takeLast(40).joinToString(",")
        }
    }

    suspend fun recordLearnedCorrection(
        sourceText: String,
        correctedType: String,
        correctedCategoryId: String,
        correctedAccountHint: String = "",
        correctedTags: List<String> = emptyList()
    ) {
        context.lumaDataStore.edit { prefs ->
            val existing = UserLearningEngine.deserializeRules(prefs[Keys.LEARNED_RULES_JSON])
            val updated = UserLearningEngine.upsertRule(
                existing = existing,
                sourceText = sourceText,
                correctedType = correctedType,
                correctedCategoryId = correctedCategoryId,
                correctedAccountHint = correctedAccountHint,
                correctedTags = correctedTags
            )
            prefs[Keys.LEARNED_RULES_JSON] = UserLearningEngine.serializeRules(updated)
        }
    }

    suspend fun deleteLearnedRule(patternKey: String) {
        context.lumaDataStore.edit { prefs ->
            val updated = UserLearningEngine.deserializeRules(prefs[Keys.LEARNED_RULES_JSON])
                .filterNot { it.patternKey == patternKey }
            prefs[Keys.LEARNED_RULES_JSON] = UserLearningEngine.serializeRules(updated)
        }
    }

    suspend fun clearAllLearnedRules() {
        context.lumaDataStore.edit { prefs ->
            prefs[Keys.LEARNED_RULES_JSON] = "[]"
        }
    }

    suspend fun setPaydayStartDay(day: Int) {
        context.lumaDataStore.edit { it[Keys.PAYDAY_START_DAY] = day.coerceIn(1, 28) }
    }

    suspend fun setBudgetRolloverEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.BUDGET_ROLLOVER_ENABLED] = enabled }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setPrivacyMask(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.PRIVACY_MASK] = enabled }
    }

    suspend fun setBiometricLock(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setScreenGesturesEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.SCREEN_GESTURES_ENABLED] = enabled }
    }

    suspend fun setSmartBlockGamesAndVideo(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.SMART_BLOCK_GAMES_VIDEO] = enabled }
    }

    suspend fun toggleBlockedAppPackage(pkg: String) {
        val clean = pkg.trim()
        if (clean.isBlank()) return
        context.lumaDataStore.edit { prefs ->
            val current = (prefs[Keys.BLOCKED_APP_PACKAGES_CSV] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            if (!current.remove(clean)) current.add(clean)
            prefs[Keys.BLOCKED_APP_PACKAGES_CSV] = current.joinToString(",")
        }
    }

    suspend fun addBlockedAppPackage(pkg: String) {
        val clean = pkg.trim()
        if (clean.isBlank()) return
        context.lumaDataStore.edit { prefs ->
            val current = (prefs[Keys.BLOCKED_APP_PACKAGES_CSV] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            current.add(clean)
            prefs[Keys.BLOCKED_APP_PACKAGES_CSV] = current.joinToString(",")
        }
    }

    suspend fun setGestureBinding(trigger: GestureTrigger, action: GestureAction) {
        context.lumaDataStore.edit { prefs ->
            when (trigger) {
                GestureTrigger.TWO_FINGER_SWIPE_DOWN -> prefs[Keys.ACTION_TWO_FINGER_DOWN] = action.name
                GestureTrigger.TWO_FINGER_SWIPE_UP -> prefs[Keys.ACTION_TWO_FINGER_UP] = action.name
                GestureTrigger.STROKE_Z -> prefs[Keys.ACTION_STROKE_Z] = action.name
                GestureTrigger.STROKE_V -> prefs[Keys.ACTION_STROKE_V] = action.name
                GestureTrigger.STROKE_O -> prefs[Keys.ACTION_STROKE_O] = action.name
                GestureTrigger.STROKE_C -> prefs[Keys.ACTION_STROKE_C] = action.name
                GestureTrigger.STROKE_M -> prefs[Keys.ACTION_STROKE_M] = action.name
                GestureTrigger.STROKE_S -> prefs[Keys.ACTION_STROKE_S] = action.name
            }
        }
    }

    suspend fun setEdgeStripConfig(
        enabled: Boolean? = null,
        side: EdgeSide? = null,
        verticalFraction: Float? = null,
        heightDp: Int? = null,
        widthDp: Int? = null,
        longPressCapture: Boolean? = null,
        swipeDownCapture: Boolean? = null,
        volumeKeyMode: VolumeKeyTriggerMode? = null,
        cornerHotzoneMode: CornerHotzoneMode? = null,
        qsTileDirectCapture: Boolean? = null,
        resultMode: GestureCaptureResultMode? = null
    ) {
        context.lumaDataStore.edit { prefs ->
            enabled?.let { prefs[Keys.EDGE_STRIP_ENABLED] = it }
            side?.let { prefs[Keys.EDGE_SIDE] = it.name }
            verticalFraction?.let { prefs[Keys.EDGE_VERTICAL_FRACTION] = it.coerceIn(0.10f, 0.72f) }
            heightDp?.let { prefs[Keys.EDGE_HEIGHT_DP] = it.coerceIn(88, 280) }
            widthDp?.let { prefs[Keys.EDGE_WIDTH_DP] = it.coerceIn(18, 48) }
            longPressCapture?.let { prefs[Keys.EDGE_LONG_PRESS_CAPTURE] = it }
            swipeDownCapture?.let { prefs[Keys.EDGE_SWIPE_DOWN_CAPTURE] = it }
            volumeKeyMode?.let { prefs[Keys.VOLUME_KEY_TRIGGER_MODE] = it.name }
            cornerHotzoneMode?.let { prefs[Keys.CORNER_HOTZONE_MODE] = it.name }
            qsTileDirectCapture?.let { prefs[Keys.QS_TILE_DIRECT_CAPTURE] = it }
            resultMode?.let { prefs[Keys.CAPTURE_RESULT_MODE] = it.name }
        }
    }

    suspend fun setAccountBankAliases(accountId: Long, aliases: List<String>) {
        if (accountId <= 0L) return
        val clean = aliases.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
        context.lumaDataStore.edit { prefs ->
            val map = parseAccountBankAliases(prefs[Keys.ACCOUNT_BANK_ALIASES_JSON]).toMutableMap()
            if (clean.isEmpty()) map.remove(accountId) else map[accountId] = clean
            prefs[Keys.ACCOUNT_BANK_ALIASES_JSON] = serializeAccountBankAliases(map)
        }
    }

    suspend fun removeAccountBankAliases(accountId: Long) {
        if (accountId <= 0L) return
        context.lumaDataStore.edit { prefs ->
            val map = parseAccountBankAliases(prefs[Keys.ACCOUNT_BANK_ALIASES_JSON]).toMutableMap()
            if (map.remove(accountId) != null) {
                prefs[Keys.ACCOUNT_BANK_ALIASES_JSON] = serializeAccountBankAliases(map)
            }
        }
    }

    suspend fun setAutoListenSources(
        wechat: Boolean,
        alipay: Boolean,
        bank: Boolean,
        allApps: Boolean = true,
        autoBookImmediately: Boolean? = null
    ) {
        context.lumaDataStore.edit {
            it[Keys.LISTEN_WECHAT] = wechat
            it[Keys.LISTEN_ALIPAY] = alipay
            it[Keys.LISTEN_BANK] = bank
            it[Keys.LISTEN_ALL_APPS] = allApps
            if (autoBookImmediately != null) {
                it[Keys.AUTO_BOOK_IMMEDIATELY] = autoBookImmediately
            }
        }
    }

    suspend fun setLocalModel(
        path: String,
        displayName: String,
        useGpu: Boolean,
        supportsVision: Boolean = false
    ) {
        context.lumaDataStore.edit {
            it[Keys.LOCAL_MODEL_PATH] = path
            it[Keys.LOCAL_MODEL_NAME] = displayName
            it[Keys.LOCAL_MODEL_GPU] = useGpu
            it[Keys.LOCAL_MODEL_VISION] = supportsVision
        }
    }

    suspend fun setModelStorageTreeUri(treeUri: String) {
        context.lumaDataStore.edit {
            it[Keys.MODEL_STORAGE_TREE_URI] = treeUri
        }
    }

    suspend fun setMediaVaultTreeUri(treeUri: String) {
        context.lumaDataStore.edit {
            it[Keys.MEDIA_VAULT_TREE_URI] = treeUri
        }
    }

    suspend fun setUpdateRepoSlug(slug: String) {
        val clean = slug.trim().removePrefix("https://github.com/").removeSuffix("/")
        if (clean.contains("/")) {
            context.lumaDataStore.edit { it[Keys.UPDATE_REPO_SLUG] = clean }
        }
    }

    suspend fun setScenarioRouting(scenario: AiScenario, profileId: String) {
        context.lumaDataStore.edit {
            when (scenario) {
                AiScenario.ADVISOR -> it[Keys.ROUTING_ADVISOR] = profileId
                AiScenario.BATCH_PARSE -> it[Keys.ROUTING_BATCH] = profileId
                AiScenario.RECEIPT_OCR -> it[Keys.ROUTING_RECEIPT] = profileId
                AiScenario.AUTO_NOTIFY -> it[Keys.ROUTING_NOTIFY] = profileId
            }
        }
    }

    suspend fun setAllScenariosRouting(profileId: String, includeVision: Boolean) {
        context.lumaDataStore.edit {
            it[Keys.ROUTING_ADVISOR] = profileId
            it[Keys.ROUTING_BATCH] = profileId
            if (includeVision) {
                it[Keys.ROUTING_RECEIPT] = profileId
            }
        }
    }

    suspend fun saveCustomProfile(profile: ApiProfile, rawApiKeyInput: String?) {
        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == profile.id }
        val finalEncryptedKey = when {
            !rawApiKeyInput.isNullOrBlank() -> encryptSecret(rawApiKeyInput.trim())
            existingIdx >= 0 -> current[existingIdx].encryptedApiKey
            else -> profile.encryptedApiKey
        }
        val normalizedModels = profile.effectiveModels
        val normalizedVision = profile.visionModels
            .filter { it.isNotBlank() }
            .toMutableSet()
            .apply {
                if (profile.supportsVision && profile.modelName.isNotBlank()) add(profile.modelName.trim())
                normalizedModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
            }
        val updated = profile.copy(
            models = normalizedModels,
            visionModels = normalizedVision,
            supportsVision = profile.supportsVision || normalizedVision.isNotEmpty(),
            encryptedApiKey = finalEncryptedKey,
            isBuiltIn = false
        )
        if (existingIdx >= 0) current[existingIdx] = updated else current.add(updated)
        persistCustomProfiles(current)
    }

    suspend fun setProfileDefaultModel(profileId: String, newDefaultModel: String) {
        val cleanModel = newDefaultModel.trim()
        if (cleanModel.isBlank()) return
        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.map { p ->
            if (p.id == profileId) {
                val mergedModels = buildList {
                    add(cleanModel)
                    p.effectiveModels.forEach { m -> if (m != cleanModel) add(m) }
                }
                p.copy(
                    modelName = cleanModel,
                    models = mergedModels,
                    supportsVision = p.modelSupportsVision(cleanModel)
                )
            } else p
        }
        persistCustomProfiles(current)
    }

    suspend fun updateProfileModels(
        profileId: String,
        models: List<String>,
        visionModels: Set<String>
    ) {
        val cleanModels = models.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanModels.isEmpty()) return
        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.map { p ->
            if (p.id == profileId) {
                val nextPrimary = if (p.modelName in cleanModels) p.modelName else cleanModels.first()
                val nextVision = visionModels.filter { it in cleanModels }.toMutableSet().apply {
                    cleanModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                }
                p.copy(
                    modelName = nextPrimary,
                    models = cleanModels,
                    visionModels = nextVision,
                    supportsVision = nextVision.isNotEmpty()
                )
            } else p
        }
        persistCustomProfiles(current)
    }

    /**
     * Imports user-confirmed Apilot profiles. Merges by normalized Base URL when [mergeByBaseUrl] is true,
     * preserving existing local encrypted API keys if Apilot intentionally omitted the key for security.
     * Returns `(addedCount, updatedCount)`.
     */
    suspend fun importApilotProfiles(
        incoming: List<com.example.ai.ApilotTransferProfile>,
        mergeByBaseUrl: Boolean = true
    ): Pair<Int, Int> {
        val selected = incoming.filter { it.selectedForImport && it.baseUrl.isNotBlank() }
        if (selected.isEmpty()) return 0 to 0

        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.toMutableList()
        var added = 0
        var updated = 0

        selected.forEach { item ->
            val cleanUrl = item.baseUrl.trim().trimEnd('/')
            val matchIdx = if (mergeByBaseUrl) {
                current.indexOfFirst { it.baseUrl.trim().trimEnd('/').equals(cleanUrl, ignoreCase = true) }
            } else {
                current.indexOfFirst { it.id == item.id }
            }

            if (matchIdx >= 0) {
                val prev = current[matchIdx]
                val mergedModels = LinkedHashSet<String>().apply {
                    addAll(item.effectiveModels)
                    addAll(prev.effectiveModels)
                }.toList()
                val mergedVision = (prev.visionModels + item.visionModels).toMutableSet().apply {
                    mergedModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                }
                val nextKey = if (item.rawApiKey.isNotBlank()) encryptSecret(item.rawApiKey.trim()) else prev.encryptedApiKey
                current[matchIdx] = prev.copy(
                    name = item.name.ifBlank { prev.name },
                    baseUrl = item.baseUrl.trim(),
                    modelName = item.defaultModel.ifBlank { prev.modelName },
                    models = mergedModels,
                    visionModels = mergedVision,
                    providerType = item.providerType.ifBlank { prev.providerType },
                    sourceTag = item.sourceTag,
                    encryptedApiKey = nextKey,
                    supportsVision = item.supportsVision || mergedVision.isNotEmpty()
                )
                updated++
            } else {
                val models = item.effectiveModels
                val vision = item.visionModels.toMutableSet().apply {
                    models.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                }
                val newId = if (current.none { it.id == item.id }) item.id else "apilot_${java.util.UUID.randomUUID().toString().take(8)}"
                current.add(
                    ApiProfile(
                        id = newId,
                        name = item.name.trim(),
                        engineType = AiEngineType.CUSTOM_CLOUD_API,
                        baseUrl = item.baseUrl.trim(),
                        modelName = item.defaultModel.trim(),
                        models = models,
                        visionModels = vision,
                        providerType = item.providerType,
                        sourceTag = item.sourceTag,
                        encryptedApiKey = if (item.rawApiKey.isNotBlank()) encryptSecret(item.rawApiKey.trim()) else "",
                        supportsVision = item.supportsVision || vision.isNotEmpty(),
                        isBuiltIn = false
                    )
                )
                added++
            }
        }
        persistCustomProfiles(current)
        return added to updated
    }

    suspend fun updateProfileLatency(profileId: String, latencyMs: Long) {
        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.map {
            if (it.id == profileId) it.copy(lastLatencyMs = latencyMs) else it
        }
        persistCustomProfiles(current)
    }

    suspend fun deleteCustomProfile(profileId: String) {
        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn && it.id != profileId }
        persistCustomProfiles(current)
        val cloudPrefix = "${ApiProfile.CLOUD_MODEL_PREFIX}$profileId::"
        fun matchesDeleted(routeId: String?): Boolean =
            routeId == profileId || (routeId != null && routeId.startsWith(cloudPrefix))

        context.lumaDataStore.edit { prefs ->
            if (matchesDeleted(prefs[Keys.ROUTING_ADVISOR])) prefs[Keys.ROUTING_ADVISOR] = ApiProfile.BUILTIN_GEMINI_ID
            if (matchesDeleted(prefs[Keys.ROUTING_BATCH])) prefs[Keys.ROUTING_BATCH] = ApiProfile.LOCAL_LLM_ID
            if (matchesDeleted(prefs[Keys.ROUTING_RECEIPT])) prefs[Keys.ROUTING_RECEIPT] = ApiProfile.MLKIT_OFFLINE_OCR_ID
            if (matchesDeleted(prefs[Keys.ROUTING_NOTIFY])) prefs[Keys.ROUTING_NOTIFY] = ApiProfile.LOCAL_LLM_ID
        }
    }

    suspend fun updateStreakAndBadges(
        todayKey: String,
        yesterdayKey: String,
        newBadgesToUnlock: Set<String>
    ): Pair<Int, List<String>> {
        var streakResult = 1
        val newlyUnlocked = mutableListOf<String>()
        context.lumaDataStore.edit { prefs ->
            val lastDate = prefs[Keys.LAST_RECORD_DATE] ?: ""
            val oldStreak = prefs[Keys.CURRENT_STREAK] ?: 0
            val oldBest = prefs[Keys.BEST_STREAK] ?: 0
            val newStreak = when (lastDate) {
                todayKey -> maxOf(oldStreak, 1)
                yesterdayKey -> oldStreak + 1
                else -> 1
            }
            streakResult = newStreak
            prefs[Keys.CURRENT_STREAK] = newStreak
            prefs[Keys.BEST_STREAK] = maxOf(oldBest, newStreak)
            prefs[Keys.LAST_RECORD_DATE] = todayKey

            val existingDates = (prefs[Keys.RECENT_DATES_CSV] ?: "")
                .split(",").filter { it.isNotBlank() }.toMutableSet()
            existingDates.add(todayKey)
            val trimmedDates = existingDates.sortedDescending().take(365)
            prefs[Keys.RECENT_DATES_CSV] = trimmedDates.joinToString(",")

            val badges = (prefs[Keys.BADGES_CSV] ?: "")
                .split(",").filter { it.isNotBlank() }.toMutableSet()
            val candidates = newBadgesToUnlock.toMutableSet()
            if (newStreak >= 3) candidates.add("streak_3")
            if (newStreak >= 7) candidates.add("streak_7")
            candidates.forEach { b ->
                if (badges.add(b)) newlyUnlocked.add(b)
            }
            prefs[Keys.BADGES_CSV] = badges.joinToString(",")
        }
        return streakResult to newlyUnlocked
    }

    suspend fun mergeSyncedStreakAndBadges(
        remoteStreak: com.example.sync.SyncStreakDto?,
        extraInferredDates: Set<String> = emptySet(),
        todayKey: String,
        yesterdayKey: String
    ): com.example.sync.StreakMergeResult {
        lateinit var outcome: com.example.sync.StreakMergeResult
        context.lumaDataStore.edit { prefs ->
            val localDates = (prefs[Keys.RECENT_DATES_CSV] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
            val localBadges = (prefs[Keys.BADGES_CSV] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
            outcome = com.example.sync.StreakMergeCalculator.merge(
                localDates = localDates,
                localCurrentStreak = prefs[Keys.CURRENT_STREAK] ?: 0,
                localBestStreak = prefs[Keys.BEST_STREAK] ?: 0,
                localLastRecordDate = prefs[Keys.LAST_RECORD_DATE] ?: "",
                localBadges = localBadges,
                remoteStreak = remoteStreak,
                extraInferredDates = extraInferredDates,
                todayKey = todayKey,
                yesterdayKey = yesterdayKey
            )
            prefs[Keys.CURRENT_STREAK] = outcome.currentStreak
            prefs[Keys.BEST_STREAK] = outcome.bestStreak
            if (outcome.lastRecordDate.isNotBlank()) {
                prefs[Keys.LAST_RECORD_DATE] = outcome.lastRecordDate
            }
            prefs[Keys.RECENT_DATES_CSV] = outcome.mergedCheckInDates.sortedDescending().joinToString(",")
            prefs[Keys.BADGES_CSV] = outcome.mergedBadges.sorted().joinToString(",")
        }
        return outcome
    }

    suspend fun unlockBadge(badgeId: String): Boolean {
        var unlockedNow = false
        context.lumaDataStore.edit { prefs ->
            val badges = (prefs[Keys.BADGES_CSV] ?: "")
                .split(",").filter { it.isNotBlank() }.toMutableSet()
            if (badges.add(badgeId)) {
                unlockedNow = true
                prefs[Keys.BADGES_CSV] = badges.joinToString(",")
            }
        }
        return unlockedNow
    }

    private suspend fun persistCustomProfiles(profiles: List<ApiProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("baseUrl", p.baseUrl)
                put("modelName", p.modelName)
                put("models", JSONArray(p.effectiveModels))
                put("visionModels", JSONArray(p.visionModels.toList()))
                put("providerType", p.providerType)
                put("sourceTag", p.sourceTag)
                put("encryptedApiKey", p.encryptedApiKey)
                put("enableThinking", p.enableThinking)
                put("supportsVision", p.supportsVision)
                if (p.lastLatencyMs != null) put("lastLatencyMs", p.lastLatencyMs)
            })
        }
        context.lumaDataStore.edit { it[Keys.API_PROFILES_JSON] = arr.toString() }
    }

    private fun parseCustomProfiles(jsonStr: String?): List<ApiProfile> {
        if (jsonStr.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val primaryModel = obj.getString("modelName")
                val modelsArr = obj.optJSONArray("models")
                val modelsList = buildList {
                    if (modelsArr != null) {
                        for (m in 0 until modelsArr.length()) {
                            val id = modelsArr.optString(m, "").trim()
                            if (id.isNotBlank() && id !in this) add(id)
                        }
                    }
                    if (primaryModel.isNotBlank() && primaryModel !in this) add(0, primaryModel)
                }
                val visionArr = obj.optJSONArray("visionModels")
                val visionSet = mutableSetOf<String>()
                if (visionArr != null) {
                    for (v in 0 until visionArr.length()) {
                        val vm = visionArr.optString(v, "").trim()
                        if (vm.isNotBlank()) visionSet.add(vm)
                    }
                }
                val supportsVision = obj.optBoolean("supportsVision", false)
                if (supportsVision && primaryModel.isNotBlank()) visionSet.add(primaryModel)

                ApiProfile(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    engineType = AiEngineType.CUSTOM_CLOUD_API,
                    baseUrl = obj.getString("baseUrl"),
                    modelName = primaryModel,
                    models = modelsList,
                    visionModels = visionSet,
                    providerType = obj.optString("providerType", "custom"),
                    sourceTag = obj.optString("sourceTag", ApiProfile.SOURCE_LOCAL),
                    encryptedApiKey = obj.optString("encryptedApiKey", ""),
                    enableThinking = obj.optBoolean("enableThinking", false),
                    supportsVision = supportsVision || visionSet.isNotEmpty(),
                    lastLatencyMs = if (obj.has("lastLatencyMs")) obj.optLong("lastLatencyMs") else null,
                    isBuiltIn = false
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse API profiles", e)
            emptyList()
        }
    }

    private fun parseAccountBankAliases(jsonStr: String?): Map<Long, List<String>> {
        if (jsonStr.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(jsonStr)
            val result = mutableMapOf<Long, List<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val accId = k.toLongOrNull() ?: continue
                val arr = obj.optJSONArray(k) ?: continue
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotBlank()) add(s)
                    }
                }
                if (list.isNotEmpty()) result[accId] = list
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun serializeAccountBankAliases(map: Map<Long, List<String>>): String {
        val obj = JSONObject()
        map.forEach { (accId, list) ->
            if (list.isNotEmpty()) {
                obj.put(accId.toString(), JSONArray(list))
            }
        }
        return obj.toString()
    }

    fun encryptSecret(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            "KS1:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w(TAG, "Keystore encrypt unavailable, using Base64 fallback", e)
            "B64:" + Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    fun decryptSecret(stored: String): String {
        if (stored.isEmpty()) return ""
        return try {
            when {
                stored.startsWith("KS1:") -> {
                    val combined = Base64.decode(stored.removePrefix("KS1:"), Base64.NO_WRAP)
                    val iv = combined.copyOfRange(0, 12)
                    val payload = combined.copyOfRange(12, combined.size)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
                    String(cipher.doFinal(payload), Charsets.UTF_8)
                }
                stored.startsWith("B64:") -> {
                    String(Base64.decode(stored.removePrefix("B64:"), Base64.NO_WRAP), Charsets.UTF_8)
                }
                else -> stored
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt API secret", e)
            ""
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    suspend fun mergeSyncedPreferences(
        newCategories: List<CustomCategorySpec>,
        newTags: List<String>,
        newCustomRules: List<CustomLocalRule>,
        newLearnedRules: List<LearnedCorrectionRule>
    ) {
        if (newCategories.isEmpty() && newTags.isEmpty() && newCustomRules.isEmpty() && newLearnedRules.isEmpty()) return
        context.lumaDataStore.edit { prefs ->
            if (newCategories.isNotEmpty()) {
                val existing = CustomCategorySpec.deserializeList(prefs[Keys.CUSTOM_CATEGORIES_JSON])
                val existingIds = existing.map { it.id }.toSet()
                val merged = existing + newCategories.filter { it.id !in existingIds }
                prefs[Keys.CUSTOM_CATEGORIES_JSON] = CustomCategorySpec.serializeList(merged)
                FinanceCatalog.setCustomCategories(merged)
            }
            if (newTags.isNotEmpty()) {
                val existingTags = (prefs[Keys.CUSTOM_TAGS_CSV] ?: "")
                    .split(",").map { it.trim() }.filter { it.isNotBlank() }
                val mergedTags = (existingTags + newTags).distinct().take(60)
                prefs[Keys.CUSTOM_TAGS_CSV] = mergedTags.joinToString(",")
            }
            if (newCustomRules.isNotEmpty()) {
                val raw = prefs[Keys.CUSTOM_RULES_JSON]
                val existingRules = if (raw == null) LocalRuleEngine.defaultStarterCustomRules() else LocalRuleEngine.deserializeCustomRules(raw)
                val existingIds = existingRules.map { it.id }.toSet()
                val mergedRules = existingRules + newCustomRules.filter { it.id !in existingIds }
                prefs[Keys.CUSTOM_RULES_JSON] = LocalRuleEngine.serializeCustomRules(mergedRules)
            }
            if (newLearnedRules.isNotEmpty()) {
                val existingLearned = UserLearningEngine.deserializeRules(prefs[Keys.LEARNED_RULES_JSON])
                val byKey = existingLearned.associateBy { it.pattern.trim().lowercase() }.toMutableMap()
                newLearnedRules.forEach { incoming ->
                    val k = incoming.pattern.trim().lowercase()
                    val prev = byKey[k]
                    if (prev == null || incoming.updatedAt > prev.updatedAt) {
                        byKey[k] = incoming
                    }
                }
                val mergedLearned = byKey.values.sortedByDescending { it.updatedAt }.take(200)
                prefs[Keys.LEARNED_RULES_JSON] = UserLearningEngine.serializeRules(mergedLearned)
            }
        }
    }

    /**
     * Exports custom (non-built-in) AI API profiles in memory for Protocol v2 AES-256-GCM
     * dual-phone encrypted sync. Plaintext keys are NEVER logged or written to disk.
     */
    suspend fun exportCustomApiProfilesForEncryptedSync(): List<com.example.sync.SyncApiProfileDto> {
        val prefs = getPreferencesOnce()
        return prefs.apiProfiles
            .filter { !it.isBuiltIn && it.baseUrl.isNotBlank() }
            .map { p ->
                com.example.sync.SyncApiProfileDto(
                    id = p.id,
                    name = p.name,
                    baseUrl = p.baseUrl,
                    modelName = p.modelName,
                    models = p.effectiveModels,
                    visionModels = p.visionModels,
                    providerType = p.providerType,
                    sourceTag = p.sourceTag,
                    rawApiKey = decryptSecret(p.encryptedApiKey),
                    enableThinking = p.enableThinking,
                    supportsVision = p.supportsVision
                )
            }
    }

    /**
     * Merges user-confirmed P2P synced AI API profiles onto this device, immediately re-encrypting
     * every incoming API key using THIS device's own Android Keystore AES-256-GCM key.
     * Returns `(addedCount, updatedCount)`.
     */
    suspend fun mergeSyncedApiProfiles(
        diffs: List<com.example.sync.SyncApiProfileDiffItem>,
        incomingRouting: ScenarioRouting? = null,
        incomingPool: CloudModelPoolConfig? = null,
        applyRoutingAndPool: Boolean = false
    ): Pair<Int, Int> {
        if (diffs.isEmpty() && !applyRoutingAndPool) return 0 to 0

        val current = getPreferencesOnce().apiProfiles.filter { !it.isBuiltIn }.toMutableList()
        val idRemap = mutableMapOf<String, String>()
        var added = 0
        var updated = 0

        diffs.forEach { item ->
            val incoming = item.profile
            val matchIdx = when {
                !item.existingLocalProfileId.isNullOrBlank() ->
                    current.indexOfFirst { it.id == item.existingLocalProfileId }
                else -> current.indexOfFirst {
                    it.id == incoming.id ||
                        (it.baseUrl.trim().trimEnd('/').equals(incoming.normalizedBaseUrl, ignoreCase = true) &&
                            com.example.sync.SyncFingerprint.normalizeKey(it.name) ==
                            com.example.sync.SyncFingerprint.normalizeKey(incoming.name))
                }
            }

            if (matchIdx >= 0) {
                val prev = current[matchIdx]
                val mergedModels = LinkedHashSet<String>().apply {
                    addAll(prev.effectiveModels)
                    addAll(incoming.effectiveModels)
                }.toList()
                val mergedVision = (prev.visionModels + incoming.visionModels).toMutableSet().apply {
                    mergedModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                }
                val nextKey = if (incoming.rawApiKey.isNotBlank()) {
                    encryptSecret(incoming.rawApiKey.trim())
                } else {
                    prev.encryptedApiKey
                }
                val primaryModel = incoming.modelName.ifBlank { prev.modelName }.ifBlank { mergedModels.firstOrNull().orEmpty() }
                current[matchIdx] = prev.copy(
                    name = incoming.name.ifBlank { prev.name },
                    baseUrl = incoming.baseUrl.trim(),
                    modelName = primaryModel,
                    models = mergedModels,
                    visionModels = mergedVision,
                    providerType = incoming.providerType.ifBlank { prev.providerType },
                    sourceTag = incoming.sourceTag.ifBlank { prev.sourceTag },
                    encryptedApiKey = nextKey,
                    enableThinking = incoming.enableThinking,
                    supportsVision = incoming.supportsVision || mergedVision.isNotEmpty()
                )
                idRemap[incoming.id] = prev.id
                updated++
            } else {
                val models = incoming.effectiveModels
                val vision = incoming.visionModels.toMutableSet().apply {
                    models.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                }
                val newId = if (incoming.id.isNotBlank() && current.none { it.id == incoming.id }) {
                    incoming.id
                } else {
                    "sync_api_${java.util.UUID.randomUUID().toString().take(8)}"
                }
                current.add(
                    ApiProfile(
                        id = newId,
                        name = incoming.name.trim().ifBlank { "双机同步 API" },
                        engineType = AiEngineType.CUSTOM_CLOUD_API,
                        baseUrl = incoming.baseUrl.trim(),
                        modelName = incoming.modelName.trim().ifBlank { models.firstOrNull().orEmpty() },
                        models = models,
                        visionModels = vision,
                        providerType = incoming.providerType,
                        sourceTag = incoming.sourceTag,
                        encryptedApiKey = if (incoming.rawApiKey.isNotBlank()) encryptSecret(incoming.rawApiKey.trim()) else "",
                        enableThinking = incoming.enableThinking,
                        supportsVision = incoming.supportsVision || vision.isNotEmpty(),
                        isBuiltIn = false
                    )
                )
                idRemap[incoming.id] = newId
                added++
            }
        }

        if (diffs.isNotEmpty()) {
            persistCustomProfiles(current)
        }

        if (applyRoutingAndPool) {
            val validProfileIds = (defaultApiProfiles() + current).mapTo(HashSet()) { it.id }

            fun remapRoute(rawRoute: String): String {
                val pair = ApiProfile.extractCloudModelRoute(rawRoute)
                if (pair != null) {
                    val mappedId = idRemap[pair.first] ?: pair.first
                    return if (mappedId in validProfileIds) ApiProfile.cloudModelRouteId(mappedId, pair.second) else rawRoute
                }
                val mappedId = idRemap[rawRoute] ?: rawRoute
                return mappedId
            }

            fun isResolvableRoute(route: String): Boolean {
                if (route == ApiProfile.BUILTIN_GEMINI_ID ||
                    route == ApiProfile.LOCAL_LLM_ID ||
                    route == ApiProfile.MLKIT_OFFLINE_OCR_ID ||
                    route == ApiProfile.CLOUD_POOL_ROUTE_ID ||
                    route.startsWith(ApiProfile.LOCAL_MODEL_PREFIX)
                ) return true
                val pair = ApiProfile.extractCloudModelRoute(route)
                return if (pair != null) pair.first in validProfileIds else route in validProfileIds
            }

            incomingRouting?.let { r ->
                context.lumaDataStore.edit { prefs ->
                    remapRoute(r.advisorProfileId).takeIf(::isResolvableRoute)?.let { prefs[Keys.ROUTING_ADVISOR] = it }
                    remapRoute(r.batchParseProfileId).takeIf(::isResolvableRoute)?.let { prefs[Keys.ROUTING_BATCH] = it }
                    remapRoute(r.receiptOcrProfileId).takeIf(::isResolvableRoute)?.let { prefs[Keys.ROUTING_RECEIPT] = it }
                    remapRoute(r.autoNotifyProfileId).takeIf(::isResolvableRoute)?.let { prefs[Keys.ROUTING_NOTIFY] = it }
                }
            }

            incomingPool?.let { pool ->
                val remappedRoutes = pool.routeIds.map(::remapRoute).filter(::isResolvableRoute).distinct()
                val remappedUses = buildMap {
                    pool.usesPerRoute.forEach { (k, v) ->
                        val rk = remapRoute(k)
                        if (rk in remappedRoutes) put(rk, v)
                    }
                }
                val remappedVis = buildMap {
                    pool.visionOverrides.forEach { (k, v) ->
                        val rk = remapRoute(k)
                        if (rk in remappedRoutes) put(rk, v)
                    }
                }
                saveCloudModelPool(
                    pool.copy(
                        routeIds = remappedRoutes,
                        usesPerRoute = remappedUses,
                        visionOverrides = remappedVis
                    )
                )
            }
        }

        return added to updated
    }

    // ---- Dual-Phone Sync Persistent Device Identity & Trusted Devices ----

    val trustedSyncDevicesFlow: Flow<List<com.example.sync.TrustedSyncDevice>> = context.lumaDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs -> com.example.sync.TrustedSyncDevice.deserializeList(prefs[Keys.TRUSTED_SYNC_DEVICES_JSON]) }

    val strictTrustedOnlyFlow: Flow<Boolean> = context.lumaDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs -> prefs[Keys.STRICT_TRUSTED_ONLY_MODE] ?: false }

    suspend fun getOrCreateLocalSyncDeviceId(): String {
        val current = context.lumaDataStore.data.first()[Keys.LOCAL_SYNC_DEVICE_ID].orEmpty().trim()
        if (current.length >= 12) return current
        val generated = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        context.lumaDataStore.edit { prefs ->
            if (prefs[Keys.LOCAL_SYNC_DEVICE_ID].isNullOrBlank()) {
                prefs[Keys.LOCAL_SYNC_DEVICE_ID] = generated
            }
        }
        return context.lumaDataStore.data.first()[Keys.LOCAL_SYNC_DEVICE_ID].orEmpty().ifBlank { generated }
    }

    suspend fun upsertTrustedSyncDevice(
        deviceId: String,
        displayName: String,
        channel: com.example.sync.SyncTransportChannel,
        lanIp: String = "",
        lanPort: Int = com.example.sync.SyncPairingTicket.DEFAULT_LAN_PORT,
        p2pName: String = "",
        p2pAddress: String = "",
        btName: String = "",
        btAddress: String = ""
    ) {
        context.lumaDataStore.edit { prefs ->
            val existing = com.example.sync.TrustedSyncDevice.deserializeList(prefs[Keys.TRUSTED_SYNC_DEVICES_JSON])
            val merged = com.example.sync.TrustedSyncDevice.mergeIntoList(
                existing = existing,
                incomingId = deviceId,
                incomingName = displayName,
                channel = channel,
                lanIp = lanIp,
                lanPort = lanPort,
                p2pName = p2pName,
                p2pAddress = p2pAddress,
                btName = btName,
                btAddress = btAddress
            )
            prefs[Keys.TRUSTED_SYNC_DEVICES_JSON] = com.example.sync.TrustedSyncDevice.serializeList(merged)
        }
    }

    suspend fun removeTrustedSyncDevice(deviceId: String) {
        context.lumaDataStore.edit { prefs ->
            val existing = com.example.sync.TrustedSyncDevice.deserializeList(prefs[Keys.TRUSTED_SYNC_DEVICES_JSON])
            val filtered = existing.filterNot { it.deviceId.equals(deviceId, ignoreCase = true) }
            prefs[Keys.TRUSTED_SYNC_DEVICES_JSON] = com.example.sync.TrustedSyncDevice.serializeList(filtered)
        }
    }

    suspend fun setStrictTrustedOnlyMode(enabled: Boolean) {
        context.lumaDataStore.edit { prefs ->
            prefs[Keys.STRICT_TRUSTED_ONLY_MODE] = enabled
        }
    }

    // ---- Secure Custom REST / WebDAV API Sync Configuration ----

    val apiSyncConfigFlow: Flow<com.example.sync.ApiSyncConfig> = context.lumaDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs -> deserializeApiSyncConfig(prefs[Keys.API_SYNC_CONFIG_JSON]) }

    suspend fun getApiSyncConfigOnce(): com.example.sync.ApiSyncConfig {
        val raw = context.lumaDataStore.data.first()[Keys.API_SYNC_CONFIG_JSON]
        return deserializeApiSyncConfig(raw)
    }

    suspend fun saveApiSyncConfig(config: com.example.sync.ApiSyncConfig) {
        context.lumaDataStore.edit { prefs ->
            prefs[Keys.API_SYNC_CONFIG_JSON] = serializeApiSyncConfig(config)
        }
    }

    suspend fun recordApiSyncResult(syncedAtMs: Long, revision: String, summary: String) {
        context.lumaDataStore.edit { prefs ->
            val current = deserializeApiSyncConfig(prefs[Keys.API_SYNC_CONFIG_JSON])
            val updated = current.copy(
                lastSyncedAtMs = syncedAtMs,
                lastRemoteRevision = revision,
                lastSyncSummary = summary
            )
            prefs[Keys.API_SYNC_CONFIG_JSON] = serializeApiSyncConfig(updated)
        }
    }

    private fun serializeApiSyncConfig(cfg: com.example.sync.ApiSyncConfig): String = JSONObject().apply {
        put("enabled", cfg.enabled)
        put("protocol", cfg.protocol.name)
        put("endpointUrl", cfg.endpointUrl)
        put("writeMethod", cfg.writeMethod.name)
        put("authMode", cfg.authMode.name)
        put("customHeaderName", cfg.customHeaderName)
        put("basicUsername", cfg.basicUsername)
        put("encryptedAuthToken", cfg.encryptedAuthToken)
        put("encryptedBasicPassword", cfg.encryptedBasicPassword)
        put("encryptedHmacSecret", cfg.encryptedHmacSecret)
        put("encryptedE2eePassphrase", cfg.encryptedE2eePassphrase)
        put("allowPrivateLanHttp", cfg.allowPrivateLanHttp)
        put("verifyServerHmacWhenPresent", cfg.verifyServerHmacWhenPresent)
        put("includeCategoriesAndTags", cfg.includeCategoriesAndTags)
        put("includeRulesAndMemory", cfg.includeRulesAndMemory)
        put("balancePolicy", cfg.balancePolicy.name)
        put("lastSyncedAtMs", cfg.lastSyncedAtMs)
        put("lastRemoteRevision", cfg.lastRemoteRevision)
        put("lastSyncSummary", cfg.lastSyncSummary)
    }.toString()

    private fun deserializeApiSyncConfig(raw: String?): com.example.sync.ApiSyncConfig {
        if (raw.isNullOrBlank()) return com.example.sync.ApiSyncConfig()
        return runCatching {
            val obj = JSONObject(raw)
            com.example.sync.ApiSyncConfig(
                enabled = obj.optBoolean("enabled", false),
                protocol = com.example.sync.ApiSyncProtocol.fromKey(obj.optString("protocol")),
                endpointUrl = obj.optString("endpointUrl", ""),
                writeMethod = com.example.sync.ApiSyncHttpWriteMethod.fromKey(obj.optString("writeMethod")),
                authMode = com.example.sync.ApiSyncAuthMode.fromKey(obj.optString("authMode")),
                customHeaderName = obj.optString("customHeaderName", "X-API-Key"),
                basicUsername = obj.optString("basicUsername", ""),
                encryptedAuthToken = obj.optString("encryptedAuthToken", ""),
                encryptedBasicPassword = obj.optString("encryptedBasicPassword", ""),
                encryptedHmacSecret = obj.optString("encryptedHmacSecret", ""),
                encryptedE2eePassphrase = obj.optString("encryptedE2eePassphrase", ""),
                allowPrivateLanHttp = obj.optBoolean("allowPrivateLanHttp", false),
                verifyServerHmacWhenPresent = obj.optBoolean("verifyServerHmacWhenPresent", true),
                includeCategoriesAndTags = obj.optBoolean("includeCategoriesAndTags", true),
                includeRulesAndMemory = obj.optBoolean("includeRulesAndMemory", true),
                balancePolicy = com.example.sync.AccountBalanceMergePolicy.entries.firstOrNull {
                    it.name.equals(obj.optString("balancePolicy"), ignoreCase = true)
                } ?: com.example.sync.AccountBalanceMergePolicy.APPLY_INCREMENTAL_DELTA,
                lastSyncedAtMs = obj.optLong("lastSyncedAtMs", 0L),
                lastRemoteRevision = obj.optString("lastRemoteRevision", ""),
                lastSyncSummary = obj.optString("lastSyncSummary", "")
            )
        }.getOrDefault(com.example.sync.ApiSyncConfig())
    }

    fun loadAdvisorSessionsBundle(): Pair<String, List<com.example.ai.AdvisorChatSession>> {
        val file = java.io.File(context.filesDir, ADVISOR_SESSIONS_FILE)
        if (!file.exists()) return "" to emptyList()
        return runCatching {
            com.example.ai.AdvisorChatSession.deserializeBundle(file.readText(Charsets.UTF_8))
        }.getOrDefault("" to emptyList())
    }

    fun saveAdvisorSessionsBundle(
        activeSessionId: String,
        sessions: List<com.example.ai.AdvisorChatSession>
    ) {
        runCatching {
            val serialized = com.example.ai.AdvisorChatSession.serializeBundle(activeSessionId, sessions)
            val tmpFile = java.io.File(context.filesDir, "$ADVISOR_SESSIONS_FILE.tmp")
            val dstFile = java.io.File(context.filesDir, ADVISOR_SESSIONS_FILE)
            tmpFile.writeText(serialized, Charsets.UTF_8)
            if (!tmpFile.renameTo(dstFile)) {
                dstFile.writeText(serialized, Charsets.UTF_8)
                tmpFile.delete()
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to persist advisor sessions", err)
        }
    }

    fun loadPinnedAdvisorRouteId(): String? {
        val file = java.io.File(context.filesDir, PINNED_ADVISOR_ROUTE_FILE)
        if (!file.exists()) return null
        return runCatching {
            file.readText(Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun savePinnedAdvisorRouteId(routeId: String?) {
        runCatching {
            val file = java.io.File(context.filesDir, PINNED_ADVISOR_ROUTE_FILE)
            if (routeId.isNullOrBlank()) {
                if (file.exists()) file.delete()
            } else {
                file.writeText(routeId.trim(), Charsets.UTF_8)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to persist pinned advisor route id", err)
        }
    }

    companion object {
        private const val TAG = "LocalSecureStore"
        private const val KEY_ALIAS = "luma_ledger_api_secret_key"
        private const val ADVISOR_SESSIONS_FILE = "advisor_sessions_v1.json"
        private const val PINNED_ADVISOR_ROUTE_FILE = "advisor_pinned_cloud_route_id.txt"
        private const val LEGACY_UPDATE_REPO_SLUG = "yuelangmanle/LumaLedger"
        const val DEFAULT_UPDATE_REPO_SLUG = "yuelangmanle/ww.folio"
    }
}
