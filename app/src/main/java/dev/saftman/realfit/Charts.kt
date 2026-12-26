package dev.saftman.realfit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.*

private data class Point(val x: Double, val y: Double, val time: Long)

@Composable
fun Charts(start: Long) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick={ expanded = !expanded }) {
        Text(if (expanded) "Details schließen" else "Messverlauf anzeigen")
    }
    if (!expanded) return
    val db = Store.open(LocalContext.current)
    val beats by produceState<List<Beat>>(emptyList(), start) { value=db.beats(start) }
    val fixes by produceState<List<Fix>>(emptyList(), start) { value=db.route(start) }
    if (beats.isNotEmpty()) {
        Detail("Puls · ${beats.minOf { it.bpm }}–${beats.maxOf { it.bpm }} bpm · ${beats.map { it.source }.distinct().joinToString()}",pink)
        Plot(beats.map { Point((it.time-start)/1000.0,it.bpm.toDouble(),it.time) },pink,6000,false)
        beats.lastOrNull { it.rmssd != null }?.let {
            Detail("Letzte RMSSD · ${it.rmssd} ms · ${stamp(it.time)}")
        }
    }
    if (fixes.isNotEmpty()) {
        Detail("GPS · Norden oben · ${fixes.size} Punkte",mint)
        val factor = cos(Math.toRadians(fixes.first().lat))
        Plot(fixes.map { Point(it.lon*factor,it.lat,it.time) },mint,30000,true)
    }
}

@Composable
private fun Plot(points: List<Point>, tint: Color, gap: Long, equalScale: Boolean) {
    Canvas(Modifier.fillMaxWidth().height(if (equalScale) 180.dp else 90.dp).padding(6.dp)) {
        val x = points.minOf { it.x }
        val y = points.minOf { it.y }
        val dx = points.maxOf { it.x } - x
        val dy = points.maxOf { it.y } - y
        val sx = size.width / max(dx,1e-10)
        val sy = size.height / max(dy,1e-10)
        fun position(p: Point) = Offset(
            center.x + ((p.x-x-dx/2) * if (equalScale) min(sx,sy) else sx).toFloat(),
            center.y - ((p.y-y-dy/2) * if (equalScale) min(sx,sy) else sy).toFloat())
        points.forEachIndexed { index, p ->
            val old = points.getOrNull(index-1)
            if (old != null && p.time-old.time in 0..gap)
                drawLine(tint,position(old),position(p),2.dp.toPx())
            else drawCircle(tint,3.dp.toPx(),position(p))
        }
        drawCircle(Color.White,3.dp.toPx(),position(points.last()))
    }
}
