# Saturn as seen from Titan

Android live wallpaper (Android 6.0+), written in Kotlin with no libraries beyond the Kotlin standard library. Open this folder in Android Studio and press Run.

The Kotlin code is in `app/src/main/kotlin`. `Terrain.java` stays in Java on purpose: it is pure number crunching, and the shipped `terrain.bin` was made with it.

- `app/src/main/assets/schemes.json`: the color schemes. Edit or add entries here; the app picks them up. Set `planetWhite` from 0 (golden) to 1 (nearly white) for the planet.
- `app/src/main/assets/scene.frag`: sky, Saturn, clouds, mist and mountain coloring.
- `Terrain.java`: sculpts the mountains on the phone. `peaks()` and `ledge()` decide where they stand for each random seed.
- `TerrainBuilder.kt`, `TerrainStore.kt`: run it across several cores, show a quick draft first, and save the last few results.
- `app/src/main/assets/post.frag`, `grain.png`: the paint softness and noise texture laid over the finished picture.
- `app/src/main/assets/terrain.bin`: the original mountains, ready-made. If you change `Terrain.java`, this file still holds the old shapes for seed 0 with all sliders in the middle.
- `app/src/main/res/mipmap-*`, `drawable/ic_launcher_monochrome.xml`: the app icon, in background, foreground and one-color layers.
- `PageTracker.kt`: follows home-screen swipes for the parallax, with a fallback for launchers that don't report them.
- `TiltTracker.kt`: turns the motion sensor into the subtle tilt parallax.
- `SettingsActivity.kt`: the control screen. `TitanWallpaper.kt`: the wallpaper itself. `SceneThread.kt`: animation and frame rate.

The prebuilt APK is signed with a different key from your Android Studio builds, so uninstall one before installing the other.
