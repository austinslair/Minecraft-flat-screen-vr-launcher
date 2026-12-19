#include "scene.h"
#include "session.h"
struct Valley {
    static constexpr bool singlePass=false;
    Scene scene;
    bool init(JNIEnv* env,jobject activity,XrInstance,XrSession) {
        if (!scene.init()) {
            INFO("Compatibility scene initialization failed: %s",scene.error.c_str());
            return false;
        }
        if(!scene.beaconMesh.init(beacon::vertex,beacon::fragment,scene.error,voxy::Format::Block)){
            INFO("Beacon init failed %s",scene.error.c_str());
            return false;
        }
        jclass type=env->GetObjectClass(activity);
        jmethodID upload=env->GetMethodID(type,"uploadSection","()V");
        env->DeleteLocalRef(type);
        voxy::destination=&scene.beaconMesh;
        if(upload) env->CallVoidMethod(activity,upload);
        voxy::destination=nullptr;
        if(env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
            INFO("%s","Java mesh upload failed");
            return false;
        }
        if(scene.beaconMesh.count<6) return false;
        INFO("Section ready: %d visible block faces",scene.beaconMesh.count/6);
        return true;
    }
    void reset(){scene.timing.reset();}
    XrResult frame(voxy::Stereo& renderer,bool& sent,bool){
        return renderer.frame(Scene::draw,&scene,sent);
    }
    void report(int hz,double rate,double gap){
        INFO("CPU %.1f GPU %.1f ms, chunks %u",scene.timing.cpu()/10.,scene.timing.gpu()/10.,scene.nextChunk-8);
        scene.results(hz,int(std::round(rate)),int(std::round(10*gap)));
    }
};
extern "C" void ANativeActivity_onCreate(ANativeActivity* app, void*,size_t){
    createSession<Valley>(app);
}
