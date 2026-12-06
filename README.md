# FloppyWings

Native Android game — no game engine, no web view: Kotlin + hardware-accelerated `Canvas` on a
`SurfaceView`, VSync-locked with `Choreographer` at up to 120 Hz. Ported from the Android Studio
export in `FloppyWing 2`, which this repository now contains in full.

## Playing

Tap anywhere to flap. Fly through the gap between the stone monoliths, collect the gold bonus rings
(+2 points), and beat your best score. The monoliths start far apart, wide open and slow, then close
in and speed up as you score; from 30 points on, some of them slide up and down. Every 20 points the
world rolls on to the next biome — Meadows, Mountains, Deserts, Iceland — and then cycles back around.

| Where | What |
| --- | --- |
| Title screen | pick a bird skin (Sunburst / Cobalt / Scarlet), start, or just tap to fly |
| In game | round icon buttons for haptics and sound (dimmed and slashed when off), `||` pauses while flying |
| Paused | resume, restart or go back to the title |
| Game over | medal for 10 / 20 / 30 / 40 points, score, best score, play again |

## Art

The scenery is prebuilt: four HD skies and four HD ground strips in `res/drawable-nodpi` already carry
their clouds, suns, stars, aurora, horizon hills and grass band, so the renderer draws each one, and
nothing (no clouds, stars, mist, grass tufts or ground edges) is drawn a second time on top. Each
backdrop has its left edge blended over its right edge once at startup and is then tiled without overlap,
so switching biomes cross-fades with no vertical seam. The ground is shaded for depth with cached
gradients: a warm catch of light on the grass lip, a shadow tucked underneath it, and a falloff into
shadow toward the bottom of the screen. The monolith pillars are cut from the prebuilt
`pillar_stone_copper` stone texture, tinted with the biome's colour so the whole pillar shifts with the
world (not just its capitals and plinth, which are baked once per biome at startup).

The bird is layered vector art, all drawn from the chosen skin's palette: three fanned tail feathers, a
swept crest, a sculpted torso with a belly bib and chest plumage, a lidded eye with iris ring, brow ridge
and dual catchlights, a two-tone beak, an articulated wing with foreshortened depth, and slipstream streaks
during flight.

## Project layout

- `app/src/main/java/com/floppywing/game/MainActivity.kt` — edge-to-edge immersive host
- `ui/GameSurfaceView.kt` — VSync loop, hardware canvas, touch → world coordinates
- `engine/GameEngine.kt` — frame-delta-clamped simulation: gravity, pipes, rings, difficulty ramp,
  hitstop, shake, biome ramp, `SharedPreferences` best score and skin
- `engine/ParticlePool.kt` — pre-allocated particles tinted by the bird skin, zero allocation per frame
- `render/GameRenderer.kt` — the game drawn with cached paints, shaders, paths and pre-baked monolith
  bitmaps; HD biome backdrops and ground come from `res/drawable-nodpi`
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
