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
 * Bespoke iOS 26 / Swiss-Luxury Duotone-Glass Vector Icon System for 文文拾光 (ww.folio).
 *
 * Every icon is handcrafted on a 24×24 optical grid with:
 * - Uniform 1.85dp–2.05dp rounded strokes (`StrokeCap.Round`, `StrokeJoin.Round`)
 * - Delicate tonal inner fills (`fillAlpha = 0.12f–0.18f`) that dynamically inherit Compose `tint`
 *   in both Light & Dark themes for subtle glass depth
 * - Clean optical breaks around intersections (zero lines bleeding through slider knobs or lenses)
 * - Zero dependency on the 20 MB `material-icons-extended` DEX artifact.
 */
object LumaIcons {
    private val ink = SolidColor(Color.Black)

    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.85f,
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

    private fun duotoneIcon(
        name: String,
        strokeWidth: Float = 1.85f,
        fillAlpha: Float = 0.14f,
        fillPath: PathBuilder.() -> Unit,
        strokePath: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = ink,
            fillAlpha = fillAlpha,
            pathFillType = PathFillType.EvenOdd,
            pathBuilder = fillPath
        )
        path(
            fill = null,
            stroke = ink,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = strokePath
        )
    }.build()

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

    private fun PathBuilder.receiptSilhouette() {
        moveTo(7.5f, 3.5f)
        lineTo(16.5f, 3.5f)
        quadTo(18.5f, 3.5f, 18.5f, 5.5f)
        lineTo(18.5f, 19.6f)
        quadTo(17.2f, 20.8f, 15.8f, 19.4f)
        quadTo(14.5f, 18.1f, 13.2f, 19.4f)
        quadTo(12f, 20.6f, 10.8f, 19.4f)
        quadTo(9.5f, 18.1f, 8.2f, 19.4f)
        quadTo(6.8f, 20.8f, 5.5f, 19.6f)
        lineTo(5.5f, 5.5f)
        quadTo(5.5f, 3.5f, 7.5f, 3.5f)
        close()
    }

    // ---- Navigation Dock Icons (Refined Outlined & Sculpted Active Duotone) ----
    val ReceiptLongOutlined: ImageVector by lazy {
        strokeIcon("ReceiptLongOutlined", 1.75f) {
            receiptSilhouette()
            moveTo(9f, 8.2f); lineTo(15f, 8.2f)
            moveTo(9f, 11.8f); lineTo(15f, 11.8f)
            moveTo(9f, 15.2f); lineTo(12.6f, 15.2f)
        }
    }
    val ReceiptLong: ImageVector by lazy {
        duotoneIcon(
            name = "ReceiptLong",
            strokeWidth = 2.0f,
            fillAlpha = 0.16f,
            fillPath = { receiptSilhouette() },
            strokePath = {
                receiptSilhouette()
                moveTo(9f, 8.2f); lineTo(15f, 8.2f)
                moveTo(9f, 11.8f); lineTo(15f, 11.8f)
                moveTo(9f, 15.2f); lineTo(12.8f, 15.2f)
            }
        )
    }

    val PieChartOutlined: ImageVector by lazy {
        strokeIcon("PieChartOutlined", 1.75f) {
            // Main 270-degree ring segment
            moveTo(11.2f, 4f)
            arcTo(8f, 8f, 0f, true, false, 19.2f, 12.8f)
            lineTo(11.2f, 12.8f)
            close()
            // Detached sculpted champagne slice
            moveTo(13.8f, 3.6f)
            arcTo(7.4f, 7.4f, 0f, false, true, 20.4f, 10.2f)
            lineTo(13.8f, 10.2f)
            close()
        }
    }
    val PieChart: ImageVector by lazy {
        duotoneIcon(
            name = "PieChart",
            strokeWidth = 2.0f,
            fillAlpha = 0.18f,
            fillPath = {
                moveTo(11.2f, 4f)
                arcTo(8f, 8f, 0f, true, false, 19.2f, 12.8f)
                lineTo(11.2f, 12.8f)
                close()
                moveTo(13.8f, 3.6f)
                arcTo(7.4f, 7.4f, 0f, false, true, 20.4f, 10.2f)
                lineTo(13.8f, 10.2f)
                close()
            },
            strokePath = {
                moveTo(11.2f, 4f)
                arcTo(8f, 8f, 0f, true, false, 19.2f, 12.8f)
                lineTo(11.2f, 12.8f)
                close()
                moveTo(13.8f, 3.6f)
                arcTo(7.4f, 7.4f, 0f, false, true, 20.4f, 10.2f)
                lineTo(13.8f, 10.2f)
                close()
            }
        )
    }

    val InsightsOutlined: ImageVector by lazy {
        strokeIcon("InsightsOutlined", 1.75f) {
            // Smooth rising wealth curve
            moveTo(3.5f, 17f)
            curveTo(6.5f, 16.5f, 7.2f, 11.2f, 10f, 11.8f)
            curveTo(12.2f, 12.3f, 12.5f, 14.2f, 14.5f, 12.2f)
            lineTo(18.8f, 7.2f)
            moveTo(15.2f, 7.2f); lineTo(18.8f, 7.2f); lineTo(18.8f, 10.8f)
            // Crisp 4-point AI star sparkle
            moveTo(18.5f, 14.2f)
            quadTo(18.8f, 17f, 21.3f, 17.3f)
            quadTo(18.8f, 17.6f, 18.5f, 20.3f)
            quadTo(18.2f, 17.6f, 15.7f, 17.3f)
            quadTo(18.2f, 17f, 18.5f, 14.2f)
            close()
        }
    }
    val Insights: ImageVector by lazy {
        duotoneIcon(
            name = "Insights",
            strokeWidth = 2.0f,
            fillAlpha = 0.22f,
            fillPath = {
                moveTo(18.5f, 14.2f)
                quadTo(18.8f, 17f, 21.3f, 17.3f)
                quadTo(18.8f, 17.6f, 18.5f, 20.3f)
                quadTo(18.2f, 17.6f, 15.7f, 17.3f)
                quadTo(18.2f, 17f, 18.5f, 14.2f)
                close()
            },
            strokePath = {
                moveTo(3.5f, 17f)
                curveTo(6.5f, 16.5f, 7.2f, 11.2f, 10f, 11.8f)
                curveTo(12.2f, 12.3f, 12.5f, 14.2f, 14.5f, 12.2f)
                lineTo(18.8f, 7.2f)
                moveTo(15.2f, 7.2f); lineTo(18.8f, 7.2f); lineTo(18.8f, 10.8f)
                moveTo(18.5f, 14.2f)
                quadTo(18.8f, 17f, 21.3f, 17.3f)
                quadTo(18.8f, 17.6f, 18.5f, 20.3f)
                quadTo(18.2f, 17.6f, 15.7f, 17.3f)
                quadTo(18.2f, 17f, 18.5f, 14.2f)
                close()
            }
        )
    }

    private fun PathBuilder.coinJarSilhouette() {
        // Sculpted glass savings jar / treasure pot with gentle shoulder curve
        moveTo(8.5f, 8.2f)
        lineTo(15.5f, 8.2f)
        curveTo(18.8f, 8.8f, 20f, 11.6f, 19.6f, 15.2f)
        curveTo(19.2f, 18.4f, 17.4f, 20.2f, 14.6f, 20.2f)
        lineTo(9.4f, 20.2f)
        curveTo(6.6f, 20.2f, 4.8f, 18.4f, 4.4f, 15.2f)
        curveTo(4f, 11.6f, 5.2f, 8.8f, 8.5f, 8.2f)
        close()
    }

    val SavingsOutlined: ImageVector by lazy {
        strokeIcon("SavingsOutlined", 1.75f) {
            coinJarSilhouette()
            // Jar collar rim
            moveTo(8f, 8.2f); lineTo(16f, 8.2f)
            // Floating coin entering the jar
            circlePath(12f, 4.6f, 1.85f)
            // Inner coin shine arc
            moveTo(9.5f, 13.8f); lineTo(14.5f, 13.8f)
            moveTo(12f, 11.6f); lineTo(12f, 16.4f)
        }
    }
    val Savings: ImageVector by lazy {
        duotoneIcon(
            name = "Savings",
            strokeWidth = 2.0f,
            fillAlpha = 0.16f,
            fillPath = {
                coinJarSilhouette()
                circlePath(12f, 4.6f, 1.85f)
            },
            strokePath = {
                coinJarSilhouette()
                circlePath(12f, 4.6f, 1.85f)
                moveTo(9.5f, 13.8f); lineTo(14.5f, 13.8f)
                moveTo(12f, 11.6f); lineTo(12f, 16.4f)
            }
        )
    }

    val TuneOutlined: ImageVector by lazy {
        strokeIcon("TuneOutlined", 1.75f) {
            // Precision Swiss sliders with clean track breaks around every knob
            moveTo(4f, 6.8f); lineTo(12.2f, 6.8f); moveTo(17.8f, 6.8f); lineTo(20f, 6.8f)
            circlePath(15f, 6.8f, 2.1f)
            moveTo(4f, 12f); lineTo(6.2f, 12f); moveTo(11.8f, 12f); lineTo(20f, 12f)
            circlePath(9f, 12f, 2.1f)
            moveTo(4f, 17.2f); lineTo(12.2f, 17.2f); moveTo(17.8f, 17.2f); lineTo(20f, 17.2f)
            circlePath(15f, 17.2f, 2.1f)
        }
    }
    val Tune: ImageVector by lazy {
        duotoneIcon(
            name = "Tune",
            strokeWidth = 2.0f,
            fillAlpha = 0.22f,
            fillPath = {
                circlePath(15f, 6.8f, 2.1f)
                circlePath(9f, 12f, 2.1f)
                circlePath(15f, 17.2f, 2.1f)
            },
            strokePath = {
                moveTo(4f, 6.8f); lineTo(12.2f, 6.8f); moveTo(17.8f, 6.8f); lineTo(20f, 6.8f)
                circlePath(15f, 6.8f, 2.1f)
                moveTo(4f, 12f); lineTo(6.2f, 12f); moveTo(11.8f, 12f); lineTo(20f, 12f)
                circlePath(9f, 12f, 2.1f)
                moveTo(4f, 17.2f); lineTo(12.2f, 17.2f); moveTo(17.8f, 17.2f); lineTo(20f, 17.2f)
                circlePath(15f, 17.2f, 2.1f)
            }
        )
    }

    // ---- Finance, Categories & Accounts (Sculpted Duotone-Glass Vectors) ----
    val AccountBalance: ImageVector by lazy {
        duotoneIcon(
            name = "AccountBalance",
            fillPath = {
                moveTo(3.8f, 9f); lineTo(12f, 4.2f); lineTo(20.2f, 9f); close()
            },
            strokePath = {
                moveTo(3.8f, 9f); lineTo(12f, 4.2f); lineTo(20.2f, 9f); close()
                moveTo(6.2f, 9.4f); lineTo(6.2f, 16.8f)
                moveTo(10.1f, 9.4f); lineTo(10.1f, 16.8f)
                moveTo(13.9f, 9.4f); lineTo(13.9f, 16.8f)
                moveTo(17.8f, 9.4f); lineTo(17.8f, 16.8f)
                moveTo(3.8f, 19.6f); lineTo(20.2f, 19.6f)
            }
        )
    }
    val AccountBalanceWallet: ImageVector by lazy {
        duotoneIcon(
            name = "AccountBalanceWallet",
            fillPath = {
                roundRectPath(3.5f, 5.8f, 20.5f, 18.6f, 3.2f)
            },
            strokePath = {
                roundRectPath(3.5f, 5.8f, 20.5f, 18.6f, 3.2f)
                roundRectPath(14.6f, 10f, 20.5f, 14.4f, 1.8f)
                circlePath(17.3f, 12.2f, 0.75f)
            }
        )
    }
    val Payments: ImageVector by lazy {
        duotoneIcon(
            name = "Payments",
            fillPath = {
                roundRectPath(3.2f, 6.2f, 20.8f, 17.8f, 3f)
            },
            strokePath = {
                roundRectPath(3.2f, 6.2f, 20.8f, 17.8f, 3f)
                circlePath(12f, 12f, 2.7f)
                moveTo(6.8f, 10.2f); lineTo(6.8f, 13.8f)
                moveTo(17.2f, 10.2f); lineTo(17.2f, 13.8f)
            }
        )
    }
    val CreditCard: ImageVector by lazy {
        duotoneIcon(
            name = "CreditCard",
            fillPath = {
                roundRectPath(3.2f, 5.6f, 20.8f, 18.4f, 3f)
            },
            strokePath = {
                roundRectPath(3.2f, 5.6f, 20.8f, 18.4f, 3f)
                moveTo(3.4f, 10.2f); lineTo(20.6f, 10.2f)
                moveTo(7f, 14.6f); lineTo(11.4f, 14.6f)
                circlePath(16.8f, 14.6f, 1.1f)
            }
        )
    }
    val Restaurant: ImageVector by lazy {
        duotoneIcon(
            name = "Restaurant",
            fillPath = {
                moveTo(16.8f, 4f); quadTo(13.4f, 6.2f, 13.6f, 12.2f); lineTo(16.8f, 12.2f); close()
            },
            strokePath = {
                moveTo(7.2f, 4f); lineTo(7.2f, 10.2f)
                moveTo(5f, 4.2f); lineTo(5f, 8.2f); quadTo(5f, 10.6f, 7.2f, 10.6f)
                moveTo(9.4f, 4.2f); lineTo(9.4f, 8.2f); quadTo(9.4f, 10.6f, 7.2f, 10.6f)
                moveTo(7.2f, 10.6f); lineTo(7.2f, 20f)
                moveTo(16.8f, 4f); lineTo(16.8f, 20f)
                moveTo(16.8f, 4f); quadTo(13.4f, 6.2f, 13.6f, 12.2f); lineTo(16.8f, 12.2f)
            }
        )
    }
    val Coffee: ImageVector by lazy {
        duotoneIcon(
            name = "Coffee",
            fillPath = {
                moveTo(4.6f, 7.2f); lineTo(16.4f, 7.2f); lineTo(16.4f, 13.8f)
                quadTo(16.4f, 17.6f, 12.6f, 17.6f); lineTo(8.4f, 17.6f)
                quadTo(4.6f, 17.6f, 4.6f, 13.8f); close()
            },
            strokePath = {
                moveTo(4.6f, 7.2f); lineTo(16.4f, 7.2f); lineTo(16.4f, 13.8f)
                quadTo(16.4f, 17.6f, 12.6f, 17.6f); lineTo(8.4f, 17.6f)
                quadTo(4.6f, 17.6f, 4.6f, 13.8f); close()
                moveTo(16.4f, 8.6f); lineTo(18.4f, 8.6f)
                quadTo(20.6f, 8.6f, 20.6f, 11f); quadTo(20.6f, 13.4f, 18.4f, 13.4f); lineTo(16.4f, 13.4f)
                moveTo(8.8f, 4.2f); quadTo(9.5f, 3.2f, 8.8f, 2.4f)
                moveTo(12.2f, 4.2f); quadTo(12.9f, 3.2f, 12.2f, 2.4f)
                moveTo(4.2f, 20.4f); lineTo(17.2f, 20.4f)
            }
        )
    }
    val DirectionsBus: ImageVector by lazy {
        duotoneIcon(
            name = "DirectionsBus",
            fillPath = {
                roundRectPath(4.5f, 4.2f, 19.5f, 17.4f, 3f)
            },
            strokePath = {
                roundRectPath(4.5f, 4.2f, 19.5f, 17.4f, 3f)
                moveTo(4.7f, 11.8f); lineTo(19.3f, 11.8f)
                circlePath(8f, 14.6f, 0.85f); circlePath(16f, 14.6f, 0.85f)
                moveTo(7.2f, 17.4f); lineTo(7.2f, 20f); moveTo(16.8f, 17.4f); lineTo(16.8f, 20f)
            }
        )
    }
    val ShoppingBag: ImageVector by lazy {
        duotoneIcon(
            name = "ShoppingBag",
            fillPath = {
                roundRectPath(4.5f, 7.8f, 19.5f, 20f, 3f)
            },
            strokePath = {
                roundRectPath(4.5f, 7.8f, 19.5f, 20f, 3f)
                moveTo(8.6f, 7.8f); quadTo(8.6f, 3.6f, 12f, 3.6f); quadTo(15.4f, 3.6f, 15.4f, 7.8f)
                moveTo(9.5f, 11.4f); quadTo(12f, 13.4f, 14.5f, 11.4f)
            }
        )
    }
    val SportsEsports: ImageVector by lazy {
        duotoneIcon(
            name = "SportsEsports",
            fillPath = {
                roundRectPath(3.2f, 7.4f, 20.8f, 16.8f, 4.7f)
            },
            strokePath = {
                roundRectPath(3.2f, 7.4f, 20.8f, 16.8f, 4.7f)
                moveTo(8.2f, 10.6f); lineTo(8.2f, 13.6f); moveTo(6.7f, 12.1f); lineTo(9.7f, 12.1f)
                circlePath(15f, 11.2f, 0.75f); circlePath(17.2f, 13.1f, 0.75f)
            }
        )
    }
    val Flight: ImageVector by lazy {
        duotoneIcon(
            name = "Flight",
            fillPath = {
                moveTo(12f, 3.5f); lineTo(14.2f, 9.8f); lineTo(20.2f, 13.2f); lineTo(13.8f, 13.2f)
                lineTo(13.2f, 18.2f); lineTo(15.5f, 19.8f); lineTo(12f, 18.8f); lineTo(8.5f, 19.8f)
                lineTo(10.8f, 18.2f); lineTo(10.2f, 13.2f); lineTo(3.8f, 13.2f); lineTo(9.8f, 9.8f); close()
            },
            strokePath = {
                moveTo(12f, 3.8f); lineTo(12f, 20.2f)
                moveTo(4f, 13.2f); lineTo(12f, 9.2f); lineTo(20f, 13.2f)
                moveTo(8.6f, 19.4f); lineTo(12f, 17.8f); lineTo(15.4f, 19.4f)
            }
        )
    }
    val LocalHospital: ImageVector by lazy {
        duotoneIcon(
            name = "LocalHospital",
            fillPath = {
                roundRectPath(4f, 4f, 20f, 20f, 4.2f)
            },
            strokePath = {
                roundRectPath(4f, 4f, 20f, 20f, 4.2f)
                moveTo(12f, 8.2f); lineTo(12f, 15.8f)
                moveTo(8.2f, 12f); lineTo(15.8f, 12f)
            }
        )
    }
    val School: ImageVector by lazy {
        duotoneIcon(
            name = "School",
            fillPath = {
                moveTo(2.8f, 9.5f); lineTo(12f, 5f); lineTo(21.2f, 9.5f); lineTo(12f, 14f); close()
            },
            strokePath = {
                moveTo(2.8f, 9.5f); lineTo(12f, 5f); lineTo(21.2f, 9.5f); lineTo(12f, 14f); close()
                moveTo(6.2f, 11.6f); lineTo(6.2f, 16.4f); quadTo(12f, 19.4f, 17.8f, 16.4f); lineTo(17.8f, 11.6f)
                moveTo(20.4f, 10.6f); lineTo(20.4f, 16.2f)
            }
        )
    }
    val CardGiftcard: ImageVector by lazy {
        duotoneIcon(
            name = "CardGiftcard",
            fillPath = {
                roundRectPath(3.6f, 8.8f, 20.4f, 19.6f, 2.6f)
            },
            strokePath = {
                roundRectPath(3.6f, 8.8f, 20.4f, 19.6f, 2.6f)
                moveTo(12f, 8.8f); lineTo(12f, 19.6f)
                moveTo(3.8f, 12.8f); lineTo(20.2f, 12.8f)
                moveTo(12f, 8.8f); quadTo(9.4f, 4.4f, 7.4f, 6.1f); quadTo(6.4f, 8.8f, 12f, 8.8f)
                moveTo(12f, 8.8f); quadTo(14.6f, 4.4f, 16.6f, 6.1f); quadTo(17.6f, 8.8f, 12f, 8.8f)
            }
        )
    }
    val Work: ImageVector by lazy {
        duotoneIcon(
            name = "Work",
            fillPath = {
                roundRectPath(3.5f, 7.6f, 20.5f, 19.4f, 3f)
            },
            strokePath = {
                roundRectPath(3.5f, 7.6f, 20.5f, 19.4f, 3f)
                moveTo(8.6f, 7.6f); lineTo(8.6f, 5.6f); quadTo(8.6f, 4.2f, 10f, 4.2f)
                lineTo(14f, 4.2f); quadTo(15.4f, 4.2f, 15.4f, 5.6f); lineTo(15.4f, 7.6f)
                moveTo(3.7f, 12.6f); quadTo(12f, 14.4f, 20.3f, 12.6f)
            }
        )
    }

    // ---- AI, Cloud, Lock, System & Controls ----
    val AutoAwesome: ImageVector by lazy {
        duotoneIcon(
            name = "AutoAwesome",
            fillAlpha = 0.20f,
            fillPath = {
                moveTo(10.5f, 3.4f); quadTo(11f, 9.8f, 17.4f, 10.4f); quadTo(11f, 11f, 10.5f, 17.4f)
                quadTo(10f, 11f, 3.6f, 10.4f); quadTo(10f, 9.8f, 10.5f, 3.4f); close()
            },
            strokePath = {
                moveTo(10.5f, 3.4f); quadTo(11f, 9.8f, 17.4f, 10.4f); quadTo(11f, 11f, 10.5f, 17.4f)
                quadTo(10f, 11f, 3.6f, 10.4f); quadTo(10f, 9.8f, 10.5f, 3.4f); close()
                moveTo(18f, 14.4f); quadTo(18.2f, 16.8f, 20.6f, 17f); quadTo(18.2f, 17.2f, 18f, 19.6f)
                quadTo(17.8f, 17.2f, 15.4f, 17f); quadTo(17.8f, 16.8f, 18f, 14.4f); close()
            }
        )
    }
    val Lock: ImageVector by lazy {
        duotoneIcon(
            name = "Lock",
            fillAlpha = 0.18f,
            fillPath = {
                roundRectPath(5f, 10.5f, 19f, 20f, 3f)
            },
            strokePath = {
                roundRectPath(5f, 10.5f, 19f, 20f, 3f)
                moveTo(8.2f, 10.5f); lineTo(8.2f, 7.8f)
                arcTo(3.8f, 3.8f, 0f, false, true, 15.8f, 7.8f)
                lineTo(15.8f, 10.5f)
                circlePath(12f, 14.8f, 1f)
                moveTo(12f, 15.8f); lineTo(12f, 17.2f)
            }
        )
    }
    val LockOpen: ImageVector by lazy {
        duotoneIcon(
            name = "LockOpen",
            fillAlpha = 0.14f,
            fillPath = {
                roundRectPath(5f, 10.5f, 19f, 20f, 3f)
            },
            strokePath = {
                roundRectPath(5f, 10.5f, 19f, 20f, 3f)
                moveTo(8.2f, 10.5f); lineTo(8.2f, 7.6f)
                arcTo(3.8f, 3.8f, 0f, false, true, 15.6f, 6.4f)
                circlePath(12f, 14.8f, 1f)
                moveTo(12f, 15.8f); lineTo(12f, 17.2f)
            }
        )
    }
    val Backspace: ImageVector by lazy {
        duotoneIcon(
            name = "Backspace",
            fillPath = {
                moveTo(8.6f, 6f); lineTo(19.6f, 6f); quadTo(21f, 6f, 21f, 7.4f)
                lineTo(21f, 16.6f); quadTo(21f, 18f, 19.6f, 18f); lineTo(8.6f, 18f)
                lineTo(3.4f, 12f); close()
            },
            strokePath = {
                moveTo(8.6f, 6f); lineTo(19.6f, 6f); quadTo(21f, 6f, 21f, 7.4f)
                lineTo(21f, 16.6f); quadTo(21f, 18f, 19.6f, 18f); lineTo(8.6f, 18f)
                lineTo(3.4f, 12f); close()
                moveTo(11.6f, 9.6f); lineTo(16.4f, 14.4f)
                moveTo(16.4f, 9.6f); lineTo(11.6f, 14.4f)
            }
        )
    }
    val Backup: ImageVector by lazy {
        duotoneIcon(
            name = "Backup",
            fillPath = {
                moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.4f, 6.6f, 10.9f)
                quadTo(7.6f, 6.4f, 12.2f, 6.4f); quadTo(16.6f, 6.4f, 17.6f, 10.4f)
                quadTo(20.5f, 10.9f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f); close()
            },
            strokePath = {
                moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.4f, 6.6f, 10.9f)
                quadTo(7.6f, 6.4f, 12.2f, 6.4f); quadTo(16.6f, 6.4f, 17.6f, 10.4f)
                quadTo(20.5f, 10.9f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f)
                moveTo(12f, 18.6f); lineTo(12f, 11.6f)
                moveTo(9.2f, 14.1f); lineTo(12f, 11.3f); lineTo(14.8f, 14.1f)
            }
        )
    }
    val CheckCircleOutline: ImageVector by lazy {
        duotoneIcon(
            name = "CheckCircleOutline",
            fillPath = { circlePath(12f, 12f, 8.5f) },
            strokePath = {
                circlePath(12f, 12f, 8.5f)
                moveTo(8.5f, 12.2f); lineTo(11f, 14.7f); lineTo(15.8f, 9.6f)
            }
        )
    }
    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft", 2.1f) {
            moveTo(14.5f, 6.4f); lineTo(9f, 12f); lineTo(14.5f, 17.6f)
        }
    }
    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", 2.1f) {
            moveTo(9.5f, 6.4f); lineTo(15f, 12f); lineTo(9.5f, 17.6f)
        }
    }
    val CloudDone: ImageVector by lazy {
        duotoneIcon(
            name = "CloudDone",
            fillPath = {
                moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.4f, 6.6f, 10.9f)
                quadTo(7.6f, 6.4f, 12.2f, 6.4f); quadTo(16.6f, 6.4f, 17.6f, 10.4f)
                quadTo(20.5f, 10.9f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f); close()
            },
            strokePath = {
                moveTo(7f, 18f); quadTo(3.5f, 18f, 3.5f, 14.5f); quadTo(3.5f, 11.4f, 6.6f, 10.9f)
                quadTo(7.6f, 6.4f, 12.2f, 6.4f); quadTo(16.6f, 6.4f, 17.6f, 10.4f)
                quadTo(20.5f, 10.9f, 20.5f, 14.2f); quadTo(20.5f, 18f, 17f, 18f); close()
                moveTo(9.2f, 13.6f); lineTo(11.2f, 15.5f); lineTo(15.2f, 11.4f)
            }
        )
    }
    val CloudDownload: ImageVector by lazy {
        duotoneIcon(
            name = "CloudDownload",
            fillPath = {
                moveTo(7f, 17.5f); quadTo(3.5f, 17.5f, 3.5f, 14f); quadTo(3.5f, 11f, 6.5f, 10.5f)
                quadTo(7.5f, 6f, 12f, 6f); quadTo(16.5f, 6f, 17.5f, 10f)
                quadTo(20.5f, 10.5f, 20.5f, 13.8f); quadTo(20.5f, 17.5f, 17f, 17.5f); close()
            },
            strokePath = {
                moveTo(7f, 17.5f); quadTo(3.5f, 17.5f, 3.5f, 14f); quadTo(3.5f, 11f, 6.5f, 10.5f)
                quadTo(7.5f, 6f, 12f, 6f); quadTo(16.5f, 6f, 17.5f, 10f)
                quadTo(20.5f, 10.5f, 20.5f, 13.8f); quadTo(20.5f, 17.5f, 17f, 17.5f)
                moveTo(12f, 11.5f); lineTo(12f, 18.6f)
                moveTo(9.2f, 16f); lineTo(12f, 18.8f); lineTo(14.8f, 16f)
            }
        )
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
        duotoneIcon(
            name = "DarkMode",
            fillPath = {
                moveTo(19.4f, 14.6f)
                arcTo(7.5f, 7.5f, 0f, true, true, 10.4f, 4.6f)
                arcTo(6f, 6f, 0f, false, false, 19.4f, 14.6f); close()
            },
            strokePath = {
                moveTo(19.4f, 14.6f)
                arcTo(7.5f, 7.5f, 0f, true, true, 10.4f, 4.6f)
                arcTo(6f, 6f, 0f, false, false, 19.4f, 14.6f); close()
            }
        )
    }
    val DeleteOutline: ImageVector by lazy {
        duotoneIcon(
            name = "DeleteOutline",
            fillPath = {
                moveTo(7f, 7.2f); lineTo(7.8f, 18.8f); quadTo(8f, 20f, 9.2f, 20f)
                lineTo(14.8f, 20f); quadTo(16f, 20f, 16.2f, 18.8f); lineTo(17f, 7.2f); close()
            },
            strokePath = {
                moveTo(5f, 7.2f); lineTo(19f, 7.2f)
                moveTo(9.5f, 7.2f); lineTo(10f, 4.6f); lineTo(14f, 4.6f); lineTo(14.5f, 7.2f)
                moveTo(7f, 7.2f); lineTo(7.8f, 18.8f); quadTo(8f, 20f, 9.2f, 20f)
                lineTo(14.8f, 20f); quadTo(16f, 20f, 16.2f, 18.8f); lineTo(17f, 7.2f)
                moveTo(10.5f, 11f); lineTo(10.5f, 16.4f)
                moveTo(13.5f, 11f); lineTo(13.5f, 16.4f)
            }
        )
    }
    val DeleteSweep: ImageVector by lazy {
        duotoneIcon(
            name = "DeleteSweep",
            fillPath = {
                moveTo(5f, 7.6f); lineTo(5.8f, 18.4f); lineTo(11.2f, 18.4f); lineTo(12f, 7.6f); close()
            },
            strokePath = {
                moveTo(3.6f, 7.6f); lineTo(13.4f, 7.6f)
                moveTo(5f, 7.6f); lineTo(5.8f, 18.4f); quadTo(6f, 19.2f, 6.8f, 19.2f)
                lineTo(10.2f, 19.2f); quadTo(11f, 19.2f, 11.2f, 18.4f); lineTo(12f, 7.6f)
                moveTo(7f, 5f); lineTo(10f, 5f)
                moveTo(15f, 9.2f); lineTo(20.4f, 9.2f)
                moveTo(15f, 13f); lineTo(19.2f, 13f)
                moveTo(15f, 16.8f); lineTo(17.8f, 16.8f)
            }
        )
    }
    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            moveTo(12f, 4.4f); lineTo(12f, 15.2f)
            moveTo(8.2f, 11.6f); lineTo(12f, 15.4f); lineTo(15.8f, 11.6f)
            moveTo(5f, 19.5f); lineTo(19f, 19.5f)
        }
    }
    val Draw: ImageVector by lazy {
        duotoneIcon(
            name = "Draw",
            fillPath = {
                moveTo(4.4f, 19.6f); lineTo(8.6f, 18.6f); lineTo(18.6f, 8.6f)
                lineTo(15.4f, 5.4f); lineTo(5.4f, 15.4f); close()
            },
            strokePath = {
                moveTo(4.4f, 19.6f); lineTo(8.6f, 18.6f); lineTo(18.6f, 8.6f)
                lineTo(15.4f, 5.4f); lineTo(5.4f, 15.4f); close()
                moveTo(13.4f, 7.4f); lineTo(16.6f, 10.6f)
            }
        )
    }
    val ErrorOutline: ImageVector by lazy {
        duotoneIcon(
            name = "ErrorOutline",
            fillPath = { circlePath(12f, 12f, 8.5f) },
            strokePath = {
                circlePath(12f, 12f, 8.5f)
                moveTo(12f, 8f); lineTo(12f, 12.8f)
                circlePath(12f, 16f, 0.55f)
            }
        )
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
        duotoneIcon(
            name = "FolderOpen",
            fillPath = {
                moveTo(3.6f, 7.6f); quadTo(3.6f, 6.2f, 5f, 6.2f); lineTo(9.4f, 6.2f)
                lineTo(11.4f, 8.6f); lineTo(19f, 8.6f); quadTo(20.4f, 8.6f, 20.4f, 10f)
                lineTo(20.4f, 17.4f); quadTo(20.4f, 18.8f, 19f, 18.8f); lineTo(5f, 18.8f)
                quadTo(3.6f, 18.8f, 3.6f, 17.4f); close()
            },
            strokePath = {
                moveTo(3.6f, 7.6f); quadTo(3.6f, 6.2f, 5f, 6.2f); lineTo(9.4f, 6.2f)
                lineTo(11.4f, 8.6f); lineTo(19f, 8.6f); quadTo(20.4f, 8.6f, 20.4f, 10f)
                lineTo(20.4f, 17.4f); quadTo(20.4f, 18.8f, 19f, 18.8f); lineTo(5f, 18.8f)
                quadTo(3.6f, 18.8f, 3.6f, 17.4f); close()
                moveTo(3.8f, 11.6f); lineTo(20.2f, 11.6f)
            }
        )
    }
    val FormatListBulleted: ImageVector by lazy {
        strokeIcon("FormatListBulleted", 1.95f) {
            circlePath(5.4f, 7.2f, 0.8f); moveTo(9.4f, 7.2f); lineTo(19.2f, 7.2f)
            circlePath(5.4f, 12f, 0.8f); moveTo(9.4f, 12f); lineTo(19.2f, 12f)
            circlePath(5.4f, 16.8f, 0.8f); moveTo(9.4f, 16.8f); lineTo(16.8f, 16.8f)
        }
    }
    val Gesture: ImageVector by lazy {
        strokeIcon("Gesture") {
            moveTo(4f, 7.6f); quadTo(7.5f, 4f, 10f, 8f); quadTo(12.5f, 12f, 7.5f, 16f)
            quadTo(12f, 13f, 15.5f, 15.5f); quadTo(18f, 17.5f, 20f, 15.5f)
        }
    }
    val HistoryEdu: ImageVector by lazy {
        duotoneIcon(
            name = "HistoryEdu",
            fillPath = { roundRectPath(5f, 4f, 19f, 20f, 3f) },
            strokePath = {
                roundRectPath(5f, 4f, 19f, 20f, 3f)
                moveTo(8.5f, 8.5f); lineTo(15.5f, 8.5f)
                moveTo(8.5f, 12f); lineTo(15.5f, 12f)
                moveTo(8.5f, 15.5f); lineTo(13f, 15.5f)
            }
        )
    }
    val LocalFireDepartment: ImageVector by lazy {
        duotoneIcon(
            name = "LocalFireDepartment",
            fillAlpha = 0.18f,
            fillPath = {
                moveTo(12f, 3.6f); quadTo(17.6f, 8.6f, 17.6f, 14f)
                arcTo(5.6f, 5.6f, 0f, true, true, 6.4f, 14f)
                quadTo(6.4f, 10.4f, 9.5f, 8.4f); quadTo(9.2f, 11f, 11f, 11.5f)
                quadTo(10.5f, 7.5f, 12f, 3.6f); close()
            },
            strokePath = {
                moveTo(12f, 3.6f); quadTo(17.6f, 8.6f, 17.6f, 14f)
                arcTo(5.6f, 5.6f, 0f, true, true, 6.4f, 14f)
                quadTo(6.4f, 10.4f, 9.5f, 8.4f); quadTo(9.2f, 11f, 11f, 11.5f)
                quadTo(10.5f, 7.5f, 12f, 3.6f); close()
            }
        )
    }
    val Memory: ImageVector by lazy {
        duotoneIcon(
            name = "Memory",
            fillPath = { roundRectPath(6.5f, 6.5f, 17.5f, 17.5f, 2.5f) },
            strokePath = {
                roundRectPath(6.5f, 6.5f, 17.5f, 17.5f, 2.5f)
                roundRectPath(9.8f, 9.8f, 14.2f, 14.2f, 1f)
                moveTo(9.5f, 4f); lineTo(9.5f, 6.5f); moveTo(14.5f, 4f); lineTo(14.5f, 6.5f)
                moveTo(9.5f, 17.5f); lineTo(9.5f, 20f); moveTo(14.5f, 17.5f); lineTo(14.5f, 20f)
                moveTo(4f, 9.5f); lineTo(6.5f, 9.5f); moveTo(4f, 14.5f); lineTo(6.5f, 14.5f)
                moveTo(17.5f, 9.5f); lineTo(20f, 9.5f); moveTo(17.5f, 14.5f); lineTo(20f, 14.5f)
            }
        )
    }
    val NewReleases: ImageVector by lazy {
        duotoneIcon(
            name = "NewReleases",
            fillPath = { circlePath(12f, 12f, 8.5f) },
            strokePath = {
                circlePath(12f, 12f, 8.5f)
                moveTo(12f, 8f); lineTo(12f, 12.8f)
                circlePath(12f, 16f, 0.55f)
            }
        )
    }
    val NotificationsActive: ImageVector by lazy {
        duotoneIcon(
            name = "NotificationsActive",
            fillPath = {
                moveTo(7.4f, 16.5f); lineTo(7.4f, 11.2f); quadTo(7.4f, 6.6f, 12f, 6.6f)
                quadTo(16.6f, 6.6f, 16.6f, 11.2f); lineTo(16.6f, 16.5f); close()
            },
            strokePath = {
                moveTo(6.2f, 16.5f); lineTo(17.8f, 16.5f)
                moveTo(7.4f, 16.5f); lineTo(7.4f, 11.2f); quadTo(7.4f, 6.6f, 12f, 6.6f)
                quadTo(16.6f, 6.6f, 16.6f, 11.2f); lineTo(16.6f, 16.5f)
                moveTo(10f, 19.5f); quadTo(12f, 21f, 14f, 19.5f)
                moveTo(4.2f, 9.6f); quadTo(4.8f, 6.5f, 7f, 5f)
                moveTo(19.8f, 9.6f); quadTo(19.2f, 6.5f, 17f, 5f)
            }
        )
    }
    val PhotoLibrary: ImageVector by lazy {
        duotoneIcon(
            name = "PhotoLibrary",
            fillPath = { roundRectPath(4f, 4.5f, 20f, 19.5f, 3f) },
            strokePath = {
                roundRectPath(4f, 4.5f, 20f, 19.5f, 3f)
                circlePath(9f, 9.4f, 1.4f)
                moveTo(5.5f, 17.5f); lineTo(10.4f, 12.6f); lineTo(13.8f, 15.8f)
                lineTo(16.2f, 13.4f); lineTo(19f, 17.5f)
            }
        )
    }
    val Repeat: ImageVector by lazy {
        strokeIcon("Repeat") {
            moveTo(5f, 10f); lineTo(5f, 8.2f); quadTo(5f, 6.5f, 6.8f, 6.5f); lineTo(18.5f, 6.5f)
            moveTo(16f, 4f); lineTo(18.8f, 6.5f); lineTo(16f, 9f)
            moveTo(19f, 14f); lineTo(19f, 15.8f); quadTo(19f, 17.5f, 17.2f, 17.5f); lineTo(5.5f, 17.5f)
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
        duotoneIcon(
            name = "Speed",
            fillPath = {
                moveTo(4.6f, 16.8f)
                arcTo(8.2f, 8.2f, 0f, true, true, 19.4f, 16.8f)
                close()
            },
            strokePath = {
                moveTo(4.6f, 16.8f)
                arcTo(8.2f, 8.2f, 0f, true, true, 19.4f, 16.8f)
                moveTo(12.8f, 14.3f); lineTo(16.4f, 10.6f)
                circlePath(12f, 15.2f, 1.3f)
            }
        )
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
        duotoneIcon(
            name = "SystemUpdate",
            fillPath = { roundRectPath(6f, 3.6f, 18f, 20.4f, 3f) },
            strokePath = {
                roundRectPath(6f, 3.6f, 18f, 20.4f, 3f)
                moveTo(12f, 8.5f); lineTo(12f, 15.4f)
                moveTo(9.2f, 12.8f); lineTo(12f, 15.6f); lineTo(14.8f, 12.8f)
            }
        )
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
        duotoneIcon(
            name = "Visibility",
            fillPath = { circlePath(12f, 12f, 2.7f) },
            strokePath = {
                moveTo(3f, 12f); quadTo(12f, 4.6f, 21f, 12f); quadTo(12f, 19.4f, 3f, 12f); close()
                circlePath(12f, 12f, 2.7f)
            }
        )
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
        duotoneIcon(
            name = "WarningAmber",
            fillPath = {
                moveTo(12f, 4.2f); lineTo(20.4f, 19f); lineTo(3.6f, 19f); close()
            },
            strokePath = {
                moveTo(10.8f, 5.2f); quadTo(12f, 3.2f, 13.2f, 5.2f)
                lineTo(20f, 17.4f); quadTo(21f, 19.2f, 18.8f, 19.2f)
                lineTo(5.2f, 19.2f); quadTo(3f, 19.2f, 4f, 17.4f); close()
                moveTo(12f, 9.6f); lineTo(12f, 13.5f)
                circlePath(12f, 16.3f, 0.55f)
            }
        )
    }

    // ---- Heavy-User Workflow Icons ----
    val Label: ImageVector by lazy {
        duotoneIcon(
            name = "Label",
            fillPath = {
                moveTo(5.5f, 6.5f); lineTo(14.5f, 6.5f); lineTo(20.4f, 12f)
                lineTo(14.5f, 17.5f); lineTo(5.5f, 17.5f); quadTo(4f, 17.5f, 4f, 16f)
                lineTo(4f, 8f); quadTo(4f, 6.5f, 5.5f, 6.5f); close()
            },
            strokePath = {
                moveTo(5.5f, 6.5f); lineTo(14.5f, 6.5f); lineTo(20.4f, 12f)
                lineTo(14.5f, 17.5f); lineTo(5.5f, 17.5f); quadTo(4f, 17.5f, 4f, 16f)
                lineTo(4f, 8f); quadTo(4f, 6.5f, 5.5f, 6.5f); close()
                circlePath(8.2f, 12f, 1.15f)
            }
        )
    }
    val FilterList: ImageVector by lazy {
        strokeIcon("FilterList") {
            moveTo(4f, 6.8f); lineTo(20f, 6.8f)
            moveTo(7f, 12f); lineTo(17f, 12f)
            moveTo(10f, 17.2f); lineTo(14f, 17.2f)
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
        duotoneIcon(
            name = "DriveFileMove",
            fillPath = {
                moveTo(3.6f, 7.6f); quadTo(3.6f, 6.2f, 5f, 6.2f); lineTo(9.4f, 6.2f)
                lineTo(11.4f, 8.6f); lineTo(19f, 8.6f); quadTo(20.4f, 8.6f, 20.4f, 10f)
                lineTo(20.4f, 17.4f); quadTo(20.4f, 18.8f, 19f, 18.8f); lineTo(5f, 18.8f)
                quadTo(3.6f, 18.8f, 3.6f, 17.4f); close()
            },
            strokePath = {
                moveTo(3.6f, 7.6f); quadTo(3.6f, 6.2f, 5f, 6.2f); lineTo(9.4f, 6.2f)
                lineTo(11.4f, 8.6f); lineTo(19f, 8.6f); quadTo(20.4f, 8.6f, 20.4f, 10f)
                lineTo(20.4f, 17.4f); quadTo(20.4f, 18.8f, 19f, 18.8f); lineTo(5f, 18.8f)
                quadTo(3.6f, 18.8f, 3.6f, 17.4f); close()
                moveTo(9f, 13.6f); lineTo(15f, 13.6f)
                moveTo(12.6f, 11.4f); lineTo(15.2f, 13.6f); lineTo(12.6f, 15.8f)
            }
        )
    }
    val CalendarMonth: ImageVector by lazy {
        duotoneIcon(
            name = "CalendarMonth",
            fillPath = { roundRectPath(4f, 5.6f, 20f, 10f, 2.2f) },
            strokePath = {
                roundRectPath(4f, 5.6f, 20f, 20f, 3f)
                moveTo(8.2f, 3.6f); lineTo(8.2f, 7f)
                moveTo(15.8f, 3.6f); lineTo(15.8f, 7f)
                moveTo(4.2f, 10.2f); lineTo(19.8f, 10.2f)
                circlePath(8.5f, 13.6f, 0.75f); circlePath(12f, 13.6f, 0.75f); circlePath(15.5f, 13.6f, 0.75f)
                circlePath(8.5f, 16.8f, 0.75f); circlePath(12f, 16.8f, 0.75f)
            }
        )
    }
    val BookmarkAdd: ImageVector by lazy {
        duotoneIcon(
            name = "BookmarkAdd",
            fillPath = {
                moveTo(8f, 4.5f); lineTo(16f, 4.5f); quadTo(17.5f, 4.5f, 17.5f, 6f)
                lineTo(17.5f, 19.8f); lineTo(12f, 16.2f); lineTo(6.5f, 19.8f)
                lineTo(6.5f, 6f); quadTo(6.5f, 4.5f, 8f, 4.5f); close()
            },
            strokePath = {
                moveTo(8f, 4.5f); lineTo(16f, 4.5f); quadTo(17.5f, 4.5f, 17.5f, 6f)
                lineTo(17.5f, 19.8f); lineTo(12f, 16.2f); lineTo(6.5f, 19.8f)
                lineTo(6.5f, 6f); quadTo(6.5f, 4.5f, 8f, 4.5f); close()
                moveTo(12f, 8.2f); lineTo(12f, 12.6f)
                moveTo(9.8f, 10.4f); lineTo(14.2f, 10.4f)
            }
        )
    }
    val Close: ImageVector by lazy {
        strokeIcon("Close", 2.0f) {
            moveTo(6.6f, 6.6f); lineTo(17.4f, 17.4f)
            moveTo(17.4f, 6.6f); lineTo(6.6f, 17.4f)
        }
    }
    val Edit: ImageVector by lazy {
        duotoneIcon(
            name = "Edit",
            fillPath = {
                moveTo(4.5f, 19.5f); lineTo(8.8f, 18.6f); lineTo(19f, 8.4f)
                lineTo(15.6f, 5f); lineTo(5.4f, 15.2f); close()
            },
            strokePath = {
                moveTo(4.5f, 19.5f); lineTo(8.8f, 18.6f); lineTo(19f, 8.4f)
                lineTo(15.6f, 5f); lineTo(5.4f, 15.2f); close()
                moveTo(13.5f, 7.1f); lineTo(16.9f, 10.5f)
            }
        )
    }
    val Search: ImageVector by lazy {
        duotoneIcon(
            name = "Search",
            fillPath = { circlePath(10.8f, 10.8f, 6.1f) },
            strokePath = {
                circlePath(10.8f, 10.8f, 6.1f)
                moveTo(15.4f, 15.4f); lineTo(19.8f, 19.8f)
            }
        )
    }

    // ---- Expanded Lifestyle & Category Icons (Duotone-Glass Precision) ----
    val MilkTea: ImageVector by lazy {
        duotoneIcon(
            name = "MilkTea",
            fillPath = {
                moveTo(7.4f, 9f); lineTo(16.6f, 9f); lineTo(15.2f, 20f); lineTo(8.8f, 20f); close()
            },
            strokePath = {
                moveTo(7.4f, 9f); lineTo(16.6f, 9f); lineTo(15.2f, 20f); lineTo(8.8f, 20f); close()
                moveTo(6.4f, 9f); lineTo(17.6f, 9f)
                moveTo(8f, 9f); quadTo(12f, 5.2f, 16f, 9f)
                moveTo(12f, 7.2f); lineTo(13.8f, 3.6f)
                circlePath(10.5f, 17f, 0.75f); circlePath(13.5f, 17f, 0.75f); circlePath(12f, 14.8f, 0.75f)
            }
        )
    }
    val Cookie: ImageVector by lazy {
        duotoneIcon(
            name = "Cookie",
            fillPath = { circlePath(12f, 12f, 8f) },
            strokePath = {
                circlePath(12f, 12f, 8f)
                circlePath(9.2f, 9.5f, 0.85f); circlePath(14.5f, 10f, 0.85f)
                circlePath(10.5f, 14.8f, 0.85f); circlePath(14.5f, 14.5f, 0.85f)
            }
        )
    }
    val AppleFruit: ImageVector by lazy {
        duotoneIcon(
            name = "AppleFruit",
            fillPath = {
                moveTo(12f, 7.5f)
                quadTo(16.8f, 6.5f, 18f, 11.2f)
                quadTo(19f, 16.5f, 15f, 19.5f)
                quadTo(13.2f, 20.4f, 12f, 19.2f)
                quadTo(10.8f, 20.4f, 9f, 19.5f)
                quadTo(5f, 16.5f, 6f, 11.2f)
                quadTo(7.2f, 6.5f, 12f, 7.5f); close()
            },
            strokePath = {
                moveTo(12f, 7.5f)
                quadTo(16.8f, 6.5f, 18f, 11.2f)
                quadTo(19f, 16.5f, 15f, 19.5f)
                quadTo(13.2f, 20.4f, 12f, 19.2f)
                quadTo(10.8f, 20.4f, 9f, 19.5f)
                quadTo(5f, 16.5f, 6f, 11.2f)
                quadTo(7.2f, 6.5f, 12f, 7.5f); close()
                moveTo(12f, 7.5f); quadTo(12.2f, 4.5f, 14.8f, 3.8f)
            }
        )
    }
    val ShoppingCart: ImageVector by lazy {
        duotoneIcon(
            name = "ShoppingCart",
            fillPath = {
                moveTo(7f, 8.2f); lineTo(20.2f, 8.2f); lineTo(18.4f, 15f); lineTo(8.6f, 15f); close()
            },
            strokePath = {
                moveTo(3.5f, 5f); lineTo(6.2f, 5f); lineTo(8.6f, 15f); lineTo(18.4f, 15f); lineTo(20.2f, 8.2f); lineTo(7f, 8.2f)
                circlePath(9.8f, 18.8f, 1.25f); circlePath(17.2f, 18.8f, 1.25f)
            }
        )
    }
    val Checkroom: ImageVector by lazy {
        duotoneIcon(
            name = "Checkroom",
            fillPath = {
                moveTo(12f, 8.4f); lineTo(3.8f, 15.2f); quadTo(3f, 16.2f, 4.2f, 17.2f)
                lineTo(19.8f, 17.2f); quadTo(21f, 16.2f, 20.2f, 15.2f); close()
            },
            strokePath = {
                moveTo(12f, 5.6f); quadTo(12f, 4f, 13.5f, 4f); quadTo(15f, 4f, 15f, 5.5f); quadTo(15f, 7f, 12f, 8.4f)
                moveTo(12f, 8.4f); lineTo(3.8f, 15.2f); quadTo(3f, 16.2f, 4.2f, 17.2f)
                lineTo(19.8f, 17.2f); quadTo(21f, 16.2f, 20.2f, 15.2f); close()
            }
        )
    }
    val SparkleFace: ImageVector by lazy {
        duotoneIcon(
            name = "SparkleFace",
            fillPath = { circlePath(12f, 12f, 8.2f) },
            strokePath = {
                circlePath(12f, 12f, 8.2f)
                circlePath(9.3f, 10.5f, 0.75f); circlePath(14.7f, 10.5f, 0.75f)
                moveTo(9f, 14.6f); quadTo(12f, 17.2f, 15f, 14.6f)
            }
        )
    }
    val Pets: ImageVector by lazy {
        duotoneIcon(
            name = "Pets",
            fillPath = {
                moveTo(8f, 15.8f); quadTo(12f, 10.5f, 16f, 15.8f)
                quadTo(17.2f, 18.6f, 14.2f, 18.8f); lineTo(9.8f, 18.8f); quadTo(6.8f, 18.6f, 8f, 15.8f); close()
            },
            strokePath = {
                circlePath(7f, 9f, 1.4f); circlePath(10.5f, 6.8f, 1.4f)
                circlePath(14.5f, 6.8f, 1.4f); circlePath(17.5f, 9.2f, 1.4f)
                moveTo(8f, 15.8f); quadTo(12f, 10.5f, 16f, 15.8f)
                quadTo(17.2f, 18.6f, 14.2f, 18.8f); lineTo(9.8f, 18.8f); quadTo(6.8f, 18.6f, 8f, 15.8f); close()
            }
        )
    }
    val FitnessCenter: ImageVector by lazy {
        duotoneIcon(
            name = "FitnessCenter",
            fillPath = {
                roundRectPath(4.6f, 8f, 7.2f, 16f, 1.2f)
                roundRectPath(16.8f, 8f, 19.4f, 16f, 1.2f)
            },
            strokePath = {
                moveTo(7.2f, 12f); lineTo(16.8f, 12f)
                roundRectPath(4.6f, 8f, 7.2f, 16f, 1.2f)
                roundRectPath(16.8f, 8f, 19.4f, 16f, 1.2f)
                moveTo(3f, 10f); lineTo(3f, 14f)
                moveTo(21f, 10f); lineTo(21f, 14f)
            }
        )
    }
    val Smartphone: ImageVector by lazy {
        duotoneIcon(
            name = "Smartphone",
            fillPath = { roundRectPath(6.5f, 3.5f, 17.5f, 20.5f, 2.8f) },
            strokePath = {
                roundRectPath(6.5f, 3.5f, 17.5f, 20.5f, 2.8f)
                moveTo(10.5f, 6.4f); lineTo(13.5f, 6.4f)
                moveTo(10.5f, 17.6f); lineTo(13.5f, 17.6f)
            }
        )
    }
    val MusicNote: ImageVector by lazy {
        duotoneIcon(
            name = "MusicNote",
            fillPath = {
                circlePath(7.8f, 17.2f, 2.2f)
                circlePath(16.3f, 15.4f, 2.2f)
            },
            strokePath = {
                moveTo(10f, 17f); lineTo(10f, 6.5f); lineTo(18.5f, 4.8f); lineTo(18.5f, 15.2f)
                circlePath(7.8f, 17.2f, 2.2f); circlePath(16.3f, 15.4f, 2.2f)
            }
        )
    }
    val Movie: ImageVector by lazy {
        duotoneIcon(
            name = "Movie",
            fillPath = { roundRectPath(3.6f, 5.6f, 20.4f, 18.4f, 2.6f) },
            strokePath = {
                roundRectPath(3.6f, 5.6f, 20.4f, 18.4f, 2.6f)
                moveTo(3.8f, 9.6f); lineTo(20.2f, 9.6f)
                moveTo(8f, 5.6f); lineTo(6.5f, 9.6f)
                moveTo(13f, 5.6f); lineTo(11.5f, 9.6f)
                moveTo(18f, 5.6f); lineTo(16.5f, 9.6f)
            }
        )
    }
    val DirectionsCar: ImageVector by lazy {
        duotoneIcon(
            name = "DirectionsCar",
            fillPath = { roundRectPath(3.6f, 11.8f, 20.4f, 17.4f, 2.4f) },
            strokePath = {
                moveTo(5.2f, 11.8f); lineTo(7.2f, 7f); lineTo(16.8f, 7f); lineTo(18.8f, 11.8f)
                roundRectPath(3.6f, 11.8f, 20.4f, 17.4f, 2.4f)
                circlePath(7.6f, 14.6f, 0.85f); circlePath(16.4f, 14.6f, 0.85f)
                moveTo(6.2f, 17.4f); lineTo(6.2f, 19.6f); moveTo(17.8f, 17.4f); lineTo(17.8f, 19.6f)
            }
        )
    }
    val MenuBook: ImageVector by lazy {
        duotoneIcon(
            name = "MenuBook",
            fillPath = {
                moveTo(12f, 6.5f); quadTo(8.5f, 5f, 4f, 6.2f); lineTo(4f, 18.2f); quadTo(8.5f, 17f, 12f, 18.8f)
                quadTo(15.5f, 17f, 20f, 18.2f); lineTo(20f, 6.2f); quadTo(15.5f, 5f, 12f, 6.5f); close()
            },
            strokePath = {
                moveTo(12f, 6.5f); quadTo(8.5f, 5f, 4f, 6.2f); lineTo(4f, 18.2f); quadTo(8.5f, 17f, 12f, 18.8f)
                moveTo(12f, 6.5f); quadTo(15.5f, 5f, 20f, 6.2f); lineTo(20f, 18.2f); quadTo(15.5f, 17f, 12f, 18.8f)
                moveTo(12f, 6.5f); lineTo(12f, 18.8f)
            }
        )
    }
    val ChildCare: ImageVector by lazy {
        duotoneIcon(
            name = "ChildCare",
            fillPath = { circlePath(12f, 12.6f, 6.8f) },
            strokePath = {
                circlePath(12f, 12.6f, 6.8f)
                moveTo(12f, 5.8f); quadTo(13.5f, 3.6f, 15.2f, 4.8f)
                circlePath(9.6f, 11.8f, 0.75f); circlePath(14.4f, 11.8f, 0.75f)
                moveTo(10f, 15.2f); quadTo(12f, 16.8f, 14f, 15.2f)
            }
        )
    }
    val PhotoCamera: ImageVector by lazy {
        duotoneIcon(
            name = "PhotoCamera",
            fillPath = { roundRectPath(3.5f, 7.2f, 20.5f, 19f, 3f) },
            strokePath = {
                roundRectPath(3.5f, 7.2f, 20.5f, 19f, 3f)
                moveTo(8.6f, 7.2f); lineTo(10f, 4.8f); lineTo(14f, 4.8f); lineTo(15.4f, 7.2f)
                circlePath(12f, 13.1f, 3.2f)
            }
        )
    }
    val Favorite: ImageVector by lazy {
        duotoneIcon(
            name = "Favorite",
            fillAlpha = 0.18f,
            fillPath = {
                moveTo(12f, 19.6f)
                quadTo(4.2f, 14.2f, 4.2f, 9.2f)
                quadTo(4.2f, 5.2f, 7.7f, 5.2f)
                quadTo(10.3f, 5.2f, 12f, 7.8f)
                quadTo(13.7f, 5.2f, 16.3f, 5.2f)
                quadTo(19.8f, 5.2f, 19.8f, 9.2f)
                quadTo(19.8f, 14.2f, 12f, 19.6f); close()
            },
            strokePath = {
                moveTo(12f, 19.6f)
                quadTo(4.2f, 14.2f, 4.2f, 9.2f)
                quadTo(4.2f, 5.2f, 7.7f, 5.2f)
                quadTo(10.3f, 5.2f, 12f, 7.8f)
                quadTo(13.7f, 5.2f, 16.3f, 5.2f)
                quadTo(19.8f, 5.2f, 19.8f, 9.2f)
                quadTo(19.8f, 14.2f, 12f, 19.6f); close()
            }
        )
    }
    val Star: ImageVector by lazy {
        duotoneIcon(
            name = "Star",
            fillAlpha = 0.20f,
            fillPath = {
                moveTo(12f, 4.2f); lineTo(14.4f, 9.1f); lineTo(19.8f, 9.8f)
                lineTo(15.8f, 13.7f); lineTo(16.8f, 19.2f); lineTo(12f, 16.5f)
                lineTo(7.2f, 19.2f); lineTo(8.2f, 13.7f); lineTo(4.2f, 9.8f)
                lineTo(9.6f, 9.1f); close()
            },
            strokePath = {
                moveTo(12f, 4.2f); lineTo(14.4f, 9.1f); lineTo(19.8f, 9.8f)
                lineTo(15.8f, 13.7f); lineTo(16.8f, 19.2f); lineTo(12f, 16.5f)
                lineTo(7.2f, 19.2f); lineTo(8.2f, 13.7f); lineTo(4.2f, 9.8f)
                lineTo(9.6f, 9.1f); close()
            }
        )
    }
    val WaterDrop: ImageVector by lazy {
        duotoneIcon(
            name = "WaterDrop",
            fillAlpha = 0.18f,
            fillPath = {
                moveTo(12f, 3.8f)
                quadTo(18f, 11f, 18f, 14.6f)
                arcTo(6f, 6f, 0f, true, true, 6f, 14.6f)
                quadTo(6f, 11f, 12f, 3.8f); close()
            },
            strokePath = {
                moveTo(12f, 3.8f)
                quadTo(18f, 11f, 18f, 14.6f)
                arcTo(6f, 6f, 0f, true, true, 6f, 14.6f)
                quadTo(6f, 11f, 12f, 3.8f); close()
            }
        )
    }
    val Bolt: ImageVector by lazy {
        duotoneIcon(
            name = "Bolt",
            fillAlpha = 0.22f,
            fillPath = {
                moveTo(13.2f, 3.6f); lineTo(5.8f, 13.2f); lineTo(11.6f, 13.2f)
                lineTo(10.8f, 20.4f); lineTo(18.2f, 10.8f); lineTo(12.4f, 10.8f); close()
            },
            strokePath = {
                moveTo(13.2f, 3.6f); lineTo(5.8f, 13.2f); lineTo(11.6f, 13.2f)
                lineTo(10.8f, 20.4f); lineTo(18.2f, 10.8f); lineTo(12.4f, 10.8f); close()
            }
        )
    }
    val Palette: ImageVector by lazy {
        duotoneIcon(
            name = "Palette",
            fillPath = { circlePath(12f, 12f, 8.2f) },
            strokePath = {
                circlePath(12f, 12f, 8.2f)
                circlePath(8.5f, 10.5f, 0.9f); circlePath(11.5f, 7.8f, 0.9f)
                circlePath(15.2f, 9.5f, 0.9f); circlePath(15.5f, 14f, 1.3f)
            }
        )
    }
    val LocalShipping: ImageVector by lazy {
        duotoneIcon(
            name = "LocalShipping",
            fillPath = { roundRectPath(3.2f, 6.5f, 14.5f, 16f, 2f) },
            strokePath = {
                roundRectPath(3.2f, 6.5f, 14.5f, 16f, 2f)
                moveTo(14.5f, 9.5f); lineTo(18.4f, 9.5f); lineTo(20.8f, 12.5f); lineTo(20.8f, 16f); lineTo(14.5f, 16f)
                circlePath(7.5f, 17.5f, 1.8f); circlePath(17.5f, 17.5f, 1.8f)
            }
        )
    }
    val Storefront: ImageVector by lazy {
        duotoneIcon(
            name = "Storefront",
            fillPath = {
                moveTo(4f, 9.5f); lineTo(5.8f, 4.8f); lineTo(18.2f, 4.8f); lineTo(20f, 9.5f); close()
            },
            strokePath = {
                moveTo(4f, 9.5f); lineTo(5.8f, 4.8f); lineTo(18.2f, 4.8f); lineTo(20f, 9.5f); close()
                moveTo(5.5f, 9.5f); lineTo(5.5f, 19.5f); lineTo(18.5f, 19.5f); lineTo(18.5f, 9.5f)
                moveTo(10f, 19.5f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 19.5f)
            }
        )
    }

    // ---- Dual-Phone Near-Field Sync Icons ----
    val Wifi: ImageVector by lazy {
        strokeIcon("Wifi") {
            moveTo(3.5f, 9.8f); quadTo(12f, 3.2f, 20.5f, 9.8f)
            moveTo(6.5f, 13f); quadTo(12f, 8.2f, 17.5f, 13f)
            moveTo(9.5f, 16f); quadTo(12f, 13.6f, 14.5f, 16f)
            circlePath(12f, 19f, 0.95f)
        }
    }
    val Bluetooth: ImageVector by lazy {
        strokeIcon("Bluetooth") {
            moveTo(7f, 7.5f); lineTo(17f, 16.5f); lineTo(12f, 20.5f)
            lineTo(12f, 3.5f); lineTo(17f, 7.5f); lineTo(7f, 16.5f)
        }
    }
    val Nfc: ImageVector by lazy {
        duotoneIcon(
            name = "Nfc",
            fillPath = { roundRectPath(4f, 4f, 20f, 20f, 4f) },
            strokePath = {
                roundRectPath(4f, 4f, 20f, 20f, 4f)
                moveTo(9.4f, 16f); lineTo(9.4f, 8f); lineTo(14.6f, 16f); lineTo(14.6f, 8f)
            }
        )
    }
    val QrCode: ImageVector by lazy {
        duotoneIcon(
            name = "QrCode",
            fillPath = {
                roundRectPath(4f, 4f, 10f, 10f, 1.5f)
                roundRectPath(14f, 4f, 20f, 10f, 1.5f)
                roundRectPath(4f, 14f, 10f, 20f, 1.5f)
            },
            strokePath = {
                roundRectPath(4f, 4f, 10f, 10f, 1.5f)
                roundRectPath(14f, 4f, 20f, 10f, 1.5f)
                roundRectPath(4f, 14f, 10f, 20f, 1.5f)
                moveTo(14f, 14f); lineTo(16.6f, 14f); lineTo(16.6f, 16.6f)
                moveTo(19.6f, 14f); lineTo(19.6f, 19.6f); lineTo(14f, 19.6f)
            }
        )
    }
    val QrCodeScanner: ImageVector by lazy {
        strokeIcon("QrCodeScanner") {
            moveTo(4f, 8f); lineTo(4f, 5.6f); quadTo(4f, 4f, 5.6f, 4f); lineTo(8f, 4f)
            moveTo(16f, 4f); lineTo(18.4f, 4f); quadTo(20f, 4f, 20f, 5.6f); lineTo(20f, 8f)
            moveTo(20f, 16f); lineTo(20f, 18.4f); quadTo(20f, 20f, 18.4f, 20f); lineTo(16f, 20f)
            moveTo(8f, 20f); lineTo(5.6f, 20f); quadTo(4f, 20f, 4f, 18.4f); lineTo(4f, 16f)
            moveTo(6.5f, 12f); lineTo(17.5f, 12f)
        }
    }
    val ContentCopy: ImageVector by lazy {
        duotoneIcon(
            name = "ContentCopy",
            fillPath = { roundRectPath(8.5f, 7.6f, 19.5f, 20.4f, 2.4f) },
            strokePath = {
                roundRectPath(8.5f, 7.6f, 19.5f, 20.4f, 2.4f)
                moveTo(15.5f, 7.6f); lineTo(15.5f, 5.6f); quadTo(15.5f, 4f, 13.9f, 4f)
                lineTo(6.1f, 4f); quadTo(4.5f, 4f, 4.5f, 5.6f); lineTo(4.5f, 15.4f)
                quadTo(4.5f, 17f, 6.1f, 17f); lineTo(8.5f, 17f)
            }
        )
    }
    val Sync: ImageVector by lazy {
        strokeIcon("Sync") {
            moveTo(6.5f, 9.5f)
            arcTo(6.5f, 6.5f, 0f, false, true, 17.8f, 8.2f)
            moveTo(18f, 5.2f); lineTo(18f, 8.5f); lineTo(14.7f, 8.5f)
            moveTo(17.5f, 14.5f)
            arcTo(6.5f, 6.5f, 0f, false, true, 6.2f, 15.8f)
            moveTo(6f, 18.8f); lineTo(6f, 15.5f); lineTo(9.3f, 15.5f)
        }
    }

    // ---- Memory Vault, Video, Motion Photo, HDR & Voice Memo Icons ----
    val Videocam: ImageVector by lazy {
        duotoneIcon(
            name = "Videocam",
            fillPath = { roundRectPath(3.2f, 6.8f, 15.6f, 17.2f, 2.6f) },
            strokePath = {
                roundRectPath(3.2f, 6.8f, 15.6f, 17.2f, 2.6f)
                moveTo(15.6f, 10.6f); lineTo(20.8f, 7.6f); lineTo(20.8f, 16.4f); lineTo(15.6f, 13.4f); close()
            }
        )
    }
    val Mic: ImageVector by lazy {
        duotoneIcon(
            name = "Mic",
            fillPath = { roundRectPath(9f, 3.6f, 15f, 14f, 3f) },
            strokePath = {
                roundRectPath(9f, 3.6f, 15f, 14f, 3f)
                moveTo(6.2f, 11.2f); arcTo(5.8f, 5.8f, 0f, false, false, 17.8f, 11.2f)
                moveTo(12f, 17f); lineTo(12f, 20.4f)
                moveTo(8.8f, 20.4f); lineTo(15.2f, 20.4f)
            }
        )
    }
    val PlayArrow: ImageVector by lazy {
        duotoneIcon(
            name = "PlayArrow",
            fillAlpha = 0.24f,
            fillPath = {
                moveTo(7.4f, 5.2f); lineTo(18.6f, 12f); lineTo(7.4f, 18.8f); close()
            },
            strokePath = {
                moveTo(7.4f, 5.2f); lineTo(18.6f, 12f); lineTo(7.4f, 18.8f); close()
            }
        )
    }
    val Pause: ImageVector by lazy {
        duotoneIcon(
            name = "Pause",
            fillPath = {
                roundRectPath(6.6f, 5.2f, 10.2f, 18.8f, 1.2f)
                roundRectPath(13.8f, 5.2f, 17.4f, 18.8f, 1.2f)
            },
            strokePath = {
                roundRectPath(6.6f, 5.2f, 10.2f, 18.8f, 1.2f)
                roundRectPath(13.8f, 5.2f, 17.4f, 18.8f, 1.2f)
            }
        )
    }
    val Stop: ImageVector by lazy {
        duotoneIcon(
            name = "Stop",
            fillAlpha = 0.24f,
            fillPath = { roundRectPath(6f, 6f, 18f, 18f, 2.4f) },
            strokePath = { roundRectPath(6f, 6f, 18f, 18f, 2.4f) }
        )
    }
    val MotionPhoto: ImageVector by lazy {
        duotoneIcon(
            name = "MotionPhoto",
            fillPath = { circlePath(12f, 12f, 4.4f) },
            strokePath = {
                circlePath(12f, 12f, 4.4f)
                moveTo(12f, 3.6f); arcTo(8.4f, 8.4f, 0f, true, true, 5.4f, 7.2f)
                moveTo(4.2f, 10.5f); arcTo(8.4f, 8.4f, 0f, false, true, 4.8f, 8.4f)
                moveTo(10.6f, 9.8f); lineTo(14.8f, 12f); lineTo(10.6f, 14.2f); close()
            }
        )
    }
    val VolumeUp: ImageVector by lazy {
        duotoneIcon(
            name = "VolumeUp",
            fillPath = {
                moveTo(4.5f, 9.5f); lineTo(8.2f, 9.5f); lineTo(13f, 5.2f); lineTo(13f, 18.8f); lineTo(8.2f, 14.5f); lineTo(4.5f, 14.5f); close()
            },
            strokePath = {
                moveTo(4.5f, 9.5f); lineTo(8.2f, 9.5f); lineTo(13f, 5.2f); lineTo(13f, 18.8f); lineTo(8.2f, 14.5f); lineTo(4.5f, 14.5f); close()
                moveTo(16f, 9.2f); quadTo(18.2f, 12f, 16f, 14.8f)
                moveTo(18.4f, 6.8f); quadTo(21.6f, 12f, 18.4f, 17.2f)
            }
        )
    }
    val VolumeOff: ImageVector by lazy {
        duotoneIcon(
            name = "VolumeOff",
            fillPath = {
                moveTo(4.5f, 9.5f); lineTo(8.2f, 9.5f); lineTo(13f, 5.2f); lineTo(13f, 18.8f); lineTo(8.2f, 14.5f); lineTo(4.5f, 14.5f); close()
            },
            strokePath = {
                moveTo(4.5f, 9.5f); lineTo(8.2f, 9.5f); lineTo(13f, 5.2f); lineTo(13f, 18.8f); lineTo(8.2f, 14.5f); lineTo(4.5f, 14.5f); close()
                moveTo(16.2f, 9.5f); lineTo(20.2f, 14.5f)
                moveTo(20.2f, 9.5f); lineTo(16.2f, 14.5f)
            }
        )
    }
    val Article: ImageVector by lazy {
        duotoneIcon(
            name = "Article",
            fillPath = { roundRectPath(4.5f, 3.8f, 19.5f, 20.2f, 2.6f) },
            strokePath = {
                roundRectPath(4.5f, 3.8f, 19.5f, 20.2f, 2.6f)
                moveTo(8f, 8.6f); lineTo(16f, 8.6f)
                moveTo(8f, 12.2f); lineTo(16f, 12.2f)
                moveTo(8f, 15.8f); lineTo(13.2f, 15.8f)
            }
        )
    }
    val FolderShield: ImageVector by lazy {
        duotoneIcon(
            name = "FolderShield",
            fillPath = {
                moveTo(3.6f, 6.2f); quadTo(3.6f, 4.8f, 5f, 4.8f); lineTo(9.4f, 4.8f); lineTo(11.4f, 7f)
                lineTo(19f, 7f); quadTo(20.4f, 7f, 20.4f, 8.4f); lineTo(20.4f, 17.8f); quadTo(20.4f, 19.2f, 19f, 19.2f)
                lineTo(5f, 19.2f); quadTo(3.6f, 19.2f, 3.6f, 17.8f); close()
            },
            strokePath = {
                moveTo(3.6f, 6.2f); quadTo(3.6f, 4.8f, 5f, 4.8f); lineTo(9.4f, 4.8f); lineTo(11.4f, 7f)
                lineTo(19f, 7f); quadTo(20.4f, 7f, 20.4f, 8.4f); lineTo(20.4f, 17.8f); quadTo(20.4f, 19.2f, 19f, 19.2f)
                lineTo(5f, 19.2f); quadTo(3.6f, 19.2f, 3.6f, 17.8f); close()
                moveTo(12f, 10f); lineTo(15.2f, 11.2f); lineTo(15.2f, 13.6f); quadTo(15.2f, 15.6f, 12f, 16.8f)
                quadTo(8.8f, 15.6f, 8.8f, 13.6f); lineTo(8.8f, 11.2f); close()
            }
        )
    }
    val OpenInFull: ImageVector by lazy {
        strokeIcon("OpenInFull", 1.95f) {
            moveTo(14.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 9.5f)
            moveTo(19.2f, 4.8f); lineTo(13.6f, 10.4f)
            moveTo(9.5f, 19.5f); lineTo(4.5f, 19.5f); lineTo(4.5f, 14.5f)
            moveTo(4.8f, 19.2f); lineTo(10.4f, 13.6f)
        }
    }
    val CloseFullscreen: ImageVector by lazy {
        strokeIcon("CloseFullscreen", 1.95f) {
            moveTo(18.5f, 9.5f); lineTo(14.5f, 9.5f); lineTo(14.5f, 5.5f)
            moveTo(14.8f, 9.2f); lineTo(19.5f, 4.5f)
            moveTo(5.5f, 14.5f); lineTo(9.5f, 14.5f); lineTo(9.5f, 18.5f)
            moveTo(9.2f, 14.8f); lineTo(4.5f, 19.5f)
        }
    }
    val Compress: ImageVector by lazy {
        duotoneIcon(
            name = "Compress",
            fillPath = {
                roundRectPath(4.5f, 9.8f, 19.5f, 14.2f, 1.5f)
            },
            strokePath = {
                moveTo(5f, 10f); lineTo(19f, 10f)
                moveTo(5f, 14f); lineTo(19f, 14f)
                moveTo(12f, 3.6f); lineTo(12f, 9f)
                moveTo(9.5f, 6.6f); lineTo(12f, 9.2f); lineTo(14.5f, 6.6f)
                moveTo(12f, 20.4f); lineTo(12f, 15f)
                moveTo(9.5f, 17.4f); lineTo(12f, 14.8f); lineTo(14.5f, 17.4f)
            }
        )
    }
    val FlashOn: ImageVector by lazy {
        duotoneIcon(
            name = "FlashOn",
            fillPath = {
                moveTo(13.2f, 3.5f); lineTo(6.6f, 13f); lineTo(11.6f, 13f)
                lineTo(10.6f, 20.5f); lineTo(17.4f, 11f); lineTo(12.4f, 11f); close()
            },
            strokePath = {
                moveTo(13.2f, 3.5f); lineTo(6.6f, 13f); lineTo(11.6f, 13f)
                lineTo(10.6f, 20.5f); lineTo(17.4f, 11f); lineTo(12.4f, 11f); close()
            }
        )
    }
    val FlashOff: ImageVector by lazy {
        strokeIcon("FlashOff") {
            moveTo(4.2f, 4.2f); lineTo(19.8f, 19.8f)
            moveTo(13.2f, 3.5f); lineTo(10.4f, 7.6f)
            moveTo(8.2f, 10.8f); lineTo(6.6f, 13f); lineTo(11.6f, 13f); lineTo(10.8f, 19.6f)
            moveTo(14.2f, 15.2f); lineTo(17.4f, 11f); lineTo(13.6f, 11f)
        }
    }
    val FlipCamera: ImageVector by lazy {
        strokeIcon("FlipCamera") {
            moveTo(5.8f, 9.2f); arcTo(7f, 7f, 0f, false, true, 17.8f, 7.6f)
            moveTo(18.2f, 4.8f); lineTo(18f, 7.9f); lineTo(14.9f, 7.6f)
            moveTo(18.2f, 14.8f); arcTo(7f, 7f, 0f, false, true, 6.2f, 16.4f)
            moveTo(5.8f, 19.2f); lineTo(6f, 16.1f); lineTo(9.1f, 16.4f)
            circlePath(12f, 12f, 2.2f)
        }
    }

    /**
     * 37 curated icons available for built-in and custom user categories.
     */
    val categoryIconRegistry: List<Pair<String, ImageVector>> by lazy {
        listOf(
            "restaurant" to Restaurant,
            "coffee" to Coffee,
            "milktea" to MilkTea,
            "cookie" to Cookie,
            "fruit" to AppleFruit,
            "bus" to DirectionsBus,
            "car" to DirectionsCar,
            "flight" to Flight,
            "bag" to ShoppingBag,
            "cart" to ShoppingCart,
            "store" to Storefront,
            "clothes" to Checkroom,
            "beauty" to SparkleFace,
            "smartphone" to Smartphone,
            "bolt" to Bolt,
            "water" to WaterDrop,
            "game" to SportsEsports,
            "movie" to Movie,
            "music" to MusicNote,
            "fitness" to FitnessCenter,
            "pets" to Pets,
            "hospital" to LocalHospital,
            "school" to School,
            "book" to MenuBook,
            "baby" to ChildCare,
            "camera" to PhotoCamera,
            "palette" to Palette,
            "shipping" to LocalShipping,
            "gift" to CardGiftcard,
            "heart" to Favorite,
            "star" to Star,
            "work" to Work,
            "wallet" to AccountBalanceWallet,
            "bank" to AccountBalance,
            "savings" to Savings,
            "trend" to TrendingUp,
            "receipt" to ReceiptLong
        )
    }

    fun categoryIconByKey(key: String): ImageVector =
        categoryIconRegistry.firstOrNull { it.first == key }?.second ?: ReceiptLong
}
