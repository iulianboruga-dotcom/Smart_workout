package ro.iulian.smartworkout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.tracking.LiveState
import ro.iulian.smartworkout.tracking.SetPhase
import ro.iulian.smartworkout.tracking.WorkoutService

@Composable
fun LiveScreen(state: LiveState, onFinished: (String) -> Unit) {
    when (val phase = state.phase) {
        is SetPhase.Countdown -> CountdownScreen(phase)
        is SetPhase.Active -> ActiveSetScreen(phase)
        else -> {
            RunScreen(state, onFinished)
            if (phase is SetPhase.Review) ReviewDialog(phase)
        }
    }
}

@Composable
private fun RunScreen(state: LiveState, onFinished: (String) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var askStop by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }

    val fix = state.lastFix?.takeIf { now - it.timeMs < 10_000 }
    val speed = if (state.paused) 0.0 else (fix?.speedMs ?: 0.0) * 3.6

    Column(Modifier.fillMaxSize()) {
        TrackMap(state.segments, state.lastFix, follow = true, avgKmh = state.stats.avgKmh, modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(0.dp)))
        val warning = when {
            state.gpsOff -> "Locația telefonului e oprită. Pornește-o ca să se înregistreze traseul."
            state.paused -> "Pauză. Traseul nu se înregistrează."
            fix == null -> "Se caută semnalul GPS…"
            fix.accuracyM > 25 -> "Semnal GPS slab (±${fix.accuracyM.toInt()} m)"
            else -> null
        }
        if (warning != null) Text(
            warning, color = MaterialTheme.colorScheme.onSecondary, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondary).padding(horizontal = 20.dp, vertical = 8.dp)
        )
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Stat(one(speed), "km/h acum", Modifier.weight(1f), big = true)
                Stat(one(state.stats.avgKmh), "km/h mediu", Modifier.weight(1f), big = true)
            }
            Row {
                Stat(km(state.stats.distanceM), "km", Modifier.weight(1f))
                Stat(duration(state.stats.movingMs), "în mișcare", Modifier.weight(1f))
                Stat(duration(now - state.startMs), "total", Modifier.weight(1f))
            }
            if (state.sets.isNotEmpty()) Text(setSummary(state.sets).joinToString("\n"), fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SetButton("Tracțiuni", Modifier.weight(1f)) { WorkoutService.startSet(Exercise.PULL_UPS) }
                SetButton("Picioare la bară", Modifier.weight(1f)) { WorkoutService.startSet(Exercise.LEG_RAISES) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SetButton("Mers în mâini", Modifier.weight(1f)) { WorkoutService.startSet(Exercise.HANDSTAND) }
                SetButton("Flotări", Modifier.weight(1f)) { WorkoutService.startSet(Exercise.PUSH_UPS) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlainButton("Altele", Modifier.weight(1f)) { manual = true }
                PlainButton(if (state.paused) "Continuă" else "Pauză", Modifier.weight(1f)) { WorkoutService.pauseOrResume() }
                PlainButton("Încheie", Modifier.weight(1f)) { askStop = true }
            }
        }
    }
    if (askStop) AlertDialog(
        onDismissRequest = { askStop = false },
        title = { Text("Închei antrenamentul?") },
        confirmButton = { TextButton(onClick = { askStop = false; WorkoutService.finish(onFinished) }) { Text("Încheie") } },
        dismissButton = { TextButton(onClick = { askStop = false }) { Text("Mai alerg") } }
    )
    if (manual) ManualDialog { manual = false }
}

@Composable
private fun SetButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(52.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(text, maxLines = 1)
    }
}

@Composable
private fun PlainButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(52.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(text, maxLines = 1)
    }
}

@Composable
private fun CountdownScreen(phase: SetPhase.Countdown) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(phase.exercise.label, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(phase.secondsLeft.toString(), fontSize = 140.sp, fontWeight = FontWeight.Bold, color = Lime)
        Text(
            if (phase.exercise == Exercise.HANDSTAND || phase.exercise == Exercise.LEG_RAISES)
                "Pune telefonul în buzunarul din față și stai drept. După bipul lung, mai stai o secundă, apoi începe."
            else "Pune telefonul în buzunarul din față. Începe după bipul lung.",
            fontSize = 18.sp, textAlign = TextAlign.Center
        )
        TextButton(onClick = { WorkoutService.cancelSet() }, modifier = Modifier.padding(top = 32.dp)) { Text("Renunță") }
    }
}

@Composable
private fun ActiveSetScreen(phase: SetPhase.Active) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(phase.exercise.label, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(phase.count.toString(), fontSize = 140.sp, fontWeight = FontWeight.Bold, color = Lime)
        Text(if (phase.exercise == Exercise.HANDSTAND) "secunde în mâini" else "repetări", fontSize = 18.sp, color = Muted)
        // Apasare lunga: in buzunar ecranul se atinge usor din greseala.
        Box(
            Modifier.padding(top = 48.dp).fillMaxWidth().height(120.dp).clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.primary)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { WorkoutService.stopSet() }) },
            contentAlignment = Alignment.Center
        ) {
            Text("Ține apăsat ca să oprești", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** Prizele la tractiuni; se pot lasa nealese. */
private val GRIPS = listOf("pronație", "supinație", "neutră", "largă")

@Composable
private fun ReviewDialog(phase: SetPhase.Review) {
    var count by remember(phase) { mutableIntStateOf(phase.detected) }
    var grip by remember(phase) { mutableStateOf<String?>(null) }
    val seconds = phase.exercise == Exercise.HANDSTAND
    AlertDialog(
        // Seria nu se pierde printr-o atingere langa fereastra.
        onDismissRequest = {},
        title = { Text(phase.exercise.label) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (seconds) "Am măsurat ${phase.detected} s în mâini. Corectează dacă e nevoie."
                    else "Am numărat ${phase.detected}. Corectează dacă ai făcut altfel."
                )
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { if (count > 0) count-- }) { Text("−", fontSize = 24.sp) }
                    Text(count.toString(), Modifier.weight(1f), fontSize = 48.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    OutlinedButton(onClick = { count++ }) { Text("+", fontSize = 24.sp) }
                }
                if (phase.exercise == Exercise.PULL_UPS) GRIPS.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { g ->
                            FilterChip(selected = grip == g, onClick = { grip = if (grip == g) null else g }, label = { Text(g) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { WorkoutService.confirmSet(count, grip) }) { Text("Salvează") } },
        dismissButton = { TextButton(onClick = { WorkoutService.discardSet() }) { Text("Aruncă seria") } }
    )
}

@Composable
private fun ManualDialog(onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var count by remember { mutableStateOf("") }
    val n = count.toIntOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Alt exercițiu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nume, de ex. dips") }, singleLine = true)
                OutlinedTextField(
                    value = count, onValueChange = { v -> count = v.filter { it.isDigit() }.take(4) }, label = { Text("Repetări") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = n != null && n > 0, onClick = { WorkoutService.addManualSet(name, n ?: 0); onClose() }) { Text("Salvează") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Renunță") } }
    )
}
