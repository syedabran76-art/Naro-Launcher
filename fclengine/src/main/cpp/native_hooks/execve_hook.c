/*
 * Android 10+ W^X safety net for OpenJDK JLI re-exec.
 *
 * Background
 * ----------
 * Apps with targetSdk >= 29 cannot execve() files under the writable app data
 * directory. OpenJDK's JLI may still call ExecJRE → execve(JAVA_HOME/bin/java)
 * when adjusting LD_LIBRARY_PATH. Device logs show:
 *   "Bad address" / "Error: trying to exec …/bin/java" / exit code 1
 * even when the file is present and mode 0755.
 *
 * Primary mitigation (Kotlin side)
 * --------------------------------
 * EngineArgs passes argv[0] = "java" (program name), not an absolute data-dir
 * path. JAVA_HOME and PATH are set by FclEngine. That matches Pojav/Amethyst.
 *
 * This hook
 * ---------
 * If JLI still issues execve/execv against our JRE's bin/java, load the ELF into
 * an anonymous memfd and re-issue the exec via /proc/self/fd/<n> (and fall back
 * to execveat/fexecve). That path is not the app-data W^X subject path.
 *
 * Limitations (honest)
 * --------------------
 * - Success depends on the kernel accepting memfd/execveat for this ELF.
 * - The binary must be a valid Android/Bionic-compatible Mobile OpenJDK launcher
 *   (FoldCraft-packaged). A glibc desktop java will still fail after bypass.
 * - Device verification is still required; this is not proof of gameplay.
 *
 * java_exec_hooks.c is unrelated: it hooks JVM ProcessImpl.forkAndExec for
 * xdg-open / ffmpeg from inside a running JVM, not JLI's own re-exec.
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
#define MFD_CLOEXEC 1u
#endif

#ifndef AT_EMPTY_PATH
#define AT_EMPTY_PATH 0x1000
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
    /* Narrow: only under our unpacked runtime trees. */
    if (strstr(pathname, "/app_runtime/java/") != NULL && ends_with(pathname, "/java")) return 1;
    if (strstr(pathname, "/java/jre") != NULL && ends_with(pathname, "/java")) return 1;
    return 0;
}

static int memfd_load_file(const char *pathname) {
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
        FCL_LOG("execve_hook: memfd_create: %s", strerror(errno));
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
}

/* Never returns on success. On failure returns -1; caller closes fd. */
static int exec_memfd(int fd, char *const argv[], char *const envp[]) {
    char procfd[64];
    snprintf(procfd, sizeof(procfd), "/proc/self/fd/%d", fd);

    FCL_LOG("execve_hook: execve(%s) [W^X bypass]", procfd);
    execve(procfd, argv, envp);
    FCL_LOG("execve_hook: execve(procfd) failed: %s", strerror(errno));

#if defined(__NR_execveat)
    FCL_LOG("execve_hook: execveat(AT_EMPTY_PATH)");
    syscall(__NR_execveat, fd, "", argv, envp, AT_EMPTY_PATH);
    FCL_LOG("execve_hook: execveat failed: %s", strerror(errno));
#endif

    /* Bionic provides fexecve from API 28; safe to call on our min device profile. */
    FCL_LOG("execve_hook: fexecve");
    fexecve(fd, argv, envp);
    FCL_LOG("execve_hook: fexecve failed: %s", strerror(errno));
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
