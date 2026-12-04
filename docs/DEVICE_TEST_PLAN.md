# Physical-device test plan

Run on an arm64 Android 8+ phone (note model, RAM, Android version).

1. Install the CI debug APK. App opens; bottom tabs switch; rotate and background/foreground without losing state.
2. **Versions**: list loads; toggle airplane mode and confirm "Offline" banner; install a release; watch progress, speed and notification; cancel mid-way and confirm status shows Cancelled and no `.part` files remain under `Android/data/<pkg>/files/game`; reinstall and confirm files are skipped when hashes match.
3. Kill the app during an install; relaunch; the row must read Failed/Interrupted, not Running.
4. Install Fabric for an installed version; Mods tab: search, install a mod with required dependencies, toggle, remove; confirm files appear under `instances/<id>/mods`.
5. **Style**: create offline profile; import valid 64x64 and 64x32 skins; import a wrong-size PNG and confirm a clear error; toggle slim; import a cape.
6. **Settings**: install Java 8/17 runtimes and confirm SHA verification and extraction (`files/runtimes/jre17/release` exists); apply presets and inspect `options.txt`.
7. With a Microsoft client id configured: sign in via device code, relaunch the app, confirm token refresh; upload a skin; activate a cape.
8. **First launch target, vanilla 1.21.1**: install it; Settings > Java runtimes shows Java 21 bundled; press Play. Expected sequence: "Unpacking Java 21" then the game surface, the Minecraft loading screen and title menu. Record: result, time to menu, `instances/<id>/logs/naro-engine.log` and `logs/latest.log`.
9. In-game: touch look, WASD pad, jump, sneak toggle, hit/use, inventory, chat (soft keyboard), Escape menu, hotbar scroll; with a Bluetooth keyboard and mouse test pointer capture and scroll. Rotate the device and lock/unlock the screen.
10. Exit via the pause menu: the launcher UI must return unaffected. Force a crash (e.g. kill via an invalid JVM arg in the instance) and confirm the panel shows the real log tail and the launcher stays alive.
11. Fabric 1.21.1 + a Modrinth mod; confirm it loads (mods menu / log).
12. Record device model, SoC/GPU, RAM, Android version for every run.
