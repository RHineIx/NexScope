package dev.rhineix.nexscope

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
 * Crisp 24x24 Tabler-style outline icons (strokeWidth = 1.75, round cap/join)
 * built natively as Compose ImageVectors so R8 strips unused icons with zero
 * third-party dependency overhead.
 */
object TablerIcons {
    private val stroke = SolidColor(Color.Black)

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = "Tabler.$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.p(block: PathBuilder.() -> Unit) {
        path(
            fill = null,
            stroke = stroke,
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        )
    }

    val Home: ImageVector by lazy {
        icon("Home") {
            p {
                moveTo(5f, 12f); lineTo(3f, 12f); lineTo(12f, 3f); lineTo(21f, 12f); lineTo(19f, 12f)
                moveTo(5f, 12f); verticalLineTo(19f); arcTo(2f, 2f, 0f, false, false, 7f, 21f)
                horizontalLineTo(17f); arcTo(2f, 2f, 0f, false, false, 19f, 19f); verticalLineTo(12f)
                moveTo(9f, 21f); verticalLineTo(15f); arcTo(2f, 2f, 0f, false, true, 11f, 13f)
                horizontalLineTo(13f); arcTo(2f, 2f, 0f, false, true, 15f, 15f); verticalLineTo(21f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            p {
                moveTo(10.325f, 4.317f)
                curveTo(10.751f, 2.561f, 13.249f, 2.561f, 13.675f, 4.317f)
                curveTo(13.947f, 5.443f, 15.174f, 5.95f, 16.178f, 5.36f)
                curveTo(17.734f, 4.445f, 19.501f, 6.212f, 18.586f, 7.768f)
                curveTo(17.996f, 8.772f, 18.503f, 9.999f, 19.629f, 10.271f)
                curveTo(21.385f, 10.697f, 21.385f, 13.195f, 19.629f, 13.621f)
                curveTo(18.503f, 13.893f, 17.996f, 15.12f, 18.586f, 16.124f)
                curveTo(19.501f, 17.68f, 17.734f, 19.447f, 16.178f, 18.532f)
                curveTo(15.174f, 17.942f, 13.947f, 18.449f, 13.675f, 19.575f)
                curveTo(13.249f, 21.331f, 10.751f, 21.331f, 10.325f, 19.575f)
                curveTo(10.053f, 18.449f, 8.826f, 17.942f, 7.822f, 18.532f)
                curveTo(6.266f, 19.447f, 4.499f, 17.68f, 5.414f, 16.124f)
                curveTo(6.004f, 15.12f, 5.497f, 13.893f, 4.371f, 13.621f)
                curveTo(2.615f, 13.195f, 2.615f, 10.697f, 4.371f, 10.271f)
                curveTo(5.497f, 9.999f, 6.004f, 8.772f, 5.414f, 7.768f)
                curveTo(4.499f, 6.212f, 6.266f, 4.445f, 7.822f, 5.36f)
                curveTo(8.826f, 5.95f, 10.053f, 5.443f, 10.325f, 4.317f)
                close()
            }
            p {
                moveTo(9f, 12f); arcTo(3f, 3f, 0f, true, false, 15f, 12f)
                arcTo(3f, 3f, 0f, true, false, 9f, 12f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            p {
                moveTo(20f, 11f); arcTo(8.1f, 8.1f, 0f, false, false, 4.5f, 9f)
                moveTo(4f, 5f); verticalLineTo(9f); horizontalLineTo(8f)
                moveTo(4f, 13f); arcTo(8.1f, 8.1f, 0f, false, false, 19.5f, 15f)
                moveTo(20f, 19f); verticalLineTo(15f); horizontalLineTo(16f)
            }
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            p {
                moveTo(5f, 13f); arcTo(2f, 2f, 0f, false, true, 7f, 11f)
                horizontalLineTo(17f); arcTo(2f, 2f, 0f, false, true, 19f, 13f)
                verticalLineTo(19f); arcTo(2f, 2f, 0f, false, true, 17f, 21f)
                horizontalLineTo(7f); arcTo(2f, 2f, 0f, false, true, 5f, 19f); close()
                moveTo(11f, 16f); arcTo(1f, 1f, 0f, true, false, 13f, 16f)
                arcTo(1f, 1f, 0f, true, false, 11f, 16f)
                moveTo(8f, 11f); verticalLineTo(7f); arcTo(4f, 4f, 0f, false, true, 16f, 7f); verticalLineTo(11f)
            }
        }
    }

    val LockOpen: ImageVector by lazy {
        icon("LockOpen") {
            p {
                moveTo(5f, 13f); arcTo(2f, 2f, 0f, false, true, 7f, 11f)
                horizontalLineTo(17f); arcTo(2f, 2f, 0f, false, true, 19f, 13f)
                verticalLineTo(19f); arcTo(2f, 2f, 0f, false, true, 17f, 21f)
                horizontalLineTo(7f); arcTo(2f, 2f, 0f, false, true, 5f, 19f); close()
                moveTo(11f, 16f); arcTo(1f, 1f, 0f, true, false, 13f, 16f)
                arcTo(1f, 1f, 0f, true, false, 11f, 16f)
                moveTo(8f, 11f); verticalLineTo(6f); arcTo(4f, 4f, 0f, false, true, 15.8f, 4.7f)
            }
        }
    }

    val Layers: ImageVector by lazy {
        icon("Layers") {
            p {
                moveTo(12f, 4f); lineTo(4f, 8f); lineTo(12f, 12f); lineTo(20f, 8f); close()
                moveTo(4f, 12f); lineTo(12f, 16f); lineTo(20f, 12f)
                moveTo(4f, 16f); lineTo(12f, 20f); lineTo(20f, 16f)
            }
        }
    }

    val DeviceMobile: ImageVector by lazy {
        icon("DeviceMobile") {
            p {
                moveTo(6f, 5f); arcTo(2f, 2f, 0f, false, true, 8f, 3f)
                horizontalLineTo(16f); arcTo(2f, 2f, 0f, false, true, 18f, 5f)
                verticalLineTo(19f); arcTo(2f, 2f, 0f, false, true, 16f, 21f)
                horizontalLineTo(8f); arcTo(2f, 2f, 0f, false, true, 6f, 19f); close()
                moveTo(11f, 4f); horizontalLineTo(13f)
                moveTo(12f, 17f); verticalLineTo(17.01f)
            }
        }
    }

    val X: ImageVector by lazy {
        icon("X") {
            p {
                moveTo(18f, 6f); lineTo(6f, 18f)
                moveTo(6f, 6f); lineTo(18f, 18f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            p { moveTo(5f, 12f); lineTo(10f, 17f); lineTo(20f, 7f) }
        }
    }

    val Palette: ImageVector by lazy {
        icon("Palette") {
            p {
                moveTo(12f, 21f); arcTo(9f, 9f, 0f, false, true, 3f, 12f)
                arcTo(9f, 9f, 0f, false, true, 12f, 3f)
                curveTo(16.97f, 3f, 21f, 6.582f, 21f, 11f)
                curveTo(21f, 13.761f, 18.761f, 16f, 16f, 16f)
                horizontalLineTo(14.2f)
                arcTo(1.7f, 1.7f, 0f, false, false, 12.5f, 17.7f)
                curveTo(12.5f, 18.14f, 12.66f, 18.54f, 12.92f, 18.85f)
                arcTo(1.65f, 1.65f, 0f, false, true, 11.67f, 21f)
                close()
                moveTo(7.5f, 10.5f); verticalLineTo(10.51f)
                moveTo(10.5f, 7.5f); verticalLineTo(7.51f)
                moveTo(14.5f, 7.5f); verticalLineTo(7.51f)
                moveTo(16.5f, 10.5f); verticalLineTo(10.51f)
            }
        }
    }

    val ColorSwatch: ImageVector by lazy {
        icon("ColorSwatch") {
            p {
                moveTo(19f, 3f); horizontalLineTo(15f); arcTo(2f, 2f, 0f, false, false, 13f, 5f)
                verticalLineTo(17f); arcTo(4f, 4f, 0f, false, false, 21f, 17f)
                verticalLineTo(5f); arcTo(2f, 2f, 0f, false, false, 19f, 3f); close()
                moveTo(13f, 7.35f); lineTo(11f, 5.35f); arcTo(2f, 2f, 0f, false, false, 8.17f, 5.35f)
                lineTo(5.34f, 8.18f); arcTo(2f, 2f, 0f, false, false, 5.34f, 11.01f)
                lineTo(14.34f, 20.01f)
                moveTo(7.3f, 13f); horizontalLineTo(5f); arcTo(2f, 2f, 0f, false, false, 3f, 15f)
                verticalLineTo(19f); arcTo(2f, 2f, 0f, false, false, 5f, 21f); horizontalLineTo(17f)
                moveTo(17f, 17f); verticalLineTo(17.01f)
            }
        }
    }

    val ZoomScan: ImageVector by lazy {
        icon("ZoomScan") {
            p {
                moveTo(4f, 8f); verticalLineTo(6f); arcTo(2f, 2f, 0f, false, true, 6f, 4f); horizontalLineTo(8f)
                moveTo(4f, 16f); verticalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 6f, 20f); horizontalLineTo(8f)
                moveTo(16f, 4f); horizontalLineTo(18f); arcTo(2f, 2f, 0f, false, true, 20f, 6f); verticalLineTo(8f)
                moveTo(16f, 20f); horizontalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 20f, 18f); verticalLineTo(16f)
                moveTo(8f, 11f); arcTo(3f, 3f, 0f, true, false, 14f, 11f); arcTo(3f, 3f, 0f, true, false, 8f, 11f)
                moveTo(16f, 16f); lineTo(13.5f, 13.5f)
            }
        }
    }

    val LayoutGrid: ImageVector by lazy {
        icon("LayoutGrid") {
            p {
                moveTo(4f, 5f); arcTo(1f, 1f, 0f, false, true, 5f, 4f); horizontalLineTo(9f)
                arcTo(1f, 1f, 0f, false, true, 10f, 5f); verticalLineTo(9f)
                arcTo(1f, 1f, 0f, false, true, 9f, 10f); horizontalLineTo(5f)
                arcTo(1f, 1f, 0f, false, true, 4f, 9f); close()
                moveTo(14f, 5f); arcTo(1f, 1f, 0f, false, true, 15f, 4f); horizontalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 20f, 5f); verticalLineTo(9f)
                arcTo(1f, 1f, 0f, false, true, 19f, 10f); horizontalLineTo(15f)
                arcTo(1f, 1f, 0f, false, true, 14f, 9f); close()
                moveTo(4f, 15f); arcTo(1f, 1f, 0f, false, true, 5f, 14f); horizontalLineTo(9f)
                arcTo(1f, 1f, 0f, false, true, 10f, 15f); verticalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 9f, 20f); horizontalLineTo(5f)
                arcTo(1f, 1f, 0f, false, true, 4f, 19f); close()
                moveTo(14f, 15f); arcTo(1f, 1f, 0f, false, true, 15f, 14f); horizontalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 20f, 15f); verticalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 19f, 20f); horizontalLineTo(15f)
                arcTo(1f, 1f, 0f, false, true, 14f, 19f); close()
            }
        }
    }

    val ListDetails: ImageVector by lazy {
        icon("ListDetails") {
            p {
                moveTo(13f, 5f); horizontalLineTo(21f)
                moveTo(13f, 9f); horizontalLineTo(18f)
                moveTo(13f, 15f); horizontalLineTo(21f)
                moveTo(13f, 19f); horizontalLineTo(18f)
                moveTo(3f, 5f); arcTo(1f, 1f, 0f, false, true, 4f, 4f); horizontalLineTo(8f)
                arcTo(1f, 1f, 0f, false, true, 9f, 5f); verticalLineTo(9f)
                arcTo(1f, 1f, 0f, false, true, 8f, 10f); horizontalLineTo(4f)
                arcTo(1f, 1f, 0f, false, true, 3f, 9f); close()
                moveTo(3f, 15f); arcTo(1f, 1f, 0f, false, true, 4f, 14f); horizontalLineTo(8f)
                arcTo(1f, 1f, 0f, false, true, 9f, 15f); verticalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 8f, 20f); horizontalLineTo(4f)
                arcTo(1f, 1f, 0f, false, true, 3f, 19f); close()
            }
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit") {
            p {
                moveTo(7f, 7f); horizontalLineTo(6f); arcTo(2f, 2f, 0f, false, false, 4f, 9f)
                verticalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 6f, 20f)
                horizontalLineTo(15f); arcTo(2f, 2f, 0f, false, false, 17f, 18f); verticalLineTo(17f)
                moveTo(20.385f, 6.585f); arcTo(2.1f, 2.1f, 0f, false, false, 17.415f, 3.615f)
                lineTo(9f, 12f); verticalLineTo(15f); horizontalLineTo(12f); close()
                moveTo(16f, 5f); lineTo(19f, 8f)
            }
        }
    }

    val MapPin: ImageVector by lazy {
        icon("MapPin") {
            p {
                moveTo(9f, 11f); arcTo(3f, 3f, 0f, true, false, 15f, 11f); arcTo(3f, 3f, 0f, true, false, 9f, 11f)
                moveTo(17.657f, 16.657f); lineTo(13.414f, 20.9f)
                arcTo(2f, 2f, 0f, false, true, 10.586f, 20.9f)
                lineTo(6.343f, 16.657f); arcTo(8f, 8f, 0f, true, true, 17.657f, 16.657f); close()
            }
        }
    }

    val ArrowsSort: ImageVector by lazy {
        icon("ArrowsSort") {
            p {
                moveTo(3f, 9f); lineTo(7f, 5f); lineTo(11f, 9f)
                moveTo(7f, 5f); verticalLineTo(19f)
                moveTo(21f, 15f); lineTo(17f, 19f); lineTo(13f, 15f)
                moveTo(17f, 19f); verticalLineTo(5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            p {
                moveTo(3f, 10f); arcTo(7f, 7f, 0f, true, false, 17f, 10f); arcTo(7f, 7f, 0f, true, false, 3f, 10f)
                moveTo(21f, 21f); lineTo(15f, 15f)
            }
        }
    }

    val Clock: ImageVector by lazy {
        icon("Clock") {
            p {
                moveTo(3f, 12f); arcTo(9f, 9f, 0f, true, false, 21f, 12f); arcTo(9f, 9f, 0f, true, false, 3f, 12f)
                moveTo(12f, 7f); verticalLineTo(12f); lineTo(15f, 15f)
            }
        }
    }

    val CloudUpload: ImageVector by lazy {
        icon("CloudUpload") {
            p {
                moveTo(7f, 18f); arcTo(4.6f, 4.4f, 0f, false, true, 7f, 9.2f)
                arcTo(5f, 4.5f, 0f, false, true, 18f, 11f)
                horizontalLineTo(19f); arcTo(3.5f, 3.5f, 0f, false, true, 19f, 18f); horizontalLineTo(18f)
                moveTo(9f, 15f); lineTo(12f, 12f); lineTo(15f, 15f)
                moveTo(12f, 12f); verticalLineTo(21f)
            }
        }
    }

    val CloudDownload: ImageVector by lazy {
        icon("CloudDownload") {
            p {
                moveTo(19f, 18f); arcTo(3.5f, 3.5f, 0f, false, false, 19f, 11f); horizontalLineTo(18f)
                arcTo(5f, 4.5f, 0f, false, false, 7f, 9.2f); arcTo(4.6f, 4.4f, 0f, false, false, 7f, 18f)
                moveTo(12f, 13f); verticalLineTo(22f)
                moveTo(9f, 19f); lineTo(12f, 22f); lineTo(15f, 19f)
            }
        }
    }

    val InfoCircle: ImageVector by lazy {
        icon("InfoCircle") {
            p {
                moveTo(3f, 12f); arcTo(9f, 9f, 0f, true, false, 21f, 12f); arcTo(9f, 9f, 0f, true, false, 3f, 12f)
                moveTo(12f, 9f); verticalLineTo(9.01f)
                moveTo(11f, 12f); horizontalLineTo(12f); verticalLineTo(16f); horizontalLineTo(13f)
            }
        }
    }

    val ChevronLeft: ImageVector by lazy {
        icon("ChevronLeft") {
            p { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            p { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
        }
    }

    val ChevronUp: ImageVector by lazy {
        icon("ChevronUp") {
            p { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }
        }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown") {
            p { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
        }
    }

    val Bookmark: ImageVector by lazy {
        icon("Bookmark") {
            p {
                moveTo(18f, 7f); verticalLineTo(21f); lineTo(12f, 17f); lineTo(6f, 21f)
                verticalLineTo(7f); arcTo(4f, 4f, 0f, false, true, 10f, 3f)
                horizontalLineTo(14f); arcTo(4f, 4f, 0f, false, true, 18f, 7f); close()
            }
        }
    }

    val Terminal2: ImageVector by lazy {
        icon("Terminal2") {
            p {
                moveTo(8f, 9f); lineTo(11f, 12f); lineTo(8f, 15f)
                moveTo(13f, 15f); horizontalLineTo(16f)
                moveTo(3f, 6f); arcTo(2f, 2f, 0f, false, true, 5f, 4f)
                horizontalLineTo(19f); arcTo(2f, 2f, 0f, false, true, 21f, 6f)
                verticalLineTo(18f); arcTo(2f, 2f, 0f, false, true, 19f, 20f)
                horizontalLineTo(5f); arcTo(2f, 2f, 0f, false, true, 3f, 18f); close()
            }
        }
    }

    val AdjustmentsHorizontal: ImageVector by lazy {
        icon("AdjustmentsHorizontal") {
            p {
                moveTo(14f, 6f); arcTo(2f, 2f, 0f, true, false, 18f, 6f); arcTo(2f, 2f, 0f, true, false, 14f, 6f)
                moveTo(4f, 6f); horizontalLineTo(14f)
                moveTo(18f, 6f); horizontalLineTo(20f)
                moveTo(6f, 12f); arcTo(2f, 2f, 0f, true, false, 10f, 12f); arcTo(2f, 2f, 0f, true, false, 6f, 12f)
                moveTo(4f, 12f); horizontalLineTo(6f)
                moveTo(10f, 12f); horizontalLineTo(20f)
                moveTo(15f, 18f); arcTo(2f, 2f, 0f, true, false, 19f, 18f); arcTo(2f, 2f, 0f, true, false, 15f, 18f)
                moveTo(4f, 18f); horizontalLineTo(15f)
                moveTo(19f, 18f); horizontalLineTo(20f)
            }
        }
    }

    val Scan: ImageVector by lazy {
        icon("Scan") {
            p {
                moveTo(4f, 7f); verticalLineTo(6f); arcTo(2f, 2f, 0f, false, true, 6f, 4f); horizontalLineTo(8f)
                moveTo(4f, 17f); verticalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 6f, 20f); horizontalLineTo(8f)
                moveTo(16f, 4f); horizontalLineTo(18f); arcTo(2f, 2f, 0f, false, true, 20f, 6f); verticalLineTo(7f)
                moveTo(16f, 20f); horizontalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 20f, 18f); verticalLineTo(17f)
                moveTo(5f, 12f); horizontalLineTo(19f)
            }
        }
    }

    val Pin: ImageVector by lazy {
        icon("Pin") {
            p {
                moveTo(15f, 4.5f); lineTo(11f, 8.5f); lineTo(7f, 10f); lineTo(5.5f, 11.5f)
                lineTo(12.5f, 18.5f); lineTo(14f, 17f); lineTo(15.5f, 13f); lineTo(19.5f, 9f)
                moveTo(9f, 15f); lineTo(4.5f, 19.5f)
                moveTo(14.5f, 4f); lineTo(20f, 9.5f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        icon("Copy") {
            p {
                moveTo(7f, 9.667f); arcTo(2.667f, 2.667f, 0f, false, true, 9.667f, 7f)
                horizontalLineTo(18.333f); arcTo(2.667f, 2.667f, 0f, false, true, 21f, 9.667f)
                verticalLineTo(18.333f); arcTo(2.667f, 2.667f, 0f, false, true, 18.333f, 21f)
                horizontalLineTo(9.667f); arcTo(2.667f, 2.667f, 0f, false, true, 7f, 18.333f); close()
                moveTo(4.012f, 16.737f); arcTo(2f, 2f, 0f, false, true, 3f, 15f)
                verticalLineTo(5f); arcTo(2f, 2f, 0f, false, true, 5f, 3f)
                horizontalLineTo(15f); arcTo(2f, 2f, 0f, false, true, 16.737f, 4.012f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            p {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(10f, 11f); verticalLineTo(17f)
                moveTo(14f, 11f); verticalLineTo(17f)
                moveTo(5f, 7f); lineTo(6f, 19f); arcTo(2f, 2f, 0f, false, false, 8f, 21f)
                horizontalLineTo(16f); arcTo(2f, 2f, 0f, false, false, 18f, 19f); lineTo(19f, 7f)
                moveTo(9f, 7f); verticalLineTo(4f); arcTo(1f, 1f, 0f, false, true, 10f, 3f)
                horizontalLineTo(14f); arcTo(1f, 1f, 0f, false, true, 15f, 4f); verticalLineTo(7f)
            }
        }
    }

    val Filter: ImageVector by lazy {
        icon("Filter") {
            p {
                moveTo(4f, 4f); horizontalLineTo(20f); verticalLineTo(6.172f)
                arcTo(2f, 2f, 0f, false, true, 19.414f, 7.586f)
                lineTo(15f, 12f); verticalLineTo(19f); lineTo(9f, 21f); verticalLineTo(12f)
                lineTo(4.586f, 7.586f); arcTo(2f, 2f, 0f, false, true, 4f, 6.172f); close()
            }
        }
    }

    val BrandGithub: ImageVector by lazy {
        icon("BrandGithub") {
            p {
                moveTo(9f, 19f); curveTo(4.7f, 20.4f, 4.7f, 16.5f, 3f, 16f)
                moveTo(15f, 21f); verticalLineTo(17.5f)
                curveTo(15f, 16.5f, 15.1f, 16.1f, 14.5f, 15.5f)
                curveTo(17.3f, 15.2f, 20f, 14.1f, 20f, 9.5f)
                arcTo(4.6f, 4.6f, 0f, false, false, 18.7f, 6.3f)
                arcTo(5f, 5f, 0f, false, false, 18.6f, 3.1f)
                reflectiveCurveTo(17.5f, 2.8f, 15.1f, 4.4f)
                arcTo(13.38f, 13.38f, 0f, false, false, 8.9f, 4.4f)
                curveTo(6.5f, 2.8f, 5.4f, 3.1f, 5.4f, 3.1f)
                arcTo(5f, 5f, 0f, false, false, 5.3f, 6.3f)
                arcTo(4.6f, 4.6f, 0f, false, false, 4f, 9.5f)
                curveTo(4f, 14.1f, 6.7f, 15.2f, 9.5f, 15.5f)
                curveTo(8.9f, 16.1f, 8.9f, 16.7f, 9f, 17.5f)
                verticalLineTo(21f)
            }
        }
    }

    val BrandTelegram: ImageVector by lazy {
        icon("BrandTelegram") {
            p {
                moveTo(15f, 10f); lineTo(11f, 14f); lineTo(17f, 20f)
                lineTo(21f, 4f); lineTo(3f, 11f); lineTo(7f, 13f); lineTo(9f, 19f); lineTo(12f, 15f)
            }
        }
    }

    val ExternalLink: ImageVector by lazy {
        icon("ExternalLink") {
            p {
                moveTo(12f, 6f); horizontalLineTo(6f); arcTo(2f, 2f, 0f, false, false, 4f, 8f)
                verticalLineTo(18f); arcTo(2f, 2f, 0f, false, false, 6f, 20f)
                horizontalLineTo(16f); arcTo(2f, 2f, 0f, false, false, 18f, 18f); verticalLineTo(12f)
                moveTo(11f, 13f); lineTo(20f, 4f)
                moveTo(15f, 4f); horizontalLineTo(20f); verticalLineTo(9f)
            }
        }
    }

    val Eye: ImageVector by lazy {
        icon("Eye") {
            p {
                moveTo(10f, 12f); arcTo(2f, 2f, 0f, true, false, 14f, 12f)
                arcTo(2f, 2f, 0f, true, false, 10f, 12f)
                moveTo(21f, 12f)
                curveTo(18.6f, 16f, 15.6f, 18f, 12f, 18f)
                curveTo(8.4f, 18f, 5.4f, 16f, 3f, 12f)
                curveTo(5.4f, 8f, 8.4f, 6f, 12f, 6f)
                curveTo(15.6f, 6f, 18.6f, 8f, 21f, 12f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt") {
            p {
                moveTo(13f, 3f); verticalLineTo(10f); horizontalLineTo(19f)
                lineTo(11f, 21f); verticalLineTo(14f); horizontalLineTo(5f)
                lineTo(13f, 3f); close()
            }
        }
    }

    val Link: ImageVector by lazy {
        icon("Link") {
            p {
                moveTo(9f, 15f); lineTo(15f, 9f)
                moveTo(11f, 6f); lineTo(11.463f, 5.464f)
                arcTo(5f, 5f, 0f, false, true, 18.534f, 12.535f)
                lineTo(18f, 13f)
                moveTo(13f, 18f); lineTo(12.603f, 18.534f)
                arcTo(5.07f, 5.07f, 0f, false, true, 5.476f, 11.407f)
                lineTo(6f, 11f)
            }
        }
    }
}
