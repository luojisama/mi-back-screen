package com.backscreen.wallpaper.battery

import com.backscreen.wallpaper.R

enum class ChargeDetailStyle(val label: Int) {
    PLAIN(R.string.charge_detail_plain), DOTS(R.string.charge_detail_dots),
}

enum class ChargeField(val label: Int) {
    LEVEL(R.string.charge_detail_level),
    POWER(R.string.charge_detail_power), CURVE(R.string.charge_detail_curve),
    CURRENT(R.string.charge_detail_current), VOLTAGE(R.string.charge_detail_voltage),
    TEMPERATURE(R.string.charge_detail_temp), PEAK(R.string.charge_detail_peak),
    AVERAGE(R.string.charge_detail_average), ELAPSED(R.string.charge_detail_elapsed),
    REMAINING(R.string.charge_detail_remaining),
}

enum class ChargePhase(val label: Int) {
    DISCONNECTED(R.string.charge_detail_disconnected), CHARGING(R.string.charging),
    PAUSED(R.string.charge_detail_paused), FULL(R.string.charged),
}

data class ChargePowerPoint(val at: Long, val watts: Double?)

data class ChargeReadings(
    val phase: ChargePhase,
    val level: Int?,
    val voltage: Double?,
    val current: Double?,
    val temperature: Double?,
    val remainingMs: Long?,
    val wireless: Boolean = false,
) {
    val power: Double?
        get() = if (phase != ChargePhase.DISCONNECTED && voltage != null && current != null) voltage * current else null
}

data class ChargeDetails(
    val sessionId: Long?,
    val readings: ChargeReadings,
    val elapsedMs: Long? = null,
    val peak: Double? = null,
    val average: Double? = null,
    val curve: List<ChargePowerPoint> = emptyList(),
)

/** In-memory measurements for the present plug-in, independent of back-screen navigation. */
internal class ChargeSession {
    private var sessionId: Long? = null
    private var activeSince: Long? = null
    private var activeMs = 0L
    private var count = 0L
    private var sum = 0.0
    private var peak: Double? = null
    private var firstLevel: Int? = null
    private var firstLevelAt = 0L
    private val points = ArrayDeque<ChargePowerPoint>()

    fun update(now: Long, readings: ChargeReadings): ChargeDetails {
        if (readings.phase == ChargePhase.DISCONNECTED) {
            reset()
            return ChargeDetails(null, readings)
        }
        if (sessionId == null) sessionId = now
        if (readings.phase == ChargePhase.CHARGING) {
            if (activeSince == null) activeSince = now
        } else {
            activeSince?.let { activeMs += now - it }
            activeSince = null
        }
        val elapsed = activeMs + (activeSince?.let { now - it } ?: 0L)
        val sample = readings.power.takeIf { readings.phase == ChargePhase.CHARGING }
        if (points.lastOrNull()?.let { now - it.at >= SAMPLE_MS - 100 } != false) {
            points.addLast(ChargePowerPoint(now, sample))
            if (sample != null) {
                count++
                sum += sample
                peak = maxOf(peak ?: sample, sample)
            }
        }
        while (points.isNotEmpty() && now - points.first().at > CURVE_MS) points.removeFirst()
        val estimatedRemaining = estimate(readings, elapsed)
        val remaining = readings.remainingMs ?: estimatedRemaining
        return ChargeDetails(sessionId, readings.copy(remainingMs = remaining), elapsed, peak,
            if (count > 0) sum / count else null, points.toList())
    }

    private fun estimate(readings: ChargeReadings, elapsed: Long): Long? {
        val level = readings.level ?: return null
        if (readings.phase != ChargePhase.CHARGING) return null
        val initial = firstLevel
        if (initial == null || initial > level) {
            firstLevel = level
            firstLevelAt = elapsed
            return null
        }
        val gained = level - initial
        val observedMs = elapsed - firstLevelAt
        if (gained < 3 || observedMs < 180_000L || level >= 100 || (readings.current ?: 0.0) <= 0.0) return null
        return (observedMs * (100 - level) / gained).takeIf { it in 1L..43_200_000L }
    }

    fun reset() {
        sessionId = null
        activeSince = null
        activeMs = 0
        count = 0
        sum = 0.0
        peak = null
        firstLevel = null
        firstLevelAt = 0
        points.clear()
    }

    fun markGap(now: Long) {
        if (points.lastOrNull()?.watts != null) points.addLast(ChargePowerPoint(now, null))
    }

    companion object {
        const val SAMPLE_MS = 2000L
        const val CURVE_MS = 600_000L
    }
}
