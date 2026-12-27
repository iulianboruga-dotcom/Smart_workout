package ro.iulian.smartworkout

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.osmdroid.config.Configuration
import ro.iulian.smartworkout.data.WorkoutStore
import java.io.File

class SmartWorkoutApp : Application() {

    val store: WorkoutStore by lazy { WorkoutStore(File(filesDir, "antrenamente")) }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Antrenament în curs", NotificationManager.IMPORTANCE_LOW)
        )
        // Serverele OpenStreetMap cer ca fiecare aplicatie sa se prezinte cu numele ei.
        // Portiunile de harta vazute raman pe telefon, deci merg si fara internet.
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = File(filesDir, "harta")
            osmdroidTileCache = File(filesDir, "harta/tiles")
        }
    }

    companion object {
        const val CHANNEL_ID = "workout"
        fun store(context: Context): WorkoutStore = (context.applicationContext as SmartWorkoutApp).store
    }
}
