#include "naro_engine_jni.h"
#include <android/log.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define LOG_TAG "NaroEngineGLFW"

static pthread_mutex_t g_glfw_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_input_ready = 0;
static int g_pumping = 0;
static double g_cursor_x = 0.0;
static double g_cursor_y = 0.0;
static long g_showing_window = 0L;

/* Native callback function pointers registered by LWJGL3 */
typedef void (*GlfwKeyFun)(long window, int key, int scancode, int action, int mods);
typedef void (*GlfwCharFun)(long window, unsigned int codepoint);
typedef void (*GlfwCharModsFun)(long window, unsigned int codepoint, int mods);
typedef void (*GlfwCursorPosFun)(long window, double xpos, double ypos);
typedef void (*GlfwCursorEnterFun)(long window, int entered);
typedef void (*GlfwMouseBtnFun)(long window, int button, int action, int mods);
typedef void (*GlfwScrollFun)(long window, double xoffset, double yoffset);

static GlfwKeyFun g_key_cb = NULL;
static GlfwCharFun g_char_cb = NULL;
static GlfwCharModsFun g_charmods_cb = NULL;
static GlfwCursorPosFun g_cursor_cb = NULL;
static GlfwCursorEnterFun g_enter_cb = NULL;
static GlfwMouseBtnFun g_mouse_cb = NULL;
static GlfwScrollFun g_scroll_cb = NULL;

static uint8_t g_gamepad_buttons[15] = {0};
static float g_gamepad_axes[6] = {0.0f};
static char* g_clipboard_text = NULL;

/* ---- C Function-Pointer ABI used by Android LWJGL3 org.lwjgl.glfw.GLFW$Functions ---- */

int pojavInit(void) {
    return naro_egl_init();
}

void* pojavCreateContext(void* share) {
    return naro_egl_create_context(share);
}

void* pojavGetCurrentContext(void) {
    return naro_egl_get_current_context();
}

void pojavMakeCurrent(void* context) {
    naro_egl_make_current(context);
}

void pojavTerminate(void) {
    naro_egl_terminate();
}

void pojavSetWindowHint(int hint, int value) {
    (void)hint;
    (void)value;
}

void pojavSwapBuffers(void) {
    naro_egl_swap_buffers();
}

void pojavSwapInterval(int interval) {
    naro_egl_swap_interval(interval);
}

void pojavStartPumping(void) {
    pthread_mutex_lock(&g_glfw_lock);
    g_pumping = 1;
    pthread_mutex_unlock(&g_glfw_lock);
}

void pojavStopPumping(void) {
    pthread_mutex_lock(&g_glfw_lock);
    g_pumping = 0;
    pthread_mutex_unlock(&g_glfw_lock);
}

void pojavPumpEvents(void* window_ptr) {
    long win = (long)(uintptr_t)window_ptr;
    NaroInputEvent ev;
    while (naro_poll_input_event(&ev)) {
        switch (ev.type) {
            case NARO_EVENT_KEY: {
                int key = ev.i1;
                int pressed = ev.i2 & 1;
                int mods = ev.i2 >> 1;
                if (g_key_cb) g_key_cb(win, key, 0, pressed ? 1 : 0, mods);
                break;
            }
            case NARO_EVENT_CHAR: {
                unsigned int cp = (unsigned int)ev.i1;
                if (g_char_cb) g_char_cb(win, cp);
                if (g_charmods_cb) g_charmods_cb(win, cp, 0);
                break;
            }
            case NARO_EVENT_POINTER: {
                pthread_mutex_lock(&g_glfw_lock);
                g_cursor_x = (double)ev.f1;
                g_cursor_y = (double)ev.f2;
                double x = g_cursor_x, y = g_cursor_y;
                pthread_mutex_unlock(&g_glfw_lock);
                if (g_cursor_cb) g_cursor_cb(win, x, y);
                break;
            }
            case NARO_EVENT_LOOK_DELTA: {
                pthread_mutex_lock(&g_glfw_lock);
                g_cursor_x += (double)ev.f1;
                g_cursor_y += (double)ev.f2;
                double x = g_cursor_x, y = g_cursor_y;
                pthread_mutex_unlock(&g_glfw_lock);
                if (g_cursor_cb) g_cursor_cb(win, x, y);
                break;
            }
            case NARO_EVENT_MOUSE_BUTTON: {
                if (g_mouse_cb) g_mouse_cb(win, ev.i1, ev.i2 ? 1 : 0, 0);
                break;
            }
            case NARO_EVENT_SCROLL: {
                if (g_scroll_cb) g_scroll_cb(win, (double)ev.f1, (double)ev.f2);
                break;
            }
            default:
                break;
        }
    }
}

/* ---- JNI methods for org.lwjgl.glfw.GLFW ---- */

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nativeInitializeGLFWNativeBridge(JNIEnv* env, jclass cls) {
    (void)env;
    (void)cls;
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "NARO GLFW native bridge initialized");
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetKeyCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_key_cb;
    g_key_cb = (GlfwKeyFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetCharCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_char_cb;
    g_char_cb = (GlfwCharFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetCharModsCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_charmods_cb;
    g_charmods_cb = (GlfwCharModsFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetCursorPosCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_cursor_cb;
    g_cursor_cb = (GlfwCursorPosFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetCursorEnterCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_enter_cb;
    g_enter_cb = (GlfwCursorEnterFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetMouseButtonCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_mouse_cb;
    g_mouse_cb = (GlfwMouseBtnFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetScrollCallback(JNIEnv* env, jclass cls, jlong window, jlong cb) {
    (void)env; (void)cls; (void)window;
    jlong prev = (jlong)(uintptr_t)g_scroll_cb;
    g_scroll_cb = (GlfwScrollFun)(uintptr_t)cb;
    return prev;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetShowingWindow(JNIEnv* env, jclass cls, jlong window) {
    (void)env; (void)cls;
    pthread_mutex_lock(&g_glfw_lock);
    g_showing_window = (long)window;
    pthread_mutex_unlock(&g_glfw_lock);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_glfw_GLFW_internalGetGamepadDataPointer(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
    return (jlong)(uintptr_t)g_gamepad_buttons;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwGetCursorPos(JNIEnv* env, jclass cls, jlong window, jobject xpos, jobject ypos) {
    (void)cls; (void)window;
    pthread_mutex_lock(&g_glfw_lock);
    double x = g_cursor_x, y = g_cursor_y;
    pthread_mutex_unlock(&g_glfw_lock);
    if (xpos) {
        double* px = (double*)(*env)->GetDirectBufferAddress(env, xpos);
        if (px) *px = x;
    }
    if (ypos) {
        double* py = (double*)(*env)->GetDirectBufferAddress(env, ypos);
        if (py) *py = y;
    }
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwGetCursorPosA(JNIEnv* env, jclass cls, jlong window, jdoubleArray xpos, jdoubleArray ypos) {
    (void)cls; (void)window;
    pthread_mutex_lock(&g_glfw_lock);
    double x = g_cursor_x, y = g_cursor_y;
    pthread_mutex_unlock(&g_glfw_lock);
    if (xpos) (*env)->SetDoubleArrayRegion(env, xpos, 0, 1, &x);
    if (ypos) (*env)->SetDoubleArrayRegion(env, ypos, 0, 1, &y);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_glfwSetCursorPos(JNIEnv* env, jclass cls, jlong window, jdouble xpos, jdouble ypos) {
    (void)env; (void)cls; (void)window;
    pthread_mutex_lock(&g_glfw_lock);
    g_cursor_x = xpos;
    g_cursor_y = ypos;
    pthread_mutex_unlock(&g_glfw_lock);
}

/* ---- JNI methods for org.lwjgl.glfw.CallbackBridge ---- */

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetInputReady(JNIEnv* env, jclass cls, jboolean ready) {
    (void)env; (void)cls;
    pthread_mutex_lock(&g_glfw_lock);
    int prev = g_input_ready;
    g_input_ready = ready ? 1 : 0;
    pthread_mutex_unlock(&g_glfw_lock);
    return prev ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetGrabbing(JNIEnv* env, jclass cls, jboolean grabbing) {
    (void)env; (void)cls;
    naro_set_cursor_grabbed(grabbing ? 1 : 0);
}

JNIEXPORT jfloat JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeGetAndroidDPI(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
    return naro_get_screen_dpi();
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendData(JNIEnv* env, jclass cls, jboolean is_input, jint type, jstring data) {
    (void)env; (void)cls; (void)is_input; (void)type; (void)data;
}

JNIEXPORT jstring JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(JNIEnv* env, jclass cls, jint action, jbyteArray data) {
    (void)cls;
    pthread_mutex_lock(&g_glfw_lock);
    if (action == 2000 && data != NULL) { /* CLIPBOARD_COPY */
        jsize len = (*env)->GetArrayLength(env, data);
        free(g_clipboard_text);
        g_clipboard_text = (char*)calloc((size_t)len + 1, 1);
        if (g_clipboard_text && len > 0) {
            (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte*)g_clipboard_text);
        }
        pthread_mutex_unlock(&g_glfw_lock);
        return NULL;
    }
    jstring ret = g_clipboard_text ? (*env)->NewStringUTF(env, g_clipboard_text) : (*env)->NewStringUTF(env, "");
    pthread_mutex_unlock(&g_glfw_lock);
    return ret;
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeCreateGamepadButtonBuffer(JNIEnv* env, jclass cls) {
    (void)cls;
    return (*env)->NewDirectByteBuffer(env, g_gamepad_buttons, (jlong)sizeof(g_gamepad_buttons));
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeCreateGamepadAxisBuffer(JNIEnv* env, jclass cls) {
    (void)cls;
    return (*env)->NewDirectByteBuffer(env, g_gamepad_axes, (jlong)sizeof(g_gamepad_axes));
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeNotifyLauncher(JNIEnv* env, jclass cls, jint type, jintArray args) {
    (void)env; (void)cls; (void)type; (void)args;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetWindowAttrib(JNIEnv* env, jclass cls, jint attrib, jint value) {
    (void)env; (void)cls; (void)attrib; (void)value;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeEnableGamepadDirectInput(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
}
