# Aerial Views Bing fork

This unofficial GPL-3.0 fork adds Bing China photos to upstream Aerial Views 1.9.1. The upstream license and credits remain unchanged. The initial implementation was tested on an Android 9 ARMv7 TV box using upstream 1.9.0; this repository carries the same provider forward without reverting upstream updates.

## Photo source

Enable Bing China daily photos under Sources. The switch is off by default. Disable the other media sources if only Bing photos are wanted.

On screensaver entry, the provider checks the China calendar date and downloads up to eight photos from `https://cn.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=zh-CN`. Images also use `cn.bing.com`. There is no additional scheduler or boot service. A continuously running screensaver updates on its next entry, not at midnight.

Photos are stored in the app's private `files/bing-photos` directory. Failed updates retain available photos and do not mark the day complete. The provider displays the newest eight photos and retains at most sixteen. A slot is reserved before writing temporary images; interrupted `.part` files are cleaned on the next entry. Each image is limited to 8 MiB, so completed and temporary image files together are bounded to 128 MiB. Metadata and individual network calls also have limits.

Playlist caching defaults to off. If enabled, the Bing settings hash changes hourly so failed daily updates can retry on a later entry.

## Package and builds

Application ID: `com.neilturner.aerialviews.bing`, with `.debug` added for debug builds. The fork does not overwrite the official app. Its Projectivy plugin UUID is distinct from upstream. To return to the official app, install it if needed and select it in Android's screensaver settings.

Use the F-Droid release flavor to exclude Firebase runtime libraries. Telemetry collection and Crashlytics build uploads are disabled. Gradle produces an unsigned F-Droid release APK; sign it with your own private key and preserve that key for future upgrades. No upstream signing identity is included.

Build with JDK 25, Android SDK Platform 37.1, and Build Tools 36.0.0:

```sh
./gradlew :app:testBetaDebugUnitTest --tests '*BingPhotoCacheTest' :app:spotlessApply :app:spotlessCheck :app:assembleFdroidRelease
```

Tests cover URL validation, China calendar dates, daily reuse, next-day refresh, offline fallback, invalid images, cancellation, bounded retention, and interrupted-file cleanup. Keep local SDK configuration, signing keys, device settings, and generated APKs outside version control. Distribute corresponding source and the license with any redistributed binary.
