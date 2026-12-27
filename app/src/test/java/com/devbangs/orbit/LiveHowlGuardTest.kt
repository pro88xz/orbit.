package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class LiveHowlGuardTest {
    private val rate = 48_000
    private val step = rate / 100

    /** Runs [seconds] of sound through a guard in 10 ms steps, the way WebRTC delivers it. */
    private fun lowestGain(guard: HowlGuard, seconds: Double, sound: (Double) -> Double): Float {
        val buf = FloatArray(step)
        var lowest = 1f
        for (block in 0 until (seconds * 100).toInt()) {
            for (i in 0 until step) buf[i] = sound((block * step + i) / rate.toDouble()).toFloat().coerceIn(-1f, 1f)
            lowest = minOf(lowest, guard.process(buf, step, rate))
        }
        return lowest
    }

    private fun tone(t: Double, hz: Double) = sin(2 * PI * hz * t)

    /** A voice: a gliding pitch with harmonics shaped by vowel resonances, in syllables with breath noise. */
    private fun voice(): (Double) -> Double {
        val noise = Random(7)
        var phase = 0.0
        return { t ->
            val pitch = 150 + 35 * sin(2 * PI * 0.7 * t)
            phase += 2 * PI * pitch / rate
            val syllable = max(0.0, sin(2 * PI * 2.2 * t))
            val vowel = if ((t * 2.2).toInt() % 2 == 0) 700.0 to 1200.0 else 350.0 to 2300.0
            var v = 0.0
            for (k in 1..24) {
                val f = pitch * k
                val shape = exp(-((f - vowel.first) / 180).let { it * it }) + 0.6 * exp(-((f - vowel.second) / 250).let { it * it }) + 0.25 / k
                v += shape * sin(phase * k)
            }
            syllable * v * 0.22 + noise.nextDouble(-0.004, 0.004)
        }
    }

    @Test
    fun silencesASteadyHowl() {
        assertEquals(0f, lowestGain(HowlGuard(), 1.0) { 0.5 * tone(it, 2800.0) }, 0f)
    }

    @Test
    fun silencesTheRisingRepeatedNoteFromTheBugReport() {
        // Pulses about three times a second, climbing in pitch and getting louder.
        var phase = 0.0
        val guard = HowlGuard()
        val lowest = lowestGain(guard, 3.0) { t ->
            phase += 2 * PI * (1800 + 500 * t) / rate
            val pulse = if ((t * 3) % 1.0 < 0.65) 1.0 else 0.0
            pulse * minOf(0.8, 0.05 + 0.25 * t) * sin(phase)
        }
        assertEquals(0f, lowest, 0f)
        assertTrue(guard.tripped)
    }

    @Test
    fun leavesSpeechAlone() {
        assertEquals(1f, lowestGain(HowlGuard(), 12.0, voice()), 0f)
    }

    @Test
    fun leavesMusicAlone() {
        val notes = listOf(262.0, 330.0, 392.0, 523.0, 659.0, 784.0)
        val lowest = lowestGain(HowlGuard(HowlDetector.HOLD_MUSIC_MS), 12.0) { t ->
            val beat = (t * 3) % 1.0
            val lead = notes[(t * 3).toInt() % notes.size] * 2
            0.25 * exp(-2 * beat) * (tone(t, lead) + 0.4 * tone(t, lead * 2)) +
                0.12 * (tone(t, 131.0) + tone(t, 165.0) + tone(t, 196.0)) + 0.05 * exp(-20 * beat) * tone(t, 90.0)
        }
        assertEquals(1f, lowest, 0f)
    }

    @Test
    fun ignoresQuietTones() {
        assertEquals(1f, lowestGain(HowlGuard(), 3.0) { 0.004 * tone(it, 3000.0) }, 0f)
    }

    @Test
    fun soundComesBackGentlyAndInFull() {
        val guard = HowlGuard()
        lowestGain(guard, 0.5) { 0.5 * tone(it, 2500.0) }
        assertEquals(0f, guard.gain, 0f)
        lowestGain(guard, 2.0) { 0.0 }
        assertTrue("still careful, was ${guard.gain}", guard.gain in 0.3f..0.75f)
        assertTrue(guard.tripped)
        lowestGain(guard, 35.0) { 0.0 }
        assertEquals(1f, guard.gain, 0f)
        assertFalse(guard.tripped)
    }

    /**
     * Two phones in one room: the host's mic hears the viewer's speaker [loop] times as loud as it was played,
     * strongest around 2.5 kHz as small speakers are, 200 ms later. Returns how loud the last second is.
     */
    private fun room(loop: Double, guard: HowlGuard?): Double {
        val delay = rate / 5
        val air = FloatArray(delay)
        var at = 0
        val speech = voice()
        val buf = FloatArray(step)
        // A resonance at 2.5 kHz with a gain of 1 at its peak.
        val r = 0.985
        val w = 2 * PI * 2500 / rate
        var y1 = 0.0
        var y2 = 0.0
        var x1 = 0.0
        var x2 = 0.0
        val norm = (1 - r * r) / 2
        var gain = 1f
        var energy = 0.0
        val seconds = 14
        for (block in 0 until seconds * 100) {
            for (i in 0 until step) {
                val t = (block * step + i) / rate.toDouble()
                val heard = air[at].toDouble()
                val y = norm * (heard - x2) + 2 * r * kotlin.math.cos(w) * y1 - r * r * y2
                x2 = x1; x1 = heard; y2 = y1; y1 = y
                val talking = if (t < 6) 0.3 * speech(t) else 0.0
                buf[i] = (talking + loop * y).coerceIn(-1.0, 1.0).toFloat()
                air[at] = buf[i] * gain
                at = (at + 1) % delay
            }
            if (guard != null) gain = guard.process(buf, step, rate)
            if (block >= (seconds - 1) * 100) for (v in buf) energy += v * v
        }
        return sqrt(energy / rate)
    }

    @Test
    fun breaksTheLoopBetweenTwoPhonesInOneRoom() {
        val without = room(loop = 3.0, guard = null)
        val with = room(loop = 3.0, guard = HowlGuard())
        assertTrue("the room really does howl without the guard, was $without", without > 0.5)
        assertTrue("the guard keeps it quiet, was $with", with < 0.05)
    }

    @Test
    fun detectorSurvivesOddInput() {
        val d = HowlDetector()
        assertFalse(d.push(FloatArray(10), 500, rate))
        assertFalse(d.push(FloatArray(480), 480, 0))
        assertTrue(abs(d.levelDb - HowlDetector.SILENCE_DB) < 0.01f)
    }
}
