#!/bin/sh
# Assembles the engine's prebuilt runtime inputs (arm64 only) from the pinned FoldCraftLauncher checkout
# at engine/fcl into fclengine/build-inputs (git-ignored). Run scripts/fetch-engine.sh first.
set -eu
cd "$(dirname "$0")/.."
SRC=engine/fcl/FCL/src/main
LIBS=engine/fcl/FCL/libs
OUT=fclengine/build-inputs
test -d "$SRC" || { echo "engine/fcl missing: run scripts/fetch-engine.sh" >&2; exit 1; }
rm -rf "$OUT"; mkdir -p "$OUT/assets/app_runtime/java" "$OUT/assets/app_runtime/lwjgl/3.3.3" "$OUT/assets/game" "$OUT/jniLibs/arm64-v8a"

# Java 8 / 17 / 21 arm64 runtimes: arch-specific bin + universal part, as FoldCraftLauncher ships them.
for v in 8 17 21; do
  d="$OUT/assets/app_runtime/java/jre$v"; mkdir -p "$d"
  cp "$SRC/jreAssets/app_runtime/java/jre$v/bin-arm64.tar.xz" "$SRC/jreAssets/app_runtime/java/jre$v/universal.tar.xz" "$SRC/jreAssets/app_runtime/java/jre$v/version" "$d/"
done

# Patched LWJGL 3.3.3 jars + arm64 natives (from the natives AAR).
cp "$SRC"/assets/app_runtime/lwjgl/3.3.3/*.jar "$SRC/assets/app_runtime/lwjgl/3.3.3/version" "$OUT/assets/app_runtime/lwjgl/3.3.3/"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
unzip -q -o "$LIBS/lwjgl-3.3.3-natives-release.aar" 'assets/app_runtime/lwjgl/3.3.3/natives/arm64-v8a/*' -d "$TMP/lwjgl"
mkdir -p "$OUT/assets/app_runtime/lwjgl/3.3.3/natives"
cp -r "$TMP/lwjgl/assets/app_runtime/lwjgl/3.3.3/natives/arm64-v8a" "$OUT/assets/app_runtime/lwjgl/3.3.3/natives/"

# JNA arm64 natives
for vd in "$SRC"/assets/app_runtime/jna/*/; do
  v=$(basename "$vd")
  if [ -d "$vd/natives/arm64-v8a" ]; then
    mkdir -p "$OUT/assets/app_runtime/jna/$v/natives"; cp -r "$vd/natives/arm64-v8a" "$OUT/assets/app_runtime/jna/$v/natives/"
    [ -f "$vd/version" ] && cp "$vd/version" "$OUT/assets/app_runtime/jna/$v/" || true
  fi
done

# Launch wrapper + library patcher jars
for f in MioLaunchWrapper.jar MioLaunchWrapper.jar.sha1 MioLibPatcher.jar MioLibPatcher.jar.sha1; do cp "$SRC/assets/game/$f" "$OUT/assets/game/"; done

# Renderer (Holy-GL4ES) + ANGLE, and OpenAL Soft
for f in libgl4es_114.so libEGL_angle.so libGLESv2_angle.so; do cp "$SRC/jniLibs/arm64-v8a/$f" "$OUT/jniLibs/arm64-v8a/"; done
unzip -q -o "$LIBS/openal-soft-release.aar" 'jni/arm64-v8a/*' -d "$TMP/openal"
cp "$TMP/openal/jni/arm64-v8a/libopenal.so" "$OUT/jniLibs/arm64-v8a/"

( cd "$OUT" && find . -type f ! -name MANIFEST.sha256 ! -name READY | sort | xargs sha256sum > MANIFEST.sha256 )
date -u +%FT%TZ > "$OUT/READY"
echo "engine inputs ready: $(du -sh "$OUT" | cut -f1), $(wc -l < "$OUT/MANIFEST.sha256") files"
