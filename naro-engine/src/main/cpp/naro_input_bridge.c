#include "naro_engine_jni.h"
#include <pthread.h>
#include <string.h>

#define NARO_EVENT_QUEUE_CAP 1024

static pthread_mutex_t g_queue_lock = PTHREAD_MUTEX_INITIALIZER;
static NaroInputEvent g_queue[NARO_EVENT_QUEUE_CAP];
static size_t g_head = 0;
static size_t g_tail = 0;
static size_t g_count = 0;

static pthread_mutex_t g_cb_lock = PTHREAD_MUTEX_INITIALIZER;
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

void naro_clear_input_queue(void) {
    pthread_mutex_lock(&g_queue_lock);
    g_head = 0;
    g_tail = 0;
    g_count = 0;
    pthread_mutex_unlock(&g_queue_lock);
}

void naro_set_cursor_grabbed(int grabbed) {
    pthread_mutex_lock(&g_cb_lock);
    JavaVM* vm = g_vm;
    jobject obj = g_callback_obj;
    jmethodID cb = g_cursor_cb;
    if (!vm || !obj || !cb) {
        pthread_mutex_unlock(&g_cb_lock);
        return;
    }
    JNIEnv* env = NULL;
    int attached = 0;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) {
            pthread_mutex_unlock(&g_cb_lock);
            return;
        }
        attached = 1;
    }
    (*env)->CallVoidMethod(env, obj, cb, grabbed ? JNI_TRUE : JNI_FALSE);
    if (attached) {
        (*vm)->DetachCurrentThread(vm);
    }
    pthread_mutex_unlock(&g_cb_lock);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeInitInputCallbacks(
    JNIEnv* env, jobject thiz) {
    pthread_mutex_lock(&g_cb_lock);
    (*env)->GetJavaVM(env, &g_vm);
    if (g_callback_obj != NULL) {
        (*env)->DeleteGlobalRef(env, g_callback_obj);
        g_callback_obj = NULL;
    }
    g_callback_obj = (*env)->NewGlobalRef(env, thiz);
    jclass cls = (*env)->GetObjectClass(env, thiz);
    g_cursor_cb = (*env)->GetMethodID(env, cls, "onCursorGrabChanged", "(Z)V");
    pthread_mutex_unlock(&g_cb_lock);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeShutdownInputCallbacks(
    JNIEnv* env, jobject thiz) {
    (void)thiz;
    pthread_mutex_lock(&g_cb_lock);
    if (g_callback_obj != NULL) {
        (*env)->DeleteGlobalRef(env, g_callback_obj);
        g_callback_obj = NULL;
    }
    g_cursor_cb = NULL;
    pthread_mutex_unlock(&g_cb_lock);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeClearInputQueue(
    JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    naro_clear_input_queue();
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
