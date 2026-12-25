// Shared implementation for Linux and macOS.
#include "platform/platform.hpp"

#include <dlfcn.h>
#include <pthread.h>
#include <sys/stat.h>
#include <sys/types.h>

#ifdef __APPLE__
#include <CoreFoundation/CoreFoundation.h>
#include <unistd.h>

#include <atomic>
#endif

#include <cerrno>
#include <cstdlib>
#include <string>

namespace ts3jbridge::platform {

std::string selfModuleDirectory() {
    Dl_info info{};
    if (dladdr(reinterpret_cast<void*>(&selfModuleDirectory), &info) == 0 || !info.dli_fname) return ".";
    std::string path = info.dli_fname;
    auto pos = path.find_last_of('/');
    return pos == std::string::npos ? std::string(".") : path.substr(0, pos);
}

void* loadLibraryPinned(const std::string& path, std::string& error) {
    // RTLD_NODELETE keeps the JVM mapped even if dlclose is ever called.
    void* lib = dlopen(path.c_str(), RTLD_NOW | RTLD_GLOBAL | RTLD_NODELETE);
    if (!lib) {
        const char* err = dlerror();
        error = err ? err : "unknown dlopen error";
    }
    return lib;
}

void* findSymbol(void* library, const char* name) { return dlsym(library, name); }

bool fileExists(const std::string& path) {
    struct stat st {};
    return stat(path.c_str(), &st) == 0;
}

bool createDirectories(const std::string& path) {
    if (path.empty() || fileExists(path)) return true;
    auto pos = path.find_last_of('/');
    if (pos != std::string::npos && pos > 0) createDirectories(path.substr(0, pos));
    return mkdir(path.c_str(), 0755) == 0 || errno == EEXIST;
}

std::FILE* openFileUtf8(const std::string& path, const char* mode) { return std::fopen(path.c_str(), mode); }

std::string getEnv(const char* name) {
    const char* v = std::getenv(name);
    return v ? std::string(v) : std::string();
}

std::vector<std::string> jvmLibraryCandidates(const std::string& javaHome) {
#ifdef __APPLE__
    return {
        javaHome + "/lib/server/libjvm.dylib",
        javaHome + "/Contents/Home/lib/server/libjvm.dylib",
        javaHome + "/jre/lib/server/libjvm.dylib",
    };
#else
    return {
        javaHome + "/lib/server/libjvm.so",
        javaHome + "/lib/client/libjvm.so",
        javaHome + "/jre/lib/amd64/server/libjvm.so",
    };
#endif
}

void* findAlreadyLoadedJvm() {
#ifdef __APPLE__
    return dlopen("libjvm.dylib", RTLD_NOW | RTLD_NOLOAD);
#else
    return dlopen("libjvm.so", RTLD_NOW | RTLD_NOLOAD);
#endif
}

namespace {
void* threadEntry(void* arg) {
    (*static_cast<const std::function<void()>*>(arg))();
    return nullptr;
}
}  // namespace

void runOnNewThreadAndWait(const std::function<void()>& fn, std::size_t stackSize) {
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, stackSize);
    const std::function<void()>* work = &fn;
#ifdef __APPLE__
    std::atomic<bool> done{false};
    const std::function<void()> tellsWhenDone = [&] {
        fn();
        done.store(true);
    };
    work = &tellsWhenDone;
#endif
    pthread_t thread;
    if (pthread_create(&thread, &attr, &threadEntry, const_cast<std::function<void()>*>(work)) != 0) {
        pthread_attr_destroy(&attr);
        fn();  // Fall back to the current thread.
        return;
    }
    pthread_attr_destroy(&attr);
#ifdef __APPLE__
    // Java's windows start on the main thread and Java waits for that: if this thread only waited, both would wait forever.
    if (pthread_main_np() != 0) {
        while (!done.load()) {
            if (CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.02, true) == kCFRunLoopRunFinished) usleep(5000);
        }
    }
#endif
    pthread_join(thread, nullptr);
}

char separator() { return '/'; }

}  // namespace ts3jbridge::platform
