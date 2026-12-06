# Floppy Wing — Native Kotlin Android Studio Project

## Opening & Building in Android Studio
1. Extract the exported archive to a local folder.
2. Open **Android Studio** -> **Open** and select this root folder (`FloppyWing`).
3. Wait for Gradle Sync to finish (uses Kotlin 2.0.21, AGP 8.7.3, compileSdk 35, minSdk 24).
4. Click **Run** (`Shift+F10`) to install on a connected Android device or Emulator, or **Build -> Generate Signed Bundle / APK** to compile a standalone release APK.

## Architecture
- `MainActivity.kt`: Edge-to-edge immersive fullscreen host with lifecycle management.
- `GameSurfaceView.kt`: VSync-locked `Choreographer.FrameCallback` + hardware-accelerated `SurfaceView.lockHardwareCanvas()`.
- `GameEngine.kt`: Frame-delta-clamped 60+ FPS physics, input buffering, hitstop, camera shake, difficulty ramp, and `SharedPreferences` best score.
- `GameRenderer.kt`: Zero-allocation HD `Canvas` rendering (pre-cached `Paint`/`Shader`/`Path`, dynamic Day/Dusk/Night cycle, parallax scenery, specular pipes, articulated bird).
- `ParticlePool.kt`: Pre-allocated 128-slot ring buffer for zero-GC-stutter particles.
- `SoundSynthEngine.kt`: Built-in PCM synthesized arcade sound effects via `AudioTrack` (no external media assets required).
