#include "naro_engine_jni.h"
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define LOG_TAG "NaroEngineJRE"

typedef int (*JLI_Launch_Fn)(
    int argc, char** argv,
    int jargc, const char** jargv,
    int appclassc, const char** appclassv,
    const char* fullversion,
    const char* dotversion,
    const char* pname,
    const char* lname,
    jboolean javaargs,
    jboolean cpwildcard,
    jboolean javaw,
    jint ergo
);

static pthread_mutex_t g_stdio_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_stdio_pipe[2] = {-1, -1};
static int g_log_fd = -1;
static pthread_t g_log_thread;
static int g_log_running = 0;

static pthread_mutex_t g_err_lock = PTHREAD_MUTEX_INITIALIZER;
static char g_last_dl_error[512] = {0};
static float g_screen_dpi = 320.0f;

void naro_set_screen_dpi(float dpi) {
    if (dpi > 0.0f) {
        g_screen_dpi = dpi;
    }
}

float naro_get_screen_dpi(void) {
    return g_screen_dpi;
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeRegisterRendererHandle(
    JNIEnv* env, jobject thiz, jlong handle, jint esVersionHint) {
    (void)env;
    (void)thiz;
    naro_set_renderer_handle((void*)(uintptr_t)handle, (int)esVersionHint);
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeSetScreenDpi(
    JNIEnv* env, jobject thiz, jfloat dpi) {
    (void)env;
    (void)thiz;
    naro_set_screen_dpi((float)dpi);
}

JNIEXPORT jboolean JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeIsEglReady(
    JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return naro_egl_is_ready() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeShutdownGraphics(
    JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    naro_egl_terminate();
}

static void record_dl_error(const char* prefix, const char* path, const char* err) {
    pthread_mutex_lock(&g_err_lock);
    snprintf(g_last_dl_error, sizeof(g_last_dl_error), "%s %s: %s",
             prefix ? prefix : "dlopen failed",
             path ? path : "(null)",
             err ? err : "unknown error");
    pthread_mutex_unlock(&g_err_lock);
    __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "%s", g_last_dl_error);
}

static void clear_dl_error(void) {
    pthread_mutex_lock(&g_err_lock);
    g_last_dl_error[0] = '\0';
    pthread_mutex_unlock(&g_err_lock);
}

static void* stdio_reader_loop(void* arg) {
    (void)arg;
    char buf[4096];
    for (;;) {
        pthread_mutex_lock(&g_stdio_lock);
        int read_fd = g_stdio_pipe[0];
        pthread_mutex_unlock(&g_stdio_lock);
        if (read_fd < 0) break;

        ssize_t n = read(read_fd, buf, sizeof(buf) - 1);
        if (n <= 0) break;
        buf[n] = '\0';

        pthread_mutex_lock(&g_stdio_lock);
        int log_fd = g_log_fd;
        pthread_mutex_unlock(&g_stdio_lock);
        if (log_fd >= 0) {
            (void)write(log_fd, buf, (size_t)n);
        }
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "%s", buf);
    }
    pthread_mutex_lock(&g_stdio_lock);
    g_log_running = 0;
    pthread_mutex_unlock(&g_stdio_lock);
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeSetEnv(
    JNIEnv* env, jobject thiz, jstring key, jstring value) {
    (void)thiz;
    const char* k = (*env)->GetStringUTFChars(env, key, NULL);
    const char* v = (*env)->GetStringUTFChars(env, value, NULL);
    int rc = (k && v) ? setenv(k, v, 1) : -1;
    if (k) (*env)->ReleaseStringUTFChars(env, key, k);
    if (v) (*env)->ReleaseStringUTFChars(env, value, v);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeChdir(
    JNIEnv* env, jobject thiz, jstring path) {
    (void)thiz;
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    int rc = p ? chdir(p) : -1;
    if (p) (*env)->ReleaseStringUTFChars(env, path, p);
    return rc;
}

JNIEXPORT jlong JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeDlopen(
    JNIEnv* env, jobject thiz, jstring path) {
    (void)thiz;
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p) {
        record_dl_error("dlopen failed", NULL, "null path");
        return 0L;
    }
    (void)dlerror();
    void* handle = dlopen(p, RTLD_GLOBAL | RTLD_NOW);
    if (!handle) {
        record_dl_error("dlopen failed for", p, dlerror());
    } else {
        clear_dl_error();
    }
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong)(uintptr_t)handle;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeCloseDl(
    JNIEnv* env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0L) return 0;
    return dlclose((void*)(uintptr_t)handle);
}

JNIEXPORT jstring JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeGetLastError(
    JNIEnv* env, jobject thiz) {
    (void)thiz;
    char copy[sizeof(g_last_dl_error)];
    pthread_mutex_lock(&g_err_lock);
    strncpy(copy, g_last_dl_error, sizeof(copy) - 1);
    copy[sizeof(copy) - 1] = '\0';
    pthread_mutex_unlock(&g_err_lock);
    return (*env)->NewStringUTF(env, copy);
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeRedirectStdio(
    JNIEnv* env, jobject thiz, jstring logPath) {
    (void)thiz;
    const char* p = (*env)->GetStringUTFChars(env, logPath, NULL);
    if (!p) return -1;

    int new_log_fd = open(p, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    (*env)->ReleaseStringUTFChars(env, logPath, p);
    if (new_log_fd < 0) return -errno;

    int new_pipe[2] = {-1, -1};
    if (pipe(new_pipe) != 0) {
        int err = errno;
        close(new_log_fd);
        return -err;
    }

    pthread_mutex_lock(&g_stdio_lock);
    if (g_log_fd >= 0) {
        close(g_log_fd);
    }
    if (g_stdio_pipe[0] >= 0) {
        close(g_stdio_pipe[0]);
    }
    g_log_fd = new_log_fd;
    g_stdio_pipe[0] = new_pipe[0];
    g_stdio_pipe[1] = -1;
    pthread_mutex_unlock(&g_stdio_lock);

    dup2(new_pipe[1], STDOUT_FILENO);
    dup2(new_pipe[1], STDERR_FILENO);
    close(new_pipe[1]);

    setvbuf(stdout, NULL, _IOLBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);

    pthread_mutex_lock(&g_stdio_lock);
    if (!g_log_running) {
        g_log_running = 1;
        pthread_create(&g_log_thread, NULL, stdio_reader_loop, NULL);
        pthread_detach(g_log_thread);
    }
    pthread_mutex_unlock(&g_stdio_lock);
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeLaunchJvm(
    JNIEnv* env, jobject thiz, jstring libJliPath, jobjectArray args) {
    (void)thiz;
    const char* jliPath = (*env)->GetStringUTFChars(env, libJliPath, NULL);
    if (!jliPath) {
        record_dl_error("dlopen failed", NULL, "null libjli path");
        return -1;
    }

    (void)dlerror();
    void* jli = dlopen(jliPath, RTLD_GLOBAL | RTLD_NOW);
    if (!jli) {
        record_dl_error("Failed to dlopen", jliPath, dlerror());
        (*env)->ReleaseStringUTFChars(env, libJliPath, jliPath);
        return -2;
    }
    (*env)->ReleaseStringUTFChars(env, libJliPath, jliPath);

    (void)dlerror();
    JLI_Launch_Fn jli_launch = (JLI_Launch_Fn)dlsym(jli, "JLI_Launch");
    if (!jli_launch) {
        record_dl_error("dlsym failed for", "JLI_Launch", dlerror());
        return -3;
    }
    clear_dl_error();

    jsize argc = (*env)->GetArrayLength(env, args);
    char** argv = (char**)calloc((size_t)argc + 1, sizeof(char*));
    if (!argv) return -4;

    for (jsize i = 0; i < argc; i++) {
        jstring s = (jstring)(*env)->GetObjectArrayElement(env, args, i);
        const char* utf = (*env)->GetStringUTFChars(env, s, NULL);
        argv[i] = utf ? strdup(utf) : strdup("");
        if (utf) (*env)->ReleaseStringUTFChars(env, s, utf);
        (*env)->DeleteLocalRef(env, s);
    }

    // Reset Android ART signal handlers so HotSpot can install its own SIGSEGV/safepoint handlers cleanly
    struct sigaction clean_sa;
    memset(&clean_sa, 0, sizeof(struct sigaction));
    for (int sigid = SIGHUP; sigid < NSIG; sigid++) {
        clean_sa.sa_handler = (sigid == SIGSEGV) ? SIG_IGN : SIG_DFL;
        sigaction(sigid, &clean_sa, NULL);
    }

    const char* prog = (argc > 0 && argv[0]) ? argv[0] : "java";
    const char* java_home_env = getenv("JAVA_HOME");
    const char* ld_path_env = getenv("LD_LIBRARY_PATH");
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG,
                        "Calling JLI_Launch: jli=%s argc=%d prog=%s JAVA_HOME=%s",
                        jliPath, (int)argc, prog, java_home_env ? java_home_env : "(null)");
    fprintf(stderr, "[NARO/JNI] JLI_Launch jli=%s argc=%d prog=%s JAVA_HOME=%s\n",
            jliPath, (int)argc, prog, java_home_env ? java_home_env : "(null)");
    fprintf(stderr, "[NARO/JNI] LD_LIBRARY_PATH=%s\n",
            ld_path_env ? ld_path_env : "(null)");
    fflush(stderr);
    int rc = jli_launch(
        (int)argc, argv,
        0, NULL,
        0, NULL,
        "1.8.0-internal", "1.8", prog, prog,
        JNI_FALSE, JNI_TRUE, JNI_FALSE, 0
    );

    fflush(stdout);
    fflush(stderr);
    usleep(50000);

    for (jsize i = 0; i < argc; i++) {
        free(argv[i]);
    }
    free(argv);
    return rc;
}
