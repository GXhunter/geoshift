package app.geoshift.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.geoshift.core.LatLon
import kotlin.math.*

/** A local overview that doesn't request tiles or change the current route. */
@Composable
internal fun RoutePreview(points: List<LatLon>) {
    if (points.size < 2) return
    val line = MaterialTheme.colorScheme.primary
    val end = MaterialTheme.colorScheme.error
    val xy = remember(points) {
        val scale = cos(Math.toRadians(points.first().lat))
        var previous = points.first().lon
        var x = 0.0
        points.map {
            x += ((it.lon - previous + 540.0) % 360.0 - 180.0) * scale
            previous = it.lon
            Offset(x.toFloat(), (points.first().lat - it.lat).toFloat())
        }
    }
    Canvas(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(150.dp)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.large)
        .semantics { contentDescription = "路线预览，红点为终点" }) {
        val left = xy.minOf { it.x }
        val top = xy.minOf { it.y }
        val w = xy.maxOf { it.x } - left
        val h = xy.maxOf { it.y } - top
        val k = min(size.width / max(w, 1e-8f), size.height / max(h, 1e-8f)) * 0.8f
        fun project(p: Offset) = center + Offset((p.x - left - w/2)*k, (p.y - top - h/2)*k)
        val path = Path()
        xy.forEachIndexed { index, p ->
            val t = project(p)
            if (index == 0) path.moveTo(t.x, t.y) else path.lineTo(t.x, t.y)
        }
        drawPath(path, line, style = Stroke(3.dp.toPx()))
        drawCircle(line, 6.dp.toPx(), project(xy.first()))
        drawCircle(end, 5.dp.toPx(), project(xy.last()))
    }
}
