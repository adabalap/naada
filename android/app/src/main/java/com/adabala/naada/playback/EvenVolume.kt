package com.adabala.naada.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Two things on the way to the speaker:
 *
 * 1. Even volume — a slow automatic gain. It listens to how loud the music
 *    has been over the last few seconds and nudges it toward one level, so a
 *    quiet 1980s film song and a loud new release sit at about the same
 *    volume. It moves slowly (seconds, not milliseconds) so the music's own
 *    dynamics survive, never boosts silence, and a soft limiter keeps
 *    boosted peaks from clipping.
 *
 * 2. Fades — a gain the player service sets near the end and start of songs
 *    ([fadeTarget]), applied smoothly here so it never clicks.
 *
 * Works on 16-bit PCM (ExoPlayer's normal output).
 */
@OptIn(UnstableApi::class)
class EvenVolumeProcessor : BaseAudioProcessor() {
    @Volatile var evenVolume: Boolean = true
    /** 0..1, set by the service for fades between songs. */
    @Volatile var fadeTarget: Float = 1f

    private var rate = 44_100
    private var channels = 2
    private var envelope = TARGET_RMS        // recent loudness (0..1 of full scale)
    private var gain = 1f                    // even-volume gain in use
    private var fade = 1f                    // fade gain in use

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Anything but 16-bit PCM passes through untouched rather than failing playback.
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = 2 * channels
        val frames = inputBuffer.remaining() / frameBytes
        if (frames == 0) { inputBuffer.position(inputBuffer.limit()); return }
        val out = replaceOutputBuffer(frames * frameBytes)
        val start = inputBuffer.position()

        // 1) How loud is this block?
        var sum = 0.0
        for (i in 0 until frames * channels) {
            val v = inputBuffer.getShort(start + i * 2) / 32768.0
            sum += v * v
        }
        val rms = sqrt(sum / (frames * channels)).toFloat()
        val blockSec = frames.toFloat() / rate

        // 2) Follow loudness slowly; ignore near-silence (intros, gaps) so it isn't boosted.
        if (rms > GATE) {
            val a = blockSec / (blockSec + ENVELOPE_SECONDS)
            envelope += (rms - envelope) * a
        }
        val wanted = if (evenVolume) (TARGET_RMS / envelope.coerceAtLeast(1e-4f)).coerceIn(MIN_GAIN, MAX_GAIN) else 1f
        val g0 = gain
        val g1 = g0 + (wanted - g0) * (blockSec / (blockSec + GAIN_SECONDS))
        val f0 = fade
        val f1 = f0 + (fadeTarget.coerceIn(0f, 1f) - f0) * (blockSec / (blockSec + FADE_SMOOTH_SECONDS))

        // 3) Apply, ramping across the block, with a soft limiter above ~-1 dB.
        for (f in 0 until frames) {
            val t = f.toFloat() / frames
            val k = (g0 + (g1 - g0) * t) * (f0 + (f1 - f0) * t)
            for (c in 0 until channels) {
                val idx = start + (f * channels + c) * 2
                var v = inputBuffer.getShort(idx) / 32768f * k
                if (abs(v) > KNEE) v = (if (v > 0) 1 else -1) * (KNEE + (1 - KNEE) * tanh((abs(v) - KNEE) / (1 - KNEE)))
                out.putShort((v * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        gain = g1
        fade = f1
        // Report what actually leaves the app, so the wake-up screen can tell real sound from silence.
        level = rms * g1 * f1
        if (level > 0.002f) lastSoundAtMs = System.currentTimeMillis()
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onReset() {
        envelope = TARGET_RMS
        gain = 1f
        fade = 1f
    }

    companion object {
        /** Loudness of the audio just sent to the speaker (0..1). */
        @Volatile @JvmStatic var level: Float = 0f
        /** When audible audio last left the app. */
        @Volatile @JvmStatic var lastSoundAtMs: Long = 0L
        private const val TARGET_RMS = 0.11f          // about -19 dBFS: comfortable, leaves headroom
        private const val GATE = 0.01f                // below this is treated as silence
        private const val MIN_GAIN = 0.5f             // at most −6 dB
        private const val MAX_GAIN = 2.8f             // at most +9 dB
        private const val ENVELOPE_SECONDS = 3f
        private const val GAIN_SECONDS = 1.5f
        private const val FADE_SMOOTH_SECONDS = 0.15f
        private const val KNEE = 0.89f                // ≈ −1 dBFS
    }
}
