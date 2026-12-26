# For developers

## Build
You need JDK 21 and the Android SDK (platform 37, build tools 37). Gradle and all libraries download themselves.

```
export JAVA_HOME=/path/to/jdk-21 ANDROID_HOME=/path/to/Android/Sdk
./gradlew :app:assembleDebug
```
The files are in `app/build/outputs/apk/`. Without the variables, `./g` looks in `~/Android/jdk-21` and `~/Android/Sdk`. A build needs about 3 GB of memory.

## Release
```
./release.sh 1.2.2 7
```
The first number is the version, the second must go up every time (1.2.1 was 6). The files appear in `out/`.

This needs `vidora.jks` and `keystore.properties` in this folder. They are **not** in the repository and must never be uploaded. Without them, no update installs over an app that is already on a phone.

To build your own version, change `applicationId` and make your own key:
```
keytool -genkeypair -keystore vidora.jks -alias vidora -keyalg RSA -keysize 4096 -validity 10000
printf 'storeFile=vidora.jks\npassword=YOUR_PASSWORD\n' > keystore.properties
```

## Where things are
| Path | What |
|---|---|
| `app/src/main/java/app/vidora/` | The app |
| `App.kt` | Start, and the engine's switches |
| `Yt.kt`, `Sources.kt` | Asks the engine, and turns its answers into something Media3 plays |
| `PlaybackService.kt`, `Playing.kt` | Player, recovery after errors, SponsorBlock, subtitles |
| `Prefs.kt`, `ui/SettingsList.kt` | Every setting. A new one goes into both; `SettingsTest` fails if one is missing |
| `Downloads.kt`, `Store.kt` | Downloads, and the database |
| `Peek.kt` | Playing inside a list |
| `ui/Watch.kt` | Player screen and gestures |
| `ui/Lists.kt`, `ui/Pages.kt`, `ui/Style.kt` | Cards, pages, themes |
| `engine/` | Talks to YouTube. Changes are marked `VIDORA` |

## Things to know
- **Names:** the app is called CustomTube. Its first name was Vidora, and the ID `app.vidora`, the package and the key keep it. Changing the ID would make it a different app, and nobody's login or downloads would carry over.
- **Keep `setPreferNoPotClient(true)`** in `App.kt`. Without it every video stops after exactly one minute (error 403).
- **Login:** the engine loads it on its own thread. Call `Yt.waitForLogin()` before asking `Yt.signedIn`, or the user looks signed out. `Vault.java` encrypts it and never replaces a key that may still be good.
- **App size:** `MainActivity.attachBaseContext` changes the density; `Prefs.zooms()` holds the limits. `Limited {}` keeps the buttons on the video from growing past 110%.
- **Smoothness:** `Lid.Page` moves the top bar without measuring the page again. `of()` redraws a card only when its own values change. `baseline-prof.txt` tells Android what to compile first.
- **When videos stop playing for everyone,** YouTube changed something. Compare `engine/` with the newer versions of the projects in `engine/VERSIONS.txt`, and keep the parts marked `VIDORA`.

## Tests
They run on an emulator without a window. It needs 3.5 GB of memory and the package `system-images;android-35;default;x86_64`.

```
tools/up                          # start the test phone (creates it the first time)
tools/bt SettingsTest             # build, install, run
tools/tt SizeTest#large           # run without building
tools/a emu kill                  # stop it
```
| Test | Checks |
|---|---|
| `SettingsTest`, `SwitchTest` | Every setting is found by the search and does what it says, on and off |
| `LoginTest`, `tools/coldlogin` | The login survives restarts and damage |
| `SizeTest` | Every page at 70% and 180%, subtitles. Needs `files/test.mp4` in the test app |
| `NewTest`, `PhoneTest`, `EngineTest` | Back button, lists, database, the real YouTube |
| `FaultTest`, `tools/crash` | Broken internet, damaged files, random taps |

`tools/ui`, `shot` and `two` tap by name and take pictures. `tools/smooth` measures scrolling. `tools/traffic` lists the servers the app contacts. After too many online tests YouTube limits the connection for about half an hour.

## Not tested yet
- `FaultTest` methods `download*`, `player*` and `nothingPilesUp`
- Automatic subtitles in a real video
- Liking, subscribing, commenting and changing playlists with a signed-in account
