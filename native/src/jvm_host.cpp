#include "jvm_host.hpp"

#include <chrono>
#include <cstdlib>
#include <thread>

#ifdef __APPLE__
#include <unistd.h>
#endif

#include "jni_util.hpp"
#include "log.hpp"
#include "gen_support.hpp"
#include "natives.hpp"
#include "platform/platform.hpp"

namespace ts3jbridge {

namespace {

using CreateJavaVMFn = jint(JNICALL*)(JavaVM**, void**, void*);
using GetCreatedJavaVMsFn = jint(JNICALL*)(JavaVM**, jsize, jsize*);

constexpr jint kJniVersion = JNI_VERSION_10;
constexpr std::size_t kJvmThreadStack = 4 * 1024 * 1024;

std::string join(const std::string& a, const std::string& b) { return a + platform::separator() + b; }

std::string trim(const std::string& s) {
    auto begin = s.find_first_not_of(" \t\r\n");
    if (begin == std::string::npos) return {};
    auto end = s.find_last_not_of(" \t\r\n");
    return s.substr(begin, end - begin + 1);
}

}  // namespace

// ---------------------------------------------------------------------------

namespace {
std::atomic<JvmHost*> g_active{nullptr};
}  // namespace

JvmHost* JvmHost::active() { return g_active.load(); }

CallbackCall::CallbackCall(int index) : index_(index) {
    JvmHost* host = JvmHost::active();
    if (!host || !host->running_.load()) return;
    if (gen::kCallbacks[index].gated && !host->gates_[index].load(std::memory_order_relaxed)) return;
    host->inFlight_.fetch_add(1);
    counted_ = true;
    if (!host->running_.load()) return;  // stop() began meanwhile
    JNIEnv* env = host->attach();
    if (!env) return;
    if (env->PushLocalFrame(32) != JNI_OK) {
        jni::checkAndLogException(env, "PushLocalFrame");
        return;
    }
    env_ = env;
    cls_ = host->events_;
    mid_ = host->callbackMids_[static_cast<std::size_t>(index)];
}

CallbackCall::~CallbackCall() {
    if (env_) env_->PopLocalFrame(nullptr);
    if (counted_) {
        if (JvmHost* host = JvmHost::active()) host->inFlight_.fetch_sub(1);
    }
}

bool CallbackCall::ok() { return !jni::checkAndLogException(env_, gen::kCallbacks[index_].name); }

// ---------------------------------------------------------------------------

JvmHost::Options JvmHost::readOptions(const std::string& baseDir) const {
    Options options;
    // Defaults that matter for an embedded JVM. -Xrs keeps the JVM away from
    // SIGINT/SIGTERM/SIGQUIT (and console events on Windows) so it does not
    // interfere with the TeamSpeak client's own handlers.
    options.jvmArgs = {"-Xrs", "-Djava.class.path=", "-Dts3jbridge.embedded=true"};
    // Embedding Swing into the client's own windows uses the JDK's embedded-frame classes.
    options.jvmArgs.push_back("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
#if defined(_WIN32)
    options.jvmArgs.push_back("--add-exports=java.desktop/sun.awt.windows=ALL-UNNAMED");
#elif defined(__APPLE__)
    options.jvmArgs.push_back("--add-exports=java.desktop/sun.lwawt=ALL-UNNAMED");
    options.jvmArgs.push_back("--add-exports=java.desktop/sun.lwawt.macosx=ALL-UNNAMED");
#else
    options.jvmArgs.push_back("--add-exports=java.desktop/sun.awt.X11=ALL-UNNAMED");
#endif

    std::FILE* file = platform::openFileUtf8(join(baseDir, "jvm.options"), "r");
    if (!file) return options;
    char buffer[4096];
    while (std::fgets(buffer, sizeof(buffer), file)) {
        std::string line = trim(buffer);
        if (line.empty() || line[0] == '#') continue;
        if (line.rfind("java.home=", 0) == 0) {
            options.javaHome = trim(line.substr(10));
        } else {
            options.jvmArgs.push_back(line);
        }
    }
    std::fclose(file);
    return options;
}

bool JvmHost::loadJvmLibrary(const Options& options, void*& library, std::string& error) {
    // A JVM already loaded in this process (by us earlier, or by another plugin) must be reused.
    if (void* existing = platform::findAlreadyLoadedJvm()) {
        library = existing;
        log::info("A JVM library is already loaded in this process; reusing it");
        return true;
    }

    std::vector<std::pair<std::string, std::string>> homes;  // (source, path)
    if (!options.javaHome.empty()) homes.emplace_back("jvm.options java.home", options.javaHome);
    // Per-platform folder name lets one all-platform package carry every JRE.
    homes.emplace_back("bundled", join(baseDirForJre_, std::string("jre-") + TS3JBRIDGE_PLATFORM));
    homes.emplace_back("bundled", join(baseDirForJre_, "jre"));
    if (auto h = platform::getEnv("TS3JBRIDGE_JAVA_HOME"); !h.empty()) homes.emplace_back("TS3JBRIDGE_JAVA_HOME", h);
    if (auto h = platform::getEnv("JAVA_HOME"); !h.empty()) homes.emplace_back("JAVA_HOME", h);

    std::string tried;
    for (const auto& [source, home] : homes) {
        for (const auto& candidate : platform::jvmLibraryCandidates(home)) {
            if (!platform::fileExists(candidate)) continue;
            std::string loadError;
            library = platform::loadLibraryPinned(candidate, loadError);
            if (library) {

                log::info("Using Java runtime (" + source + "): " + home);
                return true;
            }
            tried += "\n  " + candidate + " -> " + loadError;
        }
        if (tried.find(home) == std::string::npos) tried += "\n  " + home + " (" + source + "): no JVM library found";
    }
    error = "No usable Java runtime found. Tried:" + tried +
            "\nInstall the package that bundles a JRE, set java.home in jvm.options, or set JAVA_HOME to a Java 21+ runtime.";
    return false;
}

bool JvmHost::start(const std::string& baseDir, std::string& error) {
    if (running_.load()) return true;
    baseDirForJre_ = baseDir;
    gates_ = std::make_unique<std::atomic<bool>[]>(static_cast<std::size_t>(gen::kCallbackCount));
    // Active before Java starts: modules may call client functions or subscribe during startup.
    g_active.store(this);
    Options options = readOptions(baseDir);

    void* library = nullptr;
    if (!loadJvmLibrary(options, library, error)) {
        g_active.store(nullptr);
        return false;
    }

    auto getCreated = reinterpret_cast<GetCreatedJavaVMsFn>(platform::findSymbol(library, "JNI_GetCreatedJavaVMs"));
    auto create = reinterpret_cast<CreateJavaVMFn>(platform::findSymbol(library, "JNI_CreateJavaVM"));
    if (!getCreated || !create) {
        error = "JVM library does not export the JNI invocation API";
        g_active.store(nullptr);
        return false;
    }

    bool ok = false;
    // The JVM is created and bootstrapped on a dedicated thread: creating
    // it on the process' primordial/main thread is unsupported on Linux and
    // causes trouble with AWT on macOS.
    platform::runOnNewThreadAndWait(
        [&] {
            JNIEnv* env = nullptr;
            JavaVM* vm = nullptr;
            jsize count = 0;
            if (getCreated(&vm, 1, &count) == JNI_OK && count > 0) {
                log::info("Reusing JVM that already runs in this process (jvm.options are ignored)");
                JavaVMAttachArgs args{kJniVersion, const_cast<char*>("ts3jbridge-bootstrap"), nullptr};
                if (vm->AttachCurrentThread(reinterpret_cast<void**>(&env), &args) != JNI_OK) {
                    error = "Could not attach to the existing JVM";
                    return;
                }
            } else {
#ifdef __APPLE__
                // As the java command does with -XstartOnFirstThread: the main thread belongs to TeamSpeak, so Java must not
                // start an event loop of its own there.
                setenv(("JAVA_STARTED_ON_FIRST_THREAD_" + std::to_string(getpid())).c_str(), "1", 1);
#endif
                std::vector<JavaVMOption> jvmOptions;
                for (auto& arg : options.jvmArgs) jvmOptions.push_back(JavaVMOption{const_cast<char*>(arg.c_str()), nullptr});
                JavaVMInitArgs initArgs{};
                initArgs.version = kJniVersion;
                initArgs.nOptions = static_cast<jint>(jvmOptions.size());
                initArgs.options = jvmOptions.data();
                initArgs.ignoreUnrecognized = JNI_FALSE;
                jint rc = create(&vm, reinterpret_cast<void**>(&env), &initArgs);
                if (rc != JNI_OK) {
                    error = "JNI_CreateJavaVM failed with code " + std::to_string(rc) +
                            " (check jvm.options; the runtime must be Java 21 or newer)";
                    return;
                }
                log::info("JVM created");
            }
            vm_ = vm;
            ok = bootstrap(env, baseDir, error);
            if (!ok) releaseRefs(env);
            vm->DetachCurrentThread();
        },
        kJvmThreadStack);

    if (ok) {
        running_.store(true);
    } else {
        g_active.store(nullptr);
    }
    return ok;
}

jobject JvmHost::createRuntimeClassLoader(JNIEnv* env, const std::string& baseDir, std::string& error) {
    // new URLClassLoader("ts3jbridge-runtime", URL[]{api.jar, runtime.jar}, ClassLoader.getPlatformClassLoader())
    // Paths are passed as Java strings (UTF-8 safe) instead of
    // -Djava.class.path, which uses the ANSI code page on Windows.
    const std::string libDir = join(baseDir, "lib");
    const std::vector<std::string> jars = {join(libDir, "ts3jbridge-sdk.jar"), join(libDir, "ts3jbridge-runtime.jar")};
    for (const auto& jar : jars) {
        if (!platform::fileExists(jar)) {
            error = "Missing " + jar;
            return nullptr;
        }
    }

    jclass fileClass = env->FindClass("java/io/File");
    jclass uriClass = env->FindClass("java/net/URI");
    jclass urlClass = env->FindClass("java/net/URL");
    jclass classLoaderClass = env->FindClass("java/lang/ClassLoader");
    jclass urlClassLoaderClass = env->FindClass("java/net/URLClassLoader");
    if (!fileClass || !uriClass || !urlClass || !classLoaderClass || !urlClassLoaderClass) {
        jni::checkAndLogException(env, "createRuntimeClassLoader");
        error = "JDK classes missing";
        return nullptr;
    }
    jmethodID fileCtor = env->GetMethodID(fileClass, "<init>", "(Ljava/lang/String;)V");
    jmethodID toUri = env->GetMethodID(fileClass, "toURI", "()Ljava/net/URI;");
    jmethodID toUrl = env->GetMethodID(uriClass, "toURL", "()Ljava/net/URL;");
    jmethodID platformLoader = env->GetStaticMethodID(classLoaderClass, "getPlatformClassLoader", "()Ljava/lang/ClassLoader;");
    jmethodID loaderCtor =
        env->GetMethodID(urlClassLoaderClass, "<init>", "(Ljava/lang/String;[Ljava/net/URL;Ljava/lang/ClassLoader;)V");
    if (!fileCtor || !toUri || !toUrl || !platformLoader || !loaderCtor) {
        jni::checkAndLogException(env, "createRuntimeClassLoader");
        error = "The Java runtime is too old (Java 21 or newer is required)";
        return nullptr;
    }

    jobjectArray urls = env->NewObjectArray(static_cast<jsize>(jars.size()), urlClass, nullptr);
    for (std::size_t i = 0; i < jars.size(); ++i) {
        jstring path = jni::newString(env, jars[i]);
        jobject file = env->NewObject(fileClass, fileCtor, path);
        jobject uri = file ? env->CallObjectMethod(file, toUri) : nullptr;
        jobject url = uri ? env->CallObjectMethod(uri, toUrl) : nullptr;
        if (!url) {
            jni::checkAndLogException(env, "createRuntimeClassLoader");
            error = "Invalid path " + jars[i];
            return nullptr;
        }
        env->SetObjectArrayElement(urls, static_cast<jsize>(i), url);
    }
    jobject parent = env->CallStaticObjectMethod(classLoaderClass, platformLoader);
    jobject loader = env->NewObject(urlClassLoaderClass, loaderCtor, jni::newString(env, "ts3jbridge-runtime"), urls, parent);
    if (!loader) {
        jni::checkAndLogException(env, "createRuntimeClassLoader");
        error = "Could not create the runtime class loader";
        return nullptr;
    }
    return env->NewGlobalRef(loader);
}

jclass JvmHost::loadClass(JNIEnv* env, const char* name) {
    jclass loaderClass = env->GetObjectClass(loader_);
    jmethodID loadClassId = env->GetMethodID(loaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    auto cls = static_cast<jclass>(env->CallObjectMethod(loader_, loadClassId, jni::newString(env, name)));
    if (!cls) {
        jni::checkAndLogException(env, name);
        return nullptr;
    }
    return static_cast<jclass>(env->NewGlobalRef(cls));
}

bool JvmHost::bootstrap(JNIEnv* env, const std::string& baseDir, std::string& error) {
    env->PushLocalFrame(64);
    struct FramePop {
        JNIEnv* env;
        ~FramePop() { env->PopLocalFrame(nullptr); }
    } framePop{env};

    if (!jni::init(env)) {
        error = "JNI init failed";
        return false;
    }
    loader_ = createRuntimeClassLoader(env, baseDir, error);
    if (!loader_) return false;

    bootstrap_ = loadClass(env, kBootstrapClass);
    callbacks_ = loadClass(env, kCallbacksClass);
    events_ = loadClass(env, kEventsClass);
    bridge_ = loadClass(env, kBridgeClass);
    functions_ = loadClass(env, kFunctionsClass);
    exception_ = loadClass(env, kExceptionClass);
    if (!bootstrap_ || !callbacks_ || !events_ || !bridge_ || !functions_ || !exception_) {
        error = "ts3jbridge-runtime.jar is incomplete or was built for a newer Java version (see client log)";
        return false;
    }
    if (!natives::registerAll(env, bridge_)) {
        error = "Registering native methods failed (ts3jbridge-runtime.jar does not match this plugin version?)";
        return false;
    }
    if (env->RegisterNatives(functions_, gen::kFunctionNatives, gen::kFunctionNativeCount) != JNI_OK) {
        jni::checkAndLogException(env, "RegisterNatives(NativeFunctions)");
        error = "ts3jbridge-runtime.jar does not match this plugin version (client functions)";
        return false;
    }

    callbackMids_.assign(static_cast<std::size_t>(gen::kCallbackCount), nullptr);
    for (int i = 0; i < gen::kCallbackCount; ++i) {
        callbackMids_[static_cast<std::size_t>(i)] = env->GetStaticMethodID(events_, gen::kCallbacks[i].name, gen::kCallbacks[i].signature);
        if (!callbackMids_[static_cast<std::size_t>(i)]) {
            jni::checkAndLogException(env, gen::kCallbacks[i].name);
            error = std::string("ts3jbridge-runtime.jar does not match this plugin version (callback ") + gen::kCallbacks[i].name + ")";
            return false;
        }
    }

    jmethodID startId = env->GetStaticMethodID(bootstrap_, "start", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z");
    midShutdown_ = env->GetStaticMethodID(bootstrap_, "shutdown", "()V");
    midProcessCommand_ = env->GetStaticMethodID(callbacks_, "processCommand", "(J[B)Z");
    midMenuItems_ = env->GetStaticMethodID(callbacks_, "menuItems", "([B)[B");
    midHotkeys_ = env->GetStaticMethodID(callbacks_, "hotkeys", "()[B");
    midInfoData_ = env->GetStaticMethodID(callbacks_, "infoData", "(JJI)[B");
    midExceptionCtor_ = env->GetMethodID(exception_, "<init>", "(ILjava/lang/String;Ljava/lang/String;)V");
    if (!startId || !midShutdown_ || !midProcessCommand_ || !midMenuItems_ || !midHotkeys_ || !midInfoData_ || !midExceptionCtor_) {
        jni::checkAndLogException(env, "bootstrap");
        error = "ts3jbridge-runtime.jar does not match this plugin version";
        return false;
    }

    jboolean started = env->CallStaticBooleanMethod(bootstrap_, startId, jni::newString(env, baseDir), jni::newString(env, TS3JBRIDGE_PLATFORM),
                                                    jni::newString(env, TS3JBRIDGE_VERSION));
    if (jni::checkAndLogException(env, "Bootstrap.start") || !started) {
        error = "The Java runtime failed to start (see ts3jbridge/logs/latest.log)";
        return false;
    }
    return true;
}

void JvmHost::releaseRefs(JNIEnv* env) {
    // The library is about to be unloaded: no Java code may call into it anymore.
    if (bridge_) natives::unregisterAll(env, bridge_);
    if (functions_) env->UnregisterNatives(functions_);
    if (loader_) {
        jclass closeable = env->FindClass("java/io/Closeable");
        if (closeable) {
            jmethodID close = env->GetMethodID(closeable, "close", "()V");
            env->CallVoidMethod(loader_, close);
            jni::checkAndLogException(env, "URLClassLoader.close");
            env->DeleteLocalRef(closeable);
        }
    }
    for (jobject* ref : {reinterpret_cast<jobject*>(&bootstrap_), reinterpret_cast<jobject*>(&callbacks_), reinterpret_cast<jobject*>(&events_),
                         reinterpret_cast<jobject*>(&bridge_), reinterpret_cast<jobject*>(&functions_), reinterpret_cast<jobject*>(&exception_),
                         &loader_}) {
        if (*ref) env->DeleteGlobalRef(*ref);
        *ref = nullptr;
    }
    callbackMids_.clear();
    jni::release(env);
}

void JvmHost::stop() {
    if (!running_.exchange(false)) return;

    // Wait for callbacks that are already inside Java.
    for (int i = 0; i < 500 && inFlight_.load() > 0; ++i) std::this_thread::sleep_for(std::chrono::milliseconds(10));
    if (inFlight_.load() > 0) log::warn("Stopping while " + std::to_string(inFlight_.load()) + " callback(s) are still running in Java");

    JNIEnv* env = attach();
    if (env) {
        env->PushLocalFrame(16);
        env->CallStaticVoidMethod(bootstrap_, midShutdown_);
        jni::checkAndLogException(env, "Bootstrap.shutdown");
        env->PopLocalFrame(nullptr);
        releaseRefs(env);
    }
    g_active.store(nullptr);
    log::info("Java runtime stopped (the JVM stays loaded until TeamSpeak exits)");
}

JNIEnv* JvmHost::attach() {
    if (!vm_) return nullptr;
    JNIEnv* env = nullptr;
    jint rc = vm_->GetEnv(reinterpret_cast<void**>(&env), kJniVersion);
    if (rc == JNI_OK) return env;
    if (rc != JNI_EDETACHED) return nullptr;
    JavaVMAttachArgs args{kJniVersion, const_cast<char*>("TeamSpeak-native"), nullptr};
    if (vm_->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), &args) != JNI_OK) return nullptr;
    return env;
}

void JvmHost::setGate(int callbackIndex, bool enabled) {
    if (gates_ && callbackIndex >= 0 && callbackIndex < gen::kCallbackCount) gates_[callbackIndex].store(enabled);
}

void JvmHost::throwTeamSpeakException(JNIEnv* env, unsigned int error, const char* function, const std::string& message) {
    if (!exception_ || !midExceptionCtor_) return;
    jstring fn = jni::newString(env, function);
    jstring msg = jni::newString(env, message);
    auto ex = static_cast<jthrowable>(env->NewObject(exception_, midExceptionCtor_, static_cast<jint>(error), fn, msg));
    if (ex) {
        env->Throw(ex);
        env->DeleteLocalRef(ex);
    }
    if (fn) env->DeleteLocalRef(fn);
    if (msg) env->DeleteLocalRef(msg);
}

bool JvmHost::processCommand(std::uint64_t sch, const char* command) {
    if (!running_.load()) return false;
    inFlight_.fetch_add(1);
    struct Done {
        std::atomic<int>& n;
        ~Done() { n.fetch_sub(1); }
    } done{inFlight_};
    JNIEnv* env = attach();
    if (!env || env->PushLocalFrame(16) != JNI_OK) return false;
    jboolean handled = env->CallStaticBooleanMethod(callbacks_, midProcessCommand_, static_cast<jlong>(sch), jni::newBytes(env, command));
    bool failed = jni::checkAndLogException(env, "processCommand");
    env->PopLocalFrame(nullptr);
    return failed || handled == JNI_TRUE;
}

// Calls a static Java method returning UTF-8 bytes. If text is set, it is passed as the only argument.
std::string JvmHost::callForText(jmethodID method, const char* what, const char* text, const jvalue* args) {
    if (!running_.load()) return {};
    inFlight_.fetch_add(1);
    struct Done {
        std::atomic<int>& n;
        ~Done() { n.fetch_sub(1); }
    } done{inFlight_};
    JNIEnv* env = attach();
    if (!env || env->PushLocalFrame(16) != JNI_OK) return {};
    jvalue textArg{};
    if (text) {
        textArg.l = jni::newBytes(env, text);
        args = &textArg;
    }
    auto bytes = static_cast<jbyteArray>(env->CallStaticObjectMethodA(callbacks_, method, args));
    std::string result;
    if (!jni::checkAndLogException(env, what) && bytes) result = jni::toStdString(env, bytes);
    env->PopLocalFrame(nullptr);
    return result;
}

std::string JvmHost::menuItems(const char* pluginId) { return callForText(midMenuItems_, "menuItems", pluginId ? pluginId : "", nullptr); }

std::string JvmHost::hotkeys() { return callForText(midHotkeys_, "hotkeys", nullptr, nullptr); }

std::string JvmHost::infoData(std::uint64_t sch, std::uint64_t id, int type) {
    jvalue args[3];
    args[0].j = static_cast<jlong>(sch);
    args[1].j = static_cast<jlong>(id);
    args[2].i = static_cast<jint>(type);
    return callForText(midInfoData_, "infoData", nullptr, args);
}

}  // namespace ts3jbridge
