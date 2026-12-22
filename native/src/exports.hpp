#pragma once

#if defined(_WIN32)
#define TSJAVA_EXPORT extern "C" __declspec(dllexport)
#else
#define TSJAVA_EXPORT extern "C" __attribute__((visibility("default")))
#endif
