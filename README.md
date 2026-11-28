# Lunar Descent

A retro lunar-lander game for Android, styled after early-90s DOS PC games
(320-pixel-wide chunky graphics, a 16-color IBM PC palette, a blocky bitmap
font and PC-speaker sound effects). Everything is drawn and synthesized in
code, so it **runs completely offline** and asks for no network permission.

Built and tuned for the **Pixel 10 Pro Fold**: the layout adapts to the front
screen and the inner folding screen in portrait or landscape, and the game
keeps running when you fold or unfold the phone.

## Install on your phone

1. Open this repo's **Releases** page on your phone and download
   `LunarDescent.apk` from the latest release.
2. Tap the downloaded file. If Android asks, allow your browser or Files app to
   *install unknown apps*.
3. Launch **Lunar Descent** from your app drawer.

Every push to `main` builds the APK on GitHub Actions and publishes it as
the release for the app's current `versionName` (in `app/build.gradle.kts`).
To publish a new release, bump `versionName` (and `versionCode`).

## How to play

Land the module gently on one of the flat pads. Narrow pads have higher score
multipliers (X2 to X5).

A safe landing needs all of the following:

| | Limit |
|---|---|
| Vertical speed | under 3 m/s (up to 4.5 counts as a *hard* landing) |
| Horizontal speed | under 2 m/s |
| Tilt | under 10° |

* **Perfect landing**: 100 × multiplier points and +150 fuel
* **Good landing**: 50 × multiplier points and +75 fuel
* **Hard landing**: 15 × multiplier points
* **Crash**: costs 200 fuel, and you retry the same terrain

The game ends when you run out of fuel. Each level adds more sideways drift,
rougher terrain and fewer pads.

## Settings

* **Style**: *CGA Vector* (4-color line art), *EGA 16-Color* (filled,
  dithered terrain) or *Green Mono* (green-phosphor monitor)
* **Controls**: *Buttons* (rotate left/right and thrust) or *Tilt* (tilt the
  phone to steer; touch the playfield or the thrust button to fire the engine)
* **Sound**, **Vibration**, **Scanlines**

## Building from source

Requirements: JDK 17+ and the Android SDK (platform 35).

```sh
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

`./gradlew testDebugUnitTest` renders screenshots of the game at the Pixel 10
Pro Fold's screen resolutions into `app/build/screens/`.

### Signing

Without signing secrets, release builds are signed with a debug key, which is
fine for sideloading. Each CI run gets a different debug key, though, so to
update the app over an existing install, add these repository secrets so every
build uses the same key:

* `KEYSTORE_BASE64`: your `.jks` keystore, base64-encoded
* `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`

## Project layout

| File | Purpose |
|---|---|
| `Game.kt` | physics, landing rules, scoring, game states |
| `Terrain.kt` | random terrain and landing-pad generation |
| `Renderer.kt` | low-res framebuffer rendering, adaptive layout, HUD, menus |
| `PixelFont.kt` | 5×7 bitmap font |
| `Palette.kt` | CGA / EGA / mono color schemes |
| `Sound.kt` | real-time square-wave/noise synthesizer |
| `GameView.kt` | game loop thread and multi-touch input |
| `MainActivity.kt` | fullscreen, tilt sensor, haptics, lifecycle |
