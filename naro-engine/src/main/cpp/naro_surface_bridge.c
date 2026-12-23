#include "naro_engine_jni.h"
#include <android/native_window_jni.h>
#include <pthread.h>

static pthread_mutex_t g_surface_lock = PTHREAD_MUTEX_INITIALIZER;
static ANativeWindow* g_window = NULL;
static int32_t g_width = 0;
static int32_t g_height = 0;
static uint64_t g_surface_generation = 0;
static int g_audio_paused = 0;

ANativeWindow* naro_get_native_window(void) {
    pthread_mutex_lock(&g_surface_lock);
    ANativeWindow* w = g_window;
    if (w != NULL) {
        ANativeWindow_acquire(w);
    }
    pthread_mutex_unlock(&g_surface_lock);
    return w;
}

uint64_t naro_get_surface_generation(void) {
    pthread_mutex_lock(&g_surface_lock);
    uint64_t gen = g_surface_generation;
    pthread_mutex_unlock(&g_surface_lock);
    return gen;
}

void naro_get_window_size(int32_t* out_width, int32_t* out_height) {
    pthread_mutex_lock(&g_surface_lock);
    if (out_width) *out_width = g_width;
    if (out_height) *out_height = g_height;
    pthread_mutex_unlock(&g_surface_lock);
}

void naro_set_audio_paused(int paused) {
    pthread_mutex_lock(&g_surface_lock);
    g_audio_paused = paused ? 1 : 0;
    pthread_mutex_unlock(&g_surface_lock);
}

int naro_is_audio_paused(void) {
    pthread_mutex_lock(&g_surface_lock);
    int p = g_audio_paused;
    pthread_mutex_unlock(&g_surface_lock);
    return p;
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeAttachSurface(
    JNIEnv* env, jobject thiz, jobject surface, jint width, jint height) {
    (void)thiz;
    pthread_mutex_lock(&g_surface_lock);
    if (g_window != NULL) {
        ANativeWindow_release(g_window);
        g_window = NULL;
    }
    if (surface != NULL) {
        g_window = ANativeWindow_fromSurface(env, surface);
    }
    g_width = width;
    g_height = height;
    g_surface_generation++;
    pthread_mutex_unlock(&g_surface_lock);

    NaroInputEvent ev = {.type = NARO_EVENT_WINDOW_SIZE, .i1 = width, .i2 = height};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeResizeSurface(
    JNIEnv* env, jobject thiz, jint width, jint height) {
    (void)env;
    (void)thiz;
    pthread_mutex_lock(&g_surface_lock);
    g_width = width;
    g_height = height;
    pthread_mutex_unlock(&g_surface_lock);

    NaroInputEvent ev = {.type = NARO_EVENT_WINDOW_SIZE, .i1 = width, .i2 = height};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeDetachSurface(
    JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    pthread_mutex_lock(&g_surface_lock);
    if (g_window != NULL) {
        ANativeWindow_release(g_window);
        g_window = NULL;
    }
    g_surface_generation++;
    pthread_mutex_unlock(&g_surface_lock);
}

JNIEXPORT jlong JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeGetSurfaceGeneration(
    JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jlong)naro_get_surface_generation();
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeSetAudioPaused(
    JNIEnv* env, jobject thiz, jboolean paused) {
    (void)env;
    (void)thiz;
    naro_set_audio_paused(paused ? 1 : 0);
}
