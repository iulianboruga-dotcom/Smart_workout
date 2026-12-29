package ro.iulian.smartworkout.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.iulian.smartworkout.MainActivity
import ro.iulian.smartworkout.SmartWorkoutApp
import ro.iulian.smartworkout.data.MotionLog
import ro.iulian.smartworkout.data.Settings
import ro.iulian.smartworkout.data.WorkoutStore
import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.domain.HandstandDetector
import ro.iulian.smartworkout.domain.LegRaiseCounter
import ro.iulian.smartworkout.domain.MotionSample
import ro.iulian.smartworkout.domain.RepCounter
import ro.iulian.smartworkout.domain.TrackAccumulator
import ro.iulian.smartworkout.domain.TrackPoint
import ro.iulian.smartworkout.domain.TrackStats
import ro.iulian.smartworkout.domain.WorkoutSet
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** In ce punct e seria curenta. */
sealed interface SetPhase {
    data object None : SetPhase
    data class Countdown(val exercise: Exercise, val secondsLeft: Int) : SetPhase
    data class Active(val exercise: Exercise, val startMs: Long, val count: Int) : SetPhase
    data class Review(val exercise: Exercise, val startMs: Long, val endMs: Long, val detected: Int) : SetPhase
}

data class LiveState(
    val id: String,
    val startMs: Long,
    val paused: Boolean = false,
    val stats: TrackStats = TrackStats(),
    val segments: List<List<TrackPoint>> = emptyList(),
    val sets: List<WorkoutSet> = emptyList(),
    val phase: SetPhase = SetPhase.None,
    /** Ultima pozitie primita, chiar si nesalvata; null = inca nu e semnal. */
    val lastFix: TrackPoint? = null,
    val gpsOff: Boolean = false
)

/**
 * Antrenamentul in curs: pozitii la o secunda si seriile de exercitii.
 *
 * Ruleaza ca serviciu in prim-plan, cu wake lock partial, ca sa mearga cu
 * ecranul stins si telefonul in buzunar. Tot ce tine de stare se petrece pe
 * firul principal; numararea repetarilor, separat.
 */
class WorkoutService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: WorkoutStore
    private lateinit var settings: Settings
    private lateinit var locations: LocationManager
    private lateinit var sensors: SensorManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var tone: ToneGenerator? = null

    private val track = TrackAccumulator()
    private val segments = mutableListOf<MutableList<TrackPoint>>()
    private var needsSegment = true
    private var baroAltM: Double? = null

    private var setJob: Job? = null
    private var recorder: SetRecorder? = null
    private var motion: MotionRecorder? = null
    private var reviewSamples: List<MotionSample> = emptyList()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = SmartWorkoutApp.store(this)
        settings = Settings(this)
        locations = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }.getOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, notification("Se caută semnalul GPS…"))
        } catch (e: RuntimeException) {
            // Android 14 refuza pornirea din fundal dupa o oprire fortata. Antrenamentul
            // ramane salvat; ecranul principal ofera „Continuă”.
            stopSelf()
            return START_NOT_STICKY
        }
        if (instance != null) return START_STICKY

        val old = store.unfinished()
        // Repornit de sistem, dar nu mai e nimic de continuat.
        if (intent == null && old == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        instance = this
        begin(old?.id ?: store.create(System.currentTimeMillis()))
        return START_STICKY
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    private fun begin(id: String) {
        val saved = store.load(id) ?: run { stopSelf(); return }
        saved.segments.forEach { s ->
            segments += s.toMutableList()
            track.breakSegment()
            s.forEach(track::add)
        }
        if (saved.segments.isNotEmpty()) store.appendBreak(id)
        _live.value = LiveState(id, saved.meta.startMs, stats = track.stats(), segments = segmentsCopy(), sets = saved.sets)

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "smartworkout:antrenament").also { it.acquire() }
        sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sensors.registerListener(pressure, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        if (settings.recordMotion) {
            motion = MotionRecorder(this, File(store.dir(id), MotionLog.FILE)).also { it.start() }
        }
        try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, mainLooper)
            update { it.copy(gpsOff = !locations.isProviderEnabled(LocationManager.GPS_PROVIDER)) }
        } catch (e: SecurityException) {
            update { it.copy(gpsOff = true) }
        }
    }

    override fun onDestroy() {
        locations.removeUpdates(gps)
        sensors.unregisterListener(pressure)
        recorder?.stop()
        motion?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        tone?.release()
        scope.cancel()
        if (instance === this) {
            instance = null
            _live.value = null
        }
        super.onDestroy()
    }

    // --------------------------------------------------------------- pozitii

    private val pressure = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            baroAltM = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0]).toDouble()
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val gps = object : LocationListener {
        override fun onLocationChanged(location: Location) = onFix(location)
        override fun onProviderEnabled(provider: String) = update { it.copy(gpsOff = false) }
        override fun onProviderDisabled(provider: String) = update { it.copy(gpsOff = true) }
        @Deprecated("Cerut de versiunile vechi de Android")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private fun onFix(l: Location) {
        val state = _live.value ?: return
        val p = TrackPoint(
            timeMs = System.currentTimeMillis(),
            lat = l.latitude, lon = l.longitude,
            accuracyM = if (l.hasAccuracy()) l.accuracy.toDouble() else 999.0,
            speedMs = if (l.hasSpeed()) l.speed.toDouble() else null,
            gpsAltM = if (l.hasAltitude()) l.altitude else null,
            baroAltM = baroAltM
        )
        // In pauza si in timpul seriei telefonul se misca, dar nu alergi.
        val recording = !state.paused && state.phase !is SetPhase.Active && state.phase !is SetPhase.Countdown
        if (recording && p.accuracyM <= MAX_STORED_ACCURACY_M) {
            if (needsSegment) {
                segments += mutableListOf<TrackPoint>()
                track.breakSegment()
                needsSegment = false
            }
            segments.last() += p
            track.add(p)
            store.appendPoint(state.id, p)
        }
        update { it.copy(lastFix = p, gpsOff = false, stats = track.stats(), segments = segmentsCopy()) }
        val s = track.stats()
        notify(String.format(Locale.getDefault(), "%.2f km · %.1f km/h", s.distanceM / 1000, s.avgKmh))
    }

    private fun segmentsCopy(): List<List<TrackPoint>> = segments.map { it.toList() }

    private fun newSegment() {
        if (needsSegment) return
        needsSegment = true
        _live.value?.let { store.appendBreak(it.id) }
    }

    // ----------------------------------------------------------------- serii

    private fun beginSet(exercise: Exercise) {
        if (_live.value?.phase != SetPhase.None) return
        newSegment()
        setJob = scope.launch {
            for (s in settings.countdownS downTo 1) {
                update { it.copy(phase = SetPhase.Countdown(exercise, s)) }
                if (s <= 3) beep(60)
                delay(1000)
            }
            val rec = SetRecorder(this@WorkoutService)
            recorder = rec
            val works = rec.start()
            val start = System.currentTimeMillis()
            update { it.copy(phase = SetPhase.Active(exercise, start, 0)) }
            beep(500)
            vibrate(400)
            var last = 0
            while (works) {
                delay(1000)
                val n = withContext(Dispatchers.Default) { countOf(exercise, rec.snapshot()) }
                if (n > last && settings.beepOnRep && exercise != Exercise.HANDSTAND) beep(90)
                last = n
                update { it.copy(phase = SetPhase.Active(exercise, start, n)) }
            }
        }
    }

    private fun endSet() {
        val phase = _live.value?.phase as? SetPhase.Active ?: return
        val end = System.currentTimeMillis()
        setJob?.cancel()
        val rec = recorder
        recorder = null
        rec?.stop()
        vibrate(150)
        scope.launch {
            val samples = rec?.snapshot().orEmpty()
            val n = withContext(Dispatchers.Default) { countOf(phase.exercise, samples) }
            reviewSamples = samples
            update { it.copy(phase = SetPhase.Review(phase.exercise, phase.startMs, end, n)) }
        }
    }

    private fun cancelCountdown() {
        if (_live.value?.phase !is SetPhase.Countdown) return
        setJob?.cancel()
        update { it.copy(phase = SetPhase.None) }
    }

    private fun saveReview(count: Int, variant: String?) {
        val state = _live.value ?: return
        val r = state.phase as? SetPhase.Review ?: return
        val set = WorkoutSet(r.exercise, r.exercise.label + (variant?.let { " · $it" } ?: ""), r.startMs, r.endMs, r.detected, count)
        store.appendSet(state.id, set)
        val samples = reviewSamples
        val number = state.sets.size + 1
        reviewSamples = emptyList()
        update { it.copy(phase = SetPhase.None, sets = it.sets + set) }
        scope.launch(Dispatchers.IO) { runCatching { store.saveMotion(state.id, number, r.exercise, samples) } }
    }

    private fun discardReview() {
        reviewSamples = emptyList()
        update { it.copy(phase = SetPhase.None) }
    }

    private fun addManual(name: String, count: Int) {
        val state = _live.value ?: return
        val now = System.currentTimeMillis()
        val set = WorkoutSet(Exercise.OTHER, name.ifBlank { Exercise.OTHER.label }, now, now, null, count)
        store.appendSet(state.id, set)
        update { it.copy(sets = it.sets + set) }
    }

    private fun countOf(e: Exercise, samples: List<MotionSample>): Int {
        if (e == Exercise.HANDSTAND) return HandstandDetector.analyze(samples).totalS.roundToInt()
        if (e == Exercise.LEG_RAISES) return LegRaiseCounter.count(samples)
        val params = RepCounter.paramsFor(e) ?: return 0
        return RepCounter.reps(samples, params).size
    }

    // --------------------------------------------------------------- comenzi

    private fun togglePause() {
        newSegment()
        update { it.copy(paused = !it.paused) }
    }

    private fun finishWorkout(onDone: (String) -> Unit) {
        val id = _live.value?.id ?: return
        setJob?.cancel()
        scope.launch {
            withContext(Dispatchers.IO) {
                motion?.stop()
                store.finish(id, System.currentTimeMillis())
            }
            onDone(id)
            stopSelf()
        }
    }

    private fun update(change: (LiveState) -> LiveState) {
        _live.value = _live.value?.let(change)
    }

    private fun beep(ms: Int) {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, ms)
    }

    @Suppress("DEPRECATION")
    private fun vibrate(ms: Long) {
        (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            .vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun notify(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, SmartWorkoutApp.CHANNEL_ID)
            .setContentTitle("Antrenament în curs")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val MAX_STORED_ACCURACY_M = 50.0

        private var instance: WorkoutService? = null
        private val _live = MutableStateFlow<LiveState?>(null)
        /** null cand nu ruleaza niciun antrenament. */
        val live: StateFlow<LiveState?> = _live

        /** Incepe un antrenament sau il continua pe cel intrerupt. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, WorkoutService::class.java))
        }

        fun finish(onDone: (String) -> Unit) { instance?.finishWorkout(onDone) }
        fun pauseOrResume() { instance?.togglePause() }
        fun startSet(exercise: Exercise) { instance?.beginSet(exercise) }
        fun cancelSet() { instance?.cancelCountdown() }
        fun stopSet() { instance?.endSet() }
        /** [variant]: priza, la tractiuni; ajunge in numele seriei. */
        fun confirmSet(count: Int, variant: String?) { instance?.saveReview(count, variant) }
        fun discardSet() { instance?.discardReview() }
        fun addManualSet(name: String, count: Int) { instance?.addManual(name, count) }
    }
}
