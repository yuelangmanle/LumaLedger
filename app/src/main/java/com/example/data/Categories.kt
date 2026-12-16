package com.example.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.components.LumaIcons
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class CategoryInfo(
    val id: String,
    val name: String,
    val type: String, // "EXPENSE" or "INCOME"
    val icon: ImageVector,
    val color: Color,
    val keywords: List<String>,
    val isCustom: Boolean = false,
    val iconKey: String = ""
)

@Immutable
data class CustomCategorySpec(
    val id: String,
    val name: String,
    val type: String, // "EXPENSE" or "INCOME"
    val iconKey: String,
    val colorHex: Long
) {
    fun toCategoryInfo(): CategoryInfo = CategoryInfo(
        id = id,
        name = name,
        type = type,
        icon = LumaIcons.categoryIconByKey(iconKey),
        color = Color(colorHex),
        keywords = listOf(name),
        isCustom = true,
        iconKey = iconKey
    )

    companion object {
        fun serializeList(list: List<CustomCategorySpec>): String {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("type", c.type)
                    put("iconKey", c.iconKey)
                    put("colorHex", c.colorHex)
                })
            }
            return arr.toString()
        }

        fun deserializeList(json: String?): List<CustomCategorySpec> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id", "").trim()
                    val name = o.optString("name", "").trim()
                    if (id.isBlank() || name.isBlank()) return@mapNotNull null
                    CustomCategorySpec(
                        id = id,
                        name = name,
                        type = if (o.optString("type").equals("INCOME", true)) "INCOME" else "EXPENSE",
                        iconKey = o.optString("iconKey", "star"),
                        colorHex = o.optLong("colorHex", 0xFF4A6580L)
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val name: String,
    val defaultRateToCny: Double
)

data class AchievementBadge(
    val id: String,
    val title: String,
    val description: String,
    val accentColor: Color,
    val icon: ImageVector
)

object FinanceCatalog {
    /**
     * Curated low-saturation architectural Morandi palette for custom categories.
     */
    val customColorPalette: List<Long> = listOf(
        0xFFB85A4AL, // 暖陶红
        0xFFB37D3BL, // 琥珀金
        0xFF3E7859L, // 苍松绿
        0xFF3F7378L, // 青瓷青
        0xFF4A6580L, // 雾岚蓝
        0xFF575B7DL, // 暮山紫
        0xFF7A5C7EL, // 梅子紫
        0xFF9E5668L, // 绛莓红
        0xFF8C6B4FL, // 焦糖棕
        0xFF5F6A6AL  // 磐石灰
    )

    val builtInExpenseCategories: List<CategoryInfo> = listOf(
        CategoryInfo(
            "food", "餐饮", "EXPENSE", LumaIcons.Restaurant, Color(0xFFB85A4A),
            listOf(
                "餐饮", "餐", "饭", "吃饭", "吃", "外卖", "美团", "饿了么", "火锅", "拉面", "面条", "牛肉面", "米线", "米粉",
                "黄焖鸡", "米饭", "盖浇饭", "炒菜", "快餐", "盒饭", "便当", "包子", "饺子", "馄饨", "早饭", "早餐", "午饭", "午餐",
                "晚饭", "晚餐", "夜宵", "宵夜", "烧烤", "烤肉", "烤鱼", "酸菜鱼", "麻辣烫", "麻辣香锅", "香锅", "冒菜", "砂锅",
                "螺蛳粉", "酸辣粉", "炸鸡", "汉堡", "披萨", "寿司",
                "麦当劳", "肯德基", "汉堡王", "必胜客", "沙县", "兰州拉面", "食堂", "买菜", "菜市场", "生鲜", "农鲜"
            )
        ),
        CategoryInfo(
            "drink", "咖啡奶茶", "EXPENSE", LumaIcons.MilkTea, Color(0xFFB37D3B),
            listOf(
                "奶茶", "咖啡", "星巴克", "瑞幸", "库迪", "喜茶", "霸王茶姬", "奈雪", "蜜雪", "蜜雪冰城",
                "古茗", "茶百道", "一点点", "沪上阿姨", "书亦", "益禾堂", "茶颜悦色", "CoCo", "饮料", "拿铁",
                "美式", "生椰", "果茶", "柠檬水", "下午茶", "饮品", "冰美式"
            )
        ),
        CategoryInfo(
            "snacks", "零食", "EXPENSE", LumaIcons.Cookie, Color(0xFFC28246),
            listOf("零食", "薯片", "面包", "蛋糕", "甜品", "糖果", "巧克力", "饼干", "冰淇淋", "雪糕", "良品铺子", "三只松鼠", "好利来", "烘焙", "糕点")
        ),
        CategoryInfo(
            "fruit", "水果", "EXPENSE", LumaIcons.AppleFruit, Color(0xFF5B8A4E),
            listOf("水果", "苹果", "香蕉", "西瓜", "草莓", "葡萄", "芒果", "车厘子", "百果园", "鲜丰水果", "橘子", "橙子", "榴莲")
        ),
        CategoryInfo(
            "transport", "交通", "EXPENSE", LumaIcons.DirectionsBus, Color(0xFF4A6580),
            listOf("地铁", "公交", "打车", "滴滴", "高德打车", "网约车", "出租", "高铁", "火车", "12306", "机票", "加油", "停车", "高速", "ETC", "共享单车", "哈啰", "通行", "充电桩", "洗车")
        ),
        CategoryInfo(
            "daily", "日用", "EXPENSE", LumaIcons.ShoppingCart, Color(0xFF557A74),
            listOf("日用", "超市", "便利店", "711", "全家", "罗森", "纸巾", "洗衣液", "牙膏", "洗发水", "沐浴露", "抽纸", "垃圾袋", "盒马", "山姆", "沃尔玛", "永辉", "胖东来")
        ),
        CategoryInfo(
            "shopping", "购物", "EXPENSE", LumaIcons.ShoppingBag, Color(0xFF9E5668),
            listOf("淘宝", "天猫", "京东", "拼多多", "抖音", "得物", "小红书", "购物", "商场", "网购", "快递", "百货", "义乌", "名创优品")
        ),
        CategoryInfo(
            "clothes", "服饰", "EXPENSE", LumaIcons.Checkroom, Color(0xFF8C5873),
            listOf(
                "衣服", "裤子", "牛仔裤", "外套", "羽绒服", "冲锋衣", "毛衣", "T恤", "卫衣", "裙子",
                "鞋", "棉鞋", "拖鞋", "皮鞋", "靴子", "雪地靴", "板鞋", "球鞋", "运动鞋",
                "袜子", "内衣", "帽子", "围巾", "手套", "包", "背包", "优衣库", "ZARA", "服饰", "穿搭"
            )
        ),
        CategoryInfo(
            "beauty", "美妆", "EXPENSE", LumaIcons.SparkleFace, Color(0xFFB5697A),
            listOf("化妆品", "护肤", "面膜", "防晒", "洗面奶", "口红", "粉底", "理发", "剪头", "美甲", "美发", "美容", "香水")
        ),
        CategoryInfo(
            "digital", "数码", "EXPENSE", LumaIcons.Smartphone, Color(0xFF4B627A),
            listOf("数码", "手机", "耳机", "电脑", "平板", "iPad", "键盘", "鼠标", "充电器", "数据线", "手机壳", "贴膜", "显卡", "相机", "Apple")
        ),
        CategoryInfo(
            "housing", "居家", "EXPENSE", Icons.Rounded.Home, Color(0xFF575B7D),
            listOf("房租", "房贷", "物业", "家具", "家电", "维修", "装修", "保洁", "家政", "床上用品", "宜家")
        ),
        CategoryInfo(
            "utilities", "水电通讯", "EXPENSE", LumaIcons.Bolt, Color(0xFF5C748C),
            listOf("水电", "电费", "水费", "燃气", "煤气", "宽带", "网费", "话费", "流量", "充话费", "移动", "联通", "电信", "暖气")
        ),
        CategoryInfo(
            "entertainment", "娱乐", "EXPENSE", LumaIcons.SportsEsports, Color(0xFF7A5C7E),
            listOf("电影", "游戏", "充值", "Steam", "王者", "原神", "会员", "视频", "B站", "爱奇艺", "腾讯视频", "音乐", "网易云", "QQ音乐", "演出", "演唱会", "KTV", "剧本杀", "密室", "iCloud", "Netflix", "Spotify", "订阅")
        ),
        CategoryInfo(
            "sport", "运动", "EXPENSE", LumaIcons.FitnessCenter, Color(0xFF3E7A65),
            listOf("健身", "健身房", "游泳", "羽毛球", "篮球", "乒乓球", "跑步", "瑜伽", "球拍", "蛋白粉", "运动")
        ),
        CategoryInfo(
            "pet", "宠物", "EXPENSE", LumaIcons.Pets, Color(0xFF9C7248),
            listOf("宠物", "猫粮", "狗粮", "猫砂", "铲屎", "宠物医院", "洗澡", "驱虫", "猫咪", "小狗")
        ),
        CategoryInfo(
            "medical", "医疗", "EXPENSE", LumaIcons.LocalHospital, Color(0xFF3E7859),
            listOf("医院", "买药", "药店", "药房", "体检", "牙科", "挂号", "医疗", "保健", "门诊", "看病", "感冒药", "维生素")
        ),
        CategoryInfo(
            "study", "学习", "EXPENSE", LumaIcons.School, Color(0xFF4B7888),
            listOf("书", "买书", "课程", "学费", "培训", "考试", "报名费", "文具", "打印", "复印", "资料", "AI会员", "会员课")
        ),
        CategoryInfo(
            "travel", "旅行", "EXPENSE", LumaIcons.Flight, Color(0xFF3F7378),
            listOf("酒店", "民宿", "景点", "门票", "旅游", "旅行", "签证", "航空", "免税", "携程", "去哪儿", "飞猪")
        ),
        CategoryInfo(
            "social", "人情", "EXPENSE", LumaIcons.CardGiftcard, Color(0xFFA65564),
            listOf("发红包", "送礼", "礼物", "请客", "聚餐", "随份子", "份子钱", "孝敬", "给爸妈", "转给")
        ),
        CategoryInfo("other_exp", "其他", "EXPENSE", LumaIcons.ReceiptLong, Color(0xFF7D7A74), emptyList())
    )

    val builtInIncomeCategories: List<CategoryInfo> = listOf(
        CategoryInfo(
            "salary", "工资", "INCOME", LumaIcons.Work, Color(0xFF287050),
            listOf("工资", "发薪", "发工资", "薪资", "底薪", "月薪", "薪水")
        ),
        CategoryInfo(
            "bonus", "奖金", "INCOME", LumaIcons.AutoAwesome, Color(0xFF9A7B4F),
            listOf("奖金", "年终奖", "绩效", "提成", "津贴", "补贴", "奖学金")
        ),
        CategoryInfo(
            "part_time", "兼职", "INCOME", LumaIcons.Star, Color(0xFF3F7378),
            listOf("兼职", "副业", "外包", "私活", "稿费", "打赏", "家教", "劳务")
        ),
        CategoryInfo(
            "allowance", "生活费", "INCOME", LumaIcons.Favorite, Color(0xFFB3685A),
            listOf("生活费", "零花钱", "爸爸转", "妈妈转", "爸转", "妈转", "家里转", "父母转", "家长转")
        ),
        CategoryInfo(
            "gift_in", "红包转账", "INCOME", LumaIcons.CardGiftcard, Color(0xFF9E5668),
            listOf("收到红包", "领红包", "收红包", "礼金", "收款", "收转账", "转给我", "给我转", "中奖", "压岁钱", "红包")
        ),
        CategoryInfo(
            "reimburse_in", "报销退款", "INCOME", LumaIcons.Payments, Color(0xFF3A6B6E),
            listOf("报销", "AA", "回款", "退款", "退货", "返现", "还钱", "赔付", "退费")
        ),
        CategoryInfo(
            "invest", "理财", "INCOME", LumaIcons.TrendingUp, Color(0xFF4A6580),
            listOf("理财", "基金", "股票", "利息", "分红", "收益", "余额宝", "定存")
        ),
        CategoryInfo(
            "secondhand", "闲置", "INCOME", LumaIcons.Storefront, Color(0xFF6B7B58),
            listOf("闲鱼", "转转", "闲置", "卖掉", "二手", "回血")
        ),
        CategoryInfo("other_inc", "其他收入", "INCOME", LumaIcons.Savings, Color(0xFF575B7D), emptyList())
    )

    private data class LoweredKeywordEntry(
        val category: CategoryInfo,
        val loweredKeywords: List<String>
    )

    private data class CatalogSnapshot(
        val customSpecsSignature: List<CustomCategorySpec>,
        val customCategories: List<CategoryInfo>,
        val expenseCategories: List<CategoryInfo>,
        val incomeCategories: List<CategoryInfo>,
        val allCategories: List<CategoryInfo>,
        val byId: Map<String, CategoryInfo>,
        val customExpenseEntries: List<LoweredKeywordEntry>,
        val customIncomeEntries: List<LoweredKeywordEntry>
    )

    private val builtInExpenseEntries: List<LoweredKeywordEntry> = builtInExpenseCategories.map { cat ->
        LoweredKeywordEntry(cat, cat.keywords.mapNotNull { it.trim().takeIf(String::isNotEmpty)?.lowercase() })
    }

    private val builtInIncomeEntries: List<LoweredKeywordEntry> = builtInIncomeCategories.map { cat ->
        LoweredKeywordEntry(cat, cat.keywords.mapNotNull { it.trim().takeIf(String::isNotEmpty)?.lowercase() })
    }

    private fun buildSnapshot(specs: List<CustomCategorySpec>): CatalogSnapshot {
        val customInfos = specs.map { it.toCategoryInfo() }
        val customExp = customInfos.filter { it.type == "EXPENSE" }
        val customInc = customInfos.filter { it.type == "INCOME" }
        val expAll = builtInExpenseCategories.dropLast(1) + customExp + builtInExpenseCategories.last()
        val incAll = builtInIncomeCategories.dropLast(1) + customInc + builtInIncomeCategories.last()
        val all = expAll + incAll
        val map = HashMap<String, CategoryInfo>(all.size * 2)
        all.forEach { map[it.id] = it }
        return CatalogSnapshot(
            customSpecsSignature = specs,
            customCategories = customInfos,
            expenseCategories = expAll,
            incomeCategories = incAll,
            allCategories = all,
            byId = map,
            customExpenseEntries = customExp.map { c ->
                LoweredKeywordEntry(c, c.keywords.mapNotNull { it.trim().takeIf(String::isNotEmpty)?.lowercase() })
            },
            customIncomeEntries = customInc.map { c ->
                LoweredKeywordEntry(c, c.keywords.mapNotNull { it.trim().takeIf(String::isNotEmpty)?.lowercase() })
            }
        )
    }

    @Volatile
    private var snapshot: CatalogSnapshot = buildSnapshot(emptyList())

    fun setCustomCategories(specs: List<CustomCategorySpec>) {
        if (snapshot.customSpecsSignature == specs) return
        snapshot = buildSnapshot(specs)
    }

    val expenseCategories: List<CategoryInfo>
        get() = snapshot.expenseCategories

    val incomeCategories: List<CategoryInfo>
        get() = snapshot.incomeCategories

    val allCategories: List<CategoryInfo>
        get() = snapshot.allCategories

    fun findCategoryOrNull(id: String): CategoryInfo? =
        snapshot.byId[id]

    fun findCategory(id: String): CategoryInfo =
        snapshot.byId[id] ?: builtInExpenseCategories.last()

    fun findCategoryForType(id: String, type: String): CategoryInfo =
        snapshot.byId[id] ?: if (type == "INCOME") builtInIncomeCategories.last() else builtInExpenseCategories.last()

    fun guessCategory(text: String, type: String): CategoryInfo {
        val snap = snapshot
        val isIncome = type == "INCOME"
        val lower = text.lowercase()
        val customEntries = if (isIncome) snap.customIncomeEntries else snap.customExpenseEntries
        for (entry in customEntries) {
            for (kw in entry.loweredKeywords) {
                if (lower.contains(kw)) return entry.category
            }
        }

        // Score built-in categories: concrete item keywords always outrank generic e-commerce platform names
        // (e.g., "拼多多买了双棉鞋" -> clothes instead of shopping, while bare "拼多多 19.25" -> shopping).
        val builtInEntries = if (isIncome) builtInIncomeEntries else builtInExpenseEntries
        var bestCat: CategoryInfo? = null
        var bestScore = 0
        for (entry in builtInEntries) {
            for (kw in entry.loweredKeywords) {
                if (lower.contains(kw)) {
                    val isGenericPlatform = entry.category.id == "shopping" && kw in GENERIC_SHOPPING_PLATFORM_KEYWORDS
                    val score = if (isGenericPlatform) 1 else (kw.length * 10)
                    if (score > bestScore) {
                        bestScore = score
                        bestCat = entry.category
                    }
                }
            }
        }
        return bestCat ?: if (isIncome) builtInIncomeCategories.last() else builtInExpenseCategories.last()
    }

    private val GENERIC_SHOPPING_PLATFORM_KEYWORDS = setOf(
        "淘宝", "天猫", "京东", "拼多多", "抖音", "得物", "小红书", "网购", "购物", "快递", "百货"
    )

    val currencies = listOf(
        CurrencyInfo("CNY", "¥", "人民币", 1.0),
        CurrencyInfo("USD", "$", "美元", 7.24),
        CurrencyInfo("JPY", "¥", "日元", 0.048),
        CurrencyInfo("EUR", "€", "欧元", 7.82),
        CurrencyInfo("HKD", "HK$", "港币", 0.93),
        CurrencyInfo("GBP", "£", "英镑", 9.18)
    )

    private val currenciesByCode: Map<String, CurrencyInfo> = currencies.associateBy { it.code }

    fun findCurrency(code: String): CurrencyInfo =
        currenciesByCode[code] ?: currencies.first()

    val badges = listOf(
        AchievementBadge("first_record", "初露锋芒", "完成人生第一笔文文拾光记录", Color(0xFF4A6580), LumaIcons.AutoAwesome),
        AchievementBadge("streak_3", "三日微光", "连续记账打卡达到 3 天", Color(0xFF9A7B4F), LumaIcons.TrendingUp),
        AchievementBadge("streak_7", "七日连胜", "连续记账打卡达到 7 天", Color(0xFFB85A4A), LumaIcons.Work),
        AchievementBadge("ai_pioneer", "AI 整理先锋", "使用 AI 速记或一段话批量整理入账", Color(0xFF7A5C7E), LumaIcons.AutoAwesome),
        AchievementBadge("auto_master", "自动记账达人", "通过通知或手势完成自动记账确认", Color(0xFF3A6B6E), LumaIcons.ReceiptLong),
        AchievementBadge("goal_achiever", "心愿达成者", "点亮一个完整心愿储蓄罐", Color(0xFF287050), LumaIcons.Savings),
        AchievementBadge("budget_guard", "预算守门员", "设置分类月度预算守护现金流", Color(0xFF575B7D), LumaIcons.AccountBalance),
        AchievementBadge("asset_pilot", "资产领航员", "记录 10 笔以上账单并联动多账户", Color(0xFF4B7888), LumaIcons.AccountBalanceWallet)
    )

    val accountIconOptions: List<Pair<String, String>> = listOf(
        "wallet" to "钱包",
        "wechat" to "微信",
        "alipay" to "支付宝",
        "bank" to "银行卡",
        "credit" to "信用卡",
        "cash" to "现金",
        "savings" to "储蓄罐",
        "card_transit" to "交通卡",
        "invest" to "理财",
        "fund" to "基金",
        "ecny" to "数币",
        "gift" to "礼品卡",
        "phone" to "话费/电子",
        "home" to "家庭公用"
    )

    fun accountIcon(iconKey: String): ImageVector = when (iconKey) {
        "wallet" -> LumaIcons.AccountBalanceWallet
        "wechat" -> LumaIcons.AccountBalanceWallet
        "alipay" -> LumaIcons.Payments
        "bank" -> LumaIcons.AccountBalance
        "credit" -> LumaIcons.CreditCard
        "cash" -> LumaIcons.Payments
        "savings" -> LumaIcons.Savings
        "card_transit" -> LumaIcons.DirectionsBus
        "invest" -> LumaIcons.TrendingUp
        "fund" -> LumaIcons.Work
        "ecny" -> LumaIcons.Bolt
        "gift" -> LumaIcons.CardGiftcard
        "phone" -> LumaIcons.Smartphone
        "home" -> Icons.Rounded.Home
        else -> LumaIcons.AccountBalanceWallet
    }
}
