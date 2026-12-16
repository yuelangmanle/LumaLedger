package com.example.ai

import androidx.compose.runtime.Immutable
import com.example.data.FinanceCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.UUID
import kotlin.math.roundToLong

enum class RuleMatchMode(val displayName: String, val hint: String) {
    ANY_KEYWORD("包含任一词", "命中任意关键词即触发"),
    ALL_KEYWORDS("同时包含全部词", "所有关键词同时出现才触发"),
    EXACT("完全匹配", "去除空格后与关键词完全一致"),
    REGEX("安全正则", "自定义正则表达式匹配")
}

/**
 * User-editable deterministic local bookkeeping rule persisted in LocalSecureStore.
 * Evaluated by the compiled Aho-Corasick automaton in O(L) before any LLM call.
 */
@Immutable
data class CustomLocalRule(
    val id: String = UUID.randomUUID().toString().take(10),
    val name: String,
    val priority: Int = 100,
    val enabled: Boolean = true,
    val matchMode: RuleMatchMode = RuleMatchMode.ANY_KEYWORD,
    val keywords: List<String> = emptyList(),
    val excludeKeywords: List<String> = emptyList(),
    val targetType: String = "EXPENSE", // "EXPENSE", "INCOME", "TRANSFER"
    val targetCategoryId: String = "food",
    val targetAccountHint: String = "",
    val targetToAccountHint: String = "",
    val autoTags: List<String> = emptyList(),
    val hitCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
data class InternalTransferMatch(
    val fromAccountHint: String,
    val toAccountHint: String,
    val label: String
)

@Immutable
data class AaMathResult(
    val isAa: Boolean,
    val participantCount: Int,
    val perPersonMode: Boolean,
    val splitReceivable: Double
)

@Immutable
data class RuleClauseTrace(
    val rawClause: String,
    val matchedLayer: DraftMatchOrigin,
    val matchedRuleName: String,
    val dateLabel: String,
    val strippedQuantities: List<String>,
    val transferSummary: String,
    val aaSummary: String,
    val confidence: Float,
    val draft: ParsedTransactionDraft?
)

@Immutable
data class RuleTraceReport(
    val rawInput: String,
    val drafts: List<ParsedTransactionDraft>,
    val averageConfidence: Float,
    val shouldBypassAi: Boolean,
    val elapsedMicros: Long,
    val clauseTraces: List<RuleClauseTrace>
) {
    val elapsedLabel: String
        get() = if (elapsedMicros < 1000L) {
            "${(elapsedMicros / 1000.0).let { if (it < 0.1) "0.1" else String.format(java.util.Locale.US, "%.1f", it) }}ms"
        } else {
            String.format(java.util.Locale.US, "%.1fms", elapsedMicros / 1000.0)
        }
}

/**
 * High-performance compiled Aho-Corasick multi-pattern string matcher.
 * Matches hundreds or thousands of Chinese keywords in a single O(L + hits) pass with zero regex overhead.
 */
class AhoCorasickMatcher<T>(entries: List<Pair<String, T>>) {

    private class Node<T> {
        val children = HashMap<Char, Int>(4)
        var fail: Int = 0
        var outputs: MutableList<Pair<String, T>>? = null
    }

    private val nodes = ArrayList<Node<T>>().apply { add(Node()) }

    init {
        for ((rawPattern, payload) in entries) {
            val pat = rawPattern.trim().lowercase()
            if (pat.isEmpty()) continue
            var cur = 0
            for (ch in pat) {
                val next = nodes[cur].children[ch]
                cur = if (next != null) {
                    next
                } else {
                    val idx = nodes.size
                    nodes.add(Node())
                    nodes[cur].children[ch] = idx
                    idx
                }
            }
            val list = nodes[cur].outputs ?: ArrayList<Pair<String, T>>(2).also { nodes[cur].outputs = it }
            list.add(pat to payload)
        }

        // BFS to build failure links & propagate outputs
        val queue = ArrayDeque<Int>()
        for ((_, childIdx) in nodes[0].children) {
            nodes[childIdx].fail = 0
            queue.add(childIdx)
        }
        while (queue.isNotEmpty()) {
            val state = queue.removeFirst()
            for ((ch, nextState) in nodes[state].children) {
                var f = nodes[state].fail
                while (f != 0 && !nodes[f].children.containsKey(ch)) {
                    f = nodes[f].fail
                }
                val failTarget = nodes[f].children[ch] ?: 0
                nodes[nextState].fail = failTarget
                val failOutputs = nodes[failTarget].outputs
                if (!failOutputs.isNullOrEmpty()) {
                    val out = nodes[nextState].outputs ?: ArrayList<Pair<String, T>>(failOutputs.size).also {
                        nodes[nextState].outputs = it
                    }
                    out.addAll(failOutputs)
                }
                queue.add(nextState)
            }
        }
    }

    fun findAll(text: String): List<Pair<String, T>> {
        if (text.isEmpty() || nodes.size <= 1) return emptyList()
        val lower = text.lowercase()
        val hits = ArrayList<Pair<String, T>>()
        var state = 0
        for (i in lower.indices) {
            val ch = lower[i]
            while (state != 0 && !nodes[state].children.containsKey(ch)) {
                state = nodes[state].fail
            }
            state = nodes[state].children[ch] ?: 0
            val out = nodes[state].outputs
            if (out != null) {
                hits.addAll(out)
            }
        }
        return hits
    }
}

/**
 * Compiled, thread-safe local rule engine powering:
 * 1. Sub-millisecond keystroke-by-keystroke Live Preview in QuickEntrySheet
 * 2. Priority rule resolution: Custom Rules > Self-Learning Memory > Built-in Engine > LLM Escalation
 * 3. Internal Transfer & Credit Card Repayment detection (TRANSFER)
 * 4. Quantity stripping & N-Way AA splitting
 * 5. Safe ReDoS-guarded regex evaluation & JSON Rule Pack import/export
 */
object LocalRuleEngine {

    const val HIGH_CONFIDENCE_BYPASS_THRESHOLD = 0.82f
    private const val MAX_CUSTOM_RULES = 200
    private const val MAX_REGEX_LENGTH = 120

    private sealed class AutomatonPayload {
        data class CustomKeyword(val rule: CustomLocalRule, val keywordIndex: Int) : AutomatonPayload()
        data class CustomExclude(val ruleId: String) : AutomatonPayload()
        data class LearnedPattern(val rule: LearnedCorrectionRule) : AutomatonPayload()
    }

    private data class CompiledSnapshot(
        val customHash: Int,
        val learnedHash: Int,
        val automaton: AhoCorasickMatcher<AutomatonPayload>,
        val regexRules: List<Pair<CustomLocalRule, Regex>>,
        val exactRules: List<CustomLocalRule>
    )

    @Volatile
    private var cachedSnapshot: CompiledSnapshot? = null

    private const val TRACE_CACHE_MAX = 64
    private val traceCacheLock = Any()
    private val traceLruCache = object : LinkedHashMap<String, RuleTraceReport>(TRACE_CACHE_MAX + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RuleTraceReport>?): Boolean =
            size > TRACE_CACHE_MAX
    }

    private val WHITESPACE_REGEX = Regex("""\s+""")

    // Quantity phrases that MUST NOT be mistaken for monetary amounts (e.g. "买3瓶水花了9块" -> ¥9, NOT ¥3!)
    // Carefully guards single-char units against Chinese word prefixes like "136支付宝", "350人民币", "100天猫", "200回款".
    private val QUANTITY_PHRASE_REGEX = Regex(
        """(?<![¥￥$€£\d.])([0-9一二两三四五六七八九十百]+)\s*(?:瓶|杯|份|个|件|斤|两|公斤|克|kg|g|盒|袋|包|箱|碗|盘|串|支(?!付|出|行)|根|张|本(?!月|周|次|人)|双|套|只|条|颗|粒|把|台|部|次|趟|回(?!款|来|去|家)|天(?!猫)|晚|小时|分钟|公里|km|个人|人(?!民币)|位|名|同事|朋友)(?!\s*(?:块钱|元|块))""",
        RegexOption.IGNORE_CASE
    )

    // N-Way AA patterns
    private val AA_PARTICIPANTS_DIRECT_REGEX = Regex("""([0-9二两三四五六七八九十]+)\s*个?(?:人|位)\s*(?:一起|吃|喝|玩|去|聚餐|火锅|烧烤|打车|订|买|.{0,6})?\s*(?:AA|aa|平摊)""")
    private val AA_PARTICIPANTS_AFTER_REGEX = Regex("""(?:AA|aa|平摊)\s*([0-9二两三四五六七八九十]+)\s*个?(?:人|位)""")
    private val AA_COMPANIONS_REGEX = Regex("""(?:和|跟|同)\s*([0-9一二两三四五六七八九]+)\s*个?(?:朋友|同事|同学|室友|闺蜜|哥们|人).{0,10}(?:AA|aa|平摊)""")
    private val AA_PER_PERSON_REGEX = Regex("""(?:AA|aa|平摊).{0,4}(?:每人|人均|各出|各自|我出|我付一份)|(?:每人|人均)\s*(?:AA|aa)?\s*[¥￥]?\s*\d""")

    // Internal transfer & credit card repayment patterns (NEVER counted as expense/income!)
    private val ACCOUNT_TOKEN_GROUP = """(?:微信零钱|微信钱包|微信|零钱通|零钱|支付宝|余额宝|花呗|招行卡|招商银行|招商储蓄卡|招行|工行|工商银行|建行卡|建行|建设银行|农行|农业银行|中行|中国银行|交行|银行卡|储蓄卡|借记卡|工资卡|信用卡|白条|京东白条|月付|云闪付|数字人民币|现金)"""
    private val EXPLICIT_TRANSFER_FROM_TO_REGEX = Regex(
        """(?:从|用|把)?\s*($ACCOUNT_TOKEN_GROUP)\s*(?:转出|转账|转入|转|提现|充值|划转|挪|移|取现).{0,14}?(?:到|至|进|入|给)?\s*($ACCOUNT_TOKEN_GROUP)"""
    )
    private val EXPLICIT_TRANSFER_AMOUNT_MIDDLE_REGEX = Regex(
        """(?:从|用)?\s*($ACCOUNT_TOKEN_GROUP)\s*(?:转出|转账|转|提现|充值|划转)\s*[¥￥]?\s*\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?\s*(?:块钱|元|块)?\s*(?:到|至|进|入)\s*($ACCOUNT_TOKEN_GROUP)"""
    )
    private val CREDIT_REPAY_REGEX = Regex(
        """(?:($ACCOUNT_TOKEN_GROUP)\s*)?(?:还|还款|还清|偿还)\s*(信用卡|花呗|白条|京东白条|月付)(?:账单|欠款)?"""
    )
    private val CREDIT_REPAY_GIVEN_REGEX = Regex(
        """(?:($ACCOUNT_TOKEN_GROUP)\s*)?给\s*(信用卡|花呗|白条|京东白条|月付)\s*(?:还款|还账单|还钱)"""
    )
    private val WITHDRAW_SELF_REGEX = Regex(
        """($ACCOUNT_TOKEN_GROUP)\s*提现(?:\s*(?:到|至)\s*($ACCOUNT_TOKEN_GROUP))?"""
    )
    private val RECHARGE_SELF_REGEX = Regex(
        """(?:($ACCOUNT_TOKEN_GROUP)\s*)?(?:充值|存钱|存入|转入)\s*(?:到|至)?\s*(余额宝|零钱通|微信零钱|支付宝|储蓄卡|银行卡)"""
    )

    // ReDoS guard: reject nested quantifiers or excessively complex backtracking constructs
    private val REDOS_NESTED_QUANTIFIER_REGEX = Regex("""\([^)]*[+*?][^)]*\)\s*[+*{]""")

    fun isSafeCustomRegex(pattern: String): Boolean {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_REGEX_LENGTH) return false
        if (REDOS_NESTED_QUANTIFIER_REGEX.containsMatchIn(trimmed)) return false
        return runCatching { Regex(trimmed) }.isSuccess
    }

    /**
     * Built-in starter custom rules that users can toggle, edit, or delete in Rule Studio.
     */
    fun defaultStarterCustomRules(): List<CustomLocalRule> = listOf(
        CustomLocalRule(
            id = "starter_family_transfer_in",
            name = "家人转账自动记收入",
            priority = 120,
            enabled = true,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf("爸爸转", "老爸转", "妈妈转", "老妈转", "爸妈转", "家里打钱", "生活费到账"),
            excludeKeywords = listOf("给爸爸", "给妈妈", "给老爸", "给老妈", "给爸妈", "转给爸", "转给妈"),
            targetType = "INCOME",
            targetCategoryId = "allowance",
            autoTags = listOf("家人转账")
        ),
        CustomLocalRule(
            id = "starter_credit_repay",
            name = "还信用卡/花呗记内部划转",
            priority = 115,
            enabled = true,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf("还信用卡", "信用卡还款", "还花呗", "花呗还款", "还白条"),
            targetType = "TRANSFER",
            targetCategoryId = "transfer",
            targetAccountHint = "储蓄卡",
            targetToAccountHint = "信用卡",
            autoTags = listOf("还款")
        )
    )

    private fun getOrCompileSnapshot(
        customRules: List<CustomLocalRule>,
        learnedRules: List<LearnedCorrectionRule>
    ): CompiledSnapshot {
        val cHash = customRules.hashCode()
        val lHash = learnedRules.hashCode()
        val existing = cachedSnapshot
        if (existing != null && existing.customHash == cHash && existing.learnedHash == lHash) {
            return existing
        }

        val entries = ArrayList<Pair<String, AutomatonPayload>>(customRules.size * 3 + learnedRules.size)
        val regexRules = ArrayList<Pair<CustomLocalRule, Regex>>()
        val exactRules = ArrayList<CustomLocalRule>()

        for (rule in customRules) {
            if (!rule.enabled) continue
            rule.excludeKeywords.forEach { ex ->
                if (ex.isNotBlank()) entries.add(ex to AutomatonPayload.CustomExclude(rule.id))
            }
            when (rule.matchMode) {
                RuleMatchMode.ANY_KEYWORD, RuleMatchMode.ALL_KEYWORDS -> {
                    rule.keywords.forEachIndexed { idx, kw ->
                        if (kw.isNotBlank()) entries.add(kw to AutomatonPayload.CustomKeyword(rule, idx))
                    }
                }
                RuleMatchMode.EXACT -> {
                    if (rule.keywords.any { it.isNotBlank() }) exactRules.add(rule)
                }
                RuleMatchMode.REGEX -> {
                    val pat = rule.keywords.firstOrNull()?.trim().orEmpty()
                    if (isSafeCustomRegex(pat)) {
                        runCatching { Regex(pat, RegexOption.IGNORE_CASE) }.getOrNull()?.let { compiled ->
                            regexRules.add(rule to compiled)
                        }
                    }
                }
            }
        }

        for (learned in learnedRules) {
            if (UserLearningEngine.isLearnablePattern(learned.pattern)) {
                entries.add(learned.pattern to AutomatonPayload.LearnedPattern(learned))
            }
        }

        val snapshot = CompiledSnapshot(
            customHash = cHash,
            learnedHash = lHash,
            automaton = AhoCorasickMatcher(entries),
            regexRules = regexRules,
            exactRules = exactRules
        )
        cachedSnapshot = snapshot
        return snapshot
    }

    /**
     * Single-pass O(L) match lookup returning highest-priority (CustomLocalRule?, LearnedCorrectionRule?).
     */
    fun matchRulesForClause(
        clause: String,
        customRules: List<CustomLocalRule>,
        learnedRules: List<LearnedCorrectionRule>
    ): Pair<CustomLocalRule?, LearnedCorrectionRule?> {
        if (clause.isBlank() || (customRules.isEmpty() && learnedRules.isEmpty())) return null to null
        val snapshot = getOrCompileSnapshot(customRules, learnedRules)
        val hits = snapshot.automaton.findAll(clause)

        val excludedIds = HashSet<String>()
        val matchedKeywordsByRule = HashMap<String, MutableSet<Int>>()
        val candidateCustom = HashMap<String, CustomLocalRule>()
        var bestLearned: LearnedCorrectionRule? = null

        for ((_, payload) in hits) {
            when (payload) {
                is AutomatonPayload.CustomExclude -> excludedIds.add(payload.ruleId)
                is AutomatonPayload.CustomKeyword -> {
                    val r = payload.rule
                    candidateCustom[r.id] = r
                    matchedKeywordsByRule.getOrPut(r.id) { HashSet() }.add(payload.keywordIndex)
                }
                is AutomatonPayload.LearnedPattern -> {
                    val cand = payload.rule
                    if (bestLearned == null ||
                        cand.pattern.length > bestLearned.pattern.length ||
                        (cand.pattern.length == bestLearned.pattern.length && cand.hitCount > bestLearned.hitCount)
                    ) {
                        bestLearned = cand
                    }
                }
            }
        }

        // Validate ANY_KEYWORD vs ALL_KEYWORDS + exclusions
        val validCustoms = ArrayList<CustomLocalRule>()
        for ((ruleId, rule) in candidateCustom) {
            if (ruleId in excludedIds) continue
            val hitIndices = matchedKeywordsByRule[ruleId].orEmpty()
            val valid = when (rule.matchMode) {
                RuleMatchMode.ANY_KEYWORD -> hitIndices.isNotEmpty()
                RuleMatchMode.ALL_KEYWORDS -> {
                    val nonBlankCount = rule.keywords.count { it.isNotBlank() }
                    nonBlankCount > 0 && hitIndices.size >= nonBlankCount
                }
                else -> false
            }
            if (valid) validCustoms.add(rule)
        }

        // Exact rules (using precompiled WHITESPACE_REGEX — zero hot-path regex compilation)
        val normalizedCompact = WHITESPACE_REGEX.replace(clause, "").lowercase()
        for (rule in snapshot.exactRules) {
            if (rule.id in excludedIds) continue
            if (rule.keywords.any { WHITESPACE_REGEX.replace(it, "").equals(normalizedCompact, ignoreCase = true) }) {
                validCustoms.add(rule)
            }
        }

        // Regex rules (ReDoS-guarded)
        for ((rule, regex) in snapshot.regexRules) {
            if (rule.id in excludedIds) continue
            if (regex.containsMatchIn(clause)) {
                validCustoms.add(rule)
            }
        }

        val bestCustom = validCustoms.maxWithOrNull(
            compareBy<CustomLocalRule> { it.priority }
                .thenBy { it.keywords.maxOfOrNull { k -> k.length } ?: 0 }
                .thenBy { it.hitCount }
        )
        return bestCustom to bestLearned
    }

    /**
     * Strips quantity phrases (e.g., "3瓶", "两杯", "3人") before amount extraction
     * so quantities are never misread as monetary values.
     */
    fun stripQuantitiesForAmount(text: String): Pair<String, List<String>> {
        val strippedList = ArrayList<String>()
        val cleaned = QUANTITY_PHRASE_REGEX.replace(text) { m ->
            strippedList.add(m.value)
            " "
        }
        return cleaned to strippedList
    }

    /**
     * Detects internal transfers & credit card repayments so they book as `TRANSFER`
     * (debiting source account and crediting destination account without inflating expense/income).
     */
    fun detectInternalTransfer(clause: String): InternalTransferMatch? {
        if (clause.isBlank()) return null

        // 1. Credit card / Huabei / Baitiao repayment: "储蓄卡还信用卡2000", "还花呗860", "招行卡给花呗还款2000"
        (CREDIT_REPAY_REGEX.find(clause) ?: CREDIT_REPAY_GIVEN_REGEX.find(clause))?.let { m ->
            val src = normalizeAccountToken(m.groupValues[1]).ifBlank { "储蓄卡" }
            val dst = normalizeAccountToken(m.groupValues[2]).ifBlank { "信用卡" }
            if (src != dst) {
                return InternalTransferMatch(src, dst, "还${m.groupValues[2]}")
            }
        }

        // 2. Explicit "从微信转500到招行" (amount in middle)
        EXPLICIT_TRANSFER_AMOUNT_MIDDLE_REGEX.find(clause)?.let { m ->
            val src = normalizeAccountToken(m.groupValues[1])
            val dst = normalizeAccountToken(m.groupValues[2])
            if (src.isNotBlank() && dst.isNotBlank() && src != dst) {
                return InternalTransferMatch(src, dst, "$src→$dst")
            }
        }

        // 3. Explicit "微信提现到招行500", "支付宝转微信300"
        EXPLICIT_TRANSFER_FROM_TO_REGEX.find(clause)?.let { m ->
            val src = normalizeAccountToken(m.groupValues[1])
            val dst = normalizeAccountToken(m.groupValues[2])
            if (src.isNotBlank() && dst.isNotBlank() && src != dst) {
                return InternalTransferMatch(src, dst, "$src→$dst")
            }
        }

        // 4. Self withdrawal: "微信提现500" -> 微信 -> 储蓄卡
        WITHDRAW_SELF_REGEX.find(clause)?.let { m ->
            val src = normalizeAccountToken(m.groupValues[1])
            val dst = normalizeAccountToken(m.groupValues[2]).ifBlank { if (src == "储蓄卡") "现金" else "储蓄卡" }
            if (src.isNotBlank() && src != dst) {
                return InternalTransferMatch(src, dst, "${m.groupValues[1]}提现")
            }
        }

        // 5. Self recharge / Yu'ebao / Lingqiantong: "银行卡充值到微信500"
        RECHARGE_SELF_REGEX.find(clause)?.let { m ->
            val dst = normalizeAccountToken(m.groupValues[2])
            val src = normalizeAccountToken(m.groupValues[1]).ifBlank { if (dst == "储蓄卡") "微信" else "储蓄卡" }
            if (dst.isNotBlank() && src != dst) {
                return InternalTransferMatch(src, dst, "$src→$dst")
            }
        }

        return null
    }

    /**
     * Accurately computes N-way AA split amounts.
     * - "3人AA180" -> total=180, participantCount=3, splitReceivable=120.0 (my share 60, collect 120)
     * - "和两个同事吃火锅AA我付了150" -> participantCount=3, splitReceivable=100.0
     * - "AA每人50" -> perPersonMode=true, amount=50, splitReceivable=0.0
     */
    fun parseAaDetails(clause: String, totalAmount: Double): AaMathResult {
        val isAa = clause.contains("AA", ignoreCase = true) || clause.contains("平摊") || clause.contains("均摊")
        if (!isAa) return AaMathResult(false, 0, false, 0.0)

        if (AA_PER_PERSON_REGEX.containsMatchIn(clause)) {
            return AaMathResult(isAa = true, participantCount = 0, perPersonMode = true, splitReceivable = 0.0)
        }

        var count = 0
        AA_PARTICIPANTS_DIRECT_REGEX.find(clause)?.let { m ->
            count = parseSmallCnOrArabic(m.groupValues[1]) ?: 0
        }
        if (count < 2) {
            AA_PARTICIPANTS_AFTER_REGEX.find(clause)?.let { m ->
                count = parseSmallCnOrArabic(m.groupValues[1]) ?: 0
            }
        }
        if (count < 2) {
            AA_COMPANIONS_REGEX.find(clause)?.let { m ->
                val companions = parseSmallCnOrArabic(m.groupValues[1]) ?: 0
                if (companions >= 1) count = companions + 1
            }
        }
        val effectiveCount = if (count in 2..30) count else 2
        val myShare = ((totalAmount / effectiveCount.toDouble()) * 100.0).roundToLong() / 100.0
        val receivable = ((totalAmount - myShare) * 100.0).roundToLong() / 100.0
        return AaMathResult(
            isAa = true,
            participantCount = effectiveCount,
            perPersonMode = false,
            splitReceivable = receivable.coerceAtLeast(0.0)
        )
    }

    /**
     * Full diagnostic trace evaluation used by the Live Rule Sandbox and Live Preview Bar.
     */
    fun evaluateWithTrace(
        rawInput: String,
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): RuleTraceReport {
        val minuteBucket = nowMillis / 60_000L
        val cacheKey = "${rawInput.hashCode()}|${rawInput.length}|${customRules.hashCode()}|${learnedRules.hashCode()}|${knownAccountNames.hashCode()}|${knownTags.hashCode()}|$minuteBucket"
        val startNs = System.nanoTime()
        synchronized(traceCacheLock) { traceLruCache[cacheKey] }?.let { cached ->
            if (cached.rawInput == rawInput) {
                val hitMicros = ((System.nanoTime() - startNs) / 1000L).coerceAtLeast(1L)
                return cached.copy(elapsedMicros = hitMicros)
            }
        }

        val (drafts, avgConf, traces) = LocalNlpParser.parseBatchWithTrace(
            rawInput = rawInput,
            customRules = customRules,
            learnedRules = learnedRules,
            nowMillis = nowMillis,
            knownAccountNames = knownAccountNames,
            knownTags = knownTags
        )
        val elapsedMicros = ((System.nanoTime() - startNs) / 1000L).coerceAtLeast(1L)
        val shouldBypass = drafts.isNotEmpty() && avgConf >= HIGH_CONFIDENCE_BYPASS_THRESHOLD
        return RuleTraceReport(
            rawInput = rawInput,
            drafts = drafts,
            averageConfidence = avgConf,
            shouldBypassAi = shouldBypass,
            elapsedMicros = elapsedMicros,
            clauseTraces = traces
        ).also { report ->
            synchronized(traceCacheLock) {
                traceLruCache[cacheKey] = report
            }
        }
    }

    /**
     * Converts a learned memory entry into a permanent editable CustomLocalRule.
     */
    fun promoteLearnedToCustomRule(learned: LearnedCorrectionRule): CustomLocalRule {
        val catName = FinanceCatalog.findCategory(learned.preferredCategoryId).name
        return CustomLocalRule(
            name = "「${learned.pattern}」→ $catName",
            priority = 110,
            enabled = true,
            matchMode = RuleMatchMode.ANY_KEYWORD,
            keywords = listOf(learned.pattern),
            targetType = learned.preferredType,
            targetCategoryId = learned.preferredCategoryId,
            targetAccountHint = learned.preferredAccountHint,
            autoTags = learned.preferredTags,
            hitCount = learned.hitCount
        )
    }

    fun normalizeAccountToken(token: String): String {
        val t = token.trim()
        if (t.isBlank()) return ""
        return when {
            t.contains("微信") || t.contains("零钱") -> "微信"
            t.contains("花呗") || t.contains("支付宝") || t.contains("余额宝") -> "支付宝"
            t.contains("信用卡") || t.contains("白条") || t.contains("月付") -> "信用卡"
            t.contains("现金") -> "现金"
            else -> "储蓄卡"
        }
    }

    private fun parseSmallCnOrArabic(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        return when (raw) {
            "一" -> 1
            "二", "两" -> 2
            "三" -> 3
            "四" -> 4
            "五" -> 5
            "六" -> 6
            "七" -> 7
            "八" -> 8
            "九" -> 9
            "十" -> 10
            else -> null
        }
    }

    // --- JSON Persistence & Portable Rule Pack Export/Import ---

    fun serializeCustomRules(rules: List<CustomLocalRule>): String {
        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("source", "LumaLedgerRulePack")
            val arr = JSONArray()
            rules.take(MAX_CUSTOM_RULES).forEach { r ->
                arr.put(JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("priority", r.priority)
                    put("enabled", r.enabled)
                    put("matchMode", r.matchMode.name)
                    put("keywords", JSONArray(r.keywords))
                    put("excludeKeywords", JSONArray(r.excludeKeywords))
                    put("targetType", r.targetType)
                    put("targetCategoryId", r.targetCategoryId)
                    put("targetAccountHint", r.targetAccountHint)
                    put("targetToAccountHint", r.targetToAccountHint)
                    put("autoTags", JSONArray(r.autoTags))
                    put("hitCount", r.hitCount)
                    put("updatedAt", r.updatedAt)
                })
            }
            put("rules", arr)
        }
        return root.toString(2)
    }

    fun deserializeCustomRules(json: String?): List<CustomLocalRule> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val trimmed = json.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("rules") ?: return emptyList()
            }
            (0 until arr.length().coerceAtMost(MAX_CUSTOM_RULES)).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = obj.optString("name").trim().take(32)
                val keywords = parseStringArray(obj.optJSONArray("keywords")).take(20)
                if (name.isBlank() || keywords.isEmpty()) return@mapNotNull null
                val mode = runCatching { RuleMatchMode.valueOf(obj.optString("matchMode", "ANY_KEYWORD")) }
                    .getOrDefault(RuleMatchMode.ANY_KEYWORD)
                if (mode == RuleMatchMode.REGEX && !isSafeCustomRegex(keywords.first())) {
                    return@mapNotNull null
                }
                val rawType = obj.optString("targetType", "EXPENSE").uppercase()
                val safeType = if (rawType in setOf("EXPENSE", "INCOME", "TRANSFER")) rawType else "EXPENSE"
                CustomLocalRule(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString().take(10) },
                    name = name,
                    priority = obj.optInt("priority", 100).coerceIn(1, 999),
                    enabled = obj.optBoolean("enabled", true),
                    matchMode = mode,
                    keywords = keywords,
                    excludeKeywords = parseStringArray(obj.optJSONArray("excludeKeywords")).take(12),
                    targetType = safeType,
                    targetCategoryId = obj.optString("targetCategoryId", if (safeType == "TRANSFER") "transfer" else "other_exp"),
                    targetAccountHint = obj.optString("targetAccountHint", "").take(16),
                    targetToAccountHint = obj.optString("targetToAccountHint", "").take(16),
                    autoTags = parseStringArray(obj.optJSONArray("autoTags")).take(5),
                    hitCount = obj.optInt("hitCount", 0).coerceAtLeast(0),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val clean = arr.optString(i, "").trim().removePrefix("#")
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }
    }
}
