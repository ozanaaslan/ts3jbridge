#include "gen_support.hpp"

#include "jvm_host.hpp"

namespace ts3jbridge::gen {

void throwError(JNIEnv* env, unsigned int error, const char* function) {
    std::string message;
    char* text = nullptr;
    if (ts3().getErrorMessage && ts3().getErrorMessage(error, &text) == ERROR_ok && text) {
        message = text;
        ts3().freeMemory(text);
    }
    JvmHost* host = JvmHost::active();
    if (host) host->throwTeamSpeakException(env, error, function, message);
}

// ---- inputs ----------------------------------------------------------

InString::InString(JNIEnv* env, jbyteArray bytes) : isNull_(bytes == nullptr) {
    if (!isNull_) value_ = jni::toStdString(env, bytes);
}

InStringArray::InStringArray(JNIEnv* env, jobjectArray array) : isNull_(array == nullptr) {
    if (isNull_) return;
    jsize n = env->GetArrayLength(array);
    values_.reserve(static_cast<std::size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        auto element = static_cast<jbyteArray>(env->GetObjectArrayElement(array, i));
        values_.push_back(jni::toStdString(env, element));
        env->DeleteLocalRef(element);
    }
    for (auto& v : values_) pointers_.push_back(v.c_str());
    pointers_.push_back(nullptr);
}

InLongArray::InLongArray(JNIEnv* env, jlongArray array, bool terminated) : isNull_(array == nullptr) {
    if (isNull_) return;
    jsize n = env->GetArrayLength(array);
    std::vector<jlong> tmp(static_cast<std::size_t>(n));
    if (n > 0) env->GetLongArrayRegion(array, 0, n, tmp.data());
    values_.reserve(tmp.size() + 1);
    for (jlong v : tmp) values_.push_back(static_cast<uint64>(v));
    size_ = values_.size();
    if (terminated) values_.push_back(0);
}

InVector::InVector(JNIEnv* env, jfloatArray xyz) : isNull_(xyz == nullptr || env->GetArrayLength(xyz) < 3) {
    if (isNull_) return;
    jfloat v[3];
    env->GetFloatArrayRegion(xyz, 0, 3, v);
    value_.x = v[0];
    value_.y = v[1];
    value_.z = v[2];
}

InShorts::InShorts(JNIEnv* env, jshortArray array, bool copyBack) : env_(env), array_(array), copyBack_(copyBack), isNull_(array == nullptr) {
    if (isNull_) return;
    jsize n = env->GetArrayLength(array);
    values_.resize(static_cast<std::size_t>(n));
    if (n > 0) env->GetShortArrayRegion(array, 0, n, reinterpret_cast<jshort*>(values_.data()));
}

InShorts::~InShorts() {
    if (!isNull_ && copyBack_ && !values_.empty()) {
        env_->SetShortArrayRegion(array_, 0, static_cast<jsize>(values_.size()), reinterpret_cast<const jshort*>(values_.data()));
    }
}

// ---- outputs ---------------------------------------------------------

jbyteArray takeString(JNIEnv* env, char* value) {
    if (!value) return nullptr;
    jbyteArray bytes = jni::newBytes(env, value);
    ts3().freeMemory(value);
    return bytes;
}

jlongArray takeLongArrayZ(JNIEnv* env, uint64* values) {
    if (!values) return nullptr;
    jsize n = 0;
    while (values[n] != 0) ++n;
    jlongArray array = env->NewLongArray(n);
    if (array) {
        for (jsize i = 0; i < n; ++i) {
            jlong v = static_cast<jlong>(values[i]);
            env->SetLongArrayRegion(array, i, 1, &v);
        }
    }
    ts3().freeMemory(values);
    return array;
}

jintArray takeAnyIdArrayZ(JNIEnv* env, anyID* values) {
    if (!values) return nullptr;
    jsize n = 0;
    while (values[n] != 0) ++n;
    jintArray array = env->NewIntArray(n);
    if (array) {
        for (jsize i = 0; i < n; ++i) {
            jint v = static_cast<jint>(values[i]);
            env->SetIntArrayRegion(array, i, 1, &v);
        }
    }
    ts3().freeMemory(values);
    return array;
}

namespace {
jclass byteArrayClass(JNIEnv* env) { return env->FindClass("[B"); }
jclass byteMatrixClass(JNIEnv* env) { return env->FindClass("[[B"); }

jobjectArray stringsToJava(JNIEnv* env, char** values, jsize n, bool freeStrings) {
    jclass cls = byteArrayClass(env);
    jobjectArray array = env->NewObjectArray(n, cls, nullptr);
    for (jsize i = 0; i < n; ++i) {
        jbyteArray b = jni::newBytes(env, values[i]);
        if (array) env->SetObjectArrayElement(array, i, b);
        if (b) env->DeleteLocalRef(b);
        if (freeStrings && values[i]) ts3().freeMemory(values[i]);
    }
    env->DeleteLocalRef(cls);
    return array;
}
}  // namespace

jobjectArray takeStringArrayZ(JNIEnv* env, char** values) {
    if (!values) return nullptr;
    jsize n = 0;
    while (values[n] != nullptr) ++n;
    jobjectArray array = stringsToJava(env, values, n, true);
    ts3().freeMemory(values);
    return array;
}

jobjectArray takeStringPair(JNIEnv* env, char** values) {
    if (!values) return nullptr;
    jobjectArray array = stringsToJava(env, values, 2, true);
    ts3().freeMemory(values);
    return array;
}

jobjectArray takeStringPairArrayZ(JNIEnv* env, char*** values) {
    if (!values) return nullptr;
    jsize n = 0;
    while (values[n] != nullptr) ++n;
    jclass cls = byteMatrixClass(env);
    jobjectArray array = env->NewObjectArray(n, cls, nullptr);
    for (jsize i = 0; i < n; ++i) {
        jobjectArray pair = stringsToJava(env, values[i], 2, true);
        if (array) env->SetObjectArrayElement(array, i, pair);
        if (pair) env->DeleteLocalRef(pair);
        ts3().freeMemory(values[i]);
    }
    env->DeleteLocalRef(cls);
    ts3().freeMemory(values);
    return array;
}

void setHolder(JNIEnv* env, jlongArray holder, jlong value) { env->SetLongArrayRegion(holder, 0, 1, &value); }
void setHolder(JNIEnv* env, jintArray holder, jint value) { env->SetIntArrayRegion(holder, 0, 1, &value); }
void setHolder(JNIEnv* env, jfloatArray holder, jfloat value) { env->SetFloatArrayRegion(holder, 0, 1, &value); }
void setHolder(JNIEnv* env, jdoubleArray holder, jdouble value) { env->SetDoubleArrayRegion(holder, 0, 1, &value); }
void setHolder(JNIEnv* env, jobjectArray holder, jobject value) {
    env->SetObjectArrayElement(holder, 0, value);
    if (value) env->DeleteLocalRef(value);
}

// ---- callbacks ---------------------------------------------------------

jshortArray copyShorts(JNIEnv* env, const short* values, jsize count) {
    if (!values || count <= 0) return nullptr;
    jshortArray array = env->NewShortArray(count);
    if (array) env->SetShortArrayRegion(array, 0, count, reinterpret_cast<const jshort*>(values));
    return array;
}

jintArray copyUInts(JNIEnv* env, const unsigned int* values, int count) {
    if (!values || count <= 0) return nullptr;
    jintArray array = env->NewIntArray(count);
    if (array) env->SetIntArrayRegion(array, 0, count, reinterpret_cast<const jint*>(values));
    return array;
}

}  // namespace ts3jbridge::gen
