# Third-party notices

## Weather and geographic data

- Weather: [Open-Meteo](https://open-meteo.com/), data under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
  [Open-Meteo licence and data suppliers](https://open-meteo.com/en/license).
  Aeris formats, converts and summarises values and timestamps.
- Air quality: Copernicus Atmosphere Monitoring Service (CAMS ENSEMBLE)
  via [Open-Meteo air-quality API](https://open-meteo.com/en/docs/air-quality-api).
- City search: [GeoNames](https://www.geonames.org/) via
  [Open-Meteo geocoding](https://open-meteo.com/en/docs/geocoding-api).
- Area naming: Android Geocoder; provider depends on the device.

The Open-Meteo hosted API has separate [terms](https://open-meteo.com/en/terms).
No Open-Meteo server software is bundled by this app.

## Typography

[TeX Gyre Heros 2.004](https://ctan.org/pkg/tex-gyre-heros) is governed by
the GUST Font License / LPPL 1.3c or later. The four standard OpenType faces
are byte-identical to the original; only filenames and placement in the
app assets are changed. The complete original archive, licence, readme,
manifest and exact extraction/rename log are supplied in
[third_party/tex-gyre](third_party/tex-gyre/README_AERIS.md). The original
archive stays outside the APK/AAB. The app includes readable offline notices.
The MIT licence applies only to Aeris's original source.

## Android libraries

See [resolved release inventory](third_party/dependencies/release-dependency-inventory.tsv)
and [evidence review](third_party/dependencies/REVIEW.md), supplemented by the
[upstream follow-up](third_party/dependencies/UPSTREAM_REVIEW.md).
The 117 resolved module coordinates have Apache-2.0 primary project
licences, including Guava's upstream project licence. AndroidX, Kotlin,
Coroutines, Serialization, JetBrains Java Annotations, Guava ListenableFuture
and JSpecify credits are in [offline credits](app/src/main/assets/notices/Android_libraries_and_credits.txt).

Kotlin standard-library source includes third-party components for which
BSD-3-Clause, Boost Software License 1.0 and additional Apache-2.0 credits
are retained conservatively. See the full licence texts in
[app notices](app/src/main/assets/notices/). The original coroutines 1.9.0 NOTICE and licence are included in the offline
notices; the exact upstream Boost and ThreeTenBP texts are retained.
Compose embedded-code credits are recorded in the offline library credits.
The follow-up describes the limits of the source evidence and any further
review needed on dependency changes.
The recovered AndroidX licence is preserved verbatim in the evidence folder.

The source inventory is based on the releaseRuntimeClasspath report
and supplied cached POM/artefact evidence, not a claim that all listed
modules are packaged in the final signed app. Re-review on version changes.
