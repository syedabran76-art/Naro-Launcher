# Troubleshooting

1. Open **Tune > Device diagnostics** and fix every FAIL (SKIPPED means a check could not run, not that it passed).
2. Press Play again and read **Home > Last launch**: the stage list shows exactly where it stopped. Tap Details.
3. Open **Tune > Logs** for the session, filter to ERROR/WARN.

| Symptom | Likely meaning |
|---|---|
| Blocked: "Native engine libraries are missing" | The APK lacks `libpojavexec.so` / `libexithook.so` or `runtimes/` lacks GL-to-GLES translation (`libmobileglues.so`/`libgl4es.so`) or Android-adapted LWJGL3 JARs. |
| Blocked: "Minecraft requires Java N" | Download the verified ARM64 runtime (8, 17, or 21) or import a `.tar.xz`/`.zip` archive in Tune > Java runtimes (ARM64). |
| Stops at *Checking Minecraft files* | Version files missing/corrupt: Versions > Repair (or Verify for checksums). |
| Stops at *Initializing NARO ENGINE* | Native bridge failed to load: see the `UnsatisfiedLinkError` in the session log. |
| *Starting JVM* then crash | JVM could not start (heap size, missing library): see the first game-output lines. |
| *Initializing graphics* then crash/black | GLFW/EGL/renderer problem: check the Graphics diagnostic and the GL lines in the report. |
| Process vanishes, report says "signal" | Native crash; the report includes the Android exit record and logcat lines. |

Known engine limits are in `KNOWN_LIMITATIONS.md`.
