cmake_minimum_required(VERSION 3.22.1)
project(music_audio_engine LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

option(REQUIRE_NATIVE_DEPS "Fail build if FFmpeg 7.1 or TinySoundFont prebuilts are missing" ON)

set(PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
set(FFMPEG_INCLUDE "${PREBUILT_DIR}/include")
set(TSF_INCLUDE "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/third_party/tinysoundfont")

add_library(music_audio_engine SHARED
    ffmpeg_decoder_jni.cpp
    midi_synth_jni.cpp
    spatial_audio_jni.cpp
    sound_effects_jni.cpp
    whisper_jni.cpp
)

# --- On-device Whisper (whisper.cpp) for offline lyric transcription ---------
# Static link, CPU only (no GPU/Vulkan/OpenMP), no tests/examples/server.
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS_3RD_PARTY OFF CACHE BOOL "" FORCE)
set(WHISPER_FATAL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(WHISPER_COREML OFF CACHE BOOL "" FORCE)
set(WHISPER_OPENVINO OFF CACHE BOOL "" FORCE)
set(WHISPER_USE_SYSTEM_GGML OFF CACHE BOOL "" FORCE)
set(WHISPER_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LTO OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_FATAL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_STATIC ON CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
add_subdirectory(whisper EXCLUDE_FROM_ALL)
target_compile_definitions(music_audio_engine PRIVATE HAVE_WHISPER=1)
target_link_libraries(music_audio_engine PRIVATE whisper ggml)

# Android 15 & Android 16 16 KB ELF page-size alignment compliance
target_link_options(music_audio_engine PRIVATE "-Wl,-z,max-page-size=16384")
# FFmpeg NEON asm uses ADRP/ADD relocations against global tables: bind locally
target_link_options(music_audio_engine PRIVATE "-Wl,-Bsymbolic")
# Size: drop unreferenced FFmpeg/TagLib code sections from the packaged .so
target_compile_options(music_audio_engine PRIVATE -ffunction-sections -fdata-sections)
target_link_options(music_audio_engine PRIVATE "-Wl,--gc-sections")

find_library(log-lib log)

set(AVFORMAT_LIB "${PREBUILT_DIR}/lib/libavformat.a")
set(AVCODEC_LIB "${PREBUILT_DIR}/lib/libavcodec.a")
set(SWRESAMPLE_LIB "${PREBUILT_DIR}/lib/libswresample.a")
set(AVUTIL_LIB "${PREBUILT_DIR}/lib/libavutil.a")

if(EXISTS "${AVFORMAT_LIB}" AND EXISTS "${AVCODEC_LIB}" AND EXISTS "${SWRESAMPLE_LIB}" AND EXISTS "${AVUTIL_LIB}" AND EXISTS "${FFMPEG_INCLUDE}/libavcodec/avcodec.h")
    message(STATUS "Linking FFmpeg 7.1 static libraries for ${ANDROID_ABI} from ${PREBUILT_DIR}")
    target_compile_definitions(music_audio_engine PRIVATE HAVE_FFMPEG=1)
    target_include_directories(music_audio_engine PRIVATE "${FFMPEG_INCLUDE}")

    add_library(ff_avformat STATIC IMPORTED)
    set_target_properties(ff_avformat PROPERTIES IMPORTED_LOCATION "${AVFORMAT_LIB}")

    add_library(ff_avcodec STATIC IMPORTED)
    set_target_properties(ff_avcodec PROPERTIES IMPORTED_LOCATION "${AVCODEC_LIB}")

    add_library(ff_swresample STATIC IMPORTED)
    set_target_properties(ff_swresample PROPERTIES IMPORTED_LOCATION "${SWRESAMPLE_LIB}")

    add_library(ff_avutil STATIC IMPORTED)
    set_target_properties(ff_avutil PROPERTIES IMPORTED_LOCATION "${AVUTIL_LIB}")

    target_link_libraries(music_audio_engine PRIVATE
        -Wl,--start-group
        ff_avformat
        ff_avcodec
        ff_swresample
        ff_avutil
        -Wl,--end-group
        z
        m
    )

    if(ANDROID_ABI STREQUAL "armeabi-v7a")
        target_link_libraries(music_audio_engine PRIVATE atomic)
    endif()
else()
    if(REQUIRE_NATIVE_DEPS)
        message(FATAL_ERROR
            "FFmpeg 7.1 prebuilt static libraries missing for ABI '${ANDROID_ABI}' at ${PREBUILT_DIR}. "
            "Run ./scripts/build_native_deps.sh ${ANDROID_ABI} before building.")
    else()
        message(WARNING "Building without FFmpeg (REQUIRE_NATIVE_DEPS=OFF) — independent audio playback will report UNAVAILABLE.")
    endif()
endif()

if(EXISTS "${TSF_INCLUDE}/tsf.h" AND EXISTS "${TSF_INCLUDE}/tml.h")
    message(STATUS "Enabling TinySoundFont MIDI synthesizer from ${TSF_INCLUDE}")
    target_compile_definitions(music_audio_engine PRIVATE HAVE_TINYSOUNDFONT=1)
    target_include_directories(music_audio_engine PRIVATE "${TSF_INCLUDE}")
else()
    if(REQUIRE_NATIVE_DEPS)
        message(FATAL_ERROR
            "TinySoundFont headers (tsf.h, tml.h) missing at ${TSF_INCLUDE}. "
            "Run ./scripts/build_native_deps.sh before building.")
    else()
        message(WARNING "Building without TinySoundFont (REQUIRE_NATIVE_DEPS=OFF).")
    endif()
endif()

target_link_libraries(music_audio_engine PRIVATE ${log-lib})
