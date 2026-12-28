#!/usr/bin/env bash
set -euo pipefail

# Cross-compile minimal LGPL-2.1+ FFmpeg spdif muxer and link libcineark_spdif.so
# into app-tv/src/main/jniLibs/<abi>/libcineark_spdif.so.
#
# Usage:
#   ANDROID_NDK_HOME=/path/to/ndk bash native/ffmpeg-spdif/build_ffmpeg_spdif.sh
#
# Optional environment variables:
#   ABIS="arm64-v8a armeabi-v7a"   (add x86_64 for emulator testing)
#   FFMPEG_VERSION="7.1.1"
#   FFMPEG_SHA256=""               (optional tarball SHA-256 check)
#   FFMPEG_SRC_DIR=""              (reuse an already extracted FFmpeg source tree)
#   API_LEVEL="24"
#   BUILD_ROOT="/tmp/cineark-ffmpeg-spdif"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "${NDK}" || ! -d "${NDK}" ]]; then
    echo "ERROR: Set ANDROID_NDK_HOME or ANDROID_NDK_ROOT to a valid Android NDK directory." >&2
    exit 1
fi

ABIS="${ABIS:-arm64-v8a armeabi-v7a}"
FFMPEG_VERSION="${FFMPEG_VERSION:-7.1.1}"
FFMPEG_SHA256="${FFMPEG_SHA256:-}"
API_LEVEL="${API_LEVEL:-24}"
BUILD_ROOT="${BUILD_ROOT:-/tmp/cineark-ffmpeg-spdif}"
OUTPUT_JNILIBS="${REPO_ROOT}/app-tv/src/main/jniLibs"

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
case "${HOST_OS}" in
    linux*)  HOST_TAG="linux-x86_64" ;;
    darwin*)
        if [[ -d "${NDK}/toolchains/llvm/prebuilt/darwin-arm64" ]]; then
            HOST_TAG="darwin-arm64"
        else
            HOST_TAG="darwin-x86_64"
        fi
        ;;
    *)
        echo "ERROR: Unsupported host OS '${HOST_OS}'. Run on Linux/WSL/macOS or use GitHub Actions." >&2
        exit 1
        ;;
esac

TOOLCHAIN="${NDK}/toolchains/llvm/prebuilt/${HOST_TAG}"
SYSROOT="${TOOLCHAIN}/sysroot"
STRIP_BIN="${TOOLCHAIN}/bin/llvm-strip"
CMAKE_BIN="${CMAKE_BIN:-$(command -v cmake)}"
NINJA_BIN="${NINJA_BIN:-$(command -v ninja || true)}"

if [[ ! -d "${TOOLCHAIN}" ]]; then
    echo "ERROR: NDK LLVM toolchain not found at ${TOOLCHAIN}" >&2
    exit 1
fi
if [[ -z "${CMAKE_BIN}" ]]; then
    echo "ERROR: cmake not found in PATH." >&2
    exit 1
fi

mkdir -p "${BUILD_ROOT}"

SRC_DIR="${FFMPEG_SRC_DIR:-${BUILD_ROOT}/ffmpeg-${FFMPEG_VERSION}}"
if [[ ! -f "${SRC_DIR}/configure" ]]; then
    TARBALL="${BUILD_ROOT}/ffmpeg-${FFMPEG_VERSION}.tar.xz"
    URL="https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz"
    if [[ ! -f "${TARBALL}" ]]; then
        echo "==> Downloading FFmpeg ${FFMPEG_VERSION}..."
        curl -fSL "${URL}" -o "${TARBALL}"
    fi
    if [[ -n "${FFMPEG_SHA256}" ]]; then
        echo "${FFMPEG_SHA256}  ${TARBALL}" | sha256sum -c -
    fi
    echo "==> Extracting ${TARBALL}..."
    tar -xf "${TARBALL}" -C "${BUILD_ROOT}"
fi

JOBS="$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)"

for ABI in ${ABIS}; do
    case "${ABI}" in
        arm64-v8a)
            FF_ARCH="aarch64"
            TARGET_TRIPLE="aarch64-linux-android"
            EXTRA_CFLAGS="-fPIC -O2"
            ;;
        armeabi-v7a)
            FF_ARCH="arm"
            TARGET_TRIPLE="armv7a-linux-androideabi"
            EXTRA_CFLAGS="-fPIC -O2 -march=armv7-a -mfloat-abi=softfp -mfpu=neon"
            ;;
        x86_64)
            FF_ARCH="x86_64"
            TARGET_TRIPLE="x86_64-linux-android"
            EXTRA_CFLAGS="-fPIC -O2"
            ;;
        *)
            echo "ERROR: Unsupported ABI '${ABI}'" >&2
            exit 1
            ;;
    esac

    CC="${TOOLCHAIN}/bin/${TARGET_TRIPLE}${API_LEVEL}-clang"
    CXX="${TOOLCHAIN}/bin/${TARGET_TRIPLE}${API_LEVEL}-clang++"
    AR="${TOOLCHAIN}/bin/llvm-ar"
    RANLIB="${TOOLCHAIN}/bin/llvm-ranlib"
    NM="${TOOLCHAIN}/bin/llvm-nm"

    FF_BUILD_DIR="${BUILD_ROOT}/ffbuild-${ABI}"
    FF_PREFIX="${BUILD_ROOT}/ffprefix-${ABI}"
    CMAKE_BUILD_DIR="${BUILD_ROOT}/cmake-${ABI}"

    echo "==> [${ABI}] Configuring minimal LGPL FFmpeg ${FFMPEG_VERSION} (spdif muxer only)..."
    rm -rf "${FF_BUILD_DIR}" "${FF_PREFIX}" "${CMAKE_BUILD_DIR}"
    mkdir -p "${FF_BUILD_DIR}" "${FF_PREFIX}"

    (
        cd "${FF_BUILD_DIR}"
        "${SRC_DIR}/configure" \
            --prefix="${FF_PREFIX}" \
            --enable-cross-compile \
            --target-os=android \
            --arch="${FF_ARCH}" \
            --sysroot="${SYSROOT}" \
            --cc="${CC}" \
            --cxx="${CXX}" \
            --ar="${AR}" \
            --ranlib="${RANLIB}" \
            --nm="${NM}" \
            --strip="${STRIP_BIN}" \
            --extra-cflags="${EXTRA_CFLAGS} -fvisibility=hidden -ffunction-sections -fdata-sections" \
            --extra-ldflags="-Wl,-z,max-page-size=16384" \
            --disable-gpl \
            --disable-nonfree \
            --disable-shared \
            --enable-static \
            --enable-pic \
            --enable-small \
            --disable-asm \
            --disable-everything \
            --enable-muxer=spdif \
            --enable-protocol=null \
            --disable-programs \
            --disable-doc \
            --disable-debug \
            --disable-network \
            --disable-zlib \
            --disable-bzlib \
            --disable-iconv \
            --disable-lzma \
            --disable-avdevice \
            --disable-swscale \
            --disable-swresample \
            --disable-avfilter \
            --disable-postproc \
            --disable-symver

        make -j"${JOBS}"
        make install
    )

    echo "==> [${ABI}] Building libcineark_spdif.so via CMake..."
    CMAKE_ARGS=(
        -S "${SCRIPT_DIR}"
        -B "${CMAKE_BUILD_DIR}"
        -DCMAKE_TOOLCHAIN_FILE="${NDK}/build/cmake/android.toolchain.cmake"
        -DANDROID_ABI="${ABI}"
        -DANDROID_PLATFORM="android-${API_LEVEL}"
        -DANDROID_STL=c++_static
        -DCMAKE_BUILD_TYPE=Release
        -DFFMPEG_INSTALL_DIR="${FF_PREFIX}"
    )
    if [[ -n "${NINJA_BIN}" ]]; then
        CMAKE_ARGS+=(-G Ninja)
    fi
    "${CMAKE_BIN}" "${CMAKE_ARGS[@]}"
    "${CMAKE_BIN}" --build "${CMAKE_BUILD_DIR}" --parallel "${JOBS}"

    mkdir -p "${OUTPUT_JNILIBS}/${ABI}"
    OUT_SO="${OUTPUT_JNILIBS}/${ABI}/libcineark_spdif.so"
    cp "${CMAKE_BUILD_DIR}/libcineark_spdif.so" "${OUT_SO}"
    "${STRIP_BIN}" --strip-unneeded "${OUT_SO}"
    ls -lh "${OUT_SO}"
done

echo "==> Done. Built libraries written to ${OUTPUT_JNILIBS}/"
