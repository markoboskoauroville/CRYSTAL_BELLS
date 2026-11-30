# Crystal Bells v24, SPACES: the convolution reverb's native library.
# Built by the Android Gradle plugin for the phone, and on the GitHub runner for the JVM unit tests (the workflow's
# "host" step: cmake -S player/src/main/cpp -B native-host), so the tests run the very code the phone runs.
cmake_minimum_required(VERSION 3.18)
project(crystalspaces CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# the APK is built as "debug" (signing, name), but the sound must be fast: no -O0, no asserts in the hot loops
string(REPLACE "-O0" "" CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG}")

add_library(crystalspaces SHARED
    spaces_jni.cpp
    fftconvolver/AudioFFT.cpp
    fftconvolver/FFTConvolver.cpp
    fftconvolver/TwoStageFFTConvolver.cpp
    fftconvolver/Utilities.cpp)
target_compile_options(crystalspaces PRIVATE -O3 -g0 -fno-finite-math-only)
target_compile_definitions(crystalspaces PRIVATE NDEBUG)

if(ANDROID)
    # 16 KB pages (Android 15+); stripped here, because the plugin's own strip step could not find its tool
    target_link_options(crystalspaces PRIVATE "-Wl,-z,max-page-size=16384" "-s")
else()
    find_package(JNI REQUIRED)
    target_include_directories(crystalspaces PRIVATE ${JNI_INCLUDE_DIRS})
    find_package(Threads REQUIRED)
    target_link_libraries(crystalspaces PRIVATE Threads::Threads)
endif()
