package ro.iulian.smartworkout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.iulian.smartworkout.domain.TrackAccumulator
import ro.iulian.smartworkout.domain.TrackPoint
import java.util.Random

class TrackTest {
    private val mPerDeg = 111_195.0

    private fun run(speed: Double, seconds: Int, noise: Double = 0.0, seed: Long = 1, startS: Int = 0, startM: Double = 0.0, baro: (Int) -> Double? = { null }): List<TrackPoint> {
        val r = Random(seed)
        return (0..seconds).map { i ->
            TrackPoint(
                (startS + i) * 1000L, 28.4 + (startM + speed * i + r.nextGaussian() * noise) / mPerDeg,
                -16.5 + r.nextGaussian() * noise / (mPerDeg * 0.88), 6.0,
                (speed + r.nextGaussian() * 0.1).coerceAtLeast(0.0), null, baro(i)
            )
        }
    }

    @Test fun steadyRun_distanceSpeedSplits() {
        val s = TrackAccumulator.statsOf(listOf(run(3.0, 900)))
        assertEquals(2700.0, s.distanceM, 10.0)
        assertEquals(10.8, s.avgKmh, 0.1)
        assertEquals(2, s.splits.size)
        s.splits.forEach { assertEquals(10.8, it.kmh, 0.15) }
    }

    @Test fun noisyRun_staysClose() {
        val s = TrackAccumulator.statsOf(listOf(run(3.0, 1000, noise = 0.6)))
        assertEquals(3000.0, s.distanceM, 150.0)
        assertTrue(s.maxKmh < 13.0)
    }

    @Test fun standingStill_addsNothing() {
        val s = TrackAccumulator.statsOf(listOf(run(0.0, 1800, noise = 3.0)))
        assertEquals(0.0, s.distanceM, 1.0)
        assertEquals(0.0, s.avgKmh, 0.0)
    }

    @Test fun stopDoesNotLowerAverage() {
        val pts = run(3.0, 300) + run(0.0, 600, noise = 2.0, startS = 301, startM = 900.0) + run(3.0, 300, startS = 902, startM = 900.0)
        val s = TrackAccumulator.statsOf(listOf(pts))
        assertEquals(10.8, s.avgKmh, 0.3)
        assertEquals(1800.0, s.distanceM, 25.0)
    }

    @Test fun jumpAndBadAccuracyIgnored() {
        val pts = run(3.0, 200).toMutableList()
        pts[100] = pts[100].copy(lat = pts[100].lat + 0.01)
        pts[150] = pts[150].copy(accuracyM = 80.0, lon = pts[150].lon + 0.01)
        assertEquals(600.0, TrackAccumulator.statsOf(listOf(pts)).distanceM, 6.0)
    }

    @Test fun gapBetweenSegmentsNotCounted() {
        val s = TrackAccumulator.statsOf(listOf(run(3.0, 100), run(3.0, 100, startS = 200, startM = 2000.0)))
        assertEquals(600.0, s.distanceM, 8.0)
    }

    @Test fun ascentFromBarometer() {
        val r = Random(4)
        val hill = TrackAccumulator.statsOf(listOf(run(3.0, 600, baro = { (if (it < 300) it * 0.2 else 60 - (it - 300) * 0.2) + r.nextGaussian() * 0.3 })))
        assertEquals(60.0, hill.ascentM, 6.0)
        val flat = TrackAccumulator.statsOf(listOf(run(3.0, 1800, baro = { 100 + r.nextGaussian() * 0.4 })))
        assertEquals(0.0, flat.ascentM, 2.0)
        // Zgomotul masurat pe o alergare reala, cu telefonul in buzunar: ~2,4 m.
        val pocket = TrackAccumulator.statsOf(listOf(run(3.0, 1800, baro = { 100 + r.nextGaussian() * 2.4 })))
        assertEquals(0.0, pocket.ascentM, 5.0)
    }
}
