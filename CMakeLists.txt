cmake_minimum_required(VERSION 3.20)

project(ts3jbridge VERSION 0.1.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(NOT CMAKE_BUILD_TYPE AND NOT CMAKE_CONFIGURATION_TYPES)
    set(CMAKE_BUILD_TYPE Release CACHE STRING "Build type" FORCE)
endif()

# ---------------------------------------------------------------------------
# JNI headers. Only the headers are needed: the JVM library is loaded at
# runtime (dlopen / LoadLibrary), so the plugin never links against it.
# ---------------------------------------------------------------------------
find_package(JNI QUIET)
if(NOT JAVA_INCLUDE_PATH OR NOT JAVA_INCLUDE_PATH2)
    message(FATAL_ERROR
        "JNI headers not found. Set JAVA_HOME to a JDK (21 or newer), "
        "or pass -DJAVA_HOME=<path to JDK> to CMake.")
endif()

set(TS3_PLUGIN_SDK_DIR "${CMAKE_CURRENT_SOURCE_DIR}/ts3client-pluginsdk-26"
    CACHE PATH "TeamSpeak 3 client plugin SDK (API 26)")

# The SDK belongs to TeamSpeak and is not part of this repository.
if(NOT EXISTS "${TS3_PLUGIN_SDK_DIR}/include/ts3_functions.h")
    message(STATUS "Downloading the TeamSpeak plugin SDK to ${TS3_PLUGIN_SDK_DIR}")
    include(FetchContent)
    FetchContent_Declare(ts3_plugin_sdk
        GIT_REPOSITORY https://github.com/teamspeak/ts3client-pluginsdk.git
        GIT_TAG 4aa90a53aa150cbf81e13bc97e68c0431b26499f # plugin API 26
        SOURCE_DIR "${TS3_PLUGIN_SDK_DIR}")
    FetchContent_MakeAvailable(ts3_plugin_sdk)
endif()

# ---------------------------------------------------------------------------
# Platform-specific plugin file name, following the TS3 convention so one
# .ts3_plugin package can carry all platforms.
# ---------------------------------------------------------------------------
if(WIN32)
    set(TS3JBRIDGE_PLATFORM "win64")
    set(TS3JBRIDGE_PLATFORM_SOURCES native/platform/win/platform_win.cpp)
elseif(APPLE)
    set(TS3JBRIDGE_PLATFORM "mac")
    set(TS3JBRIDGE_PLATFORM_SOURCES native/platform/posix/platform_posix.cpp)
    if(NOT CMAKE_OSX_ARCHITECTURES)
        # Universal binary: works whether the TS3 client runs as x86_64
        # (Rosetta) or arm64.
        set(CMAKE_OSX_ARCHITECTURES "x86_64;arm64" CACHE STRING "" FORCE)
    endif()
    set(CMAKE_OSX_DEPLOYMENT_TARGET "10.15" CACHE STRING "")
else()
    set(TS3JBRIDGE_PLATFORM "linux_amd64")
    set(TS3JBRIDGE_PLATFORM_SOURCES native/platform/posix/platform_posix.cpp)
endif()

add_library(ts3jbridge SHARED
    native/src/plugin.cpp
    native/src/jvm_host.cpp
    native/src/jni_util.cpp
    native/src/natives.cpp
    native/src/log.cpp
    native/src/gen_support.cpp
    native/generated/callbacks.gen.cpp
    native/generated/functions.gen.cpp
    ${TS3JBRIDGE_PLATFORM_SOURCES}
)

target_include_directories(ts3jbridge PRIVATE
    native/src
    native/platform
    ${TS3_PLUGIN_SDK_DIR}/include
    ${JAVA_INCLUDE_PATH}
    ${JAVA_INCLUDE_PATH2}
)

target_compile_definitions(ts3jbridge PRIVATE
    TS3JBRIDGE_VERSION="${PROJECT_VERSION}"
    TS3JBRIDGE_PLATFORM="${TS3JBRIDGE_PLATFORM}"
)

set_target_properties(ts3jbridge PROPERTIES
    OUTPUT_NAME "ts3jbridge_${TS3JBRIDGE_PLATFORM}"
    PREFIX ""
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON
    # Same output folder for every generator/config, so packaging can find it.
    RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>"
)

# Test harness: loads the plugin like the TS3 client, with fake client
# functions (run it against ts3jbridge-dist/target/stage/plugins/...).
option(TS3JBRIDGE_BUILD_HARNESS "Build the plugin test harness" ON)
if(TS3JBRIDGE_BUILD_HARNESS)
    add_executable(ts3jbridge_harness native/test/harness.cpp)
    target_include_directories(ts3jbridge_harness PRIVATE native/src ${TS3_PLUGIN_SDK_DIR}/include)
    set_target_properties(ts3jbridge_harness PROPERTIES RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>")
    if(MINGW)
        target_compile_options(ts3jbridge_harness PRIVATE -mcrtdll=ucrt)
        target_link_options(ts3jbridge_harness PRIVATE -mcrtdll=ucrt -static)
    elseif(UNIX)
        target_link_libraries(ts3jbridge_harness PRIVATE dl)
    endif()
endif()

if(UNIX AND NOT APPLE)
    # What TeamSpeak's own Qt lacks for QtJambi, see the source.
    add_library(ts3jbridge_qtparts SHARED native/platform/posix/qtparts_linux.cpp)
    target_link_options(ts3jbridge_qtparts PRIVATE -nostdlib -s
        "-Wl,--version-script=${CMAKE_SOURCE_DIR}/native/platform/posix/qtparts_linux.map")
    set_target_properties(ts3jbridge_qtparts PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out"
        LINK_DEPENDS "${CMAKE_SOURCE_DIR}/native/platform/posix/qtparts_linux.map")
endif()

if(MSVC)
    target_compile_options(ts3jbridge PRIVATE /W4 /utf-8)
    target_compile_definitions(ts3jbridge PRIVATE _CRT_SECURE_NO_WARNINGS NOMINMAX WIN32_LEAN_AND_MEAN)
    # Static CRT: the DLL has no VC++ redistributable dependency.
    set_property(TARGET ts3jbridge PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
else()
    target_compile_options(ts3jbridge PRIVATE -Wall -Wextra -Wno-unused-parameter)
    if(WIN32)
        # MinGW: no libstdc++/libgcc/winpthread DLLs next to the plugin.
        target_compile_definitions(ts3jbridge PRIVATE NOMINMAX WIN32_LEAN_AND_MEAN)
        # CLion's bundled MinGW ships winpthread built against UCRT, so the
        # whole DLL uses UCRT (part of Windows 10+).
        target_compile_options(ts3jbridge PRIVATE -mcrtdll=ucrt)
        target_link_options(ts3jbridge PRIVATE -mcrtdll=ucrt -static)
    elseif(APPLE)
        target_link_libraries(ts3jbridge PRIVATE dl pthread "-framework CoreFoundation")
    else()
        target_link_libraries(ts3jbridge PRIVATE dl pthread)
        target_link_options(ts3jbridge PRIVATE -Wl,--no-undefined)
    endif()
endif()
