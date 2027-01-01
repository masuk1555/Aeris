<div align="center">

![Aeris — Weather, with clarity.](docs/assets/aeris-banner.png)

An ad-free, open-source weather app for Android by [Stillflux](https://github.com/masuk1555).

Android 14+ · Kotlin · Jetpack Compose · [MIT Licence](LICENSE)

[Privacy policy](https://masuk1555.github.io/Aeris/privacy/) · [Report an issue](https://github.com/masuk1555/Aeris/issues)

</div>

Aeris brings an atmospheric, uncluttered weather experience to Android.
See the forecast at a glance, explore the coming days, and keep useful weather
information on your home screen without opening the app.

## Features

- Current conditions, hourly forecast and 10-day outlook.
- Interactive temperature and precipitation charts.
- Air quality, UV index, wind, humidity, pressure, visibility, precipitation,
  daylight and estimated moon phase.
- Swipe between your current area and saved cities; optional foreground
  location following.
- Home screen widgets for current conditions, hourly forecasts and a 7-day
  outlook, with manual refresh.
- Weather-responsive colours, subtle animations, and light/dark/system themes.
- Celsius/Fahrenheit, metric/imperial measurements and configurable time format.
- Locally cached forecasts for offline viewing; no account, ads or tracking SDK
  in the Aeris source.

Aeris displays model-based forecasts. It is not an official severe-weather
warning service.

## Build from source

Requirements: Android Studio with Android SDK 37, the checked-in Gradle
wrapper (9.6.0), a compatible JDK for the Android Gradle plugin (this project
requests Java 25 for the Gradle daemon), and an Android 14 (API 34) or newer
device/emulator.

1. Clone this repository.
2. Open the root project in Android Studio and let Gradle sync.
3. Select the app configuration and Run on a compatible device.
4. Alternatively, on Windows, run this command from the project root:

       .\gradlew.bat :app:assembleDebug

The included TeX Gyre Heros font assets are provided with
their upstream notices; the app has Android typography fallback. There are
no private API keys to configure for the free non-commercial endpoints.
Debug builds may offer developer-only precise-location troubleshooting;
release builds use approximate foreground permission.

## Privacy and data

Location permission is optional. Aeris sends coordinates to Open-Meteo for
forecasts; city searches use its geocoding service. See the
[privacy policy](https://masuk1555.github.io/Aeris/privacy/) for data flows,
provider retention and deletion options.

## Data and credits

- Weather: [Open-Meteo](https://open-meteo.com/) — [data licence](https://open-meteo.com/en/license),
  CC BY 4.0; values are formatted and converted.
- Air quality: CAMS ENSEMBLE via [Open-Meteo](https://open-meteo.com/en/docs/air-quality-api).
- City search: [GeoNames](https://www.geonames.org/).
- Typography: [TeX Gyre Heros](https://ctan.org/pkg/tex-gyre-heros), GUST Font
  License / LPPL. See [third-party notices](THIRD_PARTY_NOTICES.md).

The hosted free Open-Meteo service has its own non-commercial terms and rate
limits. The MIT source licence does not grant unlimited API access.

## Contributing

Bug reports and improvements are welcome. Include your Android version,
device model, app version and reproduction steps. Do not post logs containing
your coordinates, city-search history or other personal information.

## Licence

Aeris's original source is available under the [MIT Licence](LICENSE).
Third-party fonts, dependencies and datasets retain their own licences.
The licence does not imply endorsement by Stillflux or the data providers.

Created by Sayed Masuk Ahmed · Stillflux.
