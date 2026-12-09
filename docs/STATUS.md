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
1. **Native engine**: integrated as `:fclengine` but never compiled or run (no NDK/device here). Launch is blocked with an explicit message if the native libraries are not in the APK. See `ENGINE.md`.
2. **Java runtimes**: Java 8/17/21 arm64 now come from the engine bundle (packaged by `prepare-engine-assets.sh`, unpacked at first launch). Unverified on device. Java 8 and 17 are pinned with SHA-256 (downloaded and hashed). Minecraft 1.20.5+ needs 21.
3. **Microsoft sign-in**: needs your Entra app registration; see `MICROSOFT_AUTH.md`.
4. **Forge/NeoForge**: need their installers executed on an on-device JRE; not implemented, shown as unavailable.
5. **Physical-device testing**: everything runtime-related; see `DEVICE_TEST_PLAN.md`.

## Diagnostics upgrade (this change set)
Run in the stub harness (not Gradle): 27 tests (log format/redaction/rotation/NaroLog, stage tracker, crash analyzer/report, diagnostics runner, backup) + 22 (libraries incl. the text2speech regression, launch plan, engine argv, Java selection) + 20 (offline identity, skins, performance, mod resolver, compat) = **69 passed, 0 failed**. One real bug (Xbox identity token slipping through the redactor) was found and fixed by these tests.
Written but not run anywhere: `SessionStoreTest`, the download-cancellation test, every new Compose screen, `CrashReporter` (exit info, logcat, GL probe), `GameActivity` result screen, FileProvider sharing, install validation, backups UI, profile rename/delete dialogs.

## NARO Launcher 2.0 upgrade (source)

Implemented in tree (not all executed on device):

- Landscape-first navigation rail + compact bottom bar
- Destinations: Home, Versions, Downloads, Mods, Content, Accounts, Style, Settings, Logs
- Expanded SettingsStore (theme, density, concurrency, notifications, retries, runtime prefs)
- Theme: dark / light / system with LocalNaroColors
- FileDownloader HTTP Range resume
- VersionInstaller configurable maxWorkers
- NotificationHelper + MainActivity POST_NOTIFICATIONS request (Android 13+)
- Accounts and Content screens
- Original vector logo drawable (`ic_naro_logo`)
- ICU-safe LaunchPlan regex preserved
- Unit tests for settings defaults, regex, download resume

Still requiring physical device / CI validation: native FCL build, real Minecraft launch, notification UX on OEM skins, SAF external directory path mapping for the engine.

## Correction pass (download engine, notifications, settings wiring)

- FileDownloader: validated Content-Range on 206, 200 restart, 416 handling, expected size, path mutex, exponential backoff, DownloadOptions(attempts, expectedSize); no negative progress deltas.
- VersionInstaller: workers/attempts are per-call parameters (no shared mutable maxWorkers).
- InstallWorker: reads settings per job; drives NotificationHelper progress/completion/cancel; unique foreground notification ids.
- LaunchController: RAM from instance/global/auto; global+instance JVM args; resolution from settings; preferred Java major when auto off.
- ContentScreen: list/delete files under instance folders with SafePath checks.
- NaroNavBar: all destinations reachable via horizontal scroll on narrow screens.
- Tests: Content-Range parse, HTTP 200 after Range, HTTP 416, resume Range header.
