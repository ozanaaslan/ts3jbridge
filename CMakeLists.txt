cmake_minimum_required(VERSION 3.20)

project(tsjava VERSION 0.1.0 LANGUAGES CXX)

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
    set(TSJAVA_PLATFORM "win64")
    set(TSJAVA_PLATFORM_SOURCES native/platform/win/platform_win.cpp)
elseif(APPLE)
    set(TSJAVA_PLATFORM "mac")
    set(TSJAVA_PLATFORM_SOURCES native/platform/posix/platform_posix.cpp)
    if(NOT CMAKE_OSX_ARCHITECTURES)
        # Universal binary: works whether the TS3 client runs as x86_64
        # (Rosetta) or arm64.
        set(CMAKE_OSX_ARCHITECTURES "x86_64;arm64" CACHE STRING "" FORCE)
    endif()
    set(CMAKE_OSX_DEPLOYMENT_TARGET "10.15" CACHE STRING "")
else()
    set(TSJAVA_PLATFORM "linux_amd64")
    set(TSJAVA_PLATFORM_SOURCES native/platform/posix/platform_posix.cpp)
endif()

add_library(tsjava SHARED
    native/src/plugin.cpp
    native/src/jvm_host.cpp
    native/src/jni_util.cpp
    native/src/natives.cpp
    native/src/log.cpp
    native/src/gen_support.cpp
    native/generated/callbacks.gen.cpp
    native/generated/functions.gen.cpp
    ${TSJAVA_PLATFORM_SOURCES}
)

target_include_directories(tsjava PRIVATE
    native/src
    native/platform
    ${TS3_PLUGIN_SDK_DIR}/include
    ${JAVA_INCLUDE_PATH}
    ${JAVA_INCLUDE_PATH2}
)

target_compile_definitions(tsjava PRIVATE
    TSJAVA_VERSION="${PROJECT_VERSION}"
    TSJAVA_PLATFORM="${TSJAVA_PLATFORM}"
)

set_target_properties(tsjava PROPERTIES
    OUTPUT_NAME "tsjava_${TSJAVA_PLATFORM}"
    PREFIX ""
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON
    # Same output folder for every generator/config, so packaging can find it.
    RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>"
)

# Test harness: loads the plugin like the TS3 client, with fake client
# functions (run it against tsjava-dist/target/stage/plugins/...).
option(TSJAVA_BUILD_HARNESS "Build the plugin test harness" ON)
if(TSJAVA_BUILD_HARNESS)
    add_executable(tsjava_harness native/test/harness.cpp)
    target_include_directories(tsjava_harness PRIVATE native/src ${TS3_PLUGIN_SDK_DIR}/include)
    set_target_properties(tsjava_harness PROPERTIES RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out$<0:>")
    if(MINGW)
        target_compile_options(tsjava_harness PRIVATE -mcrtdll=ucrt)
        target_link_options(tsjava_harness PRIVATE -mcrtdll=ucrt -static)
    elseif(UNIX)
        target_link_libraries(tsjava_harness PRIVATE dl)
    endif()
endif()

if(UNIX AND NOT APPLE)
    # What TeamSpeak's own Qt lacks for QtJambi, see the source.
    add_library(tsjava_qtparts SHARED native/platform/posix/qtparts_linux.cpp)
    target_link_options(tsjava_qtparts PRIVATE -nostdlib -s
        "-Wl,--version-script=${CMAKE_SOURCE_DIR}/native/platform/posix/qtparts_linux.map")
    set_target_properties(tsjava_qtparts PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out"
        LINK_DEPENDS "${CMAKE_SOURCE_DIR}/native/platform/posix/qtparts_linux.map")
endif()

if(MSVC)
    target_compile_options(tsjava PRIVATE /W4 /utf-8)
    target_compile_definitions(tsjava PRIVATE _CRT_SECURE_NO_WARNINGS NOMINMAX WIN32_LEAN_AND_MEAN)
    # Static CRT: the DLL has no VC++ redistributable dependency.
    set_property(TARGET tsjava PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
else()
    target_compile_options(tsjava PRIVATE -Wall -Wextra -Wno-unused-parameter)
    if(WIN32)
        # MinGW: no libstdc++/libgcc/winpthread DLLs next to the plugin.
        target_compile_definitions(tsjava PRIVATE NOMINMAX WIN32_LEAN_AND_MEAN)
        # CLion's bundled MinGW ships winpthread built against UCRT, so the
        # whole DLL uses UCRT (part of Windows 10+).
        target_compile_options(tsjava PRIVATE -mcrtdll=ucrt)
        target_link_options(tsjava PRIVATE -mcrtdll=ucrt -static)
    elseif(APPLE)
        target_link_libraries(tsjava PRIVATE dl pthread)
    else()
        target_link_libraries(tsjava PRIVATE dl pthread)
        target_link_options(tsjava PRIVATE -Wl,--no-undefined)
    endif()
endif()

# ---------------------------------------------------------------------------
# Helper of the module Video: lists windows; on Windows it also records the
# sound of the computer. tsjava-video packs it into its jar.
# ---------------------------------------------------------------------------
if(WIN32)
    add_executable(screenhelper native/tools/win/screenhelper.cpp)
    target_compile_definitions(screenhelper PRIVATE UNICODE _WIN32_WINNT=0x0A00)
    target_link_libraries(screenhelper PRIVATE ole32 uuid gdi32 user32 dwmapi)
    add_executable(screencast native/tools/win/screencast.cpp) # a program of its own, because not every Windows has Media Foundation
    target_compile_definitions(screencast PRIVATE UNICODE _WIN32_WINNT=0x0A00)
    target_link_libraries(screencast PRIVATE d3d11 dxgi mfplat mf mfuuid runtimeobject ole32 oleaut32 uuid user32 winmm)
    if(MINGW)
        target_link_options(screenhelper PRIVATE -static -s -mcrtdll=ucrt)
        target_link_options(screencast PRIVATE -static -s -mcrtdll=ucrt)
    endif()
elseif(UNIX AND NOT APPLE)
    find_package(PkgConfig)
    if(PKG_CONFIG_FOUND)
        pkg_check_modules(SCREEN x11 libpulse)
        pkg_check_modules(CAST dbus-1 libpipewire-0.3)
        pkg_check_modules(DBUS dbus-1)
    endif()
    if(SCREEN_FOUND)
        add_executable(screenhelper native/tools/linux/screenhelper.cpp native/tools/linux/sound.cpp)
        target_include_directories(screenhelper PRIVATE ${SCREEN_INCLUDE_DIRS})
        target_link_libraries(screenhelper PRIVATE ${SCREEN_LIBRARIES} dl)
    else()
        message(WARNING "libx11-dev or libpulse-dev not found: the module Video will not be able to share anything")
    endif()
    if(CAST_FOUND) # a program of its own, because not every computer has PipeWire
        find_package(Threads REQUIRED)
        add_executable(castscreen native/tools/linux/castscreen.cpp)
        target_include_directories(castscreen SYSTEM PRIVATE ${CAST_INCLUDE_DIRS})
        target_link_libraries(castscreen PRIVATE ${CAST_LIBRARIES} Threads::Threads)
    else()
        message(WARNING "libdbus-1-dev or libpipewire-0.3-dev not found: the module Video will not be able to share screens on Wayland")
    endif()
    if(DBUS_FOUND) # for the module Listen Together
        add_executable(spotifyhelper native/tools/linux/spotifyhelper.cpp)
        target_include_directories(spotifyhelper SYSTEM PRIVATE ${DBUS_INCLUDE_DIRS})
        target_link_libraries(spotifyhelper PRIVATE ${DBUS_LIBRARIES})
    else()
        message(WARNING "libdbus-1-dev not found: the module Listen Together will not work")
    endif()
endif()
foreach(helper screenhelper screencast castscreen spotifyhelper)
    if(TARGET ${helper})
        set_target_properties(${helper} PROPERTIES RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out")
        if(UNIX)
            target_compile_options(${helper} PRIVATE -Wall -Wextra)
            target_link_options(${helper} PRIVATE -static-libstdc++ -static-libgcc -s)
        endif()
    endif()
endforeach()
