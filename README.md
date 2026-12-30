# Horizon

A native Android weather app with a live sky, liquid glass cards and spring motion.

- **Sky:** a 3D landscape and clouds, lit live by one AGSL shader that adds the sun, moon, stars, aurora, water and fog.
- **Glass:** [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant.
- **Updates:** the app finds new versions on the Releases page and installs them itself.

- **Map:** measured radar for the last two hours, then a 36 hour forecast of rain, snow and wind. The page is in `map/`; `npm install && npm run build` there puts it into the app.
- **Weather:** Open-Meteo for the forecast, air quality and city search. NOAA for the aurora. Icelandic Met Office for station readings and official warnings. RainViewer for radar (personal use), OpenFreeMap for the map. No API keys.

Needs Android 13 or later.

## Build

Every push to `main` builds a signed APK and publishes it as a release. The signing key is in the repo's Actions secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`), never in the code.

Tests: `./gradlew testDebugUnitTest`

## Credits

Backdrop (Apache 2.0), Phosphor Icons (MIT), Meteocons (MIT), MapLibre (BSD), Hanken Grotesk (OFL). See `licenses/`.
