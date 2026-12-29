package ro.iulian.smartworkout.data

import android.content.Context

class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("setari", Context.MODE_PRIVATE)

    /** Cat timp ai sa bagi telefonul in buzunar inainte de serie. */
    var countdownS: Int
        get() = prefs.getInt("countdown", 10)
        set(v) = prefs.edit().putInt("countdown", v).apply()

    /** Senzorii pe tot antrenamentul, pentru recunoasterea seriilor fara butoane. */
    var recordMotion: Boolean
        get() = prefs.getBoolean("motion", true)
        set(v) = prefs.edit().putBoolean("motion", v).apply()

    var beepOnRep: Boolean
        get() = prefs.getBoolean("beep", true)
        set(v) = prefs.edit().putBoolean("beep", v).apply()
}
