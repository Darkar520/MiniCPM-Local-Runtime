#!/usr/bin/env sh
set -eu

if [ "$#" -ne 2 ]; then
    printf 'Usage: sh %s <JDK include directory> <existing scratch directory>\n' "$0" >&2
    exit 2
fi

jni_include=$1
scratch=$2
root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
omni="$root/llama.cpp-omni"
mkdir -p "$scratch/include/android"

# The test links to the wrapper without the Android log service or libjvm.
cat > "$scratch/include/android/log.h" <<'EOF'
#pragma once
#define ANDROID_LOG_DEFAULT 1
#define ANDROID_LOG_VERBOSE 2
#define ANDROID_LOG_DEBUG 3
#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_WARN 5
#define ANDROID_LOG_ERROR 6
int __android_log_print(int, const char *, const char *, ...);
int __android_log_write(int, const char *, const char *);
EOF

cat > "$scratch/include/jni_md.h" <<'EOF'
#pragma once
#define JNIEXPORT
#define JNIIMPORT
#define JNICALL
typedef int jint;
typedef long long jlong;
typedef signed char jbyte;
EOF

"${CXX:-clang++}" -std=c++17 -O1 -g -ffunction-sections -fdata-sections \
    -fno-omit-frame-pointer -fsanitize=address,undefined -DMINICPM_RUNTIME_LAB=1 \
    -I"$scratch/include" -I"$jni_include" \
    -I"$root/MiniCPM-V-demo-Android/app/src/main/cpp" \
    -I"$omni/include" -I"$omni/ggml/include" -I"$omni/common" \
    -I"$omni/tools/mtmd" -I"$omni/vendor" \
    "$root/tests/integration/func001_native_ownership.cpp" \
    -Wl,--gc-sections -o "$scratch/func001_native_ownership"
ASAN_OPTIONS=detect_leaks=1 UBSAN_OPTIONS=halt_on_error=1 "$scratch/func001_native_ownership"
