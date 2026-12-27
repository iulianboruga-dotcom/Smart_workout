package ro.iulian.smartworkout.data

import ro.iulian.smartworkout.domain.TrackAccumulator
import ro.iulian.smartworkout.domain.TrackPoint
import java.time.Instant
import java.util.Locale

/** Traseul ca GPX 1.1, pentru Komoot, gpx.studio, Google Earth. Preluat din TahoApp. */
object Gpx {
    fun build(name: String, segments: List<List<TrackPoint>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Smart Workout\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<trk><name>").append(escape(name)).append("</name>\n")
        for (s in segments) {
            val good = s.filter { it.accuracyM <= TrackAccumulator.MAX_ACCURACY_M }
            if (good.isEmpty()) continue
            append("<trkseg>\n")
            for (p in good) {
                append(String.format(Locale.ROOT, "<trkpt lat=\"%.6f\" lon=\"%.6f\">", p.lat, p.lon))
                (p.baroAltM ?: p.gpsAltM)?.let { append(String.format(Locale.ROOT, "<ele>%.1f</ele>", it)) }
                append("<time>").append(Instant.ofEpochMilli(p.timeMs)).append("</time></trkpt>\n")
            }
            append("</trkseg>\n")
        }
        append("</trk>\n</gpx>\n")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
