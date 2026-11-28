# OPTIMUS for Amazon Fire TV

Native Kotlin / Jetpack Compose for TV client for Amazon Fire TV and Fire TV Stick.

## Development

- Android Studio with JDK 17
- Android SDK Platform 36
- Gradle 8.13

From this directory:

```sh
gradle assembleDebug
```

Install the generated APK:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Connect a Fire TV using ADB over the local network after enabling Developer Options and ADB Debugging on the device.

## Shared API

The client uses `https://optimus-api.jpdeters1.workers.dev` and shares the web/Roku account profile. TMDB credentials remain on the API Worker. Provider passwords are never collected by OPTIMUS.
