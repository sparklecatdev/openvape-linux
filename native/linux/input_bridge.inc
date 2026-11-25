/* Included by native_bridge.c, using the payload's class loader, never an
 * Attach Listener thread's FindClass lookup for game classes. */
static jclass g_linux_input = NULL;

static jclass linux_input_class(JNIEnv *env, jclass bridge) {
    jclass class_type, loader_type, helper;
    jmethodID get_loader, load_class;
    jobject loader;
    jstring name;
    if (g_linux_input != NULL) return g_linux_input;
    class_type = (*env)->FindClass(env, "java/lang/Class");
    loader_type = (*env)->FindClass(env, "java/lang/ClassLoader");
    if (class_type == NULL || loader_type == NULL) return NULL;
    get_loader = (*env)->GetMethodID(env, class_type, "getClassLoader",
            "()Ljava/lang/ClassLoader;");
    load_class = (*env)->GetMethodID(env, loader_type, "loadClass",
            "(Ljava/lang/String;)Ljava/lang/Class;");
    if (get_loader == NULL || load_class == NULL) return NULL;
    loader = (*env)->CallObjectMethod(env, bridge, get_loader);
    if ((*env)->ExceptionCheck(env) || loader == NULL) return NULL;
    name = (*env)->NewStringUTF(env, "gg.vape.runtime.LinuxInputBridge");
    if (name == NULL) return NULL;
    helper = (jclass)(*env)->CallObjectMethod(env, loader, load_class, name);
    if (!(*env)->ExceptionCheck(env) && helper != NULL) {
        g_linux_input = (jclass)(*env)->NewGlobalRef(env, helper);
    }
    (*env)->DeleteLocalRef(env, name);
    (*env)->DeleteLocalRef(env, loader);
    (*env)->DeleteLocalRef(env, class_type);
    (*env)->DeleteLocalRef(env, loader_type);
    if (helper != NULL) (*env)->DeleteLocalRef(env, helper);
    return g_linux_input;
}

static jmethodID linux_input_method(JNIEnv *env, jclass bridge,
        const char *name, const char *signature) {
    jclass helper = linux_input_class(env, bridge);
    return helper == NULL ? NULL : (*env)->GetStaticMethodID(
            env, helper, name, signature);
}

static void JNICALL native_smd(JNIEnv *env, jclass bridge, jint mask, jint msg) {
    (void)bridge; (void)mask; (void)msg;
    throw_new(env, "java/lang/UnsupportedOperationException",
            "Linux port: synthetic mouse messages are not implemented");
}

static jshort JNICALL native_gks(JNIEnv *env, jclass bridge, jint key) {
    jmethodID method = linux_input_method(env, bridge, "keyState", "(I)S");
    if (method == NULL) return 0;
    jshort result = (*env)->CallStaticShortMethod(env, g_linux_input, method, key);
    return (*env)->ExceptionCheck(env) ? 0 : result;
}

static jstring JNICALL native_gkn(JNIEnv *env, jclass bridge, jlong data) {
    jmethodID method = linux_input_method(env, bridge, "keyName",
            "(J)Ljava/lang/String;");
    if (method == NULL) return NULL;
    jstring result = (jstring)(*env)->CallStaticObjectMethod(env, g_linux_input, method, data);
    return (*env)->ExceptionCheck(env) ? NULL : result;
}

static jint JNICALL native_mvk(JNIEnv *env, jclass bridge, jint code, jint mode) {
    jmethodID method = linux_input_method(env, bridge, "mapKey", "(II)I");
    if (method == NULL) return 0;
    jint result = (*env)->CallStaticIntMethod(env, g_linux_input, method, code, mode);
    return (*env)->ExceptionCheck(env) ? 0 : result;
}

static void JNICALL native_cpy(JNIEnv *env, jclass bridge, jstring text) {
    jmethodID method = linux_input_method(env, bridge, "copyText",
            "(Ljava/lang/String;)V");
    if (method != NULL) {
        (*env)->CallStaticVoidMethod(env, g_linux_input, method, text);
        (void)(*env)->ExceptionCheck(env);
    }
}
