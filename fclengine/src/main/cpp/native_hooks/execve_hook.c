/*
 * Android 10+ W^X safety net for OpenJDK JLI re-exec.
 *
 * Apps with targetSdk >= 29 cannot execve() files under the writable app data
 * directory. OpenJDK JLI may still call ExecJRE -> execve(JAVA_HOME/bin/java).
 * Device logs: "Bad address" / "Error: trying to exec .../bin/java".
 *
 * Primary mitigation is EngineArgs argv[0] = "java" (not an absolute data path).
 * This hook is the fallback: copy the launcher ELF into a memfd and exec via
 * /proc/self/fd/N (and execveat AT_EMPTY_PATH).
 *
 * NDK notes (minSdk 26):
 * - Do NOT call fexecve() or memfd_create() libc wrappers; headers hide them
 *   when __ANDROID_API__ < 28/30 and the build fails at compile time.
 * - Use syscall(__NR_memfd_create) and syscall(__NR_execveat) only.
 */
#include "native_hooks.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#include "log.h"

#ifndef MFD_CLOEXEC
#define MFD_CLOEXEC 0x0001U
#endif

#ifndef AT_EMPTY_PATH
#define AT_EMPTY_PATH 0x1000
#endif

#ifndef __NR_memfd_create
#if defined(__aarch64__)
#define __NR_memfd_create 279
#elif defined(__arm__)
#define __NR_memfd_create 385
#elif defined(__x86_64__)
#define __NR_memfd_create 319
#elif defined(__i386__)
#define __NR_memfd_create 356
#endif
#endif

#ifndef __NR_execveat
#if defined(__aarch64__)
#define __NR_execveat 281
#elif defined(__arm__)
#define __NR_execveat 387
#elif defined(__x86_64__)
#define __NR_execveat 322
#elif defined(__i386__)
#define __NR_execveat 358
#endif
#endif

typedef int (*execve_func)(const char *pathname, char *const argv[], char *const envp[]);
typedef int (*execv_func)(const char *pathname, char *const argv[]);

static int ends_with(const char *s, const char *suf) {
    if (!s || !suf) return 0;
    size_t n = strlen(s), m = strlen(suf);
    return n >= m && strcmp(s + n - m, suf) == 0;
}

static int is_jre_java_path(const char *pathname) {
    if (!pathname || pathname[0] != '/') return 0;
    if (ends_with(pathname, "/bin/java")) return 1;
    if (strstr(pathname, "/app_runtime/java/") != NULL && ends_with(pathname, "/java")) return 1;
    if (strstr(pathname, "/java/jre") != NULL && ends_with(pathname, "/java")) return 1;
    return 0;
}

static int memfd_load_file(const char *pathname) {
#ifndef __NR_memfd_create
    (void) pathname;
    FCL_LOG("execve_hook: __NR_memfd_create not defined for this ABI");
    errno = ENOSYS;
    return -1;
#else
    int src = open(pathname, O_RDONLY | O_CLOEXEC);
    if (src < 0) {
        FCL_LOG("execve_hook: open(%s): %s", pathname, strerror(errno));
        return -1;
    }
    struct stat st;
    if (fstat(src, &st) != 0 || st.st_size <= 0) {
        FCL_LOG("execve_hook: bad size for %s", pathname);
        close(src);
        return -1;
    }
    int fd = (int) syscall(__NR_memfd_create, "naro-jre-java", MFD_CLOEXEC);
    if (fd < 0) {
        FCL_LOG("execve_hook: memfd_create syscall: %s", strerror(errno));
        close(src);
        return -1;
    }
    char buf[16384];
    for (;;) {
        ssize_t n = read(src, buf, sizeof(buf));
        if (n == 0) break;
        if (n < 0) {
            FCL_LOG("execve_hook: read: %s", strerror(errno));
            close(src);
            close(fd);
            return -1;
        }
        ssize_t off = 0;
        while (off < n) {
            ssize_t w = write(fd, buf + off, (size_t) (n - off));
            if (w < 0) {
                FCL_LOG("execve_hook: write: %s", strerror(errno));
                close(src);
                close(fd);
                return -1;
            }
            off += w;
        }
    }
    close(src);
    if (lseek(fd, 0, SEEK_SET) < 0) {
        close(fd);
        return -1;
    }
    return fd;
#endif
}

static int exec_memfd(int fd, char *const argv[], char *const envp[]) {
    char procfd[64];
    snprintf(procfd, sizeof(procfd), "/proc/self/fd/%d", fd);

    FCL_LOG("execve_hook: execve(%s) [W^X bypass]", procfd);
    execve(procfd, argv, envp);
    FCL_LOG("execve_hook: execve(procfd) failed: %s", strerror(errno));

#ifdef __NR_execveat
    FCL_LOG("execve_hook: execveat(AT_EMPTY_PATH)");
    syscall(__NR_execveat, fd, "", argv, envp, AT_EMPTY_PATH);
    FCL_LOG("execve_hook: execveat failed: %s", strerror(errno));
#endif

    return -1;
}

static int bypass_exec_java(const char *pathname, char *const argv[], char *const envp[]) {
    FCL_LOG("execve_hook: intercept JRE launcher: %s", pathname);
    int fd = memfd_load_file(pathname);
    if (fd < 0) return -1;
    exec_memfd(fd, argv, envp);
    close(fd);
    return -1;
}

static int custom_execve(const char *pathname, char *const argv[], char *const envp[]) {
    if (is_jre_java_path(pathname)) {
        bypass_exec_java(pathname, argv, envp);
        FCL_LOG("execve_hook: bypass failed; original execve(%s)", pathname);
    }
    int result = BYTEHOOK_CALL_PREV(custom_execve, execve_func, pathname, argv, envp);
    BYTEHOOK_POP_STACK();
    return result;
}

static int custom_execv(const char *pathname, char *const argv[]) {
    if (is_jre_java_path(pathname)) {
        extern char **environ;
        bypass_exec_java(pathname, argv, environ);
        FCL_LOG("execve_hook: bypass failed; original execv(%s)", pathname);
    }
    int result = BYTEHOOK_CALL_PREV(custom_execv, execv_func, pathname, argv);
    BYTEHOOK_POP_STACK();
    return result;
}

void create_execve_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    bytehook_stub_t s1 = bytehook_hook_all_p(NULL, "execve", (void *) &custom_execve, NULL, NULL);
    bytehook_stub_t s2 = bytehook_hook_all_p(NULL, "execv", (void *) &custom_execv, NULL, NULL);
    FCL_LOG("execve_hook: installed execve=%p execv=%p", (void *) s1, (void *) s2);
}
