/*
 * 无定核心 · native 层（NDK / C）
 * 职责：
 *   1. 版本 & 架构自述（nativeVersion）
 *   2. 与 APK 的握手校验（nativeHandshake）：包名 + 签名摘要 → 32 位握手令牌
 *   3. 每日一言的选句（nativeQuote）：句子留在 C 里，界面只负责排版
 *   4. 缓动函数（ease）：给悬浮窗展开/收起动画提供 native 计算
 *
 * 说明：这里不做任何联网 / 加密通讯，只是把“核心感”落在真实 C 代码里，
 *      Java 层拿到的都是纯计算结果，方便以后替换成真正的校验逻辑。
 */

#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <stdio.h>
#include <android/log.h>

#define TAG "WudingCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

#ifndef WD_ABI_NAME
#define WD_ABI_NAME "unknown"
#endif

#if defined(__aarch64__)
#define WD_ARCH "aarch64"
#elif defined(__arm__)
#define WD_ARCH "armv7"
#elif defined(__x86_64__)
#define WD_ARCH "x86_64"
#else
#define WD_ARCH "generic"
#endif

/* 运行时盐值：换掉它，所有握手令牌都会变 */
static const uint32_t WD_SALT = 0x9E3779B9u;

/* ---- 每日一言（UTF-8，留在 native 里）---- */
static const char *kQuotes[] = {
        "无定，而后有定。",
        "先把自己立住，风才吹不散。",
        "静水无波，落子有声。",
        "不设限，才是无定的意思。",
        "把复杂留给自己，把安静留给别人。",
        "一息之间，也可定。",
        "未定之事，先做一步。",
        "窗口可收可展，心也是。",
        "无声处起风，风口处立桩。",
        "今日只做一件事，做完再谈其它。",
        "留白不是空，是给下一步让位。",
        "越稳的船，越敢走近浪。",
};
static const int kQuoteCount = (int) (sizeof(kQuotes) / sizeof(kQuotes[0]));

/* 库加载即打点，确认 native 真的跑起来了 */
__attribute__((constructor))
static void wd_on_load(void) {
    LOGI("wuding_core loaded · abi=%s · arch=%s", WD_ABI_NAME, WD_ARCH);
}

JNIEXPORT jstring JNICALL
Java_com_wuding_studio_core_WudingCore_nativeVersion(JNIEnv *env, jobject thiz) {
    (void) thiz;
    static char buf[128];
    static int ready = 0;
    if (!ready) {
        snprintf(buf, sizeof(buf), "无定核心 v1.0 · %s", WD_ARCH);
        ready = 1;
    }
    return (*env)->NewStringUTF(env, buf);
}

/*
 * 握手：包名 + 签名摘要 → 32 位令牌
 * FNV-1a 打底，再做两轮 avalanche 混合。签名摘要为 0（未签名/异常包）时返回 0。
 */
JNIEXPORT jint JNICALL
Java_com_wuding_studio_core_WudingCore_nativeHandshake(JNIEnv *env, jobject thiz,
                                                       jstring pkg, jint sig_hash) {
    (void) thiz;
    if (sig_hash == 0) {
        LOGW("handshake rejected: empty signature hash");
        return 0;
    }

    uint32_t h = 2166136261u;
    const char *pkg_c = (*env)->GetStringUTFChars(env, pkg, NULL);
    if (pkg_c != NULL) {
        const unsigned char *p = (const unsigned char *) pkg_c;
        while (*p) {
            h ^= (uint32_t) (*p++);
            h *= 16777619u;
        }
        (*env)->ReleaseStringUTFChars(env, pkg, pkg_c);
    }

    h ^= (uint32_t) sig_hash * 2654435761u;
    h ^= WD_SALT;

    /* avalanche ×2 */
    h ^= h >> 16; h *= 0x7FEB352Du;
    h ^= h >> 15; h *= 0x846CA68Bu;
    h ^= h >> 16;

    uint32_t token = h | 1u; /* 保证非 0 */
    LOGI("handshake ok · token=0x%08X", token);
    return (jint) token;
}

JNIEXPORT jstring JNICALL
Java_com_wuding_studio_core_WudingCore_nativeQuote(JNIEnv *env, jobject thiz, jint seed) {
    (void) thiz;
    uint32_t s = (uint32_t) seed;
    uint32_t idx = (s * 2654435761u) >> 24; /* 高位更散 */
    const char *q = kQuotes[idx % (uint32_t) kQuoteCount];
    return (*env)->NewStringUTF(env, q);
}

/* 平滑缓动：t∈[0,1]，smoothstep 后线性插值 */
JNIEXPORT jfloat JNICALL
Java_com_wuding_studio_core_WudingCore_nativeEase(JNIEnv *env, jobject thiz,
                                            jint from, jint to, jfloat t) {
    (void) env;
    (void) thiz;
    if (t <= 0.f) return (jfloat) from;
    if (t >= 1.f) return (jfloat) to;
    float s = t * t * (3.f - 2.f * t);
    return (jfloat) from + ((jfloat) to - (jfloat) from) * s;
}
