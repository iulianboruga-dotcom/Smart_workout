package ro.iulian.smartworkout.data

import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.domain.MotionSample
import ro.iulian.smartworkout.domain.TrackAccumulator
import ro.iulian.smartworkout.domain.TrackPoint
import ro.iulian.smartworkout.domain.TrackStats
import ro.iulian.smartworkout.domain.WorkoutSet
import java.io.File
import java.util.Locale
import java.util.Properties

data class WorkoutMeta(
    val id: String,
    val startMs: Long,
    /** null cat timp antrenamentul e in curs sau a fost intrerupt. */
    val endMs: Long?,
    val stats: TrackStats
)

data class Workout(val meta: WorkoutMeta, val segments: List<List<TrackPoint>>, val sets: List<WorkoutSet>)

/**
 * Antrenamentele, cate un folder fiecare:
 *
 * - `meta.properties` — inceput, sfarsit si totalurile, ca lista sa se deschida repede;
 * - `track.csv` — pozitiile, scrise pe masura ce vin; un rand `---` desparte bucatile;
 * - `sets.csv` — seriile, cu numarul gasit de telefon si cel confirmat;
 * - `senzori-<n>-<exercitiu>.csv` — citirile brute ale fiecarei serii, pentru reglat numararea.
 *
 * Totul se scrie imediat, prin adaugare: daca telefonul se stinge, se pierde cel
 * mult ultima secunda. Nu depinde de Android, deci se testeaza direct.
 */
class WorkoutStore(private val root: File) {

    fun dir(id: String) = File(root, id)

    fun create(startMs: Long): String {
        val id = "a$startMs"
        dir(id).mkdirs()
        saveMeta(WorkoutMeta(id, startMs, null, TrackStats()))
        return id
    }

    fun list(): List<WorkoutMeta> = (root.listFiles { f -> f.isDirectory } ?: emptyArray())
        .mapNotNull { readMeta(it.name) }
        .sortedByDescending { it.startMs }

    fun unfinished(): WorkoutMeta? = list().firstOrNull { it.endMs == null }

    fun load(id: String): Workout? {
        val meta = readMeta(id) ?: return null
        return Workout(meta, readTrack(id), readSets(id))
    }

    fun delete(id: String) = dir(id).deleteRecursively()

    /** Inchide antrenamentul; totalurile se recalculeaza din pozitiile salvate. */
    fun finish(id: String, endMs: Long) {
        val meta = readMeta(id) ?: return
        saveMeta(meta.copy(endMs = endMs, stats = TrackAccumulator.statsOf(readTrack(id))))
    }

    /** Ultimul semn de viata: sfarsitul potrivit pentru un antrenament intrerupt. */
    fun lastActivityMs(id: String): Long {
        val start = readMeta(id)?.startMs ?: 0
        val point = readTrack(id).lastOrNull { it.isNotEmpty() }?.last()?.timeMs ?: start
        val set = readSets(id).lastOrNull()?.endMs ?: start
        return maxOf(start, point, set)
    }

    // -------------------------------------------------------------- pozitii

    fun appendPoint(id: String, p: TrackPoint) = File(dir(id), TRACK).appendText(
        listOf(
            p.timeMs.toString(), num(p.lat, 7), num(p.lon, 7), num(p.accuracyM, 1),
            p.speedMs?.let { num(it, 2) } ?: "", p.gpsAltM?.let { num(it, 1) } ?: "", p.baroAltM?.let { num(it, 1) } ?: ""
        ).joinToString(",") + "\n"
    )

    fun appendBreak(id: String) = File(dir(id), TRACK).appendText("$BREAK\n")

    fun readTrack(id: String): List<List<TrackPoint>> {
        val file = File(dir(id), TRACK)
        if (!file.exists()) return emptyList()
        val out = mutableListOf(mutableListOf<TrackPoint>())
        file.forEachLine { line ->
            if (line == BREAK) out += mutableListOf<TrackPoint>() else parsePoint(line)?.let { out.last() += it }
        }
        return out.filter { it.isNotEmpty() }
    }

    /** Un rand taiat la jumatate (telefon stins in timpul scrierii) se sare. */
    private fun parsePoint(line: String): TrackPoint? {
        val c = line.split(',')
        if (c.size != 7) return null
        return TrackPoint(
            c[0].toLongOrNull() ?: return null, c[1].toDoubleOrNull() ?: return null, c[2].toDoubleOrNull() ?: return null,
            c[3].toDoubleOrNull() ?: return null, c[4].toDoubleOrNull(), c[5].toDoubleOrNull(), c[6].toDoubleOrNull()
        )
    }

    // ---------------------------------------------------------------- serii

    fun appendSet(id: String, s: WorkoutSet) {
        val clean = s.name.replace(Regex("[,\\r\\n]"), " ").trim()
        File(dir(id), SETS).appendText("${s.exercise.name},$clean,${s.startMs},${s.endMs},${s.detected ?: ""},${s.count}\n")
    }

    fun readSets(id: String): List<WorkoutSet> {
        val file = File(dir(id), SETS)
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { line ->
            val c = line.split(',')
            if (c.size != 6) return@mapNotNull null
            WorkoutSet(
                Exercise.of(c[0]), c[1], c[2].toLongOrNull() ?: return@mapNotNull null,
                c[3].toLongOrNull() ?: return@mapNotNull null, c[4].toIntOrNull(), c[5].toIntOrNull() ?: return@mapNotNull null
            )
        }
    }

    fun saveMotion(id: String, setNumber: Int, exercise: Exercise, samples: List<MotionSample>) {
        File(dir(id), "senzori-$setNumber-${exercise.name}.csv").bufferedWriter().use { w ->
            w.write("t_s,ax,ay,az,gx,gy,gz\n")
            samples.forEach { m ->
                w.write(String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f,%.4f,%.4f,%.4f\n", m.tS, m.ax, m.ay, m.az, m.gx, m.gy, m.gz))
            }
        }
    }

    // ----------------------------------------------------------------- meta

    private fun saveMeta(m: WorkoutMeta) {
        val p = Properties()
        p["start"] = m.startMs.toString()
        m.endMs?.let { p["end"] = it.toString() }
        p["distance"] = m.stats.distanceM.toString()
        p["moving"] = m.stats.movingMs.toString()
        p["max"] = m.stats.maxKmh.toString()
        p["ascent"] = m.stats.ascentM.toString()
        val tmp = File(dir(m.id), "$META.tmp")
        tmp.outputStream().use { p.store(it, null) }
        val target = File(dir(m.id), META)
        if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
    }

    private fun readMeta(id: String): WorkoutMeta? {
        val file = File(dir(id), META)
        if (!file.exists()) return null
        val p = Properties().apply { file.inputStream().use { load(it) } }
        fun d(k: String) = p.getProperty(k)?.toDoubleOrNull() ?: 0.0
        return WorkoutMeta(
            id, p.getProperty("start")?.toLongOrNull() ?: return null, p.getProperty("end")?.toLongOrNull(),
            TrackStats(d("distance"), p.getProperty("moving")?.toLongOrNull() ?: 0, d("max"), d("ascent"))
        )
    }

    private fun num(v: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", v)

    private companion object {
        const val TRACK = "track.csv"
        const val SETS = "sets.csv"
        const val META = "meta.properties"
        const val BREAK = "---"
    }
}
