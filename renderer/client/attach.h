#pragma once
// Android renames a thread that joins its virtual machine without a name to "Thread-7" or the like.
// It did that to the game's own thread. Then nothing knew it any more: threads.h goes by names, and
// took away its priority. So join with the name that the thread already has.
#include <jni.h>
#include <sys/prctl.h>
inline jint attachNamed(JavaVM* vm,JNIEnv** env){
    char name[16]{};
    prctl(PR_GET_NAME,name);
    JavaVMAttachArgs args{JNI_VERSION_1_6,name[0]?name:nullptr,nullptr};
    return vm->AttachCurrentThread(env,&args);
}
