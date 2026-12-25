#!/bin/bash
# 手动打包签名 APK（无 Gradle）：aapt2 + javac + d8 + zipalign + apksigner
# 前置：JDK 17 + Android SDK（platforms/android-34、build-tools/34.0.0）
# 用法：export JAVA_HOME=/path/to/jdk17 ANDROID_SDK_ROOT=/path/to/android-sdk
#       ./build.sh
# 可选：DELIVER=/path/to/out.apk 额外复制一份成品到该路径
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
: "${JAVA_HOME:?请先设置 JAVA_HOME 指向 JDK 17}"
: "${ANDROID_SDK_ROOT:?请先设置 ANDROID_SDK_ROOT 指向 Android SDK}"
SDK="$ANDROID_SDK_ROOT"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$APP_DIR/build"
OUT_APK="$BUILD/kanxia.apk"
KEYSTORE="${KEYSTORE:-$APP_DIR/release.keystore}"
PASS_FILE="${KEYSTORE_PASS_FILE:-$APP_DIR/keystore.pass}"
ALIAS="${KEY_ALIAS:-kanxia}"

if [ ! -x "$JAVA_HOME/bin/javac" ] || [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "工具链不全：需要 JDK 17 + Android SDK platform 34 + build-tools 34.0.0" >&2
  exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

# 签名密钥：首次构建自动生成，之后一直复用，保证新版能覆盖安装旧版。
# release.keystore 与 keystore.pass 已被 .gitignore 排除，切勿提交到仓库；
# 丢了密钥，新版将无法覆盖安装旧版（只能卸载重装）。
if [ ! -f "$KEYSTORE" ]; then
  if [ ! -f "$PASS_FILE" ]; then
    python3 -c "import secrets,string;print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(32)))" > "$PASS_FILE"
    chmod 600 "$PASS_FILE"
  fi
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$(cat "$PASS_FILE")" -keypass "$(cat "$PASS_FILE")" \
    -dname "CN=Kanxia, O=Personal, C=CN"
  chmod 600 "$KEYSTORE"
  echo "已生成签名密钥：$KEYSTORE（务必妥善保管，不要提交到 Git）"
fi

rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex"

echo "== aapt2 compile/link =="
"$BT/aapt2" compile --dir "$APP_DIR/res" -o "$BUILD/compiled.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  "$BUILD/compiled.zip"

echo "== javac =="
find "$APP_DIR/src" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== d8 =="
# shellcheck disable=SC2046
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

echo "== 打包/对齐/签名 =="
cp "$BUILD/unsigned.apk" "$BUILD/with-dex.apk"
jar uf "$BUILD/with-dex.apk" -C "$BUILD/dex" classes.dex
"$BT/zipalign" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"
KS_PASS="$(cat "$PASS_FILE")" "$BT/apksigner" sign \
  --ks "$KEYSTORE" --ks-key-alias "$ALIAS" \
  --ks-pass "env:KS_PASS" --key-pass "env:KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT_APK" "$BUILD/aligned.apk"

echo "== 验证 =="
"$BT/apksigner" verify --verbose "$OUT_APK"
"$BT/aapt2" dump badging "$OUT_APK" | head -5

if [ -n "${DELIVER:-}" ]; then
  mkdir -p "$(dirname "$DELIVER")"
  cp "$OUT_APK" "$DELIVER"
  echo "已复制到: $DELIVER"
fi
echo "APK: $OUT_APK"
ls -l "$OUT_APK"
sha256sum "$OUT_APK"
