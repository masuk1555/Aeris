# Release dependency evidence

Reviewed 31 December 2026 against the supplied releaseRuntimeClasspath.
117 coordinates, including 3 BOMs; all have cached POMs. 116 directly
declare Apache 2.0. Guava ListenableFuture 1.0 has no direct licence field:
its POM points to guava-parent:26.0-android and identifies Guava's
ListenableFuture; Guava's upstream project licence is Apache 2.0.
See https://central.sonatype.com/artifact/com.google.guava/listenablefuture/1.0
and https://github.com/google/guava/blob/master/LICENSE.

83 coordinates had cached binary archives; 49 had extracted legal entries.
59 extracted entries were byte-identical to the single AndroidX licence
preserved here as androidx-embedded-LICENSE.txt. 31 non-BOM coordinates
lacked cached JAR/AAR evidence (often multiplatform metadata/facades).
34 cached binary coordinates contained no matching licence/NOTICE entry.
A missing entry is not proof that upstream has no required notices.
No separate NOTICE text was recovered from these cached packages.
The supplied common licence and conservative extra attributions should be
retained; upstream exact-release NOTICE and embedded-code obligations still
need checking where evidence is missing. The report is not a legal guarantee
nor an inventory of final R8 output.

Additional risk identified: Kotlin's public source licence inventory lists
GWT, Guava, ThreeTenBP (BSD-3-Clause) and Boost (BSL-1.0) material in
standard-library paths potentially relevant to JVM builds. Include their
credits and licence terms conservatively. Exact tag-specific notices were
not retrievable in this environment; compare against the actual release
source before public distribution.

Versioned reference for Kotlin 2.2.20:
https://github.com/JetBrains/kotlin/tree/v2.2.20/license
For Kotlin 1.8.0 compatibility JARs:
https://github.com/JetBrains/kotlin/tree/v1.8.0/license
Project-level reference:
https://github.com/JetBrains/kotlin/blob/master/license/README.md

No dependency versions changed. Preserve upstream META-INF legal files or
merge them into readable notices; do not broadly exclude them from packaging.
If the release classpath changes, repeat the inventory audit.

## Cached binaries without matching legal entries

- androidx.annotation:annotation-experimental:1.4.1
- androidx.arch.core:core-common:2.2.0
- androidx.arch.core:core-runtime:2.2.0
- androidx.autofill:autofill:1.0.0
- androidx.concurrent:concurrent-futures:1.1.0
- androidx.customview:customview-poolingcontainer:1.0.0
- androidx.documentfile:documentfile:1.0.0
- androidx.dynamicanimation:dynamicanimation:1.0.0
- androidx.emoji2:emoji2:1.4.0
- androidx.graphics:graphics-path:1.0.1
- androidx.interpolator:interpolator:1.0.0
- androidx.legacy:legacy-support-core-utils:1.0.0
- androidx.loader:loader:1.0.0
- androidx.localbroadcastmanager:localbroadcastmanager:1.0.0
- androidx.print:print:1.0.0
- androidx.room:room-common:2.5.0
- androidx.room:room-ktx:2.5.0
- androidx.room:room-runtime:2.5.0
- androidx.sqlite:sqlite:2.3.0
- androidx.sqlite:sqlite-framework:2.3.0
- androidx.startup:startup-runtime:1.1.1
- androidx.tracing:tracing:1.2.0
- androidx.versionedparcelable:versionedparcelable:1.1.1
- androidx.work:work-runtime:2.9.1
- androidx.work:work-runtime-ktx:2.9.1
- com.google.guava:listenablefuture:1.0
- org.jetbrains.kotlin:kotlin-stdlib:2.2.20
- org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.8.0
- org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.8.0
- org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0
- org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0
- org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3
- org.jetbrains:annotations:23.0.0
- org.jspecify:jspecify:1.0.0
