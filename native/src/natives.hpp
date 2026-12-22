#pragma once

#include <jni.h>

// Java -> TeamSpeak: native methods of dev.tsjava.runtime.internal.NativeBridge.
// Registered with RegisterNatives (no exported JNI symbol names), so they
// work no matter which class loader loaded the class.
namespace tsjava::natives {

bool registerAll(JNIEnv* env, jclass bridgeClass);
void unregisterAll(JNIEnv* env, jclass bridgeClass);

}  // namespace tsjava::natives
