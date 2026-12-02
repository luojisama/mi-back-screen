package com.backscreen.wallpaper.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargeSessionTest {
    private val charging = ChargeReadings(ChargePhase.CHARGING, 40, 4.0, 3.0, 32.5, null)

    @Test
    fun recordsSignedBatteryPowerAndIgnoresDuplicateAndMissingSamples() {
        val session = ChargeSession()
        assertEquals(12.0, session.update(0, charging).readings.power)
        session.update(50, charging.copy(current = 10.0))
        session.update(2_000, charging.copy(current = null))
        val data = session.update(4_000, charging.copy(current = -1.0))
        assertEquals(-4.0, data.readings.power)
        assertEquals(12.0, data.peak)
        assertEquals(4.0, data.average)
        assertEquals(listOf(12.0, null, -4.0), data.curve.map { it.watts })
    }

    @Test
    fun limitsGraphHistoryAndKeepsSessionMetricsUntilUnplugged() {
        val session = ChargeSession()
        val initial = session.update(100, charging)
        val late = session.update(620_100, charging.copy(current = 1.0))
        assertEquals(listOf(4.0), late.curve.map { it.watts })
        assertEquals(12.0, late.peak)
        assertEquals(8.0, late.average)
        assertEquals(620_000L, late.elapsedMs)
        val unplugged = session.update(630_100, charging.copy(phase = ChargePhase.DISCONNECTED))
        assertNull(unplugged.readings.power)
        assertNull(unplugged.sessionId)
        assertNull(unplugged.peak)
        val replugged = session.update(640_100, charging.copy(current = 1.0))
        assertNotEquals(initial.sessionId, replugged.sessionId)
        assertEquals(4.0, replugged.average)
        assertEquals(0L, replugged.elapsedMs)
    }

    @Test
    fun excludesPausedTimeAndPrefersSystemEstimate() {
        val session = ChargeSession()
        session.update(0, charging.copy(remainingMs = 800_000L))
        assertNull(session.update(60_000, charging.copy(level = 41)).readings.remainingMs)
        assertEquals(90_000L, session.update(90_000, charging.copy(phase = ChargePhase.PAUSED)).elapsedMs)
        assertEquals(90_000L, session.update(180_000, charging.copy(level = 41)).elapsedMs)
        val estimated = session.update(270_000, charging.copy(level = 43))
        assertEquals(180_000L, estimated.elapsedMs)
        assertEquals(3_420_000L, estimated.readings.remainingMs)
        assertEquals(180_000L, session.update(272_000, charging.copy(level = 43, remainingMs = 180_000L))
            .readings.remainingMs)
    }
}
