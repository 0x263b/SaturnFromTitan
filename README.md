# Saturn as seen from Titan

An Android live wallpaper that shows Saturn rising over the snow-covered mountains of its moon Titan, in the spirit of classic space art. Clouds drift across the sky, the scene has depth when you swipe or tilt the phone, and nearly everything can be adjusted.

![Three views of the wallpaper: deep blue, crimson and amber skies](docs/screenshots.jpg)

## Features

- **Saturn:** change its distance, height in the sky, rotation and ring tilt, or drag to turn it.
- **Mountains:** randomize the landscape, or adjust the height, ruggedness, snow, foreground and frozen lake. The mountains are generated on the phone, including erosion and shadows.
- **Color:** six color schemes and a tint slider.
- **Parallax:** near and far layers move by different amounts when you swipe between home screens or tilt the phone.
- **Painted look:** adjustable brush softness and noise texture.
- **Battery use:** the wallpaper stops drawing when it is hidden and slows down in Battery Saver.

The app needs no special permissions and doesn't use the internet.

## Requirements

**To run the app**

- A phone, tablet or emulator with Android 6.0 (API 23) or later
- Support for live wallpapers and OpenGL ES 2.0

**To build it**

- Android Studio Rabbit 2 (2026.2.2) or later, which is needed for Android Gradle Plugin 9.5
- Android SDK Platform 35 and SDK Build Tools 36
- JDK 17 or later (Android Studio includes one)
- An internet connection for the first build

Gradle 9.6, Kotlin 2.2 and the Android Gradle Plugin download automatically. The app uses no libraries other than the Kotlin standard library.

## Import into Android Studio

1. Open Android Studio and choose **Clone Repository** on the welcome screen, or **File > New > Project from Version Control** if a project is already open.
2. Paste this repository's URL and click **Clone**.

   If you downloaded the ZIP file instead, unzip it, choose **Open**, and select the folder that contains `settings.gradle`.
3. If asked, choose **Trust Project**.
4. Wait for the Gradle sync to finish. The first one can take several minutes. If Android Studio reports a missing SDK package, click the install link in the message.
5. Connect a phone with [USB debugging](https://developer.android.com/studio/debug/dev-options) turned on, or start an emulator.
6. Select the **app** configuration and click **Run**.

The app opens on its control screen. Adjust the scene, then tap **Set wallpaper**.

### Build from the command line

```sh
./gradlew installDebug
```

On Windows, use `gradlew.bat installDebug`. If the build can't find the Android SDK, set `ANDROID_HOME` or open the project in Android Studio once.

## Project structure

Kotlin files are in `app/src/main/kotlin/com/saturnfromtitan/wallpaper`.

| File | Purpose |
| --- | --- |
| `TitanWallpaper.kt` | The live wallpaper service |
| `SettingsActivity.kt` | The control screen |
| `SceneThread.kt` | Animation, frame rate, parallax and motion sensor |
| `SceneRenderer.kt` | OpenGL drawing |
| `TerrainBuilder.kt`, `TerrainStore.kt` | Build mountains in the background and save recent ones |
| `PageTracker.kt`, `TiltTracker.kt` | Follow home-screen swipes and phone tilt |
| `Prefs.kt` | Saved settings and their defaults |
| `Terrain.java` | Mountain generator, in `app/src/main/java`; kept in Java because it is pure math |

The artwork is in `app/src/main/assets`:

| File | Purpose |
| --- | --- |
| `scene.frag` | Shader for the sky, Saturn, clouds, mist and mountain colors |
| `post.frag`, `grain.png` | Brush softness and noise texture |
| `schemes.json` | Color schemes |
| `terrain.bin` | The default mountains, ready-made |
| `noise.png` | Cloud and mist patterns |

## Customize it

- **Add a color scheme:** add an entry to `schemes.json` with eight colors, in the order listed at the top of the file. Set `planetWhite` between 0 (golden) and 1 (nearly white) to change Saturn's color.
- **Change the default settings:** edit `defaults` in `Prefs.kt`.
- **Trade sharpness for battery life:** lower `MAX_SHORT_SIDE` in `SceneRenderer.kt`, or `FPS` in `SceneThread.kt`.
- **Change the mountain generator:** edit `Terrain.java`. The default landscape comes from `terrain.bin`, so it keeps its old shape until you randomize or move a slider.

## Release builds

Release builds are currently signed with the debug key, which is fine for testing on your own device. Before publishing to an app store, [set up your own signing key](https://developer.android.com/studio/publish/app-signing) and keep it out of the repository.

## License

Released under the [MIT License](LICENSE).
