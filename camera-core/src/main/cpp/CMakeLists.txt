cmake_minimum_required(VERSION 3.22.1)

project(fujimonitor_jni)

# Pinned by Gradle through gradle/libs.versions.toml. HTTPS tarballs are used instead of
# git submodules so the build never depends on libfuji's SSH .gitmodules URL.
if(NOT DEFINED LIBFUJI_COMMIT OR "${LIBFUJI_COMMIT}" STREQUAL "")
    message(FATAL_ERROR "LIBFUJI_COMMIT must be supplied by Gradle")
endif()
if(NOT DEFINED LIBPICT_COMMIT OR "${LIBPICT_COMMIT}" STREQUAL "")
    message(FATAL_ERROR "LIBPICT_COMMIT must be supplied by Gradle")
endif()

set(LIBFUJI_INCLUDE_CLI OFF CACHE BOOL "" FORCE)
set(LIBFUJI_SHARED OFF CACHE BOOL "" FORCE)
set(LIBFUJI_MODULE OFF CACHE BOOL "" FORCE)
set(PTP_DEFAULT_LOGGING OFF CACHE BOOL "" FORCE)
set(PTP_NO_USB ON CACHE BOOL "" FORCE)
set(PTP_NO_TCP OFF CACHE BOOL "" FORCE)
set(PTP_USE_LIBUSB OFF CACHE BOOL "" FORCE)
set(PTP_INCLUDE_CLI OFF CACHE BOOL "" FORCE)
set(PTP_INCLUDE_EXAMPLES OFF CACHE BOOL "" FORCE)
set(PTP_INCLUDE_VCAM_TEST OFF CACHE BOOL "" FORCE)
set(FP_INCLUDE_CLI OFF CACHE BOOL "" FORCE)

include(FetchContent)
FetchContent_Declare(libfuji
    URL "https://codeload.github.com/petabyt/libfuji/tar.gz/${LIBFUJI_COMMIT}"
    DOWNLOAD_NAME "libfuji-${LIBFUJI_COMMIT}.tar.gz"
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
)
FetchContent_Declare(libpict
    URL "https://codeload.github.com/petabyt/camlib/tar.gz/${LIBPICT_COMMIT}"
    DOWNLOAD_NAME "libpict-${LIBPICT_COMMIT}.tar.gz"
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
)

FetchContent_GetProperties(libfuji)
if(NOT libfuji_POPULATED)
    FetchContent_Populate(libfuji)
endif()
FetchContent_GetProperties(libpict)
if(NOT libpict_POPULATED)
    FetchContent_Populate(libpict)
endif()

# The tarball ships an empty libpict subdirectory (git submodule placeholder).
file(COPY "${libpict_SOURCE_DIR}/" DESTINATION "${libfuji_SOURCE_DIR}/libpict")

# libfuji adds libpict and fp itself once their sources are in place.
add_subdirectory("${libfuji_SOURCE_DIR}" "${libfuji_BINARY_DIR}")

add_library(fujimonitor_jni SHARED fuji_jni.cpp)
target_include_directories(fujimonitor_jni PRIVATE
    "${libfuji_SOURCE_DIR}/lib"
    "${libpict_SOURCE_DIR}/src"
)
target_link_libraries(fujimonitor_jni fuji)

find_library(ANDROID_LOG_LIBRARY log)
target_link_libraries(fujimonitor_jni ${ANDROID_LOG_LIBRARY})
