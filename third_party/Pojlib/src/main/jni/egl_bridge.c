#include <jni.h>
#include <assert.h>
#include <dlfcn.h>

#include <stdbool.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/types.h>
#include <unistd.h>

#include <EGL/egl.h>

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/rect.h>
#include <string.h>
#include <pthread.h>
#include "utils.h"
#include "environ/environ.h"
#include "GL/gl.h"

typedef EGLDisplay eglGetDisplay_t (EGLNativeDisplayType display_id);
typedef EGLBoolean eglInitialize_t (EGLDisplay dpy, EGLint *major, EGLint *minor);
typedef EGLBoolean eglChooseConfig_t (EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config);
typedef EGLBoolean eglGetConfigAttrib_t (EGLDisplay dpy, EGLConfig config, EGLint attribute, EGLint *value);
typedef EGLBoolean eglBindAPI_t (EGLenum api);
typedef EGLSurface eglCreatePbufferSurface_t (EGLDisplay dpy, EGLConfig config, const EGLint *attrib_list);
typedef EGLContext eglCreateContext_t (EGLDisplay dpy, EGLConfig config, EGLContext share_context, const EGLint *attrib_list);
typedef EGLBoolean eglMakeCurrent_t (EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx);
typedef EGLint eglGetError_t (void);
typedef EGLBoolean eglSwapBuffers_t (EGLDisplay dpy, EGLSurface surface);
typedef EGLBoolean eglSwapInterval_t (EGLDisplay dpy, EGLint interval);
typedef __eglMustCastToProperFunctionPointerType eglGetProcAddress_t (const char *procname);

eglGetDisplay_t* eglGetDisplay_p;
eglInitialize_t* eglInitialize_p;
eglChooseConfig_t* eglChooseConfig_p;
eglGetConfigAttrib_t* eglGetConfigAttrib_p;
eglBindAPI_t* eglBindAPI_p;
eglCreatePbufferSurface_t* eglCreatePbufferSurface_p;
eglCreateContext_t* eglCreateContext_p;
eglMakeCurrent_t* eglMakeCurrent_p;
eglGetError_t* eglGetError_p;
eglSwapBuffers_t* eglSwapBuffers_p;
eglSwapInterval_t* eglSwapInterval_p;
eglGetProcAddress_t* eglGetProcAddress_p;

EGLContext xrEglContext;
EGLDisplay xrEglDisplay;
EGLSurface xrEglSurface;
EGLConfig xrConfig;

void* gbuffer;
static ANativeWindow* flatWindow = NULL;
static atomic_bool windowDetached = false;
static atomic_bool vrMirrorDetached = false;

JNIEXPORT void JNICALL Java_pojlib_util_FlatDisplay_detachNative(JNIEnv* env, jclass clazz) {
    atomic_store(&windowDetached, true);
}

JNIEXPORT void JNICALL Java_pojlib_util_FlatDisplay_attachNative(JNIEnv* env, jclass clazz,
        jobject surface, jint width, jint height) {
    if (flatWindow != NULL) {
        savedWidth = width;
        savedHeight = height;
        return;
    }
    flatWindow = ANativeWindow_fromSurface(env, surface);
    atomic_store(&vrMirrorDetached, false);
    savedWidth = width;
    savedHeight = height;
}


void pojav_openGLOnLoad() {
}
void pojav_openGLOnUnload() {

}

void pojavTerminate() {
}

void dlsym_egl() {
    // The renderer supplies EGL too, so contexts and surfaces are ones it knows about.
    const char* eglLib = getenv("POJAVEXEC_EGL");
    void* handle = dlopen(eglLib && *eglLib ? eglLib : "libltw.so", RTLD_NOW);
    if (!handle) {
        printf("EGLBridge: Error loading %s: %s\n", eglLib ? eglLib : "libltw.so", dlerror());
        return;
    }
    eglGetProcAddress_p = (eglGetProcAddress_t*) dlsym(handle, "eglGetProcAddress");
    if (!eglGetProcAddress_p) return;
    eglGetDisplay_p = (eglGetDisplay_t*) eglGetProcAddress_p("eglGetDisplay");
    eglInitialize_p = (eglInitialize_t*) eglGetProcAddress_p("eglInitialize");
    eglChooseConfig_p = (eglChooseConfig_t*) eglGetProcAddress_p("eglChooseConfig");
    eglGetConfigAttrib_p = (eglGetConfigAttrib_t*) eglGetProcAddress_p("eglGetConfigAttrib");
    eglBindAPI_p = (eglBindAPI_t*) eglGetProcAddress_p("eglBindAPI");
    eglCreatePbufferSurface_p = (eglCreatePbufferSurface_t*) eglGetProcAddress_p("eglCreatePbufferSurface");
    eglCreateContext_p = (eglCreateContext_t*) eglGetProcAddress_p("eglCreateContext");
    eglMakeCurrent_p = (eglMakeCurrent_t*) eglGetProcAddress_p("eglMakeCurrent");
    eglGetError_p = (eglGetError_t*) eglGetProcAddress_p("eglGetError");
    eglSwapBuffers_p = (eglSwapBuffers_t*) eglGetProcAddress_p("eglSwapBuffers");
    eglSwapInterval_p = (eglSwapInterval_t*) eglGetProcAddress_p("eglSwapInterval");
}

void* pojavGetCurrentContext() {
    // GLFW's current context belongs to the calling thread. NeoForge's early
    // loading window renders on a worker thread before handing it to Minecraft.
    return eglGetCurrentContext();
}

int xrEglInit() {
    dlsym_egl();
    if (!eglGetDisplay_p || !eglInitialize_p || !eglChooseConfig_p) return 0;

    if (xrEglDisplay == NULL || xrEglDisplay == EGL_NO_DISPLAY) {
        xrEglDisplay = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
        if (xrEglDisplay == EGL_NO_DISPLAY) {
            printf("EGLBridge: Error eglGetDefaultDisplay() failed: %p\n", eglGetError_p());
            return 0;
        }
    }

    printf("EGLBridge: Initializing\n");
    // printf("EGLBridge: ANativeWindow pointer = %p\n", androidWindow);
    //(*env)->ThrowNew(env,(*env)->FindClass(env,"java/lang/Exception"),"Trace exception");
    if (!eglInitialize_p(xrEglDisplay, NULL, NULL)) {
        printf("EGLBridge: Error eglInitialize() failed: 0x%x\n", eglGetError_p());
        return 0;
    }

    const EGLint attribs[] = {
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, flatWindow ? 0 : 8,
            // Minecraft required on initial 24
            EGL_DEPTH_SIZE, 24,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL_SURFACE_TYPE, flatWindow ? (EGL_WINDOW_BIT | EGL_PBUFFER_BIT) : EGL_PBUFFER_BIT,
            EGL_NONE
    };

    EGLint num_configs;
    EGLint vid;

    if (!eglChooseConfig_p(xrEglDisplay, attribs, &xrConfig, 1, &num_configs)) {
        printf("EGLBridge: Error couldn't get an EGL visual config: 0x%x\n", eglGetError_p());
        return 0;
    }

    assert(xrConfig);
    assert(num_configs > 0);

    if (!eglGetConfigAttrib_p(xrEglDisplay, xrConfig, EGL_NATIVE_VISUAL_ID, &vid)) {
        printf("EGLBridge: Error eglGetConfigAttrib() failed: 0x%x\n", eglGetError_p());
        return 0;
    }

    eglBindAPI_p(EGL_OPENGL_ES_API);

    if (flatWindow) {
        ANativeWindow_setBuffersGeometry(flatWindow, 0, 0, vid);
        EGLSurface (*createWindow)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*) =
            (EGLSurface (*)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*)) eglGetProcAddress_p("eglCreateWindowSurface");
        if (!createWindow) return 0;
        xrEglSurface = createWindow(xrEglDisplay, xrConfig, flatWindow, NULL);
    } else {
        xrEglSurface = eglCreatePbufferSurface_p(xrEglDisplay, xrConfig, (const EGLint[]){EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE});
    }
    if (!xrEglSurface) {
        printf("EGLBridge: Error eglCreatePbufferSurface failed: %d\n", eglGetError_p());
        return 0;
    }

    printf("Created pbuffersurface\n");

    printf("XREGLBridge: Initialized!\n");
    printf("XREGLBridge: ThreadID=%d\n", gettid());
    printf("XREGLBridge: XREGLDisplay=%p, XREGLSurface=%p\n",
/* window==0 ? EGL_NO_CONTEXT : */
           xrEglDisplay,
           xrEglSurface
    );

    return 1;
}

int pojavInit() {
    if (!flatWindow) { savedWidth = 1; savedHeight = 1; }
    printf("XREGLBridge: Thread name is %d\n", gettid());

    return xrEglInit();
}

void pojavSetWindowHint(int hint, int value) {
    // Stub
}


int32_t stride;
void pojavSwapBuffers() {
    // Once OpenXR owns presentation avoid a sequentially consistent write
    // to the cross-thread detach flag on every Minecraft frame.
    if (atomic_load_explicit(&vrMirrorDetached, memory_order_acquire)) return;
    // Surface destruction is notified on Android's UI thread. Move the EGL
    // context to an offscreen surface only here, on Minecraft's render thread.
    if (atomic_load(&windowDetached) && atomic_exchange(&windowDetached, false) && flatWindow) {
        const EGLint size[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        EGLSurface fallback = eglCreatePbufferSurface_p(xrEglDisplay, xrConfig, size);
        if (fallback != EGL_NO_SURFACE &&
            eglMakeCurrent_p(xrEglDisplay, fallback, fallback, xrEglContext)) {
            eglDestroySurface(xrEglDisplay, xrEglSurface);
            xrEglSurface = fallback;
            ANativeWindow_release(flatWindow);
            flatWindow = NULL;
            atomic_store(&vrMirrorDetached, true);
            return;
        } else if (fallback != EGL_NO_SURFACE) {
            eglDestroySurface(xrEglDisplay, fallback);
        }
    }
    eglSwapBuffers_p(xrEglDisplay, xrEglSurface);
}

bool locked = false;
void pojavMakeCurrent(void* window) {
    // Releasing a context requires *both* surfaces to be EGL_NO_SURFACE.
    // Keeping the pbuffer here makes eglMakeCurrent(EGL_NO_CONTEXT) fail with
    // EGL_BAD_MATCH, leaving NeoForge's early-window thread holding the context.
    EGLSurface surface = window ? xrEglSurface : EGL_NO_SURFACE;
    EGLBoolean success = eglMakeCurrent_p(
            xrEglDisplay,
            surface,
            surface,
            window ? (EGLContext) window : EGL_NO_CONTEXT
    );

    if (success == EGL_FALSE) {
        printf("XREGLBridge: Error: eglMakeCurrent() failed: 0x%x\n", eglGetError_p());
    } else if (window) {
        // Keep the context handle available for OpenXR even while the loading
        // window releases it between frames.
        xrEglContext = (EGLContext) window;
    }
}

JNIEXPORT JNICALL jlong
Java_pojlib_util_JREUtils_getEGLDisplayPtr(JNIEnv *env, jclass clazz) {
    return (jlong) &xrEglDisplay;
}

JNIEXPORT JNICALL jlong
Java_pojlib_util_JREUtils_getEGLContextPtr(JNIEnv *env, jclass clazz) {
    return (jlong) &xrEglContext;
}

JNIEXPORT JNICALL jlong
Java_pojlib_util_JREUtils_getEGLConfigPtr(JNIEnv *env, jclass clazz) {
    return (jlong) &xrConfig;
}

void* pojavCreateContext(void* contextSrc) {
    const EGLint ctx_attribs[] = {
            EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL_NONE
    };
    EGLContext* ctx = eglCreateContext_p(xrEglDisplay, xrConfig, contextSrc, ctx_attribs);

    printf("XREGLBridge: %p\n", ctx);
    return ctx;
}

JNIEXPORT JNICALL jlong
Java_org_lwjgl_opengl_GL_getGraphicsBufferAddr(JNIEnv *env, jobject thiz) {
    return (jlong) &gbuffer;
}
JNIEXPORT JNICALL jintArray
Java_org_lwjgl_opengl_GL_getNativeWidthHeight(JNIEnv *env, jobject thiz) {
    jintArray ret = (*env)->NewIntArray(env,2);
    jint arr[] = {savedWidth, savedHeight};
    (*env)->SetIntArrayRegion(env,ret,0,2,arr);
    return ret;
}
void pojavSwapInterval(int interval) {
    eglSwapInterval_p(xrEglDisplay, interval);
}
