#ifndef NARO_ENGINE_JNI_H
#define NARO_ENGINE_JNI_H

#include <android/native_window.h>
#include <jni.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    NARO_EVENT_NONE = 0,
    NARO_EVENT_KEY = 1,
    NARO_EVENT_CHAR = 2,
    NARO_EVENT_POINTER = 3,
    NARO_EVENT_LOOK_DELTA = 4,
    NARO_EVENT_MOUSE_BUTTON = 5,
    NARO_EVENT_SCROLL = 6,
    NARO_EVENT_WINDOW_SIZE = 7
} NaroEventType;

typedef struct {
    NaroEventType type;
    int32_t i1;
    int32_t i2;
    float f1;
    float f2;
} NaroInputEvent;

/**
 * Returns a retained ANativeWindow* reference, or NULL if detached.
 * Callers MUST release the returned handle with ANativeWindow_release().
 */
ANativeWindow* naro_get_native_window(void);
uint64_t naro_get_surface_generation(void);
void naro_get_window_size(int32_t* out_width, int32_t* out_height);

void naro_push_event(const NaroInputEvent* ev);
int naro_poll_input_event(NaroInputEvent* out_ev);
void naro_clear_input_queue(void);
void naro_set_cursor_grabbed(int grabbed);

void naro_set_audio_paused(int paused);
int naro_is_audio_paused(void);

#ifdef __cplusplus
}
#endif

#endif // NARO_ENGINE_JNI_H
