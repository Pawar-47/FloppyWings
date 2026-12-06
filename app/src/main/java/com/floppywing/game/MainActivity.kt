package com.floppywing.game

import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.floppywing.game.ui.GameSurfaceView

class MainActivity : AppCompatActivity() {

    private lateinit var gameSurfaceView: GameSurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        requestHighRefreshRate()

        gameSurfaceView = GameSurfaceView(this)
        ViewCompat.setOnApplyWindowInsetsListener(gameSurfaceView) { _, insets ->
            val cutoutTop = insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top
            gameSurfaceView.updateSafeTopInset(cutoutTop)
            insets
        }
        setContentView(gameSurfaceView)
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        gameSurfaceView.onHostResume()
    }

    override fun onPause() {
        gameSurfaceView.onHostPause()
        super.onPause()
    }

    override fun onDestroy() {
        gameSurfaceView.onHostDestroy()
        super.onDestroy()
    }

    private fun requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val highestMode = currentDisplay?.supportedModes?.maxByOrNull { it.refreshRate }
            if (highestMode != null) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = highestMode.modeId
                window.attributes = attrs
            }
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
