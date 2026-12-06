package com.floppywing.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural PCM audio synthesizer backed by low-latency AudioTrack.
 * Generates arcade SFX at startup in memory with zero external media file dependencies.
 */
class SoundSynthEngine(context: Context) {

    private val prefs = context.getSharedPreferences("floppy_wing_prefs", Context.MODE_PRIVATE)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    var isMuted: Boolean = prefs.getBoolean("muted", false)
        private set

    private val sampleRate = 22050
    private val flapTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeFlap()) }.getOrNull()
    private val scoreTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeScore()) }.getOrNull()
    private val milestoneTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeMilestone()) }.getOrNull()
    private val ringTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeRing()) }.getOrNull()
    private val hitTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeHit()) }.getOrNull()
    private val clickTrack: AudioTrack? = runCatching { buildStaticTrack(synthesizeClick()) }.getOrNull()

    fun toggleMute(): Boolean {
        isMuted = !isMuted
        prefs.edit().putBoolean("muted", isMuted).apply()
        if (!isMuted) playClick()
        return isMuted
    }

    fun playFlap() {
        if (!isMuted) playTrackAsync(flapTrack)
    }

    fun playScore(score: Int) {
        if (isMuted) return
        if (score > 0 && score % 10 == 0) {
            playTrackAsync(milestoneTrack)
        } else {
            playTrackAsync(scoreTrack)
        }
    }

    fun playRingBonus() {
        if (!isMuted) playTrackAsync(ringTrack)
    }

    fun playHit() {
        if (!isMuted) playTrackAsync(hitTrack)
    }

    fun playClick() {
        if (!isMuted) playTrackAsync(clickTrack)
    }

    @Volatile
    private var released = false

    fun release() {
        if (released) return
        released = true
        runCatching {
            executor.execute {
                runCatching { flapTrack?.release() }
                runCatching { scoreTrack?.release() }
                runCatching { milestoneTrack?.release() }
                runCatching { ringTrack?.release() }
                runCatching { hitTrack?.release() }
                runCatching { clickTrack?.release() }
            }
        }
        executor.shutdown()
    }

    private fun playTrackAsync(track: AudioTrack?) {
        if (track == null || released || executor.isShutdown) return
        runCatching {
            executor.execute {
                runCatching {
                    if (track.state != AudioTrack.STATE_INITIALIZED) return@execute
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.stop()
                    }
                    track.reloadStaticData()
                    track.play()
                }
            }
        }
    }

    private fun buildStaticTrack(pcm: ShortArray): AudioTrack {
        val byteLen = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(byteLen)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        return track
    }

    private fun synthesizeFlap(): ShortArray {
        val duration = 0.11f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            val progress = t / duration
            val freq = 240.0 + 260.0 * progress
            phase += 2.0 * PI * freq / sampleRate
            val env = sin(PI * progress).toFloat() * (1f - progress * 0.4f)
            val noise = (Random.nextFloat() * 2f - 1f) * 0.18f
            val sample = (sin(phase).toFloat() * 0.35f + noise) * env * 0.45f
            out[i] = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeScore(): ShortArray {
        val duration = 0.28f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        var p1 = 0.0
        var p2 = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            p1 += 2.0 * PI * 987.77 / sampleRate
            p2 += 2.0 * PI * 1318.51 / sampleRate
            val env1 = if (t < 0.09f) exp(-t * 24.0).toFloat() else 0f
            val env2 = if (t >= 0.06f) exp(-(t - 0.06) * 14.0).toFloat() else 0f
            val sample = (sin(p1).toFloat() * env1 * 0.35f + sin(p2).toFloat() * env2 * 0.42f)
            out[i] = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeMilestone(): ShortArray {
        val notes = doubleArrayOf(587.33, 739.99, 880.0, 1174.66)
        val duration = 0.38f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        val phases = DoubleArray(notes.size)
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            var sum = 0f
            for (n in notes.indices) {
                val start = n * 0.055f
                if (t >= start) {
                    phases[n] += 2.0 * PI * notes[n] / sampleRate
                    val env = exp(-(t - start) * 12.0).toFloat()
                    sum += sin(phases[n]).toFloat() * env * 0.22f
                }
            }
            out[i] = (sum.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeRing(): ShortArray {
        val notes = doubleArrayOf(1046.5, 1318.51, 1567.98)
        val duration = 0.28f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        val phases = DoubleArray(notes.size)
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            var sum = 0f
            for (n in notes.indices) {
                val start = n * 0.04f
                if (t >= start) {
                    phases[n] += 2.0 * PI * notes[n] / sampleRate
                    val env = exp(-(t - start) * 15.0).toFloat()
                    sum += sin(phases[n]).toFloat() * env * 0.24f
                }
            }
            out[i] = (sum.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeHit(): ShortArray {
        val duration = 0.20f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            val freq = 155.0 - 110.0 * (t / duration)
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-t * 16.0).toFloat()
            val thud = sin(phase).toFloat() * 0.65f
            val crunch = (Random.nextFloat() * 2f - 1f) * 0.35f * exp(-t * 28.0).toFloat()
            val sample = (thud + crunch) * env * 0.7f
            out[i] = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeClick(): ShortArray {
        val duration = 0.055f
        val count = (sampleRate * duration).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / sampleRate
            val p = t / duration
            phase += 2.0 * PI * (640.0 + 280.0 * p) / sampleRate
            val env = (1f - p)
            val sample = sin(phase).toFloat() * env * 0.28f
            out[i] = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }
}
