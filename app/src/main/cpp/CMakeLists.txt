cmake_minimum_required(VERSION 3.22)
project(callscribe CXX)
set(CMAKE_CXX_STANDARD 17)

# Bibliotecas precompiladas por scripts/setup.sh
set(PRE ${CMAKE_CURRENT_SOURCE_DIR}/prebuilt)
set(JNILIBS ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

add_library(sherpa SHARED IMPORTED)
set_target_properties(sherpa PROPERTIES IMPORTED_LOCATION ${JNILIBS}/libsherpa-onnx-c-api.so)
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES IMPORTED_LOCATION ${JNILIBS}/libonnxruntime.so)
add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION ${PRE}/${ANDROID_ABI}/libtinyasr.a)

foreach(L llama ggml ggml-base)
  add_library(${L} SHARED IMPORTED)
  set_target_properties(${L} PROPERTIES IMPORTED_LOCATION ${JNILIBS}/lib${L}.so)
endforeach()

add_library(callscribe SHARED engine.cpp summary.cpp jni.cpp)
target_include_directories(callscribe PRIVATE ${PRE}/include)
target_link_libraries(callscribe PRIVATE sherpa onnxruntime tinyasr llama ggml ggml-base)
