cmake_minimum_required(VERSION 3.22.1)
project(music_metadata LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

option(REQUIRE_NATIVE_DEPS "Fail build if TagLib 2.x or FFmpeg probe libraries are missing" ON)

set(PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
set(TAGLIB_INCLUDE "${PREBUILT_DIR}/include")
set(TAGLIB_LIB "${PREBUILT_DIR}/lib/libtag.a")
set(AVFORMAT_LIB "${PREBUILT_DIR}/lib/libavformat.a")
set(AVCODEC_LIB "${PREBUILT_DIR}/lib/libavcodec.a")
set(AVUTIL_LIB "${PREBUILT_DIR}/lib/libavutil.a")
set(SWRESAMPLE_LIB "${PREBUILT_DIR}/lib/libswresample.a")

add_library(music_metadata SHARED
    taglib_jni.cpp
)

# Android 15 & Android 16 16 KB ELF page-size alignment compliance
target_link_options(music_metadata PRIVATE "-Wl,-z,max-page-size=16384")
# Size: drop unreferenced FFmpeg/TagLib code sections from the packaged .so
target_compile_options(music_metadata PRIVATE -ffunction-sections -fdata-sections)
target_link_options(music_metadata PRIVATE "-Wl,--gc-sections")
# Size: drop unreferenced FFmpeg/TagLib code sections from the packaged .so
target_compile_options(music_metadata PRIVATE -ffunction-sections -fdata-sections)
target_link_options(music_metadata PRIVATE "-Wl,--gc-sections")

# Same reason as core/audio: FFmpeg NEON asm uses direct ADRP/ADD relocations
# against global data tables, which requires the symbols to bind locally.
target_link_options(music_metadata PRIVATE "-Wl,-Bsymbolic")

find_library(log-lib log)

if(EXISTS "${TAGLIB_LIB}" AND EXISTS "${TAGLIB_INCLUDE}/taglib/fileref.h")
    message(STATUS "Linking TagLib 2.x static library for ${ANDROID_ABI} from ${PREBUILT_DIR}")
    target_compile_definitions(music_metadata PRIVATE HAVE_TAGLIB2=1)
    target_include_directories(music_metadata PRIVATE "${TAGLIB_INCLUDE}" "${TAGLIB_INCLUDE}/taglib")

    add_library(taglib_static STATIC IMPORTED)
    set_target_properties(taglib_static PROPERTIES IMPORTED_LOCATION "${TAGLIB_LIB}")
    target_link_libraries(music_metadata PRIVATE taglib_static z)
else()
    if(REQUIRE_NATIVE_DEPS)
        message(FATAL_ERROR
            "TagLib 2.x static library missing for ABI '${ANDROID_ABI}' at ${PREBUILT_DIR}. "
            "Run ./scripts/build_native_deps.sh ${ANDROID_ABI} before building.")
    else()
        message(WARNING "Building without TagLib 2.x (REQUIRE_NATIVE_DEPS=OFF).")
    endif()
endif()

if(EXISTS "${AVFORMAT_LIB}" AND EXISTS "${AVCODEC_LIB}" AND EXISTS "${AVUTIL_LIB}")
    message(STATUS "Linking FFmpeg libavformat/libavcodec probe libraries for ${ANDROID_ABI}")
    target_compile_definitions(music_metadata PRIVATE HAVE_FFMPEG_PROBE=1)
    target_include_directories(music_metadata PRIVATE "${TAGLIB_INCLUDE}")

    add_library(meta_avformat STATIC IMPORTED)
    set_target_properties(meta_avformat PROPERTIES IMPORTED_LOCATION "${AVFORMAT_LIB}")

    add_library(meta_avcodec STATIC IMPORTED)
    set_target_properties(meta_avcodec PROPERTIES IMPORTED_LOCATION "${AVCODEC_LIB}")

    add_library(meta_avutil STATIC IMPORTED)
    set_target_properties(meta_avutil PROPERTIES IMPORTED_LOCATION "${AVUTIL_LIB}")

    add_library(meta_swresample STATIC IMPORTED)
    set_target_properties(meta_swresample PROPERTIES IMPORTED_LOCATION "${SWRESAMPLE_LIB}")

    target_link_libraries(music_metadata PRIVATE
        -Wl,--start-group
        meta_avformat
        meta_avcodec
        meta_swresample
        meta_avutil
        -Wl,--end-group
        z
        m
    )

    if(ANDROID_ABI STREQUAL "armeabi-v7a")
        target_link_libraries(music_metadata PRIVATE atomic)
    endif()
else()
    if(REQUIRE_NATIVE_DEPS)
        message(FATAL_ERROR
            "FFmpeg static probe libraries missing for ABI '${ANDROID_ABI}' at ${PREBUILT_DIR}. "
            "Run ./scripts/build_native_deps.sh ${ANDROID_ABI} before building.")
    endif()
endif()

target_link_libraries(music_metadata PRIVATE ${log-lib})
