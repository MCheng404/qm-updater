#!/usr/bin/env bash
# 在本地 WSL（Ubuntu）中模拟 GitHub Actions 的 Android 构建 job：
#   - .github/workflows/release.yml    → release（tag 形如 v2.4.2，versionCode = X*10000+Y*100+Z）
#   - .github/workflows/test-build.yml → test（tag 形如 v2.4.2-build.87，versionCode = 87）
#
# 与 workflow 的 android job 对齐的步骤：
#   干净检出 → Setup Java 17 → Resolve tag → (无 secrets 时跳过 keystore 解码)
#   → BUILD_VERSION/BUILD_NUMBER 注入 → ./gradlew :app:assembleRelease
#   → 收集 dist-android/qm-updater-<version>-{universal,arm64-v8a,armeabi-v7a,x86_64,x86}.apk
#     + SHA256SUMS-android.txt（并 sha256sum -c 校验）
#
# 用法（在 WSL 里，仓库根目录执行）：
#   bash scripts/wsl-android-ci.sh          # 依次模拟正式版 + 测试版
#   bash scripts/wsl-android-ci.sh release v2.4.2
#   bash scripts/wsl-android-ci.sh test v2.4.2-build.87
#
# 前置条件（只需一次）：
#   JDK 17（/usr/lib/jvm/java-17-openjdk-amd64 或设置 JAVA_HOME）
#   Android SDK：$HOME/android-sdk，含 platforms;android-37.2 与 build-tools;37.0.0
#
# 产物：~/ci/out/<release|test>/{build.log,collect.log,android-artifacts/}
set -uo pipefail

MODE="${1:-both}"
TAG="${2:-}"

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

# 若宿主机代理可用（WSL 镜像网络下 127.0.0.1:7897 指向 Windows 代理），让 Gradle/Java 走代理；否则直连
if [ -n "${https_proxy:-}" ] || curl -s -o /dev/null -m 2 http://127.0.0.1:7897; then
  PROXY_HOST="${https_proxy:-http://127.0.0.1:7897}"
  PROXY_HOST="${PROXY_HOST#http://}"; PROXY_PORT="${PROXY_HOST##*:}"; PROXY_HOST="${PROXY_HOST%%:*}"
  PROXY_OPTS="-Dhttp.proxyHost=$PROXY_HOST -Dhttp.proxyPort=$PROXY_PORT -Dhttps.proxyHost=$PROXY_HOST -Dhttps.proxyPort=$PROXY_PORT"
  export GRADLE_OPTS="${GRADLE_OPTS:-} $PROXY_OPTS"
  export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} $PROXY_OPTS"
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$(cd "$SCRIPT_DIR/.." && pwd)"
WORK="$HOME/ci/qm-updater"
OUT="$HOME/ci/out"

echo "===== [0] 准备 runner 工作目录（干净检出，不含 build/.gradle/local.properties）====="
rm -rf "$WORK" "$OUT"; mkdir -p "$WORK/android" "$OUT"
cp -a "$SRC/package.json" "$WORK/package.json"
(cd "$SRC/android" && tar --exclude='./.gradle' --exclude='./.kotlin' --exclude='./build' --exclude='./app/build' --exclude='./local.properties' --exclude='./app/ci.ks' -cf - .) | (cd "$WORK/android" && tar -xf -)
chmod +x "$WORK/android/gradlew"
# Windows 工作树里 gradlew 是 CRLF（git autocrlf）；Linux runner 的 checkout 是 LF，这里还原为 LF
sed -i 's/\r$//' "$WORK/android/gradlew"
"$JAVA_HOME/bin/java" -version 2>&1 | head -2
ls "$ANDROID_HOME/platforms" "$ANDROID_HOME/build-tools" 2>/dev/null

run_android_job() {
  local mode="$1" tag="$2"   # mode = release | test
  local version build_number jobdir rc crc apk
  echo
  echo "################################################################"
  echo "### 模拟 workflow android job：mode=$mode tag=$tag"
  echo "################################################################"
  # ---- Resolve release tag / Resolve test version（复刻 workflow 脚本）----
  case "$tag" in v[0-9]*) ;; *) echo "需要一个形如 vX.Y.Z 的 tag，当前解析为 '$tag'。" >&2; return 1;; esac
  version="${tag#v}"
  if [ "$mode" = "release" ]; then
    IFS=. read -r major minor patch <<< "$version"
    build_number=$(( major * 10000 + minor * 100 + patch ))
  else
    build_number="${version##*-build.}"
  fi
  echo "versionName=$version, versionCode=$build_number"
  jobdir="$OUT/$mode"; mkdir -p "$jobdir"; rm -rf "$WORK/dist-android"

  # ---- Decode keystore / properties：本地无 secrets，变量为空 → 按 workflow 的 if 条件跳过 ----
  if [ -n "${KEYSTORE:-}" ]; then echo "$KEYSTORE" | base64 --decode > "$WORK/android/app/ci.ks"; fi
  if [ -n "${PROPERTIES:-}" ]; then echo "$PROPERTIES" | base64 --decode > "$WORK/android/local.properties"; fi

  # ---- Build Android APK (release) ----
  ( cd "$WORK/android" && BUILD_VERSION="$version" BUILD_TAG="" BUILD_NUMBER="$build_number" \
      ./gradlew :app:assembleRelease --console=plain ) > "$jobdir/build.log" 2>&1
  rc=$?
  tail -n 20 "$jobdir/build.log"
  if [ $rc -ne 0 ]; then echo "BUILD FAILED ($mode) rc=$rc"; return $rc; fi

  # ---- Collect Android artifacts ----
  (
    cd "$WORK" || exit 1
    v="$version"
    mkdir -p dist-android
    shopt -s nullglob
    apks=(android/app/build/outputs/apk/release/*.apk)
    if [ "${#apks[@]}" -eq 0 ]; then echo "未找到 Android APK" >&2; exit 1; fi
    for apk in "${apks[@]}"; do
      name=$(basename "$apk")
      case "$name" in
        *universal*) abi=universal ;;
        *arm64-v8a*) abi=arm64-v8a ;;
        *armeabi-v7a*) abi=armeabi-v7a ;;
        *x86_64*) abi=x86_64 ;;
        *x86*) abi=x86 ;;
        *) echo "无法识别 APK ABI: $name" >&2; exit 1 ;;
      esac
      cp "$apk" "dist-android/qm-updater-$v-$abi.apk"
    done
    for abi in universal arm64-v8a armeabi-v7a x86_64 x86; do
      test -f "dist-android/qm-updater-$v-$abi.apk" || { echo "缺少 $abi APK" >&2; exit 1; }
    done
    cd dist-android || exit 1
    sha256sum qm-updater-*.apk > SHA256SUMS-android.txt
    ls -la
    cat SHA256SUMS-android.txt
    [ "$(wc -l < SHA256SUMS-android.txt)" -eq 5 ] || { echo "期望 5 条 Android 校验和" >&2; exit 1; }
    grep -Eq '^[0-9a-f]{64}  qm-updater-.+-[a-z0-9_-]+\.apk$' SHA256SUMS-android.txt || { echo "校验和格式非法" >&2; exit 1; }
    sha256sum -c SHA256SUMS-android.txt
  ) 2>&1 | tee "$jobdir/collect.log"
  crc=${PIPESTATUS[0]}
  if [ $crc -ne 0 ]; then echo "COLLECT FAILED ($mode) rc=$crc"; return $crc; fi

  # 保存上传构件（对应 actions/upload-artifact@v4，name: android-artifacts）
  mkdir -p "$jobdir/android-artifacts"
  cp -a "$WORK/dist-android/." "$jobdir/android-artifacts/"
  echo "JOB_OK mode=$mode version=$version versionCode=$build_number"
}

case "$MODE" in
  release) run_android_job release "${TAG:-v2.4.2}" || exit 1 ;;
  test)    run_android_job test "${TAG:-v2.4.2-build.87}" || exit 1 ;;
  both)
    run_android_job release "${TAG:-v2.4.2}" || exit 1
    run_android_job test "v2.4.2-build.87" || exit 1
    ;;
  *) echo "用法: $0 [both|release|test] [tag]" >&2; exit 2 ;;
esac

echo
echo "===== 汇总产物（~/ci/out）====="
find "$OUT" -maxdepth 3 -type f \( -name "*.apk" -o -name "*.txt" \) -exec ls -la {} \;
echo "WSL_CI_ALL_DONE"