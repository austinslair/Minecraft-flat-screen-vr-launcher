// Java's own sound, javax.sound.sampled, for mods that play music. Minecraft itself uses OpenAL.
// The Java runtime for Android comes without the library that this needs, so mods found nothing to
// play on. This takes its place, under its name, and plays through Android's AAudio.
#include <aaudio/AAudio.h>
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <thread>
#include <vector>
#define SOUND(type,name) extern "C" JNIEXPORT type JNICALL Java_com_sun_media_sound_##name
namespace {
struct Line {
    // Bytes since the line was opened. Java's thread moves the first, Android's sound thread the second.
    std::atomic<int64_t> written{0},played{0},dropped{0};
    std::vector<uint8_t> ring;
    std::atomic<float> left{1},right{1};
    int rate,bits,channels,frame;
    bool isSigned,bigEndian;
    std::mutex lock; // For what follows. The sound thread never takes it.
    AAudioStream* stream=nullptr;
    bool running=false;
    std::atomic_bool lost{false},closing{false};
    std::thread fixer;

    int64_t from() const {return std::max(played.load(),dropped.load());}
    int queued() const {return int(std::max<int64_t>(0,written.load()-from()));}
    float sample(int64_t at) const {
        int size=bits/8;
        uint32_t value=0;
        for(int i=0;i<size;i++) value|=uint32_t(ring[size_t((at+(bigEndian?size-1-i:i))%int64_t(ring.size()))])<<(32-bits+i*8);
        if(!isSigned) value^=0x80000000u;
        return float(int32_t(value))/2147483648.f;
    }
    void play(float* out,int frames){
        int64_t at=from(),end=written.load(std::memory_order_acquire);
        float volume[2]{left.load(),right.load()};
        for(int i=0;i<frames;i++){
            bool some=at+frame<=end;
            for(int c=0;c<channels;c++) *out++=some?sample(at+c*(bits/8))*volume[std::min(c,1)]:0;
            if(some) at+=frame;
        }
        played.store(at,std::memory_order_release);
    }
    bool open(){ // With the lock.
        AAudioStreamBuilder* builder=nullptr;
        if(AAudio_createStreamBuilder(&builder)!=AAUDIO_OK) return false;
        AAudioStreamBuilder_setFormat(builder,AAUDIO_FORMAT_PCM_FLOAT);
        AAudioStreamBuilder_setChannelCount(builder,channels);
        AAudioStreamBuilder_setSampleRate(builder,rate);
        AAudioStreamBuilder_setUsage(builder,AAUDIO_USAGE_GAME);
        AAudioStreamBuilder_setContentType(builder,AAUDIO_CONTENT_TYPE_MUSIC);
        AAudioStreamBuilder_setDataCallback(builder,[](AAudioStream*,void* line,void* out,int32_t frames){
            static_cast<Line*>(line)->play(static_cast<float*>(out),frames);
            return aaudio_data_callback_result_t(AAUDIO_CALLBACK_RESULT_CONTINUE);
        },this);
        // Headphones came or went. The stream is over then, and may not be closed from in here.
        AAudioStreamBuilder_setErrorCallback(builder,[](AAudioStream*,void* line,aaudio_result_t){static_cast<Line*>(line)->lost=true;},this);
        auto result=AAudioStreamBuilder_openStream(builder,&stream);
        AAudioStreamBuilder_delete(builder);
        if(result!=AAUDIO_OK) stream=nullptr;
        lost=false;
        return stream!=nullptr;
    }
    void shut(){if(stream) AAudioStream_close(stream);stream=nullptr;}
    /** Another stream for one that Android ended, on whatever plays the sound now. */
    void mend(){
        if(stream && !lost) return;
        shut();
        if(open() && running) AAudioStream_requestStart(stream);
    }
    void start(){
        std::lock_guard hold(lock);
        running=true;
        mend();
        if(stream) AAudioStream_requestStart(stream);
        if(!fixer.joinable()) fixer=std::thread([this]{
            for(int i=0;!closing;i++){
                std::this_thread::sleep_for(std::chrono::milliseconds(50));
                if(i%10 || closing) continue;
                std::lock_guard hold(lock);
                if(running) mend();
            }
        });
    }
    void stop(){
        std::lock_guard hold(lock);
        running=false;
        if(!stream) return;
        AAudioStream_requestPause(stream);
        aaudio_stream_state_t now=AAUDIO_STREAM_STATE_PAUSING;
        AAudioStream_waitForStateChange(stream,now,&now,200'000'000); // Its last callback is over then.
    }
    ~Line(){
        closing=true;
        if(fixer.joinable()) fixer.join();
        shut();
    }
};
Line* line(jlong id){return reinterpret_cast<Line*>(id);}
}
SOUND(jint,DirectAudioDeviceProvider_nGetNumDevices)(JNIEnv*,jclass){return 1;}
SOUND(jobject,DirectAudioDeviceProvider_nNewDirectAudioDeviceInfo)(JNIEnv* env,jclass,jint index){
    auto type=env->FindClass("com/sun/media/sound/DirectAudioDeviceProvider$DirectAudioDeviceInfo");
    auto create=type?env->GetMethodID(type,"<init>","(IIILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"):nullptr;
    if(!create) return nullptr;
    return env->NewObject(type,create,index,0,-1,env->NewStringUTF("Speakers"),env->NewStringUTF("VoxyQuest"),env->NewStringUTF("The sound of this device"),env->NewStringUTF("1"));
}
SOUND(void,DirectAudioDevice_nGetFormats)(JNIEnv* env,jclass type,jint,jint,jboolean source,jobject formats){
    if(!source) return; // Recording needs the player's permission, and no music mod does it.
    auto add=env->GetStaticMethodID(type,"addFormat","(Ljava/util/Vector;IIIFIZZ)V");
    // -1 stands for any rate. Java offers the other order of bytes by itself.
    if(add) for(int bits:{16,24,32,8}) for(int channels:{2,1}){
        env->CallStaticVoidMethod(type,add,formats,bits,bits/8*channels,channels,-1.f,0,jboolean(true),jboolean(false));
        if(env->ExceptionCheck()) return;
    }
}
SOUND(jlong,DirectAudioDevice_nOpen)(JNIEnv*,jclass,jint,jint,jboolean source,jint encoding,jfloat rate,jint bits,jint frame,jint channels,jboolean isSigned,jboolean bigEndian,jint size){
    if(!source || encoding!=0 || bits<8 || bits>32 || bits%8 || channels<1 || channels>2 || frame!=bits/8*channels || !(rate>=4000 && rate<=384000)) return 0;
    auto made=new Line;
    made->rate=int(std::lround(rate));made->bits=bits;made->channels=channels;made->frame=frame;
    made->isSigned=isSigned;made->bigEndian=bigEndian;
    // Room for a twentieth of a second at least, for the sound thread takes more than one piece at a time.
    int64_t frames=std::clamp<int64_t>(size/frame,made->rate/20,int64_t(made->rate)*10);
    made->ring.resize(size_t(frames*frame));
    bool open;
    {std::lock_guard hold(made->lock);open=made->open();}
    if(!open){delete made;return 0;}
    return reinterpret_cast<jlong>(made);
}
SOUND(void,DirectAudioDevice_nStart)(JNIEnv*,jclass,jlong id,jboolean){if(id) line(id)->start();}
SOUND(void,DirectAudioDevice_nStop)(JNIEnv*,jclass,jlong id,jboolean){if(id) line(id)->stop();}
SOUND(void,DirectAudioDevice_nClose)(JNIEnv*,jclass,jlong id,jboolean){delete line(id);}
/** Takes what there is room for. Java waits and comes back with the rest. */
SOUND(jint,DirectAudioDevice_nWrite)(JNIEnv* env,jclass,jlong id,jbyteArray data,jint offset,jint length,jint swap,jfloat left,jfloat right){
    if(!id || length<0 || offset<0) return -1;
    auto& to=*line(id);
    int64_t at=to.written;
    int size=int(to.ring.size()),n=std::min(length,size-to.queued())/to.frame*to.frame;
    to.left=left;to.right=right;
    for(int done=0;done<n;){
        int place=int((at+done)%size),part=std::min(n-done,size-place);
        env->GetByteArrayRegion(data,offset+done,part,reinterpret_cast<jbyte*>(&to.ring[size_t(place)]));
        if(env->ExceptionCheck()) return -1;
        done+=part;
    }
    // Java leaves it to this side when a sound differs from the format of the line: 1 for the
    // sign of single bytes, else the number of bytes to turn around.
    auto byte=[&](int64_t i)->uint8_t&{return to.ring[size_t((at+i)%size)];};
    if(swap==1) for(int i=0;i<n;i++) byte(i)^=0x80;
    else if(swap>1) for(int i=0;i+swap<=n;i+=swap) for(int a=0,b=swap-1;a<b;a++,b--) std::swap(byte(i+a),byte(i+b));
    to.written.store(at+n,std::memory_order_release);
    return n;
}
SOUND(jint,DirectAudioDevice_nRead)(JNIEnv*,jclass,jlong,jbyteArray,jint,jint,jint){return -1;}
SOUND(jint,DirectAudioDevice_nGetBufferSize)(JNIEnv*,jclass,jlong id,jboolean){return id?jint(line(id)->ring.size()):0;}
SOUND(jboolean,DirectAudioDevice_nIsStillDraining)(JNIEnv*,jclass,jlong id,jboolean){return id && line(id)->queued()>=line(id)->frame;}
SOUND(void,DirectAudioDevice_nFlush)(JNIEnv*,jclass,jlong id,jboolean){if(id) line(id)->dropped=line(id)->written.load();}
SOUND(jint,DirectAudioDevice_nAvailable)(JNIEnv*,jclass,jlong id,jboolean){return id?jint(line(id)->ring.size())-line(id)->queued():0;}
/** Java counts what it wrote. What still waits here has not been heard. */
SOUND(jlong,DirectAudioDevice_nGetBytePosition)(JNIEnv*,jclass,jlong id,jboolean,jlong java){return id?std::max<jlong>(0,java-line(id)->queued()):java;}
SOUND(void,DirectAudioDevice_nSetBytePosition)(JNIEnv*,jclass,jlong,jboolean,jlong){}
SOUND(jboolean,DirectAudioDevice_nRequiresServicing)(JNIEnv*,jclass,jlong,jboolean){return false;}
SOUND(void,DirectAudioDevice_nService)(JNIEnv*,jclass,jlong,jboolean){}
// No instruments and no mixing desk are connected. Java asks nothing else about them then.
SOUND(jint,MidiInDeviceProvider_nGetNumDevices)(JNIEnv*,jclass){return 0;}
SOUND(jint,MidiOutDeviceProvider_nGetNumDevices)(JNIEnv*,jclass){return 0;}
SOUND(jint,PortMixerProvider_nGetNumDevices)(JNIEnv*,jclass){return 0;}
SOUND(jboolean,Platform_nIsBigEndian)(JNIEnv*,jclass){return false;} // Until Java 21.
