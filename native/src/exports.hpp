#pragma once

#if defined(_WIN32)
#define TS3JBRIDGE_EXPORT extern "C" __declspec(dllexport)
#else
#define TS3JBRIDGE_EXPORT extern "C" __attribute__((visibility("default")))
#endif
