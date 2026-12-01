# Thor Saver

Thor Saver includes all 37 effects from Omarchy’s ttfx v0.5.1 engine. Each run plays one effect over nine seconds. Behind it, a dim gradient cycles its colors continuously as it sweeps down, up, and down on both screens, at three seconds per pass.

## Preview

Install the APK and open **Thor Saver**. Pick an effect or leave **Random effect** selected, then tap **Preview on both screens**. Tap either screen to close both previews. The preview uses Android’s secondary-display presentation API and works on the Thor without root.

**Edit ASCII art** accepts multiline printable ASCII plus box and block characters. It preserves spacing and accepts up to 80 characters per line and 20 lines. Save to use your artwork, or tap **Use default** to restore the Omarchy wordmark. Custom artwork is generated locally by the bundled ttfx engine. Allow a few seconds for preparation before playback.

## AYN Pixel refresher

Automatic playback requires a rooted device with a framework that supports legacy Xposed modules, such as [Vector](https://github.com/JingMatrix/Vector). This module targets build `Thor_V1.0.0.377_20260206_165408_user` only.

1. Enable **Thor Saver** in the Xposed manager. Scope it only to **Odin Settings** (`com.odin.settings`).
2. Restart the Thor so the module can load with AYN’s persistent settings process.
3. In **Thor settings → OLED Screen Protection**, turn on **Pixel refresher**, apply the setting, and wait for the configured static-screen timeout.

Each trigger picks one effect and starts it on both screens. The module prepares the saved artwork in the background and uses the stock wordmark if a frame set is needed before preparation completes. AYN controls the trigger, countdown, touch dismissal, and teardown. Disable Thor Saver in the Xposed manager and restart to return to the original visual. The custom animation’s impact on image retention has not been measured.

If Odin Settings starts before Vector during boot, install `tools/thor-saver-boot.sh` as an executable Magisk `service.d` script. It checks the firmware and Vector scope, then restarts Odin Settings once if the hooks did not load. Disabling Thor Saver in Vector also disables this restart.

## Source and build

The exported frame sets are included. To regenerate them, run `python3 tools/generate_frames.py /path/to/ttfx` using [ttfx v0.5.1](https://github.com/omacom/ttfx/releases/tag/v0.5.1). Each export samples a single run into 270 playback frames. Matrix and Thunderstorm use shorter opening phases so their closing animation fits the nine-second run. The wordmark is from [Omarchy v4.5.0](https://github.com/omacom/omarchy/blob/v4.5.0/logo.txt). License notices are included in `assets/licenses`.

`tools/build.ps1` builds on Windows with JDK 21, Android SDK Platform 33 and Build Tools 35, and the Xposed API 82 JAR as a compile-only dependency. Create a local test signing key with alias `thor` and password `thor-test`, then pass the paths to `-AndroidJar`, `-BuildTools`, `-JavaHome`, `-XposedApiJar`, `-Keystore`, and `-OutputApk`. Retain the same keystore to install future builds as updates.

The ARM64 engine executable is included. To rebuild it from upstream on x86-64 Linux, install Rust with the `aarch64-unknown-linux-musl` target and Zig, then run `sh tools/build_native.sh /path/to/ttfx-v0.5.1 /path/to/zig`.
