#include "natives.hpp"

#include "jni_util.hpp"
#include "jvm_host.hpp"
#include "log.hpp"
#include "ts3.hpp"

namespace ts3jbridge::natives {

namespace {

// Strings arrive as UTF-8 byte[] (encoded on the Java side), which avoids
// JNI's modified UTF-8 entirely.

void JNICALL logMessage(JNIEnv* env, jclass, jbyteArray message, jint severity, jbyteArray channel, jlong logId) {
    std::string msg = jni::toStdString(env, message);
    std::string ch = jni::toStdString(env, channel);
    ts3().logMessage(msg.c_str(), static_cast<LogLevel>(severity), ch.c_str(), static_cast<uint64>(logId));
}

void JNICALL printMessageToCurrentTab(JNIEnv* env, jclass, jbyteArray message) {
    std::string msg = jni::toStdString(env, message);
    ts3().printMessageToCurrentTab(msg.c_str());
}

void JNICALL printMessage(JNIEnv* env, jclass, jlong sch, jbyteArray message, jint target) {
    std::string msg = jni::toStdString(env, message);
    ts3().printMessage(static_cast<uint64>(sch), msg.c_str(), static_cast<PluginMessageTarget>(target));
}

jlong JNICALL getCurrentServerConnectionHandlerID(JNIEnv*, jclass) {
    return static_cast<jlong>(ts3().getCurrentServerConnectionHandlerID());
}

void JNICALL setEventGate(JNIEnv*, jclass, jint callbackIndex, jboolean enabled) {
    if (JvmHost* host = JvmHost::active()) host->setGate(callbackIndex, enabled == JNI_TRUE);
}

jbyteArray JNICALL getClientLibVersion(JNIEnv* env, jclass) {
    char* result = nullptr;
    if (ts3().getClientLibVersion(&result) != ERROR_ok || !result) return nullptr;
    jbyteArray bytes = jni::newBytes(env, result);
    ts3().freeMemory(result);
    return bytes;
}

const JNINativeMethod kMethods[] = {
    {const_cast<char*>("logMessage"), const_cast<char*>("([BI[BJ)V"), reinterpret_cast<void*>(&logMessage)},
    {const_cast<char*>("printMessageToCurrentTab"), const_cast<char*>("([B)V"), reinterpret_cast<void*>(&printMessageToCurrentTab)},
    {const_cast<char*>("printMessage"), const_cast<char*>("(J[BI)V"), reinterpret_cast<void*>(&printMessage)},
    {const_cast<char*>("getCurrentServerConnectionHandlerID"), const_cast<char*>("()J"),
     reinterpret_cast<void*>(&getCurrentServerConnectionHandlerID)},
    {const_cast<char*>("getClientLibVersion"), const_cast<char*>("()[B"), reinterpret_cast<void*>(&getClientLibVersion)},
    {const_cast<char*>("setEventGate"), const_cast<char*>("(IZ)V"), reinterpret_cast<void*>(&setEventGate)},
};

}  // namespace

bool registerAll(JNIEnv* env, jclass bridgeClass) {
    jint rc = env->RegisterNatives(bridgeClass, kMethods, static_cast<jint>(sizeof(kMethods) / sizeof(kMethods[0])));
    if (rc != JNI_OK) {
        jni::checkAndLogException(env, "RegisterNatives");
        return false;
    }
    return true;
}

void unregisterAll(JNIEnv* env, jclass bridgeClass) {
    if (bridgeClass) env->UnregisterNatives(bridgeClass);
}

}  // namespace ts3jbridge::natives
