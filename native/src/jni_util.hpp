#pragma once

#include <jni.h>

#include <string>

namespace ts3jbridge::jni {

// Caches String/Charset references. Call once after the JVM is available.
bool init(JNIEnv* env);
void release(JNIEnv* env);

// TeamSpeak strings are UTF-8. JNI's NewStringUTF expects *modified* UTF-8,
// which breaks emoji and other 4-byte characters, so all conversions go
// through java.lang.String(byte[], UTF_8) instead.
jstring newString(JNIEnv* env, const char* utf8);
inline jstring newString(JNIEnv* env, const std::string& utf8) { return newString(env, utf8.c_str()); }

// Raw UTF-8 bytes (no terminator). nullptr -> Java null.
jbyteArray newBytes(JNIEnv* env, const char* utf8);

// Java byte[] holding UTF-8 (an optional trailing NUL is ignored).
std::string toStdString(JNIEnv* env, jbyteArray bytes);
// Java String -> UTF-8.
std::string toStdString(JNIEnv* env, jstring str);

// If an exception is pending: clears it, logs it with context, returns true.
bool checkAndLogException(JNIEnv* env, const char* where);

}  // namespace ts3jbridge::jni
