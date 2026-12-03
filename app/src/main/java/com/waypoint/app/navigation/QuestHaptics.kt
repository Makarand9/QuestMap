package com.waypoint.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Smart navigation haptics + high-quality synthesized arrival accomplishment chime.
 * Works across full map, OLED Power Saver, and pocket/bike navigation.
 */
object QuestHaptics {

    fun vibrateForManeuver(context: Context, maneuver: Maneuver?) {
        if (maneuver == null) return
        when (maneuver.type) {
            "arrive" -> vibrateArrival(context)
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" ->
                playWaveform(context, longArrayOf(0, 45, 55, 45, 55, 45), intArrayOf(0, 170, 0, 170, 0, 210))
            else -> when (maneuver.modifier) {
                "uturn" ->
                    playWaveform(context, longArrayOf(0, 50, 60, 50, 60, 50), intArrayOf(0, 180, 0, 180, 0, 220))
                "left", "sharp left", "slight left" ->
                    // Left turn: 2 crisp short pulses
                    playWaveform(context, longArrayOf(0, 60, 75, 60), intArrayOf(0, 190, 0, 210))
                "right", "sharp right", "slight right" ->
                    // Right turn: 1 firm longer pulse
                    playWaveform(context, longArrayOf(0, 145), intArrayOf(0, 210))
                else ->
                    playWaveform(context, longArrayOf(0, 45), intArrayOf(0, 140))
            }
        }
    }

    fun vibrateOffRoute(context: Context) {
        playWaveform(context, longArrayOf(0, 90, 70, 130), intArrayOf(0, 200, 0, 240))
    }

    fun vibrateSpeedWarning(context: Context) {
        playWaveform(context, longArrayOf(0, 55), intArrayOf(0, 175))
    }

    fun vibrateArrival(context: Context) {
        // Celebratory 3-pulse accomplishment pattern
        playWaveform(context, longArrayOf(0, 55, 55, 70, 65, 160), intArrayOf(0, 160, 0, 200, 0, 255))
    }

    fun playArrivalAccomplishmentSound(context: Context, scope: CoroutineScope) {
        val audioManager = context.getSystemService(AudioManager::class.java)
        if (audioManager != null && audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        scope.launch(Dispatchers.IO) {
            runCatching {
                val sampleRate = 44100
                // Warm rising major-9th accomplishment chime (C5 -> E5 -> G5 -> C6)
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
                val startsSec = doubleArrayOf(0.00, 0.11, 0.22, 0.34)
                val decays = doubleArrayOf(6.5, 6.0, 5.5, 3.2)
                val totalSec = 1.25
                val totalSamples = (sampleRate * totalSec).toInt()
                val pcm = ShortArray(totalSamples)

                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    var mix = 0.0
                    for (n in notes.indices) {
                        val dt = t - startsSec[n]
                        if (dt >= 0.0) {
                            val attack = (dt / 0.008).coerceIn(0.0, 1.0)
                            val env = attack * exp(-decays[n] * dt)
                            val f = notes[n]
                            // Pure fundamental + soft octave shimmer
                            val wave = sin(2.0 * PI * f * dt) * 0.78 +
                                sin(2.0 * PI * (f * 2.0) * dt) * 0.18 +
                                sin(2.0 * PI * (f * 3.0) * dt) * 0.04
                            mix += wave * env * 0.34
                        }
                    }
                    val clamped = mix.coerceIn(-0.95, 0.95)
                    pcm[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
                }

                val byteCount = pcm.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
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
                    .setBufferSizeInBytes(byteCount)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((totalSec * 1000).toLong() + 120L)
                track.stop()
                track.release()
            }
        }
    }

    private fun playWaveform(context: Context, timings: LongArray, amplitudes: IntArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            vibrator.vibrate(effect)
        }
    }
}
