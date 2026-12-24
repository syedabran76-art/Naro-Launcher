# NARO Launcher: verified status

This file separates what was **actually executed** from what is **written but unverified**. Nothing here is a claim that the APK builds.

## Latest CI evidence
GitHub Actions run `47327682752` on commit `9f24d18` reported success (unit tests, lint, native build, `assembleDebug`). Changes after that commit (diagnostics, logging, crash reports, backups, profile/version improvements, the `text2speech` classpath fix) have **not** been through CI yet.

## Executed in the authoring environment
| Check | Result |
|---|---|
| Kotlin 2.0.21 compile of the pure-logic sources (rules, library selection, merger, launch-plan builder, mod resolver, performance, offline identity, skin validation, core utils) | compiled with no errors |
| 40 unit tests over that logic (including the engine argv builder, `EngineArgsTest`) (`RulesAndLibrariesTest`, `LaunchPlanBuilderTest`, `SmallLogicTest`, `ModResolverTest`, `VersionCompatTest`) | 40 passed, 0 failed |
| Workflow YAML parse (`android.yml`, `release.yml`) | valid YAML |
| Offline UUID derivation | matches the well-known vanilla value for `Notch`, recomputed independently with Python MD5 |
| `suspend` method in a `fun interface` (used by the installer) | compiles and runs on Kotlin 2.0.21 |

Caveat: those tests ran in a *harness*, with hand-written stubs for `org.junit` and the `@Serializable` annotations, because the sandbox cannot reach Maven Central / Google Maven. They exercise real project code, but not under Gradle and not against the real JUnit or kotlinx.serialization runtime.

## Written but NOT executed anywhere
- The Gradle build, AGP, KSP/Room annotation processing, and the Compose compiler. **No APK has been built.** The first `Android CI` run on GitHub is the first real build; expect to fix compile errors from its log.
- `VersionParsingTest` and `FileDownloaderTest` (need the real serialization runtime and MockWebServer). They run in CI.
- All Android-dependent code: Compose UI, ViewModels, Room DAOs, WorkManager worker, Keystore storage, bitmap handling, `GameActivity`.
- All live network integrations: Mojang manifest, Fabric/Quilt meta, Modrinth, Microsoft/Xbox/Minecraft Services.
- Instrumented/UI tests: none written (no emulator available). Lint was not run.

## Hard blockers (cannot be completed without external input)
1. **Native engine**: `:naro-engine` Pojav/Amethyst native bridge (`libpojavexec.so`, `libexithook.so`) compiles cleanly for `arm64-v8a`. Real Minecraft gameplay uses on-device MobileGlues (`libmobileglues.so`) / GL4ES / ANGLE and Android-adapted LWJGL3 JARs. See `ENGINE.md`.
2. **Java runtimes**: Java 8, 17, and 21 (`arm64-v8a`, `AngelAuraMC/angelauramc-openjdk-build`, GPL-2.0+CE) are downloaded on user request with SHA-256 verification or imported manually as `.tar.xz`/`.zip` in Tune > Java runtimes (see `RUNTIME.md`).
3. **Microsoft sign-in**: needs your Entra app registration; see `MICROSOFT_AUTH.md`.
4. **Forge/NeoForge**: need their installers executed on an on-device JRE; not implemented, shown as unavailable.
5. **Physical-device testing**: everything runtime-related; see `DEVICE_TEST_PLAN.md`.

## Diagnostics upgrade (this change set)
Run in the stub harness (not Gradle): 27 tests (log format/redaction/rotation/NaroLog, stage tracker, crash analyzer/report, diagnostics runner, backup) + 22 (libraries incl. the text2speech regression, launch plan, engine argv, Java selection) + 20 (offline identity, skins, performance, mod resolver, compat) = **69 passed, 0 failed**. One real bug (Xbox identity token slipping through the redactor) was found and fixed by these tests.
Written but not run anywhere: `SessionStoreTest`, the download-cancellation test, every new Compose screen, `CrashReporter` (exit info, logcat, GL probe), `GameActivity` result screen, FileProvider sharing, install validation, backups UI, profile rename/delete dialogs.
