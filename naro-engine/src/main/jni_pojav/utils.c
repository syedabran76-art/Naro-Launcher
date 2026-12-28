#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "log.h"
#include "utils.h"
#include <androidnsbypass/nsbypass.h>
#include "global_state.h"


typedef int (*Main_Function_t)(int, char**);
typedef void (*android_update_LD_LIBRARY_PATH_t)(char*);

long shared_awt_surface;

char** convert_to_char_array(JNIEnv *env, jobjectArray jstringArray) {
	int num_rows = (*env)->GetArrayLength(env, jstringArray);
	if (num_rows <= 0) return NULL;
	char **cArray = (char **) calloc((size_t)num_rows, sizeof(char*));
	if (cArray == NULL) return NULL;
	jstring row;

	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
		cArray[i] = (char*)(*env)->GetStringUTFChars(env, row, 0);
	}

	return cArray;
}

jobjectArray convert_from_char_array(JNIEnv *env, char **charArray, int num_rows) {
	jclass strClass = (*env)->FindClass(env, "java/lang/String");
	jobjectArray resultArr = (*env)->NewObjectArray(env, num_rows, strClass, NULL);
	(*env)->DeleteLocalRef(env, strClass);
	jstring row;
	
	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->NewStringUTF(env, charArray[i]);
		(*env)->SetObjectArrayElement(env, resultArr, i, row);
		if (row != NULL) (*env)->DeleteLocalRef(env, row);
    }

	return resultArr;
}

void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray) {
	if (charArray == NULL) return;
	int num_rows = (*env)->GetArrayLength(env, jstringArray);
	jstring row;

	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
		if (row != NULL) {
			if (charArray[i] != NULL) {
				(*env)->ReleaseStringUTFChars(env, row, charArray[i]);
			}
			(*env)->DeleteLocalRef(env, row);
		}
	}
	free((void*)charArray);
}

jstring convertStringJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jstring srcStr) {
    if (srcStr == NULL) {
        return NULL;
    }
    
    const char* srcStrC = (*srcEnv)->GetStringUTFChars(srcEnv, srcStr, 0);
    jstring dstStr = (*dstEnv)->NewStringUTF(dstEnv, srcStrC);
	(*srcEnv)->ReleaseStringUTFChars(srcEnv, srcStr, srcStrC);
    return dstStr;
}

jintArray convertIntArrayJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jintArray srcIntArray) {
	if (srcIntArray == NULL) {
		return NULL;
	}

	jsize len = (*srcEnv)->GetArrayLength(srcEnv, srcIntArray);
	jint* srcPtr = (*srcEnv)->GetIntArrayElements(srcEnv, srcIntArray, NULL);

	jintArray dstIntArray = (*dstEnv)->NewIntArray(dstEnv, len);
	(*dstEnv)->SetIntArrayRegion(dstEnv, dstIntArray, 0, len, srcPtr);

	(*srcEnv)->ReleaseIntArrayElements(srcEnv, srcIntArray, srcPtr, JNI_ABORT);

	return dstIntArray;
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_setupBridgeSurfaceAWT(JNIEnv *env, jclass clazz, jlong surface) {
	shared_awt_surface = surface;
}

JNIEXPORT jlong JNICALL Java_android_view_Surface_nativeGetBridgeSurfaceAWT(JNIEnv *env, jclass clazz) {
	return (jlong) shared_awt_surface;
}

JNIEXPORT jint JNICALL Java_android_os_OpenJDKNativeRegister_nativeRegisterNatives(JNIEnv *env, jclass clazz, jstring registerSymbol) {
	const char *register_symbol_c = (*env)->GetStringUTFChars(env, registerSymbol, 0);
	void *symbol = dlsym(RTLD_DEFAULT, register_symbol_c);
	if (symbol == NULL) {
		printf("dlsym %s failed: %s\n", register_symbol_c, dlerror());
		return -1;
	}
	
	int (*registerNativesForClass)(JNIEnv*) = symbol;
	int result = registerNativesForClass(env);
	(*env)->ReleaseStringUTFChars(env, registerSymbol, register_symbol_c);
	
	return (jint) result;
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_setLdLibraryPath(JNIEnv *env, jclass clazz, jstring ldLibraryPath) {
	// jclass exception_cls = (*env)->FindClass(env, "java/lang/UnsatisfiedLinkError");
	
	android_update_LD_LIBRARY_PATH_t android_update_LD_LIBRARY_PATH;
	
	void *libdl_handle = dlopen("libdl.so", RTLD_LAZY);
	void *updateLdLibPath = dlsym(libdl_handle, "android_update_LD_LIBRARY_PATH");
	if (updateLdLibPath == NULL) {
		updateLdLibPath = dlsym(libdl_handle, "__loader_android_update_LD_LIBRARY_PATH");
		if (updateLdLibPath == NULL) {
			char *dl_error_c = dlerror();
			LOGE("Error getting symbol android_update_LD_LIBRARY_PATH: %s", dl_error_c);
			// (*env)->ThrowNew(env, exception_cls, dl_error_c);
		}
	}
	
	android_update_LD_LIBRARY_PATH = (android_update_LD_LIBRARY_PATH_t) updateLdLibPath;
	if (android_update_LD_LIBRARY_PATH != NULL) {
		const char* ldLibPathUtf = (*env)->GetStringUTFChars(env, ldLibraryPath, 0);
		android_update_LD_LIBRARY_PATH(ldLibPathUtf);
		(*env)->ReleaseStringUTFChars(env, ldLibraryPath, ldLibPathUtf);
	}
}

#define MAX_TRACKED_HANDLES 128

typedef struct {
	void* handle;
	int refcount;
} tracked_dl_t;

static pthread_mutex_t g_dl_mutex = PTHREAD_MUTEX_INITIALIZER;
static tracked_dl_t g_tracked_handles[MAX_TRACKED_HANDLES];
static char g_last_dl_error[512] = "";

static void set_last_dl_error(const char* path, const char* err) {
	pthread_mutex_lock(&g_dl_mutex);
	if (err && err[0] != '\0') {
		snprintf(g_last_dl_error, sizeof(g_last_dl_error), "dlopen(%s): %s", path ? path : "<null>", err);
	} else {
		snprintf(g_last_dl_error, sizeof(g_last_dl_error), "dlopen(%s): unknown error", path ? path : "<null>");
	}
	pthread_mutex_unlock(&g_dl_mutex);
}

static void track_dl_handle(void* handle) {
	if (!handle) return;
	pthread_mutex_lock(&g_dl_mutex);
	for (int i = 0; i < MAX_TRACKED_HANDLES; i++) {
		if (g_tracked_handles[i].handle == handle) {
			g_tracked_handles[i].refcount++;
			pthread_mutex_unlock(&g_dl_mutex);
			return;
		}
	}
	for (int i = 0; i < MAX_TRACKED_HANDLES; i++) {
		if (g_tracked_handles[i].handle == NULL) {
			g_tracked_handles[i].handle = handle;
			g_tracked_handles[i].refcount = 1;
			break;
		}
	}
	pthread_mutex_unlock(&g_dl_mutex);
}

static void* internal_dlopen(const char* nameUtf) {
	if (!nameUtf || nameUtf[0] == '\0') {
		set_last_dl_error(nameUtf, "empty library path");
		return NULL;
	}
	dlerror();
	void* handle = dlopen(nameUtf, RTLD_GLOBAL | RTLD_LAZY);
	if (!handle) {
		const char* firstErr = dlerror();
		LOGE("dlopen %s failed: %s", nameUtf, firstErr ? firstErr : "unknown");
		handle = linker_ns_dlopen(nameUtf, RTLD_GLOBAL | RTLD_LAZY, app_escapeNs);
		if (!handle) {
			const char* escErr = dlerror();
			LOGE("escaped dlopen %s failed: %s", nameUtf, escErr ? escErr : "unknown");
			set_last_dl_error(nameUtf, escErr ? escErr : firstErr);
		} else {
			LOGW("escaped dlopen %s success. are you sure this was supposed to be escaped?", nameUtf);
		}
	} else {
		LOGD("dlopen %s success", nameUtf);
	}
	return handle;
}

JNIEXPORT jboolean JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_dlopen(JNIEnv *env, jclass clazz, jstring name) {
	if (name == NULL) {
		set_last_dl_error(NULL, "null library name");
		return JNI_FALSE;
	}
	const char *nameUtf = (*env)->GetStringUTFChars(env, name, 0);
	void* handle = internal_dlopen(nameUtf);
	(*env)->ReleaseStringUTFChars(env, name, nameUtf);
	return handle != NULL;
}

JNIEXPORT jlong JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_dlopenHandle(JNIEnv *env, jclass clazz, jstring name) {
	if (name == NULL) {
		set_last_dl_error(NULL, "null library name");
		return 0L;
	}
	const char *nameUtf = (*env)->GetStringUTFChars(env, name, 0);
	void* handle = internal_dlopen(nameUtf);
	if (handle != NULL) {
		track_dl_handle(handle);
	}
	(*env)->ReleaseStringUTFChars(env, name, nameUtf);
	return (jlong)(uintptr_t)handle;
}

JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_closeDl(JNIEnv *env, jclass clazz, jlong handleVal) {
	if (handleVal == 0L) return 0;
	void* handle = (void*)(uintptr_t)handleVal;
	int should_close = 0;
	pthread_mutex_lock(&g_dl_mutex);
	for (int i = 0; i < MAX_TRACKED_HANDLES; i++) {
		if (g_tracked_handles[i].handle == handle) {
			g_tracked_handles[i].refcount--;
			if (g_tracked_handles[i].refcount <= 0) {
				g_tracked_handles[i].handle = NULL;
				g_tracked_handles[i].refcount = 0;
				should_close = 1;
			}
			break;
		}
	}
	pthread_mutex_unlock(&g_dl_mutex);
	if (!should_close) {
		// Untracked or still referenced elsewhere: do not double-close or prematurely unload
		return 0;
	}
	dlerror();
	int rc = dlclose(handle);
	if (rc != 0) {
		const char* err = dlerror();
		set_last_dl_error("dlclose", err);
	}
	return rc;
}

JNIEXPORT jstring JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_getLastError(JNIEnv *env, jclass clazz) {
	char buf[512];
	pthread_mutex_lock(&g_dl_mutex);
	snprintf(buf, sizeof(buf), "%s", g_last_dl_error);
	pthread_mutex_unlock(&g_dl_mutex);
	return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_chdir(JNIEnv *env, jclass clazz, jstring nameStr) {
	const char *name = (*env)->GetStringUTFChars(env, nameStr, NULL);
	int retval = chdir(name);
	(*env)->ReleaseStringUTFChars(env, nameStr, name);
	return retval;
}

JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_executeBinary(JNIEnv *env, jclass clazz, jobjectArray cmdArgs) {
	jclass exception_cls = (*env)->FindClass(env, "java/lang/UnsatisfiedLinkError");
	jstring execFile = (*env)->GetObjectArrayElement(env, cmdArgs, 0);
	
	char *exec_file_c = (char*) (*env)->GetStringUTFChars(env, execFile, 0);
	void *exec_binary_handle = dlopen(exec_file_c, RTLD_LAZY);
	
	// (*env)->ReleaseStringUTFChars(env, ldLibraryPath, ld_library_path_c);
	(*env)->ReleaseStringUTFChars(env, execFile, exec_file_c);
	
	char *exec_error_c = dlerror();
	if (exec_error_c != NULL) {
		LOGE("Error: %s", exec_error_c);
		(*env)->ThrowNew(env, exception_cls, exec_error_c);
		return -1;
	}
	
	Main_Function_t Main_Function;
	Main_Function = (Main_Function_t) dlsym(exec_binary_handle, "main");
	
	exec_error_c = dlerror();
	if (exec_error_c != NULL) {
		LOGE("Error: %s", exec_error_c);
		(*env)->ThrowNew(env, exception_cls, exec_error_c);
		return -1;
	}
	
	int cmd_argv = (*env)->GetArrayLength(env, cmdArgs);
	char **cmd_args_c = convert_to_char_array(env, cmdArgs);
	int result = Main_Function(cmd_argv, cmd_args_c);
	free_char_array(env, cmdArgs, cmd_args_c);
	return result;
}

JNIEnv* get_attached_env(JavaVM* jvm) {
    JNIEnv *jvm_env = NULL;
    jint env_result = (*jvm)->GetEnv(jvm, (void**)&jvm_env, JNI_VERSION_1_4);
    if(env_result == JNI_EDETACHED) {
        env_result = (*jvm)->AttachCurrentThread(jvm, &jvm_env, NULL);
    }
    if(env_result != JNI_OK) {
        printf("get_attached_env failed: %i\n", env_result);
        return NULL;
    }
    return jvm_env;
}

// METHOD 2
/*
JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_executeForkedBinary(JNIEnv *env, jclass clazz, jobjectArray cmdArgs) {
	int x, status;
	x = fork();
	if (x > 0) {
		wait(&status);
	} else {
		execvpe();
	}
	return status;
}
*/

// WARNING: This does not release the global ref, this can be a memory leak
JNIEXPORT jstring JNICALL
Java_net_kdt_pojavlaunch_Tools_jObjectToString(JNIEnv *env, jclass clazz, jobject object) {
    if (object == NULL) {
        return NULL;
    }

    jobject globalRef = (*env)->NewGlobalRef(env, object);
    if (globalRef == NULL) {
        return NULL;
    }

    char buf[32];
    snprintf(buf, sizeof(buf), "%p", globalRef);

    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jlong JNICALL
Java_net_kdt_pojavlaunch_Tools_getJavaVMPointer(JNIEnv *env, jclass clazz) {
	JavaVM *vm;
	if ((*env)->GetJavaVM(env, &vm) != JNI_OK) {
		return -1;
	}

	return (jlong)(uintptr_t)vm;
}