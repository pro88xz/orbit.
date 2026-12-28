package com.devbangs.orbit

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How good the connection is right now, in the three steps Orbit acts on. */
internal enum class Signal { None, Weak, Good }

/**
 * One place that knows about the connection. Phones report what the link should do, which on a bad cell is far from
 * what it does, so requests that really ran count for more than the phone's own guess.
 */
internal object Net {
    var signal by mutableStateOf(Signal.Good)
        private set

    /** Goes up each time the connection comes back, for anything that gave up and should try again. */
    var returns by mutableStateOf(0)
        private set

    val offline: Boolean get() = signal == Signal.None

    @Volatile private var connected = true
    @Volatile private var linkKbps = Int.MAX_VALUE
    @Volatile private var measuredKbps = 0
    private var watching = false

    private const val WEAK_KBPS = 1_200

    fun judge(connected: Boolean, linkKbps: Int, measuredKbps: Int): Signal = when {
        !connected -> Signal.None
        measuredKbps > 0 -> if (measuredKbps < WEAK_KBPS) Signal.Weak else Signal.Good
        else -> if (linkKbps in 1 until WEAK_KBPS) Signal.Weak else Signal.Good
    }

    private fun update() {
        val was = signal
        val now = judge(connected, linkKbps, measuredKbps)
        if (was == now) return
        signal = now
        if (was == Signal.None) returns++
    }

    /** Speed of a download that really happened. Old results fade, so one lucky second doesn't decide. */
    fun measured(bytes: Long, ms: Long) {
        if (bytes < 32 * 1024 || ms <= 0) return
        val kbps = (bytes * 8 / ms).toInt().coerceAtLeast(1)
        measuredKbps = if (measuredKbps == 0) kbps else (measuredKbps * 2 + kbps) / 3
        update()
    }

    /** For tests only: they must never reach the real server, and being offline is what many of them are about. */
    @androidx.annotation.VisibleForTesting
    internal fun pretend(on: Boolean) { connected = on; update() }

    fun watch(context: Context) {
        if (watching) return
        watching = true
        val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connected = runCatching { manager.activeNetwork != null }.getOrDefault(true)
        update()
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { connected = true; measuredKbps = 0; update() }
                override fun onLost(network: Network) { connected = false; update() }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    linkKbps = caps.linkDownstreamBandwidthKbps
                    update()
                }
            })
        }
    }

    /** How long to wait before asking the server for news again. On a bad link the video needs that room more. */
    fun pause(normalMs: Long): Long = when (signal) {
        Signal.Good -> normalMs
        Signal.Weak -> normalMs * 4
        Signal.None -> normalMs * 6
    }

    fun metered(context: Context): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered != false
}

/** What this phone can carry. Cheap phones get the same Orbit with less kept in memory at once. */
internal enum class PhoneTier(val players: Int, val bufferBytes: Int, val richMotion: Boolean) {
    /** Up to about 3 GB of memory, or marked low-memory by its maker. */
    Entry(players = 2, bufferBytes = 10 * 1024 * 1024, richMotion = false),
    Mid(players = 3, bufferBytes = 20 * 1024 * 1024, richMotion = true),
    High(players = 3, bufferBytes = 40 * 1024 * 1024, richMotion = true);

    companion object {
        @Volatile private var known: PhoneTier? = null

        fun judge(lowRam: Boolean, totalBytes: Long, heapMb: Int): PhoneTier {
            val gb = totalBytes / (1024.0 * 1024 * 1024)
            return when {
                lowRam || gb < 3.2 || heapMb < 192 -> Entry
                gb < 6.5 || heapMb < 256 -> Mid
                else -> High
            }
        }

        fun of(context: Context): PhoneTier = known ?: run {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            judge(manager.isLowRamDevice, info.totalMem, manager.memoryClass)
        }.also { known = it }
    }
}
