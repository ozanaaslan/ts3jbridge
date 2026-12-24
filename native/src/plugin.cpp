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
constexpr const char* kCommandKeyword = "ts3jbridge";

TS3Functions g_ts3{};
bool g_ts3Ready = false;
std::unique_ptr<ts3jbridge::JvmHost> g_host;
std::string g_startError;
char* g_pluginId = nullptr;

void tsLogSink(ts3jbridge::log::Level level, const std::string& message) {
    if (g_ts3Ready && g_ts3.logMessage) g_ts3.logMessage(message.c_str(), static_cast<LogLevel>(level), "ts3jbridge", 0);
}

void printError(const std::string& message) {
    if (!g_ts3Ready) return;
    std::string text = "[color=red][b]ts3jbridge:[/b] " + message + "[/color]";
    g_ts3.printMessageToCurrentTab(text.c_str());
}

}  // namespace

namespace ts3jbridge {
const TS3Functions& ts3() { return g_ts3; }
}  // namespace ts3jbridge

// ---- Required functions -------------------------------------------------

TS3JBRIDGE_EXPORT const char* ts3plugin_name() { return "ts3jbridge"; }
TS3JBRIDGE_EXPORT const char* ts3plugin_version() { return TS3JBRIDGE_VERSION; }
TS3JBRIDGE_EXPORT int ts3plugin_apiVersion() { return kPluginApiVersion; }
TS3JBRIDGE_EXPORT const char* ts3plugin_author() { return "ts3jbridge"; }
TS3JBRIDGE_EXPORT const char* ts3plugin_description() {
    return "Runs Java modules (.jar files) inside the TeamSpeak 3 client. Type /ts3jbridge help in a chat tab.";
}

TS3JBRIDGE_EXPORT void ts3plugin_setFunctionPointers(const struct TS3Functions funcs) {
    g_ts3 = funcs;
    g_ts3Ready = true;
}

TS3JBRIDGE_EXPORT int ts3plugin_init() {
    namespace platform = ts3jbridge::platform;
    const std::string baseDir = platform::selfModuleDirectory() + platform::separator() + "ts3jbridge";
    platform::createDirectories(baseDir + platform::separator() + "logs");
    ts3jbridge::log::setFile(baseDir + platform::separator() + "logs" + platform::separator() + "native.log");
    ts3jbridge::log::setSink(&tsLogSink);
    ts3jbridge::log::info(std::string("ts3jbridge ") + TS3JBRIDGE_VERSION + " (" + TS3JBRIDGE_PLATFORM + ") starting, data folder: " + baseDir);

    g_host = std::make_unique<ts3jbridge::JvmHost>();
    g_startError.clear();
    if (!g_host->start(baseDir, g_startError)) {
        ts3jbridge::log::error("Java runtime not started: " + g_startError);
        // Stay loaded so "/ts3jbridge" can explain what went wrong instead of
        // the plugin silently failing to load.
        return 0;
    }
    ts3jbridge::log::info("Java runtime started");
    return 0;
}

TS3JBRIDGE_EXPORT void ts3plugin_shutdown() {
    if (g_host) {
        g_host->stop();
        g_host.reset();
    }
    ts3jbridge::log::setSink(nullptr);
    ts3jbridge::log::setFile("");
    std::free(g_pluginId);
    g_pluginId = nullptr;
}

// ---- Optional functions -------------------------------------------------

TS3JBRIDGE_EXPORT void ts3plugin_registerPluginID(const char* id) {
    std::free(g_pluginId);
    std::size_t len = std::strlen(id) + 1;
    g_pluginId = static_cast<char*>(std::malloc(len));
    std::memcpy(g_pluginId, id, len);
}

TS3JBRIDGE_EXPORT const char* ts3plugin_commandKeyword() { return kCommandKeyword; }

// Return 0 if the command was handled, 1 if not.
TS3JBRIDGE_EXPORT int ts3plugin_processCommand(uint64 serverConnectionHandlerID, const char* command) {
    if (!g_host || !g_host->running()) {
        printError("The Java runtime is not running: " + (g_startError.empty() ? std::string("unknown error") : g_startError));
        return 0;
    }
    return g_host->processCommand(serverConnectionHandlerID, command) ? 0 : 1;
}

TS3JBRIDGE_EXPORT void ts3plugin_freeMemory(void* data) { std::free(data); }

TS3JBRIDGE_EXPORT int ts3plugin_requestAutoload() { return 0; }

// ---- Plugins menu ---------------------------------------------------------
// Fixed entries under Plugins > ts3jbridge, plus the right-click menu
// entries of the modules (IDs from 1000, HookRegistry). The fixed ones work even
// when the Qt UI layer is unavailable; their IDs are part of the native/Java contract
// (com.github.ozanaaslan.ts3jbridge.runtime.BridgeRuntime#onPluginMenu).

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
TS3JBRIDGE_EXPORT void ts3plugin_initMenus(struct PluginMenuItem*** menuItems, char** menuIcon) {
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
    ts3jbridge::log::info("Menu entries: " + std::to_string(items.size()));
}

// ---- Hotkeys ----------------------------------------------------------------

TS3JBRIDGE_EXPORT void ts3plugin_initHotkeys(struct PluginHotkey*** hotkeys) {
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
    ts3jbridge::log::info("Hotkeys: " + std::to_string(keys.size()));
}

// ---- Info panel ---------------------------------------------------------------

TS3JBRIDGE_EXPORT const char* ts3plugin_infoTitle() { return "Java modules"; }

TS3JBRIDGE_EXPORT void ts3plugin_infoData(uint64 serverConnectionHandlerID, uint64 id, enum PluginItemType type, char** data) {
    *data = nullptr;  // nothing to show
    if (!g_host) return;
    const std::string text = g_host->infoData(serverConnectionHandlerID, id, static_cast<int>(type));
    if (text.empty()) return;
    *data = static_cast<char*>(std::malloc(text.size() + 1));  // freed through ts3plugin_freeMemory
    if (*data) std::memcpy(*data, text.c_str(), text.size() + 1);
}
