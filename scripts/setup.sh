#!/bin/bash
# Compila las bibliotecas nativas que no van en el código fuente.
# Todo sale de su código fuente. También ONNX Runtime: el paquete oficial (Maven Central) y el que usa sherpa-onnx
# llevan dentro la telemetría de Microsoft, y aquí se compila con --no_telemetry. Tarda: cerca de una hora por ABI.
# Necesita: ANDROID_HOME con ndk;28.2.13676358 y cmake;3.31.6, rustup, cmake, ninja, python3, git.
# Uso: scripts/setup.sh [arm64-v8a] [x86_64]     (sin argumentos: arm64-v8a)
set -euo pipefail
SHERPA=87a97542c058ae91321cbe85ddeee4019fe633f4   # la 2.0.4 publicada aún no trae Nemotron 3 Diarization
TINYASR=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
ORT=fab30a46491a40f5e4c968b80e8a59acbbb91b53      # 1.32.0
LLAMA=6ea86e84164929ef675bc0dbbfaef131f9117427
cd "$(dirname "$0")/.."
ROOT=$PWD; W=$ROOT/build/native; mkdir -p "$W"; cd "$W"
NDK=${NDK:-$ANDROID_HOME/ndk/28.2.13676358}
BIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin)

fetch() { # url commit carpeta [lo que no hace falta bajar]
  [ -d "$3" ] && return
  git init -q "$3.tmp"; git -C "$3.tmp" remote add origin "$1"
  git -C "$3.tmp" config remote.origin.promisor true; git -C "$3.tmp" config remote.origin.partialclonefilter blob:none
  [ -z "${4:-}" ] || git -C "$3.tmp" sparse-checkout set --no-cone '/*' "!$4"
  git -C "$3.tmp" fetch -q --depth 1 --filter=blob:none origin "$2"; git -C "$3.tmp" checkout -q FETCH_HEAD
  mv "$3.tmp" "$3"
}
fetch https://github.com/k2-fsa/sherpa-onnx $SHERPA sherpa-onnx
fetch https://github.com/dkaraush/tinyasr $TINYASR tinyasr /models/   # 1,3 GB que la app descarga aparte
fetch https://github.com/ggml-org/llama.cpp $LLAMA llama.cpp
# Añade a cada palabra la seguridad del modelo ("conf"), que TinyASR calcula pero no da.
git -C tinyasr diff --quiet && git -C tinyasr apply "$ROOT/scripts/tinyasr-confianza.patch"
fetch https://github.com/microsoft/onnxruntime $ORT onnxruntime
mkdir -p ort-include
cp onnxruntime/include/onnxruntime/core/session/*.h onnxruntime/include/onnxruntime/core/session/*.inc \
  onnxruntime/include/onnxruntime/core/providers/{cpu,nnapi}/*_provider_factory.h ort-include/

P=$ROOT/app/src/main/cpp/prebuilt; mkdir -p "$P/include"
cp sherpa-onnx/sherpa-onnx/c-api/c-api.h tinyasr/include/tinyasr.h llama.cpp/include/llama.h llama.cpp/ggml/include/*.h "$P/include/"
[ $# -gt 0 ] || set -- arm64-v8a
for ABI in "$@"; do
  case $ABI in arm64-v8a) T=aarch64-linux-android ;; x86_64) T=x86_64-linux-android ;; *) echo "ABI no preparada: $ABI"; exit 1 ;; esac
  rustup target add $T
  V=$(echo $T | tr 'a-z-' 'A-Z_')
  (cd tinyasr && env "CARGO_TARGET_${V}_LINKER=$BIN/${T}26-clang" cargo build --release --features c-api --target $T)
  python3 onnxruntime/tools/ci_build/build.py --build_dir "$W/ort-$ABI" --config Release --update --build --parallel \
    --skip_tests --skip_submodule_sync --skip_pip_install --allow_running_as_root --compile_no_warning_as_error \
    --cmake_generator Ninja --android --android_sdk_path "$ANDROID_HOME" --android_ndk_path "$NDK" --android_abi $ABI \
    --android_api 26 --build_shared_lib --use_nnapi --no_telemetry --targets onnxruntime --cmake_extra_defines onnxruntime_BUILD_UNIT_TESTS=OFF
  export SHERPA_ONNXRUNTIME_LIB_DIR=$W/ort-$ABI/Release SHERPA_ONNXRUNTIME_INCLUDE_DIR=$W/ort-include
  cmake -S sherpa-onnx -B sherpa-$ABI -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
    -DSHERPA_ONNX_ENABLE_C_API=ON -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=ON -DSHERPA_ONNX_ENABLE_TTS=OFF \
    -DSHERPA_ONNX_ENABLE_BINARY=OFF -DSHERPA_ONNX_ENABLE_PYTHON=OFF -DSHERPA_ONNX_ENABLE_TESTS=OFF \
    -DSHERPA_ONNX_ENABLE_CHECK=OFF -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF -DSHERPA_ONNX_ENABLE_JNI=OFF
  ninja -C sherpa-$ABI sherpa-onnx-c-api
  # Una variante de ggml por generación de procesador; se elige al arrancar.
  cmake -S llama.cpp -B llama-$ABI -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
    -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DLLAMA_OPENSSL=OFF \
    -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF
  ninja -C llama-$ABI llama
  J=$ROOT/app/src/main/jniLibs/$ABI; mkdir -p "$J" "$P/$ABI"
  "$BIN/llvm-strip" -o "$J/libsherpa-onnx-c-api.so" sherpa-$ABI/lib/libsherpa-onnx-c-api.so
  for L in llama-$ABI/bin/*.so; do "$BIN/llvm-strip" -o "$J/$(basename "$L")" "$L"; done
  "$BIN/llvm-strip" -o "$J/libonnxruntime.so" "$W/ort-$ABI/Release/libonnxruntime.so"
  cp tinyasr/target/$T/release/libtinyasr.a "$P/$ABI/"
done
