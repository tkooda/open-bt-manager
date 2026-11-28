# Open Bluetooth Manager

An Android app that manages paired Bluetooth devices: automatic reconnect,
battery history, button remapping, and diagnostics with a detailed event log.

## Tiers

- Tier 0: public Android APIs only. This is the default and works without
  any extra setup.
- Tier 1: extra features through Shizuku running as the shell user.
- Tier 2: extra features through Shizuku started as root.

## Privacy

The app has no network access. It does not request the INTERNET permission,
and the build fails if any merged manifest contains it. No ads, no tracking.

## Requirements

Android 12 (API 31) or later.

## Build

Requires JDK 17 and an Android SDK (set `sdk.dir` in `local.properties` or
`ANDROID_HOME`).

    ./gradlew assembleDebug testDebugUnitTest lintDebug

Release builds are signed when these environment variables are set:
`RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
`RELEASE_KEY_PASSWORD`. Without them, `./gradlew assembleRelease` produces an
unsigned APK.

Signed APKs are published on the GitHub Releases page.

## License

MIT. See [LICENSE](LICENSE).
