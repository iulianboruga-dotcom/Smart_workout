package ro.iulian.smartworkout

import ro.iulian.smartworkout.domain.MotionSample
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Simulator simplu al telefonului din buzunarul din fata.
 *
 * Se descrie miscarea coapsei: inaltimea (m) si inclinarea ei (grade, 0 = in
 * picioare, 90 = culcat, 180 = in maini). Din ele rezulta ce ar citi senzorii,
 * inclusiv orientarea oarecare a telefonului si zgomotul. Nu inlocuieste
 * inregistrarile reale; prinde doar greselile de logica.
 */
class PocketSim(seed: Long = 1, private val mountDeg: Double = 25.0) {
    private val rnd = Random(seed)
    private val height = mutableListOf<Double>()
    private val tilt = mutableListOf<Double>()
    private var h = 0.0
    private var a = 0.0
    private val hz = 100

    private fun ease(k: Double) = (1 - cos(PI * k)) / 2

    fun hold(s: Double) = apply { repeat((s * hz).toInt()) { height += h; tilt += a } }

    fun move(s: Double, toH: Double = h, toTilt: Double = a) = apply {
        val h0 = h; val a0 = a; val n = (s * hz).toInt()
        for (i in 1..n) { val k = ease(i / n.toDouble()); height += h0 + (toH - h0) * k; tilt += a0 + (toTilt - a0) * k }
        h = toH; a = toTilt
    }

    /** Mers sau alergare: corpul salta la fiecare pas, coapsa se leagana la jumatate de ritm. */
    fun steps(s: Double, stepHz: Double, bounce: Double, swing: Double) = apply {
        val n = (s * hz).toInt()
        for (i in 0 until n) {
            val t = i / hz.toDouble()
            height += h + bounce * (1 - cos(2 * PI * stepHz * t)) / 2
            tilt += a + swing * sin(PI * stepHz * t)
        }
    }

    fun pullUps(n: Int, up: Double = 0.9, down: Double = 1.1, top: Double = 0.2, bottom: Double = 0.4, rom: Double = 0.5, swing: Double = 6.0) = apply {
        repeat(n) { move(up, toH = h + rom, toTilt = a + swing); hold(top); move(down, toH = h - rom, toTilt = a - swing); hold(bottom) }
    }

    fun pushUps(n: Int, down: Double = 0.6, up: Double = 0.6, pause: Double = 0.15, rom: Double = 0.16, tiltBy: Double = 11.0) = apply {
        repeat(n) { move(down, toH = h - rom, toTilt = a + tiltBy); hold(pause / 2); move(up, toH = h + rom, toTilt = a - tiltBy); hold(pause) }
    }

    fun samples(accNoise: Double = 0.25, gyroNoise: Double = 0.03): List<MotionSample> {
        val m = mountDeg * PI / 180
        // Netezire scurta: corpul nu schimba acceleratia instantaneu.
        fun smooth(x: List<Double>) = List(x.size) { i ->
            val lo = (i - 6).coerceAtLeast(0); val hi = (i + 6).coerceAtMost(x.size - 1)
            var sum = 0.0; for (j in lo..hi) sum += x[j]; sum / (hi - lo + 1)
        }
        val hs = smooth(smooth(height)); val ts = smooth(smooth(tilt)).map { it * PI / 180 }
        val bias = List(3) { rnd.nextGaussian() * 0.01 }
        return (1 until hs.size - 1).map { i ->
            val acc = (hs[i + 1] - 2 * hs[i] + hs[i - 1]) * hz * hz + 9.80665
            val w = (ts[i + 1] - ts[i - 1]) * hz / 2
            // Verticala vazuta din coapsa, rotita in jurul axei x a coapsei...
            val y = cos(ts[i]) * acc; val z = sin(ts[i]) * acc
            // ...apoi asezarea oarecare a telefonului in buzunar, rotire in jurul lui z.
            val ax = -sin(m) * y; val ay = cos(m) * y
            val gx = -w * cos(m); val gy = -w * sin(m)
            fun na() = rnd.nextGaussian() * accNoise
            fun ng(k: Int) = rnd.nextGaussian() * gyroNoise + bias[k]
            MotionSample(i / hz.toDouble(), ax + na(), ay + na(), z + na(), gx + ng(0), gy + ng(1), ng(2))
        }
    }
}
