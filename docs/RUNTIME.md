# Java runtimes (Android ARM64)

NARO Launcher supports **Java 8, 17, and 21** on Android `arm64-v8a` (Bionic, ELF64 AArch64) through **NARO ENGINE** (`JavaRuntimeCatalog` + `JavaRuntimeManager`). Runtimes are **not bundled** inside the APK; they are downloaded on user request with SHA-256 verification or imported manually from `.tar.xz` / `.zip` archives.

## Verified Official Catalog (`AngelAuraMC/angelauramc-openjdk-build`)

License: **OpenJDK GPL-2.0 with Classpath Exception** (downloaded externally at runtime; never statically linked into NARO ENGINE source).

| Slot | Release | Archive Size | SHA-256 | Typical Minecraft Versions |
| --- | --- | --- | --- | --- |
| Java 8 | `1.8.0_482` | 28,026,736 bytes | `9a59124d9791957d55c68be664ab76831f336cf2e1e1cd4414220c6fdbf0e06d` | 1.16.5 and earlier |
| Java 17 | `17.0.19` | 26,900,804 bytes | `e162c860fe05ee4a4e4af7606437419879f6c748386a7b09fa77d10db6a64091` | 1.17 – 1.20.4 |
| Java 21 | `21.0.1` | 28,675,516 bytes | `8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe` | 1.20.5+ |

All three distributions were independently downloaded, SHA-256 verified against the GitHub Releases API, and checked with `readelf` for `ELF64` / `AArch64` and Android Bionic `DT_NEEDED` (`libm.so`, `libdl.so`, `libc.so`).

## Storage, Selection & Safety

- **Location:** `<app files>/runtimes/java/jre<major>` (internal storage so Android allows `dlopen`).
- **Auto-selection:** `LaunchController` reads the Minecraft version JSON `javaVersion.majorVersion` and picks the lowest installed ARM64 runtime `>= requiredMajor`. A lower runtime is never substituted.
- **Per-instance override:** **Tune > Instance > Java runtime** lets you choose `Auto`, `Java 8`, `Java 17`, or `Java 21` (stored in DataStore under `java_override:<instanceId>`, preserving the Room v1 schema). Overrides older than the version's required major are rejected clearly.
- **Manual import:** Supports `.tar.xz` and `.zip` with magic-byte format detection, archive safety caps (max 10,000 entries, 1 GiB extracted), canonical path traversal rejection, and symlink escape rejection.
- **Validation:** Verifies `libjvm.so`, `libjli.so`, and `libjava.so` exist and are ELF64 AArch64, and checks the `release` file `JAVA_VERSION` major matches the target slot. Writes `.naro-runtime.json` metadata.
- **Atomic updates & rollback:** Extracts into `.staging-jre<major>`, moves any existing runtime to `.backup-jre<major>`, swaps atomically, and restores the backup if anything fails. Removing a runtime deletes only `jre<major>` and leaves other runtimes, accounts, worlds, and installed versions intact.
