package ro.iulian.smartworkout.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Polyline
import ro.iulian.smartworkout.domain.TrackPoint

/** De la incet la repede. */
val SPEED_COLORS = listOf(0xFF3B6FE0, 0xFF14A38B, 0xFFE0A100, 0xFFE2571E, 0xFFC81E4A).map { it.toInt() }

/**
 * Traseul pe harta OpenStreetMap.
 *
 * @param follow true in timpul antrenamentului: harta ramane pe pozitia curenta;
 *   false la istoric: se arata tot traseul, colorat dupa viteza.
 */
@Composable
fun TrackMap(segments: List<List<TrackPoint>>, here: TrackPoint?, follow: Boolean, avgKmh: Double, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(if (follow) 17.0 else 14.0)
        }
    }
    DisposableEffect(map) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }
    AndroidView(factory = { map }, modifier = modifier) { view ->
        view.overlays.clear()
        view.overlays.add(CopyrightOverlay(context))
        for (s in segments) {
            val good = s.filter { it.accuracyM <= 25 }
            if (good.size < 2) continue
            if (follow) view.overlays.add(line(view, good, SPEED_COLORS[3]))
            else colored(good, avgKmh).forEach { (points, color) -> view.overlays.add(line(view, points, color)) }
        }
        if (follow) {
            here?.let {
                val at = GeoPoint(it.lat, it.lon)
                // Un segment de lungime zero cu capete rotunde se deseneaza ca un punct.
                view.overlays.add(dot(view, at))
                view.controller.setCenter(at)
            }
        } else {
            val all = segments.flatten().filter { it.accuracyM <= 25 }.map { GeoPoint(it.lat, it.lon) }
            if (all.size >= 2) view.post { view.zoomToBoundingBox(BoundingBox.fromGeoPoints(all), false, 80) }
        }
        view.invalidate()
    }
}

private fun line(view: MapView, points: List<TrackPoint>, color: Int) = Polyline(view).apply {
    setPoints(points.map { GeoPoint(it.lat, it.lon) })
    style(color, 12f)
}

private fun dot(view: MapView, at: GeoPoint) = Polyline(view).apply {
    setPoints(listOf(at, GeoPoint(at.latitude + 1e-6, at.longitude)))
    style(SPEED_COLORS[0], 36f)
}

private fun Polyline.style(color: Int, width: Float) {
    outlinePaint.color = color
    outlinePaint.strokeWidth = width
    outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
    outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
    infoWindow = null
}

/** Imparte traseul in bucati de aceeasi culoare, dupa viteza netezita fata de medie. */
private fun colored(points: List<TrackPoint>, avgKmh: Double): List<Pair<List<TrackPoint>, Int>> {
    val out = mutableListOf<Pair<MutableList<TrackPoint>, Int>>()
    val avg = avgKmh.coerceAtLeast(3.0)
    for (i in points.indices) {
        val near = points.subList((i - 4).coerceAtLeast(0), (i + 5).coerceAtMost(points.size))
        val ratio = near.map { (it.speedMs ?: 0.0) * 3.6 }.average() / avg
        val color = SPEED_COLORS[when { ratio < 0.7 -> 0; ratio < 0.92 -> 1; ratio < 1.08 -> 2; ratio < 1.3 -> 3; else -> 4 }]
        val last = out.lastOrNull()
        if (last == null || last.second != color) {
            // Bucata noua incepe din ultimul punct al celei vechi, ca linia sa nu se rupa.
            out += (last?.first?.lastOrNull()?.let { mutableListOf(it) } ?: mutableListOf()) to color
        }
        out.last().first += points[i]
    }
    return out.filter { it.first.size >= 2 }
}
