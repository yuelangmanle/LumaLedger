package com.example.ai

import androidx.compose.runtime.Immutable
import com.example.data.FinanceCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Self-learning user correction rule persisted across app restarts.
 * Enables "越用越好用" (the more you use & correct LumaLedger, the smarter both
 * the 0ms local rule parser and the local/cloud AI models become — including custom tags!).
 */
@Immutable
data class LearnedCorrectionRule(
    val id: String = UUID.randomUUID().toString().take(10),
    val pattern: String,          // Normalized merchant/keyword/phrase (e.g. "黄焖鸡", "爸爸转", "霸王茶姬")
    val preferredType: String,    // "EXPENSE" or "INCOME"
    val preferredCategoryId: String,
    val preferredAccountHint: String = "",
    val preferredTags: List<String> = emptyList(),
    val hitCount: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val patternKey: String get() = pattern
}

/**
 * Deterministic Post-AI Guard + Self-Learning Personalization Engine.
 *
 * 1. Learns automatically whenever a user edits a parsed draft (type, category, or tags) or edits a saved transaction.
 * 2. Applies learned rules immediately in O(n) (<1ms) to text, OCR receipt parsing, and auto-tagging.
 * 3. Generates concise few-shot prompt hints (including tags) for local/cloud LLMs.
 * 4. Enforces hard Chinese directional semantics (e.g. "爸爸转了200块给我" MUST be INCOME, "给爸爸转200" MUST be EXPENSE).
 */
object UserLearningEngine {

    private const val MAX_RULES = 200

    private val AMOUNT_STRIP_REGEX = Regex("""[¥￥$€£]?\s*\d+(?:\.\d{1,2})?\s*(?:块钱|元|块|毛|角|分)?""")
    private val PUNCT_REGEX = Regex("""[，,。！!？?：:；;、（）()\[\]【】·\s]+""")
    private val RELATION_REGEX = Regex("""(爸爸|妈妈|老爸|老妈|爸|妈|家人|对象|朋友|同事|老板|公司)""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private val NOISE_TOKENS = listOf(
        "今天", "昨天", "前天", "刚才", "刚刚", "早上", "上午", "中午", "下午", "晚上", "昨晚", "今晚",
        "花了", "花", "买了", "买", "吃了", "吃", "喝了", "喝", "付了", "支付", "付款", "消费", "支出",
        "收入", "其他", "其他支出", "其他收入", "微信支付", "微信零钱", "微信", "支付宝", "美团月付", "抖音月付",
        "抖音支付", "多多支付", "云闪付", "储蓄卡", "信用卡", "银行卡", "花呗", "白条", "零钱通", "零钱",
        "余额宝", "现金", "不记账户", "通知捕获", "自动记账", "扫码付款", "二维码付款",
        "一块", "块钱", "元", "块", "人民币", "小票截图", "请补充金额"
    ).sortedByDescending { it.length }

    /**
     * Generic payment channels, platforms, and meal/verb words that MUST NEVER become self-learning
     * pattern keys — otherwise correcting a single "微信支付" bill to "洗衣服" would hijack every
     * subsequent WeChat payment or sentence containing "支付"!
     */
    private val GENERIC_UNLEARNABLE_PATTERNS: Set<String> = setOf(
        "支付", "付款", "收款", "转账", "消费", "支出", "收入", "扣款", "扣费", "实付", "付款成功", "支付成功",
        "微信", "微信支付", "微信零钱", "支付宝", "支付宝支付", "花呗", "白条", "京东白条", "余额宝", "零钱", "零钱通",
        "美团月付", "抖音月付", "抖音支付", "多多支付", "云闪付", "数字人民币", "银行卡", "储蓄卡", "信用卡", "现金",
        "刷卡", "扫码", "账单", "订单", "商户", "平台商户", "通知捕获", "不记账户",
        "拼多多", "淘宝", "天猫", "京东", "抖音", "抖音商城", "美团", "美团外卖", "饿了么", "小红书", "得物", "闲鱼",
        "网购", "购物", "买东西", "吃饭", "早饭", "早餐", "午饭", "午餐", "中饭", "晚饭", "晚餐", "夜宵", "宵夜",
        "外卖", "点外卖", "买了", "花了", "吃了", "喝了", "其他", "其他支出", "其他收入"
    )

    fun isLearnablePattern(pattern: String): Boolean {
        val clean = pattern.trim().lowercase()
        if (clean.length < 2) return false
        if (GENERIC_UNLEARNABLE_PATTERNS.any { it.equals(clean, ignoreCase = true) }) return false
        if (clean.all { it.isDigit() || it == '.' || it == ',' }) return false
        return true
    }

    // Hard Chinese directional INCOME patterns that small 1B-2B models often get wrong
    // Covers "爸爸转了200块给我", "微信收入200", "支付宝收到50", "银行卡入账1000", "转入500"
    private val STRONG_INCOMING_TRANSFER_REGEX = Regex(
        """(?:转了?|打了?|发了?|给了?|汇了?|退了?|还了?|补了?|塞了?).{0,16}(?:给我|到我|我账户|我卡里|我微信|我支付宝|过来了)|(?:爸|爸爸|妈|妈妈|老爸|老妈|爸妈|家长|家人|老婆|老公|对象|朋友|同事|老板|公司|客户|奶奶|爷爷|姐姐|哥哥|弟弟|妹妹).{0,6}(?:给|转|打|发|汇|塞)了?.{0,14}(?:我|生活费|零花钱|红包|钱|块|元|\d)|收到.{0,12}(?:转账|转款|红包|钱|生活费|报销|工资|货款|退款|款项|\d)|(?:给我|打给我|转给我|发给我|还给我|退给我)|(?:微信|支付宝|零钱|余额宝|花呗|银行卡|储蓄卡|信用卡|招行|工行|建行|农行|中行|交行|现金|账户)?.{0,3}(?:收入|收款|收到|进账|转入|入账|到账|赚了)\s*[¥￥]?\s*\d"""
    )

    private val STRONG_OUTGOING_TRANSFER_REGEX = Regex(
        """(?:我|自己).{0,4}(?:转给|打给|发给|付给|还给|借给|孝敬)|(?:转给|打给|发给|付给|还给|借给)(?!我)[\u4e00-\u9fa5A-Za-z]{1,6}|给(?!我)(?:爸爸|妈妈|老爸|老妈|爸妈|爸|妈|家人|对象|老婆|老公|朋友|同事|房东|老板|姐姐|哥哥|弟弟|妹妹).{0,4}(?:转|打|发|付|汇|还|借)|(?:微信|支付宝|零钱|余额宝|花呗|银行卡|储蓄卡|信用卡|招行|工行|建行|农行|中行|交行|现金|账户)?.{0,3}(?:转出|支出|花了|花出去|消费了?|扣款|扣费|付了|支付了?)\s*[¥￥]?\s*\d"""
    )

    /**
     * Extracts the cleanest high-signal keyword pattern from a note/clause for self-learning memory.
     */
    fun extractPatternKey(rawText: String): String {
        val cleaned = SmartTaggingEngine.stripExplicitTagTokens(rawText)
            .replace(AMOUNT_STRIP_REGEX, " ")
            .replace(PUNCT_REGEX, " ")
            .trim()

        if (cleaned.isBlank()) return ""

        // Keep directional transfer phrases intact so "爸爸转给我" learns cleanly
        if (STRONG_INCOMING_TRANSFER_REGEX.containsMatchIn(rawText)) {
            val relation = RELATION_REGEX.find(rawText)?.value
            if (!relation.isNullOrBlank()) return "${relation}转给我"
        }

        // Split into tokens and remove generic time/verb/payment stop words (pre-sorted by descending length)
        var candidate = cleaned
        for (stop in NOISE_TOKENS) {
            if (candidate.contains(stop, ignoreCase = true)) {
                candidate = candidate.replace(stop, " ", ignoreCase = true)
            }
        }
        val compact = candidate.replace(WHITESPACE_REGEX, "").trim()
        if (!isLearnablePattern(compact)) return ""
        return compact.take(14)
    }

    /**
     * Upserts a learned rule into the user's memory list, boosting hitCount if pattern already exists.
     */
    fun upsertRule(
        existing: List<LearnedCorrectionRule>,
        sourceText: String,
        correctedType: String,
        correctedCategoryId: String,
        correctedAccountHint: String = "",
        correctedTags: List<String> = emptyList()
    ): List<LearnedCorrectionRule> {
        val key = extractPatternKey(sourceText)
        if (!isLearnablePattern(key)) return existing
        val normalizedType = if (correctedType.equals("INCOME", true)) "INCOME" else "EXPENSE"
        val cleanTags = correctedTags.map { it.trim().removePrefix("#").take(14) }.filter { it.isNotBlank() }.distinct().take(5)
        val now = System.currentTimeMillis()

        val mutable = existing.toMutableList()
        val idx = mutable.indexOfFirst { it.pattern.equals(key, ignoreCase = true) }
        if (idx >= 0) {
            val prev = mutable[idx]
            mutable[idx] = prev.copy(
                preferredType = normalizedType,
                preferredCategoryId = correctedCategoryId,
                preferredAccountHint = correctedAccountHint.ifBlank { prev.preferredAccountHint },
                preferredTags = if (cleanTags.isNotEmpty()) cleanTags else prev.preferredTags,
                hitCount = prev.hitCount + 1,
                updatedAt = now
            )
        } else {
            mutable.add(
                0,
                LearnedCorrectionRule(
                    pattern = key,
                    preferredType = normalizedType,
                    preferredCategoryId = correctedCategoryId,
                    preferredAccountHint = correctedAccountHint,
                    preferredTags = cleanTags,
                    hitCount = 1,
                    updatedAt = now
                )
            )
        }
        return mutable
            .sortedWith(compareByDescending<LearnedCorrectionRule> { it.hitCount }.thenByDescending { it.updatedAt })
            .take(MAX_RULES)
    }

    /**
     * Finds the best matching learned rule for an input clause or merchant string.
     */
    fun findBestMatch(text: String, rules: List<LearnedCorrectionRule>): LearnedCorrectionRule? {
        if (text.isBlank() || rules.isEmpty()) return null
        val lower = text.lowercase()
        return rules
            .filter { rule -> isLearnablePattern(rule.pattern) && lower.contains(rule.pattern.lowercase()) }
            .maxWithOrNull(compareBy<LearnedCorrectionRule> { it.pattern.length }.thenBy { it.hitCount })
    }

    /**
     * Detects clear Chinese directional income vs expense polarity from raw user text.
     * Returns "INCOME", "EXPENSE", or null if genuinely ambiguous.
     */
    fun detectStrongDirectionalType(rawText: String): String? {
        if (rawText.isBlank()) return null
        if (rawText.contains("待报销") || rawText.contains("需要报销") || rawText.contains("垫付")) {
            return "EXPENSE"
        }
        // Check outgoing first when phrasing like "给妈妈转500" / "微信花了35" appears
        if (STRONG_OUTGOING_TRANSFER_REGEX.containsMatchIn(rawText)) {
            return "EXPENSE"
        }
        if (STRONG_INCOMING_TRANSFER_REGEX.containsMatchIn(rawText)) {
            return "INCOME"
        }
        return null
    }

    /**
     * Post-processes any draft (from rules, OCR, local LLM, or cloud LLM) using:
     * 1. User's personal learned correction rules (highest priority, including preferredTags!)
     * 2. Hard Chinese directional income/expense guard
     * 3. Category validation against built-in + user custom categories
     * 4. Deterministic SmartTaggingEngine enrichment (including explicit #hashtags & knownUserTags)
     */
    fun applyGuardAndPersonalMemory(
        draft: ParsedTransactionDraft,
        rawClause: String,
        learnedRules: List<LearnedCorrectionRule>,
        customRules: List<CustomLocalRule> = emptyList(),
        knownUserTags: List<String> = emptyList()
    ): ParsedTransactionDraft {
        val contextText = "$rawClause ${draft.note}".trim()
        var resolvedType = draft.type
        var resolvedCatId = draft.categoryId
        var resolvedAccount = draft.accountHint
        var resolvedToAccount = draft.toAccountHint
        var resolvedOrigin = draft.matchOrigin
        var resolvedRuleName = draft.matchedRuleName
        var extraRuleTags: List<String> = emptyList()

        // 0. Check compiled Aho-Corasick Custom Rules > Learned Memory
        val (customHit, learnedHit) = LocalRuleEngine.matchRulesForClause(contextText, customRules, learnedRules)
        val learned = learnedHit ?: findBestMatch(contextText, learnedRules)

        // 1. Check hard internal transfer / credit card repayment first unless overridden by a custom rule
        val internalTransfer = if (customHit == null && resolvedType != "TRANSFER" && resolvedType != "REFUND") {
            LocalRuleEngine.detectInternalTransfer(rawClause)
        } else null

        if (customHit != null) {
            resolvedType = customHit.targetType
            resolvedCatId = if (resolvedType == "TRANSFER") "transfer" else customHit.targetCategoryId
            if (customHit.targetAccountHint.isNotBlank()) resolvedAccount = customHit.targetAccountHint
            if (customHit.targetToAccountHint.isNotBlank()) resolvedToAccount = customHit.targetToAccountHint
            extraRuleTags = customHit.autoTags
            resolvedOrigin = DraftMatchOrigin.CUSTOM_RULE
            resolvedRuleName = customHit.name
        } else if (internalTransfer != null) {
            resolvedType = "TRANSFER"
            resolvedCatId = "transfer"
            resolvedAccount = internalTransfer.fromAccountHint
            resolvedToAccount = internalTransfer.toAccountHint
            resolvedOrigin = DraftMatchOrigin.BUILTIN_RULE
            resolvedRuleName = "内部划转：${internalTransfer.label}"
        } else if (resolvedType == "TRANSFER") {
            resolvedCatId = "transfer"
        } else if (resolvedType == "REFUND") {
            // Preserve explicit REFUND drafts with matching expense/refund category
            val catObj = FinanceCatalog.findCategoryOrNull(resolvedCatId)
            if (catObj == null) {
                resolvedCatId = FinanceCatalog.guessCategory(contextText, "EXPENSE").id
            }
        } else if (learned != null) {
            resolvedType = learned.preferredType
            resolvedCatId = learned.preferredCategoryId
            if (resolvedAccount.isBlank() && learned.preferredAccountHint.isNotBlank()) {
                resolvedAccount = learned.preferredAccountHint
            }
            resolvedOrigin = DraftMatchOrigin.LEARNED_MEMORY
            resolvedRuleName = "自学习「${learned.pattern}」"
        } else {
            // 2. Apply hard Chinese directional polarity guard
            val strongDirection = detectStrongDirectionalType(rawClause)
            if (strongDirection != null && strongDirection != resolvedType) {
                resolvedType = strongDirection
                resolvedCatId = FinanceCatalog.guessCategory(contextText, resolvedType).id
            } else if (resolvedCatId == "other_exp" || resolvedCatId == "other_inc") {
                val better = FinanceCatalog.guessCategory(contextText, resolvedType)
                if (better.id != resolvedCatId) {
                    resolvedCatId = better.id
                }
            }
        }

        // 3. Ensure category matches resolvedType & exists in built-in or custom catalog
        when (resolvedType) {
            "TRANSFER" -> resolvedCatId = "transfer"
            "REFUND" -> {
                if (FinanceCatalog.findCategoryOrNull(resolvedCatId) == null) {
                    resolvedCatId = FinanceCatalog.guessCategory(contextText, "EXPENSE").id
                }
            }
            else -> {
                val catObj = FinanceCatalog.findCategoryOrNull(resolvedCatId)
                if (catObj == null || catObj.type != resolvedType) {
                    resolvedCatId = FinanceCatalog.guessCategory(contextText, resolvedType).id
                }
            }
        }

        // 4. Backfill relative date if AI omitted timestampMillis
        val dateRes = if (draft.timestampMillis == null) ChineseDateParser.parse(rawClause) else null
        val resolvedTs = draft.timestampMillis ?: dateRes?.timestampMillis
        val resolvedDateLabel = draft.dateLabel.ifBlank { dateRes?.label.orEmpty() }

        // 5. Enrich with precision smart tags + explicit #hashtags + custom rule tags + learned user tag preferences
        val mergedLearnedTags = (extraRuleTags + learned?.preferredTags.orEmpty()).distinct()
        val effectiveTs = resolvedTs ?: System.currentTimeMillis()
        val enrichedTags = SmartTaggingEngine.inferTags(
            rawText = contextText,
            categoryId = resolvedCatId,
            type = resolvedType,
            existingTags = draft.tags,
            learnedTags = mergedLearnedTags,
            knownUserTags = knownUserTags,
            timestampMillis = effectiveTs
        )

        // 6. Distill verbose conversational sentence titles (e.g. "拼多多用微信支付买了双棉鞋" -> "棉鞋")
        //    while leaving clean merchant/product names untouched.
        val fallbackLabel = if (resolvedType == "TRANSFER") {
            if (resolvedAccount.isNotBlank() && resolvedToAccount.isNotBlank()) "$resolvedAccount→$resolvedToAccount" else "内部划转"
        } else {
            FinanceCatalog.findCategory(resolvedCatId).name
        }
        val distilledNote = LocalNlpParser.distillConciseTitle(
            rawNote = draft.note.ifBlank { rawClause },
            fallback = fallbackLabel,
            matchedAccountName = resolvedAccount,
            categoryId = resolvedCatId,
            timestampMillis = effectiveTs
        )

        return draft.copy(
            type = resolvedType,
            categoryId = resolvedCatId,
            accountHint = resolvedAccount,
            toAccountHint = resolvedToAccount,
            note = distilledNote,
            tags = enrichedTags,
            timestampMillis = resolvedTs,
            dateLabel = resolvedDateLabel,
            matchOrigin = resolvedOrigin,
            matchedRuleName = resolvedRuleName
        )
    }

    /**
     * Batch overload: guards an entire list of parsed drafts against small-LLM misclassification
     * and applies custom rules, personal learned rules, relative dates & auto-tagging to every item.
     */
    fun applyGuardAndPersonalMemory(
        drafts: List<ParsedTransactionDraft>,
        sourceText: String,
        learnedRules: List<LearnedCorrectionRule>,
        customRules: List<CustomLocalRule> = emptyList(),
        knownUserTags: List<String> = emptyList()
    ): List<ParsedTransactionDraft> {
        if (drafts.isEmpty()) return drafts
        val singleClauseMode = drafts.size == 1
        return drafts.map { draft ->
            val clauseContext = if (singleClauseMode) sourceText else draft.note.ifBlank { sourceText.take(120) }
            applyGuardAndPersonalMemory(
                draft = draft,
                rawClause = clauseContext,
                learnedRules = learnedRules,
                customRules = customRules,
                knownUserTags = knownUserTags
            )
        }
    }

    /**
     * Builds a compact few-shot personalization snippet injected into AI prompts
     * so cloud & on-device LLMs reflect the user's past corrections & preferred tags.
     */
    fun buildFewShotPromptHints(
        inputText: String,
        learnedRules: List<LearnedCorrectionRule>,
        maxExamples: Int = 5
    ): String {
        if (learnedRules.isEmpty()) return ""
        val lower = inputText.lowercase()
        val matched = learnedRules.filter { lower.contains(it.pattern.lowercase()) }
        val topFrequent = learnedRules.filterNot { it in matched }
        val selected = (matched + topFrequent).take(maxExamples)
        if (selected.isEmpty()) return ""
        return "用户习惯：" + selected.joinToString("；") { r ->
            val catName = FinanceCatalog.findCategory(r.preferredCategoryId).name
            val dir = if (r.preferredType == "INCOME") "INCOME" else "EXPENSE"
            val tagStr = if (r.preferredTags.isNotEmpty()) r.preferredTags.joinToString(",", prefix = " #") else ""
            "「${r.pattern}」->$dir/$catName(${r.preferredCategoryId})$tagStr"
        }
    }

    fun toJson(rules: List<LearnedCorrectionRule>): String {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("pattern", r.pattern)
                put("preferredType", r.preferredType)
                put("preferredCategoryId", r.preferredCategoryId)
                put("preferredAccountHint", r.preferredAccountHint)
                put("preferredTags", JSONArray(r.preferredTags))
                put("hitCount", r.hitCount)
                put("updatedAt", r.updatedAt)
            })
        }
        return arr.toString()
    }

    fun fromJson(json: String?): List<LearnedCorrectionRule> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val pattern = obj.optString("pattern").trim()
                if (!isLearnablePattern(pattern)) return@mapNotNull null
                val tagsArr = obj.optJSONArray("preferredTags")
                val tags = buildList {
                    if (tagsArr != null) {
                        for (t in 0 until tagsArr.length()) {
                            val clean = tagsArr.optString(t, "").trim()
                            if (clean.isNotBlank() && clean !in this) add(clean)
                        }
                    }
                }
                LearnedCorrectionRule(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString().take(10) },
                    pattern = pattern,
                    preferredType = if (obj.optString("preferredType").equals("INCOME", true)) "INCOME" else "EXPENSE",
                    preferredCategoryId = obj.optString("preferredCategoryId", "other_exp"),
                    preferredAccountHint = obj.optString("preferredAccountHint", ""),
                    preferredTags = tags,
                    hitCount = obj.optInt("hitCount", 1).coerceAtLeast(1),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    fun serializeRules(rules: List<LearnedCorrectionRule>): String = toJson(rules)

    fun deserializeRules(json: String?): List<LearnedCorrectionRule> = fromJson(json)
}
