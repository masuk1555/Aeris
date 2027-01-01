# Upstream evidence follow-up — 1 January 2027

The supplied evidence archive covers all 65 previously targeted module
coordinates and 10 candidate version-tag legal URLs. All 65 source archive
downloads succeeded. 74 of 75 requests succeeded. The one 404 for the
coroutines repository root NOTICE.txt was resolved by the successful
license/NOTICE.txt request at the same version tag. All 38 extracted legal
entries matched their recorded SHA-256 hashes (8 distinct contents).
No source legal entry was reported as skipped by the size limit.

The 29 recovered AndroidX source licence files are identical to the already
preserved AndroidX Apache-2.0 text. Kotlin 2.2.20's Apache licence and
GWT/Guava licence texts match the existing shared Apache-2.0 file exactly.
The exact upstream Boost and ThreeTenBP licence files replace the prior
transcriptions. Kotlin's version-tag licence inventory confirms those
four third-party sources in stdlib paths; the Kotlin Compiler NOTICE is
preserved in the evidence archive but is not described as a runtime NOTICE.
The coroutines 1.9.0 original NOTICE and licence now ship unmodified.

The UI graphics source attribution identifies an adaptation of fast_float.
The AndroidX reference implementation identifies Apache-2.0 as a licence
for the original code; its attribution is retained adjacent to the shared
licence, along with the Compose runtime embedded JetBrains attribution.
References:
- https://android.googlesource.com/platform/frameworks/support/+/8b0716840993d2880294819fdd2b855eac43c192/compose/ui/ui-graphics/src/commonMain/kotlin/androidx/compose/ui/graphics/vector/FastFloatParser.kt
- https://github.com/fastfloat/fast_float
- https://github.com/fastfloat/fast_float/blob/main/LICENSE-MIT

Evidence archive: upstream-evidence/Aeris_upstream_licence_evidence.zip.
SHA-256: 16deeba8895d82c7beabb54528fd6220da11ab0f9ddb2eb8f06c1fb5e7fe3cc1

This follow-up closes the identified notice corrections in the targeted
review. It is not a legal certification or a proof that every dependency
contains no additional notices. Source jars may omit repository-level
documents; attribution scanning was limited to initial source portions.
Exact separate repository-level NOTICE texts were not obtained for every
module (including serialization). No independently verified additional
missing licence obligation was identified in the supplied evidence.
The exact transitive contents of R8 output are not fully mapped.
Keep the existing project licence, font materials, upstream META-INF
documents and data-source attribution. Review on dependency upgrades or
changes to distribution terms. A new signed bundle is required because
the offline notices changed. Run the updated packaging check after signing.
