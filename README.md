<p align="center">
  <img src="docs/logo.png" width="180" alt="Hekza logo" />
</p>

<h1 align="center">Hekza</h1>

<p align="center">
  A native powerful Android download manager and browser built with Kotlin and Jetpack Compose.
</p>

---

Hekza combines a multi-connection download engine with a WebView-based browser,
so links found on a page, clicked download buttons and torrents all land in one
download queue. It follows Material 3 Expressive design and runs fully on-device.

## Features

**Downloads**
- Segmented, multi-connection downloads with pause/resume
- Queue with a configurable number of simultaneous downloads
- Speed limit, Wi-Fi-only mode, download hours and low-battery pause
- Downloads survive leaving the app, clearing it from recents and process restarts
- HLS/DASH stream downloads with quality selection
- BitTorrent support (magnet links and `.torrent` files, with file selection)
- Disk space checks and file pre-allocation
- Checksum verification (MD5, SHA-1, SHA-256)
- Update a dead link and continue from the saved progress
- Batch import of URL lists and numbered sequence generation
- Export/import the download list as JSON
- HTTP/SOCKS5 proxy support (or the system proxy/VPN)

**Browser**
- Multiple tabs, private tabs, bookmarks, history and find-in-page
- Ad/tracker blocking with cosmetic filtering
- Automatic download detection (network sniffer + download listener)
- `target="_blank"` links open in a new tab
- File uploads, camera capture, JS dialogs, desktop mode and printing

**App**
- In-app updater backed by GitHub Releases
- Material 3 Expressive UI, light and dark themes

## Tech stack

| Area | Used |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Storage | Room |
| Networking | OkHttp |
| Torrents | libtorrent4j |
| Build | Gradle 9.6, Android Gradle Plugin |

## Requirements

- Android 12L (API 32) or newer on the device
- JDK 25 for building (the Gradle toolchain is configured for it)
- Android SDK with compileSdk 37

## Building

```bash
# debug build
./gradlew :app:assembleDebug

# signed release build (see Signing below)
./gradlew :app:assembleRelease
```

The debug APK is written to `app/build/outputs/apk/debug/`, the release APK to
`app/build/outputs/apk/release/app-release.apk`.

### Signing

Release builds are only signed when a `keystore.properties` exists in the repo
root. Copy the example and fill in your keystore details:

```bash
cp keystore.properties.example keystore.properties
```

```properties
storeFile=/absolute/path/to/release.jks
storePassword=change-me
keyAlias=hekza
keyPassword=change-me
```

`keystore.properties` and the keystore itself are git-ignored.

### Testing

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## Releases and updates

Releases are published on GitHub at
[Hackneyed-Arena/Hekza](https://github.com/Hackneyed-Arena/Hekza). The app checks
the latest release on launch and from **Settings → Check for updates**, then
downloads the APK and hands it to Android's installer.

For an update to be accepted:
- the release tag must match the app's `versionName` (e.g. tag `1.1.0` for `1.1.0`),
- the APK asset must be signed with the same key as the installed app,
- `versionCode` must be increased.

## Project structure

```
app/src/main/java/com/hackneyed/hekza/
  browser/     WebView host, tabs, sniffer, ad blocker, bookmarks
  data/        Room database, settings, download entities
  downloader/  segmented download engine, torrents, streams, service
  ui/          Compose screens, components, sheets and theme
  update/      in-app updater (GitHub releases)
  util/        formatting helpers
```

## License

Hekza is licensed under the [Apache License 2.0](LICENSE).

Third-party components and their licenses are listed in [NOTICE](NOTICE) and
inside the app under **Settings → Open source licenses**.
