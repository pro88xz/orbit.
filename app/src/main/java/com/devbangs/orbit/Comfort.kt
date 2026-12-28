package com.devbangs.orbit

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Switches from Settings that change how Orbit behaves on this phone. Every one of them is read somewhere
 * outside Settings, and a test checks that. A switch nothing reads doesn't belong in the app.
 */
internal enum class Comfort(private val key: String, private val normal: Boolean) {
    Autoplay("setting_autoplay", true),
    StartMuted("setting_start_muted", false),
    DataSaver("setting_data_saver", false),
    ReduceMotion("setting_reduce_motion", false),
    UnreadCounts("setting_unread_counts", true),
    MarkMyCopies("setting_mark_my_copies", true),
    Captions("setting_captions", true);

    var on by mutableStateOf(normal)
        private set

    fun set(c: Context, value: Boolean) {
        on = value
        c.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
    }

    companion object {
        fun load(c: Context) {
            val prefs = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
            entries.forEach { it.on = prefs.getBoolean(it.key, it.normal) }
        }

        /** True when Data Saver is on and this connection is one people pay for by the megabyte. */
        fun savingData(c: Context): Boolean = DataSaver.on &&
            (c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == true
    }
}
