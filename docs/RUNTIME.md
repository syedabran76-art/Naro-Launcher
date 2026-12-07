# Java runtimes

Java 8, 17 and 21 (arm64) are **bundled in the APK**, taken from the pinned FoldCraftLauncher commit (`engine/FCL_PIN`) by `scripts/prepare-engine-assets.sh`; nothing is downloaded at runtime. They are unpacked on first launch (or from Tune > Java runtimes) into the app's private `runtime` directory (`java/jre<N>`), together with the patched LWJGL, JNA and launch wrapper.

Selection: the version JSON's `javaVersion.majorVersion` picks the smallest bundled runtime that is greater than or equal to it (`JavaSelect`). A lower runtime is never substituted; if none qualifies the launch is blocked with the reason. Unpacking verifies that `libjvm.so` exists; archives are extracted with path-traversal checks. There is no checksum verification of the bundled archives at runtime (they are part of the signed APK) and no in-app update, removal or runtime download.

Java 25 is present upstream but not packaged. Licences: OpenJDK GPLv2 + Classpath Exception (see `THIRD_PARTY_NOTICES.md`).
