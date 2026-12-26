#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <sys/stat.h>

#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

#if RAWLOOM_HAS_LIBRAW
#include "libraw/libraw.h"
#endif

#define LOG_TAG "RawloomJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

bool readAllFromFd(int fd, std::vector<uint8_t>& outBuffer) {
    if (fd < 0) return false;
    int dupFd = dup(fd);
    if (dupFd < 0) return false;

    lseek(dupFd, 0, SEEK_SET);

    struct stat st {};
    if (fstat(dupFd, &st) == 0 && st.st_size > 0) {
        outBuffer.reserve(static_cast<size_t>(st.st_size));
    }

    uint8_t chunk[65536];
    while (true) {
        ssize_t n = read(dupFd, chunk, sizeof(chunk));
        if (n > 0) {
            outBuffer.insert(outBuffer.end(), chunk, chunk + n);
        } else if (n == 0) {
            break;
        } else {
            close(dupFd);
            return false;
        }
    }
    close(dupFd);
    return !outBuffer.empty();
}

// Convert IEEE 754 float32 to IEEE 754 binary16 (GL_HALF_FLOAT) for GL_RGBA16F upload.
uint16_t floatToHalf(float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));

    uint32_t sign = (bits >> 16) & 0x8000u;
    int32_t exp = static_cast<int32_t>((bits >> 23) & 0xFFu) - 127 + 15;
    uint32_t mant = bits & 0x007FFFFFu;

    if (exp <= 0) {
        if (exp < -10) return static_cast<uint16_t>(sign);
        mant |= 0x00800000u;
        uint32_t shift = static_cast<uint32_t>(14 - exp);
        return static_cast<uint16_t>(sign | (mant >> shift));
    }
    if (exp >= 31) {
        return static_cast<uint16_t>(sign | 0x7C00u);
    }
    return static_cast<uint16_t>(sign | (static_cast<uint32_t>(exp) << 10) | (mant >> 13));
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_devalexbyte_rawloom_raw_NativeRawBridge_isLibRawEnabled(JNIEnv*, jobject) {
#if RAWLOOM_HAS_LIBRAW
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_devalexbyte_rawloom_raw_NativeRawBridge_getLibRawVersion(JNIEnv* env, jobject) {
#if RAWLOOM_HAS_LIBRAW
    return env->NewStringUTF(LibRaw::version());
#else
    return env->NewStringUTF("disabled (fallback mode)");
#endif
}

JNIEXPORT jobject JNICALL
Java_com_devalexbyte_rawloom_raw_NativeRawBridge_decodeRawFd(
        JNIEnv* env,
        jobject,
        jint fd,
        jboolean halfSize) {
#if !RAWLOOM_HAS_LIBRAW
    (void)fd;
    (void)halfSize;
    return nullptr;
#else
    std::vector<uint8_t> rawBytes;
    if (!readAllFromFd(fd, rawBytes)) {
        LOGE("Failed to read RAW bytes from fd=%d", fd);
        return nullptr;
    }

    auto processor = std::make_unique<LibRaw>();
    int ret = processor->open_buffer(rawBytes.data(), rawBytes.size());
    if (ret != LIBRAW_SUCCESS) {
        LOGE("LibRaw::open_buffer failed: %s", libraw_strerror(ret));
        return nullptr;
    }

    auto& params = processor->imgdata.params;
    params.use_camera_wb = 1;
    params.output_bps = 16;
    params.output_color = 1;        // sRGB primaries
    params.no_auto_bright = 1;      // Preserve RAW highlight headroom
    params.highlight = 2;           // Blend highlight recovery
    params.half_size = halfSize ? 1 : 0;
    params.user_qual = halfSize ? 0 : 3; // AHD demosaic for full-res export

    ret = processor->unpack();
    // Free compressed file buffer immediately after unpack to cut peak RAM usage in half.
    std::vector<uint8_t>().swap(rawBytes);

    if (ret != LIBRAW_SUCCESS) {
        LOGE("LibRaw::unpack failed: %s", libraw_strerror(ret));
        return nullptr;
    }

    ret = processor->dcraw_process();
    if (ret != LIBRAW_SUCCESS) {
        LOGE("LibRaw::dcraw_process failed: %s", libraw_strerror(ret));
        return nullptr;
    }

    int memErr = 0;
    libraw_processed_image_t* img = processor->dcraw_make_mem_image(&memErr);
    if (!img || memErr != LIBRAW_SUCCESS || img->type != LIBRAW_IMAGE_BITMAP) {
        LOGE("LibRaw::dcraw_make_mem_image failed: %d", memErr);
        if (img) LibRaw::dcraw_clear_mem(img);
        return nullptr;
    }

    const int width = img->width;
    const int height = img->height;
    const int colors = img->colors;
    const size_t pixelCount = static_cast<size_t>(width) * static_cast<size_t>(height);

    std::vector<int16_t> rgba16f(pixelCount * 4);
    const uint16_t oneHalf = floatToHalf(1.0f);
    const auto* src16 = reinterpret_cast<const uint16_t*>(img->data);
    constexpr float inv65535 = 1.0f / 65535.0f;

    for (size_t i = 0; i < pixelCount; ++i) {
        const size_t srcIdx = i * static_cast<size_t>(colors);
        const size_t dstIdx = i * 4;
        const float r = src16[srcIdx] * inv65535;
        const float g = (colors >= 2 ? src16[srcIdx + 1] : src16[srcIdx]) * inv65535;
        const float b = (colors >= 3 ? src16[srcIdx + 2] : src16[srcIdx]) * inv65535;

        rgba16f[dstIdx + 0] = static_cast<int16_t>(floatToHalf(r));
        rgba16f[dstIdx + 1] = static_cast<int16_t>(floatToHalf(g));
        rgba16f[dstIdx + 2] = static_cast<int16_t>(floatToHalf(b));
        rgba16f[dstIdx + 3] = static_cast<int16_t>(oneHalf);
    }

    const auto& idata = processor->imgdata.idata;
    const auto& other = processor->imgdata.other;
    std::string makeStr(idata.make);
    std::string modelStr(idata.model);

    LibRaw::dcraw_clear_mem(img);
    processor->recycle();

    jshortArray pixelArray = env->NewShortArray(static_cast<jsize>(rgba16f.size()));
    if (!pixelArray) return nullptr;
    env->SetShortArrayRegion(
            pixelArray,
            0,
            static_cast<jsize>(rgba16f.size()),
            rgba16f.data());
    std::vector<int16_t>().swap(rgba16f);

    jclass resultClass = env->FindClass("com/devalexbyte/rawloom/raw/NativeRawResult");
    if (!resultClass) {
        env->DeleteLocalRef(pixelArray);
        return nullptr;
    }

    jmethodID ctor = env->GetMethodID(
            resultClass,
            "<init>",
            "(II[SLjava/lang/String;Ljava/lang/String;FFFF)V");
    if (!ctor) {
        env->DeleteLocalRef(resultClass);
        env->DeleteLocalRef(pixelArray);
        return nullptr;
    }

    jstring jMake = env->NewStringUTF(makeStr.c_str());
    jstring jModel = env->NewStringUTF(modelStr.c_str());

    jobject resultObj = env->NewObject(
            resultClass,
            ctor,
            width,
            height,
            pixelArray,
            jMake,
            jModel,
            other.iso_speed,
            other.shutter,
            other.aperture,
            other.focal_len);

    env->DeleteLocalRef(jMake);
    env->DeleteLocalRef(jModel);
    env->DeleteLocalRef(pixelArray);
    env->DeleteLocalRef(resultClass);

    LOGI("Decoded RAW %dx%d (%s %s) halfSize=%d", width, height, makeStr.c_str(), modelStr.c_str(), halfSize);
    return resultObj;
#endif
}

JNIEXPORT jbyteArray JNICALL
Java_com_devalexbyte_rawloom_raw_NativeRawBridge_extractThumbnailFd(
        JNIEnv* env,
        jobject,
        jint fd) {
#if !RAWLOOM_HAS_LIBRAW
    (void)fd;
    return nullptr;
#else
    std::vector<uint8_t> rawBytes;
    if (!readAllFromFd(fd, rawBytes)) return nullptr;

    auto processor = std::make_unique<LibRaw>();
    if (processor->open_buffer(rawBytes.data(), rawBytes.size()) != LIBRAW_SUCCESS) {
        return nullptr;
    }
    if (processor->unpack_thumb() != LIBRAW_SUCCESS) {
        return nullptr;
    }
    std::vector<uint8_t>().swap(rawBytes);

    int err = 0;
    libraw_processed_image_t* thumb = processor->dcraw_make_mem_thumb(&err);
    if (!thumb || err != LIBRAW_SUCCESS || thumb->type != LIBRAW_IMAGE_JPEG) {
        if (thumb) LibRaw::dcraw_clear_mem(thumb);
        return nullptr;
    }

    jbyteArray out = env->NewByteArray(static_cast<jsize>(thumb->data_size));
    if (out) {
        env->SetByteArrayRegion(
                out,
                0,
                static_cast<jsize>(thumb->data_size),
                reinterpret_cast<const jbyte*>(thumb->data));
    }
    LibRaw::dcraw_clear_mem(thumb);
    return out;
#endif
}

} // extern "C"
