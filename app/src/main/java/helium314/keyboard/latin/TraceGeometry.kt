// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.graphics.PointF
import kotlin.math.hypot

/** Equidistant samples retain turns regardless of how quickly a stroke was drawn. */
internal fun sampleTrace(points: List<PointF>, count: Int): List<PointF> {
    require(points.isNotEmpty() && count >= 2)
    val distances = FloatArray(points.size)
    for (i in 1 until points.size) {
        distances[i] = distances[i - 1] + hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
    }
    var end = 0
    return List(count) { i ->
        val at = distances.last() * i / (count - 1)
        while (end < points.lastIndex && distances[end] < at) end++
        val start = (end - 1).coerceAtLeast(0)
        val span = distances[end] - distances[start]
        val t = if (span > 0) (at - distances[start]) / span else 0f
        PointF(points[start].x + t * (points[end].x - points[start].x),
            points[start].y + t * (points[end].y - points[start].y))
    }
}
