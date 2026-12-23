// TeamSpeak 3 plugin entry points (plugin API 26).
//
// Lifecycle and command entry points. All ts3plugin_on* event callbacks are
// generated: native/generated/callbacks.gen.cpp.

#include <cstdlib>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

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
// Fixed entries under Plugins > TSJava Module Bridge, plus the right-click menu
// entries of the modules (IDs from 1000, HookRegistry). The fixed ones work even
// when the Qt UI layer is unavailable; their IDs are part of the native/Java contract
// (dev.tsjava.runtime.TsJavaRuntime#onPluginMenu).

namespace {
PluginMenuItem* newMenuItem(PluginMenuType type, int id, const char* text) {
    auto* item = static_cast<PluginMenuItem*>(std::calloc(1, sizeof(PluginMenuItem)));
    item->type = type;
    item->id = id;
    std::strncpy(item->text, text, PLUGIN_MENU_BUFSZ - 1);
    return item;
}

// Splits "a TAB b TAB c LF ..." into rows of fields.
std::vector<std::vector<std::string>> parseRows(const std::string& text) {
    std::vector<std::vector<std::string>> rows;
    std::vector<std::string> row(1);
    for (char c : text) {
        if (c == '\n') {
            rows.push_back(row);
            row.assign(1, std::string());
        } else if (c == '\t') {
            row.emplace_back();
        } else {
            row.back() += c;
        }
    }
    return rows;
}
}  // namespace

// Called after ts3plugin_init, i.e. when the modules are enabled.
TSJAVA_EXPORT void ts3plugin_initMenus(struct PluginMenuItem*** menuItems, char** menuIcon) {
    std::vector<PluginMenuItem*> items;
    items.push_back(newMenuItem(PLUGIN_MENU_TYPE_GLOBAL, 1, "Module Manager\xE2\x80\xA6"));
    items.push_back(newMenuItem(PLUGIN_MENU_TYPE_GLOBAL, 3, "Refresh Module Manager"));
    items.push_back(newMenuItem(PLUGIN_MENU_TYPE_GLOBAL, 2, "Reload all modules"));
    if (g_host) {
        for (const auto& row : parseRows(g_host->menuItems(g_pluginId))) {
            if (row.size() == 3) items.push_back(newMenuItem(static_cast<PluginMenuType>(std::atoi(row[0].c_str())), std::atoi(row[1].c_str()), row[2].c_str()));
        }
    }
    *menuItems = static_cast<PluginMenuItem**>(std::calloc(items.size() + 1, sizeof(PluginMenuItem*)));
    std::memcpy(*menuItems, items.data(), items.size() * sizeof(PluginMenuItem*));
    *menuIcon = nullptr;
    tsjava::log::info("Menu entries: " + std::to_string(items.size()));
}

// ---- Hotkeys ----------------------------------------------------------------

TSJAVA_EXPORT void ts3plugin_initHotkeys(struct PluginHotkey*** hotkeys) {
    std::vector<PluginHotkey*> keys;
    if (g_host) {
        for (const auto& row : parseRows(g_host->hotkeys())) {
            if (row.size() != 2) continue;
            auto* key = static_cast<PluginHotkey*>(std::calloc(1, sizeof(PluginHotkey)));
            std::strncpy(key->keyword, row[0].c_str(), PLUGIN_HOTKEY_BUFSZ - 1);
            std::strncpy(key->description, row[1].c_str(), PLUGIN_HOTKEY_BUFSZ - 1);
            keys.push_back(key);
        }
    }
    *hotkeys = static_cast<PluginHotkey**>(std::calloc(keys.size() + 1, sizeof(PluginHotkey*)));
    if (!keys.empty()) std::memcpy(*hotkeys, keys.data(), keys.size() * sizeof(PluginHotkey*));
    tsjava::log::info("Hotkeys: " + std::to_string(keys.size()));
}

// ---- Info panel ---------------------------------------------------------------

TSJAVA_EXPORT const char* ts3plugin_infoTitle() { return "Java modules"; }

TSJAVA_EXPORT void ts3plugin_infoData(uint64 serverConnectionHandlerID, uint64 id, enum PluginItemType type, char** data) {
    *data = nullptr;  // nothing to show
    if (!g_host) return;
    const std::string text = g_host->infoData(serverConnectionHandlerID, id, static_cast<int>(type));
    if (text.empty()) return;
    *data = static_cast<char*>(std::malloc(text.size() + 1));  // freed through ts3plugin_freeMemory
    if (*data) std::memcpy(*data, text.c_str(), text.size() + 1);
}
