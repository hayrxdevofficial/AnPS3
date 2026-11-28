#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <cstdint>
#include <cstdarg>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include <map>
#include <mutex>
#include <algorithm>
#include "libretro.h"

#define LOG_TAG "AnPS3-PS2"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
void* g_core = nullptr;
bool g_loaded = false;
bool g_initialized = false;
std::string g_system_dir, g_save_dir, g_last_error;
std::vector<int16_t> g_audio;
std::mutex g_audio_mutex;
std::mutex g_input_mutex;
bool g_buttons[16] = {};
int16_t g_axes[4] = {};
std::map<std::string, std::string> g_variables;
retro_hw_render_callback g_hw_render{};

#define CORE_FN(name, ret, args) using name##_t = ret (*) args; name##_t name = nullptr
CORE_FN(fn_set_environment, void, (retro_environment_t));
CORE_FN(fn_set_video_refresh, void, (retro_video_refresh_t));
CORE_FN(fn_set_audio_sample, void, (retro_audio_sample_t));
CORE_FN(fn_set_audio_sample_batch, void, (retro_audio_sample_batch_t));
CORE_FN(fn_set_input_poll, void, (retro_input_poll_t));
CORE_FN(fn_set_input_state, void, (retro_input_state_t));
CORE_FN(fn_init, void, (void));
CORE_FN(fn_deinit, void, (void));
CORE_FN(fn_load_game, bool, (const struct retro_game_info*));
CORE_FN(fn_unload_game, void, (void));
CORE_FN(fn_run, void, (void));
#undef CORE_FN

void core_log(enum retro_log_level, const char* fmt, ...) {
    char buffer[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buffer, sizeof(buffer), fmt, args);
    va_end(args);
    LOGI("%s", buffer);
}

void video_refresh(const void*, unsigned, unsigned, size_t) {
    // Play! renders directly into the GLES framebuffer supplied by the frontend.
}

void audio_sample(int16_t left, int16_t right) {
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    constexpr size_t limit = 32768;
    if (g_audio.size() + 2 > limit) {
        size_t drop = std::min(g_audio.size(), static_cast<size_t>(4096));
        drop -= drop % 2;
        g_audio.erase(g_audio.begin(), g_audio.begin() + static_cast<ptrdiff_t>(drop));
    }
    g_audio.push_back(left);
    g_audio.push_back(right);
}
size_t audio_sample_batch(const int16_t* data, size_t frames) {
    if (!data || !frames) return 0;
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    constexpr size_t limit = 32768;
    const size_t incoming = frames * 2;
    if (incoming >= limit) {
        g_audio.assign(data + incoming - limit, data + incoming);
        return frames;
    }
    if (g_audio.size() + incoming > limit) {
        size_t drop = g_audio.size() + incoming - limit;
        drop += drop % 2;
        g_audio.erase(g_audio.begin(), g_audio.begin() + static_cast<ptrdiff_t>(std::min(drop, g_audio.size())));
    }
    g_audio.insert(g_audio.end(), data, data + incoming);
    return frames;
}
void input_poll() {}
int16_t input_state(unsigned, unsigned device, unsigned index, unsigned id) {
    std::lock_guard<std::mutex> lock(g_input_mutex);
    if (device == RETRO_DEVICE_JOYPAD && id < 16) return g_buttons[id] ? 1 : 0;
    if (device == RETRO_DEVICE_ANALOG && index <= RETRO_DEVICE_INDEX_ANALOG_RIGHT && id <= RETRO_DEVICE_ID_ANALOG_Y) {
        const unsigned axis = index * 2 + id;
        if (axis < 4 && g_axes[axis] != 0) return g_axes[axis];
        if (id == RETRO_DEVICE_ID_ANALOG_X) {
            return static_cast<int16_t>((g_buttons[RETRO_DEVICE_ID_JOYPAD_RIGHT] ? 32767 : 0) -
                                        (g_buttons[RETRO_DEVICE_ID_JOYPAD_LEFT] ? 32767 : 0));
        }
        return static_cast<int16_t>((g_buttons[RETRO_DEVICE_ID_JOYPAD_DOWN] ? 32767 : 0) -
                                    (g_buttons[RETRO_DEVICE_ID_JOYPAD_UP] ? 32767 : 0));
    }
    return 0;
}

retro_proc_address_t get_proc_address(const char* name) {
    return reinterpret_cast<retro_proc_address_t>(eglGetProcAddress(name));
}
uintptr_t get_current_framebuffer() {
    GLint framebuffer = 0;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &framebuffer);
    return static_cast<uintptr_t>(framebuffer);
}

bool environment(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            if (data) *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            if (data) *static_cast<const char**>(data) = g_system_dir.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            if (data) *static_cast<const char**>(data) = g_save_dir.c_str();
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
            return data && (*static_cast<enum retro_pixel_format*>(data) == RETRO_PIXEL_FORMAT_XRGB8888);
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            if (!data) return false;
            auto* var = static_cast<struct retro_variable*>(data);
            auto it = g_variables.find(var->key ? var->key : "");
            var->value = it == g_variables.end() ? nullptr : it->second.c_str();
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            if (data) *static_cast<bool*>(data) = false;
            return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES: {
            if (!data) return false;
            auto* vars = static_cast<const struct retro_variable*>(data);
            for (size_t i = 0; vars[i].key && vars[i].value; ++i) {
                if (!g_variables.count(vars[i].key)) {
                    const char* separator = std::strchr(vars[i].value, ';');
                    const char* value = separator ? separator + 1 : vars[i].value;
                    while (*value == ' ') ++value;
                    const char* end = std::strchr(value, '|');
                    g_variables[vars[i].key] = end ? std::string(value, end) : std::string(value);
                }
            }
            return true;
        }
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            if (data) static_cast<struct retro_log_callback*>(data)->log = core_log;
            return true;
        case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:
            return true;
        case RETRO_ENVIRONMENT_SET_HW_RENDER: {
            if (!data) return false;
            auto* requested = static_cast<struct retro_hw_render_callback*>(data);
            requested->get_current_framebuffer = get_current_framebuffer;
            requested->get_proc_address = get_proc_address;
            g_hw_render = *requested;
            if (requested->context_type != RETRO_HW_CONTEXT_OPENGLES3) {
                g_last_error = "Ядро Play! запросило неподдерживаемый тип OpenGL-контекста.";
                return false;
            }
            if (requested->context_reset) requested->context_reset();
            return true;
        }
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
        case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
        case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
            return true;
        default:
            return false;
    }
}

template <typename T>
bool load_symbol(T& out, const char* name) {
    out = reinterpret_cast<T>(dlsym(g_core, name));
    if (!out) LOGE("Missing PS2 core symbol: %s", name);
    return out != nullptr;
}
void close_core() {
    if (g_loaded && fn_unload_game) fn_unload_game();
    if (g_hw_render.context_destroy) g_hw_render.context_destroy();
    if (g_initialized && fn_deinit) fn_deinit();
    g_loaded = false;
    g_initialized = false;
    if (g_core) dlclose(g_core);
    g_core = nullptr;
    fn_set_environment = nullptr; fn_set_video_refresh = nullptr; fn_set_audio_sample = nullptr;
    fn_set_audio_sample_batch = nullptr; fn_set_input_poll = nullptr; fn_set_input_state = nullptr;
    fn_init = nullptr; fn_deinit = nullptr; fn_load_game = nullptr; fn_unload_game = nullptr; fn_run = nullptr;
    g_hw_render = {};
    { std::lock_guard<std::mutex> lock(g_audio_mutex); g_audio.clear(); }
    { std::lock_guard<std::mutex> lock(g_input_mutex); std::memset(g_buttons, 0, sizeof(g_buttons)); std::memset(g_axes, 0, sizeof(g_axes)); }
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeLoad(JNIEnv* env, jobject, jstring core_path,
                                              jstring game_path, jstring system_path,
                                              jstring save_path) {
    close_core();
    g_last_error.clear();
    const char* core = env->GetStringUTFChars(core_path, nullptr);
    const char* game = env->GetStringUTFChars(game_path, nullptr);
    const char* system = env->GetStringUTFChars(system_path, nullptr);
    const char* save = env->GetStringUTFChars(save_path, nullptr);
    g_system_dir = system ? system : "";
    g_save_dir = save ? save : "";
    setenv("EXTERNAL_STORAGE", g_system_dir.c_str(), 1);
    g_variables["play_res_multi"] = "1x";
    g_variables["play_presentation_mode"] = "Fit Screen";
    g_variables["play_bilinear_filtering"] = "false";
    g_core = dlopen(core, RTLD_NOW | RTLD_LOCAL);
    if (!g_core) {
        const char* load_error = dlerror();
        g_last_error = std::string("Не удалось открыть PS2-ядро: ") + (load_error ? load_error : "unknown");
    } else {
        bool ok =
            load_symbol(fn_set_environment, "retro_set_environment") &&
            load_symbol(fn_set_video_refresh, "retro_set_video_refresh") &&
            load_symbol(fn_set_audio_sample, "retro_set_audio_sample") &&
            load_symbol(fn_set_audio_sample_batch, "retro_set_audio_sample_batch") &&
            load_symbol(fn_set_input_poll, "retro_set_input_poll") &&
            load_symbol(fn_set_input_state, "retro_set_input_state") &&
            load_symbol(fn_init, "retro_init") &&
            load_symbol(fn_deinit, "retro_deinit") &&
            load_symbol(fn_load_game, "retro_load_game") &&
            load_symbol(fn_unload_game, "retro_unload_game") &&
            load_symbol(fn_run, "retro_run");
        if (!ok) {
            g_last_error = "В PS2-ядре Play! отсутствует обязательная функция Libretro.";
        } else {
            fn_set_environment(environment);
            fn_set_video_refresh(video_refresh);
            fn_set_audio_sample(audio_sample);
            fn_set_audio_sample_batch(audio_sample_batch);
            fn_set_input_poll(input_poll);
            fn_set_input_state(input_state);
            fn_init();
            g_initialized = true;
            struct retro_game_info info{};
            info.path = game;
            if (fn_load_game(&info)) {
                g_loaded = true;
                LOGI("Play! PS2 game loaded: %s", game);
            } else if (g_last_error.empty()) {
                g_last_error = "Play! не смог открыть образ PS2. Проверь ISO/CHD/CSO/CUE/ELF/ISZ.";
            }
        }
    }
    if (!g_loaded) close_core();
    env->ReleaseStringUTFChars(core_path, core);
    env->ReleaseStringUTFChars(game_path, game);
    env->ReleaseStringUTFChars(system_path, system);
    env->ReleaseStringUTFChars(save_path, save);
    return g_loaded ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeRunFrame(JNIEnv*, jobject) {
    if (g_loaded && fn_run) fn_run();
}
extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeSetButton(JNIEnv*, jobject, jint id, jboolean down) {
    if (id >= 0 && id < 16) {
        std::lock_guard<std::mutex> lock(g_input_mutex);
        g_buttons[id] = down == JNI_TRUE;
    }
}
extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeSetAxis(JNIEnv*, jobject, jint axis, jshort value) {
    if (axis >= 0 && axis < 4) {
        std::lock_guard<std::mutex> lock(g_input_mutex);
        g_axes[axis] = value;
    }
}
extern "C" JNIEXPORT jshortArray JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeReadAudio(JNIEnv* env, jobject, jint maxSamples) {
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    const size_t count = std::min(g_audio.size(), static_cast<size_t>(std::max(0, maxSamples)));
    jshortArray result = env->NewShortArray(static_cast<jsize>(count));
    if (count && result) env->SetShortArrayRegion(result, 0, static_cast<jsize>(count), reinterpret_cast<const jshort*>(g_audio.data()));
    if (count) g_audio.erase(g_audio.begin(), g_audio.begin() + static_cast<ptrdiff_t>(count));
    return result;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeGetLastError(JNIEnv* env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}
extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeContextReset(JNIEnv*, jobject) {
    if (g_loaded && g_hw_render.context_reset) g_hw_render.context_reset();
}
extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_Ps2Native_nativeUnload(JNIEnv*, jobject) {
    close_core();
}
