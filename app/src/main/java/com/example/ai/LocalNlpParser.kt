package com.example.ai

import com.example.data.FinanceCatalog
import java.util.UUID
import kotlin.math.roundToLong

/**
 * Zero-latency, precompiled-regex on-device Chinese financial NLP parser.
 *
 * Parses single sentences (including colloquial Chinese yuan/jiao/fen like "1块3毛5", "两块五", "十块钱"),
 * messy multi-transaction paragraphs, and universal payment notifications from ANY app on the phone
 * (WeChat, Alipay, UnionPay, e-CNY, 18+ Banks, SMS, Meituan, Ele.me, Taobao, JD, PDD, Douyin, Didi, etc.).
 * Automatically enriches every draft with precision categories + multi-tags (e.g. "中午吃了黄焖鸡" -> 餐饮 + [#吃饭, #午餐]).
 */
object LocalNlpParser {

    // All regexes precompiled once for zero hot-path allocation & sub-millisecond parsing
    private val CLAUSE_SPLIT_REGEX = Regex("""[。\n;；!！?？,，、]+""")
    private val BARE_DECIMAL_MONEY_REGEX = Regex("""\d+\.\d{1,2}""")
    private val SMS_BRACKET_REGEX = Regex("""[【\[]([^】\]]{2,10})[】\]]""")
    private val CARD_TAIL_REGEX = Regex("""尾号\s*\d{4}""")
    private val FULL_DATE_REGEX = Regex("""\d{4}[-/年]\d{1,2}[-/月]\d{1,2}[日号]?""")
    private val SHORT_DATE_REGEX = Regex("""\d{1,2}月\d{1,2}[日号]""")
    private val CLOCK_TIME_REGEX = Regex("""\d{1,2}:\d{2}(?::\d{2})?""")
    private val BALANCE_PHRASE_REGEX = Regex(
        """(?:可用余额|账户余额|当前余额|活期余额|零钱余额|余额|可用额度|剩余额度|信用额度)[为是：:]?\s*(?:人民币|RMB|CNY|¥|￥)?\s*\d[\d,]*(?:\.\d{1,2})?\s*元?""",
        RegexOption.IGNORE_CASE
    )
    private val COMPOUND_CONNECTOR_REGEX = Regex("""\s*(?:还有|以及|另外|外加|加上|和|跟|\+|＆|&)\s*""")
    private val HAS_LETTER_OR_HAN_REGEX = Regex("""[\u4e00-\u9fa5A-Za-z]{1,}""")
    private val UNIT_PRICE_MATH_REGEX = Regex(
        """([0-9一二两三四五六七八九十]+)\s*(?:瓶|杯|份|个|件|盒|袋|包|碗|盘|张|本|双|套|只|条|斤|次|趟)\s*[^\d，,。！？!?\n]{0,8}?(?:每(?:瓶|杯|份|个|件|盒|袋|包|碗|盘|张|本|双|套|只|条|斤|次|趟)|单价|各)\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块)?"""
    )
    private val DISCOUNT_NET_MATH_REGEX = Regex(
        """(?:原价|总价|满)?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块)?\s*(?:立减|满减|优惠了?|减了?|抵扣了?|省了?|-)\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块)?(?:券|红包|优惠)?"""
    )
    private val INLINE_ADD_MATH_REGEX = Regex(
        """(?<![\d.])(\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块)?\s*\+\s*(\d+(?:\.\d{1,2})?)(?:\s*\+\s*(\d+(?:\.\d{1,2})?))?(?!\d)"""
    )
    private val NOTE_NUMERIC_STRIP_REGEX = Regex(
        """(?:人民币|RMB|CNY|¥|￥|\$|€|£)?\s*\d+(?:\.\d{1,2})?\s*(?:块钱|元|块|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""",
        RegexOption.IGNORE_CASE
    )
    private val NOTE_FILLER_STRIP_REGEX = Regex(
        """(?:今天|昨天|前天|大前天|昨晚|昨早|今早|今晚|早上|上午|中午|下午|晚上|傍晚|刚才|刚刚|花出去|花了|花掉|付了|支付了?|付款了?|用了|消费了?|支出|收入|收款|扣款|扣费|微信支付|微信零钱|微信钱包|微信|零钱通|零钱|支付宝支付|支付宝|花呗|余额宝|美团月付|抖音月付|抖音支付|多多支付|白条|京东白条|云闪付|数字人民币|招行卡|储蓄卡|信用卡|银行卡|现金|待报销|一共|共计|总共)"""
    )
    private val CONVERSATIONAL_TITLE_TRIGGER_REGEX = Regex(
        """(?:我(?:在|到|去|用|从|给)?|刚才|刚刚|今天|昨天|前天|昨晚|今晚|早上|上午|中午|下午|晚上|花了|花掉|付了|支付|付款|用了|买了|点了|吃了|喝了|订了|交了|充了|打了|坐了|块钱|美团月付|抖音月付|微信|支付宝|(?:在|到|去)(?:拼多多|淘宝|天猫|京东|抖音|美团|饿了么|小红书|得物|闲鱼|菜市场|超市))"""
    )
    private val PLATFORM_PREFIX_IN_SENTENCE_REGEX = Regex(
        """(?:我)?(?:刚才|刚刚|今天|昨天|前天|昨晚|今晚)?(?:去|在|到|从|通过)?(?:拼多多|淘宝|天猫|京东商城|京东|抖音商城|抖音直播间|抖音|美团外卖|美团|饿了么|小红书|得物|闲鱼|唯品会|盒马|叮咚买菜|朴朴超市|山姆|菜市场)(?:里|上|里面|平台|APP|app)?"""
    )
    private val PAYMENT_CHANNEL_PHRASE_REGEX = Regex(
        """(?:用|通过|刷|走)?(?:微信支付|微信零钱|微信钱包|微信|支付宝支付|支付宝|花呗|白条|京东白条|美团月付|抖音月付|抖音支付|多多支付|云闪付|数字人民币|储蓄卡|信用卡|银行卡|现金|零钱通|余额宝)(?:付款|支付|扣款|结账)?"""
    )
    private val ACTION_VERB_WITH_CLASSIFIER_REGEX = Regex(
        """(?:买|点|吃|喝|订|抢|购入|下单|购买|交|缴|充|拿|领)(?:了|过|完)?\s*(?:一|两|二|三|四|五|几|\d+)?\s*(?:个|双|件|条|份|杯|碗|盘|顿|餐|次|张|盒|袋|包|箱|瓶|支|把|台|部|套|只|斤|些|点)"""
    )
    private val ACTION_VERB_LE_REGEX = Regex(
        """(?:买了|点了|吃了|喝了|订了|买了点|买了些|吃点|喝点|去吃|去买|去喝|来份|来杯|叫了|叫了个)"""
    )
    private val LEADING_CONNECTOR_TRIM_REGEX = Regex("""^(?:我|去|在|到|用|给|把|从|的|了|个|里|上|又|还|顺便|顺手)+""")
    private val TRAILING_PARTICLE_TRIM_REGEX = Regex("""(?:的|了|吧|呀|啊|呢|哦|嘛)+$""")
    private val EXTRA_SPACE_REGEX = Regex("""\s+""")
    private val QUANTITY_NO_MONEY_CHECK_REGEX = Regex("""[¥￥$€£]|块钱|元|块|毛|角""")

    private val MERCHANT_PATTERNS = listOf(
        Regex("""向\s*([^\s，,。：:支付付款消费]{2,18}?)\s*(?:支付|付款|转账)"""),
        Regex("""在\s*([^\s，,。：:消费支付]{2,18}?)\s*(?:消费|支付|刷卡|下单)"""),
        Regex("""商户[名称]*[：:]\s*([^\s，,。]{2,18})"""),
        Regex("""付款给\s*([^\s，,。]{2,18})"""),
        Regex("""收款方[：:]\s*([^\s，,。]{2,18})"""),
        Regex("""来自\s*([^\s，,。的]{2,16}?)\s*(?:的收款|转账|退款)""")
    )

    private val refundKeywords = listOf(
        "退货退款", "收到退款", "退款成功", "已退款", "原路退回", "退回微信", "退回支付宝", "退回银行卡",
        "退款", "退了", "退回", "退还"
    )

    private val incomeKeywords = listOf(
        "收入", "工资", "发薪", "奖金", "报销到账", "报销", "返现", "收款", "到账", "赔付",
        "稿费", "兼职", "副业", "外快", "分红", "收益", "利息", "还钱", "收到", "进账", "转入", "赚了",
        "生活费", "零花钱", "压岁钱", "收到红包", "抢红包", "中奖", "发红包给我",
        "转给我", "打给我", "发给我", "还给我", "退给我", "汇给我", "给我转", "给我打",
        "二手卖出", "闲鱼卖出", "卖掉", "卖了", "回款", "补贴", "津贴", "奖学金", "退税"
    )

    private val accountHints = listOf(
        "微信零钱" to "微信",
        "微信钱包" to "微信",
        "微信" to "微信",
        "零钱通" to "微信",
        "零钱" to "微信",
        "支付宝" to "支付宝",
        "花呗" to "支付宝",
        "余额宝" to "支付宝",
        "云闪付" to "储蓄卡",
        "数字人民币" to "储蓄卡",
        "招行" to "储蓄卡",
        "招商" to "储蓄卡",
        "工商" to "储蓄卡",
        "工行" to "储蓄卡",
        "建行" to "储蓄卡",
        "建设" to "储蓄卡",
        "农行" to "储蓄卡",
        "农业" to "储蓄卡",
        "中行" to "储蓄卡",
        "中国银行" to "储蓄卡",
        "交行" to "储蓄卡",
        "交通银行" to "储蓄卡",
        "邮储" to "储蓄卡",
        "浦发" to "储蓄卡",
        "中信" to "储蓄卡",
        "光大" to "储蓄卡",
        "民生" to "储蓄卡",
        "平安" to "储蓄卡",
        "广发" to "储蓄卡",
        "兴业" to "储蓄卡",
        "银行卡" to "储蓄卡",
        "储蓄卡" to "储蓄卡",
        "借记卡" to "储蓄卡",
        "信用卡" to "信用卡",
        "白条" to "信用卡",
        "月付" to "信用卡",
        "现金" to "现金"
    )

    private val currencyHints = listOf(
        "美元" to "USD", "美金" to "USD", "usd" to "USD", "$" to "USD",
        "日元" to "JPY", "jpy" to "JPY",
        "欧元" to "EUR", "eur" to "EUR", "€" to "EUR",
        "港币" to "HKD", "港元" to "HKD", "hkd" to "HKD",
        "英镑" to "GBP", "gbp" to "GBP", "£" to "GBP"
    )

    // Matches Chinese colloquial yuan/jiao/fen like "1块3毛5", "2块5", "3元8角", "五毛", "10块钱"
    private val colloquialYuanJiaoFenRegex = Regex(
        """([0-9零一二两三四五六七八九十百千万]+)\s*[块元]\s*(?:([0-9零一二两三四五六七八九])\s*[毛角](?:\s*([0-9零一二两三四五六七八九])\s*分?)?|([0-9零一二两三四五六七八九])(?=\s|$|[，,。！!？?]))"""
    )
    private val colloquialJiaoOnlyRegex = Regex(
        """([0-9零一二两三四五六七八九])\s*[毛角](?:\s*([0-9零一二两三四五六七八九])\s*分?)?"""
    )
    private val chineseSimpleYuanRegex = Regex(
        """([零一二两三四五六七八九十百千万]+)\s*(?:块钱|块|元)"""
    )

    private val amountRegex = Regex(
        """(?:人民币|RMB|CNY|¥|￥|\$|€|£)?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块|CNY|RMB|USD|JPY|EUR|HKD|GBP|美元|日元|欧元|港币|英镑)?""",
        RegexOption.IGNORE_CASE
    )

    private val strongAmountRegex = Regex(
        """(?:花了|消费|支付|实付|付款|扣款|扣费|支出|付了|收了|收到|到账|赚了|报销了?|转入|转出|转了|打了|发了|给了|收入|入账|代扣|缴费|用了|买了.*?|吃了.*?|喝了.*?|打车|地铁|拉面|奶茶|咖啡|房租|人民币|RMB|¥|￥|\$|€|£)\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)|(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:块钱|元|块|美元|日元|欧元|港币|英镑|CNY|USD|JPY|EUR|HKD|GBP)""",
        RegexOption.IGNORE_CASE
    )

    // Strict spam/OTP/marketing blockers to prevent false auto-accounting triggers
    private val notificationSpamMarkers = listOf(
        "验证码", "校验码", "动态码", "动态密码", "短信码", "安全码", "口令",
        "领红包", "免费领", "优惠券", "抽奖", "理财推荐", "立减金活动", "邀请好友",
        "签到领", "瓜分", "满减券", "红包雨", "新客专享", "低至", "限时特惠",
        "已发货", "派送中", "已签收", "物流更新", "正在为您备餐", "骑手已接单",
        "登录提醒", "异地登录", "绑定成功", "解绑成功", "密码修改"
    )

    // Strong transaction verbs required for non-dedicated apps (SMS, e-commerce, wallets, etc.)
    private val strongPaymentVerbs = listOf(
        "支付成功", "付款成功", "消费", "扣款", "扣费", "实付", "已支付", "已付款",
        "支出", "交易金额", "收款", "到账", "转入", "入账", "退款成功", "已退款",
        "代扣", "自动扣款", "免密支付", "自动续费", "签约扣款", "过闸扣费", "乘车扣费",
        "刷卡", "闪付", "云闪付", "数字人民币", "碰一碰", "Apple Pay", "Mi Pay", "Huawei Pay",
        "网上支付", "快捷支付", "扫码支付", "账单支付",
        "付款给", "已扣", "转出", "支付凭证", "付款金额", "消费金额", "动账提醒",
        "交易提醒", "扫二维码付款", "转账给", "零钱支付", "花呗", "白条", "微信支付",
        "你有一笔", "成功支付", "成功付款", "支付了", "付款了", "扣除"
    )

    private val dedicatedPaymentPackages = listOf(
        "com.eg.android.AlipayGphone",
        "com.unionpay",
        "cn.gov.pbc.dcep",
        "com.cmbchina", "cmb.pb", "com.icbc", "com.chinamworld", "com.android.bankabc",
        "com.bankcomm", "com.pingan", "com.spdb", "com.ecitic", "com.cebbank",
        "com.cgbchina", "com.cib.cibmb", "com.yitong.mbank.psbc",
        "com.huawei.wallet", "com.mipay.wallet", "com.finshell.wallet", "com.vivo.wallet",
        "com.google.android.apps.walletnfcrel"
    )

    private val appPackageNameMap = listOf(
        "com.tencent.mm" to "微信支付",
        "com.eg.android.AlipayGphone" to "支付宝",
        "com.unionpay" to "云闪付",
        "cn.gov.pbc.dcep" to "数字人民币",
        "com.sankuai.meituan" to "美团",
        "me.ele" to "饿了么",
        "com.taobao.taobao" to "淘宝",
        "com.tmall.wireless" to "天猫",
        "com.jingdong.app.mall" to "京东",
        "com.xunmeng.pinduoduo" to "拼多多",
        "com.ss.android.ugc.aweme" to "抖音支付",
        "com.smile.gifmaker" to "快手支付",
        "com.sdu.didi.psnger" to "滴滴出行",
        "com.autonavi.minimap" to "高德打车",
        "ctrip.android.view" to "携程旅行",
        "com.MobileTicket" to "铁路12306",
        "com.cmbchina" to "招商银行",
        "cmb.pb" to "招商银行",
        "com.icbc" to "工商银行",
        "com.chinamworld.main" to "建设银行",
        "com.android.bankabc" to "农业银行",
        "com.chinamworld.bocmbci" to "中国银行",
        "com.bankcomm" to "交通银行",
        "com.pingan" to "平安银行",
        "com.spdb" to "浦发银行",
        "com.ecitic" to "中信银行",
        "com.cebbank" to "光大银行",
        "com.cgbchina" to "广发银行",
        "com.cib.cibmb" to "兴业银行",
        "com.yitong.mbank.psbc" to "邮储银行",
        "com.huawei.wallet" to "华为钱包",
        "com.mipay.wallet" to "小米钱包",
        "com.finshell.wallet" to "OPPO钱包",
        "com.vivo.wallet" to "vivo钱包",
        "com.google.android.apps.walletnfcrel" to "Google Wallet"
    )

    private val smsPackages = listOf(
        "mms", "messaging", "sms", "contacts.mms", "incallui"
    )

    private val notificationIncomeKeywords = listOf("收款", "到账", "转入", "退款", "收入", "入账", "返现")
    private val notificationExpenseKeywords = listOf("支付", "付款", "消费", "扣款", "扣费", "支出", "实付", "代扣", "转出", "扣除")

    fun parseBatchParagraph(
        rawInput: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): List<ParsedTransactionDraft> = parseBatchWithConfidence(
        rawInput = rawInput,
        learnedRules = learnedRules,
        customRules = customRules,
        nowMillis = nowMillis,
        knownAccountNames = knownAccountNames,
        knownTags = knownTags
    ).first

    fun parseBatchWithConfidence(
        rawInput: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): Pair<List<ParsedTransactionDraft>, Float> {
        val (drafts, conf, _) = parseBatchWithTrace(
            rawInput = rawInput,
            customRules = customRules,
            learnedRules = learnedRules,
            nowMillis = nowMillis,
            knownAccountNames = knownAccountNames,
            knownTags = knownTags
        )
        return drafts to conf
    }

    fun parseBatchWithTrace(
        rawInput: String,
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): Triple<List<ParsedTransactionDraft>, Float, List<RuleClauseTrace>> {
        val cleaned = rawInput.trim()
        if (cleaned.isBlank()) return Triple(emptyList(), 0f, emptyList())

        val rawClauses = cleaned.split(CLAUSE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .flatMap { splitCompoundMultiItemClause(it) }

        // Merge dangling context clauses (e.g. "昨天中午吃黄焖鸡米饭" + "10块钱")
        val mergedClauses = mutableListOf<String>()
        var pendingContext = ""
        for (piece in rawClauses) {
            val amt = extractAmount(piece)
            if (amt == null || amt <= 0.0) {
                pendingContext = if (pendingContext.isBlank()) piece else "$pendingContext $piece"
            } else {
                val combined = if (pendingContext.isNotBlank()) {
                    val out = "$pendingContext $piece"
                    pendingContext = ""
                    out
                } else {
                    piece
                }
                mergedClauses.add(combined)
            }
        }
        if (pendingContext.isNotBlank() && mergedClauses.isNotEmpty()) {
            val lastIdx = mergedClauses.lastIndex
            mergedClauses[lastIdx] = "${mergedClauses[lastIdx]} $pendingContext"
        }

        // Carry paragraph-level explicit relative date (e.g. "昨天：早饭8块，中午黄焖鸡18块") across subsequent clauses
        var inheritedDate: ParsedDateResult? = null
        val drafts = mutableListOf<ParsedTransactionDraft>()
        val traces = mutableListOf<RuleClauseTrace>()
        var totalConfidence = 0f

        for (clause in mergedClauses) {
            val (draft, conf, trace, clauseDate) = parseSingleClauseDetailed(
                clause = clause,
                customRules = customRules,
                learnedRules = learnedRules,
                inheritedDate = inheritedDate,
                nowMillis = nowMillis,
                knownAccountNames = knownAccountNames,
                knownTags = knownTags
            )
            if (clauseDate.hasExplicitDate) {
                inheritedDate = clauseDate
            }
            traces.add(trace)
            if (draft != null) {
                drafts.add(draft)
                totalConfidence += conf
            }
        }

        if (drafts.isEmpty()) {
            val (single, conf, trace, _) = parseSingleClauseDetailed(
                clause = cleaned,
                customRules = customRules,
                learnedRules = learnedRules,
                inheritedDate = null,
                nowMillis = nowMillis,
                knownAccountNames = knownAccountNames,
                knownTags = knownTags
            )
            if (single != null) {
                return Triple(listOf(single), conf, listOf(trace))
            }
            return Triple(emptyList(), 0f, traces.ifEmpty { listOf(trace) })
        }
        val avgConf = (totalConfidence / drafts.size).coerceIn(0f, 1f)
        return Triple(drafts, avgConf, traces)
    }

    fun parseSingleClause(
        clause: String,
        learnedRules: List<LearnedCorrectionRule> = emptyList(),
        customRules: List<CustomLocalRule> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): ParsedTransactionDraft? = parseSingleClauseDetailed(
        clause = clause,
        customRules = customRules,
        learnedRules = learnedRules,
        inheritedDate = null,
        nowMillis = nowMillis,
        knownAccountNames = knownAccountNames,
        knownTags = knownTags
    ).first

    private data class ClauseParseOutput(
        val first: ParsedTransactionDraft?,
        val second: Float,
        val third: RuleClauseTrace,
        val fourth: ParsedDateResult
    )

    private fun parseSingleClauseDetailed(
        clause: String,
        customRules: List<CustomLocalRule>,
        learnedRules: List<LearnedCorrectionRule>,
        inheritedDate: ParsedDateResult?,
        nowMillis: Long,
        knownAccountNames: List<String> = emptyList(),
        knownTags: List<String> = emptyList()
    ): ClauseParseOutput {
        // 1. Parse Chinese relative / explicit dates first and strip date tokens & explicit #tags before extracting money
        val tagStrippedClause = SmartTaggingEngine.stripExplicitTagTokens(clause)
        val ownDate = ChineseDateParser.parse(tagStrippedClause, nowMillis)
        val effectiveDate = if (ownDate.hasExplicitDate) ownDate else inheritedDate

        // 2. Check inline arithmetic expressions FIRST (e.g. "3杯奶茶每杯18" -> 54, "原价50优惠8块" -> 42, "打车12+15" -> 27),
        //    otherwise strip quantities (e.g. "3瓶", "两杯", "3人") so quantities are never misread as currency.
        val inlineMathAmount = extractInlineMathAmount(ownDate.strippedForAmount)
        val (noQtyText, strippedQuantities) = LocalRuleEngine.stripQuantitiesForAmount(ownDate.strippedForAmount)
        val amount = inlineMathAmount ?: extractAmountFromPrepared(noQtyText)
        if (amount == null || amount <= 0.0) {
            val emptyTrace = RuleClauseTrace(
                rawClause = clause,
                matchedLayer = DraftMatchOrigin.BUILTIN_RULE,
                matchedRuleName = "未检测到有效金额",
                dateLabel = effectiveDate?.label.orEmpty(),
                strippedQuantities = strippedQuantities,
                transferSummary = "",
                aaSummary = "",
                confidence = 0f,
                draft = null
            )
            return ClauseParseOutput(null, 0f, emptyTrace, ownDate)
        }

        // 3. Single-pass Aho-Corasick match: Custom Rules > Learned Memory > Internal Transfer > Built-in
        val (customHit, learnedHit) = LocalRuleEngine.matchRulesForClause(clause, customRules, learnedRules)
        val internalTransfer = if (customHit == null) LocalRuleEngine.detectInternalTransfer(clause) else null

        val directionalType = UserLearningEngine.detectStrongDirectionalType(clause)
        val isRefundByKeyword = refundKeywords.any { clause.contains(it) } &&
            !clause.contains("待报销") &&
            !clause.contains("垫付")
        val isIncomeByKeyword = incomeKeywords.any { clause.contains(it) } &&
            !clause.contains("待报销") &&
            !clause.contains("需要报销") &&
            !clause.contains("垫付")

        var matchOrigin = DraftMatchOrigin.BUILTIN_RULE
        var matchedRuleName = "内置语义规则"
        var toAccountHint = ""
        var account = detectAccount(clause, knownAccountNames)
        val currency = detectCurrency(clause)

        val type: String
        var categoryId: String
        var customTags: List<String> = emptyList()

        when {
            customHit != null -> {
                type = customHit.targetType
                categoryId = if (type == "TRANSFER") "transfer" else customHit.targetCategoryId
                if (customHit.targetAccountHint.isNotBlank()) account = customHit.targetAccountHint
                if (customHit.targetToAccountHint.isNotBlank()) toAccountHint = customHit.targetToAccountHint
                customTags = customHit.autoTags
                matchOrigin = DraftMatchOrigin.CUSTOM_RULE
                matchedRuleName = customHit.name
            }
            internalTransfer != null -> {
                type = "TRANSFER"
                categoryId = "transfer"
                account = internalTransfer.fromAccountHint
                toAccountHint = internalTransfer.toAccountHint
                matchOrigin = DraftMatchOrigin.BUILTIN_RULE
                matchedRuleName = "内部划转 · ${internalTransfer.label}"
            }
            learnedHit != null -> {
                type = learnedHit.preferredType
                categoryId = learnedHit.preferredCategoryId
                if (account.isBlank() && learnedHit.preferredAccountHint.isNotBlank()) {
                    account = learnedHit.preferredAccountHint
                }
                customTags = learnedHit.preferredTags
                matchOrigin = DraftMatchOrigin.LEARNED_MEMORY
                matchedRuleName = "自学习「${learnedHit.pattern}」"
            }
            else -> {
                type = when {
                    isRefundByKeyword -> "REFUND"
                    directionalType != null -> directionalType
                    isIncomeByKeyword -> "INCOME"
                    else -> "EXPENSE"
                }
                categoryId = when (type) {
                    "REFUND" -> FinanceCatalog.guessCategory(clause, "EXPENSE").id
                    else -> FinanceCatalog.guessCategory(clause, type).id
                }
                matchedRuleName = when {
                    type == "REFUND" -> "退款冲抵规则"
                    directionalType == "INCOME" -> "中文收入方向规则"
                    directionalType == "EXPENSE" -> "中文支出方向规则"
                    isIncomeByKeyword -> "收入关键词规则"
                    categoryId != "other_exp" && categoryId != "other_inc" -> "分类词典 · ${FinanceCatalog.findCategory(categoryId).name}"
                    else -> "通用金额兜底"
                }
            }
        }

        // 4. Precise N-way AA & Reimburse math
        val aa = if (type == "EXPENSE") LocalRuleEngine.parseAaDetails(clause, amount) else AaMathResult(false, 0, false, 0.0)
        val reimburseStatus = when {
            type != "EXPENSE" -> "NONE"
            aa.isAa && !aa.perPersonMode -> "PENDING_AA"
            clause.contains("垫付") -> "PENDING_AA"
            clause.contains("待报销") || clause.contains("可报销") || clause.contains("出差") -> "PENDING_REIMBURSE"
            else -> "NONE"
        }

        val splitAmount = when (reimburseStatus) {
            "PENDING_AA" -> if (aa.isAa) aa.splitReceivable else ((amount / 2.0) * 100.0).roundToLong() / 100.0
            "PENDING_REIMBURSE" -> amount
            else -> 0.0
        }

        val fallbackLabel = if (type == "TRANSFER") {
            internalTransfer?.label ?: if (account.isNotBlank() && toAccountHint.isNotBlank()) "$account→$toAccountHint" else "内部划转"
        } else {
            FinanceCatalog.findCategory(categoryId).name
        }
        val effectiveTs = effectiveDate?.timestampMillis ?: nowMillis
        val note = buildCleanNote(
            clause = ownDate.strippedForAmount,
            fallback = fallbackLabel,
            matchedAccountName = account,
            categoryId = categoryId,
            timestampMillis = effectiveTs
        )
        val inferredTags = SmartTaggingEngine.inferTags(
            rawText = clause,
            categoryId = categoryId,
            type = type,
            learnedTags = customTags,
            knownUserTags = knownTags,
            timestampMillis = effectiveTs
        )

        val draft = ParsedTransactionDraft(
            id = UUID.randomUUID().toString(),
            type = type,
            amount = amount,
            currencyCode = currency,
            categoryId = categoryId,
            accountHint = account,
            toAccountHint = toAccountHint,
            note = note,
            reimburseStatus = reimburseStatus,
            splitAmount = splitAmount,
            aaParticipantCount = if (aa.isAa) aa.participantCount else 0,
            tags = inferredTags,
            timestampMillis = effectiveDate?.timestampMillis,
            dateLabel = effectiveDate?.label.orEmpty(),
            matchOrigin = matchOrigin,
            matchedRuleName = matchedRuleName,
            selected = true
        )

        val finalDraft = if (customHit == null && internalTransfer == null && learnedHit == null) {
            UserLearningEngine.applyGuardAndPersonalMemory(
                draft = draft,
                rawClause = clause,
                learnedRules = learnedRules,
                customRules = customRules,
                knownUserTags = knownTags
            )
        } else {
            draft
        }

        // 5. Score rule confidence for Rule-First Hybrid Routing (>= 0.82 -> 0ms instant answer!)
        val isSpecificCategory = finalDraft.categoryId != "other_exp" && finalDraft.categoryId != "other_inc"
        var confidence = 0.72f
        if (customHit != null) confidence = 0.99f
        else if (internalTransfer != null) confidence = 0.96f
        else {
            if (learnedHit != null) confidence += 0.26f
            if (isSpecificCategory) confidence += 0.16f
            if (directionalType != null || isIncomeByKeyword) confidence += 0.12f
            if (account.isNotBlank()) confidence += 0.05f
            if (finalDraft.tags.isNotEmpty()) confidence += 0.04f
            if (effectiveDate?.hasExplicitDate == true) confidence += 0.03f
            if (clause.length > 42 && learnedHit == null) confidence -= 0.18f
        }
        val clampedConf = confidence.coerceIn(0f, 1f)

        val transferSummary = if (finalDraft.type == "TRANSFER") {
            "${finalDraft.accountHint.ifBlank { "源账户" }} → ${finalDraft.toAccountHint.ifBlank { "目标账户" }}"
        } else ""
        val aaSummary = when {
            aa.isAa && aa.perPersonMode -> "AA 人均自付 ¥$amount"
            aa.isAa -> "${aa.participantCount}人AA · 总额¥$amount · 待收¥$splitAmount"
            else -> ""
        }

        val trace = RuleClauseTrace(
            rawClause = clause,
            matchedLayer = finalDraft.matchOrigin,
            matchedRuleName = finalDraft.matchedRuleName,
            dateLabel = finalDraft.dateLabel,
            strippedQuantities = strippedQuantities,
            transferSummary = transferSummary,
            aaSummary = aaSummary,
            confidence = clampedConf,
            draft = finalDraft
        )
        return ClauseParseOutput(finalDraft, clampedConf, trace, ownDate)
    }

    /**
     * Universal Payment Notification Parser supporting ANY payment, bank, SMS, e-commerce,
     * delivery, ride-hailing, travel, or digital wallet notification across the entire phone.
     */
    fun parsePaymentNotification(
        packageName: String,
        title: String,
        content: String,
        customRules: List<CustomLocalRule> = emptyList(),
        learnedRules: List<LearnedCorrectionRule> = emptyList()
    ): ParsedNotificationRecord? {
        val full = "$title $content".trim()
        if (full.length < 4) return null

        // 1. Strict spam / OTP / marketing rejection
        if (notificationSpamMarkers.any { full.contains(it, ignoreCase = true) }) return null

        // 2. Skip normal WeChat chat messages that aren't official payment / transfer notices
        if (packageName == "com.tencent.mm") {
            val isOfficialWeChatPay = title.contains("微信支付") ||
                title.contains("微信收款") ||
                title.contains("微信转账") ||
                title.contains("服务通知") ||
                content.contains("微信支付") ||
                content.contains("支付成功") ||
                content.contains("支付凭证") ||
                content.contains("收款到账") ||
                content.contains("零钱通") ||
                content.contains("付款给") ||
                content.contains("已支付") ||
                content.contains("已付款") ||
                content.contains("扣费") ||
                content.contains("扣款") ||
                content.contains("赞赏码") ||
                content.contains("微信收款助手")
            if (!isOfficialWeChatPay) return null
        }

        // 3. Require explicit transaction verb + money evidence
        val isDedicatedPaymentApp = dedicatedPaymentPackages.any { packageName.contains(it, ignoreCase = true) } ||
            packageName == "com.tencent.mm"
        val hasStrongVerb = strongPaymentVerbs.any { full.contains(it) }
        val hasCurrencySymbol = full.contains("¥") || full.contains("￥") || full.contains("元") ||
            full.contains("RMB", ignoreCase = true) || full.contains("CNY", ignoreCase = true) ||
            full.contains("人民币") || full.contains("$") || full.contains("块")
        val hasBareDecimalMoney = BARE_DECIMAL_MONEY_REGEX.containsMatchIn(full)

        if (!hasStrongVerb) return null
        if (!hasCurrencySymbol && !(hasBareDecimalMoney && (isDedicatedPaymentApp || full.contains("支付") || full.contains("付款") || full.contains("消费") || full.contains("扣款") || full.contains("收款") || full.contains("实付")))) {
            return null
        }

        val amount = extractAmount(full) ?: return null
        if (amount <= 0.0 || amount > 10_000_000.0) return null

        val isIncome = notificationIncomeKeywords.any { full.contains(it) } &&
            !notificationExpenseKeywords.any { full.contains(it) }

        var type = if (isIncome) "INCOME" else "EXPENSE"
        val sourceApp = resolveSourceAppName(packageName, title, full)

        var accountHint = when {
            sourceApp.contains("微信") -> "微信"
            sourceApp.contains("支付宝") || full.contains("花呗") -> "支付宝"
            full.contains("信用卡") || full.contains("白条") || full.contains("月付") -> "信用卡"
            else -> detectAccount(full).ifBlank { "储蓄卡" }
        }

        val merchant = extractMerchant(full) ?: sourceApp
        val context = "$merchant $sourceApp $full"
        val (customHit, learnedHit) = LocalRuleEngine.matchRulesForClause(context, customRules, learnedRules)
        var categoryId = FinanceCatalog.guessCategory(context, type).id
        var ruleTags: List<String> = emptyList()

        if (customHit != null && customHit.targetType in setOf("EXPENSE", "INCOME")) {
            type = customHit.targetType
            categoryId = customHit.targetCategoryId
            if (customHit.targetAccountHint.isNotBlank()) accountHint = customHit.targetAccountHint
            ruleTags = customHit.autoTags
        } else if (learnedHit != null) {
            type = learnedHit.preferredType
            categoryId = learnedHit.preferredCategoryId
            if (learnedHit.preferredAccountHint.isNotBlank()) accountHint = learnedHit.preferredAccountHint
            ruleTags = learnedHit.preferredTags
        }

        val tags = SmartTaggingEngine.inferTags(
            rawText = context,
            categoryId = categoryId,
            type = type,
            learnedTags = ruleTags,
            timestampMillis = System.currentTimeMillis()
        )

        return ParsedNotificationRecord(
            sourceApp = sourceApp,
            accountHint = accountHint,
            merchant = merchant,
            amount = amount,
            type = type,
            categoryId = categoryId,
            rawText = full,
            tags = tags
        )
    }

    private fun resolveSourceAppName(packageName: String, title: String, full: String): String {
        val pkgLower = packageName.lowercase()
        for ((pkgKey, label) in appPackageNameMap) {
            if (pkgLower.contains(pkgKey.lowercase())) return label
        }
        val smsBracket = SMS_BRACKET_REGEX.find(full)?.groupValues?.getOrNull(1)
        if (!smsBracket.isNullOrBlank()) return smsBracket

        return when {
            full.contains("微信") -> "微信支付"
            full.contains("支付宝") -> "支付宝"
            full.contains("云闪付") -> "云闪付"
            full.contains("美团") -> "美团"
            full.contains("饿了么") -> "饿了么"
            full.contains("京东") -> "京东"
            full.contains("淘宝") || full.contains("天猫") -> "淘宝天猫"
            full.contains("拼多多") -> "拼多多"
            full.contains("抖音") -> "抖音支付"
            full.contains("滴滴") -> "滴滴出行"
            full.contains("招商") || full.contains("招行") -> "招商银行"
            full.contains("工商") || full.contains("工行") -> "工商银行"
            full.contains("建设") || full.contains("建行") -> "建设银行"
            full.contains("农业") || full.contains("农行") -> "农业银行"
            full.contains("中国银行") || full.contains("中行") -> "中国银行"
            full.contains("交通银行") || full.contains("交行") -> "交通银行"
            full.contains("平安") -> "平安银行"
            full.contains("浦发") -> "浦发银行"
            full.contains("中信") -> "中信银行"
            full.contains("光大") -> "光大银行"
            full.contains("民生") -> "民生银行"
            full.contains("广发") -> "广发银行"
            full.contains("兴业") -> "兴业银行"
            full.contains("邮储") -> "邮储银行"
            smsPackages.any { pkgLower.contains(it) } -> "短信银行通知"
            else -> title.take(12).ifBlank { "全平台支付通知" }
        }
    }

    fun extractAmount(text: String): Double? {
        val dateStripped = ChineseDateParser.parse(text).strippedForAmount
        val (noQty, _) = LocalRuleEngine.stripQuantitiesForAmount(dateStripped)
        return extractAmountFromPrepared(noQty)
    }

    private fun extractAmountFromPrepared(preparedText: String): Double? {
        // 0. Strip card tail numbers (尾号1234), dates, times, and balance suffixes using precompiled regexes
        val sanitized = preparedText
            .replace(CARD_TAIL_REGEX, " ")
            .replace(FULL_DATE_REGEX, " ")
            .replace(SHORT_DATE_REGEX, " ")
            .replace(CLOCK_TIME_REGEX, " ")
            .replace(BALANCE_PHRASE_REGEX, " ")

        // 1. Colloquial Chinese yuan/jiao/fen (e.g., "1块3毛5" -> 1.35, "两块五" -> 2.5)
        colloquialYuanJiaoFenRegex.find(sanitized)?.let { m ->
            val yuan = parseChineseOrArabicInt(m.groupValues[1]) ?: 0L
            val jiaoRaw = m.groupValues[2].ifBlank { m.groupValues[4] }
            val fenRaw = m.groupValues[3]
            val jiao = parseChineseOrArabicInt(jiaoRaw) ?: 0L
            val fen = parseChineseOrArabicInt(fenRaw) ?: 0L
            val total = yuan + jiao * 0.1 + fen * 0.01
            if (total > 0.0) return (total * 100.0).roundToLong() / 100.0
        }

        // 2. Explicit strong currency/verb-anchored numeric matches
        val strongMatches = strongAmountRegex.findAll(sanitized).mapNotNull { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }.replace(",", "")
            raw.toDoubleOrNull()
        }.toList()
        if (strongMatches.isNotEmpty()) return strongMatches.last()

        // 3. Pure Chinese yuan (e.g., "十块钱", "一百二十元")
        chineseSimpleYuanRegex.find(sanitized)?.let { m ->
            val v = parseChineseOrArabicInt(m.groupValues[1])
            if (v != null && v > 0L) return v.toDouble()
        }

        // 4. Colloquial jiao-only (e.g., "五毛", "八毛五")
        colloquialJiaoOnlyRegex.find(sanitized)?.let { m ->
            val jiao = parseChineseOrArabicInt(m.groupValues[1]) ?: 0L
            val fen = parseChineseOrArabicInt(m.groupValues[2]) ?: 0L
            val total = jiao * 0.1 + fen * 0.01
            if (total > 0.0) return (total * 100.0).roundToLong() / 100.0
        }

        // 5. Fallback numeric match (only on already-quantity-stripped text!)
        val matches = amountRegex.findAll(sanitized).mapNotNull {
            it.groupValues[1].replace(",", "").toDoubleOrNull()
        }.toList()
        return matches.lastOrNull()
    }

    /**
     * Splits compound single-line clauses joined by "和"/"还有"/"+"/"&" ONLY when every segment
     * carries BOTH a non-numeric item description and an independent amount
     * (e.g. "午饭25和奶茶15" -> ["午饭25", "奶茶15"], "打车18+咖啡22" -> ["打车18", "咖啡22"]),
     * while preserving single-item arithmetic like "打车12+15" intact!
     */
    internal fun splitCompoundMultiItemClause(clause: String): List<String> {
        if (!COMPOUND_CONNECTOR_REGEX.containsMatchIn(clause)) return listOf(clause)
        // Never split AA companion phrases ("和两个同事吃火锅AA180") or transfers ("微信转支付宝500")
        if (clause.contains("AA", ignoreCase = true) || clause.contains("平摊") || LocalRuleEngine.detectInternalTransfer(clause) != null) {
            return listOf(clause)
        }
        val parts = clause.split(COMPOUND_CONNECTOR_REGEX).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size < 2) return listOf(clause)
        val allIndependentBills = parts.all { part ->
            val withoutNums = NOTE_NUMERIC_STRIP_REGEX.replace(part, "").trim()
            HAS_LETTER_OR_HAN_REGEX.containsMatchIn(withoutNums) && (extractAmount(part) ?: 0.0) > 0.0
        }
        return if (allIndependentBills) parts else listOf(clause)
    }

    /**
     * Evaluates intuitive natural-language bookkeeping arithmetic:
     * - Unit multiplication: "3杯奶茶每杯18" -> 54.0
     * - Discount net amount: "原价50优惠8块" / "午饭35减5块券" / "满30减5" -> 42.0 / 30.0 / 25.0
     * - Inline sum: "打车12+15" / "早饭8+5.5" -> 27.0 / 13.5
     */
    internal fun extractInlineMathAmount(text: String): Double? {
        if (text.isBlank()) return null
        UNIT_PRICE_MATH_REGEX.find(text)?.let { m ->
            val qty = parseChineseOrArabicInt(m.groupValues[1]) ?: 0L
            val unit = m.groupValues[2].toDoubleOrNull() ?: 0.0
            if (qty in 1..500 && unit > 0.0) {
                return ((qty * unit) * 100.0).roundToLong() / 100.0
            }
        }
        DISCOUNT_NET_MATH_REGEX.find(text)?.let { m ->
            val orig = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val disc = m.groupValues[2].toDoubleOrNull() ?: 0.0
            if (orig > disc && disc > 0.0) {
                return ((orig - disc) * 100.0).roundToLong() / 100.0
            }
        }
        INLINE_ADD_MATH_REGEX.find(text)?.let { m ->
            val a = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val b = m.groupValues[2].toDoubleOrNull() ?: 0.0
            val c = m.groupValues[3].toDoubleOrNull() ?: 0.0
            val sum = a + b + c
            if (a > 0.0 && b > 0.0 && sum <= 10_000_000.0) {
                return (sum * 100.0).roundToLong() / 100.0
            }
        }
        return null
    }

    private fun parseChineseOrArabicInt(raw: String): Long? {
        if (raw.isBlank()) return null
        raw.toLongOrNull()?.let { return it }
        var total = 0L
        var section = 0L
        var number = 0L
        var hasAny = false
        for (ch in raw) {
            when (ch) {
                '零' -> { hasAny = true }
                '一' -> { number = 1; hasAny = true }
                '二', '两' -> { number = 2; hasAny = true }
                '三' -> { number = 3; hasAny = true }
                '四' -> { number = 4; hasAny = true }
                '五' -> { number = 5; hasAny = true }
                '六' -> { number = 6; hasAny = true }
                '七' -> { number = 7; hasAny = true }
                '八' -> { number = 8; hasAny = true }
                '九' -> { number = 9; hasAny = true }
                '十' -> {
                    section += (if (number == 0L) 1L else number) * 10L
                    number = 0L
                    hasAny = true
                }
                '百' -> {
                    section += (if (number == 0L) 1L else number) * 100L
                    number = 0L
                    hasAny = true
                }
                '千' -> {
                    section += (if (number == 0L) 1L else number) * 1000L
                    number = 0L
                    hasAny = true
                }
                '万' -> {
                    section += number
                    total += (if (section == 0L) 1L else section) * 10_000L
                    section = 0L
                    number = 0L
                    hasAny = true
                }
                in '0'..'9' -> {
                    number = number * 10 + (ch - '0')
                    hasAny = true
                }
            }
        }
        if (!hasAny) return null
        return total + section + number
    }

    private fun detectAccount(text: String, knownAccountNames: List<String> = emptyList()): String {
        // 1. User's actual custom/configured account names first (longest match wins, e.g. "校园卡" / "招商工资卡")
        val customMatch = knownAccountNames
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 2 }
            .sortedByDescending { it.length }
            .firstOrNull { text.contains(it, ignoreCase = true) }
        if (!customMatch.isNullOrBlank()) return customMatch

        // 2. Built-in channel & bank keywords
        for ((kw, hint) in accountHints) {
            if (text.contains(kw, ignoreCase = true)) return hint
        }
        return ""
    }

    private fun detectCurrency(text: String): String {
        val lower = text.lowercase()
        for ((kw, code) in currencyHints) {
            if (lower.contains(kw)) return code
        }
        return "CNY"
    }

    private fun extractMerchant(text: String): String? {
        for (p in MERCHANT_PATTERNS) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    /**
     * Distills a verbose conversational accounting sentence (e.g. "拼多多用微信支付买了双棉鞋，11.95元"
     * or "美团月付23块钱买了晚饭") into a concise 2–8 char title ("棉鞋", "晚饭", "买菜", "黄焖鸡"),
     * while leaving clean OCR/merchant product names ("香满堂麻辣香锅", "瑞幸咖啡生椰拿铁") untouched.
     */
    fun distillConciseTitle(
        rawNote: String,
        fallback: String,
        matchedAccountName: String = "",
        categoryId: String = "",
        timestampMillis: Long? = null
    ): String {
        val trimmed = SmartTaggingEngine.stripExplicitTagTokens(rawNote).trim()
        if (trimmed.isBlank()) {
            return if (categoryId == "food" && timestampMillis != null) {
                SmartTaggingEngine.inferMealTagForTimestamp(timestampMillis)
            } else {
                fallback
            }
        }
        // Fast-path: clean short merchant/product names without conversational filler stay untouched!
        if (!CONVERSATIONAL_TITLE_TRIGGER_REGEX.containsMatchIn(trimmed) &&
            !NOTE_NUMERIC_STRIP_REGEX.containsMatchIn(trimmed)
        ) {
            return trimmed.trim(' ', '，', ',', '。', '：', ':', '、', '#').take(24).ifBlank { fallback }
        }

        var cleaned = trimmed
            .replace(colloquialYuanJiaoFenRegex, " ")
            .replace(chineseSimpleYuanRegex, " ")
            .replace(colloquialJiaoOnlyRegex, " ")
            .replace(NOTE_NUMERIC_STRIP_REGEX, " ")
            .replace(PAYMENT_CHANNEL_PHRASE_REGEX, " ")
            .replace(NOTE_FILLER_STRIP_REGEX, " ")

        if (matchedAccountName.length >= 2) {
            val withoutAcct = cleaned.replace(matchedAccountName, " ").trim()
            if (withoutAcct.length >= 2) {
                cleaned = withoutAcct
            }
        }

        // Strip shopping/origin platform wrapper phrases (they already live in tags like #拼多多 #美团)
        val withoutPlatform = cleaned.replace(PLATFORM_PREFIX_IN_SENTENCE_REGEX, " ").trim()
        if (withoutPlatform.replace(EXTRA_SPACE_REGEX, "").length >= 2) {
            cleaned = withoutPlatform
        }

        // Strip conversational verbs + classifiers ("买了双棉鞋" -> "棉鞋", "买了晚饭" -> "晚饭")
        // while protecting intact 2-char action nouns like "买菜", "吃饭", "打车", "买药", "买书".
        val withoutVerbClassifier = cleaned
            .replace(ACTION_VERB_WITH_CLASSIFIER_REGEX, " ")
            .replace(ACTION_VERB_LE_REGEX, " ")
            .trim()
        if (withoutVerbClassifier.replace(EXTRA_SPACE_REGEX, "").length >= 2) {
            cleaned = withoutVerbClassifier
        }

        var normalized = cleaned
            .replace(EXTRA_SPACE_REGEX, " ")
            .trim(' ', '，', ',', '。', '：', ':', '、', '#', '！', '!', '？', '?')
        normalized = LEADING_CONNECTOR_TRIM_REGEX.replace(normalized, "").trim()
        normalized = TRAILING_PARTICLE_TRIM_REGEX.replace(normalized, "").trim()
        normalized = normalized.trim(' ', '，', ',', '。', '：', ':', '、', '#')

        // Collapse spaces between Chinese characters left behind by stripped middle tokens
        if (normalized.contains(' ')) {
            val compact = normalized.replace(" ", "")
            if (compact.length in 2..16) {
                normalized = compact
            }
        }

        if (normalized.length < 2) {
            return when {
                categoryId == "food" && timestampMillis != null ->
                    SmartTaggingEngine.inferMealTagForTimestamp(timestampMillis)
                else -> fallback
            }
        }
        return normalized.take(18)
    }

    private fun buildCleanNote(
        clause: String,
        fallback: String,
        matchedAccountName: String = "",
        categoryId: String = "",
        timestampMillis: Long? = null
    ): String = distillConciseTitle(
        rawNote = clause,
        fallback = fallback,
        matchedAccountName = matchedAccountName,
        categoryId = categoryId,
        timestampMillis = timestampMillis
    )
}

data class ParsedNotificationRecord(
    val sourceApp: String,
    val accountHint: String,
    val merchant: String,
    val amount: Double,
    val type: String,
    val categoryId: String,
    val rawText: String,
    val tags: List<String> = emptyList()
)
