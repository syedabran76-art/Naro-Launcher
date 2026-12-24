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

/* Cached HotSpot JVM references to update GLFW window size and key/mouse state buffers */
static JavaVM* g_hotspot_vm = NULL;
static jclass g_glfw_cls = NULL;
static jmethodID g_mid_change_monitor_size = NULL;
static jmethodID g_mid_window_size_changed = NULL;
static uint8_t* g_key_down_buf = NULL;
static jlong g_key_down_cap = 0;
static uint8_t* g_mouse_down_buf = NULL;
static jlong g_mouse_down_cap = 0;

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

static void notify_glfw_size(int32_t w, int32_t h, long win_handle) {
    if (w <= 0 || h <= 0) return;
    JavaVM* vm = g_hotspot_vm;
    jclass cls = g_glfw_cls;
    jmethodID mid_mon = g_mid_change_monitor_size;
    jmethodID mid_win = g_mid_window_size_changed;
    if (!vm || !cls || !mid_mon) return;

    JNIEnv* env = NULL;
    int attached = 0;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    }
    (*env)->CallStaticVoidMethod(env, cls, mid_mon, (jint)w, (jint)h);
    if (win_handle != 0L && mid_win) {
        (*env)->CallStaticVoidMethod(env, cls, mid_win, (jlong)win_handle);
    }
    if (attached) {
        (*vm)->DetachCurrentThread(vm);
    }
}

/* ---- C Function-Pointer ABI used by Android LWJGL3 org.lwjgl.glfw.GLFW$Functions ---- */

int pojavInit(void) {
    int ok = naro_egl_init();
    int32_t w = 0, h = 0;
    naro_get_window_size(&w, &h);
    if (w > 0 && h > 0) {
        notify_glfw_size(w, h, 0L);
    }
    return ok;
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
                if (g_key_down_buf) {
                    int idx = key - 31;
                    if (idx < 0) idx = 0;
                    if ((jlong)idx < g_key_down_cap) {
                        g_key_down_buf[idx] = pressed ? 1 : 0;
                    }
                }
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
                int btn = ev.i1;
                int pressed = ev.i2 ? 1 : 0;
                if (g_mouse_down_buf && btn >= 0 && (jlong)btn < g_mouse_down_cap) {
                    g_mouse_down_buf[btn] = pressed ? 1 : 0;
                }
                if (g_mouse_cb) g_mouse_cb(win, btn, pressed, 0);
                break;
            }
            case NARO_EVENT_SCROLL: {
                if (g_scroll_cb) g_scroll_cb(win, (double)ev.f1, (double)ev.f2);
                break;
            }
            case NARO_EVENT_WINDOW_SIZE: {
                notify_glfw_size(ev.i1, ev.i2, win);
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
    pthread_mutex_lock(&g_glfw_lock);
    (*env)->GetJavaVM(env, &g_hotspot_vm);
    if (g_glfw_cls) {
        (*env)->DeleteGlobalRef(env, g_glfw_cls);
    }
    g_glfw_cls = (jclass)(*env)->NewGlobalRef(env, cls);
    g_mid_change_monitor_size = (*env)->GetStaticMethodID(env, cls, "internalChangeMonitorSize", "(II)V");
    g_mid_window_size_changed = (*env)->GetStaticMethodID(env, cls, "internalWindowSizeChanged", "(J)V");

    jfieldID fid_keys = (*env)->GetStaticFieldID(env, cls, "keyDownBuffer", "Ljava/nio/ByteBuffer;");
    if (fid_keys) {
        jobject buf = (*env)->GetStaticObjectField(env, cls, fid_keys);
        if (buf) {
            g_key_down_buf = (uint8_t*)(*env)->GetDirectBufferAddress(env, buf);
            g_key_down_cap = (*env)->GetDirectBufferCapacity(env, buf);
            (*env)->DeleteLocalRef(env, buf);
        }
    }
    jfieldID fid_mouse = (*env)->GetStaticFieldID(env, cls, "mouseDownBuffer", "Ljava/nio/ByteBuffer;");
    if (fid_mouse) {
        jobject buf = (*env)->GetStaticObjectField(env, cls, fid_mouse);
        if (buf) {
            g_mouse_down_buf = (uint8_t*)(*env)->GetDirectBufferAddress(env, buf);
            g_mouse_down_cap = (*env)->GetDirectBufferCapacity(env, buf);
            (*env)->DeleteLocalRef(env, buf);
        }
    }
    pthread_mutex_unlock(&g_glfw_lock);

    int32_t w = 0, h = 0;
    naro_get_window_size(&w, &h);
    if (w > 0 && h > 0) {
        notify_glfw_size(w, h, 0L);
    }
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "NARO GLFW native bridge initialized (window %dx%d)", w, h);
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
