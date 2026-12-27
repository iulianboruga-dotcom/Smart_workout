package ro.iulian.smartworkout.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import ro.iulian.smartworkout.data.Gpx
import ro.iulian.smartworkout.data.Workout
import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.domain.WorkoutSet
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

val Lime = Color(0xFFC6F24E)
val Muted = Color(0xFF9AA69F)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lime, onPrimary = Color(0xFF1A2300),
            secondary = Color(0xFF6FD3C1), onSecondary = Color(0xFF00201B),
            background = Color(0xFF101412), onBackground = Color(0xFFE8EDE9),
            surface = Color(0xFF101412), onSurface = Color(0xFFE8EDE9),
            surfaceVariant = Color(0xFF1D2420), onSurfaceVariant = Color(0xFFC4CEC7),
            error = Color(0xFFFF8A75)
        ),
        content = content
    )
}

/** O cifra mare cu eticheta sub ea. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, big: Boolean = false) {
    Column(modifier) {
        Text(value, fontSize = if (big) 40.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, fontSize = 13.sp, color = Muted, maxLines = 1)
    }
}

private val DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM · HH:mm", Locale("ro"))

fun dateText(ms: Long): String = DATE.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    .replaceFirstChar { it.uppercase() }

fun one(v: Double): String = String.format(Locale("ro"), "%.1f", v)
fun km(m: Double): String = String.format(Locale("ro"), "%.2f", m / 1000)

fun duration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

/** „Tracțiuni 8 + 6 + 5 = 19” */
fun setSummary(sets: List<WorkoutSet>): List<String> = sets.groupBy { it.name }.map { (name, list) ->
    val unit = if (list.first().exercise == Exercise.HANDSTAND) " s" else ""
    if (list.size == 1) "$name: ${list[0].count}$unit"
    else "$name: ${list.joinToString(" + ") { it.count.toString() }} = ${list.sumOf { it.count }}$unit"
}

fun shareGpx(context: Context, w: Workout) {
    val file = shareFile(context, "alergare-${stamp(w)}.gpx")
    file.writeText(Gpx.build("Antrenament ${stamp(w)}", w.segments))
    share(context, file, "application/gpx+xml")
}

/** Tot folderul antrenamentului, cu citirile de senzori, pentru reglat numararea. */
fun shareRaw(context: Context, w: Workout, dir: File) {
    val file = shareFile(context, "antrenament-${stamp(w)}.zip")
    ZipOutputStream(file.outputStream().buffered()).use { zip ->
        dir.listFiles().orEmpty().filter { it.isFile }.forEach { f ->
            zip.putNextEntry(ZipEntry(f.name))
            f.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }
    share(context, file, "application/zip")
}

private fun stamp(w: Workout) = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm", Locale.ROOT)
    .format(Instant.ofEpochMilli(w.meta.startMs).atZone(ZoneId.systemDefault()))

private fun shareFile(context: Context, name: String) = File(File(context.cacheDir, "share").apply { mkdirs() }, name)

private fun share(context: Context, file: File, type: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, file.name))
}
