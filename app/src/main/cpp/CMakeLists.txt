# 1.36.0 — native AEC library (SpeexDSP 1.2.1, vendored).
#
# The app had zero native code before this release, so this file
# is also the CI proof: if the NDK/CMake install step in
# .github/workflows/build-apk.yml cannot build this, the PR build
# fails loudly instead of shipping a no-op (see BUILD_NOTES).
# arm64-v8a only (matches the app's abiFilters in build.gradle.kts).
cmake_minimum_required(VERSION 3.18.1)

project(jarvis_aec)

# C++17 for the JNI wrapper + core. CMake compiles the .c
# SpeexDSP sources with the C compiler and the .cpp files with
# the C++ compiler (the C sources are NOT C++-clean — void*
# assignments — so they must stay .c). -O2: the AEC runs per
# 10 ms frame on the listening path; -Os would be fine too,
# -O2 is the safer latency choice on a hot loop.
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(
    jarvis_aec
    SHARED
    jarvis_aec.cpp
    aec_core.cpp
    speexdsp/mdf.c
    speexdsp/resample.c
    speexdsp/kiss_fft.c
    speexdsp/kiss_fftr.c
    speexdsp/smallft.c
    speexdsp/fftwrap.c
    speexdsp/filterbank.c
    speexdsp/buffer.c
    speexdsp/scal.c
)

target_include_directories(
    jarvis_aec
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/speexdsp
    ${CMAKE_CURRENT_SOURCE_DIR}/speexdsp/include
)

target_compile_definitions(jarvis_aec PRIVATE HAVE_CONFIG_H=1)
target_compile_options(jarvis_aec PRIVATE -O2)

find_library(log-lib log)
target_link_libraries(jarvis_aec ${log-lib})
