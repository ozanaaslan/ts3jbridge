// TeamSpeak 3 plugin entry points (plugin API 26).
//
// Lifecycle and command entry points. All ts3plugin_on* event callbacks are
// generated: native/generated/callbacks.gen.cpp.

#include <cstdlib>
#include <cstring>
#include <memory>
#include <string>

#include "jvm_host.hpp"
#include "log.hpp"
#include "platform/platform.hpp"
#include "ts3.hpp"

#include "exports.hpp"

namespace {

constexpr int kPluginApiVersion = 26;
constexpr const char* kCommandKeyword = "tsjava";

TS3Functions g_ts3{};
bool g_ts3Ready = false;
std::unique_ptr<tsjava::JvmHost> g_host;
std::string g_startError;
char* g_pluginId = nullptr;

void tsLogSink(tsjava::log::Level level, const std::string& message) {
    if (g_ts3Ready && g_ts3.logMessage) g_ts3.logMessage(message.c_str(), static_cast<LogLevel>(level), "tsjava", 0);
}

void printError(const std::string& message) {
    if (!g_ts3Ready) return;
    std::string text = "[color=red][b]TSJava:[/b] " + message + "[/color]";
    g_ts3.printMessageToCurrentTab(text.c_str());
}

}  // namespace

namespace tsjava {
const TS3Functions& ts3() { return g_ts3; }
}  // namespace tsjava

// ---- Required functions -------------------------------------------------

TSJAVA_EXPORT const char* ts3plugin_name() { return "TSJava Module Bridge"; }
TSJAVA_EXPORT const char* ts3plugin_version() { return TSJAVA_VERSION; }
TSJAVA_EXPORT int ts3plugin_apiVersion() { return kPluginApiVersion; }
TSJAVA_EXPORT const char* ts3plugin_author() { return "tsjava"; }
TSJAVA_EXPORT const char* ts3plugin_description() {
    return "Runs Java modules (.jar files) inside the TeamSpeak 3 client. Type /tsjava help in a chat tab.";
}

TSJAVA_EXPORT void ts3plugin_setFunctionPointers(const struct TS3Functions funcs) {
    g_ts3 = funcs;
    g_ts3Ready = true;
}

TSJAVA_EXPORT int ts3plugin_init() {
    namespace platform = tsjava::platform;
    const std::string baseDir = platform::selfModuleDirectory() + platform::separator() + "tsjava";
    platform::createDirectories(baseDir + platform::separator() + "logs");
    tsjava::log::setFile(baseDir + platform::separator() + "logs" + platform::separator() + "native.log");
    tsjava::log::setSink(&tsLogSink);
    tsjava::log::info(std::string("TSJava ") + TSJAVA_VERSION + " (" + TSJAVA_PLATFORM + ") starting, data folder: " + baseDir);

    g_host = std::make_unique<tsjava::JvmHost>();
    g_startError.clear();
    if (!g_host->start(baseDir, g_startError)) {
        tsjava::log::error("Java runtime not started: " + g_startError);
        // Stay loaded so "/tsjava" can explain what went wrong instead of
        // the plugin silently failing to load.
        return 0;
    }
    tsjava::log::info("Java runtime started");
    return 0;
}

TSJAVA_EXPORT void ts3plugin_shutdown() {
    if (g_host) {
        g_host->stop();
        g_host.reset();
    }
    tsjava::log::setSink(nullptr);
    tsjava::log::setFile("");
    std::free(g_pluginId);
    g_pluginId = nullptr;
}

// ---- Optional functions -------------------------------------------------

TSJAVA_EXPORT void ts3plugin_registerPluginID(const char* id) {
    std::free(g_pluginId);
    std::size_t len = std::strlen(id) + 1;
    g_pluginId = static_cast<char*>(std::malloc(len));
    std::memcpy(g_pluginId, id, len);
}

TSJAVA_EXPORT const char* ts3plugin_commandKeyword() { return kCommandKeyword; }

// Return 0 if the command was handled, 1 if not.
TSJAVA_EXPORT int ts3plugin_processCommand(uint64 serverConnectionHandlerID, const char* command) {
    if (!g_host || !g_host->running()) {
        printError("The Java runtime is not running: " + (g_startError.empty() ? std::string("unknown error") : g_startError));
        return 0;
    }
    return g_host->processCommand(serverConnectionHandlerID, command) ? 0 : 1;
}

TSJAVA_EXPORT void ts3plugin_freeMemory(void* data) { std::free(data); }

TSJAVA_EXPORT int ts3plugin_requestAutoload() { return 0; }

// ---- Plugins menu ---------------------------------------------------------
// Fixed entries under Plugins > TSJava Module Bridge. They work even when the
// Qt UI layer is unavailable; the IDs are part of the native/Java contract
// (dev.tsjava.runtime.TsJavaRuntime#onPluginMenu).

namespace {
PluginMenuItem* newMenuItem(PluginMenuType type, int id, const char* text) {
    auto* item = static_cast<PluginMenuItem*>(std::calloc(1, sizeof(PluginMenuItem)));
    item->type = type;
    item->id = id;
    std::strncpy(item->text, text, PLUGIN_MENU_BUFSZ - 1);
    return item;
}
}  // namespace

TSJAVA_EXPORT void ts3plugin_initMenus(struct PluginMenuItem*** menuItems, char** menuIcon) {
    constexpr int kCount = 2;
    *menuItems = static_cast<PluginMenuItem**>(std::calloc(kCount + 1, sizeof(PluginMenuItem*)));
    (*menuItems)[0] = newMenuItem(PLUGIN_MENU_TYPE_GLOBAL, 1, "Module Manager\xE2\x80\xA6");
    (*menuItems)[1] = newMenuItem(PLUGIN_MENU_TYPE_GLOBAL, 2, "Reload all modules");
    (*menuItems)[kCount] = nullptr;
    *menuIcon = nullptr;
}
