#include <jni.h>
#include "mesh.h"

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_uploadDirect(JNIEnv* env,jclass,jobject v,jobject tex,jint w,jint h,jint stride) {
    if(!voxy::destination) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),"No render-thread upload target");
        return;
    }
    auto bytes=env->GetDirectBufferCapacity(v);
    auto size=env->GetDirectBufferCapacity(tex);
    auto vertices=env->GetDirectBufferAddress(v);
    auto pixels=env->GetDirectBufferAddress(tex);
    if(!vertices || !pixels || bytes<=0 || bytes>INT32_MAX || stride!=voxy::destination->stride || stride<=0 || bytes%(4*stride) ||
       w<=0 || h<=0 || size<=0 || size%4 || size/4!=jlong(w)*h) {
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"),"Invalid mesh buffers");
        return;
    }
    if(!voxy::destination->upload(vertices,bytes,pixels,w,h))
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),"GLES upload failed");
}
