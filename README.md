# Horizon

A native Android weather app with a live sky, liquid glass cards and spring motion.

- **Sky:** one AGSL shader draws the sun, moon, stars, aurora, clouds, fog, hills and water.
- **Glass:** [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant.
- **Updates:** the app finds new versions on the Releases page and installs them itself.

Needs Android 13 or later. This is a test build: the weather is sample data.

## Build

Every push to `main` builds a signed APK and publishes it as a release. The signing key is in the repo's Actions secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`), never in the code.

Tests: `./gradlew testDebugUnitTest`

## Credits

Backdrop (Apache 2.0), Phosphor Icons (MIT), Hanken Grotesk (OFL). See `licenses/`.
