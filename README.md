<p align="center">
  <img src="docs/icon.svg" width="112" alt="FastQR icon">
</p>

<h1 align="center">FastQR</h1>

<p align="center">
  A QR and barcode scanner for Android that does nothing else.<br>
  Open it, point it at a code, and the link is already open: no buttons, no questions.
</p>

<p align="center">
  <a href="https://github.com/badkarmadev/fastqr/releases/latest"><img src="docs/get-it-on-github.svg" height="64" alt="Get it on GitHub"></a>
</p>

<p align="center">
  <img alt="Latest release" src="https://img.shields.io/github/v/release/badkarmadev/fastqr?label=release">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&logoColor=white">
  <img alt="APK size" src="https://img.shields.io/badge/APK-~7%20MB-informational">
  <img alt="Licence: MIT" src="https://img.shields.io/badge/licence-MIT-blue">
</p>

<p align="center">
  <img src="docs/screenshots/scanner.png" width="32%" alt="The viewfinder pointed at a QR code on a monitor">
  <img src="docs/screenshots/tile.png" width="32%" alt="The FastQR tile in the quick settings panel">
</p>

<p align="center"><a href="README.ru.md">Описание на русском</a></p>

## What it does

- **Opens straight into the camera.** The whole screen is the viewfinder; the only button is the flashlight.
- **Finds codes anywhere in the frame**, at an angle and on a monitor, and zooms in by itself when a code is
  small or far away. Tap the screen to focus on a point.
- **Acts at once**, with a short vibration:
  - a **link** opens in your default browser, or in its app (YouTube, Spotify, Instagram…) if one handles it;
  - a **Wi-Fi** code connects to the network (WPA2, WPA3, open, hidden);
  - a **phone number, e-mail, SMS or location** opens in its app;
  - **text or a product barcode** is copied and shown on screen; tap it to search the web.
- **A quick settings tile** ("Scan QR"): add it to the shade and the scanner is one swipe and one tap away.
- QR, Data Matrix, Aztec, PDF417, EAN-13/8, UPC-A/E, Code 128/39/93, Codabar, ITF.
- Works offline: the recognition model is inside the app. No internet permission, no analytics.

## Install

Download `FastQR-<version>.apk` from the [latest release](https://github.com/badkarmadev/fastqr/releases/latest)
and open it on your phone. Android 8.0 or newer, 64-bit ARM (any phone from the last several years).

To add the tile: pull down the quick settings, tap the pencil / "Edit", and drag **Scan QR** into place.

Android doesn't let apps join a Wi-Fi network silently: on Android 11+ the system asks once to save it.

## Build from source

JDK 17+ and the Android SDK (platform 36). Gradle comes with the wrapper.

```powershell
.\gradlew assembleRelease   # app\build\outputs\apk\release\app-release.apk
```

A release build is signed with `release.keystore` if `keystore.properties` (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`) is in the project root, with the debug key otherwise. Both files are git-ignored.

The code is two Java files: [`MainActivity.java`](app/src/main/java/dev/fastqr/MainActivity.java)
(camera, scanning, what each code does) and [`ScanTileService.java`](app/src/main/java/dev/fastqr/ScanTileService.java)
(the quick settings tile). Scanning is [CameraX](https://developer.android.com/media/camera/camerax) plus
[ML Kit barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning) (bundled model) with auto-zoom.

## Licence

FastQR is released under the [MIT licence](LICENSE). It uses AndroidX CameraX and Activity (Apache 2.0)
and Google ML Kit, which is covered by the [ML Kit terms of service](https://developers.google.com/ml-kit/terms).
