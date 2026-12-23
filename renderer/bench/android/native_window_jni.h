#pragma once
// The benchmark has no window. It draws into an EGL pbuffer of the size of one.
#include <EGL/egl.h>
#include <jni.h>
struct ANativeWindow;
inline ANativeWindow* ANativeWindow_fromSurface(JNIEnv*,jobject){return nullptr;}
inline void ANativeWindow_release(ANativeWindow*){}
inline EGLSurface benchSurface(EGLDisplay display,EGLConfig config){
    const EGLint size[]={EGL_WIDTH,854,EGL_HEIGHT,480,EGL_NONE};
    return eglCreatePbufferSurface(display,config,size);
}
#define eglCreateWindowSurface(display,config,window,attributes) benchSurface(display,config)
// Without a GPU, drawing takes far longer than everything that is measured here. So the
// benchmark can leave out what the GPU would do, and still makes all other calls.
#include <GLES3/gl32.h>
inline bool benchSkip=false;
inline void benchElements(GLenum mode,GLsizei n,GLenum type,const void* at){if(!benchSkip) glDrawElements(mode,n,type,at);}
inline void benchInstanced(GLenum mode,GLsizei n,GLenum type,const void* at,GLsizei times){if(!benchSkip) glDrawElementsInstanced(mode,n,type,at,times);}
inline void benchArrays(GLenum mode,GLint first,GLsizei n){if(!benchSkip) glDrawArrays(mode,first,n);}
#define glDrawElements benchElements
#define glDrawElementsInstanced benchInstanced
#define glDrawArrays benchArrays
#undef EGL_WINDOW_BIT
#define EGL_WINDOW_BIT 0
