package com.floppywing.game.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors

/**
 * Off-thread hardware haptic engine using pre-allocated VibrationEffect primitives
 * so Choreographer VSync frame timing never stalls.
 */
class HapticEngine(context: Context) {

    private val prefs = context.getSharedPreferences("floppy_wing_prefs", Context.MODE_PRIVATE)
    private val executor = Executors.newSingleThreadExecutor()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        mgr?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    @Volatile
    var isEnabled: Boolean = prefs.getBoolean("haptics_enabled", true)
        private set

    private val flapEffect: VibrationEffect?
    private val scoreEffect: VibrationEffect?
    private val crashEffect: VibrationEffect?

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator != null) {
            flapEffect = if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.55f)
                    .compose()
            } else {
                VibrationEffect.createOneShot(12L, 80)
            }

            scoreEffect = if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.75f)
                    .compose()
            } else {
                VibrationEffect.createOneShot(18L, 120)
            }

            crashEffect = if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f)
                    .compose()
            } else {
                VibrationEffect.createOneShot(48L, 220)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            flapEffect = VibrationEffect.createOneShot(12L, 80)
            scoreEffect = VibrationEffect.createOneShot(18L, 120)
            crashEffect = VibrationEffect.createOneShot(48L, 220)
        } else {
            flapEffect = null
            scoreEffect = null
            crashEffect = null
        }
    }

    fun toggleEnabled(): Boolean {
        isEnabled = !isEnabled
        prefs.edit().putBoolean("haptics_enabled", isEnabled).apply()
        if (isEnabled) playScore()
        return isEnabled
    }

    fun playFlap() = trigger(flapEffect, 12L)
    fun playScore() = trigger(scoreEffect, 18L)
    fun playCrash() = trigger(crashEffect, 48L)

    @Volatile
    private var released = false

    private fun trigger(effect: VibrationEffect?, fallbackMs: Long) {
        if (released || executor.isShutdown || !isEnabled) return
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            executor.execute {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && effect != null) {
                        vib.vibrate(effect)
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(fallbackMs)
                    }
                }
            }
        }
    }

    fun release() {
        released = true
        executor.shutdown()
    }
}
