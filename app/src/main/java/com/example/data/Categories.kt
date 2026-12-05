package com.example.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.components.LumaIcons

data class CategoryInfo(
    val id: String,
    val name: String,
    val type: String, // "EXPENSE" or "INCOME"
    val icon: ImageVector,
    val color: Color,
    val keywords: List<String>
)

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
    val expenseCategories = listOf(
        CategoryInfo("food", "餐饮美食", "EXPENSE", LumaIcons.Restaurant, Color(0xFFB85A4A), listOf("餐", "饭", "外卖", "美团", "饿了么", "火锅", "拉面", "包子", "早饭", "午饭", "晚饭", "夜宵", "烤肉", "麦当劳", "肯德基", "超市", "买菜", "水果")),
        CategoryInfo("drink", "咖啡饮品", "EXPENSE", LumaIcons.Coffee, Color(0xFFB37D3B), listOf("咖啡", "星巴克", "瑞幸", "奶茶", "喜茶", "霸王茶姬", "蜜雪", "饮料", "拿铁", "下午茶", "茶")),
        CategoryInfo("transport", "交通出行", "EXPENSE", LumaIcons.DirectionsBus, Color(0xFF4A6580), listOf("地铁", "公交", "打车", "滴滴", "出租", "高铁", "火车", "机票", "加油", "停车", "高速", "共享单车", "通行")),
        CategoryInfo("shopping", "购物消费", "EXPENSE", LumaIcons.ShoppingBag, Color(0xFF9E5668), listOf("淘宝", "京东", "拼多多", "抖音", "衣服", "鞋", "包", "数码", "耳机", "手机", "日用", "化妆品", "护肤", "购物", "商场", "便利店")),
        CategoryInfo("housing", "居家账单", "EXPENSE", Icons.Rounded.Home, Color(0xFF575B7D), listOf("房租", "水电", "物业", "宽带", "话费", "燃气", "家具", "家电", "维修", "装修", "房贷")),
        CategoryInfo("entertainment", "娱乐会员", "EXPENSE", LumaIcons.SportsEsports, Color(0xFF7A5C7E), listOf("电影", "游戏", "会员", "视频", "音乐", "演出", "演唱会", "KTV", "剧本杀", "健身", "iCloud", "Netflix", "Spotify", "订阅")),
        CategoryInfo("travel", "旅行住宿", "EXPENSE", LumaIcons.Flight, Color(0xFF3F7378), listOf("酒店", "民宿", "景点", "门票", "旅游", "旅行", "签证", "航空", "免税")),
        CategoryInfo("medical", "医疗健康", "EXPENSE", LumaIcons.LocalHospital, Color(0xFF3E7859), listOf("医院", "买药", "药店", "体检", "牙科", "挂号", "医疗", "保健")),
        CategoryInfo("study", "学习成长", "EXPENSE", LumaIcons.School, Color(0xFF4B7888), listOf("书", "课程", "学费", "培训", "考试", "文具", "AI", "会员课")),
        CategoryInfo("social", "人情礼金", "EXPENSE", LumaIcons.CardGiftcard, Color(0xFFA65564), listOf("红包", "礼物", "请客", "聚餐", "随份子", "孝敬", "转账")),
        CategoryInfo("other_exp", "其他支出", "EXPENSE", LumaIcons.ReceiptLong, Color(0xFF7D7A74), emptyList())
    )

    val incomeCategories = listOf(
        CategoryInfo("salary", "工资薪水", "INCOME", LumaIcons.Work, Color(0xFF287050), listOf("工资", "发薪", "薪资", "底薪", "月薪")),
        CategoryInfo("bonus", "奖金分红", "INCOME", LumaIcons.AutoAwesome, Color(0xFF9A7B4F), listOf("奖金", "年终奖", "绩效", "提成", "分红", "稿费", "兼职")),
        CategoryInfo("invest", "理财收益", "INCOME", LumaIcons.TrendingUp, Color(0xFF4A6580), listOf("理财", "基金", "股票", "利息", "分红", "收益", "余额宝")),
        CategoryInfo("reimburse_in", "报销回款", "INCOME", LumaIcons.Payments, Color(0xFF3A6B6E), listOf("报销", "AA", "回款", "退款", "返现", "还钱")),
        CategoryInfo("gift_in", "礼金红包", "INCOME", LumaIcons.CardGiftcard, Color(0xFF9E5668), listOf("收到红包", "礼金", "收款", "中奖")),
        CategoryInfo("other_inc", "其他收入", "INCOME", LumaIcons.Savings, Color(0xFF575B7D), emptyList())
    )

    val allCategories = expenseCategories + incomeCategories

    fun findCategory(id: String): CategoryInfo =
        allCategories.firstOrNull { it.id == id } ?: expenseCategories.last()

    fun guessCategory(text: String, type: String): CategoryInfo {
        val list = if (type == "INCOME") incomeCategories else expenseCategories
        val lower = text.lowercase()
        return list.firstOrNull { cat ->
            cat.keywords.any { kw -> lower.contains(kw.lowercase()) }
        } ?: list.last()
    }

    val currencies = listOf(
        CurrencyInfo("CNY", "¥", "人民币", 1.0),
        CurrencyInfo("USD", "$", "美元", 7.24),
        CurrencyInfo("JPY", "¥", "日元", 0.048),
        CurrencyInfo("EUR", "€", "欧元", 7.82),
        CurrencyInfo("HKD", "HK$", "港币", 0.93),
        CurrencyInfo("GBP", "£", "英镑", 9.18)
    )

    fun findCurrency(code: String): CurrencyInfo =
        currencies.firstOrNull { it.code == code } ?: currencies.first()

    val badges = listOf(
        AchievementBadge("first_record", "初露锋芒", "完成人生第一笔光羽记账", Color(0xFF4A6580), LumaIcons.AutoAwesome),
        AchievementBadge("streak_3", "三日微光", "连续记账打卡达到 3 天", Color(0xFF9A7B4F), LumaIcons.TrendingUp),
        AchievementBadge("streak_7", "七日连胜", "连续记账打卡达到 7 天", Color(0xFFB85A4A), LumaIcons.Work),
        AchievementBadge("ai_pioneer", "AI 整理先锋", "使用 AI 速记或一段话批量整理入账", Color(0xFF7A5C7E), LumaIcons.AutoAwesome),
        AchievementBadge("auto_master", "自动记账达人", "通过通知或手势完成自动记账确认", Color(0xFF3A6B6E), LumaIcons.ReceiptLong),
        AchievementBadge("goal_achiever", "心愿达成者", "点亮一个完整心愿储蓄罐", Color(0xFF287050), LumaIcons.Savings),
        AchievementBadge("budget_guard", "预算守门员", "设置分类月度预算守护现金流", Color(0xFF575B7D), LumaIcons.AccountBalance),
        AchievementBadge("asset_pilot", "资产领航员", "记录 10 笔以上账单并联动多账户", Color(0xFF4B7888), LumaIcons.AccountBalanceWallet)
    )

    fun accountIcon(iconKey: String): ImageVector = when (iconKey) {
        "wechat" -> LumaIcons.AccountBalanceWallet
        "alipay" -> LumaIcons.Payments
        "bank" -> LumaIcons.AccountBalance
        "credit" -> LumaIcons.CreditCard
        else -> LumaIcons.Savings
    }
}
