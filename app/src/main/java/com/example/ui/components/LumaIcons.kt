package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight, precision Apple-SF-inspired vector icon set for LumaLedger.
 * Replaces the 20 MB `material-icons-extended` DEX payload with ~60 crisp, cached 24dp vectors.
 */
object LumaIcons {
    private val ink = SolidColor(Color.Black)

    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.9f,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = ink,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }.build()

    private fun filledIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    private fun PathBuilder.circlePath(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        close()
    }

    private fun PathBuilder.roundRectPath(l: Float, t: Float, r: Float, b: Float, rx: Float) {
        moveTo(l + rx, t)
        lineTo(r - rx, t)
        quadTo(r, t, r, t + rx)
        lineTo(r, b - rx)
        quadTo(r, b, r - rx, b)
        lineTo(l + rx, b)
        quadTo(l, b, l, b - rx)
        lineTo(l, t + rx)
        quadTo(l, t, l + rx, t)
        close()
    }

    // ---- Navigation (Outlined & Active Filled/Bold) ----
    val ReceiptLongOutlined: ImageVector by lazy {
        strokeIcon("ReceiptLongOutlined", 1.75f) {
            moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f)
            lineTo(15.5f, 18.8f); lineTo(13f, 20.5f); lineTo(10.5f, 18.8f)
            lineTo(8f, 20.5f); lineTo(6f, 19f); close()
            moveTo(9f, 8.5f); lineTo(15f, 8.5f)
            moveTo(9f, 12f); lineTo(15f, 12f)
            moveTo(9f, 15.5f); lineTo(12.5f, 15.5f)
        }
    }
    val ReceiptLong: ImageVector by lazy {
        strokeIcon("ReceiptLong", 2.15f) {
            moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f)
            lineTo(15.5f, 18.8f); lineTo(13f, 20.5f); lineTo(10.5f, 18.8f)
            lineTo(8f, 20.5f); lineTo(6f, 19f); close()
            moveTo(9f, 8.5f); lineTo(15f, 8.5f)
            moveTo(9f, 12f); lineTo(15f, 12f)
            moveTo(9f, 15.5f); lineTo(12.5f, 15.5f)
        }
    }

    val PieChartOutlined: ImageVector by lazy {
        strokeIcon("PieChartOutlined", 1.75f) {
            circlePath(12f, 12f, 8.5f)
            moveTo(12f, 3.5f); lineTo(12f, 12f); lineTo(20.5f, 12f)
        }
    }
    val PieChart: ImageVector by lazy {
        filledIcon("PieChart") {
            path(fill = ink, pathFillType = PathFillType.EvenOdd) {
                moveTo(11f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, false, 20.5f, 13f)
                lineTo(11f, 13f); close()
            }
            path(fill = ink) {
                moveTo(13.5f, 3.2f)
                arcTo(8.2f, 8.2f, 0f, false, true, 20.8f, 10.5f)
                lineTo(13.5f, 10.5f); close()
            }
        }
    }

    val InsightsOutlined: ImageVector by lazy {
        strokeIcon("InsightsOutlined", 1.75f) {
            moveTo(3.5f, 16.5f); lineTo(8.5f, 11.5f); lineTo(12.5f, 14.5f); lineTo(18.5f, 7.5f)
            moveTo(15f, 7.5f); lineTo(18.5f, 7.5f); lineTo(18.5f, 11f)
            moveTo(19f, 16f); lineTo(19f, 19f); moveTo(17.5f, 17.5f); lineTo(20.5f, 17.5f)
        }
    }
    val Insights: ImageVector by lazy {
        strokeIcon("Insights", 2.2f) {
            moveTo(3.5f, 16.5f); lineTo(8.5f, 11.5f); lineTo(12.5f, 14.5f); lineTo(18.5f, 7.5f)
            moveTo(15f, 7.5f); lineTo(18.5f, 7.5f); lineTo(18.5f, 11f)
            moveTo(19f, 15.5f); lineTo(19f, 19.5f); moveTo(17f, 17.5f); lineTo(21f, 17.5f)
        }
    }

    val SavingsOutlined: ImageVector by lazy {
        strokeIcon("SavingsOutlined", 1.75f) {
            roundRectPath(4f, 7.5f, 20f, 18.5f, 4.5f)
            moveTo(9.5f, 11f); lineTo(14.5f, 11f)
            moveTo(12f, 4f); lineTo(12f, 7.5f)
            moveTo(8f, 18.5f); lineTo(8f, 20.5f)
            moveTo(16f, 18.5f); lineTo(16f, 20.5f)
        }
    }
    val Savings: ImageVector by lazy {
        strokeIcon("Savings", 2.2f) {
            roundRectPath(4f, 7.5f, 20f, 18.5f, 4.5f)
            moveTo(9.5f, 11f); lineTo(14.5f, 11f)
            moveTo(12f, 4f); lineTo(12f, 7.5f)
            moveTo(8f, 18.5f); lineTo(8f, 20.5f)
            moveTo(16f, 18.5f); lineTo(16f, 20.5f)
        }
    }

    val TuneOutlined: ImageVector by lazy {
        strokeIcon("TuneOutlined", 1.75f) {
            moveTo(4f, 7f); lineTo(13f, 7f); moveTo(17f, 7f); lineTo(20f, 7f)
            circlePath(15f, 7f, 2f)
            moveTo(4f, 12f); lineTo(7f, 12f); moveTo(11f, 12f); lineTo(20f, 12f)
            circlePath(9f, 12f, 2f)
            moveTo(4f, 17f); lineTo(13f, 17f); moveTo(17f, 17f); lineTo(20f, 17f)
            circlePath(15f, 17f, 2f)
        }
    }
    val Tune: ImageVector by lazy {
        strokeIcon("Tune", 2.2f) {
            moveTo(4f, 7f); lineTo(13f, 7f); moveTo(17f, 7f); lineTo(20f, 7f)
            circlePath(15f, 7f, 2f)
            moveTo(4f, 12f); lineTo(7f, 12f); moveTo(11f, 12f); lineTo(20f, 12f)
            circlePath(9f, 12f, 2f)
            moveTo(4f, 17f); lineTo(13f, 17f); moveTo(17f, 17f); lineTo(20f, 17f)
            circlePath(15f, 17f, 2f)
        }
    }

    // ---- Finance, Categories & Accounts ----
    val AccountBalance: ImageVector by lazy {
        strokeIcon("AccountBalance") {
            moveTo(3.5f, 9f); lineTo(12f, 4f); lineTo(20.5f, 9f); close()
            moveTo(6f, 9f); lineTo(6f, 17f)
            moveTo(10f, 9f); lineTo(10f, 17f)
            moveTo(14f, 9f); lineTo(14f, 17f)
            moveTo(18f, 9f); lineTo(18f, 17f)
            moveTo(3.5f, 19.5f); lineTo(20.5f, 19.5f)
        }
    }
    val AccountBalanceWallet: ImageVector by lazy {
        strokeIcon("AccountBalanceWallet") {
            roundRectPath(3.5f, 5.5f, 20.5f, 18.5f, 2.5f)
            roundRectPath(14.5f, 10f, 20.5f, 14f, 1.5f)
            circlePath(17.2f, 12f, 0.7f)
        }
    }
    val Payments: ImageVector by lazy {
        strokeIcon("Payments") {
            roundRectPath(3f, 6.5f, 21f, 17.5f, 2.5f)
            circlePath(12f, 12f, 2.6f)
            moveTo(6.5f, 10f); lineTo(6.5f, 14f)
            moveTo(17.5f, 10f); lineTo(17.5f, 14f)
        }
    }
    val CreditCard: ImageVector by lazy {
        strokeIcon("CreditCard") {
            roundRectPath(3f, 5.5f, 21f, 18.5f, 2.5f)
            moveTo(3f, 10f); lineTo(21f, 10f)
            moveTo(7f, 14.5f); lineTo(11f, 14.5f)
        }
    }
    val Restaurant: ImageVector by lazy {
        strokeIcon("Restaurant") {
            moveTo(7f, 4f); lineTo(7f, 10f)
            moveTo(5f, 4f); lineTo(5f, 8.5f); quadTo(5f, 10.5f, 7f, 10.5f)
            moveTo(9f, 4f); lineTo(9f, 8.5f); quadTo(9f, 10.5f, 7f, 10.5f)
            moveTo(7f, 10.5f); lineTo(7f, 20f)
            moveTo(16.5f, 4f); lineTo(16.5f, 20f)
            moveTo(16.5f, 4f); quadTo(13.5f, 6f, 13.5f, 12f); lineTo(16.5f, 12f)
        }
    }
    val Coffee: ImageVector by lazy {
        strokeIcon("Coffee") {
            moveTo(4.5f, 6f); lineTo(16.5f, 6f); lineTo(16.5f, 13.5f)
            quadTo(16.5f, 17.5f, 12.5f, 17.5f); lineTo(8.5f, 17.5f)
            quadTo(4.5f, 17.5f, 4.5f, 13.5f); close()
            moveTo(16.5f, 7.5f); lineTo(18.5f, 7.5f)
            quadTo(20.5f, 7.5f, 20.5f, 10f); quadTo(20.5f, 12.5f, 18.5f, 12.5f); lineTo(16.5f, 12.5f)
            moveTo(4f, 20.5f); lineTo(17.5f, 20.5f)
        }
    }
    val DirectionsBus: ImageVector by lazy {
        strokeIcon("DirectionsBus") {
            roundRectPath(4.5f, 4f, 19.5f, 17.5f, 2.5f)
            moveTo(4.5f, 12f); lineTo(19.5f, 12f)
            circlePath(8f, 14.8f, 0.8f); circlePath(16f, 14.8f, 0.8f)
            moveTo(7f, 17.5f); lineTo(7f, 20f); moveTo(17f, 17.5f); lineTo(17f, 20f)
        }
    }
    val ShoppingBag: ImageVector by lazy {
        strokeIcon("ShoppingBag") {
            roundRectPath(4.5f, 7.5f, 19.5f, 20f, 2.5f)
            moveTo(8.5f, 7.5f); quadTo(8.5f, 3.5f, 12f, 3.5f); quadTo(15.5f, 3.5f, 15.5f, 7.5f)
        }
    }
    val SportsEsports: ImageVector by lazy {
        strokeIcon("SportsEsports") {
            roundRectPath(3f, 7.5f, 21f, 16.5f, 4.5f)
            moveTo(8f, 10.5f); lineTo(8f, 13.5f); moveTo(6.5f, 12f); lineTo(9.5f, 12f)
            circlePath(15.2f, 11.2f, 0.7f); circlePath(17.2f, 13f, 0.7f)
        }
    }
    val Flight: ImageVector by lazy {
        strokeIcon("Flight") {
            moveTo(12f, 3.5f); lineTo(12f, 20.5f)
            moveTo(4f, 13f); lineTo(12f, 9.5f); lineTo(20f, 13f)
            moveTo(8.5f, 19.5f); lineTo(12f, 18f); lineTo(15.5f, 19.5f)
        }
    }
    val LocalHospital: ImageVector by lazy {
        strokeIcon("LocalHospital") {
            roundRectPath(4f, 4f, 20f, 20f, 3.5f)
            moveTo(12f, 8f); lineTo(12f, 16f)
            moveTo(8f, 12f); lineTo(16f, 12f)
        }
    }
    val School: ImageVector by lazy {
        strokeIcon("School") {
            moveTo(2.5f, 9.5f); lineTo(12f, 5f); lineTo(21.5f, 9.5f); lineTo(12f, 14f); close()
            moveTo(6f, 11.5f); lineTo(6f, 16.5f); quadTo(12f, 19.5f, 18f, 16.5f); lineTo(18f, 11.5f)
            moveTo(20.5f, 10.5f); lineTo(20.5f, 16f)
        }
    }
    val CardGiftcard: ImageVector by lazy {
        strokeIcon("CardGiftcard") {
            roundRectPath(3.5f, 8.5f, 20.5f, 19.5f, 2f)
            moveTo(12f, 8.5f); lineTo(12f, 19.5f)
            moveTo(3.5f, 12.5f); lineTo(20.5f, 12.5f)
            moveTo(12f, 8.5f); quadTo(9.5f, 4.5f, 7.5f, 6f); quadTo(6.5f, 8.5f, 12f, 8.5f)
            moveTo(12f, 8.5f); quadTo(14.5f, 4.5f, 16.5f, 6f); quadTo(17.5f, 8.5f, 12f, 8.5f)
        }
    }
    val Work: ImageVector by lazy {
        strokeIcon("Work") {
            roundRectPath(3.5f, 7.5f, 20.5f, 19.5f, 2.5f)
            moveTo(8.5f, 7.5f); lineTo(8.5f, 5.5f); quadTo(8.5f, 4f, 10f, 4f)
            lineTo(14f, 4f); quadTo(15.5f, 4f, 15.5f, 5.5f); lineTo(15.5f, 7.5f)
            moveTo(3.5f, 12.5f); lineTo(20.5f, 12.5f)
        }
    }

    // ---- AI, Cloud, System & Controls ----
    val AutoAwesome: ImageVector by lazy {
        strokeIcon("AutoAwesome") {
            moveTo(10.5f, 3.5f); quadTo(11f, 10f, 17.5f, 10.5f); quadTo(11f, 11f, 10.5f, 17.5f)
            quadTo(10f, 11f, 3.5f, 10.5f); quadTo(10f, 10f, 10.5f, 3.5f); close()
            moveTo(18f, 14.5f); lineTo(18f, 19.5f); moveTo(15.5f, 17f); lineTo(20.5f, 17f)
        }
    }
    val Backspace: ImageVector by lazy {
        strokeIcon("Backspace") {
            moveTo(8.5f, 6f); lineTo(20f, 6f); quadTo(21f, 6f, 21f, 7f)
            lineTo(21f, 17f); quadTo(21f, 18f, 20f, 18f); lineTo(8.5f, 18f)
            lineTo(3.5f, 12f); close()
            moveTo(11.5f, 9.5f); lineTo(16.5f, 14.5f)
            moveTo(16.5f, 9.5f); lineTo(11.5f, 14.5f)
        }
    }
    val Backup: ImageVector by lazy {
        strokeIcon("Backup") {
            moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.5f, 6.5f, 11f)
            quadTo(7.5f, 6.5f, 12f, 6.5f); quadTo(16.5f, 6.5f, 17.5f, 10.5f)
            quadTo(20.5f, 11f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f)
            moveTo(12f, 18.5f); lineTo(12f, 11.5f)
            moveTo(9.2f, 14f); lineTo(12f, 11.2f); lineTo(14.8f, 14f)
        }
    }
    val CheckCircleOutline: ImageVector by lazy {
        strokeIcon("CheckCircleOutline") {
            circlePath(12f, 12f, 8.5f)
            moveTo(8.5f, 12.2f); lineTo(11f, 14.7f); lineTo(15.8f, 9.5f)
        }
    }
    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft", 2.1f) {
            moveTo(14.5f, 6.5f); lineTo(9f, 12f); lineTo(14.5f, 17.5f)
        }
    }
    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", 2.1f) {
            moveTo(9.5f, 6.5f); lineTo(15f, 12f); lineTo(9.5f, 17.5f)
        }
    }
    val CloudDone: ImageVector by lazy {
        strokeIcon("CloudDone") {
            moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.5f, 6.5f, 11f)
            quadTo(7.5f, 6.5f, 12f, 6.5f); quadTo(16.5f, 6.5f, 17.5f, 10.5f)
            quadTo(20.5f, 11f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f); close()
            moveTo(9.2f, 13.5f); lineTo(11.2f, 15.5f); lineTo(15f, 11.5f)
        }
    }
    val CloudDownload: ImageVector by lazy {
        strokeIcon("CloudDownload") {
            moveTo(7f, 17.5f); quadTo(3.5f, 17.5f, 3.5f, 14f); quadTo(3.5f, 11f, 6.5f, 10.5f)
            quadTo(7.5f, 6f, 12f, 6f); quadTo(16.5f, 6f, 17.5f, 10f)
            quadTo(20.5f, 10.5f, 20.5f, 13.8f); quadTo(20.5f, 17.5f, 17f, 17.5f)
            moveTo(12f, 11.5f); lineTo(12f, 18.5f)
            moveTo(9.2f, 16f); lineTo(12f, 18.8f); lineTo(14.8f, 16f)
        }
    }
    val CloudOff: ImageVector by lazy {
        strokeIcon("CloudOff") {
            moveTo(4f, 4f); lineTo(20f, 20f)
            moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.5f, 6.5f, 11f)
            moveTo(9.5f, 7f); quadTo(14.5f, 5.8f, 17.5f, 10.5f)
            quadTo(20.5f, 11f, 20.5f, 14.2f); quadTo(20.5f, 16f, 19.2f, 17f)
            moveTo(7f, 18f); lineTo(15.5f, 18f)
        }
    }
    val CloudUpload: ImageVector by lazy { Backup }
    val DarkMode: ImageVector by lazy {
        strokeIcon("DarkMode") {
            moveTo(19.5f, 14.5f)
            arcTo(7.5f, 7.5f, 0f, true, true, 10.5f, 4.5f)
            arcTo(6f, 6f, 0f, false, false, 19.5f, 14.5f); close()
        }
    }
    val DeleteOutline: ImageVector by lazy {
        strokeIcon("DeleteOutline") {
            moveTo(5f, 7f); lineTo(19f, 7f)
            moveTo(9.5f, 7f); lineTo(10f, 4.5f); lineTo(14f, 4.5f); lineTo(14.5f, 7f)
            moveTo(7f, 7f); lineTo(7.8f, 19f); quadTo(8f, 20f, 9f, 20f)
            lineTo(15f, 20f); quadTo(16f, 20f, 16.2f, 19f); lineTo(17f, 7f)
            moveTo(10.5f, 11f); lineTo(10.5f, 16.5f)
            moveTo(13.5f, 11f); lineTo(13.5f, 16.5f)
        }
    }
    val DeleteSweep: ImageVector by lazy {
        strokeIcon("DeleteSweep") {
            moveTo(3.5f, 7.5f); lineTo(13.5f, 7.5f)
            moveTo(5f, 7.5f); lineTo(5.8f, 18.5f); lineTo(11.2f, 18.5f); lineTo(12f, 7.5f)
            moveTo(7f, 5f); lineTo(10f, 5f)
            moveTo(15f, 9f); lineTo(20.5f, 9f)
            moveTo(15f, 13f); lineTo(19.5f, 13f)
            moveTo(15f, 17f); lineTo(18f, 17f)
        }
    }
    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            moveTo(12f, 4.5f); lineTo(12f, 15.5f)
            moveTo(8f, 11.8f); lineTo(12f, 15.8f); lineTo(16f, 11.8f)
            moveTo(5f, 19.5f); lineTo(19f, 19.5f)
        }
    }
    val Draw: ImageVector by lazy {
        strokeIcon("Draw") {
            moveTo(4f, 19.5f); lineTo(8.5f, 18.5f); lineTo(18.5f, 8.5f)
            lineTo(15.5f, 5.5f); lineTo(5.5f, 15.5f); close()
            moveTo(13.5f, 7.5f); lineTo(16.5f, 10.5f)
        }
    }
    val ErrorOutline: ImageVector by lazy {
        strokeIcon("ErrorOutline") {
            circlePath(12f, 12f, 8.5f)
            moveTo(12f, 8f); lineTo(12f, 12.8f)
            circlePath(12f, 16f, 0.5f)
        }
    }
    val Fingerprint: ImageVector by lazy {
        strokeIcon("Fingerprint") {
            moveTo(6.5f, 10f); quadTo(6.5f, 5f, 12f, 5f); quadTo(17.5f, 5f, 17.5f, 10f)
            moveTo(9f, 16f); lineTo(9f, 10.5f); quadTo(9f, 7.8f, 12f, 7.8f); quadTo(15f, 7.8f, 15f, 10.5f); lineTo(15f, 14f)
            moveTo(12f, 11f); lineTo(12f, 19f)
            moveTo(6.5f, 13.5f); quadTo(6.5f, 17.5f, 9f, 19f)
            moveTo(17.5f, 13.5f); quadTo(17.5f, 16.5f, 15.5f, 18.5f)
        }
    }
    val FolderOpen: ImageVector by lazy {
        strokeIcon("FolderOpen") {
            moveTo(3.5f, 6.5f); lineTo(9.5f, 6.5f); lineTo(11.5f, 8.8f); lineTo(20.5f, 8.8f)
            lineTo(20.5f, 18.5f); lineTo(3.5f, 18.5f); close()
            moveTo(3.5f, 11.5f); lineTo(20.5f, 11.5f)
        }
    }
    val FormatListBulleted: ImageVector by lazy {
        strokeIcon("FormatListBulleted") {
            circlePath(5.2f, 7f, 0.7f); moveTo(9f, 7f); lineTo(19.5f, 7f)
            circlePath(5.2f, 12f, 0.7f); moveTo(9f, 12f); lineTo(19.5f, 12f)
            circlePath(5.2f, 17f, 0.7f); moveTo(9f, 17f); lineTo(19.5f, 17f)
        }
    }
    val Gesture: ImageVector by lazy {
        strokeIcon("Gesture") {
            moveTo(4f, 7.5f); quadTo(7.5f, 4f, 10f, 8f); quadTo(12.5f, 12f, 7.5f, 16f)
            quadTo(12f, 13f, 15.5f, 15.5f); quadTo(18f, 17.5f, 20f, 15.5f)
        }
    }
    val HistoryEdu: ImageVector by lazy {
        strokeIcon("HistoryEdu") {
            roundRectPath(5f, 4f, 19f, 20f, 2.5f)
            moveTo(8.5f, 8.5f); lineTo(15.5f, 8.5f)
            moveTo(8.5f, 12f); lineTo(15.5f, 12f)
            moveTo(8.5f, 15.5f); lineTo(13f, 15.5f)
        }
    }
    val LocalFireDepartment: ImageVector by lazy {
        strokeIcon("LocalFireDepartment") {
            moveTo(12f, 3.5f); quadTo(17.5f, 8.5f, 17.5f, 14f)
            arcTo(5.5f, 5.5f, 0f, true, true, 6.5f, 14f)
            quadTo(6.5f, 10.5f, 9.5f, 8.5f); quadTo(9.2f, 11f, 11f, 11.5f)
            quadTo(10.5f, 7.5f, 12f, 3.5f); close()
        }
    }
    val Memory: ImageVector by lazy {
        strokeIcon("Memory") {
            roundRectPath(6.5f, 6.5f, 17.5f, 17.5f, 2f)
            roundRectPath(9.5f, 9.5f, 14.5f, 14.5f, 0.8f)
            moveTo(9.5f, 4f); lineTo(9.5f, 6.5f); moveTo(14.5f, 4f); lineTo(14.5f, 6.5f)
            moveTo(9.5f, 17.5f); lineTo(9.5f, 20f); moveTo(14.5f, 17.5f); lineTo(14.5f, 20f)
            moveTo(4f, 9.5f); lineTo(6.5f, 9.5f); moveTo(4f, 14.5f); lineTo(6.5f, 14.5f)
            moveTo(17.5f, 9.5f); lineTo(20f, 9.5f); moveTo(17.5f, 14.5f); lineTo(20f, 14.5f)
        }
    }
    val NewReleases: ImageVector by lazy {
        strokeIcon("NewReleases") {
            circlePath(12f, 12f, 8.5f)
            moveTo(12f, 8f); lineTo(12f, 12.8f)
            circlePath(12f, 16f, 0.5f)
        }
    }
    val NotificationsActive: ImageVector by lazy {
        strokeIcon("NotificationsActive") {
            moveTo(6.5f, 16.5f); lineTo(17.5f, 16.5f)
            moveTo(7.5f, 16.5f); lineTo(7.5f, 11f); quadTo(7.5f, 6.5f, 12f, 6.5f)
            quadTo(16.5f, 6.5f, 16.5f, 11f); lineTo(16.5f, 16.5f)
            moveTo(10f, 19.5f); quadTo(12f, 21f, 14f, 19.5f)
            moveTo(4.2f, 9.5f); quadTo(4.8f, 6.5f, 7f, 5f)
            moveTo(19.8f, 9.5f); quadTo(19.2f, 6.5f, 17f, 5f)
        }
    }
    val PhotoLibrary: ImageVector by lazy {
        strokeIcon("PhotoLibrary") {
            roundRectPath(4f, 4.5f, 20f, 19.5f, 2.5f)
            circlePath(9f, 9.5f, 1.4f)
            moveTo(5.5f, 17.5f); lineTo(10.5f, 12.5f); lineTo(13.8f, 15.8f)
            lineTo(16.2f, 13.4f); lineTo(19f, 17.5f)
        }
    }
    val Repeat: ImageVector by lazy {
        strokeIcon("Repeat") {
            moveTo(5f, 10f); lineTo(5f, 8f); quadTo(5f, 6.5f, 6.5f, 6.5f); lineTo(18.5f, 6.5f)
            moveTo(16f, 4f); lineTo(18.8f, 6.5f); lineTo(16f, 9f)
            moveTo(19f, 14f); lineTo(19f, 16f); quadTo(19f, 17.5f, 17.5f, 17.5f); lineTo(5.5f, 17.5f)
            moveTo(8f, 15f); lineTo(5.2f, 17.5f); lineTo(8f, 20f)
        }
    }
    val Restore: ImageVector by lazy {
        strokeIcon("Restore") {
            moveTo(5.5f, 12f)
            arcTo(6.8f, 6.8f, 0f, true, true, 7.5f, 17f)
            moveTo(4f, 8.5f); lineTo(5.5f, 12f); lineTo(9f, 10.5f)
            moveTo(12f, 8.5f); lineTo(12f, 12.2f); lineTo(14.8f, 13.8f)
        }
    }
    val Sensors: ImageVector by lazy {
        strokeIcon("Sensors") {
            circlePath(12f, 12f, 1.5f)
            moveTo(8.5f, 8.5f); quadTo(6.5f, 12f, 8.5f, 15.5f)
            moveTo(15.5f, 8.5f); quadTo(17.5f, 12f, 15.5f, 15.5f)
            moveTo(5.8f, 6f); quadTo(3f, 12f, 5.8f, 18f)
            moveTo(18.2f, 6f); quadTo(21f, 12f, 18.2f, 18f)
        }
    }
    val Speed: ImageVector by lazy {
        strokeIcon("Speed") {
            moveTo(4.5f, 16.5f)
            arcTo(8.2f, 8.2f, 0f, true, true, 19.5f, 16.5f)
            moveTo(12f, 15f); lineTo(16.2f, 10.5f)
            circlePath(12f, 15.2f, 1.2f)
        }
    }
    val SwapHoriz: ImageVector by lazy {
        strokeIcon("SwapHoriz") {
            moveTo(5f, 9f); lineTo(19f, 9f); moveTo(15.5f, 6f); lineTo(19f, 9f); lineTo(15.5f, 12f)
            moveTo(19f, 15f); lineTo(5f, 15f); moveTo(8.5f, 12f); lineTo(5f, 15f); lineTo(8.5f, 18f)
        }
    }
    val SwipeVertical: ImageVector by lazy {
        strokeIcon("SwipeVertical") {
            moveTo(12f, 4.5f); lineTo(12f, 19.5f)
            moveTo(8.5f, 8f); lineTo(12f, 4.5f); lineTo(15.5f, 8f)
            moveTo(8.5f, 16f); lineTo(12f, 19.5f); lineTo(15.5f, 16f)
        }
    }
    val SystemUpdate: ImageVector by lazy {
        strokeIcon("SystemUpdate") {
            roundRectPath(6f, 3.5f, 18f, 20.5f, 2.5f)
            moveTo(12f, 8.5f); lineTo(12f, 15.5f)
            moveTo(9.2f, 13f); lineTo(12f, 15.8f); lineTo(14.8f, 13f)
        }
    }
    val TouchApp: ImageVector by lazy {
        strokeIcon("TouchApp") {
            moveTo(10f, 12f); lineTo(10f, 7.5f); quadTo(10f, 6f, 11.5f, 6f); quadTo(13f, 6f, 13f, 7.5f)
            lineTo(13f, 12f); lineTo(16.5f, 12.8f); quadTo(18f, 13.2f, 18f, 15f)
            lineTo(17.5f, 18.5f); quadTo(17.2f, 20f, 15.5f, 20f); lineTo(9.5f, 20f)
            lineTo(6.5f, 15f); quadTo(6f, 13.5f, 7.5f, 13f); lineTo(10f, 14f)
            moveTo(7.5f, 7.5f); quadTo(8.5f, 3.5f, 12f, 3.5f); quadTo(15.5f, 3.5f, 16.5f, 7.5f)
        }
    }
    val TrendingUp: ImageVector by lazy {
        strokeIcon("TrendingUp") {
            moveTo(3.5f, 16.5f); lineTo(9.5f, 10.5f); lineTo(13.5f, 14.5f); lineTo(20f, 7.5f)
            moveTo(15.5f, 7.5f); lineTo(20f, 7.5f); lineTo(20f, 12f)
        }
    }
    val Visibility: ImageVector by lazy {
        strokeIcon("Visibility") {
            moveTo(3f, 12f); quadTo(12f, 4.5f, 21f, 12f); quadTo(12f, 19.5f, 3f, 12f); close()
            circlePath(12f, 12f, 2.6f)
        }
    }
    val VisibilityOff: ImageVector by lazy {
        strokeIcon("VisibilityOff") {
            moveTo(4f, 4f); lineTo(20f, 20f)
            moveTo(3f, 12f); quadTo(7.5f, 7.5f, 12f, 7.5f)
            moveTo(15.8f, 8.6f); quadTo(18.6f, 9.8f, 21f, 12f)
            moveTo(21f, 12f); quadTo(16.5f, 16.5f, 12f, 16.5f)
            moveTo(8.2f, 15.4f); quadTo(5.4f, 14.2f, 3f, 12f)
        }
    }
    val WarningAmber: ImageVector by lazy {
        strokeIcon("WarningAmber") {
            moveTo(12f, 4f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close()
            moveTo(12f, 9.5f); lineTo(12f, 13.5f)
            circlePath(12f, 16.3f, 0.5f)
        }
    }

    // ---- v2.2.0 Heavy-User Workflow Icons (Zero DEX bloat) ----
    val Label: ImageVector by lazy {
        strokeIcon("Label") {
            moveTo(4f, 6.5f); lineTo(14.5f, 6.5f); lineTo(20.5f, 12f)
            lineTo(14.5f, 17.5f); lineTo(4f, 17.5f); close()
            circlePath(8f, 12f, 1.1f)
        }
    }
    val FilterList: ImageVector by lazy {
        strokeIcon("FilterList") {
            moveTo(4f, 6.5f); lineTo(20f, 6.5f)
            moveTo(7f, 12f); lineTo(17f, 12f)
            moveTo(10f, 17.5f); lineTo(14f, 17.5f)
        }
    }
    val Undo: ImageVector by lazy {
        strokeIcon("Undo") {
            moveTo(8.5f, 7.5f); lineTo(4.5f, 11.5f); lineTo(8.5f, 15.5f)
            moveTo(5f, 11.5f); lineTo(14.5f, 11.5f)
            arcTo(4.5f, 4.5f, 0f, true, true, 14.5f, 20.5f)
            lineTo(11f, 20.5f)
        }
    }
    val DoneAll: ImageVector by lazy {
        strokeIcon("DoneAll") {
            moveTo(3.5f, 12.5f); lineTo(7.2f, 16.2f); lineTo(14.5f, 8.2f)
            moveTo(10.5f, 14.5f); lineTo(12.2f, 16.2f); lineTo(20.5f, 7.5f)
        }
    }
    val DriveFileMove: ImageVector by lazy {
        strokeIcon("DriveFileMove") {
            moveTo(3.5f, 6.5f); lineTo(9.5f, 6.5f); lineTo(11.5f, 8.8f); lineTo(20.5f, 8.8f)
            lineTo(20.5f, 18.5f); lineTo(3.5f, 18.5f); close()
            moveTo(9f, 13.5f); lineTo(15f, 13.5f)
            moveTo(12.6f, 11.2f); lineTo(15.2f, 13.5f); lineTo(12.6f, 15.8f)
        }
    }
    val CalendarMonth: ImageVector by lazy {
        strokeIcon("CalendarMonth") {
            roundRectPath(4f, 5.5f, 20f, 20f, 2.5f)
            moveTo(8f, 3.5f); lineTo(8f, 7f)
            moveTo(16f, 3.5f); lineTo(16f, 7f)
            moveTo(4f, 10f); lineTo(20f, 10f)
            circlePath(8.5f, 13.5f, 0.7f); circlePath(12f, 13.5f, 0.7f); circlePath(15.5f, 13.5f, 0.7f)
            circlePath(8.5f, 16.8f, 0.7f); circlePath(12f, 16.8f, 0.7f)
        }
    }
    val BookmarkAdd: ImageVector by lazy {
        strokeIcon("BookmarkAdd") {
            moveTo(6.5f, 4.5f); lineTo(17.5f, 4.5f); lineTo(17.5f, 20f)
            lineTo(12f, 16.2f); lineTo(6.5f, 20f); close()
            moveTo(12f, 8f); lineTo(12f, 12.6f)
            moveTo(9.7f, 10.3f); lineTo(14.3f, 10.3f)
        }
    }
    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
            moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
        }
    }
    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            moveTo(4.5f, 19.5f); lineTo(8.8f, 18.6f); lineTo(19f, 8.4f)
            lineTo(15.6f, 5f); lineTo(5.4f, 15.2f); close()
            moveTo(13.5f, 7.1f); lineTo(16.9f, 10.5f)
        }
    }
    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            circlePath(10.8f, 10.8f, 6.2f)
            moveTo(15.4f, 15.4f); lineTo(19.8f, 19.8f)
        }
    }
}
