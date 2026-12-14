cmake_minimum_required(VERSION 3.28)
project(pocket_tts_hindi_jni VERSION 1.0.0 LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

include(FetchContent)

# Use ONNX Runtime 1.23.2 public headers cleanly via ORT_API_MANUAL_INIT;
# runtime binds dynamically to libonnxruntime.so already packaged by sherpa-onnx.
set(ORT_HEADERS_DIR "" CACHE PATH "Optional local path to ONNX Runtime include directory")
if(NOT ORT_HEADERS_DIR)
    FetchContent_Declare(
        onnxruntime_headers
        URL https://github.com/microsoft/onnxruntime/releases/download/v1.23.2/onnxruntime-linux-x64-1.23.2.tgz
        DOWNLOAD_EXTRACT_TIMESTAMP TRUE
    )
    FetchContent_MakeAvailable(onnxruntime_headers)
    set(ORT_HEADERS_DIR "${onnxruntime_headers_SOURCE_DIR}/include")
endif()

# SentencePiece v0.2.1 (static library)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(SPM_PROTOBUF_PROVIDER "internal" CACHE STRING "" FORCE)
set(SPM_ABSL_PROVIDER "internal" CACHE STRING "" FORCE)
set(SPM_ENABLE_NFKC_COMPILE OFF CACHE BOOL "" FORCE)

file(WRITE ${CMAKE_BINARY_DIR}/patch_sentencepiece.cmake "
file(READ \"\${SOURCE_DIR}/src/sentencepiece_processor.h\" CONTENT)
if(NOT CONTENT MATCHES \"#include <cstdint>\")
    string(REPLACE \"#include <string>\" \"#include <string>\\n#include <cstdint>\" CONTENT \"\${CONTENT}\")
    file(WRITE \"\${SOURCE_DIR}/src/sentencepiece_processor.h\" \"\${CONTENT}\")
endif()
file(READ \"\${SOURCE_DIR}/CMakeLists.txt\" CMLCONTENT)
string(REGEX REPLACE \"cmake_minimum_required\\\\(VERSION [0-9.]+\\\\)\" \"cmake_minimum_required(VERSION 3.14)\" CMLCONTENT \"\${CMLCONTENT}\")
file(WRITE \"\${SOURCE_DIR}/CMakeLists.txt\" \"\${CMLCONTENT}\")
")

FetchContent_Declare(
    sentencepiece
    GIT_REPOSITORY https://github.com/google/sentencepiece.git
    GIT_TAG 31646a467d2051eb904e0b45de3a73e91fe1c1e3
    PATCH_COMMAND ${CMAKE_COMMAND} -DSOURCE_DIR=<SOURCE_DIR> -P ${CMAKE_BINARY_DIR}/patch_sentencepiece.cmake
    EXCLUDE_FROM_ALL
)
FetchContent_MakeAvailable(sentencepiece)
target_compile_options(sentencepiece-static PRIVATE -w)

FetchContent_Declare(
    dr_libs
    GIT_REPOSITORY https://github.com/mackron/dr_libs.git
    GIT_TAG dfe8377631000664666519fdb83da193fd8037f4
)
FetchContent_MakeAvailable(dr_libs)

add_library(pocket_tts_hindi_jni SHARED pocket_tts_hindi_jni.cpp)
target_include_directories(pocket_tts_hindi_jni PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${ORT_HEADERS_DIR}
    ${sentencepiece_SOURCE_DIR}/src
    ${dr_libs_SOURCE_DIR}
)
target_compile_definitions(pocket_tts_hindi_jni PRIVATE
    PTT_SHARED_LIB
    ORT_API_MANUAL_INIT
)
target_compile_options(pocket_tts_hindi_jni PRIVATE -O3 -fexceptions -frtti)

if(ANDROID)
    target_link_libraries(pocket_tts_hindi_jni PRIVATE
        sentencepiece-static
        log
        dl
        m
    )
    target_link_options(pocket_tts_hindi_jni PRIVATE "-Wl,-z,max-page-size=16384")
else()
    target_link_libraries(pocket_tts_hindi_jni PRIVATE
        sentencepiece-static
        pthread
        dl
        m
    )
endif()
