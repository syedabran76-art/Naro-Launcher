#include "naro_engine_jni.h"
#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdlib.h>

#define LOG_TAG "NaroEngineEGL"

typedef struct {
    EGLContext ctx;
    EGLSurface surf;
    uint64_t surface_gen;
    int width;
    int height;
} NaroEglContextState;

/* Dynamic EGL function table (resolves through MobileGlues/ANGLE when present, else libEGL.so) */
static EGLDisplay (*p_eglGetDisplay)(EGLNativeDisplayType) = NULL;
static EGLBoolean (*p_eglInitialize)(EGLDisplay, EGLint*, EGLint*) = NULL;
static EGLBoolean (*p_eglChooseConfig)(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*) = NULL;
static EGLSurface (*p_eglCreateWindowSurface)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*) = NULL;
static EGLContext (*p_eglCreateContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint*) = NULL;
static EGLBoolean (*p_eglMakeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext) = NULL;
static EGLBoolean (*p_eglSwapBuffers)(EGLDisplay, EGLSurface) = NULL;
static EGLBoolean (*p_eglSwapInterval)(EGLDisplay, EGLint) = NULL;
static EGLBoolean (*p_eglDestroySurface)(EGLDisplay, EGLSurface) = NULL;
static EGLBoolean (*p_eglDestroyContext)(EGLDisplay, EGLContext) = NULL;
static EGLBoolean (*p_eglTerminate)(EGLDisplay) = NULL;
static EGLint (*p_eglGetError)(void) = NULL;
static EGLBoolean (*p_eglBindAPI)(EGLenum) = NULL;
static __eglMustCastToProperFunctionPointerType (*p_eglGetProcAddress)(const char*) = NULL;

static pthread_mutex_t g_egl_lock = PTHREAD_MUTEX_INITIALIZER;
static EGLDisplay g_display = EGL_NO_DISPLAY;
static EGLConfig g_config = NULL;
static int g_egl_initialized = 0;
static int g_es_version = 3;
static void* g_renderer_handle = NULL;
static void* g_egl_so_handle = NULL;
static NaroEglContextState* g_current = NULL;

static void* resolve_egl_sym(void* primary, void* fallback, const char* name) {
    void* sym = primary ? dlsym(primary, name) : NULL;
    if (!sym && p_eglGetProcAddress) {
        sym = (void*)p_eglGetProcAddress(name);
    }
    if (!sym && fallback) {
        sym = dlsym(fallback, name);
    }
    return sym;
}

static int ensure_egl_loaded_locked(void) {
    if (p_eglGetDisplay && p_eglCreateContext && p_eglMakeCurrent && p_eglSwapBuffers) {
        return 1;
    }
    if (!g_egl_so_handle) {
        g_egl_so_handle = dlopen("libEGL.so", RTLD_LOCAL | RTLD_LAZY);
    }
    void* primary = g_renderer_handle;
    void* fallback = g_egl_so_handle;

    p_eglGetProcAddress = (__eglMustCastToProperFunctionPointerType (*)(const char*))
        (primary ? dlsym(primary, "eglGetProcAddress") : NULL);
    if (!p_eglGetProcAddress && fallback) {
        p_eglGetProcAddress = (__eglMustCastToProperFunctionPointerType (*)(const char*))
            dlsym(fallback, "eglGetProcAddress");
    }

    p_eglGetDisplay = (EGLDisplay (*)(EGLNativeDisplayType))resolve_egl_sym(primary, fallback, "eglGetDisplay");
    p_eglInitialize = (EGLBoolean (*)(EGLDisplay, EGLint*, EGLint*))resolve_egl_sym(primary, fallback, "eglInitialize");
    p_eglChooseConfig = (EGLBoolean (*)(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*))resolve_egl_sym(primary, fallback, "eglChooseConfig");
    p_eglCreateWindowSurface = (EGLSurface (*)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*))resolve_egl_sym(primary, fallback, "eglCreateWindowSurface");
    p_eglCreateContext = (EGLContext (*)(EGLDisplay, EGLConfig, EGLContext, const EGLint*))resolve_egl_sym(primary, fallback, "eglCreateContext");
    p_eglMakeCurrent = (EGLBoolean (*)(EGLDisplay, EGLSurface, EGLSurface, EGLContext))resolve_egl_sym(primary, fallback, "eglMakeCurrent");
    p_eglSwapBuffers = (EGLBoolean (*)(EGLDisplay, EGLSurface))resolve_egl_sym(primary, fallback, "eglSwapBuffers");
    p_eglSwapInterval = (EGLBoolean (*)(EGLDisplay, EGLint))resolve_egl_sym(primary, fallback, "eglSwapInterval");
    p_eglDestroySurface = (EGLBoolean (*)(EGLDisplay, EGLSurface))resolve_egl_sym(primary, fallback, "eglDestroySurface");
    p_eglDestroyContext = (EGLBoolean (*)(EGLDisplay, EGLContext))resolve_egl_sym(primary, fallback, "eglDestroyContext");
    p_eglTerminate = (EGLBoolean (*)(EGLDisplay))resolve_egl_sym(primary, fallback, "eglTerminate");
    p_eglGetError = (EGLint (*)(void))resolve_egl_sym(primary, fallback, "eglGetError");
    p_eglBindAPI = (EGLBoolean (*)(EGLenum))resolve_egl_sym(primary, fallback, "eglBindAPI");

    if (!p_eglGetDisplay || !p_eglInitialize || !p_eglChooseConfig || !p_eglCreateWindowSurface ||
        !p_eglCreateContext || !p_eglMakeCurrent || !p_eglSwapBuffers) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Failed to resolve core EGL symbols");
        return 0;
    }
    return 1;
}

void naro_set_renderer_handle(void* handle, int es_version_hint) {
    pthread_mutex_lock(&g_egl_lock);
    g_renderer_handle = handle;
    g_es_version = (es_version_hint >= 3) ? 3 : 2;
    // Reset EGL table so symbols re-resolve through the newly loaded renderer (e.g. MobileGlues)
    p_eglGetDisplay = NULL;
    p_eglCreateContext = NULL;
    p_eglMakeCurrent = NULL;
    p_eglSwapBuffers = NULL;
    pthread_mutex_unlock(&g_egl_lock);
}

void* naro_get_renderer_handle(void) {
    pthread_mutex_lock(&g_egl_lock);
    void* h = g_renderer_handle;
    pthread_mutex_unlock(&g_egl_lock);
    return h;
}

static int choose_config_for_es(EGLDisplay dpy, int es_ver, EGLConfig* out_cfg) {
    EGLint renderable = (es_ver >= 3) ? EGL_OPENGL_ES3_BIT : EGL_OPENGL_ES2_BIT;
    EGLint attribs[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, renderable,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24,
        EGL_STENCIL_SIZE, 8,
        EGL_NONE
    };
    EGLint num_cfg = 0;
    if (p_eglChooseConfig(dpy, attribs, out_cfg, 1, &num_cfg) && num_cfg > 0) {
        return 1;
    }
    EGLint fallback[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_DEPTH_SIZE, 16,
        EGL_NONE
    };
    num_cfg = 0;
    return p_eglChooseConfig(dpy, fallback, out_cfg, 1, &num_cfg) && num_cfg > 0;
}

int naro_egl_init(void) {
    pthread_mutex_lock(&g_egl_lock);
    if (!ensure_egl_loaded_locked()) {
        pthread_mutex_unlock(&g_egl_lock);
        return 0;
    }
    if (g_egl_initialized && g_display != EGL_NO_DISPLAY) {
        pthread_mutex_unlock(&g_egl_lock);
        return 1;
    }
    if (p_eglBindAPI) {
        p_eglBindAPI(EGL_OPENGL_ES_API);
    }
    g_display = p_eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g_display == EGL_NO_DISPLAY) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglGetDisplay failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
        pthread_mutex_unlock(&g_egl_lock);
        return 0;
    }
    EGLint major = 0, minor = 0;
    if (!p_eglInitialize(g_display, &major, &minor)) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglInitialize failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
        g_display = EGL_NO_DISPLAY;
        pthread_mutex_unlock(&g_egl_lock);
        return 0;
    }
    if (!choose_config_for_es(g_display, g_es_version, &g_config)) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglChooseConfig failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
        if (p_eglTerminate) p_eglTerminate(g_display);
        g_display = EGL_NO_DISPLAY;
        pthread_mutex_unlock(&g_egl_lock);
        return 0;
    }
    g_egl_initialized = 1;
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "EGL %d.%d initialized (GLES%d, rendererHandle=%p)", major, minor, g_es_version, g_renderer_handle);
    pthread_mutex_unlock(&g_egl_lock);
    return 1;
}

static EGLSurface create_window_surface_locked(EGLDisplay dpy, EGLConfig cfg, uint64_t* out_gen, int* out_w, int* out_h) {
    ANativeWindow* win = naro_get_native_window();
    if (!win) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "No ANativeWindow attached when creating EGLSurface");
        return EGL_NO_SURFACE;
    }
    EGLSurface surf = p_eglCreateWindowSurface(dpy, cfg, win, NULL);
    if (surf == EGL_NO_SURFACE) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglCreateWindowSurface failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
    }
    if (out_gen) *out_gen = naro_get_surface_generation();
    if (out_w || out_h) naro_get_window_size(out_w, out_h);
    ANativeWindow_release(win);
    return surf;
}

void* naro_egl_create_context(void* share_context) {
    if (!naro_egl_init()) return NULL;

    pthread_mutex_lock(&g_egl_lock);
    NaroEglContextState* share = (NaroEglContextState*)share_context;
    EGLContext egl_share = share ? share->ctx : EGL_NO_CONTEXT;

    EGLint ctx_attribs[] = {EGL_CONTEXT_CLIENT_VERSION, g_es_version, EGL_NONE};
    EGLContext ctx = p_eglCreateContext(g_display, g_config, egl_share, ctx_attribs);
    if (ctx == EGL_NO_CONTEXT && g_es_version > 2) {
        EGLint es2_attribs[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
        ctx = p_eglCreateContext(g_display, g_config, egl_share, es2_attribs);
    }
    if (ctx == EGL_NO_CONTEXT) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglCreateContext failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
        pthread_mutex_unlock(&g_egl_lock);
        return NULL;
    }

    uint64_t gen = 0;
    int w = 0, h = 0;
    EGLSurface surf = create_window_surface_locked(g_display, g_config, &gen, &w, &h);
    if (surf == EGL_NO_SURFACE) {
        if (p_eglDestroyContext) p_eglDestroyContext(g_display, ctx);
        pthread_mutex_unlock(&g_egl_lock);
        return NULL;
    }

    NaroEglContextState* state = (NaroEglContextState*)calloc(1, sizeof(NaroEglContextState));
    if (!state) {
        if (p_eglDestroySurface) p_eglDestroySurface(g_display, surf);
        if (p_eglDestroyContext) p_eglDestroyContext(g_display, ctx);
        pthread_mutex_unlock(&g_egl_lock);
        return NULL;
    }
    state->ctx = ctx;
    state->surf = surf;
    state->surface_gen = gen;
    state->width = w;
    state->height = h;
    pthread_mutex_unlock(&g_egl_lock);
    return state;
}

void naro_egl_make_current(void* context) {
    pthread_mutex_lock(&g_egl_lock);
    if (!g_egl_initialized || g_display == EGL_NO_DISPLAY) {
        pthread_mutex_unlock(&g_egl_lock);
        return;
    }
    if (!context) {
        p_eglMakeCurrent(g_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        g_current = NULL;
        pthread_mutex_unlock(&g_egl_lock);
        return;
    }
    NaroEglContextState* state = (NaroEglContextState*)context;
    uint64_t live_gen = naro_get_surface_generation();
    if (state->surf == EGL_NO_SURFACE || state->surface_gen != live_gen) {
        if (state->surf != EGL_NO_SURFACE) {
            p_eglMakeCurrent(g_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (p_eglDestroySurface) p_eglDestroySurface(g_display, state->surf);
        }
        state->surf = create_window_surface_locked(g_display, g_config, &state->surface_gen, &state->width, &state->height);
    }
    if (state->surf != EGL_NO_SURFACE && p_eglMakeCurrent(g_display, state->surf, state->surf, state->ctx)) {
        g_current = state;
        typedef const GLubyte* (*GlGetStrFn)(GLenum);
        GlGetStrFn glGetStr = (GlGetStrFn)naro_egl_get_proc_address("glGetString");
        if (!glGetStr) glGetStr = glGetString;
        const char* renderer = (const char*)glGetStr(GL_RENDERER);
        const char* version = (const char*)glGetStr(GL_VERSION);
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "EGL context current: %s | %s",
                            renderer ? renderer : "unknown", version ? version : "unknown");
    } else {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "eglMakeCurrent failed (0x%x)", p_eglGetError ? p_eglGetError() : 0);
    }
    pthread_mutex_unlock(&g_egl_lock);
}

void* naro_egl_get_current_context(void) {
    pthread_mutex_lock(&g_egl_lock);
    void* cur = g_current;
    pthread_mutex_unlock(&g_egl_lock);
    return cur;
}

void naro_egl_swap_buffers(void) {
    pthread_mutex_lock(&g_egl_lock);
    NaroEglContextState* state = g_current;
    if (!g_egl_initialized || g_display == EGL_NO_DISPLAY || !state) {
        pthread_mutex_unlock(&g_egl_lock);
        return;
    }
    uint64_t live_gen = naro_get_surface_generation();
    if (state->surface_gen != live_gen || state->surf == EGL_NO_SURFACE) {
        p_eglMakeCurrent(g_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (state->surf != EGL_NO_SURFACE && p_eglDestroySurface) {
            p_eglDestroySurface(g_display, state->surf);
        }
        state->surf = create_window_surface_locked(g_display, g_config, &state->surface_gen, &state->width, &state->height);
        if (state->surf != EGL_NO_SURFACE) {
            p_eglMakeCurrent(g_display, state->surf, state->surf, state->ctx);
        }
    }
    if (state->surf != EGL_NO_SURFACE) {
        if (!p_eglSwapBuffers(g_display, state->surf)) {
            EGLint err = p_eglGetError ? p_eglGetError() : 0;
            if (err == EGL_BAD_SURFACE) {
                __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "EGL_BAD_SURFACE during swap; marking surface stale");
                p_eglMakeCurrent(g_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
                if (p_eglDestroySurface) p_eglDestroySurface(g_display, state->surf);
                state->surf = EGL_NO_SURFACE;
            }
        }
    }
    pthread_mutex_unlock(&g_egl_lock);
}

void naro_egl_swap_interval(int interval) {
    pthread_mutex_lock(&g_egl_lock);
    if (g_egl_initialized && g_display != EGL_NO_DISPLAY && p_eglSwapInterval) {
        p_eglSwapInterval(g_display, interval);
    }
    pthread_mutex_unlock(&g_egl_lock);
}

void naro_egl_terminate(void) {
    pthread_mutex_lock(&g_egl_lock);
    if (g_display != EGL_NO_DISPLAY) {
        if (p_eglMakeCurrent) p_eglMakeCurrent(g_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (g_current) {
            if (g_current->surf != EGL_NO_SURFACE && p_eglDestroySurface) p_eglDestroySurface(g_display, g_current->surf);
            if (g_current->ctx != EGL_NO_CONTEXT && p_eglDestroyContext) p_eglDestroyContext(g_display, g_current->ctx);
            free(g_current);
            g_current = NULL;
        }
        if (p_eglTerminate) p_eglTerminate(g_display);
        g_display = EGL_NO_DISPLAY;
    }
    g_config = NULL;
    g_egl_initialized = 0;
    pthread_mutex_unlock(&g_egl_lock);
}

int naro_egl_is_ready(void) {
    pthread_mutex_lock(&g_egl_lock);
    int ready = g_egl_initialized && g_display != EGL_NO_DISPLAY;
    pthread_mutex_unlock(&g_egl_lock);
    return ready;
}

void* naro_egl_get_proc_address(const char* name) {
    if (!name) return NULL;
    void* h = naro_get_renderer_handle();
    if (h) {
        void* sym = dlsym(h, name);
        if (sym) return sym;
    }
    return p_eglGetProcAddress ? (void*)p_eglGetProcAddress(name) : NULL;
}

__attribute__((visibility("default")))
void* getProcAddress(const char* procname) {
    return naro_egl_get_proc_address(procname);
}
