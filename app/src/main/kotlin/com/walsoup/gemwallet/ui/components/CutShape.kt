package com.walsoup.gemwallet.ui.components

import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.RoundedPolygon

/** One outline per size, built once. Cuts are drawn at a handful of sizes on every screen. */
private class CachedShape(private val source: Shape) : Shape {
    private val outlines = HashMap<Size, Outline>()

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = synchronized(outlines) {
        outlines[size] ?: when (val made = source.createOutline(size, layoutDirection, density)) {
            // The source may reuse its path, so keep a copy.
            is Outline.Generic -> Outline.Generic(Path().apply { addPath(made.path) })
            else -> made
        }.also {
            if (outlines.size >= 16) outlines.clear()
            outlines[size] = it
        }
    }
}

private val shapes = HashMap<RoundedPolygon, Shape>()

/** `toShape()` hands out a new object each time, which defeats skipping and rebuilds the clip path. */
@Composable
fun RoundedPolygon.cutShape(): Shape {
    val made = toShape()
    return synchronized(shapes) { shapes.getOrPut(this) { CachedShape(made) } }
}
