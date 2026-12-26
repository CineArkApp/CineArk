cmake_minimum_required(VERSION 3.22.1)
project(cineark_spdif LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED FFMPEG_INSTALL_DIR OR FFMPEG_INSTALL_DIR STREQUAL "")
    message(FATAL_ERROR "FFMPEG_INSTALL_DIR must point to the cross-compiled FFmpeg prefix for ${ANDROID_ABI}")
endif()

add_library(ffmpeg_avformat STATIC IMPORTED)
set_target_properties(ffmpeg_avformat PROPERTIES
    IMPORTED_LOCATION "${FFMPEG_INSTALL_DIR}/lib/libavformat.a"
)

add_library(ffmpeg_avcodec STATIC IMPORTED)
set_target_properties(ffmpeg_avcodec PROPERTIES
    IMPORTED_LOCATION "${FFMPEG_INSTALL_DIR}/lib/libavcodec.a"
)

add_library(ffmpeg_avutil STATIC IMPORTED)
set_target_properties(ffmpeg_avutil PROPERTIES
    IMPORTED_LOCATION "${FFMPEG_INSTALL_DIR}/lib/libavutil.a"
)

add_library(cineark_spdif SHARED
    jni/spdif_jni.cpp
)

target_include_directories(cineark_spdif PRIVATE
    "${FFMPEG_INSTALL_DIR}/include"
)

target_compile_options(cineark_spdif PRIVATE
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
    -Wall
    -Wextra
    -O2
)

target_link_options(cineark_spdif PRIVATE
    -Wl,--exclude-libs,ALL
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
)

# Static link order matters for GNU/LLD linkers: avformat -> avcodec -> avutil
target_link_libraries(cineark_spdif PRIVATE
    ffmpeg_avformat
    ffmpeg_avcodec
    ffmpeg_avutil
    log
    m
)
