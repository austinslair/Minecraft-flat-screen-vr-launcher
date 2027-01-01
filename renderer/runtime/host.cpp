#include <string>
#include <utility>
#include <vector>
#include <jni.h>
#include <dlfcn.h>
#include <unistd.h>
#include <thread>
#include <functional>
#include <pthread.h>
#include <cstdio>
#include <cstdlib>
#include "crash.h"
#include "threads.h"

namespace {
using std::string;
// Survive an abrupt VM exit without calling ART from a HotSpot thread.
thread_local string stageFile;
void stage(const string& name) {
    if(stageFile.empty()) return;
    const string tmp=stageFile+".tmp";
    if(auto file=std::fopen(tmp.c_str(),"w")) {
        std::fprintf(file,"%s\n",name.c_str());
        if(std::fclose(file)==0) std::rename(tmp.c_str(),stageFile.c_str());
    }
}

string launch(const string& root,const string& home,const string& natives,std::vector<string> session) {
    stageFile=root+"/stage";
    // Dedicated process. Keep relative Log4j and game paths in private storage.
    if(chdir(root.c_str())!=0) return "Cannot enter private game directory";
    string lib=home+"/lib/";
    setenv("JAVA_HOME",home.c_str(),1);
    setenv("HOME",root.c_str(),1);
    setenv("TMPDIR",root.c_str(),1);
    // Only what goes wrong with the sound device. For the session report.
    const string sounds=root+"/openal.log";
    unlink(sounds.c_str());
    setenv("ALSOFT_LOGFILE",sounds.c_str(),0);
    setenv("ALSOFT_LOGLEVEL","2",0);
    auto open=[&](const char* name){
        stage(string("Loading ")+name);
        return dlopen((lib+name).c_str(),RTLD_NOW|RTLD_GLOBAL);
    };
#ifdef __ANDROID__
    // Java 25 was linked with this one. Once loaded, the others find it by name.
    dlopen((natives+"/libc++_shared.so").c_str(),RTLD_NOW|RTLD_LOCAL);
    if(!open("libjli.so")) return dlerror();
#endif
#ifdef __ANDROID__
    // For mods that play music, see sound.cpp and musl.cpp. Java looks for its library only here.
    const string sound=lib+"libjsound.so";
    unlink(sound.c_str());
    if(symlink((natives+"/libjsound.so").c_str(),sound.c_str())!=0) std::fprintf(stderr,"No sound for Java\n");
    dlopen((natives+"/libc-musl-android.so").c_str(),RTLD_NOW|RTLD_LOCAL);
    if(!dlopen((natives+"/libvoxynames.so").c_str(),RTLD_NOW|RTLD_GLOBAL)) std::fprintf(stderr,"%s\n",dlerror());
#endif
    void* jvm=open("server/libjvm.so");
    if(!jvm) return dlerror();
#ifdef __ANDROID__
    for(auto name:{"libverify.so","libjava.so","libjimage.so","libzip.so","libnet.so","libnio.so"})
        if(!open(name)) return dlerror();
    // Java's font library needs this one, and Android does not search Java's folder for it.
    // Loaded once, it is found by name. Only mods draw with Java's fonts.
    dlopen((lib+"libfreetype.so").c_str(),RTLD_NOW|RTLD_LOCAL);
#endif
    using Create=jint(JNICALL *)(JavaVM**,void**,void*);
    auto create=reinterpret_cast<Create>(dlsym(jvm,"JNI_CreateJavaVM"));
    if(!create) return dlerror();
    // A world of 32 chunks needs 1.2 GB by itself. With 1.5 GB the game stood still for a
    // second again and again to clean up. Up to 16 chunks it still aims for 1.5 GB, see QuestLoop.
    long memory=long(sysconf(_SC_PHYS_PAGES))/1024*sysconf(_SC_PAGESIZE)/1024; // MB
    string heap="-Xmx"+string(memory>7000?"2560m":memory>5000?"2048m":"1536m");
    string options[]={"-Xms1g",heap,"-XX:SoftMaxHeapSize=1536m","-XX:ActiveProcessorCount=4","-Duser.dir="+root,"-Xrs","-Djava.awt.headless=true",
        "-XX:ErrorFile="+root+"/hotspot.log",
        "-Djava.home="+home,"-Djava.io.tmpdir="+root,"-Duser.home="+root,
        "-Djava.class.path="+root+"/bootstrap.jar:"+root+"/client.jar"};
    if(natives.empty()) return "Missing native libraries";
    string platform[]={"--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED","--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
        "-javaagent:"+root+"/bootstrap.jar","-Djava.library.path="+natives,"-Dorg.lwjgl.librarypath="+natives,
        "-Dorg.lwjgl.system.allocator=system","-Djna.boot.library.path="+natives,"-Djna.nosys=true"
#ifdef __aarch64__
        ,"-Dvoxy.quest=true"
#endif
    };
    std::vector<JavaVMOption> flags;
    for(auto& option:options) flags.push_back({option.data(),nullptr});
    for(auto& option:platform) flags.push_back({option.data(),nullptr});
    // Essential shares worlds over QUIC, but not on this kind of processor, as it does not bring the
    // library for it. The app does. Its other way is slower, and stays when the library cannot load.
    string quic="-Dessential.sps.quic=true";
#ifdef __aarch64__
    const string library=natives+"/libnetty_quiche_linux_aarch_64.so";
#else
    const string library=natives+"/libnetty_quiche_linux_x86_64.so";
#endif
    if(void* handle=dlopen(library.c_str(),RTLD_NOW|RTLD_LOCAL)){
        if(dlsym(handle,"JNI_OnLoad")) flags.push_back({quic.data(),nullptr});
        dlclose(handle);
    }
    // At 120 Hz a frame lasts 8 ms. G1 stops the game for 15 to 40 ms every few
    // seconds. Shenandoah does nearly all of that work beside the game. The menu
    // deletes the trial file. After two starts that never got there, go back to G1.
    const string trial=root+"/shenandoah-trial",off=root+"/shenandoah-off";
    int starts=0;
    if(auto file=std::fopen(trial.c_str(),"r")){
        if(std::fscanf(file,"%d",&starts)!=1) starts=0;
        std::fclose(file);
    }
    if(starts>=2) if(auto file=std::fopen(off.c_str(),"w")) std::fclose(file);
    const bool smooth=access(off.c_str(),F_OK)!=0;
    if(!smooth) std::remove(trial.c_str());
    else if(auto file=std::fopen(trial.c_str(),"w")){
        std::fprintf(file,"%d\n",starts+1);
        std::fclose(file);
    }
    // Pacing holds back a thread that allocates quickly, which was the render thread
    // whenever chunks arrived. The heap has room to spare without it, as long as two threads
    // clean up: at 32 chunks one could not keep up and the game stood still for 600 ms.
    string collector[]={"-XX:+UnlockExperimentalVMOptions",smooth?"-XX:+UseShenandoahGC":"-XX:+UseG1GC","-XX:+ExplicitGCInvokesConcurrent",
        smooth?"-XX:ConcGCThreads=2":"-XX:MaxGCPauseMillis=10",smooth?"-XX:-ShenandoahPacing":"-XX:G1NewSizePercent=3",
        // Shenandoah turns this on, and Android kills a process that asks for its memory policy.
        "-XX:-UseNUMA",
        // Five collections ran before the menu: one for class data, four to learn how
        // the game allocates. The heap is nearly empty then.
        "-XX:MetaspaceSize=192m",smooth?"-XX:ShenandoahInitFreeThreshold=30":"-XX:+UseTLAB",
        // It kept what it had cleaned up for five minutes before the headset got it back. That was up
        // to a gigabyte, and the headset ran low on memory again and again.
        smooth?"-XX:ShenandoahUncommitDelay=10000":"-XX:+UseTLAB"};
    for(auto& option:collector) flags.push_back({option.data(),nullptr});
    // Most of what the game makes is garbage a moment later. Since Java 25 the collector can clean
    // up only the new part, and does its work in less than half the time, on cores the game needs.
    string young="-XX:ShenandoahGCMode=generational";
    if(auto file=smooth?std::fopen((home+"/release").c_str(),"r"):nullptr){
        char line[512];
        while(std::fgets(line,sizeof(line),file))
            if(!std::strncmp(line,"JAVA_VERSION=\"",14) && std::atoi(line+14)>=25){flags.push_back({young.data(),nullptr});break;}
        std::fclose(file);
    }
    // One C1 and two C2 threads. A single C2 thread left most of startup
    // running slow code. They sleep once the game is compiled.
    // Minecraft, Fabric and mods load thousands of classes. Skip verifying each one,
    // because mods already run with full access to the game.
    string startup[]={"-XX:CICompilerCount=3","-XX:+UnlockDiagnosticVMOptions","-XX:-BytecodeVerificationRemote",
        "-XX:+WhiteBoxAPI", // See Warmup.java.
        // For a minute or two compiling takes all the cores that are left, and a third of it is
        // code that is compiled again because a guess about it was wrong. So look at code for
        // longer first, and guess less. That takes a fifth less time.
        "-XX:-UseTypeSpeculation","-XX:TypeProfileLevel=0","-XX:-UseProfiledLoopPredicate",
        "-XX:Tier4InvocationThreshold=15000","-XX:Tier4MinInvocationThreshold=2000","-XX:Tier4CompileThreshold=40000"};
    for(auto& option:startup) flags.push_back({option.data(),nullptr});
    // In a window the headset leaves few cores. Java's thorough compiler got half of one, and after
    // five minutes most code still ran in the slow form that only collects facts for it. Its quick
    // compiler is done with everything within seconds. That code is a little slower than the
    // finished one, but two to three times faster than what ran all that time. In VR the thorough
    // one gets its turn, and the game needs its code there.
    string quick[]={"-XX:TieredStopAtLevel=1","-XX:CICompilerCount=2","-Dvoxy.quick=true"};
    if(auto window=std::getenv("VOXY_WINDOW");window && *window=='1') for(auto& option:quick) flags.push_back({option.data(),nullptr});
    // Forge and NeoForge run as modules, which Java has to know from the start. See forge/target.py.
    std::vector<string> modules;
    if(auto file=std::fopen((root+"/jvm.txt").c_str(),"r")){
        string line;
        for(int c;(c=std::fgetc(file))!=EOF;){
            if(c!='\n'){line+=char(c);continue;}
            for(size_t at;(at=line.find("{root}"))!=string::npos;) line.replace(at,6,root);
            if(!line.empty()) modules.push_back(line);
            line.clear();
        }
        std::fclose(file);
    }
    for(auto& option:modules) flags.push_back({option.data(),nullptr});
    // Java ends the process the way a C program does, which takes apart what other threads still use:
    // Android's own and the headset's go on until the end. Then one of them crashed.
    using End=void(JNICALL *)(jint);
    const End end=[](jint code){std::fflush(nullptr);_exit(code);};
    static char name[]="exit";
    flags.push_back({name,reinterpret_cast<void*>(end)});
    JavaVMInitArgs args{JNI_VERSION_1_6,jint(flags.size()),flags.data(),JNI_FALSE};
    JavaVM* vm=nullptr;
    JNIEnv* env=nullptr;
    if(void* gpu=dlopen((natives+"/libvoxygpu.so").c_str(),RTLD_NOW|RTLD_LOCAL)) crash::graphics=reinterpret_cast<int(*)(char*,int)>(dlsym(gpu,"voxyGraphics"));
    crash::record(root+"/native-crash.log");
    stage("OpenJDK startup");
    threads::start();
    int status=create(&vm,reinterpret_cast<void**>(&env),&args);
    if(status!=JNI_OK) return "Java VM startup failed "+std::to_string(status);
    string result="OpenJDK could not run Minecraft";
    stage("Java bootstrap lookup");
    auto cls=env->FindClass("dev/voxyquest/runtime/ClientEntry");
    if(cls) {
        jobjectArray fields=nullptr;
        if(!session.empty()){
            if(session.size()!=6) return "Invalid instance request";
            auto type=env->FindClass("java/lang/String");
            if(!type || !(fields=env->NewObjectArray(6,type,nullptr))) return "Cannot prepare instance";
            for(int i=0;i<6;i++){
                auto item=env->NewStringUTF(session[i].c_str());
                if(!item) return "Cannot prepare instance field";
                env->SetObjectArrayElement(fields,i,item);
                env->DeleteLocalRef(item);
                session[i].clear();
                if(env->ExceptionCheck()) return "Invalid instance field";
            }
        }
        auto run=env->GetStaticMethodID(cls,"run","([Ljava/lang/String;)Ljava/lang/String;");
        stage("Minecraft startup");
        auto text=run?static_cast<jstring>(env->CallStaticObjectMethod(cls,run,fields)):nullptr;
        if(text && !env->ExceptionCheck()) {
            if(auto value=env->GetStringUTFChars(text,nullptr)) {
                result=value;
                env->ReleaseStringUTFChars(text,value);
            }
        }
    }
    if(env->ExceptionCheck()) env->ExceptionDescribe();
    stage("OpenJDK shutdown");
    // This waits for every thread of every mod. See ClientEntry.leftovers.
    if(result.find(", with threads left")==string::npos) vm->DestroyJavaVM();
    return result;
}
}

#ifdef __ANDROID__
extern "C" JNIEXPORT jstring JNICALL
Java_dev_voxyquest_runtime_RuntimeService_startVM(JNIEnv* art,jclass,jstring path,jstring nativePath,jobjectArray fields) {
    auto chars=art->GetStringUTFChars(path,nullptr);
    if(!chars) return nullptr;
    string root(chars),result;
    art->ReleaseStringUTFChars(path,chars);
    string natives;
    if(nativePath){
        auto dir=art->GetStringUTFChars(nativePath,nullptr);
        if(!dir) return nullptr;
        natives=dir;
        art->ReleaseStringUTFChars(nativePath,dir);
    }
    // Never pass ART's JNIEnv or references to HotSpot.
    std::vector<string> session;
    if(fields){
        if(art->GetArrayLength(fields)!=6) return art->NewStringUTF("Invalid instance request");
        for(int i=0;i<6;i++){
            auto item=static_cast<jstring>(art->GetObjectArrayElement(fields,i));
            if(!item) return art->NewStringUTF("Incomplete instance request");
            auto value=art->GetStringUTFChars(item,nullptr);
            if(!value) return nullptr;
            session.emplace_back(value);
            art->ReleaseStringUTFChars(item,value);
            art->DeleteLocalRef(item);
        }
    }
    // The game runs on this thread, and Android gives one only 1 MB of stack. Opening a world takes
    // more than 640 KB of that. A computer gives it 8 MB.
    std::function<void()> job=[&]{result=launch(root,root+"/jre",natives,std::move(session));};
    pthread_attr_t size;
    pthread_t worker;
    pthread_attr_init(&size);
    pthread_attr_setstacksize(&size,16<<20);
    if(pthread_create(&worker,&size,[](void* job)->void*{(*static_cast<std::function<void()>*>(job))();return nullptr;},&job)!=0)
        return art->NewStringUTF("Could not start the game's thread");
    pthread_join(worker,nullptr);
    pthread_attr_destroy(&size);
    return art->NewStringUTF(result.c_str());
}
#endif
