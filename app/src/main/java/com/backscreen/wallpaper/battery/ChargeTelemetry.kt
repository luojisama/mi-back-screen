package com.backscreen.wallpaper.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.backscreen.wallpaper.core.BackScreen

internal enum class ChargeSampling(val intervalMs: Long?) {
    HIDDEN(null), DIMMED(null), LIVE(ChargeSession.SAMPLE_MS),
}

/** Samples system battery counters while the existing keeper runs. Does not keep the CPU awake. */
internal class ChargeTelemetry(private val context: Context, private val onChanged: (ChargeDetails?) -> Unit) {
    private val manager by lazy { context.getSystemService(BatteryManager::class.java) }
    private val session = ChargeSession()
    private var battery: Intent? = null
    private var sampling = ChargeSampling.HIDDEN
    private var lastMeterRead = 0L
    var snapshot: ChargeDetails? = null
        private set
    var dismissedSession: Long? = null
        private set
    private val tick = Runnable { sample() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            battery = intent
            val readingDue = when (sampling) {
                ChargeSampling.HIDDEN -> false
                ChargeSampling.DIMMED -> SystemClock.elapsedRealtime() - lastMeterRead >= DIMMED_MIN_INTERVAL_MS
                ChargeSampling.LIVE -> !BackScreen.mainHandler.hasCallbacks(tick)
            }
            if (snapshot?.readings?.phase != phase(intent) || readingDue) sample()
        }
    }

    fun start() {
        battery = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        sample()
    }

    fun stop() {
        BackScreen.mainHandler.removeCallbacks(tick)
        context.unregisterReceiver(receiver)
    }

    fun dismiss() {
        dismissedSession = snapshot?.sessionId
    }

    fun setSampling(value: ChargeSampling) {
        if (sampling == value) return
        sampling = value
        if (value == ChargeSampling.HIDDEN) {
            BackScreen.mainHandler.removeCallbacks(tick)
            session.markGap(SystemClock.elapsedRealtime())
        } else sample()
    }

    fun sample() {
        BackScreen.mainHandler.removeCallbacks(tick)
        val intent = battery
        if (intent == null || !BatterySettings.showsDetails(context)) {
            session.reset()
            snapshot = null
            onChanged(null)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val phase = phase(intent)
        val plugged = phase != ChargePhase.DISCONNECTED
        val volts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).takeIf { it > 0 }?.div(1000.0)
        val degrees = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            .takeUnless { it == Int.MIN_VALUE }?.div(10.0)
        val readMeters = plugged && sampling != ChargeSampling.HIDDEN
        if (sampling != ChargeSampling.HIDDEN) lastMeterRead = now
        val amps = if (readMeters) readCurrent() else null
        val eta = if (readMeters && phase == ChargePhase.CHARGING) {
            runCatching { manager.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it > 0 }
        } else null
        val status = ChargingStatus.of(intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100), intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0))
        val percent = status.level.takeIf { intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) >= 0 }
        snapshot = session.update(now, ChargeReadings(phase, percent, volts, amps, degrees, eta,
            status.source == PowerSource.WIRELESS))
        if (!plugged) dismissedSession = null
        if (phase == ChargePhase.CHARGING) {
            sampling.intervalMs?.let { BackScreen.mainHandler.postDelayed(tick, it) }
        }
        onChanged(snapshot)
    }

    private fun readCurrent(): Double? = runCatching { manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }
        .getOrNull()?.takeUnless { it == Int.MIN_VALUE }?.div(1_000_000.0)

    private fun phase(intent: Intent): ChargePhase {
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        return when {
            plugged == 0 -> ChargePhase.DISCONNECTED
            (scale > 0 && level >= scale) || (level < 0 && status == BatteryManager.BATTERY_STATUS_FULL) -> ChargePhase.FULL
            status == BatteryManager.BATTERY_STATUS_CHARGING -> ChargePhase.CHARGING
            else -> ChargePhase.PAUSED
        }
    }

    private companion object {
        const val DIMMED_MIN_INTERVAL_MS = 30_000L
    }
}
