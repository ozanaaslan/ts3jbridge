#pragma once

// Support code for the generated files in native/generated/.

#include <jni.h>

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "exports.hpp"
#include "jni_util.hpp"
#include "ts3.hpp"

namespace ts3jbridge {

// RAII guard around one callback into Java (see JvmHost):
//  * skipped when the runtime is not running, or for an opt-in (gated)
//    callback nobody subscribed to,
//  * attaches the TeamSpeak thread to the JVM and opens a JNI local frame,
//  * lets JvmHost::stop() wait for callbacks that are still running.
class CallbackCall {
public:
    explicit CallbackCall(int index);
    ~CallbackCall();
    CallbackCall(const CallbackCall&) = delete;
    CallbackCall& operator=(const CallbackCall&) = delete;

    explicit operator bool() const { return env_ != nullptr; }
    JNIEnv* env() const { return env_; }
    jclass cls() const { return cls_; }
    jmethodID mid() const { return mid_; }

    // False (after logging it) if the Java side threw.
    bool ok();

private:
    JNIEnv* env_ = nullptr;
    jclass cls_ = nullptr;
    jmethodID mid_ = nullptr;
    int index_;
    bool counted_ = false;
};

}  // namespace ts3jbridge

namespace ts3jbridge::gen {

struct CallbackSpec {
    const char* name;       // method of NativeEvents
    const char* signature;  // JNI signature
    bool gated;             // opt-in: only called while enabled from Java
};

extern const CallbackSpec kCallbacks[];
extern const int kCallbackCount;

extern const JNINativeMethod kFunctionNatives[];
extern const int kFunctionNativeCount;

// Size of caller-allocated output buffers (char* result, size_t maxLen).
constexpr std::size_t kBufferSize = 64 * 1024;

// Throws com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException.
void throwError(JNIEnv* env, unsigned int error, const char* function);

// ---- inputs ----------------------------------------------------------

class InString {
public:
    InString(JNIEnv* env, jbyteArray bytes);
    const char* get() const { return isNull_ ? nullptr : value_.c_str(); }

private:
    std::string value_;
    bool isNull_;
};

// NULL-terminated array of strings (const char**).
class InStringArray {
public:
    InStringArray(JNIEnv* env, jobjectArray array);
    const char** get() { return isNull_ ? nullptr : pointers_.data(); }

private:
    std::vector<std::string> values_;
    std::vector<const char*> pointers_;
    bool isNull_;
};

// Numeric arrays from Java int[] / long[], optionally with a terminating 0.
template <typename T>
class InIntArray {
public:
    InIntArray(JNIEnv* env, jintArray array, bool terminated) : isNull_(array == nullptr) {
        if (isNull_) return;
        jsize n = env->GetArrayLength(array);
        std::vector<jint> tmp(static_cast<std::size_t>(n));
        if (n > 0) env->GetIntArrayRegion(array, 0, n, tmp.data());
        values_.reserve(tmp.size() + 1);
        for (jint v : tmp) values_.push_back(static_cast<T>(v));
        size_ = values_.size();
        if (terminated) values_.push_back(0);
    }
    const T* get() const { return isNull_ ? nullptr : values_.data(); }
    std::size_t size() const { return size_; }

private:
    std::vector<T> values_;
    std::size_t size_ = 0;
    bool isNull_;
};

class InLongArray {
public:
    InLongArray(JNIEnv* env, jlongArray array, bool terminated);
    const uint64* get() const { return isNull_ ? nullptr : values_.data(); }
    std::size_t size() const { return size_; }

private:
    std::vector<uint64> values_;
    std::size_t size_ = 0;
    bool isNull_;
};

class InVector {
public:
    InVector(JNIEnv* env, jfloatArray xyz);
    const TS3_VECTOR* get() const { return isNull_ ? nullptr : &value_; }

private:
    TS3_VECTOR value_{};
    bool isNull_;
};

// short[]; with copyBack the (possibly modified) values are written back to Java.
class InShorts {
public:
    InShorts(JNIEnv* env, jshortArray array, bool copyBack);
    ~InShorts();
    short* get() { return isNull_ ? nullptr : values_.data(); }

private:
    JNIEnv* env_;
    jshortArray array_;
    std::vector<short> values_;
    bool copyBack_;
    bool isNull_;
};

// ---- outputs (each take* frees the TeamSpeak-allocated memory) --------

jbyteArray takeString(JNIEnv* env, char* value);
jlongArray takeLongArrayZ(JNIEnv* env, uint64* values);
jintArray takeAnyIdArrayZ(JNIEnv* env, anyID* values);
jobjectArray takeStringArrayZ(JNIEnv* env, char** values);
jobjectArray takeStringPair(JNIEnv* env, char** values);
jobjectArray takeStringPairArrayZ(JNIEnv* env, char*** values);

void setHolder(JNIEnv* env, jlongArray holder, jlong value);
void setHolder(JNIEnv* env, jintArray holder, jint value);
void setHolder(JNIEnv* env, jfloatArray holder, jfloat value);
void setHolder(JNIEnv* env, jdoubleArray holder, jdouble value);
void setHolder(JNIEnv* env, jobjectArray holder, jobject value);

// ---- callbacks ----------------------------------------------------------

jshortArray copyShorts(JNIEnv* env, const short* values, jsize count);
jintArray copyUInts(JNIEnv* env, const unsigned int* values, int count);

}  // namespace ts3jbridge::gen
