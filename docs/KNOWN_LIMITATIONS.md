# Known limitations

**Not verified by a human on a device yet**: that Minecraft actually reaches gameplay. CI proves compilation and unit tests only. The cause of the first reported crash is not established; one likely defect was fixed (the `text2speech` jar was wrongly dropped from the classpath) but unconfirmed.

**Engine**: GL4ES renderer only; no controller/gamepad input (FCL's SDL3 path is stubbed and reported unhandled); no control-layout editor; no resolution/UI scaling or fullscreen toggles; no AWT/Caciocavallo assets; no Forge/NeoForge; Java 25 not packaged; mobile OpenGL translation means rendering mods (e.g. Sodium) may not run.
**Versions**: legacy virtual-asset versions (before 1.7) are rejected; "Verified · sizes" means files exist with the right size, "Verified · checksums" means SHA-1 of the jar and libraries also matched (assets are checked by size only).
**Profiles**: renaming an offline profile changes its UUID; no per-profile game directories (instances are per version); Microsoft sign-in is unavailable unless a client ID is configured (`docs/MICROSOFT_AUTH.md`). Offline skins/capes are library/preview only and do not appear in-game (`docs/COSMETICS.md`).
**Management**: no in-app "open folder" (Android restricts it; the path can be copied); mod incompatibility detection beyond Modrinth version/loader filtering and dependency resolution is not implemented; backups cover `saves` and `options.txt`/`config`/`resourcepacks`/`shaderpacks`.
**Diagnostics**: stage detection for the last three stages depends on Minecraft's console wording; exit records need Android 11+; ANR detection is a main-thread responsiveness watchdog, not the system ANR dialog.
**Licensing**: unresolved items listed in `THIRD_PARTY_NOTICES.md` (launch wrapper/patcher jars have no declared licence; OpenAL Soft's pffft). Resolve before public release.
