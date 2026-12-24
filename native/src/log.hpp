#pragma once

#include <string>

namespace ts3jbridge::log {

// Mirrors enum LogLevel from teamlog/logtypes.h.
enum class Level : int { Critical = 0, Error = 1, Warning = 2, Debug = 3, Info = 4, Devel = 5 };

using Sink = void (*)(Level level, const std::string& message);

// Forwards to the TeamSpeak client log once function pointers are available.
void setSink(Sink sink);

// Also append to a plain text file (ts3jbridge/logs/native.log), useful when
// the JVM cannot be started at all.
void setFile(const std::string& path);

void write(Level level, const std::string& message);

inline void error(const std::string& m) { write(Level::Error, m); }
inline void warn(const std::string& m) { write(Level::Warning, m); }
inline void info(const std::string& m) { write(Level::Info, m); }
inline void debug(const std::string& m) { write(Level::Debug, m); }

}  // namespace ts3jbridge::log
