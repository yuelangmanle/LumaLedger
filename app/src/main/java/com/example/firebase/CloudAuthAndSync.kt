package com.example.firebase

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.data.AccountEntity
import com.example.data.BudgetEntity
import com.example.data.LedgerEntity
import com.example.data.QuickTemplateEntity
import com.example.data.SavingsGoalEntity
import com.example.data.TransactionEntity
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun safeFirebaseAuth(context: Context? = null): FirebaseAuth? {
    return runCatching {
        if (context != null && !isFirebaseConfigured(context)) return null
        Firebase.auth
    }.getOrNull()
}

fun safeCurrentFirebaseUser(context: Context? = null): FirebaseUser? =
    safeFirebaseAuth(context)?.currentUser

private fun resolveOptionalStringResource(context: Context, name: String): String? {
    val resId = context.resources.getIdentifier(name, "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId).trim() }.getOrNull()?.takeIf { it.isNotBlank() }
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = safeCurrentFirebaseUser()

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

// --- Google Sign-In via Jetpack Credential Manager (Strictly One Option Per Request) ---

fun attemptSilentGoogleSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignedIn: () -> Unit,
    onNotSignedIn: () -> Unit
) {
    val auth = safeFirebaseAuth(context)
    if (auth == null) {
        onNotSignedIn()
        return
    }
    if (auth.currentUser != null) {
        onSignedIn()
        return
    }
    val clientId = resolveOptionalStringResource(context, "default_web_client_id")
    if (clientId == null) {
        onNotSignedIn()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onSignedIn()
            } else {
                onNotSignedIn()
            }
        } catch (_: Exception) {
            onNotSignedIn()
        }
    }
}

fun signInWithGoogleInteractive(
    activity: Activity,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
    onCancelled: () -> Unit = {}
) {
    val auth = safeFirebaseAuth(activity)
    if (auth == null) {
        onError("当前公开构建未内置 Firebase 云同步配置，请继续使用本地离线与 JSON/CSV 备份。")
        return
    }
    val clientId = resolveOptionalStringResource(activity, "default_web_client_id")
    if (clientId == null) {
        onError("当前安装包未包含 Google 登录凭证（default_web_client_id），可在本地完整离线使用。")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onSuccess()
            } else {
                onError("未识别的登录凭证类型")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onError(e.localizedMessage ?: "Google 登录失败")
        }
    }
}

fun signOutGoogle(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                safeFirebaseAuth()?.signOut()
                onSignOutComplete()
            }
        }
    }
}

// --- Type-Safe Cloud Models (@Keep + @IgnoreExtraProperties, NO `is`-prefix Booleans, NO `"id"` written) ---

@Keep
@IgnoreExtraProperties
data class CloudLedger(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val name: String = "",
    val accentHex: Long = 0xFF1C1C1E,
    val iconKey: String = "daily",
    val defaultCurrency: String = "CNY",
    val defaultLedger: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val name: String = "",
    val type: String = "WALLET",
    val balance: Double = 0.0,
    val accentHex: Long = 0xFF1C1C1E,
    val iconKey: String = "wallet",
    val liability: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudTransaction(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val ledgerId: Long = 1L,
    val accountId: Long = 1L,
    val targetAccountId: Long? = null,
    val type: String = "EXPENSE",
    val amountCny: Double = 0.0,
    val originalAmount: Double = 0.0,
    val currencyCode: String = "CNY",
    val exchangeRate: Double = 1.0,
    val categoryId: String = "other_exp",
    val note: String = "",
    val recordedAtMs: Long = 0L,
    val entrySource: String = "MANUAL",
    val reimburseStatus: String = "NONE",
    val splitAmount: Double = 0.0,
    val tagsCsv: String = "",
    val refundTargetTxId: Long? = null,
    val refundedAmountCny: Double = 0.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudSavingsGoal(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val title: String = "",
    val targetAmount: Double = 1000.0,
    val currentAmount: Double = 0.0,
    val accentHex: Long = 0xFF1C1C1E,
    val note: String = "",
    val achieved: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudBudget(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val ledgerId: Long = 1L,
    val monthKey: String = "2026-12",
    val categoryId: String = "ALL",
    val limitAmount: Double = 3000.0,
    val rolloverEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudQuickTemplate(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val title: String = "",
    val ledgerId: Long = 1L,
    val accountId: Long = 1L,
    val type: String = "EXPENSE",
    val amount: Double = 10.0,
    val currencyCode: String = "CNY",
    val categoryId: String = "food",
    val tagsCsv: String = "",
    val note: String = "",
    val useCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CloudSnapshotBundle(
    val ledgers: List<CloudLedger>,
    val accounts: List<CloudAccount>,
    val transactions: List<CloudTransaction>,
    val savingsGoals: List<CloudSavingsGoal>,
    val budgets: List<CloudBudget>,
    val quickTemplates: List<CloudQuickTemplate> = emptyList()
)

data class CloudSyncSummary(
    val ledgersSynced: Int,
    val accountsSynced: Int,
    val transactionsSynced: Int,
    val goalsSynced: Int,
    val budgetsSynced: Int,
    val templatesSynced: Int = 0
)

sealed interface CloudLiveStatus {
    data object LocalOnly : CloudLiveStatus
    data object Loading : CloudLiveStatus
    data class Connected(val remoteTxCount: Int) : CloudLiveStatus
    data class Error(val message: String) : CloudLiveStatus
}

/**
 * Optional Firestore cloud sync repository.
 * Strictly gated behind authenticated Google UID (never runs queries or listeners when signed out).
 * Always uses the provisioned named database ID from R.string.firestore_database_id.
 */
class CloudSyncRepository(private val db: FirebaseFirestore?) {

    constructor(context: Context) : this(
        runCatching {
            if (!isFirebaseConfigured(context)) null
            else {
                val dbId = resolveOptionalStringResource(context.applicationContext, "firestore_database_id")
                if (!dbId.isNullOrBlank()) FirebaseFirestore.getInstance(dbId)
                else FirebaseFirestore.getInstance()
            }
        }.getOrNull()
    )

    private val auth: FirebaseAuth?
        get() = safeFirebaseAuth()

    private fun requireFirestore(): FirebaseFirestore =
        db ?: throw IllegalStateException("当前安装包未配置 Firebase 云同步，可继续本地离线使用。")

    private fun requireUserId(): String {
        val uid = auth?.currentUser?.uid
        require(!uid.isNullOrBlank()) {
            "请先登录 Google 账号后再进行云端同步。"
        }
        return uid
    }

    fun observeRemoteTransactionCount(uid: String): Flow<CloudLiveStatus> = flow {
        val firestore = db
        if (firestore == null || uid.isBlank() || auth?.currentUser?.uid != uid) {
            emit(CloudLiveStatus.LocalOnly)
            return@flow
        }
        val path = "users/$uid/transactions"
        emit(CloudLiveStatus.Loading)
        emitAll(
            firestore.collection("users").document(uid).collection("transactions")
                .snapshots()
                .map<_, CloudLiveStatus> { snap -> CloudLiveStatus.Connected(snap.size()) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    val root = firestoreError ?: error
                    emit(CloudLiveStatus.Error(root.localizedMessage ?: "云端状态同步失败"))
                }
        )
    }

    suspend fun pushSnapshotToCloud(
        ledgers: List<LedgerEntity>,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        goals: List<SavingsGoalEntity>,
        budgets: List<BudgetEntity>,
        quickTemplates: List<QuickTemplateEntity> = emptyList()
    ): Result<CloudSyncSummary> {
        var currentPath = "users/unauthenticated"
        return try {
            val firestore = requireFirestore()
            val uid = requireUserId()
            val userDoc = firestore.collection("users").document(uid)

            for (l in ledgers) {
                val docId = "ledger_${l.id}"
                val ref = userDoc.collection("ledgers").document(docId)
                currentPath = ref.path
                val safeName = l.name.trim().ifBlank { "账本" }.take(40)
                val safeCurrency = sanitizeCurrency(l.defaultCurrency)
                val safeIcon = l.iconKey.ifBlank { "daily" }.take(32)
                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(
                        mapOf(
                            "name" to safeName,
                            "accentHex" to l.accentHex,
                            "iconKey" to safeIcon,
                            "defaultCurrency" to safeCurrency,
                            "defaultLedger" to l.isDefault,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "localId" to l.id,
                            "name" to safeName,
                            "accentHex" to l.accentHex,
                            "iconKey" to safeIcon,
                            "defaultCurrency" to safeCurrency,
                            "defaultLedger" to l.isDefault,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            for (a in accounts) {
                val docId = "account_${a.id}"
                val ref = userDoc.collection("accounts").document(docId)
                currentPath = ref.path
                val safeName = a.name.trim().ifBlank { "账户" }.take(40)
                val safeType = if (a.type in setOf("WALLET", "BANK", "CASH", "CREDIT")) a.type else "WALLET"
                val safeIcon = a.iconKey.ifBlank { "wallet" }.take(32)
                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(
                        mapOf(
                            "name" to safeName,
                            "type" to safeType,
                            "balance" to a.balance,
                            "accentHex" to a.accentHex,
                            "iconKey" to safeIcon,
                            "liability" to a.isLiability,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "localId" to a.id,
                            "name" to safeName,
                            "type" to safeType,
                            "balance" to a.balance,
                            "accentHex" to a.accentHex,
                            "iconKey" to safeIcon,
                            "liability" to a.isLiability,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            for (t in transactions) {
                val docId = "tx_${t.id}"
                val ref = userDoc.collection("transactions").document(docId)
                currentPath = ref.path
                val safeType = if (t.type in setOf("EXPENSE", "INCOME", "TRANSFER", "REFUND")) t.type else "EXPENSE"
                val safeCurrency = sanitizeCurrency(t.currencyCode)
                val safeReimburse = if (t.reimburseStatus in setOf("NONE", "PENDING_REIMBURSE", "REIMBURSED", "PENDING_AA", "AA_SETTLED")) {
                    t.reimburseStatus
                } else "NONE"
                val mutableFields = mutableMapOf<String, Any?>(
                    "ledgerId" to t.ledgerId.coerceAtLeast(1L),
                    "accountId" to t.accountId.coerceAtLeast(1L),
                    "targetAccountId" to t.targetAccountId?.takeIf { it > 0L },
                    "type" to safeType,
                    "amountCny" to t.amountCny.coerceAtLeast(0.0),
                    "originalAmount" to t.originalAmount.coerceAtLeast(0.0),
                    "currencyCode" to safeCurrency,
                    "exchangeRate" to t.exchangeRate.coerceAtLeast(0.0001),
                    "categoryId" to t.categoryId.ifBlank { "other_exp" }.take(40),
                    "note" to t.note.take(200),
                    "recordedAtMs" to t.timestamp.coerceAtLeast(1L),
                    "entrySource" to t.entrySource.ifBlank { "MANUAL" }.take(32),
                    "reimburseStatus" to safeReimburse,
                    "splitAmount" to t.splitAmount.coerceAtLeast(0.0),
                    "tagsCsv" to t.tagsCsv.take(160),
                    "refundTargetTxId" to t.refundTargetTxId?.takeIf { safeType == "REFUND" && it > 0L },
                    "refundedAmountCny" to t.refundedAmountCny.coerceAtLeast(0.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }

                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(mutableFields).await()
                } else {
                    val createFields = mutableFields.toMutableMap().apply {
                        put("userId", uid)
                        put("localId", t.id.coerceAtLeast(1L))
                        put("createdAt", FieldValue.serverTimestamp())
                    }
                    ref.set(createFields).await()
                }
            }

            for (g in goals) {
                val docId = "goal_${g.id}"
                val ref = userDoc.collection("savingsGoals").document(docId)
                currentPath = ref.path
                val safeTitle = g.title.trim().ifBlank { "储蓄心愿" }.take(60)
                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(
                        mapOf(
                            "title" to safeTitle,
                            "targetAmount" to g.targetAmount.coerceAtLeast(1.0),
                            "currentAmount" to g.currentAmount.coerceAtLeast(0.0),
                            "accentHex" to g.accentHex,
                            "note" to g.note.take(120),
                            "achieved" to g.achieved,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "localId" to g.id.coerceAtLeast(1L),
                            "title" to safeTitle,
                            "targetAmount" to g.targetAmount.coerceAtLeast(1.0),
                            "currentAmount" to g.currentAmount.coerceAtLeast(0.0),
                            "accentHex" to g.accentHex,
                            "note" to g.note.take(120),
                            "achieved" to g.achieved,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            for (b in budgets) {
                val docId = "budget_${b.id}"
                val ref = userDoc.collection("budgets").document(docId)
                currentPath = ref.path
                val safeMonth = if (Regex("^[0-9]{4}-[0-9]{2}$").matches(b.monthKey)) b.monthKey else "2026-12"
                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(
                        mapOf(
                            "ledgerId" to b.ledgerId.coerceAtLeast(1L),
                            "monthKey" to safeMonth,
                            "categoryId" to b.categoryId.ifBlank { "ALL" }.take(40),
                            "limitAmount" to b.limitAmount.coerceAtLeast(1.0),
                            "rolloverEnabled" to b.rolloverEnabled,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "localId" to b.id.coerceAtLeast(1L),
                            "ledgerId" to b.ledgerId.coerceAtLeast(1L),
                            "monthKey" to safeMonth,
                            "categoryId" to b.categoryId.ifBlank { "ALL" }.take(40),
                            "limitAmount" to b.limitAmount.coerceAtLeast(1.0),
                            "rolloverEnabled" to b.rolloverEnabled,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            for (qt in quickTemplates) {
                val docId = "template_${qt.id}"
                val ref = userDoc.collection("quickTemplates").document(docId)
                currentPath = ref.path
                val safeTitle = qt.title.trim().ifBlank { "常用模板" }.take(32)
                val safeType = if (qt.type == "INCOME") "INCOME" else "EXPENSE"
                val safeCurrency = sanitizeCurrency(qt.currencyCode)
                val exists = ref.get().await().exists()
                if (exists) {
                    ref.update(
                        mapOf(
                            "title" to safeTitle,
                            "ledgerId" to qt.ledgerId.coerceAtLeast(1L),
                            "accountId" to qt.accountId.coerceAtLeast(1L),
                            "type" to safeType,
                            "amount" to qt.amount.coerceAtLeast(0.01),
                            "currencyCode" to safeCurrency,
                            "categoryId" to qt.categoryId.ifBlank { "other_exp" }.take(40),
                            "tagsCsv" to qt.tagsCsv.take(160),
                            "note" to qt.note.take(120),
                            "useCount" to qt.useCount.coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "localId" to qt.id.coerceAtLeast(1L),
                            "title" to safeTitle,
                            "ledgerId" to qt.ledgerId.coerceAtLeast(1L),
                            "accountId" to qt.accountId.coerceAtLeast(1L),
                            "type" to safeType,
                            "amount" to qt.amount.coerceAtLeast(0.01),
                            "currencyCode" to safeCurrency,
                            "categoryId" to qt.categoryId.ifBlank { "other_exp" }.take(40),
                            "tagsCsv" to qt.tagsCsv.take(160),
                            "note" to qt.note.take(120),
                            "useCount" to qt.useCount.coerceAtLeast(0),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            Result.success(
                CloudSyncSummary(
                    ledgersSynced = ledgers.size,
                    accountsSynced = accounts.size,
                    transactionsSynced = transactions.size,
                    goalsSynced = goals.size,
                    budgetsSynced = budgets.size,
                    templatesSynced = quickTemplates.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pullSnapshotFromCloud(): Result<CloudSnapshotBundle> {
        var currentPath = "users/unauthenticated"
        return try {
            val firestore = requireFirestore()
            val uid = requireUserId()
            val userDoc = firestore.collection("users").document(uid)
            val behavior = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

            currentPath = "users/$uid/ledgers"
            val ledgers = userDoc.collection("ledgers").get().await()
                .toObjects(CloudLedger::class.java, behavior)

            currentPath = "users/$uid/accounts"
            val accounts = userDoc.collection("accounts").get().await()
                .toObjects(CloudAccount::class.java, behavior)

            currentPath = "users/$uid/transactions"
            val transactions = userDoc.collection("transactions").get().await()
                .toObjects(CloudTransaction::class.java, behavior)

            currentPath = "users/$uid/savingsGoals"
            val goals = userDoc.collection("savingsGoals").get().await()
                .toObjects(CloudSavingsGoal::class.java, behavior)

            currentPath = "users/$uid/budgets"
            val budgets = userDoc.collection("budgets").get().await()
                .toObjects(CloudBudget::class.java, behavior)

            currentPath = "users/$uid/quickTemplates"
            val templates = userDoc.collection("quickTemplates").get().await()
                .toObjects(CloudQuickTemplate::class.java, behavior)

            Result.success(CloudSnapshotBundle(ledgers, accounts, transactions, goals, budgets, templates))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    private fun sanitizeCurrency(code: String): String {
        val upper = code.uppercase()
        return if (upper in setOf("CNY", "USD", "JPY", "EUR", "HKD", "GBP")) upper else "CNY"
    }
}
