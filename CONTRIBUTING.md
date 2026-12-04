# Contributing

- Build: `./scripts/fetch-engine.sh` then `./gradlew testDebugUnitTest assembleDebug` (JDK 17, Android SDK 35).
- Keep Android-free logic in pure Kotlin with JVM tests. Never claim a feature works without a recorded run (see `docs/STATUS.md`).
- GPL-3.0: contributions are accepted under the same licence. Check third-party licences before adding any dependency or binary.
