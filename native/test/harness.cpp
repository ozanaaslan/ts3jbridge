// Loads the plugin library like the TeamSpeak 3 client does, with a fake
// function table, and drives it through a typical session:
//   init -> commands -> events -> shutdown -> init again (re-enable) -> shutdown
//
// Usage: ts3jbridge_harness <path to ts3jbridge_<platform> library>
// Exit code 0 = every step behaved.

#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <chrono>

#include "ts3.hpp"

#if defined(_WIN32)
#include <windows.h>
static void* openLib(const char* p) { return LoadLibraryA(p); }
static void* sym(void* l, const char* n) { return reinterpret_cast<void*>(GetProcAddress(static_cast<HMODULE>(l), n)); }
static void closeLib(void* l) { FreeLibrary(static_cast<HMODULE>(l)); }
#else
#include <dlfcn.h>
static void* openLib(const char* p) { return dlopen(p, RTLD_NOW); }
static void* sym(void* l, const char* n) { return dlsym(l, n); }
static void closeLib(void* l) { dlclose(l); }
#endif

namespace {
std::mutex g_textLock;  // modules also print from threads of their own
std::string g_printed;
std::string g_logged;
std::atomic<int> g_live{0};  // TeamSpeak-allocated blocks not freed yet

char* dup(const char* s) {
    std::size_t n = std::strlen(s) + 1;
    auto* p = static_cast<char*>(std::malloc(n));
    std::memcpy(p, s, n);
    ++g_live;
    return p;
}

unsigned int fakeLog(const char* msg, enum LogLevel severity, const char* channel, uint64) {
    std::printf("  [ts log %d] %s: %s\n", static_cast<int>(severity), channel, msg);
    std::lock_guard<std::mutex> lock(g_textLock);
    g_logged += msg;
    g_logged += '\n';
    return ERROR_ok;
}
void fakePrintCurrent(const char* msg) {
    std::printf("  [chat] %s\n", msg);
    std::lock_guard<std::mutex> lock(g_textLock);
    g_printed += msg;
    g_printed += '\n';
}
void fakePrint(uint64 sch, const char* msg, enum PluginMessageTarget) {
    std::printf("  [chat #%llu] %s\n", static_cast<unsigned long long>(sch), msg);
    std::lock_guard<std::mutex> lock(g_textLock);
    g_printed += msg;
    g_printed += '\n';
}
uint64 fakeCurrentSch() { return 1; }
// Like TeamSpeak: the folder that holds "plugins".
std::string configPath;
void fakeConfigPath(char* path, size_t maxLen) { std::snprintf(path, maxLen, "%s", configPath.c_str()); }

unsigned int fakeClientLibVersion(char** result) {
    const char v[] = "3.6.2 [harness]";
    *result = dup(v);
    return ERROR_ok;
}
unsigned int fakeFree(void* p) {
    std::free(p);
    --g_live;
    return ERROR_ok;
}

unsigned int fakeServerVarString(uint64 sch, size_t flag, char** result) {
    if (sch == 99) return ERROR_not_connected;
    *result = dup(flag == VIRTUALSERVER_NAME ? "Harness Server \xF0\x9F\x8E\xA7" : "?");
    return ERROR_ok;
}
unsigned int fakeGetClientID(uint64, anyID* result) {
    *result = 7;
    return ERROR_ok;
}
unsigned int fakeClientVarString(uint64, anyID clientID, size_t flag, char** result) {
    *result = dup(clientID == 7 && flag == CLIENT_NICKNAME ? "Tester" : "?");
    return ERROR_ok;
}
unsigned int fakeClientList(uint64, anyID** result) {
    auto* ids = static_cast<anyID*>(std::malloc(4 * sizeof(anyID)));
    ids[0] = 7;
    ids[1] = 8;
    ids[2] = 9;
    ids[3] = 0;
    ++g_live;
    *result = ids;
    return ERROR_ok;
}
unsigned int fakeErrorMessage(unsigned int, char** error) {
    *error = dup("harness error text");
    return ERROR_ok;
}

unsigned int fakeChannelOfClient(uint64, anyID, uint64* r) { *r = 1; return ERROR_ok; }
unsigned int fakeChannelVarString(uint64, uint64, size_t, char** r) { *r = dup("Lobby"); return ERROR_ok; }
unsigned int fakeChannelVarInt(uint64, uint64, size_t, int* r) { *r = 0; return ERROR_ok; }
unsigned int fakeChannelVarUInt64(uint64, uint64, size_t, uint64* r) { *r = 0; return ERROR_ok; }
unsigned int fakeParentChannel(uint64, uint64, uint64* r) { *r = 0; return ERROR_ok; }
unsigned int fakeChannelList(uint64, uint64** r) {
    *r = static_cast<uint64*>(std::calloc(2, sizeof(uint64)));
    (*r)[0] = 1;
    ++g_live;
    return ERROR_ok;
}
unsigned int fakeChannelClientList(uint64 sch, uint64, anyID** r) { return fakeClientList(sch, r); }
unsigned int fakeSelfVarString(uint64 sch, size_t flag, char** r) { return fakeClientVarString(sch, 7, flag, r); }
unsigned int fakeClientVarInt(uint64, anyID, size_t, int* r) { *r = 0; return ERROR_ok; }
unsigned int fakeSelfVarInt(uint64, size_t, int* r) { *r = 0; return ERROR_ok; }
unsigned int fakeConnections(uint64** r) { return fakeChannelList(0, r); }
unsigned int fakeConnectionStatus(uint64, int* r) { *r = STATUS_CONNECTION_ESTABLISHED; return ERROR_ok; }
void fakeMenuEnabled(const char*, int, int) {}

int failures = 0;
void check(bool ok, const char* what) {
    std::printf("%s %s\n", ok ? "[ OK ]" : "[FAIL]", what);
    if (!ok) ++failures;
}

bool runSession(const char* path, int round) {
    std::printf("=== session %d ===\n", round);
    void* lib = openLib(path);
    if (!lib) {
        check(false, "load library");
        return false;
    }
    auto setFns = reinterpret_cast<void (*)(const TS3Functions)>(sym(lib, "ts3plugin_setFunctionPointers"));
    auto init = reinterpret_cast<int (*)()>(sym(lib, "ts3plugin_init"));
    auto shutdown = reinterpret_cast<void (*)()>(sym(lib, "ts3plugin_shutdown"));
    auto command = reinterpret_cast<int (*)(uint64, const char*)>(sym(lib, "ts3plugin_processCommand"));
    auto connect = reinterpret_cast<void (*)(uint64, int, unsigned int)>(sym(lib, "ts3plugin_onConnectStatusChangeEvent"));
    auto textMessage = reinterpret_cast<int (*)(uint64, anyID, anyID, anyID, const char*, const char*, const char*, int)>(sym(lib, "ts3plugin_onTextMessageEvent"));
    auto voice = reinterpret_cast<void (*)(uint64, anyID, short*, int, int)>(sym(lib, "ts3plugin_onEditPlaybackVoiceDataEvent"));
    auto clientMove = reinterpret_cast<void (*)(uint64, anyID, uint64, uint64, int, const char*)>(sym(lib, "ts3plugin_onClientMoveEvent"));
    auto apiVersion = reinterpret_cast<int (*)()>(sym(lib, "ts3plugin_apiVersion"));
    check(setFns && init && shutdown && command && connect && apiVersion && textMessage && voice && clientMove, "exports present (incl. generated callbacks)");
    check(apiVersion && apiVersion() == 26, "API version 26");

    auto initMenus = reinterpret_cast<void (*)(PluginMenuItem***, char**)>(sym(lib, "ts3plugin_initMenus"));
    auto pluginFree = reinterpret_cast<void (*)(void*)>(sym(lib, "ts3plugin_freeMemory"));
    check(initMenus && pluginFree, "plugin menu exports present");
    if (initMenus && pluginFree) {
        PluginMenuItem** items = nullptr;
        char* icon = reinterpret_cast<char*>(1);
        initMenus(&items, &icon);
        bool ok = items && items[0] && items[1] && items[2] && !items[3] && icon == nullptr && items[0]->type == PLUGIN_MENU_TYPE_GLOBAL &&
                  items[0]->id == 1 && std::strcmp(items[0]->text, "Module Manager\xE2\x80\xA6") == 0 && items[1]->id == 3 && items[2]->id == 2;
        check(ok, "Plugins menu: Module Manager, Refresh, Reload all");
        for (int i = 0; items && items[i]; ++i) pluginFree(items[i]);
        pluginFree(items);
    }

    TS3Functions fns{};
    fns.logMessage = &fakeLog;
    fns.printMessageToCurrentTab = &fakePrintCurrent;
    fns.printMessage = &fakePrint;
    fns.getCurrentServerConnectionHandlerID = &fakeCurrentSch;
    fns.getClientLibVersion = &fakeClientLibVersion;
    fns.getConfigPath = &fakeConfigPath;
    fns.freeMemory = &fakeFree;
    fns.getServerVariableAsString = &fakeServerVarString;
    fns.getClientID = &fakeGetClientID;
    fns.getClientVariableAsString = &fakeClientVarString;
    fns.getClientList = &fakeClientList;
    fns.getErrorMessage = &fakeErrorMessage;
    fns.getChannelOfClient = &fakeChannelOfClient;
    fns.getChannelVariableAsString = &fakeChannelVarString;
    fns.getChannelVariableAsInt = &fakeChannelVarInt;
    fns.getChannelVariableAsUInt64 = &fakeChannelVarUInt64;
    fns.getParentChannelOfChannel = &fakeParentChannel;
    fns.getChannelList = &fakeChannelList;
    fns.getServerConnectionHandlerList = &fakeConnections;
    fns.getConnectionStatus = &fakeConnectionStatus;
    fns.getChannelClientList = &fakeChannelClientList;
    fns.getClientSelfVariableAsString = &fakeSelfVarString;
    fns.getClientVariableAsInt = &fakeClientVarInt;
    fns.getClientSelfVariableAsInt = &fakeSelfVarInt;
    fns.setPluginMenuEnabled = &fakeMenuEnabled;
    setFns(fns);

    check(init() == 0, "ts3plugin_init");
    // Module operations answer in the chat, from a thread of their own.
    auto commandAnswered = [&](const std::string& line, const std::string& answer) {
        { std::lock_guard<std::mutex> lock(g_textLock); g_printed.clear(); }
        command(1, line.c_str());
        for (int i = 0; i < 1000; ++i) {
            { std::lock_guard<std::mutex> lock(g_textLock); if (g_printed.find(answer) != std::string::npos) return true; }
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
        return false;
    };
    const char* examples[] = {"example", "js-example", "voice-fun", "widgets", "actions", "greeter", "client-tweaks"};
    if (round == 1) {
        g_printed.clear();
        command(1, "list");
        check(g_printed.find("DISABLED") != std::string::npos && g_printed.find("ENABLED") == std::string::npos, "examples do not start by themselves");
        for (const char* id : examples) check(commandAnswered(std::string("enable ") + id, std::string("ENABLED[/color] [b]") + id), "example can be enabled");
        check(commandAnswered("reload", "[b]Modules ("), "/ts3jbridge reload answers when it is done");
    }
    g_printed.clear();
    check(command(1, "list") == 0, "/ts3jbridge list handled");
    check(g_printed.find("DISABLED") == std::string::npos, "enabled examples stay enabled");
    check(g_printed.find("ENABLED") != std::string::npos && g_printed.find("example") != std::string::npos, "example module is ENABLED");
    check(g_printed.find("js-example") != std::string::npos && g_printed.find("FAILED") == std::string::npos, "JavaScript module is loaded, none failed");
    g_printed.clear();
    command(1, "diag");
    check(g_printed.find("Java: ") != std::string::npos, "/ts3jbridge diag reports Java");
    check(g_printed.find("3.6.2 [harness]") != std::string::npos, "client lib version via native call");
    g_printed.clear();
    connect(1, STATUS_CONNECTION_ESTABLISHED, 0);
    check(g_printed.find("connected to Harness Server \xF0\x9F\x8E\xA7 as Tester, 3 client(s)") != std::string::npos,
          "module called SDK functions (server name, own nickname, client list)");
    g_logged.clear();
    connect(99, STATUS_CONNECTION_ESTABLISHED, 0);
    check(g_logged.find("ERROR_not_connected") != std::string::npos && g_logged.find("harness error text") != std::string::npos,
          "TeamSpeak error became TeamSpeakException in Java");
    check(textMessage(1, 2, 0, 8, "\xF0\x9F\x98\x80 Bob", "uid", "please !hide this", 0) == 1, "cancelled text message returns 1 (hidden)");
    check(textMessage(1, 2, 0, 8, "Bob", "uid", "hello", 0) == 0, "normal text message returns 0");
    check(g_logged.find("Hid a message from \xF0\x9F\x98\x80 Bob") != std::string::npos, "UTF-8 in callback strings");
    short samples[960 * 2];
    for (int i = 0; i < 960 * 2; ++i) samples[i] = static_cast<short>(i);
    for (int i = 0; i < 1000; ++i) voice(1, 8, samples, 960, 2);
    bool intact = true;
    for (int i = 0; i < 960 * 2; ++i) intact = intact && samples[i] == static_cast<short>(i);
    check(intact, "opt-in voice callback without subscribers leaves audio untouched");

    // Microphone effect, chosen in the chat and applied by a JavaScript module.
    auto captured = reinterpret_cast<void (*)(uint64, short*, int, int, int*)>(sym(lib, "ts3plugin_onEditCapturedVoiceDataEvent"));
    check(captured != nullptr, "captured voice export present");
    // Feeds microphone blocks until the first sample comes back as expected (the script answers on its own thread).
    auto microphone = [&](short expected, int before, int after) {
        for (int i = 0; i < 300; ++i) {
            short mic[480];
            for (short& s : mic) s = 1000;
            int edited = before;
            captured(1, mic, 480, 1, &edited);
            if (mic[0] == expected && mic[479] == expected && edited == after) return true;
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
        return false;
    };
    check(microphone(1000, 2, 2), "microphone untouched without an effect");
    textMessage(1, 2, 0, 7, "Tester", "uid", "!voice volume 0.25", 0);
    check(microphone(250, 2, 3), "JavaScript changes the microphone (sent)");
    check(microphone(250, 0, 1), "an effect does not switch the microphone on");
    textMessage(1, 2, 0, 7, "Tester", "uid", "!voice off", 0);
    check(microphone(1000, 2, 2), "microphone normal again");
    std::this_thread::sleep_for(std::chrono::milliseconds(100));

    clientMove(1, 8, 1, 2, 0, nullptr);
    check(true, "callback with null string argument");
    g_printed.clear();
    command(1, "info example");
    check(g_printed.find("Event handlers: 9") != std::string::npos, "module registered 9 handlers");
    std::string emoji = "info \xF0\x9F\x98\x80";  // UTF-8 round trip through Java
    g_printed.clear();
    command(1, emoji.c_str());
    check(g_printed.find("\xF0\x9F\x98\x80") != std::string::npos, "4-byte UTF-8 survives the round trip");

    // Extension points: TeamSpeak asks for these after init, when the modules are enabled.
    auto registerId = reinterpret_cast<void (*)(const char*)>(sym(lib, "ts3plugin_registerPluginID"));
    auto initHotkeys = reinterpret_cast<void (*)(PluginHotkey***)>(sym(lib, "ts3plugin_initHotkeys"));
    auto infoData = reinterpret_cast<void (*)(uint64, uint64, PluginItemType, char**)>(sym(lib, "ts3plugin_infoData"));
    auto hotkeyEvent = reinterpret_cast<void (*)(const char*)>(sym(lib, "ts3plugin_onHotkeyEvent"));
    auto menuEvent = reinterpret_cast<void (*)(uint64, PluginMenuType, int, uint64)>(sym(lib, "ts3plugin_onMenuItemEvent"));
    check(registerId && initHotkeys && infoData && hotkeyEvent && menuEvent && sym(lib, "ts3plugin_infoTitle"), "hook exports present");
    registerId("harness-id");
    PluginMenuItem** items = nullptr;
    char* icon = nullptr;
    initMenus(&items, &icon);
    int clientMenus = 0, channelMenus = 0, clientMenuId = 0;
    for (int i = 0; items[i]; ++i) {
        if (items[i]->type == PLUGIN_MENU_TYPE_CLIENT) { ++clientMenus; if (!clientMenuId) clientMenuId = items[i]->id; }
        if (items[i]->type == PLUGIN_MENU_TYPE_CHANNEL) ++channelMenus;
        pluginFree(items[i]);
    }
    pluginFree(items);
    check(clientMenus == 2 && channelMenus == 1 && clientMenuId >= 1000, "module entries in the client and channel menus");
    PluginHotkey** keys = nullptr;
    initHotkeys(&keys);
    check(keys && keys[0] && !keys[1] && std::strcmp(keys[0]->keyword, "example.hello") == 0, "module hotkey offered");
    for (int i = 0; keys && keys[i]; ++i) pluginFree(keys[i]);
    pluginFree(keys);
    g_printed.clear();
    hotkeyEvent("example.hello");
    check(g_printed.find("Hello from your hotkey") != std::string::npos, "hotkey reaches the module");
    g_printed.clear();
    menuEvent(1, PLUGIN_MENU_TYPE_CLIENT, clientMenuId, 7);
    check(g_printed.find("Tester is in ") != std::string::npos, "client menu entry reaches the module with the clicked client");
    char* info = nullptr;
    infoData(1, 7, PLUGIN_CLIENT, &info);
    check(info && std::strstr(info, "Client ID 7"), "info panel text for a client");
    pluginFree(info);
    info = reinterpret_cast<char*>(1);
    infoData(1, 1, PLUGIN_SERVER, &info);
    check(info == nullptr, "no info panel text without a provider");

    if (round == 2) {  // leave everything as it was found
        for (const char* id : examples) check(commandAnswered(std::string("disable ") + id, "DISABLED[/color]"), "example can be disabled");
    }
    shutdown();
    closeLib(lib);
    check(g_live == 0, "all memory allocated by TeamSpeak was freed");
    return true;
}
}  // namespace

int main(int argc, char** argv) {
    std::setvbuf(stdout, nullptr, _IONBF, 0); // so that everything is seen if it hangs
    if (argc < 2) {
        std::fprintf(stderr, "usage: %s <plugin library>\n", argv[0]);
        return 2;
    }
    configPath = argv[1]; // .../plugins/<library>
    for (int i = 0; i < 2; ++i) {
        size_t slash = configPath.find_last_of("/\\");
        configPath = slash == std::string::npos ? "." : configPath.substr(0, slash);
    }
    configPath += "/";
    runSession(argv[1], 1);
    // TeamSpeak can disable and re-enable a plugin: the DLL is unloaded and
    // loaded again while the JVM must stay alive and be reused.
    runSession(argv[1], 2);
    std::printf(failures == 0 ? "\nALL CHECKS PASSED\n" : "\n%d CHECK(S) FAILED\n", failures);
    return failures == 0 ? 0 : 1;
}
