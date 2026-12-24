#include "platform/platform.hpp"

#include <windows.h>

#include <process.h>

namespace ts3jbridge::platform {

namespace {

std::wstring toWide(const std::string& s) {
    if (s.empty()) return {};
    int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), nullptr, 0);
    std::wstring w(static_cast<std::size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), w.data(), n);
    return w;
}

std::string toUtf8(const std::wstring& w) {
    if (w.empty()) return {};
    int n = WideCharToMultiByte(CP_UTF8, 0, w.data(), static_cast<int>(w.size()), nullptr, 0, nullptr, nullptr);
    std::string s(static_cast<std::size_t>(n), '\0');
    WideCharToMultiByte(CP_UTF8, 0, w.data(), static_cast<int>(w.size()), s.data(), n, nullptr, nullptr);
    return s;
}

std::string lastErrorMessage() {
    DWORD code = GetLastError();
    wchar_t* buf = nullptr;
    FormatMessageW(FORMAT_MESSAGE_ALLOCATE_BUFFER | FORMAT_MESSAGE_FROM_SYSTEM | FORMAT_MESSAGE_IGNORE_INSERTS, nullptr, code, 0,
                   reinterpret_cast<LPWSTR>(&buf), 0, nullptr);
    std::string msg = "error " + std::to_string(code);
    if (buf) {
        msg += ": " + toUtf8(buf);
        LocalFree(buf);
        while (!msg.empty() && (msg.back() == '\n' || msg.back() == '\r')) msg.pop_back();
    }
    return msg;
}

}  // namespace

std::string selfModuleDirectory() {
    HMODULE self = nullptr;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                       reinterpret_cast<LPCWSTR>(&selfModuleDirectory), &self);
    std::wstring path(MAX_PATH, L'\0');
    for (;;) {
        DWORD n = GetModuleFileNameW(self, path.data(), static_cast<DWORD>(path.size()));
        if (n < path.size()) {
            path.resize(n);
            break;
        }
        path.resize(path.size() * 2);
    }
    auto pos = path.find_last_of(L"\\/");
    return toUtf8(pos == std::wstring::npos ? path : path.substr(0, pos));
}

void* loadLibraryPinned(const std::string& path, std::string& error) {
    std::wstring wpath = toWide(path);
    // LOAD_WITH_ALTERED_SEARCH_PATH: dependencies of jvm.dll (e.g. the VC
    // runtime shipped in jre\bin) are resolved next to it.
    HMODULE lib = LoadLibraryExW(wpath.c_str(), nullptr, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!lib) {
        error = lastErrorMessage();
        return nullptr;
    }
    HMODULE pinned = nullptr;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_PIN, wpath.c_str(), &pinned);
    return lib;
}

void* findSymbol(void* library, const char* name) {
    return reinterpret_cast<void*>(GetProcAddress(static_cast<HMODULE>(library), name));
}

bool fileExists(const std::string& path) {
    DWORD attrs = GetFileAttributesW(toWide(path).c_str());
    return attrs != INVALID_FILE_ATTRIBUTES;
}

bool createDirectories(const std::string& path) {
    if (path.empty() || fileExists(path)) return true;
    auto pos = path.find_last_of("\\/");
    if (pos != std::string::npos && pos > 0) createDirectories(path.substr(0, pos));
    return CreateDirectoryW(toWide(path).c_str(), nullptr) || GetLastError() == ERROR_ALREADY_EXISTS;
}

std::FILE* openFileUtf8(const std::string& path, const char* mode) {
    return _wfopen(toWide(path).c_str(), toWide(mode).c_str());
}

std::string getEnv(const char* name) {
    std::wstring wname = toWide(name);
    DWORD n = GetEnvironmentVariableW(wname.c_str(), nullptr, 0);
    if (n == 0) return {};
    std::wstring value(n, L'\0');
    n = GetEnvironmentVariableW(wname.c_str(), value.data(), n);
    value.resize(n);
    return toUtf8(value);
}

std::vector<std::string> jvmLibraryCandidates(const std::string& javaHome) {
    return {
        javaHome + "\\bin\\server\\jvm.dll",
        javaHome + "\\bin\\client\\jvm.dll",
        javaHome + "\\jre\\bin\\server\\jvm.dll",
    };
}

void* findAlreadyLoadedJvm() {
    return GetModuleHandleW(L"jvm.dll");
}

namespace {
struct ThreadData {
    const std::function<void()>* fn;
};

unsigned __stdcall threadEntry(void* arg) {
    auto* data = static_cast<ThreadData*>(arg);
    (*data->fn)();
    return 0;
}
}  // namespace

void runOnNewThreadAndWait(const std::function<void()>& fn, std::size_t stackSize) {
    ThreadData data{&fn};
    auto handle = reinterpret_cast<HANDLE>(
        _beginthreadex(nullptr, static_cast<unsigned>(stackSize), &threadEntry, &data, STACK_SIZE_PARAM_IS_A_RESERVATION, nullptr));
    if (!handle) {
        fn();  // Fall back to the current thread.
        return;
    }
    WaitForSingleObject(handle, INFINITE);
    CloseHandle(handle);
}

char separator() { return '\\'; }

}  // namespace ts3jbridge::platform
