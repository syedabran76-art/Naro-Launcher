# Crash reports

Every launch attempt is a **session** (`files/logs/sessions/<id>/`): `meta.json`, `stages.log`, `session.log`, `game-output.log`, and, when it ends, `result.json` and `crash-report.txt`. The first result written wins, so a clean exit is never overwritten by a later guess.

**Launch stages** (each advanced only by a real event): Preparing game directory, Checking Java runtime, Checking Minecraft files, Resolving libraries, Preparing native libraries (launcher process); Initializing NARO ENGINE, Starting JVM (engine callbacks, first JVM output); Initializing Minecraft, Initializing graphics, Game started (matched against Minecraft's own log lines: `Setting user:`, `Backend library: LWJGL`, texture atlas creation, `Sound engine started`). Those last patterns are heuristics from vanilla 1.17+ output and may not match modded or very old versions; in that case the stage simply does not advance (no fake progress). Each stage has a timeout; a stage with no progress is flagged in the log and on the HUD. Nothing is killed automatically.

**What a report contains**: result, cause (see below), exit code, last completed stage, per-stage table, launch configuration (version, loader, profile type, Java), device (model, Android, ABIs, RAM, GL ES version, GL renderer if it was probed), Android's exit record for the game process (Android 11+), JVM `hs_err` head if one exists, the last 200 lines of game output, native engine lines from logcat for the game process, and the launcher log tail. The whole report is redacted.

**Cause analysis** (`CrashAnalyzer`) matches known signatures (heap reservation, OutOfMemoryError, UnsatisfiedLinkError/dlopen, unsupported class version, missing main class, NoClassDefFoundError, GLFW/EGL/GL errors, JVM fatal error, native signal, storage full, permission denied, uncaught exception, Android low-memory kill) and quotes the matching line as evidence. If nothing matches the cause is **Unknown** and labelled so.

**Silent deaths**: a native crash kills the `:game` process before it can report. On the next launcher start (and on every start) sessions that reached the game process but have no result are finalised as *Crashed* using Android's exit record and logcat. On Android 10 and older no exit record exists, so the reason stays unknown.

**Crash screen** (shown by the game process): what happened, last stage, cause, View full logs, Copy details, Export report, Retry launch, Return to launcher. Retry/Return end the game process, because a JVM cannot be restarted inside one process.

**Reporting a crash**: Tune > Logs > Share report (or Export report on the crash screen) and attach the file to an issue.
