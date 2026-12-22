package com.walsoup.gemwallet.domain

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Circle(val x: Float, val y: Float, val r: Float)

/** Lays circles out in a tight cluster that fills a box, largest near the middle. */
object Packing {
    private val TURNS = floatArrayOf(2.6f, 3.14f, 3.7f, 4.2f, 4.7f)
    private val BIASES = floatArrayOf(.7f, 1.1f)
    private val COS24 = FloatArray(24) { k -> cos(k * Math.PI / 12.0 + 0.3).toFloat() }
    private val SIN24 = FloatArray(24) { k -> sin(k * Math.PI / 12.0 + 0.3).toFloat() }

    /**
     * @param weights positive values, any order; area is proportional to weight down to [floor] of
     *   the largest radius, so the smallest stay big enough to tap.
     * @param spread for shapes that aren't round: the radius of the circle around the shape, over the
     *   radius of a circle with the same area. The returned circles go around the shapes.
     */
    fun pack(weights: List<Float>, width: Float, height: Float, gap: Float, spread: List<Float> = weights.map { 1f }, floor: Float = .4f): List<Circle> {
        val n = weights.size
        if (n == 0 || width <= 0f || height <= 0f) return emptyList()
        var top = 1e-6f
        for (i in 0 until n) {
            val w = weights[i]
            if (w > top) top = w
        }
        val radii = FloatArray(n) { i ->
            val ratio = (weights[i] / top).coerceAtLeast(0f)
            sqrt(ratio).coerceAtLeast(floor) * spread[i]
        }
        val order = IntArray(n) { it }.apply {
            // Insertion sort descending by radius (n <= ~12, zero boxing).
            for (i in 1 until n) {
                val key = this[i]
                val keyR = radii[key]
                var j = i - 1
                while (j >= 0 && radii[this[j]] < keyR) {
                    this[j + 1] = this[j]
                    j--
                }
                this[j + 1] = key
            }
        }

        val bestX = FloatArray(n)
        val bestY = FloatArray(n)
        val curX = FloatArray(n)
        val curY = FloatArray(n)
        val doneX = FloatArray(n)
        val doneY = FloatArray(n)
        val doneR = FloatArray(n)

        // The gap is in final pixels, so guess the scale, pack, and refine once.
        var scale = min(width, height) / 3f
        val baseAspect = width / height
        repeat(2) {
            var bestFit = -1f
            for (bias in BIASES) {
                val aspect = baseAspect * bias
                for (turn in TURNS) {
                    place(radii, order, gap / scale, aspect, turn, curX, curY, doneX, doneY, doneR)
                    val f = fit(curX, curY, radii, n, width, height)
                    if (f > bestFit) {
                        bestFit = f
                        curX.copyInto(bestX)
                        curY.copyInto(bestY)
                    }
                }
            }
            scale = bestFit
        }

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val x = bestX[i]
            val y = bestY[i]
            val r = radii[i]
            if (x - r < minX) minX = x - r
            if (x + r > maxX) maxX = x + r
            if (y - r < minY) minY = y - r
            if (y + r > maxY) maxY = y + r
        }
        val dx = width * 0.5f - (minX + maxX) * 0.5f * scale
        val dy = height * 0.5f - (minY + maxY) * 0.5f * scale
        return List(n) { i -> Circle(bestX[i] * scale + dx, bestY[i] * scale + dy, radii[i] * scale) }
    }

    private fun fit(xs: FloatArray, ys: FloatArray, rs: FloatArray, n: Int, width: Float, height: Float): Float {
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val x = xs[i]
            val y = ys[i]
            val r = rs[i]
            if (x - r < minX) minX = x - r
            if (x + r > maxX) maxX = x + r
            if (y - r < minY) minY = y - r
            if (y + r > maxY) maxY = y + r
        }
        val w = maxX - minX
        val h = maxY - minY
        // One or two stones shouldn't swallow the whole box.
        return min(min(width / w, height / h), min(width, height) * .36f)
    }

    private fun place(
        radii: FloatArray,
        order: IntArray,
        gap: Float,
        aspect: Float,
        turn: Float,
        outX: FloatArray,
        outY: FloatArray,
        doneX: FloatArray,
        doneY: FloatArray,
        doneR: FloatArray,
    ) {
        val invAspect = 1f / aspect
        val gapEps = gap - 1e-3f
        val n = radii.size
        for (count in 0 until n) {
            val idx = order[count]
            val r = radii[idx]
            val sx: Float
            val sy: Float
            when (count) {
                0 -> {
                    sx = 0f
                    sy = 0f
                }
                1 -> {
                    val d = doneR[0] + r + gap
                    sx = d * cos(turn)
                    sy = d * sin(turn)
                }
                else -> {
                    var bestCx = 0f
                    var bestCy = 0f
                    var bestScore = Float.POSITIVE_INFINITY
                    val rPenalty = r * .15f

                    fun consider(cx: Float, cy: Float) {
                        val ax = cx * invAspect
                        val score = sqrt(ax * ax + cy * cy) + rPenalty
                        if (score >= bestScore) return
                        for (m in 0 until count) {
                            val minD = doneR[m] + r + gapEps
                            val ddx = doneX[m] - cx
                            val ddy = doneY[m] - cy
                            if (ddx * ddx + ddy * ddy < minD * minD) return
                        }
                        bestScore = score
                        bestCx = cx
                        bestCy = cy
                    }

                    // Ring candidates around each placed circle.
                    for (a in 0 until count) {
                        val ax = doneX[a]
                        val ay = doneY[a]
                        val d = doneR[a] + r + gap
                        for (k in 0 until 24) {
                            consider(ax + d * COS24[k], ay + d * SIN24[k])
                        }
                    }

                    // Tangent intersection candidates for each pair of placed circles.
                    for (i in 0 until count) {
                        val ax = doneX[i]
                        val ay = doneY[i]
                        val ra = doneR[i] + r + gap
                        val ra2 = ra * ra
                        for (j in i + 1 until count) {
                            val rb = doneR[j] + r + gap
                            val dx = doneX[j] - ax
                            val dy = doneY[j] - ay
                            val d2 = dx * dx + dy * dy
                            val sumR = ra + rb
                            if (d2 > sumR * sumR || d2 < 1e-8f) continue
                            val d = sqrt(d2)
                            val invD = 1f / d
                            val along = (d2 + ra2 - rb * rb) * 0.5f * invD
                            val off2 = ra2 - along * along
                            val off = if (off2 > 0f) sqrt(off2) else 0f
                            val ux = dx * invD
                            val uy = dy * invD
                            val mx = ax + ux * along
                            val my = ay + uy * along
                            val ox = uy * off
                            val oy = ux * off
                            consider(mx - ox, my + oy)
                            consider(mx + ox, my - oy)
                        }
                    }

                    sx = bestCx
                    sy = bestCy
                }
            }
            outX[idx] = sx
            outY[idx] = sy
            doneX[count] = sx
            doneY[count] = sy
            doneR[count] = r
        }
    }
}
