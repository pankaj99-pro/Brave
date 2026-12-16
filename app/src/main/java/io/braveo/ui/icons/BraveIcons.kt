package io.braveo.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Curated zero-bloat vector icon set (Material Symbols Rounded / Lucide stroke geometry).
 * Avoids pulling the ~30MB+ material-icons-extended artifact.
 */
object BraveIcons {

    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            // Arrow stem + head
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                lineTo(12f, 15f)
                moveTo(7f, 10f)
                lineTo(12f, 15f)
                lineTo(17f, 10f)
                // Tray
                moveTo(4f, 17f)
                lineTo(4f, 19f)
                quadTo(4f, 21f, 6f, 21f)
                lineTo(18f, 21f)
                quadTo(20f, 21f, 20f, 19f)
                lineTo(20f, 17f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(22f, 12f)
                arcTo(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 2f)
                arcTo(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = true, 22f, 12f)
                moveTo(8.5f, 12.5f)
                lineTo(11f, 15f)
                lineTo(16f, 9.5f)
            }
        }
    }

    val ShieldCheck: ImageVector by lazy {
        strokeIcon("ShieldCheck") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 2.5f)
                lineTo(4.5f, 5.5f)
                lineTo(4.5f, 11.5f)
                curveTo(4.5f, 16.5f, 7.8f, 20.2f, 12f, 21.5f)
                curveTo(16.2f, 20.2f, 19.5f, 16.5f, 19.5f, 11.5f)
                lineTo(19.5f, 5.5f)
                close()
                moveTo(9f, 12f)
                lineTo(11f, 14f)
                lineTo(15.5f, 9.5f)
            }
        }
    }

    val ShieldOff: ImageVector by lazy {
        strokeIcon("ShieldOff") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 2.5f)
                lineTo(4.5f, 5.5f)
                lineTo(4.5f, 11.5f)
                curveTo(4.5f, 16.5f, 7.8f, 20.2f, 12f, 21.5f)
                curveTo(16.2f, 20.2f, 19.5f, 16.5f, 19.5f, 11.5f)
                lineTo(19.5f, 5.5f)
                close()
                moveTo(4f, 4f)
                lineTo(20f, 20f)
            }
        }
    }

    val Fullscreen: ImageVector by lazy {
        strokeIcon("Fullscreen") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15f, 3f)
                lineTo(21f, 3f)
                lineTo(21f, 9f)
                moveTo(9f, 21f)
                lineTo(3f, 21f)
                lineTo(3f, 15f)
                moveTo(21f, 3f)
                lineTo(14f, 10f)
                moveTo(3f, 21f)
                lineTo(10f, 14f)
            }
        }
    }

    val FullscreenExit: ImageVector by lazy {
        strokeIcon("FullscreenExit") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 14f)
                lineTo(10f, 14f)
                lineTo(10f, 20f)
                moveTo(20f, 10f)
                lineTo(14f, 10f)
                lineTo(14f, 4f)
                moveTo(14f, 10f)
                lineTo(21f, 3f)
                moveTo(3f, 21f)
                lineTo(10f, 14f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(21f, 4f)
                lineTo(21f, 9f)
                lineTo(16f, 9f)
                moveTo(20.49f, 15f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 18.36f, 6.64f)
                lineTo(21f, 9f)
            }
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(18f, 6f)
                lineTo(6f, 18f)
                moveTo(6f, 6f)
                lineTo(18f, 18f)
            }
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 12f)
                lineTo(4f, 19f)
                quadTo(4f, 21f, 6f, 21f)
                lineTo(18f, 21f)
                quadTo(20f, 21f, 20f, 19f)
                lineTo(20f, 12f)
                moveTo(16f, 6f)
                lineTo(12f, 2f)
                lineTo(8f, 6f)
                moveTo(12f, 2f)
                lineTo(12f, 15f)
            }
        }
    }

    val OpenInNew: ImageVector by lazy {
        strokeIcon("OpenInNew") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(14f, 3f)
                lineTo(21f, 3f)
                lineTo(21f, 10f)
                moveTo(10f, 14f)
                lineTo(21f, 3f)
                moveTo(18f, 14f)
                lineTo(18f, 19f)
                quadTo(18f, 21f, 16f, 21f)
                lineTo(5f, 21f)
                quadTo(3f, 21f, 3f, 19f)
                lineTo(3f, 8f)
                quadTo(3f, 6f, 5f, 6f)
                lineTo(10f, 6f)
            }
        }
    }

    val Pause: ImageVector by lazy {
        strokeIcon("Pause") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8f, 5f)
                lineTo(8f, 19f)
                moveTo(16f, 5f)
                lineTo(16f, 19f)
            }
        }
    }

    val PlayArrow: ImageVector by lazy {
        strokeIcon("PlayArrow") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7f, 5f)
                lineTo(19f, 12f)
                lineTo(7f, 19f)
                close()
            }
        }
    }

    val Delete: ImageVector by lazy {
        strokeIcon("Delete") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 7f)
                lineTo(20f, 7f)
                moveTo(9f, 7f)
                lineTo(9f, 4f)
                lineTo(15f, 4f)
                lineTo(15f, 7f)
                moveTo(6f, 7f)
                lineTo(7f, 19f)
                quadTo(7f, 21f, 9f, 21f)
                lineTo(15f, 21f)
                quadTo(17f, 21f, 17f, 19f)
                lineTo(18f, 7f)
            }
        }
    }

    val Back: ImageVector by lazy {
        strokeIcon("Back") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15f, 18f)
                lineTo(9f, 12f)
                lineTo(15f, 6f)
            }
        }
    }

    val Forward: ImageVector by lazy {
        strokeIcon("Forward") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9f, 18f)
                lineTo(15f, 12f)
                lineTo(9f, 6f)
            }
        }
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 10.5f)
                lineTo(12f, 3f)
                lineTo(21f, 10.5f)
                moveTo(5f, 9.5f)
                lineTo(5f, 19.5f)
                quadTo(5f, 21f, 6.5f, 21f)
                lineTo(17.5f, 21f)
                quadTo(19f, 21f, 19f, 19.5f)
                lineTo(19f, 9.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(18f, 11f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 11f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 18f, 11f)
                moveTo(20.5f, 20.5f)
                lineTo(16f, 16f)
            }
        }
    }

    val Menu: ImageVector by lazy {
        strokeIcon("Menu") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 5.5f)
                lineTo(12f, 5.6f)
                moveTo(12f, 12f)
                lineTo(12f, 12.1f)
                moveTo(12f, 18.5f)
                lineTo(12f, 18.6f)
            }
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5f, 11f)
                lineTo(19f, 11f)
                quadTo(20f, 11f, 20f, 12f)
                lineTo(20f, 20f)
                quadTo(20f, 21f, 19f, 21f)
                lineTo(5f, 21f)
                quadTo(4f, 21f, 4f, 20f)
                lineTo(4f, 12f)
                quadTo(4f, 11f, 5f, 11f)
                close()
                moveTo(7.5f, 11f)
                lineTo(7.5f, 7.5f)
                arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 16.5f, 7.5f)
                lineTo(16.5f, 11f)
            }
        }
    }

    val Speed: ImageVector by lazy {
        strokeIcon("Speed") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 14f)
                lineTo(16f, 10f)
                moveTo(3.34f, 17f)
                arcTo(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.66f, 17f)
            }
        }
    }

    val Tabs: ImageVector by lazy {
        strokeIcon("Tabs") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5f, 7f)
                lineTo(15f, 7f)
                quadTo(17f, 7f, 17f, 9f)
                lineTo(17f, 19f)
                quadTo(17f, 21f, 15f, 21f)
                lineTo(5f, 21f)
                quadTo(3f, 21f, 3f, 19f)
                lineTo(3f, 9f)
                quadTo(3f, 7f, 5f, 7f)
                close()
                moveTo(8f, 4f)
                lineTo(18f, 4f)
                quadTo(20f, 4f, 20f, 6f)
                lineTo(20f, 16f)
            }
        }
    }

    val Bookmark: ImageVector by lazy {
        strokeIcon("Bookmark") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6f, 4f)
                quadTo(6f, 3f, 7f, 3f)
                lineTo(17f, 3f)
                quadTo(18f, 3f, 18f, 4f)
                lineTo(18f, 21f)
                lineTo(12f, 16.5f)
                lineTo(6f, 21f)
                close()
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15f, 12f)
                arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9f, 12f)
                arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15f, 12f)
                moveTo(12f, 2.5f)
                lineTo(13.6f, 4.4f)
                lineTo(16.1f, 4.1f)
                lineTo(17.1f, 6.4f)
                lineTo(19.5f, 7.2f)
                lineTo(19.3f, 9.7f)
                lineTo(21.2f, 11.4f)
                lineTo(20.1f, 13.7f)
                lineTo(20.9f, 16.1f)
                lineTo(18.7f, 17.4f)
                lineTo(18.2f, 19.9f)
                lineTo(15.7f, 20.1f)
                lineTo(14.1f, 21.8f)
                lineTo(12f, 20.7f)
                lineTo(9.9f, 21.8f)
                lineTo(8.3f, 20.1f)
                lineTo(5.8f, 19.9f)
                lineTo(5.3f, 17.4f)
                lineTo(3.1f, 16.1f)
                lineTo(3.9f, 13.7f)
                lineTo(2.8f, 11.4f)
                lineTo(4.7f, 9.7f)
                lineTo(4.5f, 7.2f)
                lineTo(6.9f, 6.4f)
                lineTo(7.9f, 4.1f)
                lineTo(10.4f, 4.4f)
                close()
            }
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 5f)
                lineTo(12f, 19f)
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 7f)
                quadTo(3f, 5f, 5f, 5f)
                lineTo(9.5f, 5f)
                lineTo(11.5f, 7.5f)
                lineTo(19f, 7.5f)
                quadTo(21f, 7.5f, 21f, 9.5f)
                lineTo(21f, 18f)
                quadTo(21f, 20f, 19f, 20f)
                lineTo(5f, 20f)
                quadTo(3f, 20f, 3f, 18f)
                close()
            }
        }
    }

    val Star: ImageVector by lazy {
        strokeIcon("Star") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                lineTo(14.8f, 8.7f)
                lineTo(21f, 9.6f)
                lineTo(16.5f, 14f)
                lineTo(17.6f, 20.2f)
                lineTo(12f, 17.3f)
                lineTo(6.4f, 20.2f)
                lineTo(7.5f, 14f)
                lineTo(3f, 9.6f)
                lineTo(9.2f, 8.7f)
                close()
            }
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
                moveTo(12f, 2.5f); lineTo(12f, 4.5f)
                moveTo(12f, 19.5f); lineTo(12f, 21.5f)
                moveTo(2.5f, 12f); lineTo(4.5f, 12f)
                moveTo(19.5f, 12f); lineTo(21.5f, 12f)
                moveTo(5.3f, 5.3f); lineTo(6.7f, 6.7f)
                moveTo(17.3f, 17.3f); lineTo(18.7f, 18.7f)
                moveTo(18.7f, 5.3f); lineTo(17.3f, 6.7f)
                moveTo(6.7f, 17.3f); lineTo(5.3f, 18.7f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(20f, 14.5f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.5f, 4f)
                arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 20f, 14.5f)
                close()
            }
        }
    }

    val Palette: ImageVector by lazy {
        strokeIcon("Palette") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = false, 21f, 12f)
                curveTo(21f, 10.2f, 19.4f, 9f, 17.5f, 9f)
                lineTo(15.5f, 9f)
                curveTo(14.1f, 9f, 13f, 10.1f, 13f, 11.5f)
                curveTo(13f, 12.9f, 14.1f, 14f, 14.1f, 15.3f)
                curveTo(14.1f, 16.8f, 12.9f, 18f, 11.5f, 18f)
                moveTo(7.5f, 10f); lineTo(7.6f, 10f)
                moveTo(10f, 7f); lineTo(10.1f, 7f)
                moveTo(14f, 7f); lineTo(14.1f, 7f)
            }
        }
    }

    val VpnBolt: ImageVector by lazy {
        strokeIcon("VpnBolt") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13f, 2f)
                lineTo(4.5f, 13f)
                lineTo(11.5f, 13f)
                lineTo(10.5f, 22f)
                lineTo(19.5f, 11f)
                lineTo(12.5f, 11f)
                close()
            }
        }
    }

    private inline fun strokeIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()
}
