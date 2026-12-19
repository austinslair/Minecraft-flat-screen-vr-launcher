#include "../quest/session.h"
#include "controls.h"

struct Explorer {
    static constexpr bool singlePass=true;
    voxy::World world;
    voxy::Landscape land;
    voxy::Controls controls;
    voxy::Motion motion;
    GLuint atlas=0;
    ~Explorer(){ if(atlas) glDeleteTextures(1,&atlas); }
    bool init(JNIEnv* env,jobject activity,XrInstance instance,XrSession session){
        jclass cls=env->GetObjectClass(activity);
        auto method=env->GetMethodID(cls,"getFilesDir","()Ljava/io/File;");
        jobject dir=env->CallObjectMethod(activity,method);
        auto file=env->GetObjectClass(dir);
        auto path=static_cast<jstring>(env->CallObjectMethod(dir,env->GetMethodID(file,"getAbsolutePath","()Ljava/lang/String;")));
        if(env->ExceptionCheck() || !path) return false;
        auto chars=env->GetStringUTFChars(path,nullptr);
        if(!chars) return false;
        std::string root(chars);
        env->ReleaseStringUTFChars(path,chars);
        if(!land.load(root+"/columns.bin")) return false;
        unsigned char pixels[80*16*4];
        std::ifstream input(root+"/atlas.rgba",std::ios::binary);
        if(!input.read(reinterpret_cast<char*>(pixels),sizeof pixels)) return false;
        glGenTextures(1,&atlas);
        glBindTexture(GL_TEXTURE_2D,atlas);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,80,16,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL,3);
        glGenerateMipmap(GL_TEXTURE_2D);
        std::string error;
        if(!world.init(atlas,error)){INFO("World shader error %s",error.c_str());return false;}
        motion.position.y=land.floorAt(24,24)+2.25f;
        voxy::Stream stream;
        if(!land.build(stream) || stream.drain(world,{1,int(motion.position.y)/16,1},256,64u<<20)<1) return false;
        INFO("Loaded %zu resident terrain sections",stream.count());
        if(!controls.attach(instance,session)){INFO("%s","Touch bindings failed");return false;}
        return true;
    }
    void reset(){motion.reset();}
    static bool draw(void* ptr,const XrView (&eyes)[2],XrTime time) noexcept {
        auto& app=*static_cast<Explorer*>(ptr);
        XrView local[2]{};
        app.motion.update(app.land,eyes,time,local);
        app.world.locate(app.motion.position);
        constexpr GLfloat sky[]={.50f,.72f,.92f,1};
        glClearBufferfv(GL_COLOR,0,sky);
        glEnable(GL_CULL_FACE);
        return voxy::World::draw(&app.world,local,time);
    }
    XrResult frame(voxy::Stereo& renderer,bool& sent,bool focused){
        controls.sample(motion,focused);
        return renderer.frame(draw,this,sent);
    }
    void report(int,double,double){}
};
extern "C" void ANativeActivity_onCreate(ANativeActivity* activity,void*,size_t){
    createSession<Explorer>(activity);
}
