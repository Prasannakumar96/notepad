package app.checkmate.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import app.checkmate.core.Flags
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class Sfx { Move, MoveOpponent, Capture, Castle, Check, Promote, GameStart, GameEnd, Illegal, Correct, Wrong, Tick, Notify }

/**
 * Original sound set, synthesized on first launch (no third-party audio files):
 * wooden "thock" for moves, layered clacks for captures, a bell ping for check, chimes for results.
 */
class Sounds(private val context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()
    private val ids = HashMap<Sfx, Int>()
    @Volatile var enabled: Boolean = true
    @Volatile var volume: Float = 0.9f

    fun load() {
        val dir = File(context.cacheDir, "sfx_v2").apply { mkdirs() }
        for (s in Sfx.entries) {
            val f = File(dir, s.name.lowercase() + ".wav")
            if (!f.exists() || f.length() < 100) writeWav(f, Synth.render(s))
            ids[s] = pool.load(f.absolutePath, 1)
        }
    }

    fun play(s: Sfx, rate: Float = 1f) {
        if (!enabled) return
        val id = ids[s] ?: return
        pool.play(id, volume, volume, 1, 0, rate)
    }

    /** Plays the right sound for a move given its flags. */
    fun move(flags: Int, mine: Boolean) {
        when {
            flags and Flags.CHECKMATE != 0 -> { play(if (flags and Flags.CAPTURE != 0) Sfx.Capture else Sfx.Move); play(Sfx.GameEnd) }
            flags and Flags.CHECK != 0 -> play(Sfx.Check)
            flags and Flags.PROMOTION != 0 -> play(Sfx.Promote)
            flags and Flags.CASTLE != 0 -> play(Sfx.Castle)
            flags and Flags.CAPTURE != 0 -> play(Sfx.Capture)
            else -> play(if (mine) Sfx.Move else Sfx.MoveOpponent)
        }
    }

    private fun writeWav(f: File, samples: FloatArray) {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (x in samples) data.putShort((x.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(Synth.SR); putInt(Synth.SR * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data.capacity())
        }
        FileOutputStream(f).use { it.write(header.array()); it.write(data.array()) }
    }
}

private object Synth {
    const val SR = 44100

    private fun buf(seconds: Double) = FloatArray((seconds * SR).toInt())

    /** Damped modal "wood on wood" impact. */
    private fun thock(b: FloatArray, startSec: Double, pitch: Double = 1.0, gain: Double = 1.0, bright: Double = 1.0, seed: Int = 1) {
        val start = (startSec * SR).toInt()
        val modes = arrayOf(
            doubleArrayOf(165.0, 0.034, 0.95),
            doubleArrayOf(395.0, 0.020, 0.55),
            doubleArrayOf(930.0, 0.011, 0.32 * bright),
            doubleArrayOf(2050.0, 0.006, 0.22 * bright),
            doubleArrayOf(3400.0, 0.003, 0.12 * bright),
        )
        val rnd = Random(seed)
        var lp = 0.0
        val len = (0.16 * SR).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= b.size) break
            val t = i.toDouble() / SR
            val attack = (t / 0.0006).coerceAtMost(1.0)
            var v = 0.0
            for (m in modes) v += m[2] * sin(2 * PI * m[0] * pitch * t) * exp(-t / m[1])
            // short filtered noise burst for the contact click
            val n = rnd.nextDouble() * 2 - 1
            lp += (n - lp) * (0.35 * bright).coerceAtMost(0.9)
            v += 0.55 * lp * exp(-t / 0.0035)
            b[idx] += (v * attack * gain).toFloat()
        }
    }

    /** Bell-like tone with a few harmonics. */
    private fun tone(b: FloatArray, startSec: Double, freq: Double, dur: Double, decay: Double, gain: Double, harmonics: Double = 0.35) {
        val start = (startSec * SR).toInt()
        val len = (dur * SR).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= b.size) break
            val t = i.toDouble() / SR
            val attack = (t / 0.004).coerceAtMost(1.0)
            val release = ((dur - t) / 0.02).coerceIn(0.0, 1.0)
            val v = sin(2 * PI * freq * t) +
                harmonics * sin(2 * PI * freq * 2.0 * t) * exp(-t / (decay * 0.5)) +
                harmonics * 0.35 * sin(2 * PI * freq * 3.01 * t) * exp(-t / (decay * 0.3))
            b[idx] += (v * exp(-t / decay) * attack * release * gain).toFloat()
        }
    }

    private fun normalize(b: FloatArray, peak: Float = 0.85f): FloatArray {
        val m = b.maxOf { abs(it) }
        if (m > 0) for (i in b.indices) b[i] = b[i] / m * peak
        return b
    }

    private fun note(semitonesFromA4: Int) = 440.0 * Math.pow(2.0, semitonesFromA4 / 12.0)

    fun render(s: Sfx): FloatArray = when (s) {
        Sfx.Move -> buf(0.18).also { thock(it, 0.0, 1.0, 1.0, 1.0, 3) }.let { normalize(it, 0.8f) }
        Sfx.MoveOpponent -> buf(0.18).also { thock(it, 0.0, 0.88, 1.0, 0.8, 5) }.let { normalize(it, 0.75f) }
        Sfx.Capture -> buf(0.22).also {
            thock(it, 0.0, 1.25, 0.9, 1.6, 7)
            thock(it, 0.022, 1.05, 1.0, 1.3, 11)
        }.let { normalize(it, 0.9f) }
        Sfx.Castle -> buf(0.28).also {
            thock(it, 0.0, 1.0, 1.0, 1.0, 13)
            thock(it, 0.085, 1.12, 0.8, 1.1, 17)
        }.let { normalize(it, 0.85f) }
        Sfx.Check -> buf(0.42).also {
            thock(it, 0.0, 1.1, 1.0, 1.3, 19)
            tone(it, 0.015, note(15), 0.4, 0.12, 0.35, 0.5) // C6 ping
        }.let { normalize(it, 0.85f) }
        Sfx.Promote -> buf(0.5).also {
            thock(it, 0.0, 1.0, 0.8, 1.0, 23)
            tone(it, 0.03, note(12), 0.16, 0.08, 0.3)
            tone(it, 0.11, note(16), 0.16, 0.08, 0.3)
            tone(it, 0.19, note(19), 0.3, 0.15, 0.35)
        }.let { normalize(it, 0.8f) }
        Sfx.GameStart -> buf(0.55).also {
            tone(it, 0.0, note(10), 0.25, 0.12, 0.4, 0.25)
            tone(it, 0.14, note(15), 0.4, 0.2, 0.45, 0.25)
        }.let { normalize(it, 0.7f) }
        Sfx.GameEnd -> buf(1.1).also {
            tone(it, 0.0, note(3), 1.0, 0.45, 0.35, 0.2)
            tone(it, 0.06, note(7), 1.0, 0.45, 0.3, 0.2)
            tone(it, 0.12, note(10), 1.0, 0.45, 0.3, 0.2)
            tone(it, 0.18, note(15), 0.9, 0.4, 0.25, 0.2)
        }.let { normalize(it, 0.75f) }
        Sfx.Illegal -> buf(0.16).also {
            tone(it, 0.0, 150.0, 0.14, 0.06, 0.6, 0.8)
            tone(it, 0.0, 157.0, 0.14, 0.06, 0.5, 0.8)
        }.let { normalize(it, 0.6f) }
        Sfx.Correct -> buf(0.6).also {
            tone(it, 0.0, note(19), 0.25, 0.12, 0.4)
            tone(it, 0.09, note(24), 0.5, 0.22, 0.45)
        }.let { normalize(it, 0.75f) }
        Sfx.Wrong -> buf(0.45).also {
            tone(it, 0.0, note(0), 0.2, 0.1, 0.4, 0.5)
            tone(it, 0.12, note(-4), 0.32, 0.14, 0.45, 0.5)
        }.let { normalize(it, 0.7f) }
        Sfx.Tick -> buf(0.05).also { thock(it, 0.0, 2.6, 0.5, 2.0, 29) }.let { normalize(it, 0.45f) }
        Sfx.Notify -> buf(0.35).also { tone(it, 0.0, note(14), 0.3, 0.12, 0.4) }.let { normalize(it, 0.6f) }
    }
}
