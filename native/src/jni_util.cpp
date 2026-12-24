#include "jni_util.hpp"

#include <cstring>

#include "log.hpp"

namespace ts3jbridge::jni {

namespace {
jclass g_stringClass = nullptr;
jmethodID g_stringFromBytes = nullptr;  // String(byte[], Charset)
jmethodID g_stringGetBytes = nullptr;   // byte[] String.getBytes(Charset)
jobject g_utf8 = nullptr;               // StandardCharsets.UTF_8
}  // namespace

bool init(JNIEnv* env) {
    if (g_stringClass) return true;
    jclass stringClass = env->FindClass("java/lang/String");
    jclass charsetsClass = env->FindClass("java/nio/charset/StandardCharsets");
    if (!stringClass || !charsetsClass) {
        checkAndLogException(env, "jni::init");
        return false;
    }
    jfieldID utf8Field = env->GetStaticFieldID(charsetsClass, "UTF_8", "Ljava/nio/charset/Charset;");
    jobject utf8 = utf8Field ? env->GetStaticObjectField(charsetsClass, utf8Field) : nullptr;
    g_stringFromBytes = env->GetMethodID(stringClass, "<init>", "([BLjava/nio/charset/Charset;)V");
    g_stringGetBytes = env->GetMethodID(stringClass, "getBytes", "(Ljava/nio/charset/Charset;)[B");
    if (!utf8 || !g_stringFromBytes || !g_stringGetBytes) {
        checkAndLogException(env, "jni::init");
        return false;
    }
    g_stringClass = static_cast<jclass>(env->NewGlobalRef(stringClass));
    g_utf8 = env->NewGlobalRef(utf8);
    env->DeleteLocalRef(stringClass);
    env->DeleteLocalRef(charsetsClass);
    env->DeleteLocalRef(utf8);
    return true;
}

void release(JNIEnv* env) {
    if (g_stringClass) env->DeleteGlobalRef(g_stringClass);
    if (g_utf8) env->DeleteGlobalRef(g_utf8);
    g_stringClass = nullptr;
    g_utf8 = nullptr;
    g_stringFromBytes = nullptr;
    g_stringGetBytes = nullptr;
}

jbyteArray newBytes(JNIEnv* env, const char* utf8) {
    if (!utf8) return nullptr;
    auto len = static_cast<jsize>(std::strlen(utf8));
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(utf8));
    return arr;
}

jstring newString(JNIEnv* env, const char* utf8) {
    if (!utf8) return nullptr;
    jbyteArray bytes = newBytes(env, utf8);
    if (!bytes) return nullptr;
    auto str = static_cast<jstring>(env->NewObject(g_stringClass, g_stringFromBytes, bytes, g_utf8));
    env->DeleteLocalRef(bytes);
    return str;
}

std::string toStdString(JNIEnv* env, jbyteArray bytes) {
    if (!bytes) return {};
    jsize len = env->GetArrayLength(bytes);
    std::string out(static_cast<std::size_t>(len), '\0');
    if (len > 0) env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(out.data()));
    auto nul = out.find('\0');
    if (nul != std::string::npos) out.resize(nul);
    return out;
}

std::string toStdString(JNIEnv* env, jstring str) {
    if (!str) return {};
    auto bytes = static_cast<jbyteArray>(env->CallObjectMethod(str, g_stringGetBytes, g_utf8));
    if (!bytes) {
        checkAndLogException(env, "jni::toStdString");
        return {};
    }
    std::string out = toStdString(env, bytes);
    env->DeleteLocalRef(bytes);
    return out;
}

bool checkAndLogException(JNIEnv* env, const char* where) {
    if (!env->ExceptionCheck()) return false;
    jthrowable ex = env->ExceptionOccurred();
    env->ExceptionClear();
    std::string text = "(unknown exception)";
    if (ex) {
        jclass throwableClass = env->FindClass("java/lang/Throwable");
        jmethodID toStringId = throwableClass ? env->GetMethodID(throwableClass, "toString", "()Ljava/lang/String;") : nullptr;
        if (toStringId) {
            auto s = static_cast<jstring>(env->CallObjectMethod(ex, toStringId));
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            } else if (s) {
                text = g_stringClass ? toStdString(env, s) : "(exception)";
                env->DeleteLocalRef(s);
            }
        }
        if (throwableClass) env->DeleteLocalRef(throwableClass);
        env->DeleteLocalRef(ex);
    }
    log::error(std::string("Java exception in ") + where + ": " + text);
    return true;
}

}  // namespace ts3jbridge::jni
