#include "vape421_native.h"
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <limits.h>

static volatile LONG g_attempted = 0;

void vape_log(const wchar_t *format, ...) {
    wchar_t normalized[2048], message[4096];
    size_t i = 0, j = 0;
    va_list arguments;
    /* MSVC's %hs means a narrow string. POSIX wide printf uses %s. */
    while (format[i] && j + 1 < sizeof(normalized) / sizeof(*normalized)) {
        if (format[i] == L'%' && format[i + 1] == L'h' && format[i + 2] == L's') {
            normalized[j++] = L'%';
            normalized[j++] = L's';
            i += 3;
        } else {
            normalized[j++] = format[i++];
        }
    }
    normalized[j] = 0;
    va_start(arguments, format);
    int result = vswprintf(message, sizeof(message) / sizeof(*message), normalized, arguments);
    va_end(arguments);
    if (result >= 0) fprintf(stderr, "[Vape421 Linux] %ls\n", message);
    else fputs("[Vape421 Linux] log formatting failed\n", stderr);
}

void vape_log_pending_exception(JNIEnv *env, const wchar_t *context) {
    vape_log(L"%ls failed", context);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

static jobject client_loader(JNIEnv *env) {
    jint count = 0;
    jthread *threads = NULL;
    jobject loader = NULL;
    if ((*g_jvmti)->GetAllThreads(g_jvmti, &count, &threads) != JVMTI_ERROR_NONE)
        return NULL;
    for (jint i = 0; i < count; ++i) {
        jvmtiThreadInfo info;
        memset(&info, 0, sizeof(info));
        if ((*g_jvmti)->GetThreadInfo(g_jvmti, threads[i], &info) == JVMTI_ERROR_NONE) {
            if (loader == NULL && info.name != NULL &&
                    strcmp(info.name, "Client thread") == 0 && info.context_class_loader != NULL)
                loader = (*env)->NewLocalRef(env, info.context_class_loader);
            if (info.name) (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)info.name);
            if (info.thread_group) (*env)->DeleteLocalRef(env, info.thread_group);
            if (info.context_class_loader) (*env)->DeleteLocalRef(env, info.context_class_loader);
        }
        (*env)->DeleteLocalRef(env, threads[i]);
    }
    if (threads) (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)threads);
    return loader;
}

static jclass load_class(JNIEnv *env, jobject loader, const char *name) {
    jclass type = (*env)->FindClass(env, "java/lang/ClassLoader");
    if (!type) return NULL;
    jmethodID method = (*env)->GetMethodID(env, type, "loadClass",
            "(Ljava/lang/String;)Ljava/lang/Class;");
    if (!method) return NULL;
    jstring text = (*env)->NewStringUTF(env, name);
    if (!text) return NULL;
    jclass result = (jclass)(*env)->CallObjectMethod(env, loader, method, text);
    return (*env)->ExceptionCheck(env) ? NULL : result;
}

static int add_payload(JNIEnv *env, jobject loader, const char *path) {
    jclass file_type = (*env)->FindClass(env, "java/io/File");
    if (!file_type) return 0;
    jmethodID init = (*env)->GetMethodID(env, file_type, "<init>", "(Ljava/lang/String;)V");
    jmethodID to_uri = (*env)->GetMethodID(env, file_type, "toURI", "()Ljava/net/URI;");
    jclass uri_type = (*env)->FindClass(env, "java/net/URI");
    if (!init || !to_uri || !uri_type) return 0;
    jmethodID to_url = (*env)->GetMethodID(env, uri_type, "toURL", "()Ljava/net/URL;");
    jclass loader_type = (*env)->GetObjectClass(env, loader);
    if (!to_url || !loader_type) return 0;
    /* Forge 1.8.9's LaunchClassLoader has public addURL. No child loader. */
    jmethodID add_url = (*env)->GetMethodID(env, loader_type, "addURL", "(Ljava/net/URL;)V");
    if (!add_url) return 0;
    jstring text = (*env)->NewStringUTF(env, path);
    if (!text) return 0;
    jobject file = (*env)->NewObject(env, file_type, init, text);
    if (!file || (*env)->ExceptionCheck(env)) return 0;
    jobject uri = (*env)->CallObjectMethod(env, file, to_uri);
    if (!uri || (*env)->ExceptionCheck(env)) return 0;
    jobject url = (*env)->CallObjectMethod(env, uri, to_url);
    if (!url || (*env)->ExceptionCheck(env)) return 0;
    (*env)->CallVoidMethod(env, loader, add_url, url);
    return !(*env)->ExceptionCheck(env);
}

JNIEXPORT jint JNICALL Agent_OnAttach(JavaVM *vm, char *options, void *reserved) {
    JNIEnv *env = NULL;
    jvmtiEnv *probe = NULL;
    jvmtiCapabilities capabilities;
    jobject loader;
    jclass bootstrap, bridge;
    jmethodID validate, schedule;
    char path[PATH_MAX];
    (void)reserved;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    if (options != NULL && strcmp(options, "probe") == 0) {
        if ((*vm)->GetEnv(vm, (void **)&probe, JVMTI_VERSION_1_2) != JNI_OK) return JNI_ERR;
        memset(&capabilities, 0, sizeof(capabilities));
        jvmtiError error = (*probe)->GetPotentialCapabilities(probe, &capabilities);
        vape_log(L"probe pid=%d, redefine=%d, retransform=%d; no payload loaded",
                (int)getpid(), capabilities.can_redefine_classes, capabilities.can_retransform_classes);
        (*probe)->DisposeEnvironment(probe);
        return error == JVMTI_ERROR_NONE ? JNI_OK : JNI_ERR;
    }
    if (!options || options[0] != '/' || !realpath(options, path) || access(path, R_OK)) {
        vape_log(L"options must be an absolute readable payload JAR path, or 'probe'");
        return JNI_ERR;
    }
    if (InterlockedCompareExchange(&g_attempted, 1, 0) != 0) {
        vape_log(L"an attach was already attempted; restart the target before retrying");
        return JNI_ERR;
    }
    if ((*env)->PushLocalFrame(env, 128) != JNI_OK) return JNI_ERR;
    if (vape_initialize_jvmti(vm) != JNI_OK) goto failed;
    memset(&capabilities, 0, sizeof(capabilities));
    if ((*g_jvmti)->GetCapabilities(g_jvmti, &capabilities) != JVMTI_ERROR_NONE ||
            !capabilities.can_redefine_classes || !capabilities.can_retransform_classes) {
        vape_log(L"required redefine/retransform capabilities are unavailable");
        goto failed;
    }
    loader = client_loader(env);
    if (!loader) {
        vape_log(L"no Client thread; wait for the Forge main menu before attaching");
        goto failed;
    }
    /* Validate the loader family before adding any payload URL. */
    jclass launch_type = load_class(env, loader, "net.minecraft.launchwrapper.LaunchClassLoader");
    if (!launch_type || !(*env)->IsInstanceOf(env, loader, launch_type)) goto failed;
    if (!add_payload(env, loader, path)) goto failed;
    bootstrap = load_class(env, loader, "gg.vape.runtime.LinuxBootstrap");
    if (!bootstrap || (*env)->ExceptionCheck(env)) goto failed;
    validate = (*env)->GetStaticMethodID(env, bootstrap, "validate", "()V");
    if (!validate) goto failed;
    (*env)->CallStaticVoidMethod(env, bootstrap, validate);
    if ((*env)->ExceptionCheck(env)) goto failed;
    bridge = load_class(env, loader, "gg.vape.runtime.NativeBridge");
    if (!bridge || (*env)->ExceptionCheck(env) ||
            vape_register_native_bridge(env, bridge) != JNI_OK) goto failed;
    schedule = (*env)->GetStaticMethodID(env, bootstrap, "schedule", "()V");
    if (!schedule) goto failed;
    (*env)->CallStaticVoidMethod(env, bootstrap, schedule);
    if ((*env)->ExceptionCheck(env)) goto failed;
    vape_log(L"bootstrap queued on game thread; check game log for completion");
    (*env)->PopLocalFrame(env, NULL);
    return JNI_OK;
failed:
    vape_log_pending_exception(env, L"Linux attach");
    vape_log(L"restart the test instance before retrying; attach is not transactional");
    (*env)->PopLocalFrame(env, NULL);
    return JNI_ERR;
}

/* System.load from the Forge mod uses the caller's LaunchClassLoader. This
 * entry point registers the existing bridge without attaching to a process. */
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env = NULL;
    jclass bridge;
    jvmtiCapabilities capabilities;
    (void)reserved;
    if (InterlockedCompareExchange(&g_attempted, 1, 0) != 0) return JNI_ERR;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    if ((*env)->PushLocalFrame(env, 128) != JNI_OK) return JNI_ERR;
    if (vape_initialize_jvmti(vm) != JNI_OK) goto failure;
    memset(&capabilities, 0, sizeof(capabilities));
    if ((*g_jvmti)->GetCapabilities(g_jvmti, &capabilities) != JVMTI_ERROR_NONE ||
            !capabilities.can_redefine_classes || !capabilities.can_retransform_classes) {
        vape_log(L"required redefine/retransform capabilities are unavailable");
        goto failure;
    }
    bridge = (*env)->FindClass(env, "gg/vape/runtime/NativeBridge");
    if (!bridge || vape_register_native_bridge(env, bridge) != JNI_OK) goto failure;
    vape_log(L"Forge mod JNI bridge ready; no process attach used");
    (*env)->PopLocalFrame(env, NULL);
    return JNI_VERSION_1_8;
failure:
    vape_log_pending_exception(env, L"Forge mod JNI_OnLoad");
    (*env)->PopLocalFrame(env, NULL);
    return JNI_ERR;
}
