#include "naro_engine_jni.h"
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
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

static int g_stdio_pipe[2] = {-1, -1};
static int g_log_fd = -1;
static pthread_t g_log_thread;
static int g_log_running = 0;

static void* stdio_reader_loop(void* arg) {
    (void)arg;
    char buf[4096];
    ssize_t n;
    while ((n = read(g_stdio_pipe[0], buf, sizeof(buf) - 1)) > 0) {
        buf[n] = '\0';
        if (g_log_fd >= 0) {
            write(g_log_fd, buf, (size_t)n);
        }
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "%s", buf);
    }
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
    void* handle = p ? dlopen(p, RTLD_GLOBAL | RTLD_LAZY) : NULL;
    if (!handle && p) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "dlopen failed for %s: %s", p, dlerror());
    }
    if (p) (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong)(uintptr_t)handle;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeRedirectStdio(
    JNIEnv* env, jobject thiz, jstring logPath) {
    (void)thiz;
    const char* p = (*env)->GetStringUTFChars(env, logPath, NULL);
    if (!p) return -1;

    if (g_log_fd >= 0) {
        close(g_log_fd);
        g_log_fd = -1;
    }
    g_log_fd = open(p, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    (*env)->ReleaseStringUTFChars(env, logPath, p);
    if (g_log_fd < 0) return -errno;

    if (pipe(g_stdio_pipe) != 0) return -errno;
    dup2(g_stdio_pipe[1], STDOUT_FILENO);
    dup2(g_stdio_pipe[1], STDERR_FILENO);
    close(g_stdio_pipe[1]);
    g_stdio_pipe[1] = -1;

    setvbuf(stdout, NULL, _IOLBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);

    if (!g_log_running) {
        g_log_running = 1;
        pthread_create(&g_log_thread, NULL, stdio_reader_loop, NULL);
        pthread_detach(g_log_thread);
    }
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_narostudios_engine_launch_NativeBridge_nativeLaunchJvm(
    JNIEnv* env, jobject thiz, jstring libJliPath, jobjectArray args) {
    (void)thiz;
    const char* jliPath = (*env)->GetStringUTFChars(env, libJliPath, NULL);
    if (!jliPath) return -1;

    void* jli = dlopen(jliPath, RTLD_GLOBAL | RTLD_NOW);
    if (!jli) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Failed to dlopen %s: %s", jliPath, dlerror());
        (*env)->ReleaseStringUTFChars(env, libJliPath, jliPath);
        return -2;
    }
    (*env)->ReleaseStringUTFChars(env, libJliPath, jliPath);

    JLI_Launch_Fn jli_launch = (JLI_Launch_Fn)dlsym(jli, "JLI_Launch");
    if (!jli_launch) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "JLI_Launch symbol not found: %s", dlerror());
        return -3;
    }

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

    int rc = jli_launch(
        (int)argc, argv,
        0, NULL,
        0, NULL,
        "", "", "java", "openjdk",
        JNI_FALSE, JNI_FALSE, JNI_FALSE, 0
    );

    for (jsize i = 0; i < argc; i++) {
        free(argv[i]);
    }
    free(argv);
    return rc;
}
