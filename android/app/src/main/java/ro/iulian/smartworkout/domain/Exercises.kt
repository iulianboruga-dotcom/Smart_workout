package ro.iulian.smartworkout.domain

import kotlin.math.abs

enum class Exercise(val label: String, val unit: String) {
    PULL_UPS("Tracțiuni", "rep."),
    LEG_RAISES("Picioare la bară", "rep."),
    PUSH_UPS("Flotări", "rep."),
    HANDSTAND("Mers în mâini", "s"),
    OTHER("Alt exercițiu", "rep.");
    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: OTHER }
}

/** O serie. [detected] e ce a numarat telefonul, [count] ce a confirmat omul. */
data class WorkoutSet(
    val exercise: Exercise,
    val name: String,
    val startMs: Long,
    val endMs: Long,
    val detected: Int?,
    val count: Int
)

/**
 * Numara repetarile dintr-o serie, cu telefonul in buzunar.
 *
 * O repetare inseamna corpul in sus si in jos o data, deci viteza verticala
 * trece printr-un varf pozitiv si unul negativ. Se numara aceste perechi:
 *
 *  1. acceleratia verticala se netezeste, ca pasii si tremurul sa dispara;
 *  2. se integreaza in viteza, iar deriva lenta se scade;
 *  3. un varf conteaza numai daca are inaltime destula, si in absolut, si fata
 *     de celelalte repetari ale seriei;
 *  4. se ignora momentele in care telefonul e scos sau pus in buzunar: atunci
 *     pozitia lui e alta decat in restul seriei.
 */
object RepCounter {

    data class Params(
        val smoothS: Double,
        val driftS: Double,
        /** Diferenta minima intre varful de urcare si cel de coborare, m/s. */
        val minSwing: Double,
        val minRepS: Double
    )

    val PULL_UPS = Params(smoothS = 0.36, driftS = 5.0, minSwing = 0.50, minRepS = 0.9)
    val PUSH_UPS = Params(smoothS = 0.24, driftS = 3.5, minSwing = 0.22, minRepS = 0.55)

    fun paramsFor(e: Exercise): Params? = when (e) {
        Exercise.PULL_UPS -> PULL_UPS
        Exercise.PUSH_UPS -> PUSH_UPS
        else -> null
    }

    /** Momentele repetarilor, in secunde de la inceputul seriei. */
    fun reps(samples: List<MotionSample>, p: Params): List<Double> {
        val sig = Motion.prepare(samples)
        if (sig.size < MotionSignal.RATE_HZ * 2) return emptyList()
        val dt = 1 / MotionSignal.RATE_HZ
        val steady = steadyMask(sig.up)
        // Doua medii la rand: atenueaza mult mai bine pasii decat una singura.
        val acc = Motion.centeredMean(
            Motion.centeredMean(DoubleArray(sig.size) { if (steady[it]) sig.vertical[it] else 0.0 }, p.smoothS), p.smoothS
        )
        val v = DoubleArray(sig.size)
        for (i in 1 until sig.size) v[i] = v[i - 1] + acc[i] * dt
        val drift = Motion.centeredMean(Motion.centeredMean(v, p.driftS), p.driftS / 2)
        for (i in v.indices) v[i] -= drift[i]

        val extrema = extrema(v, p.minSwing * 0.6)
        // Perechi varf + vale consecutive = o repetare candidata.
        data class Cand(val at: Int, val swing: Double, val spread: Int)
        fun pairs(firstPositive: Boolean): List<Cand> {
            val out = mutableListOf<Cand>()
            var i = 0
            while (i < extrema.size - 1) {
                val a = extrema[i]
                val b = extrema[i + 1]
                if ((v[a] > v[b]) == firstPositive) {
                    // Si urcarea, si coborarea trebuie sa fie reale: saltul de pe bara e doar coborare.
                    val bothWays = minOf(abs(v[a]), abs(v[b])) >= p.minSwing * 0.4 && v[a] * v[b] < 0
                    if (steady[a] && steady[b] && bothWays) out += Cand((a + b) / 2, abs(v[a] - v[b]), b - a)
                    i += 2
                } else i++
            }
            return out
        }
        // Tractiunea incepe in sus, flotarea in jos.
        val cands = pairs(firstPositive = p === PULL_UPS).filter { it.swing >= p.minSwing }
        if (cands.isEmpty()) return emptyList()
        val typical = cands.map { it.swing }.sorted().let { it[it.size / 2] }
        val typicalSpread = cands.map { it.spread }.sorted().let { it[it.size / 2] }
        val kept = mutableListOf<Cand>()
        for (c in cands) {
            if (c.swing < typical * 0.45) continue
            // Slaba si foarte lenta: corpul care se aseaza intr-o pauza, nu o repetare.
            // Gasita pe o serie reala: 20 de flotari cu o pauza dupa a 13-a ieseau 21.
            if (c.swing < typical * 0.65 && c.spread > typicalSpread * 3) continue
            val last = kept.lastOrNull()
            if (last != null && (c.at - last.at) * dt < p.minRepS) {
                if (c.swing > last.swing) kept[kept.lastIndex] = c
                continue
            }
            kept += c
        }
        return kept.map { it.at * dt }
    }

    /** Varfuri si vai alternante, cu diferenta de cel putin [minSwing] intre ele. */
    private fun extrema(v: DoubleArray, minSwing: Double): List<Int> {
        val out = mutableListOf<Int>()
        var hi = 0
        var lo = 0
        var dir = 0
        for (i in v.indices) {
            if (v[i] > v[hi]) hi = i
            if (v[i] < v[lo]) lo = i
            if (dir >= 0 && v[hi] - v[i] >= minSwing) {
                out += hi; dir = -1; lo = i
            } else if (dir <= 0 && v[i] - v[lo] >= minSwing) {
                out += lo; dir = 1; hi = i
            }
        }
        if (dir > 0) out += hi else if (dir < 0) out += lo
        return out
    }

    /**
     * Unde telefonul sta ca in restul seriei. Directia tipica e media celor mai
     * asemanatoare momente; peste [MAX_TILT_DEG] fata de ea, omul umbla la telefon
     * sau se aseaza in pozitie.
     */
    private fun steadyMask(up: List<Vec3>): BooleanArray {
        val step = 10
        val probe = up.indices.step(step).map { up[it] }
        val center = probe.maxByOrNull { c -> probe.count { it.dot(c) > 0.906 } } ?: return BooleanArray(up.size) { true }
        val near = probe.filter { it.dot(center) > 0.906 }
        val ref = Vec3(near.sumOf { it.x }, near.sumOf { it.y }, near.sumOf { it.z }).unit()
        val raw = BooleanArray(up.size) { up[it].angleDeg(ref) <= MAX_TILT_DEG }
        val margin = (MARGIN_S * MotionSignal.RATE_HZ).toInt()
        val bad = IntArray(up.size + 1)
        for (i in up.indices) bad[i + 1] = bad[i] + if (raw[i]) 0 else 1
        return BooleanArray(up.size) { i ->
            bad[(i + margin + 1).coerceAtMost(up.size)] - bad[(i - margin).coerceAtLeast(0)] == 0
        }
    }

    private const val MAX_TILT_DEG = 45.0
    private const val MARGIN_S = 0.3
}

/**
 * Ridicarea picioarelor din atarnat. Telefonul sta pe coapsa, deci se vede direct
 * unghiul ei: jos, atarnat; sus, trecut de orizontala. O repetare = sus si inapoi jos.
 *
 * Pragurile sunt alese pe miscari simulate; de verificat pe serii reale.
 */
object LegRaiseCounter {

    /** Prima secunda a seriei trebuie sa fie cu coapsa in jos: in picioare sau atarnat. */
    fun count(samples: List<MotionSample>): Int {
        val sig = Motion.prepare(samples)
        val rate = MotionSignal.RATE_HZ
        if (sig.size < rate * 2) return 0
        val head = sig.up.take(rate.toInt())
        val ref = Vec3(head.sumOf { it.x }, head.sumOf { it.y }, head.sumOf { it.z }).unit()
        var reps = 0
        var raisedAt = -1
        for (i in sig.up.indices) {
            val angle = sig.up[i].angleDeg(ref)
            if (raisedAt < 0 && angle >= UP_DEG) raisedAt = i
            else if (raisedAt >= 0 && angle <= DOWN_DEG) {
                // Mai lung de atat e telefonul scos din buzunar, nu o repetare.
                if ((i - raisedAt) / rate in MIN_S..MAX_S) reps++
                raisedAt = -1
            }
        }
        return reps
    }

    private const val UP_DEG = 70.0
    private const val DOWN_DEG = 40.0
    private const val MIN_S = 0.25
    private const val MAX_S = 6.0
}

/** Statul si mersul in maini: gravitatia se intoarce invers fata de cum statea omul in picioare. */
object HandstandDetector {

    data class Result(val totalS: Double, val longestS: Double, val attempts: Int)

    /** Prima secunda a seriei trebuie sa fie in picioare, nemiscat: ea da directia de referinta. */
    fun analyze(samples: List<MotionSample>): Result {
        val sig = Motion.prepare(samples)
        val rate = MotionSignal.RATE_HZ
        if (sig.size < rate * 2) return Result(0.0, 0.0, 0)
        val head = sig.up.take(rate.toInt())
        val ref = Vec3(head.sumOf { it.x }, head.sumOf { it.y }, head.sumOf { it.z }).unit()
        val runs = mutableListOf<IntRange>()
        var start = -1
        for (i in 0..sig.size) {
            // Histerezis: intra la 125 de grade, iese sub 105.
            val angle = if (i < sig.size) sig.up[i].angleDeg(ref) else 0.0
            if (start < 0 && angle >= 125) start = i
            else if (start >= 0 && angle < 105) { runs += start until i; start = -1 }
        }
        val real = runs.map { it.count() / rate }.filter { it >= MIN_S }
        return Result(real.sum(), real.maxOrNull() ?: 0.0, real.size)
    }

    private const val MIN_S = 0.8
}
