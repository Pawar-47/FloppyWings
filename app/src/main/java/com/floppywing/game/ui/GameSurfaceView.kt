package com.floppywing.game.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.floppywing.game.audio.HapticEngine
import com.floppywing.game.audio.SoundSynthEngine
import com.floppywing.game.engine.BirdSkin
import com.floppywing.game.engine.GameEngine
import com.floppywing.game.engine.GameState
import com.floppywing.game.render.GameRenderer

/**
 * VSync-synchronized SurfaceView supporting 60-120Hz hardware-accelerated rendering.
 */
@SuppressLint("ViewConstructor")
class GameSurfaceView(context: Context) :
    SurfaceView(context),
    SurfaceHolder.Callback,
    Choreographer.FrameCallback {

    private val soundEngine = SoundSynthEngine(context)
    private val hapticEngine = HapticEngine(context)
    private val gameEngine = GameEngine(context, soundEngine, hapticEngine)
    private val renderer = GameRenderer(context)

    private var surfaceReady = false
    private var running = false
    private var lastFrameNanos = 0L
    private var safeTopPx = 0

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
    }

    fun updateSafeTopInset(topPx: Int) {
        safeTopPx = topPx
        if (width > 0 && height > 0) {
            gameEngine.setViewportSize(width, height, safeTopPx)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        // Surface.setFrameRate arrived in API 31; older devices simply stay on their default mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                holder.surface.setFrameRate(
                    120f,
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            }
        }
        gameEngine.setViewportSize(width, height, safeTopPx)
        startLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        gameEngine.setViewportSize(width, height, safeTopPx)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        stopLoop()
    }

    fun onHostResume() {
        if (surfaceReady) startLoop()
    }

    fun onHostPause() {
        gameEngine.pauseIfPlaying()
        stopLoop()
    }

    fun onHostDestroy() {
        surfaceReady = false
        stopLoop()
        soundEngine.release()
        hapticEngine.release()
        renderer.release()
    }

    private fun startLoop() {
        if (running) return
        running = true
        lastFrameNanos = System.nanoTime()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopLoop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running || !surfaceReady) return

        val rawDt = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
        lastFrameNanos = frameTimeNanos

        gameEngine.update(rawDt)
        drawFrame()

        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun drawFrame() {
        if (!surfaceReady || width <= 0 || height <= 0) return
        var canvas: Canvas? = null
        try {
            canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                holder.lockHardwareCanvas()
            } else {
                holder.lockCanvas()
            }
            if (canvas != null) {
                renderer.render(canvas, gameEngine, width, height)
            }
        } catch (_: Throwable) {
            // Surface may be tearing down concurrently
        } finally {
            if (canvas != null) {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            return true
        }

        val scale = height.toFloat() / GameEngine.WORLD_HEIGHT
        val wx = event.x / scale
        val wy = event.y / scale

        when (gameEngine.state) {
            GameState.TITLE_MENU -> {
                if (renderer.hapticButtonRect.contains(wx, wy)) {
                    hapticEngine.toggleEnabled()
                    return true
                }
                if (renderer.muteButtonRect.contains(wx, wy)) {
                    soundEngine.toggleMute()
                    return true
                }
                val skins = BirdSkin.entries
                for (i in skins.indices) {
                    if (renderer.skinRects[i].contains(wx, wy)) {
                        gameEngine.selectSkin(skins[i])
                        return true
                    }
                }
                gameEngine.beginFromTitle()
            }
            GameState.READY, GameState.PLAYING -> {
                when {
                    renderer.hapticButtonRect.contains(wx, wy) -> hapticEngine.toggleEnabled()
                    renderer.muteButtonRect.contains(wx, wy) -> soundEngine.toggleMute()
                    renderer.pauseButtonRect.contains(wx, wy) -> gameEngine.togglePause()
                    else -> gameEngine.triggerFlap()
                }
            }
            GameState.PAUSED -> {
                when {
                    renderer.resumeButtonRect.contains(wx, wy) -> gameEngine.togglePause()
                    renderer.restartButtonRect.contains(wx, wy) -> gameEngine.restart()
                    renderer.homeButtonRect.contains(wx, wy) -> gameEngine.returnToTitle()
                }
            }
            GameState.GAME_OVER -> {
                if (renderer.restartButtonRect.contains(wx, wy)) {
                    gameEngine.restart()
                }
            }
        }
        return true
    }
}
