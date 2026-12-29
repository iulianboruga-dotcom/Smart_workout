package ro.iulian.smartworkout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.iulian.smartworkout.domain.HandstandDetector
import ro.iulian.smartworkout.domain.LegRaiseCounter
import ro.iulian.smartworkout.domain.RepCounter

class RepCounterTest {

    private fun pulls(sim: PocketSim) = RepCounter.reps(sim.samples(), RepCounter.PULL_UPS).size
    private fun pushes(sim: PocketSim) = RepCounter.reps(sim.samples(), RepCounter.PUSH_UPS).size

    /** Drumul la bara, prinderea, coborarea de pe bara si scoaterea telefonului. */
    private fun barSet(seed: Long, mount: Double, body: PocketSim.() -> Unit) = PocketSim(seed, mount)
        .hold(1.0).steps(4.0, 1.9, 0.04, 20.0).hold(1.5).apply(body)
        .hold(0.8).move(0.35, toH = -0.25).hold(1.0).move(0.8, toH = 0.2, toTilt = 80.0).hold(1.5)

    private fun floorSet(seed: Long, mount: Double, body: PocketSim.() -> Unit) = PocketSim(seed, mount)
        .hold(1.0).move(1.5, toH = -0.5, toTilt = 72.0).hold(1.5).apply(body)
        .hold(0.8).move(1.4, toH = 0.0, toTilt = 0.0).hold(1.0).move(0.8, toTilt = -70.0).hold(1.0)

    @Test fun pullUps_normalPace() {
        for (seed in 1L..10L) for (n in listOf(1, 3, 8, 15))
            assertEquals("seed $seed, n $n", n, pulls(barSet(seed, seed * 33.0) { pullUps(n) }))
    }

    @Test fun pullUps_slowAndFast() {
        for (seed in 1L..5L) {
            assertEquals(5, pulls(barSet(seed, 70.0) { pullUps(5, up = 1.6, down = 2.0) }))
            assertEquals(10, pulls(barSet(seed, 70.0) { pullUps(10, up = 0.6, down = 0.6, top = 0.05, bottom = 0.1) }))
        }
    }

    @Test fun pullUps_tiredWithRestsOnTheBar() {
        for (seed in 1L..5L) assertEquals(8, pulls(barSet(seed, 10.0) {
            pullUps(5); pullUps(2, up = 1.5, down = 1.0, bottom = 3.0); pullUps(1, up = 2.0, down = 0.9, rom = 0.42)
        }))
    }

    @Test fun pullUps_holdAtTheTop() {
        for (seed in 1L..5L) assertEquals(4, pulls(barSet(seed, 10.0) { pullUps(4, top = 2.5) }))
    }

    @Test fun pushUps_normalPace() {
        for (seed in 1L..10L) for (n in listOf(1, 5, 15, 30))
            assertEquals("seed $seed, n $n", n, pushes(floorSet(seed, seed * 33.0) { pushUps(n) }))
    }

    @Test fun pushUps_slowAndFast() {
        for (seed in 1L..5L) {
            assertEquals(8, pushes(floorSet(seed, 50.0) { pushUps(8, down = 1.1, up = 0.9) }))
            assertEquals(20, pushes(floorSet(seed, 50.0) { pushUps(20, down = 0.42, up = 0.42, pause = 0.05, rom = 0.13) }))
        }
    }

    @Test fun nothingToCount() {
        for (seed in 1L..5L) {
            assertEquals(0, pulls(PocketSim(seed).hold(20.0)))
            assertEquals(0, pushes(PocketSim(seed).hold(20.0)))
            assertEquals(0, pulls(PocketSim(seed).hold(1.0).steps(20.0, 1.9, 0.04, 20.0)))
            assertEquals(0, pulls(PocketSim(seed).hold(1.0).steps(20.0, 2.7, 0.09, 30.0)))
        }
    }

    @Test fun emptyInput() {
        assertEquals(0, RepCounter.reps(emptyList(), RepCounter.PULL_UPS).size)
        assertEquals(0, HandstandDetector.analyze(emptyList()).attempts)
    }

    @Test fun legRaises_kneesToToesToBar() {
        for (seed in 1L..5L) for (top in listOf(90.0, 120.0, 160.0)) for (pace in listOf(0.6, 1.4)) {
            val s = PocketSim(seed, seed * 40.0).hold(2.0).steps(2.0, 1.9, 0.04, 20.0).hold(1.0)
            repeat(8) { s.move(pace, toH = 0.15, toTilt = top); s.hold(0.2); s.move(pace, toH = 0.0, toTilt = 5.0); s.hold(0.4) }
            s.hold(1.0).move(0.8, toTilt = 100.0).hold(3.0)
            assertEquals("seed $seed, top $top, pace $pace", 8, LegRaiseCounter.count(s.samples()))
        }
    }

    @Test fun legRaises_pullUpsAndRunningDoNotCount() {
        for (seed in 1L..5L) {
            assertEquals(0, LegRaiseCounter.count(PocketSim(seed).hold(1.0).pullUps(8, swing = 25.0).samples()))
            assertEquals(0, LegRaiseCounter.count(PocketSim(seed).hold(1.0).steps(20.0, 2.7, 0.09, 35.0).samples()))
        }
    }

    @Test fun handstand_timeAndAttempts() {
        for (seed in 1L..5L) {
            val s = PocketSim(seed, seed * 40.0).hold(2.0)
                .move(1.0, toH = 0.1, toTilt = 180.0).steps(12.0, 1.5, 0.03, 8.0).move(0.8, toH = 0.0, toTilt = 0.0).hold(3.0)
                .move(1.0, toH = 0.1, toTilt = 175.0).steps(5.0, 1.5, 0.03, 8.0).move(0.8, toH = 0.0, toTilt = 0.0).hold(2.0)
            val r = HandstandDetector.analyze(s.samples())
            assertEquals(2, r.attempts)
            assertTrue("total ${r.totalS}", r.totalS in 16.0..19.0)
            assertTrue("longest ${r.longestS}", r.longestS in 11.5..13.5)
        }
    }

    @Test fun handstand_bendingOverIsNotOne() {
        val s = PocketSim(3).hold(2.0).move(1.0, toTilt = 95.0).hold(3.0).move(1.0, toTilt = 0.0).hold(2.0)
        assertEquals(0, HandstandDetector.analyze(s.samples()).attempts)
    }
}
