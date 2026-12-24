#pragma once

// Everything that differs between Windows, Linux and macOS lives behind
// this interface. All strings are UTF-8.

#include <cstdio>
#include <functional>
#include <string>
#include <vector>

namespace ts3jbridge::platform {

// Directory containing this plugin's shared library (no trailing separator).
std::string selfModuleDirectory();

// Loads a shared library and keeps it loaded for the life of the process
// (a JVM can never be unloaded or created twice in one process).
void* loadLibraryPinned(const std::string& path, std::string& error);

void* findSymbol(void* library, const char* name);

bool fileExists(const std::string& path);
bool createDirectories(const std::string& path);
std::FILE* openFileUtf8(const std::string& path, const char* mode);

std::string getEnv(const char* name);

// Candidate locations of the JVM shared library inside a Java home.
std::vector<std::string> jvmLibraryCandidates(const std::string& javaHome);

// If a JVM library is already loaded in this process (e.g. by another
// plugin), returns its handle, otherwise nullptr.
void* findAlreadyLoadedJvm();

// Runs fn on a fresh native thread with the given stack size and waits for
// it. The JVM is created this way so it never lives on the process' main /
// primordial thread (problematic on Linux and macOS).
void runOnNewThreadAndWait(const std::function<void()>& fn, std::size_t stackSize);

// Path separator for this OS ('\\' on Windows, '/' elsewhere).
char separator();

}  // namespace ts3jbridge::platform
