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
import com.example.ai.ScenarioRouting
import com.example.auto.BackTapSensitivity
import com.example.auto.CustomGestureConfig
import com.example.auto.GestureAction
import com.example.auto.GestureTrigger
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
    val apiProfiles: List<ApiProfile> = defaultApiProfiles(),
    val routing: ScenarioRouting = ScenarioRouting(),
    val updateRepoSlug: String = LocalSecureStore.DEFAULT_UPDATE_REPO_SLUG,
    val paydayStartDay: Int = 1,
    val budgetRolloverEnabled: Boolean = false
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
        modelName = "Gemma 4 E2B 多模态 / Qwen3.5 4B",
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
        val BACK_TAP_ENABLED = booleanPreferencesKey("back_tap_enabled")
        val SCREEN_GESTURES_ENABLED = booleanPreferencesKey("screen_gestures_enabled")
        val BACK_TAP_SENSITIVITY = stringPreferencesKey("back_tap_sensitivity")
        val ACTION_BACK_DOUBLE = stringPreferencesKey("action_back_double")
        val ACTION_BACK_TRIPLE = stringPreferencesKey("action_back_triple")
        val ACTION_TWO_FINGER_DOWN = stringPreferencesKey("action_two_finger_down")
        val ACTION_TWO_FINGER_UP = stringPreferencesKey("action_two_finger_up")
        val ACTION_STROKE_Z = stringPreferencesKey("action_stroke_z")
        val ACTION_STROKE_V = stringPreferencesKey("action_stroke_v")
        val ACTION_STROKE_O = stringPreferencesKey("action_stroke_o")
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
        val API_PROFILES_JSON = stringPreferencesKey("api_profiles_json")
        val ROUTING_ADVISOR = stringPreferencesKey("routing_advisor")
        val ROUTING_BATCH = stringPreferencesKey("routing_batch")
        val ROUTING_RECEIPT = stringPreferencesKey("routing_receipt")
        val ROUTING_NOTIFY = stringPreferencesKey("routing_notify")
        val UPDATE_REPO_SLUG = stringPreferencesKey("update_repo_slug")
        val PAYDAY_START_DAY = intPreferencesKey("payday_start_day")
        val BUDGET_ROLLOVER_ENABLED = booleanPreferencesKey("budget_rollover_enabled")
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
        UserPreferencesState(
            darkMode = prefs[Keys.DARK_MODE] ?: false,
            privacyMask = prefs[Keys.PRIVACY_MASK] ?: false,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            gestureConfig = CustomGestureConfig(
                backTapEnabled = prefs[Keys.BACK_TAP_ENABLED] ?: defaultGesture.backTapEnabled,
                screenGesturesEnabled = prefs[Keys.SCREEN_GESTURES_ENABLED] ?: defaultGesture.screenGesturesEnabled,
                backTapSensitivity = BackTapSensitivity.fromKey(prefs[Keys.BACK_TAP_SENSITIVITY]),
                backDoubleTapAction = prefs[Keys.ACTION_BACK_DOUBLE]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.backDoubleTapAction,
                backTripleTapAction = prefs[Keys.ACTION_BACK_TRIPLE]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.backTripleTapAction,
                twoFingerDownAction = prefs[Keys.ACTION_TWO_FINGER_DOWN]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.twoFingerDownAction,
                twoFingerUpAction = prefs[Keys.ACTION_TWO_FINGER_UP]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.twoFingerUpAction,
                strokeZAction = prefs[Keys.ACTION_STROKE_Z]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.strokeZAction,
                strokeVAction = prefs[Keys.ACTION_STROKE_V]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.strokeVAction,
                strokeOAction = prefs[Keys.ACTION_STROKE_O]?.let { GestureAction.fromKey(it) }
                    ?: defaultGesture.strokeOAction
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
            apiProfiles = allProfiles,
            routing = ScenarioRouting(
                advisorProfileId = prefs[Keys.ROUTING_ADVISOR] ?: ApiProfile.BUILTIN_GEMINI_ID,
                batchParseProfileId = prefs[Keys.ROUTING_BATCH] ?: ApiProfile.BUILTIN_GEMINI_ID,
                receiptOcrProfileId = prefs[Keys.ROUTING_RECEIPT] ?: ApiProfile.BUILTIN_GEMINI_ID,
                autoNotifyProfileId = prefs[Keys.ROUTING_NOTIFY] ?: ApiProfile.LOCAL_LLM_ID
            ),
            updateRepoSlug = prefs[Keys.UPDATE_REPO_SLUG]?.takeIf { it.isNotBlank() } ?: DEFAULT_UPDATE_REPO_SLUG,
            paydayStartDay = (prefs[Keys.PAYDAY_START_DAY] ?: 1).coerceIn(1, 28),
            budgetRolloverEnabled = prefs[Keys.BUDGET_ROLLOVER_ENABLED] ?: false
        )
    }

    suspend fun getPreferencesOnce(): UserPreferencesState = preferencesFlow.first()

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

    suspend fun setBackTapEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.BACK_TAP_ENABLED] = enabled }
    }

    suspend fun setScreenGesturesEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.SCREEN_GESTURES_ENABLED] = enabled }
    }

    suspend fun setBackTapSensitivity(sensitivity: BackTapSensitivity) {
        context.lumaDataStore.edit { it[Keys.BACK_TAP_SENSITIVITY] = sensitivity.name }
    }

    suspend fun setGestureBinding(trigger: GestureTrigger, action: GestureAction) {
        context.lumaDataStore.edit { prefs ->
            when (trigger) {
                GestureTrigger.BACK_DOUBLE_TAP -> prefs[Keys.ACTION_BACK_DOUBLE] = action.name
                GestureTrigger.BACK_TRIPLE_TAP -> prefs[Keys.ACTION_BACK_TRIPLE] = action.name
                GestureTrigger.TWO_FINGER_SWIPE_DOWN -> prefs[Keys.ACTION_TWO_FINGER_DOWN] = action.name
                GestureTrigger.TWO_FINGER_SWIPE_UP -> prefs[Keys.ACTION_TWO_FINGER_UP] = action.name
                GestureTrigger.STROKE_Z -> prefs[Keys.ACTION_STROKE_Z] = action.name
                GestureTrigger.STROKE_V -> prefs[Keys.ACTION_STROKE_V] = action.name
                GestureTrigger.STROKE_O -> prefs[Keys.ACTION_STROKE_O] = action.name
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
        val updated = profile.copy(encryptedApiKey = finalEncryptedKey, isBuiltIn = false)
        if (existingIdx >= 0) current[existingIdx] = updated else current.add(updated)
        persistCustomProfiles(current)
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
        context.lumaDataStore.edit { prefs ->
            if (prefs[Keys.ROUTING_ADVISOR] == profileId) prefs[Keys.ROUTING_ADVISOR] = ApiProfile.BUILTIN_GEMINI_ID
            if (prefs[Keys.ROUTING_BATCH] == profileId) prefs[Keys.ROUTING_BATCH] = ApiProfile.BUILTIN_GEMINI_ID
            if (prefs[Keys.ROUTING_RECEIPT] == profileId) prefs[Keys.ROUTING_RECEIPT] = ApiProfile.BUILTIN_GEMINI_ID
            if (prefs[Keys.ROUTING_NOTIFY] == profileId) prefs[Keys.ROUTING_NOTIFY] = ApiProfile.LOCAL_LLM_ID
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
            val trimmedDates = existingDates.sortedDescending().take(30)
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
                ApiProfile(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    engineType = AiEngineType.CUSTOM_CLOUD_API,
                    baseUrl = obj.getString("baseUrl"),
                    modelName = obj.getString("modelName"),
                    encryptedApiKey = obj.optString("encryptedApiKey", ""),
                    enableThinking = obj.optBoolean("enableThinking", false),
                    supportsVision = obj.optBoolean("supportsVision", false),
                    lastLatencyMs = if (obj.has("lastLatencyMs")) obj.optLong("lastLatencyMs") else null,
                    isBuiltIn = false
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse API profiles", e)
            emptyList()
        }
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

    companion object {
        private const val TAG = "LocalSecureStore"
        private const val KEY_ALIAS = "luma_ledger_api_secret_key"
        const val DEFAULT_UPDATE_REPO_SLUG = "yuelangmanle/LumaLedger"
    }
}
