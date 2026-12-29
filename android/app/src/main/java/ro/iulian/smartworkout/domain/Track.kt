package ro.iulian.smartworkout.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** O pozitie GPS. [baroAltM] vine din barometru, mult mai stabil decat altitudinea GPS. */
data class TrackPoint(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    /** Viteza Doppler raportata de receptor; null daca lipseste. */
    val speedMs: Double?,
    val gpsAltM: Double?,
    val baroAltM: Double?
)

/** Un kilometru incheiat. */
data class Split(val km: Int, val movingMs: Long) {
    val kmh: Double get() = if (movingMs > 0) 3_600_000.0 / movingMs else 0.0
}

data class TrackStats(
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    val maxKmh: Double = 0.0,
    val ascentM: Double = 0.0,
    val splits: List<Split> = emptyList()
) {
    /** Viteza medie in miscare: opririle si seriile de exercitii nu o strica. */
    val avgKmh: Double get() = if (movingMs > 0) distanceM / (movingMs / 1000.0) * 3.6 else 0.0
}

object Geo {
    private const val EARTH_M = 6_371_008.8

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_M * asin(min(1.0, sqrt(h)))
    }
}

/**
 * Statisticile unui traseu, adunate pozitie cu pozitie.
 *
 * Pe loc, GPS-ul „se plimba” cativa metri la fiecare citire. Ca zgomotul sa nu
 * se adune ca distanta, o bucata se socoteste numai daca:
 *  - ambele capete au precizie buna;
 *  - viteza e peste [MIN_MOVING_MS];
 *  - s-a iesit din zona de incertitudine a ultimei pozitii retinute;
 *  - nu e un salt imposibil pentru un alergator.
 *
 * Timpul in miscare creste odata cu distanta: aceleasi reguli, deci si viteza
 * medie ramane corecta.
 */
class TrackAccumulator {

    private var anchor: TrackPoint? = null
    private var distance = 0.0
    private var moving = 0L
    private var max = 0.0
    private var ascent = 0.0
    private val splits = mutableListOf<Split>()
    private var splitStartMs = 0L
    private val recentSpeeds = ArrayDeque<Double>()

    private var altBase: Double? = null
    private val recentAlts = ArrayDeque<Double>()

    /** Incepe o bucata noua: dupa pauza sau serie, fara linie dreapta peste gol. */
    fun breakSegment() {
        anchor = null
        recentSpeeds.clear()
    }

    /** @return true daca pozitia a contat la distanta */
    fun add(p: TrackPoint): Boolean {
        if (p.accuracyM > MAX_ACCURACY_M) return false
        val a = anchor
        if (a == null) {
            anchor = p
            return false
        }
        val dt = p.timeMs - a.timeMs
        if (dt <= 0) return false
        if (dt > MAX_GAP_MS) {
            anchor = p
            recentSpeeds.clear()
            return false
        }
        val d = Geo.distanceM(a.lat, a.lon, p.lat, p.lon)
        val computed = d / (dt / 1000.0)
        if (computed > MAX_RUN_MS) return false

        val speed = p.speedMs ?: computed
        if (speed < MIN_MOVING_MS) {
            // Oprit: ancora urmareste pozitia, ca plecarea sa nu adune deriva.
            anchor = p
            recentSpeeds.clear()
            return false
        }
        // Prea aproape ca sa stim ca s-a miscat; ancora ramane, deci nu se pierde nimic.
        if (d < min(MIN_STEP_M, p.accuracyM)) return false

        addDistance(d, dt)
        anchor = p
        updateMax(speed)
        updateAscent(p)
        return true
    }

    private fun addDistance(d: Double, dt: Long) {
        val before = distance
        val movingBefore = moving
        distance += d
        moving += dt
        var next = (splits.size + 1) * 1000.0
        while (distance >= next) {
            val at = movingBefore + (dt * ((next - before) / d)).toLong()
            splits += Split(splits.size + 1, at - splitStartMs)
            splitStartMs = at
            next += 1000.0
        }
    }

    /** Maximul e mediana ultimelor 5 viteze, ca un singur salt GPS sa nu ramana record. */
    private fun updateMax(speedMs: Double) {
        recentSpeeds.addLast(speedMs)
        if (recentSpeeds.size > 5) recentSpeeds.removeFirst()
        if (recentSpeeds.size == 5) {
            val median = recentSpeeds.sorted()[2] * 3.6
            if (median > max) max = median
        }
    }

    /** Urcarea se numara doar peste un prag, altfel zgomotul ar aduna sute de metri. */
    private fun updateAscent(p: TrackPoint) {
        val baro = p.baroAltM != null
        val raw = p.baroAltM ?: p.gpsAltM ?: return
        recentAlts.addLast(raw)
        if (recentAlts.size > ALT_WINDOW) recentAlts.removeFirst()
        if (recentAlts.size < ALT_WINDOW) return
        val smooth = recentAlts.sorted()[ALT_WINDOW / 2]
        val base = altBase
        val step = if (baro) 4.0 else 6.0
        when {
            base == null || smooth < base -> altBase = smooth
            smooth - base >= step -> {
                ascent += smooth - base
                altBase = smooth
            }
        }
    }

    fun stats() = TrackStats(distance, moving, max, ascent, splits.toList())

    companion object {
        const val MAX_ACCURACY_M = 25.0
        /**
         * In buzunar, in alergare, presiunea sare cu cativa metri la fiecare citire.
         * Mediana ultimelor pozitii scapa de salturi fara sa taie varful dealului.
         */
        const val ALT_WINDOW = 15
        /** 2,2 km/h — sub mersul normal. */
        const val MIN_MOVING_MS = 0.6
        const val MIN_STEP_M = 4.0
        /** 43 km/h. */
        const val MAX_RUN_MS = 12.0
        const val MAX_GAP_MS = 60_000L

        /** Bucatile de traseu, separate de pauze si serii. */
        fun statsOf(segments: List<List<TrackPoint>>): TrackStats {
            val acc = TrackAccumulator()
            segments.forEach { s -> acc.breakSegment(); s.forEach(acc::add) }
            return acc.stats()
        }
    }
}
