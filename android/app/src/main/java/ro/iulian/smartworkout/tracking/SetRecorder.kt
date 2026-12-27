package ro.iulian.smartworkout.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import ro.iulian.smartworkout.domain.MotionSample

/** Citeste accelerometrul si giroscopul pe durata unei serii, la ~100 Hz, pe un fir separat. */
class SetRecorder(context: Context) : SensorEventListener {

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val thread = HandlerThread("serie").also { it.start() }
    private val samples = ArrayList<MotionSample>()
    private val gyro = FloatArray(3)
    private var firstNs = -1L

    /** @return false daca telefonul nu are senzorii necesari */
    fun start(): Boolean {
        val acc = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        val gyr = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return false
        val handler = Handler(thread.looper)
        return manager.registerListener(this, gyr, PERIOD_US, handler) &&
            manager.registerListener(this, acc, PERIOD_US, handler)
    }

    fun stop() {
        manager.unregisterListener(this)
        thread.quitSafely()
    }

    fun snapshot(): List<MotionSample> = synchronized(samples) { ArrayList(samples) }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gyro[0] = v[0]; gyro[1] = v[1]; gyro[2] = v[2]
            return
        }
        if (firstNs < 0) firstNs = event.timestamp
        val t = (event.timestamp - firstNs) / 1e9
        synchronized(samples) {
            // Plasa de siguranta: o serie uitata deschisa nu umple memoria.
            if (samples.size < MAX_SAMPLES) {
                samples += MotionSample(
                    t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble(),
                    gyro[0].toDouble(), gyro[1].toDouble(), gyro[2].toDouble()
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val PERIOD_US = 10_000
        const val MAX_SAMPLES = 100 * 60 * 10
    }
}
