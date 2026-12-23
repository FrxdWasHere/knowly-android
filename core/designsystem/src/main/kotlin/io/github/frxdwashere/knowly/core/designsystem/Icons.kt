package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp

/**
 * Lucide icon set (ISC licence; Feather-derived portions MIT — full
 * text in assets/licenses/lucide-ISC.txt), vendored from lucide-react
 * 0.575.0, the same pin the web app ships. Path data is the upstream
 * geometry, unmodified; shapes (circle/rect/line) are converted to
 * equivalent paths. 24dp viewport, 2dp stroke, round caps/joins —
 * the Lucide drawing language. No Unicode glyph icons anywhere in
 * the design system; features use these via [KnowlyIcon].
 */
private fun lucideIcon(
    name: String,
    paths: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = "lucide-$name",
    defaultWidth = KnowlyIconSize.Large,
    defaultHeight = KnowlyIconSize.Large,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(paths).build()

private fun ImageVector.Builder.lucidePath(data: String) {
    addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}

/** Vendored Lucide subset mirroring web usage (nav, study, import, settings). */
object KnowlyIcons {
    /** Lucide `house`. */
    val Home: ImageVector by lazy {
        lucideIcon("house") {
        lucidePath("M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8")
        lucidePath("M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
        }
    }

    /** Lucide `rotate-ccw`. */
    val RotateCcw: ImageVector by lazy {
        lucideIcon("rotate-ccw") {
        lucidePath("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8")
        lucidePath("M3 3v5h5")
        }
    }

    /** Lucide `library`. */
    val Library: ImageVector by lazy {
        lucideIcon("library") {
        lucidePath("m16 6 4 14")
        lucidePath("M12 6v14")
        lucidePath("M8 8v12")
        lucidePath("M4 4v16")
        }
    }

    /** Lucide `layers`. */
    val Layers: ImageVector by lazy {
        lucideIcon("layers") {
        lucidePath("M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83z")
        lucidePath("M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12")
        lucidePath("M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17")
        }
    }

    /** Lucide `ellipsis`. */
    val Ellipsis: ImageVector by lazy {
        lucideIcon("ellipsis") {
        lucidePath("M11.0 12.0a1.0 1.0 0 1 0 2.0 0a1.0 1.0 0 1 0 -2.0 0")
        lucidePath("M18.0 12.0a1.0 1.0 0 1 0 2.0 0a1.0 1.0 0 1 0 -2.0 0")
        lucidePath("M4.0 12.0a1.0 1.0 0 1 0 2.0 0a1.0 1.0 0 1 0 -2.0 0")
        }
    }

    /** Lucide `chevron-right`. */
    val ChevronRight: ImageVector by lazy {
        lucideIcon("chevron-right") {
        lucidePath("m9 18 6-6-6-6")
        }
    }

    /** Lucide `chevron-left`. */
    val ChevronLeft: ImageVector by lazy {
        lucideIcon("chevron-left") {
        lucidePath("m15 18-6-6 6-6")
        }
    }

    /** Lucide `chevron-down`. */
    val ChevronDown: ImageVector by lazy {
        lucideIcon("chevron-down") {
        lucidePath("m6 9 6 6 6-6")
        }
    }

    /** Lucide `check`. */
    val Check: ImageVector by lazy {
        lucideIcon("check") {
        lucidePath("M20 6 9 17l-5-5")
        }
    }

    /** Lucide `x`. */
    val X: ImageVector by lazy {
        lucideIcon("x") {
        lucidePath("M18 6 6 18")
        lucidePath("m6 6 12 12")
        }
    }

    /** Lucide `star`. */
    val Star: ImageVector by lazy {
        lucideIcon("star") {
        lucidePath("M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z")
        }
    }

    /** Lucide `bookmark`. */
    val Bookmark: ImageVector by lazy {
        lucideIcon("bookmark") {
        lucidePath("M17 3a2 2 0 0 1 2 2v15a1 1 0 0 1-1.496.868l-4.512-2.578a2 2 0 0 0-1.984 0l-4.512 2.578A1 1 0 0 1 5 20V5a2 2 0 0 1 2-2z")
        }
    }

    /** Lucide `flame`. */
    val Flame: ImageVector by lazy {
        lucideIcon("flame") {
        lucidePath("M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1-14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4")
        }
    }

    /** Lucide `zap`. */
    val Zap: ImageVector by lazy {
        lucideIcon("zap") {
        lucidePath("M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z")
        }
    }

    /** Lucide `search`. */
    val Search: ImageVector by lazy {
        lucideIcon("search") {
        lucidePath("m21 21-4.34-4.34")
        lucidePath("M3.0 11.0a8.0 8.0 0 1 0 16.0 0a8.0 8.0 0 1 0 -16.0 0")
        }
    }

    /** Lucide `plus`. */
    val Plus: ImageVector by lazy {
        lucideIcon("plus") {
        lucidePath("M5 12h14")
        lucidePath("M12 5v14")
        }
    }

    /** Lucide `upload`. */
    val Upload: ImageVector by lazy {
        lucideIcon("upload") {
        lucidePath("M12 3v12")
        lucidePath("m17 8-5-5-5 5")
        lucidePath("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4")
        }
    }

    /** Lucide `download`. */
    val Download: ImageVector by lazy {
        lucideIcon("download") {
        lucidePath("M12 15V3")
        lucidePath("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4")
        lucidePath("m7 10 5 5 5-5")
        }
    }

    /** Lucide `settings`. */
    val Settings: ImageVector by lazy {
        lucideIcon("settings") {
        lucidePath("M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915")
        lucidePath("M9.0 12.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0")
        }
    }

    /** Lucide `sun`. */
    val Sun: ImageVector by lazy {
        lucideIcon("sun") {
        lucidePath("M8.0 12.0a4.0 4.0 0 1 0 8.0 0a4.0 4.0 0 1 0 -8.0 0")
        lucidePath("M12 2v2")
        lucidePath("M12 20v2")
        lucidePath("m4.93 4.93 1.41 1.41")
        lucidePath("m17.66 17.66 1.41 1.41")
        lucidePath("M2 12h2")
        lucidePath("M20 12h2")
        lucidePath("m6.34 17.66-1.41 1.41")
        lucidePath("m19.07 4.93-1.41 1.41")
        }
    }

    /** Lucide `moon`. */
    val Moon: ImageVector by lazy {
        lucideIcon("moon") {
        lucidePath("M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401")
        }
    }

    /** Lucide `monitor`. */
    val Monitor: ImageVector by lazy {
        lucideIcon("monitor") {
        lucidePath("M4.0 3.0h16.0a2.0 2.0 0 0 1 2.0 2.0v10.0a2.0 2.0 0 0 1 -2.0 2.0h-16.0a2.0 2.0 0 0 1 -2.0 -2.0v-10.0a2.0 2.0 0 0 1 2.0 -2.0Z")
        lucidePath("M8 21L16 21")
        lucidePath("M12 17L12 21")
        }
    }

    /** Lucide `eye-off`. */
    val EyeOff: ImageVector by lazy {
        lucideIcon("eye-off") {
        lucidePath("M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49")
        lucidePath("M14.084 14.158a3 3 0 0 1-4.242-4.242")
        lucidePath("M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143")
        lucidePath("m2 2 20 20")
        }
    }

    /** Lucide `flag`. */
    val Flag: ImageVector by lazy {
        lucideIcon("flag") {
        lucidePath("M4 22V4a1 1 0 0 1 .4-.8A6 6 0 0 1 8 2c3 0 5 2 7.333 2q2 0 3.067-.8A1 1 0 0 1 20 4v10a1 1 0 0 1-.4.8A6 6 0 0 1 16 16c-3 0-5-2-8-2a6 6 0 0 0-4 1.528")
        }
    }

    /** Lucide `clock`. */
    val Clock: ImageVector by lazy {
        lucideIcon("clock") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        lucidePath("M12 6v6l4 2")
        }
    }

    /** Lucide `trophy`. */
    val Trophy: ImageVector by lazy {
        lucideIcon("trophy") {
        lucidePath("M10 14.66v1.626a2 2 0 0 1-.976 1.696A5 5 0 0 0 7 21.978")
        lucidePath("M14 14.66v1.626a2 2 0 0 0 .976 1.696A5 5 0 0 1 17 21.978")
        lucidePath("M18 9h1.5a1 1 0 0 0 0-5H18")
        lucidePath("M4 22h16")
        lucidePath("M6 9a6 6 0 0 0 12 0V3a1 1 0 0 0-1-1H7a1 1 0 0 0-1 1z")
        lucidePath("M6 9H4.5a1 1 0 0 1 0-5H6")
        }
    }

    /** Lucide `brain`. */
    val Brain: ImageVector by lazy {
        lucideIcon("brain") {
        lucidePath("M12 18V5")
        lucidePath("M15 13a4.17 4.17 0 0 1-3-4 4.17 4.17 0 0 1-3 4")
        lucidePath("M17.598 6.5A3 3 0 1 0 12 5a3 3 0 1 0-5.598 1.5")
        lucidePath("M17.997 5.125a4 4 0 0 1 2.526 5.77")
        lucidePath("M18 18a4 4 0 0 0 2-7.464")
        lucidePath("M19.967 17.483A4 4 0 1 1 12 18a4 4 0 1 1-7.967-.517")
        lucidePath("M6 18a4 4 0 0 1-2-7.464")
        lucidePath("M6.003 5.125a4 4 0 0 0-2.526 5.77")
        }
    }

    /** Lucide `info`. */
    val Info: ImageVector by lazy {
        lucideIcon("info") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        lucidePath("M12 16v-4")
        lucidePath("M12 8h.01")
        }
    }

    /** Lucide `triangle-alert`. */
    val TriangleAlert: ImageVector by lazy {
        lucideIcon("triangle-alert") {
        lucidePath("m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3")
        lucidePath("M12 9v4")
        lucidePath("M12 17h.01")
        }
    }

    /** Lucide `circle-check`. */
    val CircleCheck: ImageVector by lazy {
        lucideIcon("circle-check") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        lucidePath("m9 12 2 2 4-4")
        }
    }

    /** Lucide `circle-x`. */
    val CircleX: ImageVector by lazy {
        lucideIcon("circle-x") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        lucidePath("m15 9-6 6")
        lucidePath("m9 9 6 6")
        }
    }

    /** Lucide `flask-conical`. */
    val FlaskConical: ImageVector by lazy {
        lucideIcon("flask-conical") {
        lucidePath("M14 2v6a2 2 0 0 0 .245.96l5.51 10.08A2 2 0 0 1 18 22H6a2 2 0 0 1-1.755-2.96l5.51-10.08A2 2 0 0 0 10 8V2")
        lucidePath("M6.453 15h11.094")
        lucidePath("M8.5 2h7")
        }
    }

    /** Lucide `book-open`. */
    val BookOpen: ImageVector by lazy {
        lucideIcon("book-open") {
        lucidePath("M12 7v14")
        lucidePath("M3 18a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h5a4 4 0 0 1 4 4 4 4 0 0 1 4-4h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-6a3 3 0 0 0-3 3 3 3 0 0 0-3-3z")
        }
    }

    /** Lucide `graduation-cap`. */
    val GraduationCap: ImageVector by lazy {
        lucideIcon("graduation-cap") {
        lucidePath("M21.42 10.922a1 1 0 0 0-.019-1.838L12.83 5.18a2 2 0 0 0-1.66 0L2.6 9.08a1 1 0 0 0 0 1.832l8.57 3.908a2 2 0 0 0 1.66 0z")
        lucidePath("M22 10v6")
        lucidePath("M6 12.5V16a6 3 0 0 0 12 0v-3.5")
        }
    }

    /** Lucide `calendar`. */
    val Calendar: ImageVector by lazy {
        lucideIcon("calendar") {
        lucidePath("M8 2v4")
        lucidePath("M16 2v4")
        lucidePath("M5.0 4.0h14.0a2.0 2.0 0 0 1 2.0 2.0v14.0a2.0 2.0 0 0 1 -2.0 2.0h-14.0a2.0 2.0 0 0 1 -2.0 -2.0v-14.0a2.0 2.0 0 0 1 2.0 -2.0Z")
        lucidePath("M3 10h18")
        }
    }

    /** Lucide `bell`. */
    val Bell: ImageVector by lazy {
        lucideIcon("bell") {
        lucidePath("M10.268 21a2 2 0 0 0 3.464 0")
        lucidePath("M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326")
        }
    }

    /** Lucide `user`. */
    val User: ImageVector by lazy {
        lucideIcon("user") {
        lucidePath("M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2")
        lucidePath("M8.0 7.0a4.0 4.0 0 1 0 8.0 0a4.0 4.0 0 1 0 -8.0 0")
        }
    }

    /** Lucide `trash-2`. */
    val Trash: ImageVector by lazy {
        lucideIcon("trash-2") {
        lucidePath("M10 11v6")
        lucidePath("M14 11v6")
        lucidePath("M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6")
        lucidePath("M3 6h18")
        lucidePath("M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2")
        }
    }

    /** Lucide `pencil`. */
    val Pencil: ImageVector by lazy {
        lucideIcon("pencil") {
        lucidePath("M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z")
        lucidePath("m15 5 4 4")
        }
    }

    /** Lucide `arrow-right`. */
    val ArrowRight: ImageVector by lazy {
        lucideIcon("arrow-right") {
        lucidePath("M5 12h14")
        lucidePath("m12 5 7 7-7 7")
        }
    }

    /** Lucide `arrow-left`. */
    val ArrowLeft: ImageVector by lazy {
        lucideIcon("arrow-left") {
        lucidePath("m12 19-7-7 7-7")
        lucidePath("M19 12H5")
        }
    }

    /** Lucide `sparkles`. */
    val Sparkles: ImageVector by lazy {
        lucideIcon("sparkles") {
        lucidePath("M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z")
        lucidePath("M20 2v4")
        lucidePath("M22 4h-4")
        lucidePath("M2.0 20.0a2.0 2.0 0 1 0 4.0 0a2.0 2.0 0 1 0 -4.0 0")
        }
    }

    /** Lucide `target`. */
    val Target: ImageVector by lazy {
        lucideIcon("target") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        lucidePath("M6.0 12.0a6.0 6.0 0 1 0 12.0 0a6.0 6.0 0 1 0 -12.0 0")
        lucidePath("M10.0 12.0a2.0 2.0 0 1 0 4.0 0a2.0 2.0 0 1 0 -4.0 0")
        }
    }

    /** Lucide `award`. */
    val Award: ImageVector by lazy {
        lucideIcon("award") {
        lucidePath("m15.477 12.89 1.515 8.526a.5.5 0 0 1-.81.47l-3.58-2.687a1 1 0 0 0-1.197 0l-3.586 2.686a.5.5 0 0 1-.81-.469l1.514-8.526")
        lucidePath("M6.0 8.0a6.0 6.0 0 1 0 12.0 0a6.0 6.0 0 1 0 -12.0 0")
        }
    }

    /** Lucide `circle`. */
    val Circle: ImageVector by lazy {
        lucideIcon("circle") {
        lucidePath("M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0")
        }
    }

    /** Lucide `square`. */
    val Square: ImageVector by lazy {
        lucideIcon("square") {
        lucidePath("M5.0 3.0h14.0a2.0 2.0 0 0 1 2.0 2.0v14.0a2.0 2.0 0 0 1 -2.0 2.0h-14.0a2.0 2.0 0 0 1 -2.0 -2.0v-14.0a2.0 2.0 0 0 1 2.0 -2.0Z")
        }
    }

    /** Lucide `square-check`. */
    val SquareCheck: ImageVector by lazy {
        lucideIcon("square-check") {
        lucidePath("M5.0 3.0h14.0a2.0 2.0 0 0 1 2.0 2.0v14.0a2.0 2.0 0 0 1 -2.0 2.0h-14.0a2.0 2.0 0 0 1 -2.0 -2.0v-14.0a2.0 2.0 0 0 1 2.0 -2.0Z")
        lucidePath("m9 12 2 2 4-4")
        }
    }

    /** Lucide `loader-circle`. */
    val LoaderCircle: ImageVector by lazy {
        lucideIcon("loader-circle") {
        lucidePath("M21 12a9 9 0 1 1-6.219-8.56")
        }
    }

    /** Lucide `inbox`. */
    val Inbox: ImageVector by lazy {
        lucideIcon("inbox") {
        lucidePath("M22L12L16L12L14L15L10L15L8L12L2L12")
        lucidePath("M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z")
        }
    }

    /** Lucide `folder-open`. */
    val FolderOpen: ImageVector by lazy {
        lucideIcon("folder-open") {
        lucidePath("m6 14 1.5-2.9A2 2 0 0 1 9.24 10H20a2 2 0 0 1 1.94 2.5l-1.54 6a2 2 0 0 1-1.95 1.5H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H18a2 2 0 0 1 2 2v2")
        }
    }

    /** Lucide `file-up`. */
    val FileUp: ImageVector by lazy {
        lucideIcon("file-up") {
        lucidePath("M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.704.706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2z")
        lucidePath("M14 2v5a1 1 0 0 0 1 1h5")
        lucidePath("M12 12v6")
        lucidePath("m15 15-3-3-3 3")
        }
    }

    /** Lucide `wifi-off`. */
    val WifiOff: ImageVector by lazy {
        lucideIcon("wifi-off") {
        lucidePath("M12 20h.01")
        lucidePath("M8.5 16.429a5 5 0 0 1 7 0")
        lucidePath("M5 12.859a10 10 0 0 1 5.17-2.69")
        lucidePath("M19 12.859a10 10 0 0 0-2.007-1.523")
        lucidePath("M2 8.82a15 15 0 0 1 4.177-2.643")
        lucidePath("M22 8.82a15 15 0 0 0-11.288-3.764")
        lucidePath("m2 2 20 20")
        }
    }

    /** Lucide `shield-check`. */
    val ShieldCheck: ImageVector by lazy {
        lucideIcon("shield-check") {
        lucidePath("M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z")
        lucidePath("m9 12 2 2 4-4")
        }
    }

    /** Lucide `heart`. */
    val Heart: ImageVector by lazy {
        lucideIcon("heart") {
        lucidePath("M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5")
        }
    }

    /** Lucide `play`. */
    val Play: ImageVector by lazy {
        lucideIcon("play") {
        lucidePath("M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z")
        }
    }

    /** Lucide `pause`. */
    val Pause: ImageVector by lazy {
        lucideIcon("pause") {
        lucidePath("M15.0 3.0h3.0a1.0 1.0 0 0 1 1.0 1.0v16.0a1.0 1.0 0 0 1 -1.0 1.0h-3.0a1.0 1.0 0 0 1 -1.0 -1.0v-16.0a1.0 1.0 0 0 1 1.0 -1.0Z")
        lucidePath("M6.0 3.0h3.0a1.0 1.0 0 0 1 1.0 1.0v16.0a1.0 1.0 0 0 1 -1.0 1.0h-3.0a1.0 1.0 0 0 1 -1.0 -1.0v-16.0a1.0 1.0 0 0 1 1.0 -1.0Z")
        }
    }

    /** Lucide `list-checks`. */
    val ListChecks: ImageVector by lazy {
        lucideIcon("list-checks") {
        lucidePath("M13 5h8")
        lucidePath("M13 12h8")
        lucidePath("M13 19h8")
        lucidePath("m3 17 2 2 4-4")
        lucidePath("m3 7 2 2 4-4")
        }
    }

    /** Lucide `timer`. */
    val Timer: ImageVector by lazy {
        lucideIcon("timer") {
        lucidePath("M10 2L14 2")
        lucidePath("M12 14L15 11")
        lucidePath("M4.0 14.0a8.0 8.0 0 1 0 16.0 0a8.0 8.0 0 1 0 -16.0 0")
        }
    }

    /** Lucide `trending-up`. */
    val TrendingUp: ImageVector by lazy {
        lucideIcon("trending-up") {
        lucidePath("M16 7h6v6")
        lucidePath("m22 7-8.5 8.5-5-5L2 17")
        }
    }

    /** Lucide `git-merge` (web deck-tools merge). */
    val GitMerge: ImageVector by lazy {
        lucideIcon("git-merge") {
        lucidePath("M3.0 6.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0")
        lucidePath("M15.0 18.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0")
        lucidePath("M6 21V9a9 9 0 0 0 9 9")
        }
    }

    /** Lucide `split` (web deck-tools split). */
    val Split: ImageVector by lazy {
        lucideIcon("split") {
        lucidePath("M16 3h5v5")
        lucidePath("M8 3H3v5")
        lucidePath("M12 22v-8.3a4 4 0 0 0-1.172-2.872L4 7")
        lucidePath("m15 9 6-6")
        }
    }

    /** Lucide `printer`. */
    val Printer: ImageVector by lazy {
        lucideIcon("printer") {
        lucidePath("M6 9V2h12v7")
        lucidePath(
            "M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16" +
                "a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2",
        )
        lucidePath("M6 14h12v8H6z")
        }
    }

    /** Lucide `tag` (web binder labels). */
    val Tag: ImageVector by lazy {
        lucideIcon("tag") {
        lucidePath("M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414l8.704 8.704a2.426 2.426 0 0 0 3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z")
        lucidePath("M7.0 7.5a0.5 0.5 0 1 0 1.0 0a0.5 0.5 0 1 0 -1.0 0")
        }
    }
}

/**
 * Icon with a Knowly size token. Decorative by default
 * ([contentDescription] null); pass a description only when the icon
 * itself carries meaning not present in adjacent text.
 */
@Composable
fun KnowlyIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = KnowlyIconSize.Default,
    tint: Color = LocalKnowlyPalette.current.foreground,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint,
    )
}
