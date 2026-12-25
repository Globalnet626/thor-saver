# Thor Saver & Odin Saver

Play one of 37 animated ASCII effects during AYN’s nine-second OLED pixel refresh. Thor plays the same effect on both screens. Odin 3 uses a single landscape display and includes an **ODIN** wordmark.

![ODIN block letters shifting through a rainbow over a moving gradient, recorded on an Odin 3](docs/odin3.gif)

[See the full-screen Odin 3 capture from the native refresher](docs/odin3-refresher.png)

## Choose your build

| Handheld | Build option | Firmware for automatic playback |
| --- | --- | --- |
| AYN Thor | `-Device Thor` (default) | `Thor_V1.0.0.377_20260206_165408_user` |
| AYN Odin 3 | `-Device Odin3` | `Odin3_V1.0.0.187_20260616_193307_user` |

Both builds use `app.thorsaver`. Install the one for your handheld. The module checks the exact firmware before attaching to Odin Settings. On other builds, you can still try the preview.

## Preview without root

Open the app, pick an effect or leave **Random effect** selected, then tap the preview button. Tap the display to close the animation early. On Thor, either screen closes both previews.

On Odin 3, tap **Use ODIN artwork** to save the [block lettering](assets/odin-logo.txt) shown above. Both builds also accept custom artwork through **Edit ASCII art**. Paste up to 20 lines of 80 characters each, including spaces, printable ASCII, box drawing and block characters. **Use default** restores the Omarchy wordmark. The bundled engine renders custom art locally, which can take a few seconds.

## Use AYN’s OLED pixel refresher

Automatic playback requires root and a framework that supports legacy Xposed modules. The Odin 3 port was tested with Magisk 31.1 and [Vector 2.2](https://github.com/JingMatrix/Vector/releases/tag/v2.2). The native trigger, countdown and tap dismissal were verified on the firmware above.

1. Enable **Thor Saver** or **Odin Saver** in the framework manager. Select only **Odin Settings** (`com.odin.settings`) as the target and apply the scope.
2. Restart the handheld.
3. Open **Handheld settings → OLED Screen Protection**, enable **Pixel refresher**, choose a static-screen timeout and confirm.
4. Leave the screen still until the refresher starts. AYN handles the countdown and dismissal. Each automatic run chooses a random effect, independent of the preview selection.

The module prepares custom artwork in the background. If it is still rendering when a refresh starts, the bundled Omarchy animation plays. The effect on image retention has not been measured. To return to the stock visual, disable the module and restart.

### Troubleshooting

If preview works but automatic playback does not, check the firmware and module scope first. Look for `hooks ready for` in the Vector log. If Odin Settings consistently starts before Vector, the optional [boot helper](tools/thor-saver-boot.sh) can run as an executable Magisk `service.d` script. It checks the firmware and scope, then restarts Odin Settings once if the hooks did not load. The tested Odin 3 loaded normally without this helper.

## Build on Windows

Use JDK 17 or 21, Android SDK Platform 35, Build Tools 35 and the [Xposed API 82 JAR](https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar) as a compile-only dependency. Use a private keystore with alias `thor` and supply its store and key password in `SAVER_STORE_PASS`. The script retains the original `thor-test` fallback for local test keys. Keep your signing key for future updates.

```powershell
$build = @{
    AndroidJar   = "$env:ANDROID_HOME\platforms\android-35\android.jar"
    BuildTools   = "$env:ANDROID_HOME\build-tools\35.0.0"
    JavaHome     = $env:JAVA_HOME
    XposedApiJar = "$PWD\api-82.jar"
    Keystore     = "$HOME\saver.jks"
}
.\tools\build.ps1 @build -Device Thor  -OutputApk "$PWD\Thor-Saver.apk"
.\tools\build.ps1 @build -Device Odin3 -OutputApk "$PWD\Odin-Saver.apk"
```

Each target has its own build directory. Thor bundles both sets of frames. Odin 3 omits the lower screen and renders custom artwork only once. The frame factory and cleanup methods in `q1.m` are `j` and `i` on Thor, and `k` and `j` on Odin 3. Check these methods and the view hierarchy again before adding another firmware build.

## Engine and licensing

The ARM64 engine and exported frames are included. To regenerate the frames, run `python3 tools/generate_frames.py /path/to/ttfx` with [ttfx v0.5.1](https://github.com/omacom/ttfx/releases/tag/v0.5.1). Each export samples 270 frames. Matrix and Thunderstorm use shorter opening phases to fit the nine-second cycle. To rebuild the engine on x86-64 Linux, install Rust with the `aarch64-unknown-linux-musl` target and Zig, then run `sh tools/build_native.sh /path/to/ttfx-v0.5.1 /path/to/zig`.

The project’s original code is licensed under the [MIT License](LICENSE). The [Omarchy wordmark](https://github.com/omacom/omarchy/blob/v4.5.0/logo.txt), ttfx, TerminalTextEffects, Rust and musl retain their [third-party licenses and notices](assets/licenses).
