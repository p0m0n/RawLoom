cmake_minimum_required(VERSION 3.22.1)
project(rawloom_native LANGUAGES CXX C)

# Стандарт C++20 для нативного кода Rawloom
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(RAWLOOM_LIBRAW_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/LibRaw"
        CACHE PATH "Path to LibRaw source directory")

add_library(rawloom_native SHARED
        rawloom_jni.cpp
)

find_library(log-lib log)
find_library(z-lib z)

if(EXISTS "${RAWLOOM_LIBRAW_DIR}/libraw/libraw.h")
    message(STATUS "[Rawloom] Found LibRaw at ${RAWLOOM_LIBRAW_DIR} — enabling full camera RAW decoding.")

    file(GLOB_RECURSE LIBRAW_SOURCES
            "${RAWLOOM_LIBRAW_DIR}/src/*.cpp"
    )
    list(FILTER LIBRAW_SOURCES EXCLUDE REGEX ".*/src/integration/.*")
    list(FILTER LIBRAW_SOURCES EXCLUDE REGEX ".*/src/libraw_c_api\\.cpp$")

    add_library(libraw_static STATIC ${LIBRAW_SOURCES})
    target_include_directories(libraw_static PUBLIC
            "${RAWLOOM_LIBRAW_DIR}"
    )
    target_compile_definitions(libraw_static PUBLIC
            LIBRAW_BUILDLIB
            USE_ZLIB
    )
    # Собираем исходники LibRaw с -std=c++17 для совместимости, пока наш rawloom_native идёт на C++20
    target_compile_options(libraw_static PRIVATE
            -std=c++17
            -O3
            -Wno-narrowing
            -Wno-deprecated-declarations
            -Wno-unused-result
    )
    target_link_libraries(libraw_static PUBLIC ${z-lib})

    target_compile_definitions(rawloom_native PRIVATE RAWLOOM_HAS_LIBRAW=1)
    target_link_libraries(rawloom_native PRIVATE libraw_static ${log-lib} ${z-lib})
else()
    message(STATUS "[Rawloom] LibRaw not found at ${RAWLOOM_LIBRAW_DIR}. Building fallback JNI stub.")
    message(STATUS "[Rawloom] Run scripts/fetch_libraw.ps1 (or .sh) to enable full CR3/NEF/ARW/DNG decoding.")
    target_compile_definitions(rawloom_native PRIVATE RAWLOOM_HAS_LIBRAW=0)
    target_link_libraries(rawloom_native PRIVATE ${log-lib})
endif()
