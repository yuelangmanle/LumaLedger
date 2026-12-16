package com.example.ai

import java.util.Calendar

/**
 * Deterministic, zero-allocation Chinese auto-tagging engine for everyday bookkeeping.
 *
 * Example:
 * - "今天中午吃了黄焖鸡，10块钱" (category = food) -> ["吃饭", "午餐"]
 * - "早饭包子豆浆12元微信" (category = food) -> ["吃饭", "早餐"]
 * - "美团外卖点了一杯霸王茶姬22块" (category = drink) -> ["奶茶", "外卖"]
 * - "晚上和同事聚餐吃火锅AA我付了136" (category = food) -> ["吃饭", "晚餐", "聚餐"]
 * - "爸爸转了200块给我" (type = INCOME) -> ["家人转账"]
 */
object SmartTaggingEngine {

    private const val MAX_AUTO_TAGS = 5

    /** Meal-period tags that are mutually exclusive with automatic time-based meal tagging. */
    val MEAL_TIME_TAGS: Set<String> = setOf("早餐", "午餐", "晚餐", "夜宵")

    /**
     * Infers the default Chinese meal-period tag (`早餐` / `午餐` / `晚餐`) from a timestamp:
     * - 04:00 ~ 10:29 -> 早餐
     * - 10:30 ~ 15:59 -> 午餐
     * - 16:00 ~ 03:59 -> 晚餐
     */
    fun inferMealTagForTimestamp(timestampMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return when {
            minutesOfDay in (4 * 60)..(10 * 60 + 29) -> "早餐"
            minutesOfDay in (10 * 60 + 30)..(15 * 60 + 59) -> "午餐"
            else -> "晚餐"
        }
    }

    private val MEAL_TRIGGERS = listOf(
        "吃饭", "干饭", "黄焖鸡", "米饭", "盖饭", "盖浇饭", "炒菜", "快餐", "盒饭", "便当",
        "拉面", "面条", "米粉", "米线", "螺蛳粉", "酸辣粉", "麻辣烫", "冒菜", "火锅", "烤肉",
        "烧烤", "炸鸡", "汉堡", "披萨", "寿司", "日料", "韩餐", "湘菜", "川菜", "粤菜", "西餐",
        "沙县", "兰州拉面", "麦当劳", "肯德基", "汉堡王", "必胜客", "塔斯汀", "华莱士",
        "包子", "豆浆", "油条", "煎饼", "粥", "饺子", "馄饨", "云吞", "轻食", "沙拉", "食堂",
        "早饭", "早餐", "午饭", "午餐", "中饭", "晚饭", "晚餐", "夜宵", "宵夜", "聚餐", "下馆子"
    )

    private val GROCERY_ONLY_TRIGGERS = listOf(
        "买菜", "菜市场", "生鲜", "农鲜", "叮咚买菜", "朴朴"
    )

    private val BREAKFAST_TRIGGERS = listOf(
        "早饭", "早餐", "早上吃", "清晨", "早晨", "包子", "豆浆", "油条", "煎饼果子", "早点", "早茶"
    )

    private val LUNCH_TRIGGERS = listOf(
        "中午", "午饭", "午餐", "中饭", "工作餐", "午间"
    )

    private val DINNER_TRIGGERS = listOf(
        "晚饭", "晚餐", "晚膳", "晚上吃", "今晚吃", "昨晚吃"
    )

    private val EVENING_TIME_TRIGGERS = listOf("晚上", "今晚", "昨晚", "傍晚")

    private val LATE_NIGHT_TRIGGERS = listOf(
        "夜宵", "宵夜", "半夜", "凌晨吃", "深夜食堂", "撸串"
    )

    private val DELIVERY_TRIGGERS = listOf(
        "外卖", "美团外卖", "饿了么", "京东外卖", "点外卖", "叫外卖", "配送费"
    )

    private val GATHERING_TRIGGERS = listOf(
        "聚餐", "请客", "团建", "聚会", "一起吃", "和朋友吃", "和同事吃", "跟朋友吃", "跟同事吃"
    )

    private val MILK_TEA_TRIGGERS = listOf(
        "奶茶", "喜茶", "霸王茶姬", "奈雪", "蜜雪", "古茗", "茶百道", "一点点",
        "沪上阿姨", "书亦", "益禾堂", "茶颜悦色", "coco", "果茶", "柠檬茶", "轻乳茶"
    )

    private val COFFEE_TRIGGERS = listOf(
        "咖啡", "瑞幸", "星巴克", "库迪", "luckin", "starbucks", "拿铁", "美式", "冰美式", "生椰", "卡布奇诺", "maner", "manner", "tims"
    )

    private val AFTERNOON_TEA_TRIGGERS = listOf(
        "下午茶", "甜品", "蛋糕", "烘焙", "好利来", "面包"
    )

    private val COMMUTE_TRIGGERS = listOf(
        "地铁", "公交", "通勤", "上班", "下班", "共享单车", "哈啰", "青桔", "早高峰", "晚高峰", "一卡通", "乘车码"
    )

    private val TAXI_TRIGGERS = listOf(
        "打车", "滴滴", "高德打车", "网约车", "出租车", "快车", "专车", "顺风车", "曹操出行", "T3出行"
    )

    private val TRAVEL_TRIGGERS = listOf(
        "高铁", "火车", "12306", "机票", "航空", "酒店", "民宿", "旅游", "旅行", "景点", "门票", "携程", "飞猪", "去哪儿"
    )

    private val ONLINE_SHOPPING_TRIGGERS = listOf(
        "淘宝", "天猫", "京东", "拼多多", "网购", "抖音商城", "得物", "小红书", "快递", "运费"
    )

    private val SUPERMARKET_TRIGGERS = listOf(
        "超市", "便利店", "711", "全家", "罗森", "山姆", "盒马", "沃尔玛", "永辉", "胖东来", "大润发", "屈臣氏"
    )

    private val FIXED_BILL_TRIGGERS = listOf(
        "房租", "房贷", "物业", "水电", "电费", "水费", "燃气", "煤气", "宽带", "网费", "话费", "流量", "暖气"
    )

    private val MEMBERSHIP_TRIGGERS = listOf(
        "会员", "vip", "月卡", "季卡", "年卡", "续费", "订阅", "icloud", "spotify", "netflix", "88vip", "plus会员"
    )

    private val FITNESS_TRIGGERS = listOf(
        "健身", "健身房", "游泳", "羽毛球", "篮球", "跑步", "瑜伽", "蛋白粉", "球馆"
    )

    private val PET_TRIGGERS = listOf(
        "宠物", "猫粮", "狗粮", "猫砂", "铲屎", "驱虫", "猫咪", "小狗"
    )

    private val STUDY_TRIGGERS = listOf(
        "买书", "书籍", "课程", "学费", "培训", "考试", "报名费", "文具", "学习", "资料"
    )

    private val MEDICAL_TRIGGERS = listOf(
        "医院", "买药", "药店", "药房", "体检", "牙科", "挂号", "门诊", "看病", "感冒药", "维生素", "医保"
    )

    private val SOCIAL_GIFT_TRIGGERS = listOf(
        "送礼", "礼物", "随份子", "份子钱", "发红包", "孝敬", "给爸妈"
    )

    private val FAMILY_INCOME_TRIGGERS = listOf(
        "爸爸", "妈妈", "老爸", "老妈", "爸转", "妈转", "父母", "家里", "家长", "生活费", "零花钱"
    )

    private val EXPLICIT_HASHTAG_REGEX = Regex("""#([\u4e00-\u9fa5A-Za-z0-9_-]{1,14})""")
    private val EXPLICIT_LABEL_TAG_REGEX = Regex("""(?:标签|tag)[：:]\s*([\u4e00-\u9fa5A-Za-z0-9_、,/| ]{1,36})""", RegexOption.IGNORE_CASE)
    private val LABEL_TAG_SPLIT_REGEX = Regex("""[、,/|\s]+""")

    /**
     * Extracts explicit user-typed tags such as `#下午茶`, `#报销`, `标签：出差、聚餐`.
     */
    fun extractExplicitHashtags(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        val found = LinkedHashSet<String>()
        EXPLICIT_HASHTAG_REGEX.findAll(rawText).forEach { m ->
            val tag = m.groupValues[1].trim().take(14)
            if (tag.isNotBlank()) found.add(tag)
        }
        EXPLICIT_LABEL_TAG_REGEX.findAll(rawText).forEach { m ->
            m.groupValues[1].split(LABEL_TAG_SPLIT_REGEX).forEach { part ->
                val tag = part.trim().removePrefix("#").take(14)
                if (tag.isNotBlank()) found.add(tag)
            }
        }
        return found.toList()
    }

    /**
     * Strips explicit `#标签` / `标签：xxx` tokens so the transaction note stays crisp and clean.
     */
    fun stripExplicitTagTokens(rawText: String): String {
        return rawText
            .replace(EXPLICIT_LABEL_TAG_REGEX, " ")
            .replace(EXPLICIT_HASHTAG_REGEX, " ")
    }

    /**
     * Computes clean, deduplicated Chinese tags for a transaction draft or notification.
     * Merges:
     * 1. Explicit `#标签` / `标签：xxx` typed by the user (highest priority)
     * 2. Learned user preference tags
     * 3. Existing / AI-returned tags
     * 4. Matched user custom tags (`knownUserTags`) mentioned in the sentence
     * 5. Deterministic domain-tuned semantic tags (meal, time-of-day, platform, lifestyle)
     */
    fun inferTags(
        rawText: String,
        categoryId: String,
        type: String,
        existingTags: List<String> = emptyList(),
        learnedTags: List<String> = emptyList(),
        knownUserTags: List<String> = emptyList(),
        timestampMillis: Long? = null
    ): List<String> {
        val result = LinkedHashSet<String>()
        fun addTag(tag: String) {
            val clean = tag.trim().removePrefix("#").take(14)
            if (clean.isNotBlank() && result.size < MAX_AUTO_TAGS) {
                result.add(clean)
            }
        }

        // 0. User-typed explicit `#标签` / `标签：xxx` ALWAYS come first
        extractExplicitHashtags(rawText).forEach { addTag(it) }
        // 1. User-learned tags
        learnedTags.forEach { addTag(it) }
        // 2. Preserve existing/AI-supplied valid tags
        existingTags.forEach { addTag(it) }

        val text = rawText.trim()
        if (text.isBlank()) {
            if (type == "EXPENSE" && categoryId == "food") {
                addTag("吃饭")
                if (timestampMillis != null && result.none { it in MEAL_TIME_TAGS }) {
                    addTag(inferMealTagForTimestamp(timestampMillis))
                }
            }
            return result.toList()
        }
        val lower = text.lowercase()

        // 3. Auto-attach any existing known user tag explicitly mentioned in the sentence (length >= 2)
        knownUserTags
            .asSequence()
            .map { it.trim().removePrefix("#") }
            .filter { it.length >= 2 }
            .sortedByDescending { it.length }
            .forEach { userTag ->
                if (lower.contains(userTag.lowercase())) addTag(userTag)
            }

        if (type == "REFUND") {
            addTag("退款")
            if (ONLINE_SHOPPING_TRIGGERS.any { text.contains(it) }) addTag("网购")
            return result.toList()
        }

        if (type == "INCOME") {
            if (FAMILY_INCOME_TRIGGERS.any { text.contains(it) } || categoryId == "allowance") {
                addTag("家人转账")
            }
            if (text.contains("工资") || text.contains("发薪") || categoryId == "salary") {
                addTag("工资")
            }
            if (text.contains("奖金") || text.contains("年终奖") || text.contains("绩效") || categoryId == "bonus") {
                addTag("奖金")
            }
            if (text.contains("报销")) addTag("报销")
            if (text.contains("退款") || text.contains("退货") || text.contains("返现")) addTag("退款")
            if (text.contains("红包")) addTag("红包")
            if (text.contains("兼职") || text.contains("副业") || text.contains("稿费") || text.contains("外包") || categoryId == "part_time") {
                addTag("兼职")
            }
            if (text.contains("闲鱼") || text.contains("二手") || text.contains("转转") || categoryId == "secondhand") {
                addTag("闲置回血")
            }
            if (text.contains("理财") || text.contains("利息") || text.contains("分红") || text.contains("基金") || categoryId == "invest") {
                addTag("理财收益")
            }
            return result.toList()
        }

        // --- EXPENSE AUTO-TAGGING ---
        val isGroceryOnly = GROCERY_ONLY_TRIGGERS.any { text.contains(it) } &&
            !text.contains("吃") && !text.contains("饭") && !text.contains("餐")

        val isMealContext = !isGroceryOnly && (
            categoryId == "food" ||
                MEAL_TRIGGERS.any { text.contains(it) } ||
                (text.contains("吃") && !text.contains("药") && !text.contains("醋"))
            )

        if (isGroceryOnly) {
            addTag("买菜")
        } else if (isMealContext) {
            addTag("吃饭")
            // Precision meal-time tagging (explicit text wins; otherwise auto-tag 早餐/午餐/晚餐 by transaction time)
            when {
                BREAKFAST_TRIGGERS.any { text.contains(it) } -> addTag("早餐")
                LUNCH_TRIGGERS.any { text.contains(it) } -> addTag("午餐")
                LATE_NIGHT_TRIGGERS.any { text.contains(it) } -> addTag("夜宵")
                DINNER_TRIGGERS.any { text.contains(it) } ||
                    EVENING_TIME_TRIGGERS.any { text.contains(it) } -> addTag("晚餐")
                categoryId == "food" && timestampMillis != null && result.none { it in MEAL_TIME_TAGS } -> {
                    addTag(inferMealTagForTimestamp(timestampMillis))
                }
            }
            if (text.contains("食堂")) addTag("食堂")
        }

        // Beverage / Dessert
        if (MILK_TEA_TRIGGERS.any { lower.contains(it) }) addTag("奶茶")
        if (COFFEE_TRIGGERS.any { lower.contains(it) }) addTag("咖啡")
        if (AFTERNOON_TEA_TRIGGERS.any { text.contains(it) }) addTag("下午茶")

        // Dining / Order Channel
        if (DELIVERY_TRIGGERS.any { text.contains(it) } || (text.contains("美团") && isMealContext)) {
            addTag("外卖")
        }
        if (GATHERING_TRIGGERS.any { text.contains(it) }) addTag("聚餐")

        // Transport & Travel
        if (COMMUTE_TRIGGERS.any { text.contains(it) }) addTag("通勤")
        if (TAXI_TRIGGERS.any { text.contains(it) }) addTag("打车")
        if (TRAVEL_TRIGGERS.any { text.contains(it) } || categoryId == "travel") addTag("旅行")

        // Shopping & Daily
        if (ONLINE_SHOPPING_TRIGGERS.any { text.contains(it) }) addTag("网购")
        if (SUPERMARKET_TRIGGERS.any { text.contains(it) }) addTag("超市")
        if (FIXED_BILL_TRIGGERS.any { text.contains(it) } || categoryId == "utilities") addTag("固定开支")
        if (MEMBERSHIP_TRIGGERS.any { lower.contains(it) }) addTag("会员")

        // Work / Reimburse / Lifestyle
        if (text.contains("出差") || text.contains("差旅")) addTag("出差")
        if (text.contains("报销") || text.contains("待报销") || text.contains("可报销")) addTag("报销")
        if (text.contains("AA", ignoreCase = true) || text.contains("平摊")) addTag("AA")
        if (text.contains("周末") || text.contains("周六") || text.contains("周日")) addTag("周末")
        if (text.contains("约会") || text.contains("对象") || text.contains("纪念日")) addTag("约会")
        if (FITNESS_TRIGGERS.any { text.contains(it) } || categoryId == "sport") addTag("健身")
        if (PET_TRIGGERS.any { text.contains(it) } || categoryId == "pet") addTag("宠物")
        if (STUDY_TRIGGERS.any { text.contains(it) } || categoryId == "study") addTag("学习")
        if (MEDICAL_TRIGGERS.any { text.contains(it) } || categoryId == "medical") addTag("医疗")
        if (SOCIAL_GIFT_TRIGGERS.any { text.contains(it) } || categoryId == "social") addTag("人情")

        return result.toList()
    }
}
