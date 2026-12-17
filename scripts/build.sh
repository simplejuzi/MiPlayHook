#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${ANDROID_JAR:?set ANDROID_JAR to API30 android.jar}"
: "${LIBXPOSED_JAR:?set LIBXPOSED_JAR to libxposed api classes.jar}"
: "${RV_JAR:?set RV_JAR}"
: "${CORE_JAR:?set CORE_JAR}"
: "${CUSTOMVIEW_JAR:?set CUSTOMVIEW_JAR}"
: "${R8_JAR:?set R8_JAR}"
: "${KEYSTORE:?set KEYSTORE}"
: "${KEY_ALIAS:=hook}"
: "${KEYSTORE_PASS:?set KEYSTORE_PASS}"
OUT="${OUT:-$ROOT/build}"
rm -rf "$OUT"
mkdir -p "$OUT/out" "$OUT/out2" "$OUT/dex1" "$OUT/dex2" "$OUT/stage"
MAIN_SRC=$(find "$ROOT/src" -name '*.java' ! -path '*/hook/merge/*')
MERGE_SRC=$(find "$ROOT/src" -name 'MergedAdapter.java')
javac -source 8 -target 8 -nowarn -cp "$ANDROID_JAR:$LIBXPOSED_JAR" -d "$OUT/out" $MAIN_SRC
javac -source 8 -target 8 -nowarn -cp "$ANDROID_JAR:$RV_JAR:$CORE_JAR:$CUSTOMVIEW_JAR" -d "$OUT/out2" $MERGE_SRC
java -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 29 \
  --lib "$ANDROID_JAR" --lib "$LIBXPOSED_JAR" --output "$OUT/dex1" $(find "$OUT/out" -name '*.class')
java -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 29 \
  --lib "$ANDROID_JAR" --lib "$RV_JAR" --lib "$CORE_JAR" --lib "$CUSTOMVIEW_JAR" \
  --output "$OUT/dex2" $(find "$OUT/out2" -name '*.class')
cp "$OUT/dex2/classes.dex" "$OUT/stage/merge.dex"
mkdir -p "$OUT/stage/assets" "$OUT/stage/lib"
cp -r "$ROOT/assets/." "$OUT/stage/assets/"
cp "$OUT/stage/merge.dex" "$OUT/stage/assets/merge.dex"
cp -r "$ROOT/lib/." "$OUT/stage/lib/"
cp -r "$ROOT/META-INF" "$OUT/stage/META-INF"
cd "$OUT"
aapt package -f -M "$ROOT/AndroidManifest.xml" -S "$ROOT/res" -I "$ANDROID_JAR" -F unsigned.apk
(cd dex1 && zip -q -j ../unsigned.apk classes.dex)
(cd stage && zip -q -r ../unsigned.apk assets META-INF lib)
zipalign -f -p 4 unsigned.apk aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:$KEYSTORE_PASS" \
  --out "$ROOT/MiPlayHook-release.apk" aligned.apk
apksigner verify "$ROOT/MiPlayHook-release.apk"
echo "Built: $ROOT/MiPlayHook-release.apk"
