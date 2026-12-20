#!/usr/bin/env bash
#
# 无需 Gradle / Android Studio 的备用构建脚本（aapt2 + javac + d8 + apksigner）。
#
# 依赖：
#   - JDK 17+
#   - Android SDK：platforms;android-34 + build-tools;34.0.0（local.properties 或 ANDROID_HOME 指定）
#   - aapt2（PATH 中的原生 aapt2，或 build-tools 自带的）
#   - 网络（首次运行下载 Shizuku AAR 到 libs/shizuku/）
#
# 产物：dist/FakeCallSMS-debug.apk
#
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

# ---------------- 工具定位 ----------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -f local.properties ]; then
  SDK="$(sed -n 's/^sdk.dir=//p' local.properties | tr -d '\r')"
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "错误：未找到 Android SDK（设置 ANDROID_HOME 或 local.properties 的 sdk.dir）" >&2
  exit 1
fi

# 优先固定 android-34（与 build.gradle 的 compileSdk 一致），否则取最高版本
if [ -f "$SDK/platforms/android-34/android.jar" ]; then
  ANDROID_JAR="$SDK/platforms/android-34/android.jar"
else
  ANDROID_JAR="$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)"
fi
if [ -z "$ANDROID_JAR" ]; then
  echo "错误：SDK 中没有 platforms/android-*/android.jar" >&2
  exit 1
fi

if [ -d "$SDK/build-tools/34.0.0" ]; then
  BT="$SDK/build-tools/34.0.0/"
else
  BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
fi
D8="$BT/d8"
APKSIGNER="$BT/apksigner"
# zipalign：优先 PATH 中的原生版本（arm64 环境 SDK 自带的是 x86）
if command -v zipalign >/dev/null 2>&1; then
  ZIPALIGN="$(command -v zipalign)"
else
  ZIPALIGN="$BT/zipalign"
fi

# aapt2：优先用 PATH 中的（x86 环境用 SDK 自带的，arm64 环境用系统的）
if command -v aapt2 >/dev/null 2>&1; then
  AAPT2="$(command -v aapt2)"
elif [ -x "${BT}aapt2" ]; then
  AAPT2="${BT}aapt2"
else
  echo "错误：找不到 aapt2" >&2
  exit 1
fi

command -v javac >/dev/null 2>&1 || { echo "错误：找不到 javac" >&2; exit 1; }
command -v zip >/dev/null 2>&1 || { echo "错误：找不到 zip" >&2; exit 1; }

echo ">> SDK      = $SDK"
echo ">> aapt2    = $AAPT2"
echo ">> d8       = $D8"

# ---------------- 依赖：Shizuku AAR ----------------
LIBS="$ROOT/libs/shizuku"
VER="13.1.5"
mkdir -p "$LIBS"

# 多源下载（CI 用 maven.google.com / maven central，被墙环境回退阿里云镜像）
dl() {
  local out="$1"; shift
  local u
  for u in "$@"; do
    if curl -fsSL -m 60 -o "$out" "$u" 2>/dev/null && [ -s "$out" ]; then
      return 0
    fi
  done
  echo "下载失败：$*" >&2
  return 1
}

fetch() { # group artifact
  local g="$1" a="$2"
  local jar="$LIBS/$a-$VER.jar"
  if [ ! -f "$jar" ]; then
    local aar="$LIBS/$a-$VER.aar"
    echo ">> 下载 $g:$a:$VER" >&2
    dl "$aar" \
      "https://repo1.maven.org/maven2/$g/$a/$VER/$a-$VER.aar" \
      "https://maven.aliyun.com/repository/public/$g/$a/$VER/$a-$VER.aar"
    rm -rf "$LIBS/$a"
    mkdir -p "$LIBS/$a"
    unzip -q -o "$aar" -d "$LIBS/$a"
    cp "$LIBS/$a/classes.jar" "$jar"
  fi
  echo "$jar"
}
SHIZUKU_JARS="$(fetch dev/rikka/shizuku api) $(fetch dev/rikka/shizuku aidl) $(fetch dev/rikka/shizuku shared) $(fetch dev/rikka/shizuku provider)"
# androidx.annotation（Shizuku 传递依赖，仅在 Google Maven）
ANNOT="$LIBS/annotation-1.3.0.jar"
if [ ! -f "$ANNOT" ]; then
  dl "$ANNOT" \
    "https://maven.google.com/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar" \
    "https://maven.aliyun.com/repository/google/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar" \
    "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar"
fi
SHIZUKU_JARS="$SHIZUKU_JARS $ANNOT"
for j in $SHIZUKU_JARS; do
  [ -f "$j" ] || { echo "缺少依赖：$j" >&2; exit 1; }
done

# ---------------- 构建目录 ----------------
OUT="$ROOT/build-manual"
GEN="$OUT/gen"
CLASSES="$OUT/classes"
DEX="$OUT/dex"
DIST="$ROOT/dist"
rm -rf "$OUT"
mkdir -p "$GEN" "$CLASSES" "$DEX" "$DIST"

APK_BASE="$OUT/base.apk"
APK_ALIGNED="$OUT/aligned.apk"
APK_FINAL="$DIST/FakeCallSMS-debug.apk"
PKG="io.github.wangzi5151.fakecallsms"

# ---------------- 1. 资源链接（生成 R.java + base.apk） ----------------
echo ">> [1/5] aapt2 link"
# AGP 8 起 manifest 不再写 package 属性（namespace 在 build.gradle），
# 裸 aapt2 仍需要它，这里注入一份临时 manifest（与 app/build.gradle 的 namespace 保持一致）。
MANIFEST_TMP="$OUT/AndroidManifest.xml"
sed "s|<manifest |<manifest package=\"$PKG\" |" app/src/main/AndroidManifest.xml > "$MANIFEST_TMP"
"$AAPT2" compile --dir app/src/main/res -o "$OUT/res.zip"
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST_TMP" \
  -R "$OUT/res.zip" \
  --auto-add-overlay \
  --java "$GEN" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name "1.0.0" \
  -o "$APK_BASE"

# ---------------- 2. 编译 Java ----------------
echo ">> [2/5] javac"
CP="$ANDROID_JAR"
for j in $SHIZUKU_JARS; do CP="$CP:$j"; done
find app/src/main/java "$GEN" -name "*.java" > "$OUT/sources.txt"
javac -nowarn -encoding UTF-8 \
  -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" \
  -classpath "$CP" \
  -d "$CLASSES" \
  @"$OUT/sources.txt" 2>&1 | grep -v "^warning:" || true

# ---------------- 3. dex ----------------
echo ">> [3/5] d8"
DEX_INPUTS="$SHIZUKU_JARS"
find "$CLASSES" -name "*.class" > "$OUT/classlist.txt"
"$D8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$DEX" \
  $(cat "$OUT/classlist.txt") $DEX_INPUTS

# ---------------- 4. 打包 dex ----------------
echo ">> [4/5] package dex"
(cd "$DEX" && zip -q -X "$APK_BASE" classes*.dex)

# ---------------- 5. 对齐 + 签名 ----------------
echo ">> [5/5] zipalign + apksigner"
"$ZIPALIGN" -f -p 4 "$APK_BASE" "$APK_ALIGNED"

KEYSTORE="$ROOT/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$APKSIGNER" sign --ks "$KEYSTORE" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$APK_FINAL" "$APK_ALIGNED"
"$APKSIGNER" verify --print-certs "$APK_FINAL" >/dev/null

echo
echo "构建完成：$APK_FINAL ($(wc -c < "$APK_FINAL") bytes)"
