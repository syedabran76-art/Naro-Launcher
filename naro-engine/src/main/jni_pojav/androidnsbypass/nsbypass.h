#ifndef NARO_NSBYPASS_H
#define NARO_NSBYPASS_H

#include <dlfcn.h>
#include <stddef.h>
#include <stdbool.h>
#include "nsbypass_t.h"

static struct android_namespace_t* app_escapeNs = NULL;

static inline struct android_namespace_t* get_escape_namespace(void) {
    return app_escapeNs;
}

static inline struct android_namespace_t* private_create_namespace(
    const char* name,
    const char* ld_library_path,
    const char* default_library_path,
    int type,
    const char* permitted_when_isolated_path,
    struct android_namespace_t* parent_namespace,
    const void* caller_addr
) {
    (void)name;
    (void)ld_library_path;
    (void)default_library_path;
    (void)type;
    (void)permitted_when_isolated_path;
    (void)parent_namespace;
    (void)caller_addr;
    return NULL;
}

static inline bool private_link_namespaces_all_libs(
    struct android_namespace_t* namespace_from,
    struct android_namespace_t* namespace_to
) {
    (void)namespace_from;
    (void)namespace_to;
    return false;
}

static inline void* linker_ns_dlopen(
    const char* name,
    int flags,
    struct android_namespace_t* ns
) {
    (void)ns;
    return dlopen(name, flags);
}

static inline void* linker_ns_dlopen_unique(
    const char* name,
    const char* temp_dir,
    int flags,
    struct android_namespace_t* ns
) {
    (void)temp_dir;
    (void)ns;
    return dlopen(name, flags);
}

#endif /* NARO_NSBYPASS_H */
