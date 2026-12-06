# FloppyWings

Native Android game — no game engine, no web view: Kotlin + hardware-accelerated `Canvas` on a
`SurfaceView`, VSync-locked with `Choreographer` at up to 120 Hz.

## Playing

Tap anywhere to flap. Fly through the gap between the stone monoliths, collect the gold bonus rings
(+2 points), and beat your best score. Passing biome thresholds shifts the whole world from the Green
Valley to the Copper Canyon at 25 points and on to the Aurora Night at 50.

| Where | What |
| --- | --- |
| Title screen | pick a bird skin (Sunburst / Cobalt / Scarlet), start, or just tap to fly |
| In game | `VIB` toggles haptics (`NO VIB` when off), `SFX` toggles sound (`MUTE` when off), `||` pauses while flying |
| Paused | resume, restart or go back to the title |
| Game over | medal for 10 / 20 / 30 / 40 points, score, best score, play again |

## Project layout

- `app/src/main/java/com/floppywing/game/MainActivity.kt` — edge-to-edge immersive host
- `ui/GameSurfaceView.kt` — VSync loop, hardware canvas, touch → world coordinates
- `engine/GameEngine.kt` — frame-delta-clamped simulation: gravity, pipes, rings, difficulty ramp,
  hitstop, shake, `SharedPreferences` best score and skin
- `engine/ParticlePool.kt` — pre-allocated particles, zero allocation per frame
- `render/GameRenderer.kt` — the game drawn with cached paints, shaders, paths and pre-baked monolith
  bitmaps; the bird is layered vector art (fanned tail feathers, crest lobes, glossy body, shaded belly
  and breast feathers, two-piece beak, lidded eye with catchlights, contact shadow). The HD biome
  backdrops and ground come from `res/drawable-nodpi` and already carry the clouds, stars, spires and
  grass, so none of those is drawn again on top
- `audio/SoundSynthEngine.kt` — sound effects synthesised as PCM at startup and played through
  `AudioTrack`, so no audio files are shipped
- `audio/HapticEngine.kt` — vibration primitives off the render thread

## Building

Android Studio: open the project root, let Gradle sync (Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21,
compileSdk 35, minSdk 24), then Run.

Command line:

```sh
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease      # unsigned, needs your own signing config
```

## CI

`.github/workflows/android.yml` builds the debug APK on every push to `main` and also compiles the
unsigned release build, so R8 shrinking and resource shrinking stay green. Open the run's page on
GitHub and download `FloppyWing-debug-apk` from its Artifacts to install the APK on a device
(`adb install app-debug.apk`, or copy it to the phone and allow installing from that source).
