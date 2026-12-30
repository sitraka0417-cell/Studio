// Retour direct (monitoring) ho an'ny Gasy Studio: micro -> casque amin'ny AAudio low-latency.
#include <jni.h>
#include <aaudio/AAudio.h>
#include <android/log.h>
#include <atomic>
#include <cstdint>
#include <cstring>

#define TAG "GasyRetour"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

namespace {

AAudioStream* gIn = nullptr;
AAudioStream* gOut = nullptr;
std::atomic<bool> gOn{false};
std::atomic<float> gGain{0.6f};

constexpr uint32_t kFifo = 8192;  // frames (mono), power of 2
int16_t gFifo[kFifo];
uint32_t gW = 0, gR = 0;
bool gPrimed = false;
int32_t gFill = 0;

AAudioStreamBuilder* newBuilder(aaudio_direction_t dir, bool exclusive, int32_t deviceId, int32_t rate, int32_t channels) {
    AAudioStreamBuilder* b = nullptr;
    if (AAudio_createStreamBuilder(&b) != AAUDIO_OK || b == nullptr) return nullptr;
    AAudioStreamBuilder_setDirection(b, dir);
    AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(b, exclusive ? AAUDIO_SHARING_MODE_EXCLUSIVE : AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(b, channels);
    if (deviceId > 0) AAudioStreamBuilder_setDeviceId(b, deviceId);
    if (rate > 0) AAudioStreamBuilder_setSampleRate(b, rate);
    return b;
}

aaudio_data_callback_result_t outCallback(AAudioStream*, void*, void* data, int32_t n) {
    int16_t* out = static_cast<int16_t*>(data);
    AAudioStream* in = gIn;
    int16_t tmp[512];
    if (in != nullptr) {
        for (int guard = 0; guard < 16; guard++) {
            int32_t r = AAudioStream_read(in, tmp, 512, 0);
            if (r <= 0) break;
            for (int32_t i = 0; i < r; i++) gFifo[(gW++) & (kFifo - 1)] = tmp[i];
            if (r < 512) break;
        }
    }
    uint32_t avail = gW - gR;
    if (!gOn.load(std::memory_order_relaxed)) {
        gR = gW;
        gPrimed = false;
        std::memset(out, 0, sizeof(int16_t) * 2 * static_cast<size_t>(n));
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    // raha be loatra ny fanangonana, esory ny taloha (tazomy ambany ny latence)
    uint32_t cap = static_cast<uint32_t>(n) * 3 + static_cast<uint32_t>(gFill);
    if (avail > cap) {
        gR = gW - (static_cast<uint32_t>(n) + static_cast<uint32_t>(gFill));
        avail = gW - gR;
    }
    if (!gPrimed) {
        if (avail >= static_cast<uint32_t>(n) + static_cast<uint32_t>(gFill)) gPrimed = true;
    }
    if (!gPrimed) {
        std::memset(out, 0, sizeof(int16_t) * 2 * static_cast<size_t>(n));
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    float g = gGain.load(std::memory_order_relaxed);
    uint32_t have = avail < static_cast<uint32_t>(n) ? avail : static_cast<uint32_t>(n);
    for (uint32_t i = 0; i < have; i++) {
        float v = static_cast<float>(gFifo[(gR + i) & (kFifo - 1)]) * g;
        if (v > 32767.f) v = 32767.f;
        if (v < -32768.f) v = -32768.f;
        int16_t s = static_cast<int16_t>(v);
        out[2 * i] = s;
        out[2 * i + 1] = s;
    }
    gR += have;
    if (have < static_cast<uint32_t>(n)) {
        // underrun: fenoy ny silence ary ampitomboy ny buffer kely (anti-claquement)
        std::memset(out + 2 * have, 0, sizeof(int16_t) * 2 * (static_cast<size_t>(n) - have));
        gPrimed = false;
        gFill += 24;
        int32_t maxFill = n * 2;
        if (gFill > maxFill) gFill = maxFill;
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void stopAll() {
    if (gOut != nullptr) {
        AAudioStream_requestStop(gOut);
        AAudioStream_close(gOut);
        gOut = nullptr;
    }
    if (gIn != nullptr) {
        AAudioStream_requestStop(gIn);
        AAudioStream_close(gIn);
        gIn = nullptr;
    }
}

AAudioStream* openInput(int32_t deviceId, int32_t preset) {
    // andrana 1: exclusive + preset, 2: shared + preset, 3: shared tsy misy preset
    for (int attempt = 0; attempt < 3; attempt++) {
        AAudioStreamBuilder* b = newBuilder(AAUDIO_DIRECTION_INPUT, attempt == 0, deviceId, 0, 1);
        if (b == nullptr) return nullptr;
        if (attempt < 2 && preset > 0) AAudioStreamBuilder_setInputPreset(b, static_cast<aaudio_input_preset_t>(preset));
        AAudioStream* s = nullptr;
        aaudio_result_t r = AAudioStreamBuilder_openStream(b, &s);
        AAudioStreamBuilder_delete(b);
        if (r == AAUDIO_OK && s != nullptr) return s;
    }
    return nullptr;
}

AAudioStream* openOutput(int32_t deviceId, int32_t rate) {
    for (int attempt = 0; attempt < 2; attempt++) {
        AAudioStreamBuilder* b = newBuilder(AAUDIO_DIRECTION_OUTPUT, attempt == 0, deviceId, rate, 2);
        if (b == nullptr) return nullptr;
        AAudioStreamBuilder_setDataCallback(b, outCallback, nullptr);
        AAudioStream* s = nullptr;
        aaudio_result_t r = AAudioStreamBuilder_openStream(b, &s);
        AAudioStreamBuilder_delete(b);
        if (r == AAUDIO_OK && s != nullptr) return s;
    }
    return nullptr;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_mg_studio_Retour_nStart(JNIEnv*, jclass, jint inId, jint outId, jint source) {
    stopAll();
    gW = gR = 0;
    gPrimed = false;
    gFill = 0;
    gIn = openInput(inId, source);
    if (gIn == nullptr) return -1;
    int32_t rate = AAudioStream_getSampleRate(gIn);
    gOut = openOutput(outId, rate);
    if (gOut == nullptr) {
        stopAll();
        return -2;
    }
    if (AAudioStream_getSampleRate(gOut) != rate) {
        stopAll();
        return -3;
    }
    int32_t burst = AAudioStream_getFramesPerBurst(gOut);
    if (burst > 0) AAudioStream_setBufferSizeInFrames(gOut, burst * 2);
    if (AAudioStream_requestStart(gIn) != AAUDIO_OK) {
        stopAll();
        return -4;
    }
    // esory ny feo efa tafangona
    int16_t tmp[512];
    while (AAudioStream_read(gIn, tmp, 512, 0) > 0) { }
    if (AAudioStream_requestStart(gOut) != AAUDIO_OK) {
        stopAll();
        return -5;
    }
    int32_t outBuf = AAudioStream_getBufferSizeInFrames(gOut);
    int32_t inBurst = AAudioStream_getFramesPerBurst(gIn);
    int32_t est = rate > 0 ? static_cast<int32_t>((static_cast<int64_t>(outBuf) + 2 * inBurst) * 1000 / rate) : 0;
    if (est < 0) est = 0;
    if (est > 5000) est = 5000;
    int flags = 0;
    if (AAudioStream_getPerformanceMode(gIn) == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY) flags |= 1;
    if (AAudioStream_getPerformanceMode(gOut) == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY) flags |= 2;
    LOGI("retour: rate=%d outBuf=%d inBurst=%d flags=%d", rate, outBuf, inBurst, flags);
    return (est << 2) | flags;
}

extern "C" JNIEXPORT void JNICALL
Java_mg_studio_Retour_nStop(JNIEnv*, jclass) {
    stopAll();
}

extern "C" JNIEXPORT void JNICALL
Java_mg_studio_Retour_nSet(JNIEnv*, jclass, jboolean on, jfloat gain) {
    gGain.store(gain, std::memory_order_relaxed);
    gOn.store(on == JNI_TRUE, std::memory_order_relaxed);
}
