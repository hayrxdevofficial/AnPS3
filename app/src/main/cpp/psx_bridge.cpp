#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <cstdint>
#include <cstdarg>
#include <cstring>
#include <string>
#include <vector>
#include <algorithm>
#include <mutex>
#include "libretro.h"

#define LOG_TAG "AnPS3-PS1"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
void* g_core = nullptr;
bool g_loaded = false;
std::string g_system_dir, g_save_dir, g_last_error;
std::vector<uint32_t> g_pixels;
std::vector<int16_t> g_audio;
std::mutex g_audio_mutex;
std::mutex g_input_mutex;
int16_t g_gun_x = 0, g_gun_y = 0;
bool g_gun_trigger = false;
unsigned g_width = 0, g_height = 0;
enum retro_pixel_format g_pixel_format = RETRO_PIXEL_FORMAT_XRGB8888;
bool g_buttons[16] = {};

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
CORE_FN(fn_get_system_info, void, (struct retro_system_info*));
#undef CORE_FN

void core_log(enum retro_log_level, const char* fmt, ...) {
    char buffer[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buffer, sizeof(buffer), fmt, args);
    va_end(args);
    LOGI("%s", buffer);
}

void video_refresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0 || width > 2048 || height > 1024) return;
    g_width = width;
    g_height = height;
    g_pixels.resize(static_cast<size_t>(width) * height);
    const auto* bytes = static_cast<const uint8_t*>(data);
    for (unsigned y = 0; y < height; ++y) {
        const uint8_t* row = bytes + static_cast<size_t>(y) * pitch;
        for (unsigned x = 0; x < width; ++x) {
            uint32_t argb = 0xFF000000u;
            if (g_pixel_format == RETRO_PIXEL_FORMAT_XRGB8888) {
                uint32_t p;
                std::memcpy(&p, row + x * 4, sizeof(p));
                argb |= (p & 0x00FFFFFFu);
            } else if (g_pixel_format == RETRO_PIXEL_FORMAT_RGB565) {
                uint16_t p;
                std::memcpy(&p, row + x * 2, sizeof(p));
                uint32_t r = (p >> 11) & 31, g = (p >> 5) & 63, b = p & 31;
                argb |= ((r * 255 / 31) << 16) | ((g * 255 / 63) << 8) | (b * 255 / 31);
            } else {
                uint16_t p;
                std::memcpy(&p, row + x * 2, sizeof(p));
                uint32_t r = (p >> 10) & 31, g = (p >> 5) & 31, b = p & 31;
                argb |= ((r * 255 / 31) << 16) | ((g * 255 / 31) << 8) | (b * 255 / 31);
            }
            g_pixels[static_cast<size_t>(y) * width + x] = argb;
        }
    }
}

void audio_sample(int16_t left, int16_t right) {
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    constexpr size_t limit = 16384; // about 186 ms at 44.1 kHz stereo
    if (g_audio.size() + 2 > limit) {
        const size_t drop = std::min(g_audio.size(), static_cast<size_t>(2048));
        g_audio.erase(g_audio.begin(), g_audio.begin() + static_cast<ptrdiff_t>(drop - (drop % 2)));
    }
    g_audio.push_back(left);
    g_audio.push_back(right);
}
size_t audio_sample_batch(const int16_t* data, size_t frames) {
    if (!data || !frames) return 0;
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    constexpr size_t limit = 16384;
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
    if (device == RETRO_DEVICE_JOYPAD && id < 16) { std::lock_guard<std::mutex> lock(g_input_mutex); return g_buttons[id] ? 1 : 0; }
    if (device == RETRO_DEVICE_LIGHTGUN) {
        if (id == RETRO_DEVICE_ID_LIGHTGUN_SCREEN_X) return g_gun_x;
        if (id == RETRO_DEVICE_ID_LIGHTGUN_SCREEN_Y) return g_gun_y;
        if (id == RETRO_DEVICE_ID_LIGHTGUN_TRIGGER) return g_gun_trigger ? 1 : 0;
        if (id == RETRO_DEVICE_ID_LIGHTGUN_RELOAD) return 0;
        if (id == RETRO_DEVICE_ID_LIGHTGUN_IS_OFFSCREEN) return 0;
    }
    if (device == RETRO_DEVICE_ANALOG && index == RETRO_DEVICE_INDEX_ANALOG_LEFT) {
        std::lock_guard<std::mutex> lock(g_input_mutex);
        if (id == RETRO_DEVICE_ID_ANALOG_X) return static_cast<int16_t>((g_buttons[RETRO_DEVICE_ID_JOYPAD_RIGHT] ? 32767 : 0) - (g_buttons[RETRO_DEVICE_ID_JOYPAD_LEFT] ? 32767 : 0));
        if (id == RETRO_DEVICE_ID_ANALOG_Y) return static_cast<int16_t>((g_buttons[RETRO_DEVICE_ID_JOYPAD_DOWN] ? 32767 : 0) - (g_buttons[RETRO_DEVICE_ID_JOYPAD_UP] ? 32767 : 0));
    }
    return 0;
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
            if (!data) return false;
            g_pixel_format = *static_cast<enum retro_pixel_format*>(data);
            return g_pixel_format == RETRO_PIXEL_FORMAT_XRGB8888 ||
                   g_pixel_format == RETRO_PIXEL_FORMAT_RGB565 ||
                   g_pixel_format == RETRO_PIXEL_FORMAT_0RGB1555;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            if (!data) return false;
            auto* var = static_cast<struct retro_variable*>(data);
            const char* value = nullptr;
            if (!std::strcmp(var->key, "pcsx_rearmed_region")) value = "auto";
            else if (!std::strcmp(var->key, "pcsx_rearmed_bios")) value = "auto";
            else if (!std::strcmp(var->key, "pcsx_rearmed_frameskip")) value = "0";
            else if (!std::strcmp(var->key, "pcsx_rearmed_show_bios_bootlogo")) value = "disabled";
            else if (!std::strcmp(var->key, "pcsx_rearmed_neon_interlace_enable")) value = "disabled";
            else if (!std::strcmp(var->key, "pcsx_rearmed_drc")) value = "enabled";
            var->value = value;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            if (data) *static_cast<bool*>(data) = false;
            return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            if (data) static_cast<struct retro_log_callback*>(data)->log = core_log;
            return true;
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
    if (!out) LOGE("Missing core symbol: %s", name);
    return out != nullptr;
}

void close_core() {
    if (g_loaded && fn_unload_game) fn_unload_game();
    if (g_loaded && fn_deinit) fn_deinit();
    g_loaded = false;
    if (g_core) dlclose(g_core);
    g_core = nullptr;
    g_pixels.clear();
    { std::lock_guard<std::mutex> lock(g_audio_mutex); g_audio.clear(); }
    g_gun_x = g_gun_y = 0; g_gun_trigger = false;
    g_width = g_height = 0;
    { std::lock_guard<std::mutex> lock(g_input_mutex); std::memset(g_buttons, 0, sizeof(g_buttons)); }
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeLoad(JNIEnv* env, jobject, jstring core_path,
                                              jstring cue_path, jstring system_path,
                                              jstring save_path) {
    close_core();
    g_last_error.clear();
    const char* core = env->GetStringUTFChars(core_path, nullptr);
    const char* cue = env->GetStringUTFChars(cue_path, nullptr);
    const char* system = env->GetStringUTFChars(system_path, nullptr);
    const char* save = env->GetStringUTFChars(save_path, nullptr);
    g_system_dir = system ? system : "";
    g_save_dir = save ? save : "";
    g_core = dlopen(core, RTLD_NOW | RTLD_LOCAL);
    if (!g_core) {
        const char* load_error = dlerror();
        g_last_error = std::string("dlopen: ") + (load_error ? load_error : "неизвестная ошибка");
        LOGE("%s", g_last_error.c_str());
        env->ReleaseStringUTFChars(core_path, core);
        env->ReleaseStringUTFChars(cue_path, cue);
        env->ReleaseStringUTFChars(system_path, system);
        env->ReleaseStringUTFChars(save_path, save);
        return JNI_FALSE;
    }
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
        g_last_error = "В библиотеке PS1-ядра отсутствует обязательная функция libretro";
        close_core();
    } else {
        fn_set_environment(environment);
        fn_set_video_refresh(video_refresh);
        fn_set_audio_sample(audio_sample);
        fn_set_audio_sample_batch(audio_sample_batch);
        fn_set_input_poll(input_poll);
        fn_set_input_state(input_state);
        fn_init();
        struct retro_game_info game{};
        game.path = cue;
        if (fn_load_game(&game)) {
            g_loaded = true;
            LOGI("PCSX-ReARMed game loaded: %s", cue);
        } else {
            g_last_error = "PCSX-ReARMed отклонил CUE/BIN. Проверь структуру CUE, доступ к BIN и системные файлы ядра.";
            LOGE("retro_load_game rejected cue: %s", cue);
            fn_deinit();
            dlclose(g_core);
            g_core = nullptr;
        }
    }
    env->ReleaseStringUTFChars(core_path, core);
    env->ReleaseStringUTFChars(cue_path, cue);
    env->ReleaseStringUTFChars(system_path, system);
    env->ReleaseStringUTFChars(save_path, save);
    return g_loaded ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeRunFrame(JNIEnv*, jobject) {
    if (g_loaded && fn_run) fn_run();
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeGetFrame(JNIEnv* env, jobject) {
    if (g_pixels.empty()) return nullptr;
    jintArray result = env->NewIntArray(static_cast<jsize>(g_pixels.size()));
    if (result) env->SetIntArrayRegion(result, 0, static_cast<jsize>(g_pixels.size()),
                                       reinterpret_cast<const jint*>(g_pixels.data()));
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeGetWidth(JNIEnv*, jobject) { return static_cast<jint>(g_width); }

extern "C" JNIEXPORT jint JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeGetHeight(JNIEnv*, jobject) { return static_cast<jint>(g_height); }

extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeSetButton(JNIEnv*, jobject, jint id, jboolean down) {
    if (id >= 0 && id < 16) { std::lock_guard<std::mutex> lock(g_input_mutex); g_buttons[id] = down == JNI_TRUE; }
}

extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeUnload(JNIEnv*, jobject) { close_core(); }

extern "C" JNIEXPORT jstring JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeGetLastError(JNIEnv* env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeSetGun(JNIEnv*, jobject, jfloat x, jfloat y, jboolean pressed) {
    g_gun_x = static_cast<int16_t>(std::max(-32767.0f, std::min(32767.0f, x * 32767.0f)));
    g_gun_y = static_cast<int16_t>(std::max(-32767.0f, std::min(32767.0f, y * 32767.0f)));
    g_gun_trigger = pressed == JNI_TRUE;
}
extern "C" JNIEXPORT jshortArray JNICALL
Java_com_hayrxdev_anps3_PsxNative_nativeReadAudio(JNIEnv* env, jobject, jint maxSamples) {
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    const size_t count = std::min(g_audio.size(), static_cast<size_t>(std::max(0, maxSamples)));
    jshortArray result = env->NewShortArray(static_cast<jsize>(count));
    if (count && result) env->SetShortArrayRegion(result, 0, static_cast<jsize>(count), reinterpret_cast<const jshort*>(g_audio.data()));
    if (count) g_audio.erase(g_audio.begin(), g_audio.begin() + static_cast<ptrdiff_t>(count));
    return result;
}
