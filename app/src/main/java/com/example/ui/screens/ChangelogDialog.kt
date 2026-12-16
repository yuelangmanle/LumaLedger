package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.theme.LocalLumaColors

private data class ReleaseNoteEntry(
    val version: String,
    val buildLabel: String,
    val date: String,
    val headline: String,
    val highlights: List<String>
)

@Composable
fun ChangelogDialog(
    onCheckForUpdate: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val releases = listOf(
        ReleaseNoteEntry(
            version = "v5.1.0",
            buildLabel = "Build 28 · 蓝牙 BLE L2CAP 免配对直连、发现设备一键免口令秒连、餐饮三餐自动标签与后台深度省电版",
            date = "2026-12",
            headline = "彻底攻克现代安卓/澎湃OS 蓝牙直连失败难题；发现附近光羽手机后一键免口令直连（ECDH P-256 端到端加密）；餐饮消费按时段自动打上早餐/午餐/晚餐标签且可随时轻点取消；系统级深度治理后台耗电",
            highlights = listOf(
                "双栈蓝牙同步（BLE L2CAP 优先 + 经典 RFCOMM 兜底）：针对 Android 10+ / HyperOS 屏蔽本机蓝牙 MAC 及非可被发现状态导致经典蓝牙建链失败的根源，新增 BLE L2CAP CoC 面向连接信道直连（连接前自动暂停 BLE 扫描释放射频），无需系统蓝牙配对弹窗、无需开启蓝牙可见性，自动兼容经典 RFCOMM 兜底。",
                "附近发现设备一键免口令直连（Protocol v3 ECDH P-256）：在「口令 / 附近」扫描到附近的光羽手机后，直接点击设备卡片即可建链同步，不再强制输入 6 位口令或粘贴链接；底层自动执行临时椭圆曲线 ECDH P-256 密钥协商 + AES-256-GCM 端到端加密，首次连接双方展示 4 位核验码并由接收方一键放行，已信任设备下次自动免确认秒连。",
                "餐饮消费智能三餐标签（早餐 / 午餐 / 晚餐）：无论是手动记账、一句话/多笔记账还是通知/无障碍/超级岛自动记账，只要分类为「餐饮」，均会根据消费时间自动打上 #早餐（04:00–10:29）/ #午餐（10:30–15:59）/ #晚餐（16:00–03:59）标签（已有明确餐段词或买菜时不重复打标），并支持在标签栏轻点 × 一键取消。",
                "后台深度省电专项优化：无障碍服务改为动态事件作用域——离开 10 个支付/电商白名单应用或息屏时立即剥离内容变化事件（减少约 95% 后台跨进程唤醒），未开启音量键触发时自动关闭按键拦截；本地 ONNX OCR 改为按需懒加载并在切后台/息屏时自动释放原生内存与线程；双机同步页切后台立即休眠蓝牙/NFC/局域网射频，静止 5 分钟自动休眠；暂停后台云端实时监听并拉长桌面小组件轮询周期至 6 小时。"
            )
        ),
        ReleaseNoteEntry(
            version = "v5.0.0",
            buildLabel = "Build 27 · 双机同步引擎重构、真二维码解码、双机 AI API 加密互传与超流体动效版",
            date = "2026-12",
            headline = "针对真实双机联调痛点进行全链路内核与 UX 重构：新增两台手机间 AI API 配置与密钥加密同步、离线真二维码矩阵解码、仅扫描光羽手机的去重雷达、6 位口令直接秒连、双引擎磁吸碰一碰与 AES-256-GCM 端到端加密传输",
            highlights = listOf(
                "双机 AI API 加密互传（就像同步账单一样简单）：在双机同步页顶部一键选择「账单与账户 / 账单+API / 仅同步 API」，支持将本机自定义 AI API 节点、API Key、模型列表、视觉标记及场景路由/模型池直接传给另一台手机；同步前可视化预览新增/合并更新节点与掩码密钥，全程经 AES-256-GCM 端到端加密，落盘后立即使用对端本机硬件 Keystore 重新加密。",
                "纯 Kotlin 离线真二维码矩阵解码 + 6 位口令直连：自研零依赖 ISO/IEC 18004 二维码解码器（支持 3×3 透视校正与 GF(256) 里德-所罗门纠错），相册/相机一扫完整解析局域网、Wi-Fi 直连与蓝牙全通道；「口令 / 附近」支持直接输入 6 位安全码跨通道自动匹配并秒连，彻底告别手输 IP 与二次点选。",
                "仅扫描光羽手机的专属去重雷达 + 双引擎碰一碰：蓝牙采用专属 128-bit BLE Service UUID 与 GATT 广播、Wi-Fi 直连采用专属 DNS-SD 服务发现、局域网过滤蜂窝/VPN 假 IP，彻底屏蔽耳机/手表/非光羽设备并按设备指纹去重合并；碰一碰升级 Android 15 被动 HCE 抑制刷卡误触 + 蓝牙极近距离磁吸感应双引擎；传输与待机界面升级暗夜液态玻璃等离子光束动效并实时显示 MB/s 速率。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.4.0",
            buildLabel = "Build 26 · 银行级 API 加密同步中心与一句话 AI 识别响应全面优化版",
            date = "2026-12",
            headline = "全新推出银行级安全「自定义 REST API / WebDAV 同步中心」，支持端到端加密、双向签名防重放与先预览后入库；彻底解决一句话记账点击「AI 深度整理」偶发无反应与无反馈体验问题",
            highlights = listOf(
                "自定义 REST API / WebDAV 同步中心：支持标准 REST（GET/PUT/POST）与坚果云 / Nextcloud / NAS WebDAV 单文件同步，覆盖 Bearer Token、自定义请求头与 Basic 鉴权；拉取远端快照后先可视化预览新增与去重条数再原子合并入库，并内置一键复制接口规范模板。",
                "多层银行级安全防护：公网默认强制 HTTPS 加密传输并拦截重定向防令牌泄露；所有密钥与口令均经本机硬件密钥库加密保存；可选开启 PBKDF2 + AES-256-GCM 端到端零知识加密（服务器全程仅存密文）与双向 HMAC-SHA256 防篡改/防重放签名校验。",
                "一句话 AI 识别秒级响应与实时反馈：点击「AI 深度整理 / 交 AI 精析」立即收起键盘、按钮内嵌转圈并在首屏高亮展示当前引擎与实时计时进度条，支持随时一键取消；新点击自动接管残留慢请求，超过 35 秒无响应自动降级本机中文引擎兜底，彻底告别卡死无反应。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.3.0",
            buildLabel = "Build 25 · 底层架构百倍提速与账务完整性全面审计加固版",
            date = "2026-12",
            headline = "对全项目数据引擎、数据库索引、统计流水线与账务边界条件进行系统级重构：双机万级去重与全年分析提速百倍，同步根治 8 项隐蔽账务与并发边界漏洞",
            highlights = listOf(
                "算法与渲染百倍提速：双机同步去重引擎从 O(N×M) 升级为分桶 O(N+M) 索引（5,000 × 5,000 账单对比从十余秒降至百毫秒级）；分类目录改为 O(1) 原子快照哈希表；首页仪表盘合并为单遍整数分累加并移除 SimpleDateFormat 热路径分配，点击日历单日筛选也能零开销复用预计算分组。",
                "SQLite 8 组复合索引 + 批量分片事务：通过无损数据库迁移 MIGRATION_2_3 为账单、预算、周期规则与快捷模板建立 B-Tree 复合索引；批量入账/恢复/同步合并余额变更，每个账户仅执行 1 次 SQL 更新；批量操作超 999 笔账单自动分片，彻底杜绝 SQLite 变量上限崩溃。",
                "8 项深度账务边界漏洞根治：修复 JSON 恢复对新建账户重复扣减余额与丢失「不关联账户」标记的问题；修复双机同步导入新退款时未回写本地原支出已退金额的问题；修复删账户后周期规则悬空与自转账残留；修复 29–31 号月度周期账单在小月/二月跳过并完整支持每周周期规则；修复夏令时周期天数偏差、-¥0.00 负零、统计页改发薪日缓存不刷新与同步确认防双击重入。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.2.2",
            buildLabel = "Build 24 · 双机实时发送/接收能量流动画、NFC 分片真机感应修复与三通道稳定性重构版",
            date = "2026-12",
            headline = "为双机同步全新打造实时「发送 / 接收 / 握手 / 去重」双向能量流动画；彻底解决真机 NFC 碰一碰无感应、以及局域网 / Wi-Fi 直连 / 蓝牙离线连接不稳定的底层硬伤",
            highlights = listOf(
                "实时发送与接收方向性动画：传输阶段彻底告别干瘪转圈！发送本机账单时呈现暖香槟金光粒由左向右奔涌，接收对端账单时切换翠绿光束由右向左汇聚并伴随吸收光晕，去重阶段双色粒子旋入晶棱，全程联动真实 4KB 分片字节进度与触感震动。",
                "真机 NFC 碰一碰彻底打通：将超长多通道配对票据重构为 120 字节分片 HCE 协议，根治小米/OPPO/三星等芯片超 255B 静默丢包；主机开启前先关闭 ReaderMode 并显式注册 HyperOS/ColorOS 前台 HCE 路由，碰贴到未点主机的手机也会即时提示角色分工。",
                "局域网 / Wi-Fi 直连 / 蓝牙三通道真机级加固：局域网新增 UDP 广播信标双引擎发现与强制绑定 Wi-Fi 网卡防 4G/5G 抢路由；Wi-Fi 直连支持 Android 10+ 群组凭据免弹窗极速直连并过滤 02:00:00:00:00:00 虚拟 MAC；蓝牙新增 1 键开启 300 秒可见、4KB 防 L2CAP 爆包分片与三段式 RFCOMM 自动重连，所有主机监听升级为持久循环防重试掉线。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.2.1",
            buildLabel = "Build 23 · 双机同步触发/通道解耦、应用内 NFC 防误触、信任设备持久化与物理动效升级版",
            date = "2026-12",
            headline = "彻底理顺双机同步架构：将「NFC 碰一碰 / 二维码扫码 / 口令与发现」三大触发方式与底层「局域网 / Wi-Fi 直连 / 蓝牙」传输通道解耦并支持主通道不通自动兜底切换；NFC 严格锁定为仅应用内私密协议触发、绝不误触地铁/门禁卡，并新增持久化信任设备跨通道合一与陌生设备零泄漏拦截",
            highlights = listOf(
                "触发方式与底层通道解耦 + 真自动兜底：默认「NFC 碰一碰」与「二维码扫码」「口令 / 发现」并列；下方独立选择底层传输通道（局域网 Wi-Fi / Wi-Fi 直连 / 蓝牙离线）并支持主通道不通自动顺延兜底，主机并发开启共享同一 6 位 HMAC 安全码的多通道监听，底层同步加固了 MulticastLock、SO_REUSEADDR、Wi-Fi 直连自动寻址与蓝牙免配对弹窗直连。",
                "应用内专属 NFC 防误触 + 信任设备持久化合一：移除全局 NDEF 劫持与公共 AID，仅在打开同步页时启用光羽私密 AID 与静音 ReaderMode，彻底杜绝刷地铁、门禁卡误触发；两台手机完成首次同步后持久化保存稳定设备指纹，无论以后用局域网、Wi-Fi 直连还是蓝牙连接，都会自动合并为同一台已信任设备，并支持「仅限已信任设备」严格拦截陌生手机、未确认前绝不传输任何账单字节。",
                "物理触感动画全面焕新：为 NFC 碰一碰打造双机磨砂玻璃贴合磁感波纹与握手锁紧冲击波震动反馈；为相机扫码升级动态激光扫描线与脉冲四角取景框；为口令与 6 位安全码配备 6 格弹簧跃动输入框与扫光流彩配对卡。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.2.0",
            buildLabel = "Build 22 · 双机近场碰一碰去重同步中心与记一笔零卡帧返回版",
            date = "2026-12",
            headline = "彻底根治「记一笔」关闭时的 1 帧卡滞与跳变；全新打造双机近场双向同步中心，集成 NFC 碰一碰、局域网自动发现、Wi-Fi 直连与蓝牙离线四大近场通道，并内置两级智能去重与同步前可视化差异预览",
            highlights = listOf(
                "彻底消除「记一笔」返回 1 帧卡顿：将极速记账面板由独立 Dialog 窗口重构为同窗口原生动画层（LumaBottomSheetOverlay），全高度平滑收起至 0% 透明度，并延迟至退出动画结束后再清理编辑态，告别窗口销毁撕裂与中途重组跳帧。",
                "全套近场双机互传通道：支持 NFC 碰一碰秒连（HCE 模拟 Type 4 NDEF + 私有极速 AID 握手）、同 Wi-Fi 局域网 NSD 自动发现 + 6 位安全码校验、无路由器 Wi-Fi 直连、以及纯无网蓝牙 RFCOMM 离线互传；同时内置纯 Kotlin 标准二维码生成与相机光学识码直连。",
                "双向增量合并与同步前可视化差异预览：支持同步账单、账户与账本，并可选同步自定义分类/标签与本地规则工坊/自学习记忆；采用 SHA-256 精确指纹 + ±120 秒同笔消费模糊防重双层去重，同步前清晰预览新增、去重跳过与账户变动，支持「按新增流水自动调账」或「仅补流水不改余额」策略后原子入库。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.1.3",
            buildLabel = "Build 21 · 超级岛可视化宫格选择重构与全场景交互去繁提速版",
            date = "2026-12",
            headline = "彻底告别超级岛分类与账户“点一下换一个”的低效盲切体验，在岛内原生展开全量彩色宫格面板并支持超多选项实时搜索；同步拉网排查全应用核心记账链路，一次性消灭手动记账、批量草稿、待审横幅、账单详情与资产互转中的全部同类交互痛点",
            highlights = listOf(
                "超级岛内置可视化宫格选择器：点击「分类 ▾」展开 4 列彩色圆点宫格（完整展示全部内置与自定义分类），点击「账户 ▾」展开 3 列账户宫格（支持全部账户与「不记账户」），选项较多时自动浮现实时搜索框；展开选择期间自动暂停倒计时，并在「✎ 编辑」面板内新增一键点选 #标签，修复手动所选账户与标签入账时被原文回落覆盖的问题。",
                "极速记账与批量草稿彻底告别盲切：AA 垫付告别只能循环到 6 人的「↻」，升级为 2–20 人「− N人AA +」步进器并实时预览人均金额；批量草稿的「收支/退款/划转」类型、退款关联原单全面升级为一点展开的可视化列表，分类与标签升级为多行一眼全览网格，每笔草稿还支持独立切换入账账户，同步修复编辑旧账单切换收支方向时残留原方向分类的问题。",
                "待审横幅支持改后再记、账单详情补齐完整时间与资产互转直达：首页待审核自动捕获卡片新增「编辑」入口并展示账户提示，改完保存自动清理待审并反哺自学习记忆；账单详情卡片补齐精确到分钟的「年/月/日 时:分」时间显示；资产页「账户互转」按钮现直接定位到「互转」页签并自动避开同账户冲突，账户图标同步升级为磨砂晶钻徽章。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.1.2",
            buildLabel = "Build 20 · 120Hz 丝滑转场重构、消除二级页顶栏接缝、统计环图触感修复与全界面精雕版",
            date = "2026-12",
            headline = "彻底根除查看账单详情返回时的掉帧卡滞；为全部设置二级页面与三级弹窗补齐原生级 120Hz 进出转场动画并消除 HyperOS 顶部平直接缝；修复统计圆环长按滑动持续密集震动与无法点击中心还原的问题，同步精细打磨五页与全部二级页面的磨砂晶钻质感",
            highlights = listOf(
                "根除账单详情返回卡滞与 120Hz 全链路转场动效：移除弹窗开启/关闭时对底层整页逐帧重算 GPU 模糊的瓶颈，改为零丢帧硬件图层微缩景深；为全部弹窗、底部表单与设置二级页统一注入丝滑入场与退出动画，告别二级/三级界面返回时的瞬间硬切。",
                "彻底消除设置二级页顶部平直接缝：将 6 大设置二级页面由系统独立 Dialog 窗口重构为同窗全屏沉浸推入层（Edge-to-Edge 完整覆顶，无缝贴合状态栏与刘海），彻底告别顶部直切线条与底层页面漏边，并统一配备精致的左上角磨砂返回键。",
                "统计环形图物理触感与点击复位修复：修复长按圆环在同一色块内轻微移动时持续高频震动的闭环缺陷，现在仅在真正跨入下一个色块时触发一次清脆段落震动；点击圆环中心、外围空白处或再次点击已选色块即可优雅弹性还原完整圆环。",
                "全应用界面细节精雕：全面统一设置中心、统计分类排行与明细的渐变磨砂晶钻图标徽章，将资产存钱目标的原生按钮升级为统一触觉液态玻璃胶囊，同步优化 AI 顾问底部悬浮输入栏质感。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.1.1",
            buildLabel = "Build 19 · 氛围级液态玻璃视觉重构：真通透冰雾画布、dp 级菲涅尔棱边与常驻液态晶钻底栏",
            date = "2026-12",
            headline = "直击此前浅米底 + 高不透明白卡 + 亚像素细边在真机上变化过淡的问题，全面重塑全应用视觉基底：引入冰川蓝/香槟金/玉石青四重零耗电柔光画布，将玻璃卡片透光度调至真磨砂通透态，全面升级 dp 级 135° 菲涅尔高光棱边、蓝宝石矶纹主卡与静止态即呈现晶钻水滴的液态玻璃底栏",
            highlights = listOf(
                "四重氛围光场画布（零待机耗电）：告别平淡浅米底色，浅色模式升级为珠光冰雾底（#E9EEF5）搭配冰川蓝、香槟金、矿石青、鸢尾珠光四重柔和光晕，深色模式升级为午夜蓝宝石黑曜石底（#080B12），让每张透明玻璃卡片背后都有真实光色可折射。",
                "真通透磨砂玻璃与高分屏 dp 级光学高光：将卡片透明度从近不透明白（90%+）回调至真实液态磨砂通透度（66%–78%），并将高光边与焦散光晕全面改为密度自适应的 1.15–1.35dp 立体倒角，在 2K/高 PPI 手机屏上棱角通透感立现。",
                "蓝宝石晶面私行黑卡 & 常驻液态晶钻底栏：主黑卡新增蓝宝石晶面反光、制表级同心矶纹暗花与香槟铂金倒角；底部悬浮导航栏本体升级为高通透液态玻璃，静止态选中胶囊即呈现微光晶钻水滴，记账列表分类徽章同步升级为渐变磨砂晶钻圆牌。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.1.0",
            buildLabel = "Build 18 · 液态玻璃光学折射重塑、卡片悬浮层次与 120Hz 灵动物理弹簧手势精雕版",
            date = "2026-12",
            headline = "全应用液态玻璃材质与物理交互引擎深度重构：引入按真实尺寸动态缓存的 135° 菲涅尔高光、内倒角微色散与底部焦散光晕，Android 12+ 弹窗背后启用原生 GPU 高斯模糊景深回退；主黑卡新增零待机耗电 3D 触控微倾；底栏、分段条、底部抽屉、顶部提示条与主页翻页全面升级 120Hz 物理弹簧手势，并根除 ONNX 遥测组件引发的后台 Finalizer 异常",
            highlights = listOf(
                "液态玻璃光学折射引擎升级：玻璃卡片、胶囊按钮与弹窗表面均改为零逐帧分配的 135° 菲涅尔高光、内倒角微色散与底部焦散反射；打开二级弹窗或底部表单时，Android 12+ 底层页面自动触发 GPU 硬件级高斯模糊与景深回退。",
                "主黑卡 3D 触控微倾与卡片悬浮层级：为私行黑卡新增零待机耗电的触控 3D 光学微倾与指尖聚光追踪（松手弹性归位），同步拉开常规卡片与焦点悬浮卡片的光影深度差。",
                "120Hz 灵动物理弹簧手势全覆盖：底栏液态透镜与分段胶囊升级为体积守恒的速度拉伸液滴物理；底部抽屉与顶部灵动提示条支持 120Hz 跟手拖拽、反向阻尼橡皮筋与速度抛掷关闭；主页翻页升级为高阻尼物理弹簧吸附与视差景深。",
                "ONNX Runtime 启动稳定性修复：彻底移除 ONNX 依赖内置的异常遥测初始化组件并在启动时显式关闭遥测，消除缺少 JNI 符号与垃圾回收期 unregisterReceiver(null) 报错，同时保持离线 PP-OCRv5 识图全速运行。"
            )
        ),
        ReleaseNoteEntry(
            version = "v4.0.0",
            buildLabel = "Build 17 · 跨代 4.0 架构重构：百倍级离线识图与文本解析提速、全复杂场景识单与终极无感记账体验",
            date = "2026-12",
            headline = "从底层算子到前端交互全面重构的跨代 4.0 大版本：OCR 引入 LUT 查表、零分配复用画布、后台静默预热与 64 位指纹 LRU 缓存；本地 NLP 支持复合句智能拆单、行内算术折后价与银行短信余额剔除；识单全面覆盖外卖/打车/外币小票；双通道去重升级为商户感知模式避免漏记，同步上线首页实时无感守护胶囊、一键「再记一笔」、计算器实时结果预览与时段智能分类推荐",
            highlights = listOf(
                "离线识图与本地引擎百倍级提速：内置 256 阶查表算子替代逐像素浮点除法，改用单一复用画布与批量缓冲区消除高频 Bitmap 分配；开启 ONNX 内存图优化与启动后台静默预热，自动裁剪顶部状态栏噪点并内置 64 位图像指纹缓存与规则引擎 LRU 缓存，重复解析低至亚毫秒级。",
                "复杂场景识单与自然语言大跃升：外卖/打车页自动跳过配送费、打包费、神券与预估车费精准锁定实付；自动识别美元/港币/欧元/英镑/日元外币小票；一句话记账支持「午饭25和奶茶15」自动拆单、「3杯奶茶每杯18」「原价50优惠8块」「打车12+15」行内直算，以及银行短信「可用余额/信用额度」精准剔除与信用卡还款/赔付/免密扣款识别。",
                "零漏记商户感知去重与后台超省电重构：通知监听全面改为内存偏好缓存 + 零分配数字特征预过滤（减少约 90% 无关后台唤醒）；双通道去重在跨通道防重的同时，同通道 20 秒内在两家不同商户花相同金额（如蜜雪冰城 ¥15 与 7-Eleven ¥15）不再误丢单，并统一了双通道月度预算超级岛预警。",
                "4.0 重度用户极简体验升级：首页页眉新增实时「双通道守护 / 单通道 / 开启无感」液态玻璃状态胶囊（一眼掌握无障碍存活并一键直达守护中心）；账单详情新增一键「再记一笔」秒复高频消费；手动记账输入算式实时显示「= ¥xx.xx」计算预览，并结合早晚时段提供轻盈高频分类直达。"
            )
        ),
        ReleaseNoteEntry(
            version = "v3.3.0",
            buildLabel = "Build 16 · 侧边热区精准可调、拼多多高精度识单、灵动岛切模型编辑与多模型多选拖排重磅版",
            date = "2026-12",
            headline = "彻底移除侧边小条误触手势画板并升级为支持长/宽/位置实时调节的直接补记热区；根治拼多多订单页把物流轨迹认成商户、手机号认成尾号与小数拆分漏识的识别顽疾；灵动岛展开态支持一键切换离线OCR/云端视觉/换模型重识别与原地行内编辑；多模型池全面上线多模态标签、视觉自动跳过纯文本、每模型用 N 次切换以及丝滑弹簧长按/多选整组拖动排序",
            highlights = listOf(
                "侧边补记小条重构 & 热区范围自由调节：彻底解除侧边小条与「手势画板」的绑定，告别任何误触画板；沿边下滑、向内轻滑与长按 0.24 秒均直接触发原地补记，并新增「上下位置 12%–70%」「热区长度 96–280dp」「感应宽度 18–48dp」三轴实时滑块与真实尺寸香槟金预览。",
                "页面识别准确率大幅跃升（拼多多/电商订单深度修复）：修复「实付: ¥」+「7」+「.6」分离小数拼接，精准识别 ¥7.60 不再误丢小数；识别账户尾号前自动剔除收件人脱敏手机号（如 199****1241），彻底告别误认「尾号124」；强化过滤物流轨迹、转运中心、收货地址、7天价保与按钮噪声，准确锁定店铺与商品名称。",
                "灵动岛展开态：一键切引擎重识别 + 原地行内编辑：在展开确认胶囊内直接提供「离线OCR / ✦ 云端视觉 / ⇄ 换模型」快捷按钮，无需关闭卡片即可用不同方式或下一个视觉模型重新识别当前页面；点击「✎ 编辑」即可在岛内直接修改收支/退款类型、商户备注与金额，确认入账并自动写入 0ms 自学习记忆。",
                "多模型池全维度进阶：每个模型清晰标注可点按校准的「✦ 视觉多模态 / Aa 纯文本」标签，视觉识图任务自动跳过纯文本模型；支持为每个模型单独设置「用 N 次切换」轮换额度（1–20 次）；升级高阶弹簧阻尼动效的长按拖动排序与「多选拖动」整组拖排（支持多选卡片叠层拖拽、一键置顶/置底与精准触感反馈）。"
            )
        ),
        ReleaseNoteEntry(
            version = "v3.2.0",
            buildLabel = "Build 15 · 残留顶角热区根除、音量键长按连调恢复、深度省电与高对比度分段控件版",
            date = "2026-12",
            headline = "彻底清除旧版残留的右上角顶角热区防止遮挡拼多多等应用分享按钮并修正方式编号；重构实体音量键状态机在开启补记时完整保留长按连续快速调节音量；深度优化后台无障碍扫描与黑卡常驻 GPU 重绘耗电，全面提升分段控件对比度与确认胶囊自学习记忆",
            highlights = listOf(
                "彻底根除残留顶角热区 & 修正方式编号：强制清零旧版缓存的顶角热区配置并永久卸载顶角悬浮层，彻底解决关闭方式 1 后右上角依然误触、挡住拼多多分享按钮的问题；将「下拉控制中心磁贴」编号修正为「方式 3」，与 3 种主力补记方式完全对应。",
                "实体音量键保留长按连续快速调音量：重构按键状态机，选择「同时按上下键（推荐）」或「双击音量减」时，单键按住超过 0.2 秒会自动进入丝滑连续步进调音量（松手即停），既不丢失系统长按快速调音量手感，触发补记时仍保持零音量条干扰。",
                "全方位深度省电优化：移除 5 大主页黑卡的 120Hz 常驻 GPU 无限重绘动画（改为零空载开销静态金属丝光）；无障碍事件通知间隔提升至 450ms，新增息屏跳过保护与列表滑动 1.4 秒防抖节流，大幅削减后台 CPU 唤醒耗电。",
                "高对比度分段控件与「越用越好用」自学习闭环：升级全局分段切换条为深浅双色高对比度曜石/象牙雕刻胶囊（解决「故障自动顺延 / 多模型轮番调用」在浅色模式下过淡难辨的问题）；在确认胶囊中修改商户分类或账户后立即写入 0ms 自学习记忆，并附带清晰的三阶无障碍直读说明。"
            )
        ),
        ReleaseNoteEntry(
            version = "v3.1.0",
            buildLabel = "Build 14 · 澎湃原生超级岛、云端多模型轮询/故障顺延池、全屏搜选快切与全层级动效精雕版",
            date = "2026-12",
            headline = "彻底恢复真正的小米澎湃 OS 3/4 原生超级岛并消除弹窗重叠，全新上线云端多模型轮番调用与故障自动顺延池，重构支持实时搜索与按服务商分组的模型快切器，修复私人财务顾问引擎误显 Gemini 与首页账本切换被挤压成省略号的问题，精简移除进阶手势并全面升级一至四级界面弹簧动效与触感体验",
            highlights = listOf(
                "真正的小米澎湃 OS 3/4 原生超级岛 & Android 16 实况胶囊：恢复原生 miui.focus.param（param_v2 + param_island + progressInfo）与 Android 16 实况胶囊协议，并彻底移除重复悬浮假岛告别界面重叠；支持自动记账撤回岛、识图进度条岛、跨端校准、退款冲抵与月度预算 86% 进度预警岛，可在设置中一键真机推送预览。",
                "云端多模型轮询 / 故障自动顺延池：在「智能引擎中心」自由编排多个云端模型并自定义优先级，支持「故障自动顺延（429/超时/网络波动秒切下一个健康模型）」与「轮番均衡调用（每次请求自动轮换首发模型并兜底顺延）」，识图场景自动优先视觉模型，且支持一键应用到全部场景。",
                "重构搜索分组模型快切体验：告别模型一多就难翻找的横向长条，在一句话/一段话整理、私人财务顾问与智能引擎中心全面升级为「一键当前引擎胶囊 → 全屏实时搜索 + 按服务商分组切换面板」，直观标出「识图」能力与多模型池快捷入口。",
                "修复私人财务顾问引擎显示与首页账本药丸挤压：修复切换为商汤日日新、DeepSeek、智谱等云端模型或模型池后，财务顾问页眉与头卡仍误显示「内置 Gemini」的问题，并在头卡支持点按直切顾问模型；修复首页「日常账本 ▾」被隐藏占位挤压成「• ... ▾」的排版缺陷，确保完整清晰显示。",
                "精简界面与一至四级高级微动效打磨：彻底移除不再使用的「进阶手势」（双指滑动、Z/V/O/C/M/S 画板、顶角热区与首页右上角画板按钮），释放清爽视野；为全局所有二级/三级/四级液态玻璃弹窗与底部表单注入 iOS 弹簧入场、平滑高度过渡与记一笔多模式方向弹簧切换动效，同步补齐 v3.0.0 与 v3.1.0 完整更新日志。"
            )
        ),
        ReleaseNoteEntry(
            version = "v3.0.0",
            buildLabel = "Build 13 · 内置 PP-OCRv5 离线大模型、OCR 调优工作台与商汤限流护航版",
            date = "2026-12",
            headline = "将更强大的 PP-OCRv5 Mobile 离线中文识图引擎直接内置进安装包并支持可选切换 PP-OCRv4，新增实时调优面板与实测对比工作台，同步上线无障碍防掉线前台守护与一句话/一段话纯本地快切及账户标签识别",
            highlights = listOf(
                "内置 PP-OCRv5 Mobile 高精度离线识图引擎：零网络即可精准识别复杂小票、微信/支付宝与电商长截图，保留 PP-OCRv4 按需下载与一键引擎切换。",
                "本地 OCR 调优面板与实时跑分对比：支持精细调节检测阈值、文本框扩张比、最大边长与热敏纸增强参数，并可导入样图直接对比不同引擎与参数的识别效果和耗时。",
                "商汤日日新 429 限流容错与无障碍防掉线保活：优化商汤 API 并发与重试退避策略；新增静音前台守护服务（LumaKeepAliveService）配合自启动/省电无限制指引，大幅降低澎湃 OS 杀无障碍掉线概率。",
                "一句话/一段话整理能力升级：新增纯本地文字引擎一键极速整理按钮，精准识别微信/支付宝/银行卡等账户收支流向与自定义 #分类标签。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.9.0",
            buildLabel = "Build 12 · 实体按键真拦截、澎湃 OS 4 超级岛 & Android 16 实况胶囊、三平台大模型调优与全链路精雕版",
            date = "2026-12",
            headline = "根治实体音量键无法拦截与仍弹音量条的底层缺陷，重构高灵敏度热区与原地识别精准度；按小米澎湃 OS 4 与 Android 16 官方文档升级三轨超级岛/实况胶囊，全面接入并逐模型调优商汤日日新 / DeepSeek / 智谱 BigModel 三大平台，同步走查并打磨全应用每一个核心与二级使用流程界面与高级微动效",
            highlights = listOf(
                "实体音量键底层拦截根治：在无障碍服务配置补齐 android:canRequestFilterKeyEvents=\"true\" 并联动运行时 FLAG_REQUEST_FILTER_KEY_EVENTS，彻底解决音量键触发不了补记且仍触发系统音量调节的问题（从旧版升级后请到系统无障碍关闭再重新开启一次光羽开关）。",
                "侧边与顶角热区高灵敏度重构：侧边防冲突热区增宽至 28dp（含极淡香槟金边缘定位丝线，轻滑 18dp 或长按 0.26s 即可触发）；顶角热区扩大至 66×58dp，同时支持下滑、长按 0.24s 与快速双击三种触发手势。",
                "跨应用原地补记名称与金额准确率大升级：大幅扩充 UI 按钮/促销/物流噪声词过滤并智能校准 Stage 1 置信度；遇到电商页面或泛化商户名时自动联合无障碍控件文本与 2D 截屏 OCR + 云端大模型二次精析，告别把「立即评价」「查看物流」识别为商户名。",
                "小米澎湃 OS 4 超级岛 + Android 16 实况胶囊 + 光羽挖孔灵动岛三轨架构：按小米官方焦点通知规范发送 param_v2 + param_island（适配 OS 2/3/4 协议探测）并新增 Android 16 原生 POST_PROMOTED_NOTIFICATIONS / shortCriticalText 实况胶囊；针对未在小米企业白名单的设备同步重塑与前置挖孔齐平的纯黑曜石光羽原生级灵动岛，支持一键体验预览。",
                "商汤日日新（SenseNova）/ DeepSeek / 智谱 BigModel（含 Coding Plan）官方文档级逐模型调优：新增商汤日日新官方服务商预设与全系模型适配（sensenova-6.8-flash 强制思考与 4096 令牌护航、flash-lite / deepseek-flash 关闭思考极速出 JSON、kimi-k3 max_completion_tokens + temp=1.0、自动解析 input_modalities 识图能力）；智谱 GLM-5.4 / 5.3 / 5V / 4.6V / 4.5V 规避 GLM temperature=0.0 报错并按需启停思考模式；DeepSeek Chat / Reasoner 专属推理参数与推理字段容错回退，遇到第三方中转 400 自动降级重试。",
                "全场景使用流程界面逐屏打磨与高级微动效升级：修复首页单日历筛选与偏好页速记模板漏传自定义标签等细节；为自动记账中心与手势工坊增加从系统设置返回时的 ON_RESUME 实时状态刷新；全线统一记一笔日期/AA/计算器、多维筛选、新建账本、AI 顾问三点波浪思考动效、主页翻页景深视差、黑卡缓流高光、弹簧进度条与数字滚动动效。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.8.1",
            buildLabel = "Build 11 · 灵动岛胶囊、零音量条干扰、热区位置可视化与高清云端识图升级版",
            date = "2026-12",
            headline = "彻底修复下拉磁贴跳回应用、悬浮确认卡不弹出、音量键触发弹出音量条、热区位置不可见、Apilot 选定方案后解析失败，以及小票/截图识图模糊与准确率问题，并全新升级顶部灵动岛交互与小米澎湃超级岛焦点通知适配",
            highlights = listOf(
                "下拉控制中心零跳转原地补记：点击「光羽补记当前页」磁贴不再拉起任何 Activity，直接通过无障碍自动收起通知栏并原地识别当前页面。",
                "顶部「灵动岛」液态玻璃胶囊 + 小米澎湃超级岛焦点通知：全新重绘顶部灵动确认胶囊（丝滑弹簧展开、上滑忽略、点按切分类、退款关联徽标、4.8 秒已入账一键撤回岛与识图中呼吸胶囊），同时全面适配小米 HyperOS `miui.focus.param` 超级岛焦点通知协议；被动支付页捕获同步遵循悬浮确认岛设置。",
                "实体音量键零音量条干扰 + 热区位置 3 秒金色高亮预览：新增「长按音量减 0.4 秒（推荐）」并在长按/双击/上下同按触发时全程拦截系统音量调节，彻底告别误调音量与音量条；实时刷新前台包名并默认放行抖音商城；侧边与顶角热区支持开/关或调整位置时自动亮起 3 秒带文字标注的香槟金位置框，也可随时一键预览。",
                "Apilot 返回配置全字段动态兼容解析：递归扫描所有返回 Extra、嵌套 Bundle、Content URI、自定义 Scheme 参数与任意嵌套 JSON 包装（如 data/result/selectedConfig/api_url/com.example.api_manager.extra.*），彻底解决选定方案后报「未能从返回数据中解析出有效 API 配置」的问题。",
                "截图与小票识别三阶高清重构：修复云端传图被压糊至 768px 的瓶颈，升级至 1280×2560 高清 detail=high 传图；开启「智能云端识图增强」后支持「高清视觉大模型（Qwen2.5-VL / GLM-4V / Doubao-Vision）」直连与「本地 2D OCR + 纯文本云端大模型（DeepSeek / Qwen-Plus / Kimi）」混合精析，跨应用截屏补记同步支持云端增强。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.8.0",
            buildLabel = "Build 10 · 深度自动化校准、四模式原位补记与电商退款 OCR 重构版",
            date = "2026-12",
            headline = "彻底打通 Apilot 自动协议发现、跨应用电商结账上下文校准与银行卡尾号归属、智能退款关联原单冲抵、4 种无悬浮球原位补记手势、全界面液态玻璃视觉净化、全场景日历选日、模板与账户完整管理，以及拼多多/淘宝订单与退款截图解析重构",
            highlights = listOf(
                "Apilot 跨应用调用彻底修复：新增已安装 APK Manifest <intent-filter> 运行时自动扫描与双轨 MIME 探测（原生适配 com.example.api_manager 等自定义包名），弹窗内实时展示已发现协议胶囊并支持一键直连。",
                "4 种无悬浮球「原位补记」跨应用触发（自由多选）：防冲突 20dp 侧边隐形热区（系统返回避让 + 向下滑原位直补）、音量键双击/上下同按、顶角隐形热区与下拉快捷磁贴「直补原位」，全程不跳离支付页、绝无悬浮球。",
                "跨应用电商结账校准 + 银行卡尾号精准归属 + 智能退款关联原单：结账页 90 秒上下文自动融合拼多多/淘宝/京东/抖音商品名校准微信/支付宝扣款备注与分类；支持为任意自定义账户绑定银行卡尾号/渠道别名；退款自动匹配近 45 天原支出计算净支出，并支持自选任意收款账户与多次部分退款。",
                "拼多多/淘宝复杂订单与退款详情截图 OCR 深度重构：新增「退款详情」专属模板自动识别退款金额/商品/单号并归类为退款冲抵；多笔订单列表按卡片严格分段、滤除顶栏优惠券与物流条、已退款订单默认不勾选支出（支持一键转退款冲抵），逐卡片独立分类打标杜绝串标，同时彻底屏蔽状态栏时间误识。",
                "全应用液态玻璃视觉净化与交互大升级：清除发灰硬块与原生白灰下拉菜单（统一升级为液态玻璃选择器）、修复统计环图浮窗遮挡；首页/记一笔/草稿全线升级月历选日；手写键盘新增实时算式显示栏；快捷模板与全部自定义分类/账户/多选标签完全同步；自定义账户新增 14 款预设图标、配色编辑、卡尾号绑定与安全删除。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.7.0",
            buildLabel = "Build 9 · 无悬浮球跨应用热区补记、小票五层预处理与全界面防遮挡版",
            date = "2026-12",
            headline = "彻底解决 Apilot 导入未检测到、场景路由云端 API 不可选与云端视觉开关、长截图与热敏小票识别率、无悬浮球跨应用侧边隐形热区补记，以及全应用底部 UI 遮挡五大真机痛点",
            highlights = listOf(
                "Apilot 跨应用精准探测与手动包名直连：补齐 Android 11+ Manifest <queries> 协议与 9 个包名候选、支持 apilot:// DeepLink 回退，并在弹窗内提供手动指定包名与一键重试。",
                "场景路由云端 API 常驻可选 + 云端视觉开关：修复显式云端视觉路由被离线 OCR 劫持的问题，在场景路由与极速识图页均提供「低置信度自动升级云端视觉」开关，并支持查看离线 OCR 识别原文。",
                "小票与长截图 5 层图像预处理 + 6 模板深度引擎：自动分辨率归一、暗黑模式反色、热敏纸拉伸增强、长截图重叠切片与接缝去重，新增微信/支付宝账单列表多行模板、热敏纸歪斜/跨行总计模板与裂字金额拼接，置信度诚实分级。",
                "无悬浮球「跨应用侧边隐形热区」+ 二阶段手势补记当前页：基于无障碍覆盖层在任意 App 生效（无需悬浮窗权限、彻底无悬浮球），向内轻滑唤起画板、长按热区或画「C」即可先 5ms 读控件树再无缝回退内存截屏识图，支持用户自选「轻量悬浮确认卡」或「极速静默入账 + 撤回通知」。",
                "全应用 Edge-to-Edge 底部防遮挡系统修复：统一修复五大主页、AI 顾问底部输入栏及全部全屏/磨砂弹窗在不同导航栏与键盘状态下的底部遮挡问题。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.6.0",
            buildLabel = "Build 8 · 极速非 LLM 轻引擎、2D 空间布局 OCR 与无障碍直读版",
            date = "2026-12",
            headline = "全面确立「0ms 规则 + 2D 空间离线 OCR + 无障碍/通知双通道免截图」非 LLM 极速轻引擎主架构，端侧大模型退居高级实验室；新增可视化规则工坊、中文相对日期回填、内部转账、数量词剔除与 120Hz 全栈优化",
            highlights = listOf(
                "2D 空间坐标离线 OCR 引擎（0MB 体积增量 · ~120ms 离线）：深度利用内置离线 ML Kit 原生 2D BoundingBox 坐标与字号高度，自动裁剪手机状态栏与底部导航栏，支持微信/支付宝账单居中大字金额定位、左键右值同行对齐与拼多多/淘宝多笔订单 Y 轴聚类，彻底告别原价误抓与串行错位。",
                "新增可选「支付页无障碍直读」+ 20 秒双通道智能去重：直接读取微信/支付宝/云闪付/美团/电商支付完成页文本控件树，零截屏延迟且绝不读取聊天与密码框；与通知监听共享跨通道去重指纹，彻底杜绝重复入账。",
                "全新 Aho-Corasick O(L) 编译式本地规则引擎与可视化规则工坊：单次扫描完成上百条关键词/全词/安全正则规则匹配（含 ReDoS 防护），支持自学习记忆一键转正、JSON 规则包导入导出与 0ms 实时测试沙盒；端侧大模型退居「高级实验室」避免误导下载。",
                "彻底攻克四大高频记账边界痛点：支持「昨天/前天/上周五/3月5日」+ 餐段时钟回填与段落日期继承；「储蓄卡还信用卡2000 / 微信提现到招行500」精准记为内部划转（不虚增收支）；「买了3瓶水花了9块」剔除数量词；「3人吃火锅AA我付了180」精确算待收 ¥120；「爸爸转了200块」无「给我」亦 100% 判为收入。",
                "边打字边 0ms 实时预览与 120Hz 全栈体验精雕：极速记账实时预览一键秒记 + 草稿行内全字段编辑；首页剪贴板口令秒解浮条；首页日分组与统计页聚合全量下沉后台线程异步计算，统计页默认折叠筛选条一屏直达环形图，资产页默认首屏直达净资产与账户。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.5.0",
            buildLabel = "Build 7 · 多模型 API、Apilot 互联与全链路深度精雕版",
            date = "2026-12",
            headline = "全新「一套 URL + Key 管理多模型」云端服务商中心与 Apilot V2 双向互联；21 款端侧模型逐一底层调优；中文规则自动多标签与自学习记忆；统计页花销组分支持按分类/标签双视图与交叉筛选",
            highlights = listOf(
                "一套 URL + 一套 Key 统一管理多模型 & 细分场景路由：云端 API 升级为成熟服务商架构，支持 /v1/models 远程拉取、关键字多选、逐模型识图标注与一键切默认模型；场景路由精确到「服务商 + 具体模型」。",
                "深度对接 Apilot（github.com/yuelangmanle/Apilot）双向互传：原生支持 Apilot V2 apiProfiles 一次性 Content URI 协议（PICK_API_CONFIG / IMPORT_API_CONFIGS / GRANT_GATEWAY）与 JSON 互传；默认关闭 Key 外发，外部导入均需审阅确认且支持同源合并。",
                "21 款端侧大模型逐一底层调优：新增 ModelTuningProfile 为每款模型匹配专属推理参数——Qwen3/3.5 原生注入 /no_think 跳过冗余思考提速 5–15×、SmolVLM/FastVLM/LFM2.5-VL 锁定 CPU 单瓦片防 GPU 编译卡顿、Qwen2-VL 28px/MiniCPM-OCR 14px 视觉网格对齐、DeepSeek-R1 兼容 <think> 边界早停，并加入单模型超时保护与 128 条 LRU 缓存。",
                "精准中文自动多标签与草稿即时编标：新增零分配 SmartTaggingEngine 与全正则预编译规则引擎，如「中午吃了黄焖鸡，10块钱」秒出「餐饮」+「#吃饭」「#午餐」；解析草稿卡支持一键增删标签并自动沉淀进个人自学习记忆；修复「给妈妈转500」与「妈妈转500给我」收支双向判断。",
                "花销组分按分类 / #标签双视图与交叉筛选：统计页新增「按分类 | 按标签」环形图与排行切换，并支持点击任意分类、#标签或「分类 × #标签」（例如 餐饮 × #午餐）精准下钻筛选周期汇总、环形图与热力图。",
                "开源仓库安全加固：补齐 .gitignore 敏感规则、加固 Android 自动备份排除加密密钥库与大体积离线模型权重，防止敏感凭据随云备份或提交外泄。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.4.0",
            buildLabel = "Build 6 · 极速规则优先、自学习纠错与离线 OCR 版",
            date = "2026-12",
            headline = "彻底修复收支语义误判与键盘大片留白、上线「规则优先秒出 + 自学习越用越准」引擎、内置 0.1 秒 ML Kit 离线小票 OCR 与 9 图多选、精细到单个模型的场景路由，以及 29 个内置分类 + 36 图标自定义分类",
            highlights = listOf(
                "修复「爸爸转了200块给我」误判支出与「黄焖鸡米饭，10块钱」漏识分类：重写中文收支方向护栏与跨逗号上下文合并算法；规则引擎置顶秒出（~2ms），复杂语句才交由 AI 解析，同时支持一键「改用 AI 重析」。",
                "持续自学习纠错记忆（越用越懂你）：每次点击草稿切换支出/收入、改分类或编辑账单时自动记住你的个人偏好；后续毫秒级规则、离线 OCR 与 AI Prompt 同步生效，并可在「AI 引擎中心 → 场景路由」随时查看与删除记忆。",
                "内置 0.1 秒离线小票 OCR + 9 图多选缩略图条 + 端侧推理提速：集成 Google ML Kit 中文端侧 OCR（<15MB 内存、优先锁定「实付」金额不误取原价/单价）；相册支持一次多选 9 张小票并以精致 68dp 横向缩略图条展示（支持点图预览、单张删图）；离线商店新增 FastVLM-0.5B、SmolVLM-256M/500M/2.2B、Qwen2-VL-2B 等 5 款轻量 OCR/千问多模态模型（共 21 款）；LiteRT-LM 新增早停流式截断与 64 条 LRU 缓存。",
                "彻底修复键盘弹出留白、灰暗输入框与后台多任务连续提交：修复 LumaBottomSheet 软键盘双重推高导致的大片黑底留白与浅色输入框发灰问题；后台识别不再阻塞或强制关闭弹窗，支持连续追加第 2 条、第 3 条、N 条任务并行处理。",
                "精细场景路由与分类/标签大扩容：场景路由支持精确指定每个云端方案、ML Kit 离线 OCR 或单个已下载的端侧模型；内置分类扩容至 20 支出 + 9 收入（自然简洁 2–4 字，合并「咖啡奶茶」），支持「+ 自定义」创建专属分类（36 款图标 × 10 种配色），标签扩容至 22+ 并自动持久化自定义标签。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.3.0",
            buildLabel = "Build 5 · 并发引擎、后台审核、全局手势与界面精简版",
            date = "2026-12",
            headline = "全面升级 AI 协程池并发控制、后台异步识别待审队列、LFM3 & 星火 X2.5 最新端侧模型、全平台自动记账真实捕获修复、6 种全场景手势与防打扰屏蔽，以及苹果级极简设置中心重构",
            highlights = listOf(
                "AI 并发控制器与端侧推理提速：全新 AiConcurrencyController 采用双隔离限流协程池（端侧单路防爆内存、云端 3 路并发保护），配合 LiteRT-LM 贪婪解码、短 Prompt 提速与 512px 视觉缩放，彻底避免多任务争抢引发闪退；新增「后台识别」模式，识别结果自动落入首页待审队列支持「全部一键通过」。",
                "离线商店收录最新 LFM3 & 讯飞星火 X2.5：已新增 Liquid AI LFM3-VL 2B（视觉多模态）、LFM3 1.7B 及讯飞 Spark-X2.5 1.7B / 4B 官方 LiteRT-LM 端侧包（共 16 款模型），均支持 HF-Mirror 国内高速断点续传与外部文件夹管理。",
                "真实自动记账修复与实时诊断日志：重构支付通知监听器，读取 Android 全字段（bigText / tickerText / textLines）并支持无货币符号纯小数金额捕获；借鉴开源 AutoAccounting 理念内置「实时通知捕获诊断台」，一眼定位微信隐藏通知详情等漏记原因；新增系统桌面小组件与下拉快捷磁贴。",
                "纯触控 6 种全场景手势与防打扰屏蔽：彻底移除易误触的背部敲击传感器；修复双指上下滑导致底层列表联动滚动的割裂问题；扩展 Z/V/O/C/M/S 六种一笔画与 10 项绑定动作；通过「光羽手势记账」下拉快捷磁贴支持全手机任意场景悬浮绘制，并内置 22 款游戏/视频智能屏蔽与用户自选屏蔽名单。",
                "可选「不记录账户 / 其他账户」与设置页大扫除：记账（含 AI 批量入账）支持选择「不记录账户」或「其他账户」；彻底重构「设置与偏好」页面，将冗余展开项收拢为 4 大清晰分区，用双列精雕状态卡替代原灰条布局，视觉干净克制。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.2.0",
            buildLabel = "Build 4 · Liquid Glass 与 Recharts 全能统计版",
            date = "2026-12",
            headline = "引入 Apple iOS 26 液态玻璃交互导航栏、原生 Recharts 全套消费习惯图表、发薪日周期与跨周期预算结转，以及重度效率工作流",
            highlights = listOf(
                "Apple 液态玻璃五页导航与全量二级/三级弹窗统一：底部 LumaFloatingDock 支持手指横滑揉搓 + HorizontalPager 1:1 实时联动，全应用所有二级、三级弹窗全面升级为统一液态玻璃与温润宣瓷输入框，并精简移除成就勋章陈列室。",
                "中国大陆 AI 直连一键配置：AI 引擎中心新增 DeepSeek、通义千问（含 VL 识图）、智谱 GLM-4、Kimi、硅基流动 6 大国内直连预设，粘贴 API Key 一键设为默认引擎；批量整理支持断网自动回退本机零延迟中文引擎。",
                "真机稳定性深度加固：修复无 Firebase 配置时的真机冷启动崩溃、修复 Android 12–15 逐帧原生模糊渲染崩退、加固传感器/生物识别/DataStore 异常边界，确保实机流畅稳定。",
                "原生 Recharts 消费习惯交互图表与重度效率体系：支持环形图触摸划选下钻、近 6 周期趋势图、热力图、自定义发薪日周期与跨周期预算结转、#多标签、退款冲抵、2 秒速记模板及长按批量操作。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.1.0",
            buildLabel = "Build 3 · iOS 光学磨砂与工程精工版",
            date = "2026-12",
            headline = "引入硬件高斯模糊与 iOS 磨砂玻璃层级动效、五页视觉完全统一、新增 GitHub 检查更新与一键下载、底层数据与传感器全面加固",
            highlights = listOf(
                "iOS 光学磨砂与层级景深动效：新增自定义 Compose Modifier（lumaBackdropBlur / lumaFrostedGlass / lumaDepthLayer），在 Android 12+ 启用硬件级 RenderEffect 高斯模糊与定向高光折射描边，弹出任意面板时底层界面丝滑缩放至 0.955 倍并叠加实时景深虚化。",
                "全应用苹果级视觉统一：重构 17 个分类、8 枚成就徽章与默认账本的矿物低饱和色盘，五页全部统一采用 LumaScreenHeader、统一 22dp 磨砂玻璃卡片与黑白极简触觉主按钮。",
                "检查更新与一键下载：设置页新增「检查更新」与「更新日志」双入口，直连可配置的 GitHub Releases 接口进行语义化版本比对，发现新版可预览日志并通过系统下载管理器一键下载。",
                "首席工程师级底层加固：全部核心账务读写升级为 Room 原子事务（withTransaction）杜绝余额漂移；引入整数分精度计算引擎 MoneyMath 彻底修复浮点误差与连点小数点边界；拦截同账户互转、禁止删除最后一个账户、修复报销并发重复入账、升级 v2 全量去重备份恢复，并修复加速度计冷启动重力误触发。"
            )
        ),
        ReleaseNoteEntry(
            version = "v2.0.0",
            buildLabel = "Build 2 · 静奢工艺与云智双擎版",
            date = "2026-12",
            headline = "彻底重构高级极简视觉、接入真实 Firebase AI Logic 与可选云同步、升级硬件背部敲击与屏幕手势引擎",
            highlights = listOf(
                "视觉升维：告别高饱和荧光渐变，全新打造「温润宣瓷白 × 曜石拉丝黑」静奢私人财富美学，哑光黑金总览卡与 0.5dp 精雕描边。",
                "真实内置 Gemini AI（免登录可用）：正式启用 Firebase AI Logic 与 App Check，免登录即享流式财务复盘、一句话/一段话结构化整理与多模态小票识图。",
                "本地优先 × 可选 Google 云端同步：未登录用户零门槛享受完整本地账本；登录 Google 账号后可一键备份至 Firestore 或跨设备恢复合并。",
                "传感器与自定义手势中心（移除摇一摇）：基于线性加速度计 Z 轴脉冲 + 陀螺仪防误触的「手机背部双击 / 三击」硬件识别，叠加双指滑动与「Z / V / O」画板，7 种触发全部自由重绑。"
            )
        ),
        ReleaseNoteEntry(
            version = "v1.0.0",
            buildLabel = "Build 1 · 光羽初版",
            date = "2026-12",
            headline = "全功能私人智能记账架构首发",
            highlights = listOf(
                "五页架构（明细、统计、AI 顾问、存钱、我的）与多场景独立账本。",
                "支持 LiteRT-LM 端侧离线本地大模型导入与自定义 OpenAI 兼容云端 API 方案路由。",
                "支付通知监听自动记账队列、心愿液态储蓄罐、52 周存钱挑战、预算红绿灯、周期账单、多币种换算与报销/AA 核销。",
                "生物识别安全锁、金额隐私掩码、CSV 导出与全量 JSON 备份恢复。"
            )
        )
    )

    BackHandler(onBack = onDismiss)
    LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 52.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    LumaModalHeader(
                        eyebrow = "RELEASE NOTES",
                        title = "版本与更新日志",
                        subtitle = "当前安装版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        onDismiss = onDismiss
                    )
                }

                if (onCheckForUpdate != null) {
                    item {
                        LumaPrimaryButton(
                            text = "立即检查 GitHub 新版本",
                            icon = LumaIcons.SystemUpdate,
                            onClick = {
                                onDismiss()
                                onCheckForUpdate()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                releases.forEach { rel ->
                    item {
                        LumaGlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(luma.champagne.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = rel.version,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = luma.champagne,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(rel.buildLabel, style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                                }
                                Text(rel.date, style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(rel.headline, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rel.highlights.forEach { bullet ->
                                    Text(
                                        text = "· $bullet",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = luma.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
}
