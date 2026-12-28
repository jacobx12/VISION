#!/bin/bash
# VISION 8.4.0 Creative Studio Foundation: multi-page website projects, design tokens, asset provenance, local website QA, CEREBRO tool integration.
# 0.10.35 + tasks-core) + sherpa-onnx v2.0.4 keyword spotting (wake word,
# Kotlin API subset compiled with kotlinc) + ML Kit eyes (OCR/QR/
# labels, bundled models in assets). Native libs deflated +
# extractNativeLibs=true so the APK stays link-sized.
set -euo pipefail
TC="${ANDROID_TOOLCHAIN_ROOT:-$HOME/workspace/android-toolchain}"
if [ -d "$TC/jdk" ]; then
  export JAVA_HOME="$TC/jdk"
else
  export JAVA_HOME="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}" 
fi
export PATH="$JAVA_HOME/bin:$PATH"
BT="$TC/sdk/build-tools/34.0.0"
ANDROID_JAR="$TC/sdk/platforms/android-34/android.jar"
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes build/dex build/gen build/deps

# --- unpack dependency AARs (classes.jar + native libs) ---
for aar in deps/tasks-genai-0.10.35.aar deps/tasks-core.aar \
           deps/transport-api-3.0.0.aar deps/transport-runtime-3.1.0.aar \
           deps/transport-backend-cct-3.1.0.aar; do
  name="$(basename "$aar" .aar)"
  mkdir -p "build/deps/$name"
  (cd "build/deps/$name" && unzip -oq "../../../$aar")
done

DEP_JARS="build/deps/tasks-genai-0.10.35/classes.jar"
DEP_JARS="$DEP_JARS:build/deps/tasks-core/classes.jar"
DEP_JARS="$DEP_JARS:build/deps/transport-api-3.0.0/classes.jar"
DEP_JARS="$DEP_JARS:build/deps/transport-runtime-3.1.0/classes.jar"
DEP_JARS="$DEP_JARS:build/deps/transport-backend-cct-3.1.0/classes.jar"
for j in deps/guava.jar deps/protobuf-javalite.jar deps/failureaccess.jar \
         deps/flogger.jar deps/flogger-system-backend.jar deps/checker-qual.jar \
         deps/error-prone-annotations.jar deps/j2objc-annotations.jar \
         deps/listenablefuture.jar deps/jsr305.jar; do
  DEP_JARS="$DEP_JARS:$j"
done
DEP_JARS="$DEP_JARS:deps/kotlin-stdlib.jar:build/sherpa-kotlin.jar"

# --- ML Kit eyes deps (allowlist: no appcompat/UI chain, no duplicate
# transport/kotlin; models live in AAR assets, native arm64 only) ---
MLKIT_AARS="text-recognition-16.0.1 play-services-mlkit-text-recognition-19.0.1
play-services-mlkit-text-recognition-common-19.1.0
text-recognition-bundled-common-17.0.0 barcode-scanning-17.3.0
play-services-mlkit-barcode-scanning-18.3.1 barcode-scanning-common-17.0.0
image-labeling-17.0.9 image-labeling-common-18.1.0
image-labeling-default-common-17.0.0 vision-common-17.3.0
vision-interfaces-16.3.0 vision-internal-vkp-18.2.3 common-18.11.0
play-services-base-18.5.0 play-services-basement-18.4.0
play-services-tasks-18.2.0 firebase-components-16.1.0
firebase-encoders-json-17.1.0 core-1.2.0 versionedparcelable-1.1.0
lifecycle-runtime-2.0.0 exifinterface-1.0.0 image-1.0.0-beta1
core-runtime-2.0.0"
for name in $MLKIT_AARS; do
  mkdir -p "build/deps/$name"
  (cd "build/deps/$name" && unzip -oq "../../../deps/mlkit/$name.aar")
  DEP_JARS="$DEP_JARS:build/deps/$name/classes.jar"
done
for j in annotation-1.0.0 collection-1.0.0 core-common-2.0.0 \
         lifecycle-common-2.0.0 javax.inject-1 \
         firebase-encoders-16.1.0 firebase-annotations-16.0.0; do
  DEP_JARS="$DEP_JARS:deps/mlkit/$j.jar"
done

# --- compile sherpa-onnx Kotlin API subset (KeywordSpotter etc.) ---
mkdir -p build/sherpa-abi
cp -a "extras/abiclasses/." build/sherpa-abi/
(cd build/sherpa-abi && zip -qr ../sherpa-kotlin.jar .)


"$BT/aapt2" compile --dir res -o build/compiled.zip
RES_ZIPS="build/compiled.zip"
for name in play-services-base-18.5.0 play-services-basement-18.4.0 core-1.2.0; do
  if [ -d "build/deps/$name/res" ]; then
    "$BT/aapt2" compile --dir "build/deps/$name/res" \
      -o "build/res-$name.zip"
    RES_ZIPS="$RES_ZIPS build/res-$name.zip"
  fi
done
"$BT/aapt2" link --no-compress -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --custom-package sk.vision.assistant --manifest AndroidManifest.xml \
  --java build/gen \
  $RES_ZIPS

find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -g:none -cp "$ANDROID_JAR:$DEP_JARS" \
  -d build/classes @build/sources.txt

# D8 34.0.0 compatibility: strip MethodParameters from fresh app classes.
# Dependency DEX/native assets are reused from the validated VISION 7.3 payload;
# if any dependency versions change, rebuild that payload before release.
python3 tools/strip_method_parameters.py build/classes

rm -rf build/app-dex && mkdir -p build/app-dex
"$BT/d8" -JXmx2g --lib "$ANDROID_JAR" --min-api 26 --output build/app-dex \
  $(find build/classes -name '*.class')

BASE="release/dependency-runtime"
for f in "$BASE"/dex/classes2.dex "$BASE"/dex/classes3.dex "$BASE"/dex/classes4.dex; do
  test -s "$f" || { echo "Missing dependency DEX payload: $f" >&2; exit 2; }
done
test -d "$BASE/lib/arm64-v8a" || { echo "Missing arm64 runtime libraries" >&2; exit 2; }
test -d "$BASE/assets" || { echo "Missing model assets" >&2; exit 2; }

python3 tools/check_dex_duplicates.py --dexdump "$BT/dexdump" \
  --app build/app-dex/classes.dex \
  --deps "$BASE/dex/classes2.dex" "$BASE/dex/classes3.dex" "$BASE/dex/classes4.dex"

python3 - <<'PYZIP'
import os, zipfile
base = 'release/dependency-runtime'
with zipfile.ZipFile('build/unsigned.apk', 'a', zipfile.ZIP_DEFLATED,
                     compresslevel=1) as z:
    z.write('build/app-dex/classes.dex', 'classes.dex')
    for name in ('classes2.dex', 'classes3.dex', 'classes4.dex'):
        path = os.path.join(base, 'dex', name)
        z.write(path, name)
    for root, dirs, files in os.walk(os.path.join(base, 'lib')):
        dirs.sort()
        for name in sorted(files):
            path = os.path.join(root, name)
            arc = os.path.relpath(path, base).replace(os.sep, '/')
            info = zipfile.ZipInfo(arc)
            info.compress_type = zipfile.ZIP_DEFLATED
            with open(path, 'rb') as source:
                z.writestr(info, source.read(), compress_type=zipfile.ZIP_DEFLATED,
                           compresslevel=1)
    for root, dirs, files in os.walk(os.path.join(base, 'assets')):
        dirs.sort()
        for name in sorted(files):
            path = os.path.join(root, name)
            arc = 'assets/' + os.path.relpath(path, os.path.join(base, 'assets')).replace(os.sep, '/')
            z.write(path, arc)
print('Packaged fresh app DEX with pinned VISION 7.3 dependency runtime.')
PYZIP

# AAPT2 has already emitted a valid APK resource table. Keep its normal
# compression choices; resources.arsc is stored, XML resources may be deflated.
# Native libraries are deflated above and extractNativeLibs=true in the manifest.
# Avoid a second full ZIP rewrite: it needlessly recompresses the 47 MB runtime
# and can exceed the build environment time limit.

"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

mv build/aligned.apk build/VISION-8.7.12-unsigned-aligned.apk

echo "BUILD OK (UNSIGNED - sign with the owner original VISION key)"
ls -lh build/VISION-8.7.12-unsigned-aligned.apk
