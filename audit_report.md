# Dead-Code Audit Report

Date: December 25, 2026
Project: Scry (Android, Kotlin, Compose, Room, ONNX Runtime)
Scope: 234 tracked project files

## Method

1. Static reachability: release R8 build with `isMinifyEnabled=true` and `isShrinkResources=true`. Output: `app/build/outputs/mapping/release/usage.txt` (56,117 lines), `seeds.txt`, `resources.txt`.
2. Android lint: `./gradlew :app:lint` with default `UnusedResources` checks. Output: `app/build/reports/lint-results-debug.xml`.
3. Runtime/test coverage: JaCoCo via `./gradlew :app:testDebugUnitTest` and `:app:jacocoTestReport`. Output: `app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml` (184 source files, 30 with >0 covered lines).
4. Cross-reference: Room annotations, `ServiceLocator.kt`, `AndroidManifest.xml`, `CMakeLists.txt`, `AppDatabase.kt`, test references, and general source references.

Runtime coverage status: `UNIT_TEST_ONLY`. No device or emulator coverage (JaCoCo `.exec`) was available, so runtime coverage reflects unit tests only.

## Tier Counts

| Tier | Count |
|---|---:|
| TIER_1_SAFE_DELETE | 1 |
| TIER_2_REVIEW_ONLY | 109 |
| TIER_3_KEEP | 124 |
| Total | 234 |

## Supporting Counts

| Metric | Count |
|---|---:|
| R8 usage: YES | 144 |
| R8 usage: NO | 2 |
| R8 usage: N/A | 88 |
| Lint unused: YES | 2 |
| Lint unused: NO | 25 |
| Lint unused: N/A | 207 |
| JaCoCo: YES (full) | 3 |
| JaCoCo: PARTIAL | 27 |
| JaCoCo: NO (0%) | 111 |
| JaCoCo: UNKNOWN (not applicable) | 93 |
| Room/DI/Manifest ref: YES | 38 |

## TIER_1_SAFE_DELETE Candidates

| Path | Reason |
|---|---|
| `1798101781154.png` | Not referenced in any tracked file; not a required platform, build, config, doc, or test file. |

No Kotlin or Java source file qualified as TIER_1. Only two main source files are absent from R8 `usage.txt` (`ChronosDownloadBanner.kt`, `Type.kt`), and both are referenced by other source or test files, so they are classified TIER_2 or TIER_3.

## Top AlphaPulse Leftovers

No standalone AlphaPulse leftover files beyond the two active core files:

- `app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt` - TIER_2_REVIEW_ONLY (0% unit coverage, R8-reachable, Room/DI referenced).
- `app/src/main/java/org/daemonlogic/scry/ui/viewmodel/AlphaPulseViewModel.kt` - TIER_2_REVIEW_ONLY (0% unit coverage, R8-reachable).

No files were classified as confirmed AlphaPulse leftovers in this pass.

## Resource Notes

Lint `UnusedResources` flagged entries inside two files only:

- `app/src/main/res/values/colors.xml` - 7 unused color entries (`purple_200`, `purple_500`, `purple_700`, `teal_200`, `teal_700`, `black`, `white`).
- `app/src/main/res/values/strings.xml` - 1 unused string (`trader_module_title`).

These files also contain used entries, so the files themselves are TIER_3_KEEP. Density/ABI asset groups (`mipmap-*`, `drawable-*`, `libneedle.a`) were treated as active sets and not flagged.

## Approval Gate

No files have been deleted. Deletion requires explicit approval of paths from `TIER_1_SAFE_DELETE` (and any approved duplicate-pair losers). Reply with approved paths to proceed to Phase 2.