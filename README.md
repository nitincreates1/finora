# Finora

Personal finance for Android with a creator business module. Kotlin, Jetpack Compose, Room on SQLCipher. Android 9 and above. Everything works offline and no account is needed.

- What is built and what is not: [FEATURES.md](FEATURES.md)
- Problems and limits: [KNOWN_ISSUES.md](KNOWN_ISSUES.md)
- How it works: [ARCHITECTURE.md](ARCHITECTURE.md)
- Test evidence: [TEST_RESULTS.md](TEST_RESULTS.md)

## Install on a phone

1. Copy `Finora-1.1.0.apk` to the phone and open it.
2. Allow your file app to install unknown apps when Android asks, then tap Install.

With a cable and USB debugging on: `adb install -r Finora-1.1.0.apk`

This APK is optimised and signed with a debug key made for testing. An app signed with a different key cannot update it, so save a backup in Finora before you switch to your own release build.

## Build on Windows

1. Install Android Studio. Its SDK Manager needs **Android SDK Platform 36** and **Build-Tools 36**.
2. Open this folder in Android Studio and let it sync. It creates `local.properties` for you.
3. In the terminal:

```
gradlew.bat clean
gradlew.bat test
gradlew.bat lintDebug
gradlew.bat assembleDebug
gradlew.bat assemblePreview
gradlew.bat connectedDebugAndroidTest
```

If Gradle cannot find Java, set `JAVA_HOME` to Android Studio's `jbr` folder. Close other heavy programs if the build runs out of memory.

| Output | Path |
|---|---|
| Debug APK | `app\build\outputs\apk\debug\app-debug.apk` |
| Optimised test APK | `app\build\outputs\apk\preview\app-preview.apk` |
| Release APK | `app\build\outputs\apk\release\` |
| Play Store bundle | `app\build\outputs\bundle\release\app-release.aab` |

`connectedDebugAndroidTest` erases Finora's data on the connected device. Use an emulator or a spare phone.

## Sign a release

```
keytool -genkeypair -v -keystore finora-release.jks -alias finora -keyalg RSA -keysize 4096 -validity 10000
```

Create `keystore.properties` in this folder:

```
storeFile=finora-release.jks
storePassword=...
keyAlias=finora
keyPassword=...
```

Then run `gradlew.bat assembleRelease bundleRelease`. Both files are ignored by git. Keep the keystore and its passwords safe: without them you cannot update the app.

## Online services

No keys are needed.

| Service | Used for | What is sent |
|---|---|---|
| ExchangeRate-API open endpoint (`open.er-api.com`) | Daily exchange rates | Nothing personal |
| CoinGecko (`api.coingecko.com`) | Prices for crypto holdings you give a CoinGecko id | Coin names and currency codes |

Check both providers' terms before publishing the app. The code is in `services/Online.kt`.

## Credits

Manrope font, SIL Open Font License (see `licenses`). Interaction and motion ideas were studied in the [Open UI](https://github.com/21ar/open-ui) reference library; no assets from it are included.
