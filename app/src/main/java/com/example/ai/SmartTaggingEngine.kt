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

    private const val MAX_AUTO_TAGS = 6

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

    private data class PlatformTagRule(
        val tag: String,
        val keywords: List<String>,
        val isOnlineShopping: Boolean = false,
        val isShoppingCategory: Boolean = false,
        val extraTag: String? = null
    )

    private val PLATFORM_TAG_RULES = listOf(
        PlatformTagRule("拼多多", listOf("拼多多", "多多支付", "上海寻梦", "pinduoduo"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("淘宝", listOf("淘宝", "淘天", "taobao"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("天猫", listOf("天猫", "tmall"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("京东", listOf("京东", "京东商城", "jd.com"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("抖音", listOf("抖音", "抖音商城", "抖音支付", "抖音月付", "douyin"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("小红书", listOf("小红书", "xhs"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("得物", listOf("得物", "毒app"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("闲鱼", listOf("闲鱼"), isOnlineShopping = true, isShoppingCategory = false),
        PlatformTagRule("唯品会", listOf("唯品会"), isOnlineShopping = true, isShoppingCategory = true),
        PlatformTagRule("美团", listOf("美团", "美团外卖", "美团月付", "meituan"), isOnlineShopping = false, isShoppingCategory = false),
        PlatformTagRule("饿了么", listOf("饿了么", "ele.me"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "外卖"),
        PlatformTagRule("盒马", listOf("盒马"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "买菜"),
        PlatformTagRule("叮咚买菜", listOf("叮咚买菜", "叮咚"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "买菜"),
        PlatformTagRule("朴朴超市", listOf("朴朴超市", "朴朴"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "买菜"),
        PlatformTagRule("山姆", listOf("山姆"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "超市"),
        PlatformTagRule("滴滴", listOf("滴滴", "滴滴出行"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "打车"),
        PlatformTagRule("高德", listOf("高德打车", "高德出行"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "打车"),
        PlatformTagRule("12306", listOf("12306", "铁路12306"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "旅行"),
        PlatformTagRule("携程", listOf("携程"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "旅行"),
        PlatformTagRule("飞猪", listOf("飞猪"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "旅行"),
        PlatformTagRule("去哪儿", listOf("去哪儿"), isOnlineShopping = false, isShoppingCategory = false, extraTag = "旅行")
    )

    private val MEAL_TRIGGERS = listOf(
        "吃饭", "干饭", "黄焖鸡", "米饭", "盖饭", "盖浇饭", "炒菜", "快餐", "盒饭", "便当",
        "拉面", "面条", "米粉", "米线", "螺蛳粉", "酸辣粉", "麻辣烫", "麻辣香锅", "香锅", "冒菜", "火锅", "烤肉",
        "烧烤", "炸鸡", "汉堡", "披萨", "寿司", "日料", "韩餐", "湘菜", "川菜", "粤菜", "西餐",
        "沙县", "兰州拉面", "麦当劳", "肯德基", "汉堡王", "必胜客", "塔斯汀", "华莱士",
        "包子", "豆浆", "油条", "煎饼", "粥", "饺子", "馄饨", "云吞", "轻食", "沙拉", "食堂",
        "早饭", "早餐", "午饭", "午餐", "中饭", "晚饭", "晚餐", "夜宵", "宵夜", "聚餐", "下馆子"
    )

    private val GROCERY_ONLY_TRIGGERS = listOf(
        "买菜", "菜市场", "生鲜", "农鲜", "叮咚买菜", "朴朴", "蔬菜", "青菜", "猪肉", "牛肉", "排骨", "鸡蛋", "海鲜"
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
        "淘宝", "天猫", "京东", "拼多多", "网购", "抖音商城", "得物", "小红书", "唯品会", "快递", "运费"
    )

    private val CLOTHES_TRIGGERS = listOf(
        "衣服", "裤子", "外套", "棉鞋", "拖鞋", "运动鞋", "球鞋", "皮鞋", "靴子", "凉鞋", "鞋",
        "袜子", "内衣", "t恤", "卫衣", "毛衣", "羽绒服", "冲锋衣", "衬衫", "连衣裙", "裙子",
        "牛仔裤", "帽子", "围巾", "包包", "穿搭", "优衣库", "zara", "耐克", "阿迪"
    )

    private val FRUIT_TRIGGERS = listOf(
        "水果", "百果园", "鲜丰水果", "草莓", "车厘子", "西瓜", "葡萄", "芒果", "榴莲", "橘子", "香蕉", "橙子"
    )

    private val SNACK_TRIGGERS = listOf(
        "零食", "薯片", "坚果", "巧克力", "辣条", "饼干", "卤味", "鸭脖", "周黑鸭", "绝味", "良品铺子", "三只松鼠"
    )

    private val BEAUTY_TRIGGERS = listOf(
        "护肤", "化妆品", "口红", "面膜", "防晒", "洗面奶", "精华", "乳液", "粉底", "眉笔", "眼影"
    )

    private val DIGITAL_TRIGGERS = listOf(
        "耳机", "充电器", "数据线", "键盘", "鼠标", "平板", "显示器", "充电宝", "手机壳", "钢化膜", "数码"
    )

    private val DAILY_TRIGGERS = listOf(
        "纸巾", "抽纸", "卫生纸", "洗衣液", "洗洁精", "牙膏", "牙刷", "垃圾袋", "湿巾", "日用品", "洗发水", "沐浴露"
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
     * 5. Origin platform tags (拼多多/淘宝/京东/抖音/美团/饿了么/小红书/盒马/叮咚买菜/etc.)
     * 6. Guaranteed time-based meal tag (早餐/午餐/晚餐) for dining expenses + rich item sub-tags (购物/服饰/买菜/etc.)
     */
    fun inferTags(
        rawText: String,
        categoryId: String,
        type: String,
        existingTags: List<String> = emptyList(),
        learnedTags: List<String> = emptyList(),
        knownUserTags: List<String> = emptyList(),
        timestampMillis: Long? = null,
        originPlatform: String = ""
    ): List<String> {
        val result = LinkedHashSet<String>()
        fun addTag(tag: String, forceSlot: Boolean = false) {
            val clean = tag.trim().removePrefix("#").take(14)
            if (clean.isBlank()) return
            if (clean in result) return
            if (result.size < MAX_AUTO_TAGS) {
                result.add(clean)
            } else if (forceSlot && result.isNotEmpty()) {
                val last = result.last()
                result.remove(last)
                result.add(clean)
            }
        }

        // 0. User-typed explicit `#标签` / `标签：xxx` ALWAYS come first
        extractExplicitHashtags(rawText).forEach { addTag(it) }
        // 1. User-learned tags
        learnedTags.forEach { addTag(it) }
        // 2. Preserve existing/AI-supplied valid tags
        existingTags.forEach { addTag(it) }

        val combinedText = buildString {
            append(rawText.trim())
            if (originPlatform.isNotBlank() && !rawText.contains(originPlatform, ignoreCase = true)) {
                if (isNotEmpty()) append(' ')
                append(originPlatform.trim())
            }
        }.trim()

        if (combinedText.isBlank()) {
            if (type == "EXPENSE" && categoryId == "food") {
                addTag("吃饭")
                if (timestampMillis != null && result.none { it in MEAL_TIME_TAGS }) {
                    addTag(inferMealTagForTimestamp(timestampMillis), forceSlot = true)
                }
            }
            return result.toList()
        }
        val text = combinedText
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
            for (rule in PLATFORM_TAG_RULES) {
                if (rule.keywords.any { lower.contains(it) }) {
                    addTag(rule.tag)
                    if (rule.isOnlineShopping) addTag("网购")
                    break
                }
            }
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
            !text.contains("吃") && !text.contains("饭") && !text.contains("餐") && !text.contains("外卖")

        val isMealContext = !isGroceryOnly && (
            categoryId == "food" ||
                MEAL_TRIGGERS.any { text.contains(it) } ||
                (text.contains("吃") && !text.contains("药") && !text.contains("醋"))
            )

        // 4. Meal & guaranteed time-based meal tag (highest priority for food expenses so it is NEVER crowded out!)
        if (isGroceryOnly) {
            addTag("买菜")
        } else if (isMealContext) {
            addTag("吃饭")
            val explicitMealTag = when {
                BREAKFAST_TRIGGERS.any { text.contains(it) } -> "早餐"
                LUNCH_TRIGGERS.any { text.contains(it) } -> "午餐"
                LATE_NIGHT_TRIGGERS.any { text.contains(it) } -> "夜宵"
                DINNER_TRIGGERS.any { text.contains(it) } || EVENING_TIME_TRIGGERS.any { text.contains(it) } -> "晚餐"
                else -> null
            }
            if (explicitMealTag != null) {
                addTag(explicitMealTag, forceSlot = true)
            } else if (timestampMillis != null && result.none { it in MEAL_TIME_TAGS }) {
                addTag(inferMealTagForTimestamp(timestampMillis), forceSlot = true)
            }
            if (text.contains("食堂")) addTag("食堂")
        }

        // 5. Origin Platform Tags (e.g. 拼多多 / 淘宝 / 天猫 / 京东 / 抖音 / 美团 / 饿了么 / 小红书 / 盒马 / 叮咚买菜)
        var matchedShoppingPlatform = false
        for (rule in PLATFORM_TAG_RULES) {
            if (rule.keywords.any { lower.contains(it) }) {
                addTag(rule.tag)
                if (rule.isOnlineShopping && !isMealContext) {
                    addTag("网购")
                }
                if (rule.isShoppingCategory && !isMealContext && !isGroceryOnly) {
                    matchedShoppingPlatform = true
                }
                if (rule.extraTag != null) {
                    addTag(rule.extraTag)
                }
            }
        }

        // 6. Rich Item & Category Sub-Tags (购物 / 服饰 / 买菜 / 水果 / 零食 / 美妆 / 数码 / 日用)
        val isClothes = categoryId == "clothes" || CLOTHES_TRIGGERS.any { lower.contains(it) }
        val isFruit = categoryId == "fruit" || FRUIT_TRIGGERS.any { text.contains(it) }
        val isSnack = categoryId == "snack" || SNACK_TRIGGERS.any { text.contains(it) }
        val isBeauty = categoryId == "beauty" || BEAUTY_TRIGGERS.any { text.contains(it) }
        val isDigital = categoryId == "digital" || DIGITAL_TRIGGERS.any { lower.contains(it) }
        val isDaily = categoryId == "daily" || DAILY_TRIGGERS.any { text.contains(it) }

        if (matchedShoppingPlatform || categoryId == "shopping") addTag("购物")
        if (isClothes) addTag("服饰")
        if (isFruit) addTag("水果")
        if (isSnack) addTag("零食")
        if (isBeauty) addTag("美妆")
        if (isDigital) addTag("数码")
        if (isDaily) addTag("日用")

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
        if (ONLINE_SHOPPING_TRIGGERS.any { text.contains(it) } && !isMealContext) addTag("网购")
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
