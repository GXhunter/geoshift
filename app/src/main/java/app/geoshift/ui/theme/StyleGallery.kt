package app.geoshift.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.geoshift.data.VisualStyle

/** Static illustrations are drawn only on the appearance page. No bitmap or animation assets. */
@Composable
internal fun StyleGallery(selected: VisualStyle, onChange: (VisualStyle) -> Unit) {
    val p = palette
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        VisualStyle.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { style ->
                    val colors = style.colors(p.dark)
                    val chosen = style == selected
                    val shape = RoundedCornerShape(17.dp)
                    Column(Modifier.weight(1f).clip(shape).background(colors.panel)
                        .border(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else p.separator, shape)
                        .selectable(chosen, role = Role.RadioButton) { if (!chosen) onChange(style) }) {
                        Scene(style, Modifier.fillMaxWidth().height(70.dp), p.lowPower)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(style.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            if (chosen) Icon(Icons.Rounded.Check, "已选中", tint = colors.panel,
                                modifier = Modifier.size(20.dp).background(colors.primary, CircleShape).padding(3.dp))
                            else Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (color in listOf(colors.primary, colors.accent))
                                    Box(Modifier.size(10.dp).background(color, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Scene(style: VisualStyle, modifier: Modifier, lowPower: Boolean) {
    val sky = when (style) {
        VisualStyle.AURORA -> listOf(Color(0xFF245CF1), Color(0xFF8269F7), Color(0xFF7FDDFF))
        VisualStyle.FOREST -> listOf(Color(0xFF62DCC5), Color(0xFFBAF2D4), Color(0xFFE0F39D))
        VisualStyle.SUNSET -> listOf(Color(0xFFF65781), Color(0xFFFF9061), Color(0xFFFFD386))
        VisualStyle.ORBIT -> listOf(Color(0xFF0F113C), Color(0xFF3B2686), Color(0xFF8F56D8))
    }
    Canvas(modifier.then(if (lowPower) Modifier.background(sky[1]) else Modifier.background(Brush.linearGradient(sky)))) {
        val w = size.width
        val h = size.height
        fun point(x: Float, y: Float) = Offset(w*x, h*y)
        fun hill(y: Float, color: Color, bend: Float) {
            val path = Path().apply {
                moveTo(0f, h*y)
                cubicTo(w*.27f, h*(y-bend), w*.49f, h*(y+bend), w, h*(y-bend*.6f))
                lineTo(w,h); lineTo(0f,h); close()
            }
            drawPath(path, color)
        }
        when (style) {
            VisualStyle.AURORA -> {
                repeat(if (lowPower) 3 else 7) { i ->
                    val y = h*(.42f+i*.095f)
                    val path = Path().apply {
                        moveTo(0f,y)
                        cubicTo(w*.29f,y+h*.54f,w*.52f,y-h*.86f,w,y-h*.23f)
                    }
                    drawPath(path, Color.White.copy(alpha = .62f-i*.07f), style = Stroke(if (i==0) 3.dp.toPx() else 1.dp.toPx()))
                }
            }
            VisualStyle.FOREST -> {
                drawCircle(Color(0xFFFFF8C5),h*.19f,point(.73f,.35f))
                hill(.53f, Color(0xFF50B596), -.39f)
                hill(.72f, Color(0xFF17836D), .55f)
                hill(.96f, Color(0xFF06584A), .35f)
            }
            VisualStyle.SUNSET -> {
                drawCircle(Color(0xFFFFEDB9), h*.28f, point(.46f,.58f))
                hill(.67f, Color(0xFFEF6559), -.23f)
                hill(.8f, Color(0xFFCE3664), .42f)
                hill(.99f, Color(0xFF8D285C), .32f)
            }
            VisualStyle.ORBIT -> {
                repeat(if (lowPower) 6 else 19) { i ->
                    drawCircle(Color.White, (if (i%4==0) 1.2.dp else .6.dp).toPx(),
                        point((i*37%97)/97f, (i*23%71)/71f))
                }
                val planet = point(.57f,.51f)
                drawCircle(Color(0xFFAE92FF),h*.30f,planet)
                drawCircle(Color(0xFF7756DB),h*.25f,planet+Offset(h*.045f,h*.035f))
                val ring = Path().apply {
                    moveTo(w*.28f,h*.82f)
                    cubicTo(w*.26f,h*.52f,w*.92f,h*.06f,w*.86f,h*.26f)
                    cubicTo(w*.80f,h*.49f,w*.30f,h*.94f,w*.28f,h*.82f)
                }
                drawPath(ring,Color(0xFF9BF5FF),style=Stroke(1.5.dp.toPx()))
            }
        }
    }
}

/** A single cached tint behind the session controls. Low power skips the shader entirely. */
@Composable
internal fun Modifier.sessionSurface(): Modifier {
    val p = palette
    if (p.lowPower) return background(MaterialTheme.colorScheme.primaryContainer)
    return drawWithCache {
        val intensity = if (p.dark) .19f else .14f
        val wash = Brush.linearGradient(listOf(lerp(p.glass, p.blue, intensity), p.glass,
            lerp(p.glass, p.accent, intensity * .9f)))
        // Keep decoration at the control end; text and telemetry stay on the quiet side.
        val w = size.width
        val h = minOf(size.height, 112.dp.toPx())
        val focus = Offset(w - 41.dp.toPx(), h * .5f)
        val faint = p.blue.copy(alpha = if (p.dark) .15f else .11f)
        val strokes = Stroke(1.dp.toPx())
        val paths = when (p.style) {
            VisualStyle.AURORA -> List(6) { i ->
                val y = h*(.78f+i*.055f)
                Path().apply {
                    moveTo(w*.44f, y)
                    cubicTo(w*.73f, y+h*.35f, w*.69f, y-h*.96f, w*1.04f, y-h*.65f)
                }
            }
            VisualStyle.FOREST, VisualStyle.SUNSET -> List(3) { i ->
                val y = h*(.62f+i*.15f)
                Path().apply {
                    moveTo(w*.24f, h)
                    cubicTo(w*.6f, h*1.1f, w*.69f, y-h*.25f, w, y)
                    lineTo(w,h)
                    close()
                }
            }
            VisualStyle.ORBIT -> emptyList()
        }
        onDrawBehind {
            drawRect(wash)
            when (p.style) {
                VisualStyle.AURORA -> paths.forEach { drawPath(it, faint, style = strokes) }
                VisualStyle.ORBIT -> {
                    for (r in listOf(34, 46, 60)) drawCircle(faint, r.dp.toPx(), focus, style = strokes)
                    repeat(14) { i ->
                        drawCircle(p.accent.copy(alpha = .45f), 1.dp.toPx(),
                            Offset(w * (.55f + (i*37%43)/100f), h*(i*23%91)/100f))
                    }
                }
                else -> {
                    drawCircle(if (p.style == VisualStyle.SUNSET) Color(0x33FF9C32) else Color(0x2584CE63),
                        40.dp.toPx(), focus)
                    paths.forEach { drawPath(it, faint) }
                }
            }
        }
    }
}
