package com.gowthaman.steady.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The two icons the core set does not have.
 *
 * `material-icons-core` is the small set -- about forty glyphs -- and it is deliberate: the
 * extended set is the same icons plus two thousand more and costs 15 MB of dex that R8
 * strips from release builds but not from debug ones. Two drawings are a better trade than
 * that, and they also look like this app rather than like every other app.
 */
object SteadyIcons {

    /** A six-week block: three columns of weeks. The Plan tab. */
    val Grid: ImageVector by lazy {
        ImageVector.Builder(
            name = "Grid",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 7f); lineTo(14f, 7f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(4f, 14f); lineTo(20f, 14f); lineTo(20f, 17f); lineTo(4f, 17f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(4f, 19f); lineTo(14f, 19f); lineTo(14f, 21f); lineTo(4f, 21f); close()
            }
        }.build()
    }

    /** Three bars, rising. The Progress tab. */
    val Bars: ImageVector by lazy {
        ImageVector.Builder(
            name = "Bars",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(4f, 14f); lineTo(8f, 14f); lineTo(8f, 20f); lineTo(4f, 20f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(10f, 9f); lineTo(14f, 9f); lineTo(14f, 20f); lineTo(10f, 20f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(16f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(16f, 20f); close()
            }
        }.build()
    }
}
