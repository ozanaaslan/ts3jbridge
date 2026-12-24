#include "log.hpp"

#include <cstdio>
#include <ctime>
#include <mutex>

#include "platform/platform.hpp"

namespace ts3jbridge::log {

namespace {
std::mutex g_mutex;
Sink g_sink = nullptr;
std::FILE* g_file = nullptr;

const char* levelName(Level level) {
    switch (level) {
        case Level::Critical: return "CRITICAL";
        case Level::Error: return "ERROR";
        case Level::Warning: return "WARN";
        case Level::Debug: return "DEBUG";
        case Level::Info: return "INFO";
        case Level::Devel: return "DEVEL";
    }
    return "?";
}
}  // namespace

void setSink(Sink sink) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_sink = sink;
}

void setFile(const std::string& path) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_file) {
        std::fclose(g_file);
        g_file = nullptr;
    }
    if (!path.empty()) g_file = platform::openFileUtf8(path, "a");
}

void write(Level level, const std::string& message) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_file) {
        std::time_t now = std::time(nullptr);
        char ts[32];
        std::strftime(ts, sizeof(ts), "%Y-%m-%d %H:%M:%S", std::localtime(&now));
        std::fprintf(g_file, "%s [%s] %s\n", ts, levelName(level), message.c_str());
        std::fflush(g_file);
    }
    if (g_sink) {
        g_sink(level, message);
    } else if (!g_file) {
        std::fprintf(stderr, "[ts3jbridge] [%s] %s\n", levelName(level), message.c_str());
    }
}

}  // namespace ts3jbridge::log
