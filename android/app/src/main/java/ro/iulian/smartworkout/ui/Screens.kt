package ro.iulian.smartworkout.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ro.iulian.smartworkout.SmartWorkoutApp
import ro.iulian.smartworkout.data.Settings
import ro.iulian.smartworkout.data.Workout
import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.domain.TrackAccumulator
import ro.iulian.smartworkout.domain.TrackStats
import ro.iulian.smartworkout.tracking.WorkoutService
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

@Composable
fun AppRoot(onStart: () -> Unit) {
    val live by WorkoutService.live.collectAsState()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val state = live
        val id = openId
        when {
            state != null -> LiveScreen(state, onFinished = { openId = it })
            id != null -> {
                BackHandler { openId = null }
                DetailScreen(id, onBack = { openId = null })
            }
            else -> HomeScreen(onStart, onOpen = { openId = it })
        }
    }
}

// ------------------------------------------------------------------- acasa

@Composable
private fun HomeScreen(onStart: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { SmartWorkoutApp.store(context) }
    var reload by remember { mutableIntStateOf(0) }
    var workouts by remember { mutableStateOf<List<Workout>?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    LaunchedEffect(reload) {
        // Pentru lista ajung totalurile si seriile; traseele se citesc doar la deschidere.
        workouts = withContext(Dispatchers.IO) { store.list().map { Workout(it, emptyList(), store.readSets(it.id)) } }
    }
    val all = workouts.orEmpty()
    val interrupted = all.firstOrNull { it.meta.endMs == null }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Smart Workout", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { showSettings = true }) { Text("Setări") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { WeekSummary(all) }
            if (interrupted != null) item {
                Panel {
                    Text("Antrenament întrerupt", fontWeight = FontWeight.Bold)
                    Text("Aplicația s-a oprit în timpul lui. Ce s-a înregistrat e salvat.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onStart) { Text("Continuă") }
                        TextButton(onClick = {
                            store.finish(interrupted.meta.id, store.lastActivityMs(interrupted.meta.id))
                            reload++
                        }) { Text("Încheie-l") }
                    }
                }
            }
            if (workouts != null && all.isEmpty()) item {
                Text("Aici apar antrenamentele tale. Pornește primul când ieși la alergat.", color = Muted, modifier = Modifier.padding(vertical = 16.dp))
            }
            items(all.filter { it.meta.endMs != null }, key = { it.meta.id }) { w ->
                Panel(Modifier.clickable { onOpen(w.meta.id) }) {
                    Text(dateText(w.meta.startMs), color = Muted, fontSize = 14.sp)
                    Row(Modifier.padding(top = 6.dp)) {
                        Stat(km(w.meta.stats.distanceM), "km", Modifier.weight(1f))
                        Stat(one(w.meta.stats.avgKmh), "km/h mediu", Modifier.weight(1f))
                        Stat(duration(w.meta.stats.movingMs), "în mișcare", Modifier.weight(1f))
                    }
                    setSummary(w.sets).forEach { Text(it, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
        }
        if (interrupted == null) BigButton("Începe antrenamentul", Modifier.padding(vertical = 16.dp), onClick = onStart)
    }
    if (showSettings) SettingsDialog { showSettings = false }
}

@Composable
private fun WeekSummary(all: List<Workout>) {
    val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val week = all.filter { it.meta.startMs >= monday }
    fun total(e: Exercise) = week.sumOf { w -> w.sets.filter { it.exercise == e }.sumOf { it.count } }
    Panel {
        Text("Săptămâna asta", color = Muted, fontSize = 14.sp)
        Row(Modifier.padding(top = 6.dp)) {
            Stat(km(week.sumOf { it.meta.stats.distanceM }), "km", Modifier.weight(1f))
            Stat(total(Exercise.PULL_UPS).toString(), "tracțiuni", Modifier.weight(1f))
            Stat(total(Exercise.PUSH_UPS).toString(), "flotări", Modifier.weight(1f))
        }
    }
}

@Composable
private fun SettingsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var countdown by remember { mutableIntStateOf(settings.countdownS) }
    var beep by remember { mutableStateOf(settings.beepOnRep) }
    var motion by remember { mutableStateOf(settings.recordMotion) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Gata") } },
        title = { Text("Setări") },
        text = {
            Column {
                Text("Timp ca să bagi telefonul în buzunar")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 20).forEach { s ->
                        FilterChip(selected = countdown == s, onClick = { countdown = s; settings.countdownS = s }, label = { Text("$s s") })
                    }
                }
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Bip la fiecare repetare", Modifier.weight(1f))
                    Switch(checked = beep, onCheckedChange = { beep = it; settings.beepOnRep = it })
                }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Senzori tot antrenamentul")
                        Text("Circa 10 MB pe oră. Se aplică de la următorul antrenament.", color = Muted, fontSize = 13.sp)
                    }
                    Switch(checked = motion, onCheckedChange = { motion = it; settings.recordMotion = it })
                }
            }
        }
    )
}

// ----------------------------------------------------------------- detalii

@Composable
private fun DetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SmartWorkoutApp.store(context) }
    var loaded by remember(id) { mutableStateOf<Pair<Workout, TrackStats>?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        loaded = withContext(Dispatchers.IO) { store.load(id)?.let { it to TrackAccumulator.statsOf(it.segments) } }
    }
    val (w, stats) = loaded ?: return

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Înapoi") }
            Text(dateText(w.meta.startMs), fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (w.segments.any { it.size >= 2 }) {
            TrackMap(w.segments, null, follow = false, avgKmh = stats.avgKmh, modifier = Modifier.fillMaxWidth().weight(0.8f).clip(RoundedCornerShape(0.dp)))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row {
                Stat(km(stats.distanceM), "km", Modifier.weight(1f), big = true)
                Stat(one(stats.avgKmh), "km/h mediu", Modifier.weight(1f), big = true)
            }
            Row {
                Stat(duration(stats.movingMs), "în mișcare", Modifier.weight(1f))
                Stat(duration((w.meta.endMs ?: w.meta.startMs) - w.meta.startMs), "total", Modifier.weight(1f))
            }
            Row {
                Stat(one(stats.maxKmh), "km/h maxim", Modifier.weight(1f))
                Stat("${stats.ascentM.toInt()} m", "urcare", Modifier.weight(1f))
            }
            if (w.sets.isNotEmpty()) Panel {
                Text("Exerciții", fontWeight = FontWeight.Bold)
                setSummary(w.sets).forEach { Text(it, modifier = Modifier.padding(top = 4.dp)) }
            }
            if (stats.splits.isNotEmpty()) Panel {
                Text("Pe kilometri", fontWeight = FontWeight.Bold)
                stats.splits.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text("km ${s.km}", Modifier.weight(1f), color = Muted)
                        Text(duration(s.movingMs), Modifier.weight(1f))
                        Text("${one(s.kmh)} km/h", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shareGpx(context, w) }) { Text("Trimite GPX") }
                OutlinedButton(onClick = { shareRaw(context, w, store.dir(id)) }) { Text("Date brute") }
            }
            TextButton(onClick = { askDelete = true }) { Text("Șterge antrenamentul", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Ștergi antrenamentul?") },
        text = { Text("Traseul și seriile se șterg definitiv.") },
        confirmButton = { TextButton(onClick = { store.delete(id); onBack() }) { Text("Șterge") } },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Renunță") } }
    )
}

// ------------------------------------------------------------------ comune

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).then(modifier).padding(16.dp)
    ) { content() }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().height(60.dp)) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}
