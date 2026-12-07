# Logging

All components log through `diag/NaroLog` (both the launcher process and the isolated `:game` process).

**Entry format** (one line, stack traces as tab-indented continuation lines):
`2026-12-04T11:42:56.123Z [WARN ] Component: message`
Severities: DEBUG, INFO, WARN, ERROR, FATAL.

**Where it goes**
- `files/logs/launcher-main.log` (UI process) and `launcher-game.log` (game process): rolling, 1 MB each, 3 backups.
- `files/logs/sessions/<id>/session.log`: one launch attempt, written by both processes (launcher steps, engine messages, Minecraft's own console output). Capped at 4 MB.
- At most 25 sessions / 40 MB are kept; the oldest are pruned (`LogRotation`).
- Writes happen on a daemon thread through a bounded queue, so logging never blocks the UI. If the queue overflows, entries are dropped and the drop is logged.

**Secrets**: every line is passed through `Redactor` before it reaches disk, the screen, the clipboard or a share intent: `--accessToken`/`--session` values, `Authorization`/`Bearer` headers, `access_token`/`refresh_token`/`id_token`/`password` fields, JWTs and Xbox `XBL3.0` identity tokens. The redactor has unit tests; it is pattern-based, so a credential in an unusual shape could still slip through. Review exports before posting them publicly.

**What is recorded**: process start (device, Android, ABIs), activity lifecycle, memory-pressure callbacks, main-thread stalls longer than 5 s (with the main thread's stack), the launch request (version, loader, profile type, Java requirement, heap), authentication state (never tokens), Java runtime selection/unpacking, game directory checks, file/library checks, every stage event, engine startup, every `dlopen` result, the JVM argv (redacted), Minecraft's stdout/stderr, game exit and crash analysis, and uncaught exceptions in either process.

**Viewing**: Tune > Logs. Live tail, session picker, severity/component/text filters, auto-scroll, pause, copy selected, export to a `.txt` you choose, share via the Android share sheet, share a full diagnostic report, clear (with confirmation). Only the newest ~4,000 entries (last 1.5 MB per file) are loaded; "Load earlier" pages through them. Exports always contain the full file, redacted.
