# On-device transcription of kept clips below Android 13 (spec §12): whisper.cpp, CPU only.
# whisper.cpp/ is v1.9.5 trimmed to the library and ggml's CPU backend (see whisper.cpp/MNEMO.md).
cmake_minimum_required(VERSION 3.22.1)
project(mnemo_whisper C CXX)

set(CMAKE_CXX_STANDARD 17)

# Static libraries folded into one .so, so the APK carries a single native library.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
# Baseline ARM only: an Android 11 phone may be an ARMv8.0 core with no fp16 or dot product, and a build
# tuned for this Mac would crash there with SIGILL.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# ggml's own thread pool; OpenMP would need libomp.so packed beside us.
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)

if (ANDROID_ABI STREQUAL "armeabi-v7a")
    add_compile_options(-mfpu=neon-vfpv4)
endif ()

add_subdirectory(whisper.cpp whisper EXCLUDE_FROM_ALL)

add_library(mnemo_whisper SHARED whisper_jni.cpp)
target_link_libraries(mnemo_whisper PRIVATE whisper log)

if (NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    target_compile_options(mnemo_whisper PRIVATE -O3 -fvisibility=hidden)
    target_link_options(mnemo_whisper PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif ()
# Google Play needs 16 KB page alignment for apps on Android 15+ devices.
target_link_options(mnemo_whisper PRIVATE -Wl,-z,max-page-size=16384)
