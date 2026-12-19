//
// Created by Judge on 12/23/2021.
//
#include <thread>
#include <atomic>
#include <jni.h>

// QuestCraft's shutdown hook asks Unity to resume. This launcher has no Unity
// session and must not restart OpenXR or touch EGL while Minecraft tears down.
extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_restartUnitySession(JNIEnv*, jclass) {}

// Only the Vivecraft client thread may mutate VRState. The panel posts a single request.
enum SwitchState { UNAVAILABLE, READY, REQUESTED, CONNECTING };
static std::atomic<int> switchState{UNAVAILABLE};

extern "C" JNIEXPORT jboolean JNICALL
Java_pojlib_util_VLoader_requestVr(JNIEnv*, jclass) {
    int ready = READY;
    return switchState.compare_exchange_strong(ready, REQUESTED);
}

extern "C" JNIEXPORT jint JNICALL
Java_pojlib_util_VLoader_switchState(JNIEnv*, jclass) {
    return switchState.load();
}

extern "C" JNIEXPORT void JNICALL
Java_pojlib_util_VLoader_cancelRequest(JNIEnv*, jclass) {
    int pending = REQUESTED;
    switchState.compare_exchange_strong(pending, UNAVAILABLE);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_vivecraft_util_VLoader_voxyquestEnableVr(JNIEnv*, jclass, jboolean enabled, jboolean allowed) {
    int state = switchState.load(std::memory_order_relaxed);
    if (enabled || !allowed) {
        if (state != UNAVAILABLE && state != CONNECTING) switchState.store(UNAVAILABLE);
        return enabled;
    }
    if (state == REQUESTED && switchState.compare_exchange_strong(state, CONNECTING)) return JNI_TRUE;
    if (state == UNAVAILABLE || state == CONNECTING) switchState.store(READY);
    return JNI_FALSE;
}
#include <string>
#include <errno.h>
#include <android/hardware_buffer.h>
#include <fcntl.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
#include <vulkan/vulkan_android.h>
#include <environ/environ.h>
#include <GLES3/gl32.h>
#include <EGL/egl.h>
#include <openxr/openxr.h>
#include "log.h"

extern "C"
JNIEXPORT jlong JNICALL
Java_org_vivecraft_util_VLoader_getEGLDisplay(JNIEnv* env, jclass clazz) {
    return reinterpret_cast<jlong>(eglGetCurrentDisplay());
}

extern "C"
JNIEXPORT jlong JNICALL
Java_org_vivecraft_util_VLoader_getEGLContext(JNIEnv* env, jclass clazz) {
    return reinterpret_cast<jlong>(eglGetCurrentContext());
}

extern "C"
JNIEXPORT jlong JNICALL
Java_org_vivecraft_util_VLoader_getEGLConfig(JNIEnv* env, jclass clazz) {
    // OpenXR requires the configuration belonging to the current context.
    // A new eglChooseConfig call can select an incompatible config.
    EGLDisplay display = eglGetCurrentDisplay();
    EGLContext context = eglGetCurrentContext();
    EGLint configId = 0;
    EGLConfig cfg = nullptr;
    EGLint count = 0;
    if (display == EGL_NO_DISPLAY || context == EGL_NO_CONTEXT ||
        !eglQueryContext(display, context, EGL_CONFIG_ID, &configId)) {
        return 0;
    }
    const EGLint attributes[] = {EGL_CONFIG_ID, configId, EGL_NONE};
    if (!eglChooseConfig(display, attributes, &cfg, 1, &count) || count != 1) {
        return 0;
    }
    return reinterpret_cast<jlong>(cfg);
}

extern "C"
JNIEXPORT jlong JNICALL
Java_org_vivecraft_util_VLoader_getDalvikVM(JNIEnv* env, jclass clazz) {
    return reinterpret_cast<jlong>(pojav_environ->dalvikJavaVMPtr);
}

// Vivecraft calls this from HotSpot. Use ART's JNIEnv for Android objects.
static jobject xrActivity = nullptr;
extern "C"
JNIEXPORT jlong JNICALL
Java_org_vivecraft_util_VLoader_getDalvikActivity(JNIEnv* env, jclass clazz) {
    if (xrActivity) return reinterpret_cast<jlong>(xrActivity);
    JNIEnv* art = nullptr;
    JavaVM* vm = pojav_environ->dalvikJavaVMPtr;
    jobject host = pojav_environ->activity;
    if (!host || !vm || vm->AttachCurrentThread(&art, nullptr) != JNI_OK)
        return reinterpret_cast<jlong>(host);
    jclass type = art->GetObjectClass(host);
    jmethodID acquire = art->GetMethodID(type, "acquireXrActivity", "()Landroid/app/Activity;");
    jobject presentation = acquire ? art->CallObjectMethod(host, acquire) : nullptr;
    if (art->ExceptionCheck()) {
        art->ExceptionDescribe();
        art->ExceptionClear();
        presentation = nullptr;
    }
    if (presentation) {
        xrActivity = art->NewGlobalRef(presentation);
        art->DeleteLocalRef(presentation);
    }
    art->DeleteLocalRef(type);
    return reinterpret_cast<jlong>(xrActivity ? xrActivity : host);
}

extern "C"
JNIEXPORT void JNICALL
Java_org_vivecraft_util_VLoader_setupAndroid(JNIEnv* env, jclass clazz) {
    JNIEnv *newEnv;
    pojav_environ->dalvikJavaVMPtr->AttachCurrentThread(&newEnv, NULL);
    jclass apiClass = pojav_environ->apiClass;
    jfieldID fieldID = newEnv->GetStaticFieldID(apiClass, "gameReady", "Z");
    newEnv->SetStaticBooleanField(apiClass, fieldID, true);
}

extern "C"
JNIEXPORT void JNICALL
Java_pojlib_util_VLoader_setAndroidInitInfo(JNIEnv *env, jclass clazz, jobject ctx) {
    pojav_environ->activity = env->NewGlobalRef(ctx);
}