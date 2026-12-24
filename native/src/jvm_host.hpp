#pragma once

#include <jni.h>

#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace ts3jbridge {

class CallbackCall;

// Owns the embedded JVM and the isolated class loader running ts3jbridge-runtime.
//
// Lifecycle notes:
//  * A JVM can be created only once per process and never unloaded. When
//    TeamSpeak disables and re-enables the plugin, the existing JVM is
//    reused and the runtime is started again in a fresh class loader.
//  * If another plugin already started a JVM, that JVM is shared.
class JvmHost {
public:
    static constexpr const char* kBootstrapClass = "com.github.ozanaaslan.ts3jbridge.runtime.Bootstrap";
    static constexpr const char* kCallbacksClass = "com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeCallbacks";
    static constexpr const char* kEventsClass = "com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeEvents";
    static constexpr const char* kBridgeClass = "com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeBridge";
    static constexpr const char* kFunctionsClass = "com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeFunctions";
    static constexpr const char* kExceptionClass = "com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException";

    // The host of the running plugin instance (nullptr while stopped).
    static JvmHost* active();

    // baseDir: the plugin's data folder (".../plugins/ts3jbridge").
    bool start(const std::string& baseDir, std::string& error);
    void stop();

    bool running() const { return running_.load(); }

    // Returns true if the command was handled.
    bool processCommand(std::uint64_t sch, const char* command);

    // Additions of the Java modules (UTF-8, empty = none):
    // menus "type TAB id TAB text LF", hotkeys "keyword TAB description LF".
    std::string menuItems(const char* pluginId);
    std::string hotkeys();
    std::string infoData(std::uint64_t sch, std::uint64_t id, int type);

    // Enables/disables an opt-in (gated) callback; called from Java.
    void setGate(int callbackIndex, bool enabled);

    void throwTeamSpeakException(JNIEnv* env, unsigned int error, const char* function, const std::string& message);

private:
    friend class CallbackCall;

    struct Options {
        std::string javaHome;              // java.home=... override
        std::vector<std::string> jvmArgs;  // everything else
    };

    Options readOptions(const std::string& baseDir) const;
    bool loadJvmLibrary(const Options& options, void*& library, std::string& error);
    bool bootstrap(JNIEnv* env, const std::string& baseDir, std::string& error);
    jobject createRuntimeClassLoader(JNIEnv* env, const std::string& baseDir, std::string& error);
    jclass loadClass(JNIEnv* env, const char* name);
    void releaseRefs(JNIEnv* env);
    std::string callForText(jmethodID method, const char* what, const char* text, const jvalue* args);

    // Returns the JNIEnv of the current thread, attaching it as a daemon
    // thread if needed. nullptr if the JVM is not available.
    JNIEnv* attach();

    JavaVM* vm_ = nullptr;
    jobject loader_ = nullptr;  // URLClassLoader (global ref)
    jclass bootstrap_ = nullptr;
    jclass callbacks_ = nullptr;
    jclass events_ = nullptr;
    jclass bridge_ = nullptr;
    jclass functions_ = nullptr;
    jclass exception_ = nullptr;
    jmethodID midShutdown_ = nullptr;
    jmethodID midProcessCommand_ = nullptr;
    jmethodID midMenuItems_ = nullptr;
    jmethodID midHotkeys_ = nullptr;
    jmethodID midInfoData_ = nullptr;
    jmethodID midExceptionCtor_ = nullptr;
    std::vector<jmethodID> callbackMids_;
    std::unique_ptr<std::atomic<bool>[]> gates_;

    std::string baseDirForJre_;
    std::atomic<bool> running_{false};
    std::atomic<int> inFlight_{0};
};

}  // namespace ts3jbridge
