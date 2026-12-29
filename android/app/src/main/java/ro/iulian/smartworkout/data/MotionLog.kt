package ro.iulian.smartworkout.data

import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Fisierul `senzori-continuu.csv`: `t_ms` (UTC, aceeasi ora ca in track.csv si
 * sets.csv), acceleratia in m/s² si rotatia in rad/s. ~10 MB pe ora.
 *
 * Se scrie prin adaugare, deci un antrenament intrerupt continua in acelasi fisier.
 * O eroare de scriere (memorie plina) opreste doar jurnalul, nu antrenamentul.
 */
class MotionLog(file: File) {

    private val writer = FileOutputStream(file, true).writer(Charsets.UTF_8).buffered(1 shl 16)
    private var lastMs = 0L
    private var sinceFlush = 0
    private var failed = false

    init {
        // Randul gol de la reluare inchide un eventual rand taiat la oprirea fortata.
        writer.write(if (file.length() == 0L) "$HEADER\n" else "\n")
    }

    /** Android poate trimite mai des decat s-a cerut; se pastreaza cel mult ~55 pe secunda. */
    fun add(tMs: Long, ax: Float, ay: Float, az: Float, gx: Float, gy: Float, gz: Float) {
        if (failed || tMs - lastMs < MIN_GAP_MS) return
        lastMs = tMs
        try {
            writer.write(String.format(Locale.ROOT, "%d,%.2f,%.2f,%.2f,%.3f,%.3f,%.3f\n", tMs, ax, ay, az, gx, gy, gz))
            if (++sinceFlush >= FLUSH_EVERY) { sinceFlush = 0; writer.flush() }
        } catch (e: java.io.IOException) {
            failed = true
        }
    }

    fun close() { runCatching { writer.close() } }

    companion object {
        const val FILE = "senzori-continuu.csv"
        const val HEADER = "t_ms,ax,ay,az,gx,gy,gz"
        private const val MIN_GAP_MS = 18
        private const val FLUSH_EVERY = 250
    }
}
