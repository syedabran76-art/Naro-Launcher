#include "naro_engine_jni.h"
#include <pthread.h>
#include <string.h>

#define NARO_EVENT_QUEUE_CAP 1024

static pthread_mutex_t g_queue_lock = PTHREAD_MUTEX_INITIALIZER;
static NaroInputEvent g_queue[NARO_EVENT_QUEUE_CAP];
static size_t g_head = 0;
static size_t g_tail = 0;
static size_t g_count = 0;

static JavaVM* g_vm = NULL;
static jobject g_callback_obj = NULL;
static jmethodID g_cursor_cb = NULL;

void naro_push_event(const NaroInputEvent* ev) {
    if (!ev) return;
    pthread_mutex_lock(&g_queue_lock);
    if (g_count == NARO_EVENT_QUEUE_CAP) {
        g_head = (g_head + 1) % NARO_EVENT_QUEUE_CAP;
        g_count--;
    }
    g_queue[g_tail] = *ev;
    g_tail = (g_tail + 1) % NARO_EVENT_QUEUE_CAP;
    g_count++;
    pthread_mutex_unlock(&g_queue_lock);
}

int naro_poll_input_event(NaroInputEvent* out_ev) {
    if (!out_ev) return 0;
    pthread_mutex_lock(&g_queue_lock);
    if (g_count == 0) {
        pthread_mutex_unlock(&g_queue_lock);
        return 0;
    }
    *out_ev = g_queue[g_head];
    g_head = (g_head + 1) % NARO_EVENT_QUEUE_CAP;
    g_count--;
    pthread_mutex_unlock(&g_queue_lock);
    return 1;
}

void naro_set_cursor_grabbed(int grabbed) {
    if (!g_vm || !g_callback_obj || !g_cursor_cb) return;
    JNIEnv* env = NULL;
    int attached = 0;
    if ((*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    }
    (*env)->CallVoidMethod(env, g_callback_obj, g_cursor_cb, grabbed ? JNI_TRUE : JNI_FALSE);
    if (attached) {
        (*g_vm)->DetachCurrentThread(g_vm);
    }
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeInitInputCallbacks(
    JNIEnv* env, jobject thiz) {
    (*env)->GetJavaVM(env, &g_vm);
    if (g_callback_obj != NULL) {
        (*env)->DeleteGlobalRef(env, g_callback_obj);
    }
    g_callback_obj = (*env)->NewGlobalRef(env, thiz);
    jclass cls = (*env)->GetObjectClass(env, thiz);
    g_cursor_cb = (*env)->GetMethodID(env, cls, "onCursorGrabChanged", "(Z)V");
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushKey(
    JNIEnv* env, jobject thiz, jint keycode, jint mods, jboolean pressed) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_KEY, .i1 = keycode, .i2 = (mods << 1) | (pressed ? 1 : 0)};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushChar(
    JNIEnv* env, jobject thiz, jint codepoint) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_CHAR, .i1 = codepoint};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushPointer(
    JNIEnv* env, jobject thiz, jfloat x, jfloat y) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_POINTER, .f1 = x, .f2 = y};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushLookDelta(
    JNIEnv* env, jobject thiz, jfloat dx, jfloat dy) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_LOOK_DELTA, .f1 = dx, .f2 = dy};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushMouseButton(
    JNIEnv* env, jobject thiz, jint button, jboolean pressed) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_MOUSE_BUTTON, .i1 = button, .i2 = pressed ? 1 : 0};
    naro_push_event(&ev);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativePushScroll(
    JNIEnv* env, jobject thiz, jfloat xOffset, jfloat yOffset) {
    (void)env; (void)thiz;
    NaroInputEvent ev = {.type = NARO_EVENT_SCROLL, .f1 = xOffset, .f2 = yOffset};
    naro_push_event(&ev);
}
