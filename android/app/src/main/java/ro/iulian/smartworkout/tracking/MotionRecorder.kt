package ro.iulian.smartworkout.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import ro.iulian.smartworkout.data.MotionLog
import java.io.File

/**
 * Accelerometrul si giroscopul pe tot antrenamentul, la ~50 Hz.
 *
 * Din ele se va invata recunoasterea seriilor fara butoane: trebuie si seriile,
 * si tot ce seamana cu ele — alergare, mers, stat la bara. Merge si in pauza.
 */
class MotionRecorder(context: Context, private val file: File) : SensorEventListener {

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val thread = HandlerThread("senzori-continuu")
    private var log: MotionLog? = null
    private val gyro = FloatArray(3)

    /** @return false daca lipsesc senzorii sau nu se poate scrie; antrenamentul merge oricum */
    fun start(): Boolean {
        val acc = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        val gyr = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return false
        log = runCatching { MotionLog(file) }.getOrNull() ?: return false
        thread.start()
        val handler = Handler(thread.looper)
        return manager.registerListener(this, gyr, PERIOD_US, handler) &&
            manager.registerListener(this, acc, PERIOD_US, handler)
    }

    /** Asteapta scrierea ultimelor citiri, ca exportul sa le contina. */
    fun stop() {
        manager.unregisterListener(this)
        if (thread.isAlive) {
            thread.quitSafely()
            thread.join(2000)
        }
        log?.close()
        log = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gyro[0] = v[0]; gyro[1] = v[1]; gyro[2] = v[2]
            return
        }
        // Marcajul senzorului e masurat de la pornirea telefonului; se aduce la ora reala.
        val wallMs = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        log?.add(wallMs, v[0], v[1], v[2], gyro[0], gyro[1], gyro[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object { const val PERIOD_US = 20_000 }
}
