package ro.iulian.smartworkout.domain

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt

/** O citire: acceleratie (m/s², cu gravitatie) si rotatie (rad/s), pe axele telefonului. */
data class MotionSample(
    val tS: Double,
    val ax: Double, val ay: Double, val az: Double,
    val gx: Double, val gy: Double, val gz: Double
)

data class Vec3(val x: Double, val y: Double, val z: Double) {
    val norm: Double get() = sqrt(x * x + y * y + z * z)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun unit(): Vec3 { val n = norm; return if (n < 1e-9) Vec3(0.0, 0.0, 1.0) else Vec3(x / n, y / n, z / n) }
    fun angleDeg(o: Vec3): Double = acos((dot(o) / (norm * o.norm).coerceAtLeast(1e-9)).coerceIn(-1.0, 1.0)) * 180 / PI
}

/** Semnalul unei serii la pas constant: directia „in sus” si acceleratia verticala. */
class MotionSignal(val up: List<Vec3>, val vertical: DoubleArray) {
    val size: Int get() = vertical.size
    val durationS: Double get() = size / RATE_HZ
    companion object { const val RATE_HZ = 50.0 }
}

object Motion {

    const val G = 9.80665
    /** Cat de repede corecteaza accelerometrul directia tinuta de giroscop. */
    private const val GRAVITY_TAU_S = 3.0

    /**
     * Aduce citirile la 50 Hz si separa gravitatia de miscare.
     *
     * Telefonul sta oricum in buzunar, deci axele lui nu spun nimic. Directia
     * verticalei se tine cu giroscopul (rapid, dar aluneca) si se corecteaza lent
     * cu accelerometrul (stabil, dar tulburat de miscare).
     */
    fun prepare(samples: List<MotionSample>): MotionSignal {
        if (samples.size < 2) return MotionSignal(emptyList(), DoubleArray(0))
        val s = resample(samples)
        val dt = 1 / MotionSignal.RATE_HZ
        val head = s.take(25)
        var g = Vec3(head.sumOf { it.ax } / head.size, head.sumOf { it.ay } / head.size, head.sumOf { it.az } / head.size).unit()
        val up = ArrayList<Vec3>(s.size)
        val vertical = DoubleArray(s.size)
        for ((i, m) in s.withIndex()) {
            // Un vector fix in lume se roteste invers fata de telefon: g' = g - w x g
            val cx = m.gy * g.z - m.gz * g.y
            val cy = m.gz * g.x - m.gx * g.z
            val cz = m.gx * g.y - m.gy * g.x
            g = Vec3(g.x - cx * dt, g.y - cy * dt, g.z - cz * dt)
            val a = Vec3(m.ax, m.ay, m.az)
            val n = a.norm
            if (n > 0.5 * G && n < 1.5 * G) {
                val k = dt / GRAVITY_TAU_S
                g = Vec3(g.x + k * (a.x / n - g.x), g.y + k * (a.y / n - g.y), g.z + k * (a.z / n - g.z))
            }
            g = g.unit()
            up += g
            vertical[i] = a.dot(g) - G
        }
        return MotionSignal(up, vertical)
    }

    private fun resample(src: List<MotionSample>): List<MotionSample> {
        val t0 = src.first().tS
        val n = ((src.last().tS - t0) * MotionSignal.RATE_HZ).toInt() + 1
        val out = ArrayList<MotionSample>(n)
        var j = 0
        for (i in 0 until n) {
            val t = t0 + i / MotionSignal.RATE_HZ
            while (j < src.size - 2 && src[j + 1].tS < t) j++
            val a = src[j]
            val b = src[j + 1]
            val span = b.tS - a.tS
            val k = if (span <= 0) 0.0 else ((t - a.tS) / span).coerceIn(0.0, 1.0)
            fun mix(x: Double, y: Double) = x + (y - x) * k
            out += MotionSample(t, mix(a.ax, b.ax), mix(a.ay, b.ay), mix(a.az, b.az), mix(a.gx, b.gx), mix(a.gy, b.gy), mix(a.gz, b.gz))
        }
        return out
    }

    /** Medie centrata pe o fereastra; nu intarzie semnalul. */
    fun centeredMean(x: DoubleArray, windowS: Double): DoubleArray {
        val half = (windowS * MotionSignal.RATE_HZ / 2).toInt().coerceAtLeast(1)
        val sum = DoubleArray(x.size + 1)
        for (i in x.indices) sum[i + 1] = sum[i] + x[i]
        return DoubleArray(x.size) { i ->
            val a = (i - half).coerceAtLeast(0)
            val b = (i + half + 1).coerceAtMost(x.size)
            (sum[b] - sum[a]) / (b - a)
        }
    }
}
