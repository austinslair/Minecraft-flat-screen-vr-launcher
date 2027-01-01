#pragma once
// Included once by gpu.cpp. ART owns the Activity. Only the Minecraft GL
// thread uses the OpenXR session and the JVM callback during xrWaitFrame.
#include <dlfcn.h>
#include <sched.h>
#include "quest_power.h"
namespace {
JavaVM* art=nullptr;
jobject requested=nullptr;
// Android closes the whole app when memory runs out, so the log should show it coming.
long kilobytes(const char* path,const char* name){
    long value=0;
    if(FILE* file=fopen(path,"re")){
        for(char line[128];fgets(line,sizeof line,file);) if(!strncmp(line,name,strlen(name))){value=atol(line+strlen(name));break;}
        fclose(file);
    }
    return value;
}
long megahertz(int core){
    char path[96];
    long khz=0;
    snprintf(path,sizeof path,"/sys/devices/system/cpu/cpu%d/cpufreq/scaling_cur_freq",core);
    if(FILE* file=fopen(path,"re")){if(fscanf(file,"%ld",&khz)!=1) khz=0;fclose(file);}
    return khz/1000;
}
struct LiveSession : Session<LiveSession> {
    XrSwapchain eyes[2]{};
    std::vector<GLuint> images[2];
    std::vector<GLuint> destinations[2];
    jobject activity=nullptr;
    bool active=false,focused=false;
    bool closed=false; // The player quit from the headset, so this is no error.
    int w=0,h=0;
    EyeCopy copier;
    XrSpace head{};
    XrActionSet set{};
    XrAction actions[17]{};
    XrSpace poses[4]{};
    jlong textures[2]{};
    GLuint scene=0; // Vivecraft draws both eyes into this texture, one after the other.
    Foveation foveation;
    GpuTimer gpuTime;
    Heat heat;
    Governor governor;
    std::chrono::steady_clock::time_point begun{},judged{};
    double cpuTotal=0,cpuFrames=0,judgedCpu=0,judgedFrames=0,judgedGpu=0,gpuMs=0;
    unsigned judgedSamples=0,lateFrames=0;
    float input[16]{};
    JNIEnv* game=nullptr;
    jclass bridge=nullptr;
    jmethodID render=nullptr,loadingPair=nullptr;
    XrView located[2]{};
    // Retain only the projection metadata. The runtime keeps the last released
    // images until a later release, so a missed pair needs no texture copy.
    XrCompositionLayerProjectionView lastPair[2]{};
    XrTime lastPairTime=0;
    bool trackedFrame=false;
    XrTime displayTime=0,boostUntil=0;
    void worldBoost(bool begin){
        if(!setLevel || !active || (begin && (!focused || boostUntil))) return;
        if(!begin && !boostUntil && !governor.push.on) return;
        auto hint=begin?XR_PERF_SETTINGS_LEVEL_BOOST_EXT:XR_PERF_SETTINGS_LEVEL_SUSTAINED_HIGH_EXT;
        auto result=setLevel(session,XR_PERF_SETTINGS_DOMAIN_CPU_EXT,hint);
        boostUntil=(begin && result==XR_SUCCESS)?displayTime+30000000000LL:0;
        governor.push={};governor.cpu={};
        INFO("World CPU hint %d result %d",int(hint),result);
    }
    bool pending=false,called=false,loadingFailed=false;
    bool controls(){
        XrActionSetCreateInfo info{XR_TYPE_ACTION_SET_CREATE_INFO};
        strcpy(info.actionSetName,"game");
        strcpy(info.localizedActionSetName,"Minecraft");
        CHECK(xrCreateActionSet(instance,&info,&set));
        // Physical Touch sources only. Vivecraft selects the action for each source.
        const char* paths[]={"right/input/trigger/value","left/input/trigger/value",
            "right/input/squeeze/value","left/input/squeeze/value",
            "right/input/a/click","right/input/b/click","left/input/x/click","left/input/y/click",
            "right/input/thumbstick/click","left/input/thumbstick/click",
            "right/input/thumbstick","left/input/thumbstick","left/input/menu/click",
            "right/input/aim/pose","left/input/aim/pose","right/input/grip/pose","left/input/grip/pose"};
        const char* names[]={"right_trigger","left_trigger","right_squeeze","left_squeeze",
            "a","b","x","y","right_click","left_click","right_stick","left_stick","left_menu",
            "right_aim","left_aim","right_grip","left_grip"};
        XrActionSuggestedBinding bindings[17]{};
        for(int i=0;i<17;++i){
            XrActionCreateInfo action{XR_TYPE_ACTION_CREATE_INFO};
            action.actionType=i<4?XR_ACTION_TYPE_FLOAT_INPUT:(i<10 || i==12)?XR_ACTION_TYPE_BOOLEAN_INPUT:
                i<12?XR_ACTION_TYPE_VECTOR2F_INPUT:XR_ACTION_TYPE_POSE_INPUT;
            strcpy(action.actionName,names[i]);
            strcpy(action.localizedActionName,names[i]);
            CHECK(xrCreateAction(set,&action,&actions[i]));
            bindings[i].action=actions[i];
            auto path=std::string("/user/hand/")+paths[i];
            CHECK(xrStringToPath(instance,path.c_str(),&bindings[i].binding));
        }
        XrInteractionProfileSuggestedBinding hints{XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING};
        CHECK(xrStringToPath(instance,"/interaction_profiles/oculus/touch_controller",&hints.interactionProfile));
        hints.countSuggestedBindings=17;
        hints.suggestedBindings=bindings;
        CHECK(xrSuggestInteractionProfileBindings(instance,&hints));
        XrSessionActionSetsAttachInfo attach{XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO};
        attach.countActionSets=1;attach.actionSets=&set;
        CHECK(xrAttachSessionActionSets(session,&attach));
        for(int i=0;i<4;i++){
            XrActionSpaceCreateInfo where{XR_TYPE_ACTION_SPACE_CREATE_INFO};
            where.action=actions[i+13];
            where.poseInActionSpace.orientation.w=1;
            CHECK(xrCreateActionSpace(session,&where,&poses[i]));
        }
        return true;
    }
    void pollControls(){
        memset(input,0,sizeof(input));
        if(!focused) return;
        XrActiveActionSet live{set,XR_NULL_PATH};
        XrActionsSyncInfo sync{XR_TYPE_ACTIONS_SYNC_INFO};
        sync.countActiveActionSets=1;sync.activeActionSets=&live;
        if(xrSyncActions(session,&sync)!=XR_SUCCESS) return;
        input[0]=1;
        for(int i=0;i<13;i++){
            XrActionStateGetInfo get{XR_TYPE_ACTION_STATE_GET_INFO};
            get.action=actions[i];
            if(i<4){
                XrActionStateFloat v{XR_TYPE_ACTION_STATE_FLOAT};
                if(xrGetActionStateFloat(session,&get,&v)==XR_SUCCESS && v.isActive)
                    input[i+1]=v.currentState;
            }else if(i<10 || i==12){
                XrActionStateBoolean v{XR_TYPE_ACTION_STATE_BOOLEAN};
                if(xrGetActionStateBoolean(session,&get,&v)==XR_SUCCESS && v.isActive)
                    input[i==12?15:i+1]=v.currentState?1.f:0.f;
            }else{
                XrActionStateVector2f v{XR_TYPE_ACTION_STATE_VECTOR2F};
                if(xrGetActionStateVector2f(session,&get,&v)==XR_SUCCESS && v.isActive){
                    int o=i==10?11:13;
                    input[o]=v.currentState.x;input[o+1]=v.currentState.y;
                }
            }
        }
    }
    bool start(JNIEnv* env){
        ANativeActivity app{};
        app.vm=art;app.clazz=activity;
        journal.open("."); // The game process runs in its private directory.
        if(!open(&app,current->config) || !controls()) return false;
        INFO("Meta Super Resolution %s",superResolution?"available":"not offered by this headset");
        // Vivecraft consumes room coordinates in metres above the floor.
        // Keep the same origin for views, head, hands and layer submission.
        XrReferenceSpaceCreateInfo room{XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
        room.referenceSpaceType=XR_REFERENCE_SPACE_TYPE_STAGE;
        room.poseInReferenceSpace.orientation.w=1;
        XrSpace floor=XR_NULL_HANDLE;
        auto result=xrCreateReferenceSpace(session,&room,&floor);
        if(result==XR_ERROR_REFERENCE_SPACE_UNSUPPORTED){
            // LOCAL normally starts at eye level. Move its origin down by
            // Vivecraft's standard standing eye height on runtimes without STAGE.
            room.referenceSpaceType=XR_REFERENCE_SPACE_TYPE_LOCAL;
            room.poseInReferenceSpace.position.y=-1.62f;
            CHECK(xrCreateReferenceSpace(session,&room,&floor));
        }else if(result!=XR_SUCCESS) return false;
        xrDestroySpace(space);
        space=floor;
        XrReferenceSpaceCreateInfo viewSpace{XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
        viewSpace.referenceSpaceType=XR_REFERENCE_SPACE_TYPE_VIEW;
        viewSpace.poseInReferenceSpace.orientation.w=1;
        CHECK(xrCreateReferenceSpace(session,&viewSpace,&head));
        XrSwapchainCreateInfo ci{};
        for(unsigned i=0;i<2;i++){
            if(!makeChain(ci,images[i],&eyes[i])) return false;
        }
        w=ci.width;h=ci.height;
        for(unsigned i=0;i<2;i++) destinations[i].resize(images[i].size(),0);
        if(!copier.init(env,ci.format==GL_SRGB8_ALPHA8)) return false;
        foveation.load();gpuTime.load();heat.start();
        INFO("%s, foveation %s",reinterpret_cast<const char*>(glGetString(GL_RENDERER)),foveation.available()?"available":"not offered");
        auto cls=questLoop(env);
        if(!cls) return false;
        bridge=static_cast<jclass>(env->NewGlobalRef(cls));
        render=env->GetStaticMethodID(bridge,"render","(II[F[F)[J");
        if(!render) return false;
        loadingPair=env->GetStaticMethodID(bridge,"loadingPair","()[J");
        return loadingPair!=nullptr;
    }
    bool renderPair(const XrView (&views)[2],XrTime time){
            auto& s=*this;
            auto env=game;
            constexpr auto valid=XR_SPACE_LOCATION_POSITION_VALID_BIT|XR_SPACE_LOCATION_ORIENTATION_VALID_BIT;
            XrSpaceLocation center{XR_TYPE_SPACE_LOCATION};
            if(xrLocateSpace(s.head,s.space,time,&center)!=XR_SUCCESS ||
               (center.locationFlags&valid)!=valid) return false;
            float data[61]{};
            auto pose=[](float* out,const XrPosef& p){
                out[0]=p.position.x;out[1]=p.position.y;out[2]=p.position.z;
                out[3]=p.orientation.x;out[4]=p.orientation.y;out[5]=p.orientation.z;out[6]=p.orientation.w;
            };
            pose(data,center.pose);
            for(int i=0;i<2;i++){
                const auto& v=views[i];
                float* out=data+7+i*11;
                pose(out,v.pose);
                out[7]=v.fov.angleLeft;out[8]=v.fov.angleRight;out[9]=v.fov.angleDown;out[10]=v.fov.angleUp;
            }
            for(int i=0;i<4;i++){
                XrSpaceLocation aim{XR_TYPE_SPACE_LOCATION};
                if(s.focused && xrLocateSpace(s.poses[i],s.space,time,&aim)==XR_SUCCESS &&
                   (aim.locationFlags&valid)==valid){
                    data[29+i*8]=1;
                    pose(data+30+i*8,aim.pose);
                }
            }
            auto values=env->NewFloatArray(61);
            if(!values) return false;
            auto controls=env->NewFloatArray(16);
            if(!controls){env->DeleteLocalRef(values);return false;}
            env->SetFloatArrayRegion(values,0,61,data);
            env->SetFloatArrayRegion(controls,0,16,s.input);
            called=true;
            auto ids=static_cast<jlongArray>(env->CallStaticObjectMethod(s.bridge,s.render,s.w,s.h,values,controls));
            env->DeleteLocalRef(values);env->DeleteLocalRef(controls);
            return unpack(env,ids);
    }
    bool unpack(JNIEnv* env,jlongArray ids){
        if(env->ExceptionCheck() || !ids) return false;
        env->GetLongArrayRegion(ids,0,2,textures);
        jlong shared=0;
        if(env->GetArrayLength(ids)>2) env->GetLongArrayRegion(ids,2,1,&shared);
        scene=GLuint(shared>>32);
        env->DeleteLocalRef(ids);
        if(env->ExceptionCheck()) return false;
        return textures[0] && textures[1] && (textures[0]>>32)!=(textures[1]>>32);
    }

    // Each eye has its own ordinary 2D image and independent acquisition index.
    // Acquire after rendering so a loading tick never holds a compositor image.
    int glErrors=0;
    // For the log. A long frame may have worked, waited for a picture, or not had a core.
    double waited=0,worked=0,workBegun=0,reportedWait=0,reportedWork=0;
    unsigned missed=0; // Frames that took longer than one refresh.
    static double spent(){
        timespec t{};
        clock_gettime(CLOCK_THREAD_CPUTIME_ID,&t);
        return t.tv_sec*1e3+t.tv_nsec/1e6;
    }
    bool copyEye(unsigned eye){
        auto swap=eyes[eye];
        uint32_t index=0;
        XrSwapchainImageAcquireInfo acquire{XR_TYPE_SWAPCHAIN_IMAGE_ACQUIRE_INFO};
        const auto asked=std::chrono::steady_clock::now();
        CHECK(xrAcquireSwapchainImage(swap,&acquire,&index));
        XrSwapchainImageWaitInfo wait{XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO};
        wait.timeout=XR_INFINITE_DURATION;
        CHECK(xrWaitSwapchainImage(swap,&wait));
        waited+=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-asked).count();
        bool ok=index<images[eye].size();
        if(ok){
            jlong frame=textures[eye];
            // Image indices are local to a swapchain. Attach only while acquired.
            auto& dest=destinations[eye][index];
            if(!dest){
                glGenFramebuffers(1,&dest);
                if(!dest) ok=false;
                else{
                    glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
                    glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,images[eye][index],0);
                    ok=glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
                }
            }else glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
            if(ok){
                if(eye==0) current->state={};
                copier.draw(GLuint(frame>>32),w,h);
            }
            glBindFramebuffer(GL_FRAMEBUFFER,0);
            glFlush();
            // An error can come from earlier in the frame. Note it and keep playing.
            GLenum code=current->error();
            if(code!=GL_NO_ERROR && glErrors++<10) INFO("OpenGL error 0x%x before eye %u",code,eye);
            if(!ok && dest){glDeleteFramebuffers(1,&dest);dest=0;}
        }
        CHECK(xrReleaseSwapchainImage(swap,nullptr));
        if(!ok) INFO("Eye %u copy failed",eye);
        return ok;
    }

    bool frame(){
        XrFrameWaitInfo wait{XR_TYPE_FRAME_WAIT_INFO};
        XrFrameState state{XR_TYPE_FRAME_STATE};
        CHECK(xrWaitFrame(session,&wait,&state));
        XrFrameBeginInfo begin{XR_TYPE_FRAME_BEGIN_INFO};
        if(auto result=xrBeginFrame(session,&begin);XR_FAILED(result)){INFO("Frame start result %d",int(result));return false;}
        begun=std::chrono::steady_clock::now();
        workBegun=spent();
        gpuTime.begin();
        pollControls();
        pending=true;
        trackedFrame=false;
        displayTime=state.predictedDisplayTime;
        // Java has the most to compile just after joining. A warm headset gets less of it.
        // When frames still come late after that, it stays. See judge.
        if(boostUntil && heat.status()>0) worldBoost(false);
        bool ok=true,pair=false;
        if(state.shouldRender){
            XrViewLocateInfo query{XR_TYPE_VIEW_LOCATE_INFO};
            query.viewConfigurationType=XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
            query.displayTime=displayTime;query.space=space;
            located[0]={XR_TYPE_VIEW};located[1]={XR_TYPE_VIEW};
            XrViewState tracking{XR_TYPE_VIEW_STATE};
            uint32_t count=0;
            constexpr auto valid=XR_VIEW_STATE_POSITION_VALID_BIT|XR_VIEW_STATE_ORIENTATION_VALID_BIT;
            ok=xrLocateViews(session,&query,&tracking,2,&count,located)==XR_SUCCESS && count==2;
            trackedFrame=ok && (tracking.viewStateFlags&valid)==valid;
            if(trackedFrame) pair=renderPair(located,displayTime);
        }
        // A nested loading tick can consume this frame. Its successor also
        // finishes synchronously, so the outer callback must not end it again.
        if(!pending) return !loadingFailed && !game->ExceptionCheck();
        return finishPair(pair) && ok;
    }
    // A rejected filter is retried later instead of staying off all session.
    XrTime filterRetry=0;
    unsigned filterFailures=0;
    bool filterActive=false;
    voxy::Pacing pacing;
    std::chrono::steady_clock::time_point reported{};
    std::chrono::steady_clock::time_point lastFrame{};
    double refresh=1000./120;
    void judge(){
        auto now=std::chrono::steady_clock::now();
        if(std::chrono::duration<double,std::milli>(now-lastFrame).count()>refresh*1.5) lateFrames++;
        lastFrame=now;
        if(now-judged<std::chrono::seconds(2)) return;
        judged=now;
        if(int hz=currentHz()) refresh=1000./hz;
        double frames=cpuFrames-judgedFrames;
        double cpu=frames>0?(cpuTotal-judgedCpu)/frames/refresh:0;
        unsigned samples=gpuTime.samples-judgedSamples;
        gpuMs=samples?(gpuTime.total-judgedGpu)/samples:0;
        judgedCpu=cpuTotal;judgedFrames=cpuFrames;judgedGpu=gpuTime.total;judgedSamples=gpuTime.samples;
        bool late=lateFrames>frames*.02;
        lateFrames=0;
        governor.foveate(gpuMs/refresh,heat.status()>=2);
        if(!setLevel) return;
        bool boosted=boostUntil || governor.push.on;
        if(!boostUntil || displayTime>=boostUntil){
            if(boostUntil){boostUntil=0;governor.push.on=true;} // Just joined. Whether it stays is decided now.
            if(governor.push.step(cpu,late && focused,heat.status(),heat.headroom()) || boosted!=governor.push.on){
                auto hint=governor.push.on?XR_PERF_SETTINGS_LEVEL_BOOST_EXT:XR_PERF_SETTINGS_LEVEL_SUSTAINED_HIGH_EXT;
                auto result=setLevel(session,XR_PERF_SETTINGS_DOMAIN_CPU_EXT,hint);
                INFO("CPU hint %d at heat %.2f, result %d",int(hint),heat.headroom(),int(result));
                if(!governor.push.on) governor.cpu={}; // It has the high level now.
            }
            boosted=governor.push.on;
        }
        auto ask=[&](XrPerfSettingsDomainEXT domain,const char* name,bool high){
            auto result=setLevel(session,domain,high?XR_PERF_SETTINGS_LEVEL_SUSTAINED_HIGH_EXT:XR_PERF_SETTINGS_LEVEL_SUSTAINED_LOW_EXT);
            INFO("%s level %s, result %d",name,high?"high":"low",int(result));
        };
        if(!boosted && governor.cpu.step(cpu,late)) ask(XR_PERF_SETTINGS_DOMAIN_CPU_EXT,"CPU",governor.cpu.high);
        if(governor.gpu.step(gpuMs/refresh,late)) ask(XR_PERF_SETTINGS_DOMAIN_GPU_EXT,"GPU",governor.gpu.high);
    }
    double reportedCpu=0,reportedFrames=0;
    uint64_t drawn[2]{},drawCalls=0;
    void report(){
        auto now=std::chrono::steady_clock::now();
        pacing.submitted(now);
        double seconds=std::chrono::duration<double>(now-reported).count();
        if(seconds<5) return;
        reported=now;
        auto stats=pacing.report();
        double frames=cpuFrames-reportedFrames;
        int core=sched_getcpu();
        INFO("%d Hz, %.1f frames/s, %dx%d per eye, p95 %.1f ms, max %.1f ms, CPU %.1f ms (working %.1f, waiting for a picture %.1f, %.0f%% too long), GPU %.1f ms, levels %s/%s, "
             "foveation %d, heat %d (%.2f), Super Resolution %s, %.0fk triangles, %.0fk with holes, %.0f terrain draws, memory %ld MB, %ld MB free, core %d at %ld MHz",
             currentHz(),stats.pairs/seconds,w,h,stats.p95,stats.maximum,
             frames>0?(cpuTotal-reportedCpu)/frames:0.,frames>0?(worked-reportedWork)/frames:0.,frames>0?(waited-reportedWait)/frames:0.,
             frames>0?missed*100/frames:0.,gpuMs,boostUntil || governor.push.on?"boost":governor.cpu.high?"high":"low",governor.gpu.high?"high":"low",
             foveation.level(),heat.status(),heat.headroom(),filterActive?"on":"off",
             frames>0?(current->terrain.triangles[0]-drawn[0])/frames/1000:0.,frames>0?(current->terrain.triangles[1]-drawn[1])/frames/1000:0.,
             frames>0?(current->terrain.calls-drawCalls)/frames:0.,
             kilobytes("/proc/self/status","VmRSS:")/1024,kilobytes("/proc/meminfo","MemAvailable:")/1024,core,megahertz(core));
        drawCalls=current->terrain.calls;
        std::copy_n(current->terrain.triangles,2,drawn);
        reportedCpu=cpuTotal;reportedFrames=cpuFrames;reportedWait=waited;reportedWork=worked;missed=0;
    }
    bool finishPair(bool pair){
        pending=false;
        XrCompositionLayerProjectionView projection[2]{};
        XrCompositionLayerProjection layer{XR_TYPE_COMPOSITION_LAYER_PROJECTION};
        layer.space=space;layer.viewCount=2;layer.views=projection;
        // Ask Quest to reconstruct the sub-native eye images in its compositor.
        // Both eyes share the same filter and the existing projection poses.
        XrCompositionLayerSettingsFB filter{XR_TYPE_COMPOSITION_LAYER_SETTINGS_FB};
        bool filtered=superResolution && displayTime>=filterRetry;
        if(filtered){
            filter.layerFlags=XR_COMPOSITION_LAYER_SETTINGS_QUALITY_SHARPENING_BIT_FB;
            layer.next=&filter;
        }
        auto base=reinterpret_cast<const XrCompositionLayerBaseHeader*>(&layer);
        XrFrameEndInfo end{XR_TYPE_FRAME_END_INFO};
        end.displayTime=displayTime;
        end.environmentBlendMode=XR_ENVIRONMENT_BLEND_MODE_OPAQUE;
        bool ok=true;
        if(pair){
            for(unsigned i=0;i<2 && ok;i++){
                projection[i].type=XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW;
                projection[i].pose=located[i].pose;
                projection[i].fov=located[i].fov;
                projection[i].subImage={eyes[i],{{0,0},{w,h}},0};
                ok=copyEye(i);
            }
            foveation.apply(scene,located,governor.foveation);
            if(ok){end.layerCount=1;end.layers=&base;}
        }else if(trackedFrame && focused && !game->ExceptionCheck() && lastPairTime>0 &&
                 displayTime>lastPairTime && displayTime-lastPairTime<=500000000LL){
            // Reproject with the original eye poses, keeping the image and pose together.
            // Slow scenes and loading ticks exceed a few refreshes. Submitting no
            // layer there would flash black.
            layer.views=lastPair;
            end.layerCount=1;
            end.layers=&base;
        }else lastPairTime=0;
        gpuTime.end();
        auto outcome=xrEndFrame(session,&end);
        if(filtered && end.layerCount && (outcome==XR_ERROR_LAYER_INVALID || outcome==XR_ERROR_VALIDATION_FAILURE)){
            INFO("Super Resolution rejected with result %d, submitting without it",outcome);
            filtered=false;
            filterRetry=displayTime+(5000000000LL<<std::min(filterFailures++,4u));
            layer.next=nullptr;
            outcome=xrEndFrame(session,&end);
            // Some runtimes close the frame even when they reject its layers.
            if(XR_FAILED(outcome) && outcome!=XR_ERROR_CALL_ORDER_INVALID){INFO("Frame end result %d",int(outcome));return false;}
        }else if(XR_FAILED(outcome)){INFO("Frame end result %d",int(outcome));return false;}
        if(end.layerCount) filterActive=filtered;
        // The runtime may use this GLES context while it takes the images.
        current->state={};
        current->endFrame();
        if(pair && ok && outcome==XR_SUCCESS){
            const double took=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-begun).count();
            cpuTotal+=took;
            worked+=spent()-workBegun;
            missed+=took>refresh;
            cpuFrames++;
            judge();
            report();
        }
        if(pair){
            lastPairTime=0;
            if(ok && outcome==XR_SUCCESS){
                lastPair[0]=projection[0];
                lastPair[1]=projection[1];
                lastPairTime=displayTime;
            }
        }
        return ok && !game->ExceptionCheck();
    }
    bool loadingFrame(){
        if(loadingFailed || !active) return false;
        if(pending){
            // No swapchain image is held while Java renders the loading UI.
            auto ids=static_cast<jlongArray>(game->CallStaticObjectMethod(bridge,loadingPair));
            loadingFailed=!finishPair(unpack(game,ids));
            return true;
        }
        called=false;
        loadingFailed=!frame();
        return called;
    }
    bool tick(JNIEnv* env){
        game=env;
        for(;;){
            XrEventDataBuffer event{XR_TYPE_EVENT_DATA_BUFFER};
            auto result=xrPollEvent(instance,&event);
            if(result==XR_EVENT_UNAVAILABLE) break;
            if(result!=XR_SUCCESS || event.type==XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) return false;
            if(event.type!=XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) continue;
            auto state=reinterpret_cast<XrEventDataSessionStateChanged*>(&event)->state;
            focused=state==XR_SESSION_STATE_FOCUSED;
            if(!focused) lastPairTime=0;
            if(!focused) worldBoost(false);
            if(state==XR_SESSION_STATE_READY && !active){
                XrSessionBeginInfo begin{XR_TYPE_SESSION_BEGIN_INFO};
                begin.primaryViewConfigurationType=XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
                CHECK(xrBeginSession(session,&begin));
                active=true;governor.reset();preferGameplay();preferRate();
                filterRetry=0;filterFailures=0;
                pacing.resetSession();reported=std::chrono::steady_clock::now();
            }else if(state==XR_SESSION_STATE_STOPPING && active){
                active=false;CHECK(xrEndSession(session));
            }else if(state==XR_SESSION_STATE_EXITING || state==XR_SESSION_STATE_LOSS_PENDING){
                closed=state==XR_SESSION_STATE_EXITING;
                return false;
            }
        }
        if(!active){std::this_thread::sleep_for(std::chrono::milliseconds(8));return true;}
        return frame();
    }
    void shutdown(JNIEnv* env,JNIEnv* androidEnv){
        if(bridge) env->DeleteGlobalRef(bridge);
        copier.close();gpuTime.close();heat.stop();
        for(auto& pool:destinations) if(!pool.empty()) glDeleteFramebuffers(static_cast<GLsizei>(pool.size()),pool.data());
        for(auto eye:eyes) if(eye) xrDestroySwapchain(eye);
        for(auto aim:poses) if(aim) xrDestroySpace(aim);
        if(head) xrDestroySpace(head);
        if(set) xrDestroyActionSet(set);
        display=EGL_NO_DISPLAY; // borrowed EGL context belongs to Minecraft
        close();
        androidEnv->DeleteGlobalRef(activity);
    }
};
thread_local std::unique_ptr<LiveSession> live;
std::atomic_bool xrWanted{false};
thread_local bool exitRequested=false;
}
extern "C" JNIEXPORT jstring JNICALL Java_dev_voxyquest_runtime_XrProbe_startLoader(JNIEnv* env,jclass,jobject context){
    PFN_xrInitializeLoaderKHR init=nullptr;
    XrLoaderInitInfoAndroidKHR info{XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR};
    JavaVM* vm=nullptr;
    env->GetJavaVM(&vm);
    info.applicationVM=vm;
    static jobject kept=nullptr; // The loader may keep it.
    if(!kept) kept=env->NewGlobalRef(context);
    info.applicationContext=kept;
    XrResult ready=xrGetInstanceProcAddr(XR_NULL_HANDLE,"xrInitializeLoaderKHR",reinterpret_cast<PFN_xrVoidFunction*>(&init));
    if(ready==XR_SUCCESS) ready=init(reinterpret_cast<XrLoaderInitInfoBaseHeaderKHR*>(&info));
    uint32_t count=0;
    XrResult found=ready==XR_SUCCESS?xrEnumerateInstanceExtensionProperties(nullptr,0,&count,nullptr):ready;
    if(env->ExceptionCheck()) env->ExceptionClear();
    char text[96];
    std::snprintf(text,sizeof(text),"Loader start %d, runtime %d, %u extensions",int(ready),int(found),count);
    return env->NewStringUTF(text);
}
extern "C" JNIEXPORT jstring JNICALL Java_dev_voxyquest_runtime_XrProbe_openLibrary(JNIEnv* env,jclass,jstring path){
    auto name=env->GetStringUTFChars(path,nullptr);
    if(!name) return nullptr;
    void* library=dlopen(name,RTLD_NOW|RTLD_LOCAL);
    env->ReleaseStringUTFChars(path,name);
    const char* error=library?nullptr:dlerror();
    return env->NewStringUTF(library?"runtime library opened":error?error:"runtime library did not open");
}
extern "C" JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_ClientActivity_00024Immersive_enter(JNIEnv* env,jobject self){
    std::lock_guard<std::mutex> lock(displayLock);
    env->GetJavaVM(&art);
    if(requested) env->DeleteGlobalRef(requested);
    requested=env->NewGlobalRef(self);
    xrWanted=true;
}
extern "C" JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_ClientActivity_00024Immersive_leave(JNIEnv* env,jobject self){
    std::lock_guard<std::mutex> lock(displayLock);
    if(requested && env->IsSameObject(requested,self)){
        env->DeleteGlobalRef(requested);requested=nullptr;xrWanted=false;
    }
}
extern "C" JNIEXPORT void JNICALL GPU(exitVr)(JNIEnv*,jclass){exitRequested=true;}
extern "C" JNIEXPORT void JNICALL GPU(worldBoost)(JNIEnv*,jclass,jboolean begin){
    if(live) live->worldBoost(begin);
}
extern "C" JNIEXPORT jboolean JNICALL GPU(loadingFrame)(JNIEnv* env,jclass){
    return live && xrWanted && live->game==env && live->loadingFrame();
}
extern "C" JNIEXPORT jboolean JNICALL GPU(xrFrame)(JNIEnv* env,jclass){
    if(!current || (!xrWanted && !live && !current->detached)) return false;
    if(!xrWanted && !live){
        {
            std::lock_guard<std::mutex> lock(displayLock);
            if(replacement){
                if(current->changeSurface(replacement)){ANativeWindow_release(output);output=replacement;}
                else ANativeWindow_release(replacement);
                replacement=nullptr;
            }
        }
        // Nothing is visible between the two windows. Do not spin at full speed.
        if(current->detached) std::this_thread::sleep_for(std::chrono::milliseconds(10));
        return false;
    }
    JNIEnv* androidEnv=nullptr;
    if(art->GetEnv(reinterpret_cast<void**>(&androidEnv),JNI_VERSION_1_6)!=JNI_OK &&
       attachNamed(art,&androidEnv)!=JNI_OK) return false;
    jobject next=nullptr;
    ANativeWindow* window=nullptr;
    {
        std::lock_guard<std::mutex> lock(displayLock);
        if(requested && xrWanted) next=androidEnv->NewLocalRef(requested);
        else {window=replacement;replacement=nullptr;}
    }
    if(live && !androidEnv->IsSameObject(live->activity,next)){
        live->shutdown(env,androidEnv);live.reset();current->state={};
    }
    if(!next){
        if(window){
            if(current->changeSurface(window)){ANativeWindow_release(output);output=window;}
            else ANativeWindow_release(window);
        }
        return false;
    }
    bool ok=true;
    if(!live){
        live=std::make_unique<LiveSession>();
        live->activity=androidEnv->NewGlobalRef(next);
        ok=(current->detached || current->changeSurface(nullptr)) && live->start(env);
        current->state={}; // OpenXR created its swapchains in this context.
    }
    if(!ok || !live->tick(env) || exitRequested){
        INFO("Ending immersive client session: %s",exitRequested?"VR was switched off in the game":live->closed?"the headset closed it":
            env->ExceptionCheck()?"the game had an error":!ok?"it could not start":"the headset reported an error or was lost");
        if(!exitRequested && !live->closed){
            auto failClass=androidEnv->GetObjectClass(next);
            auto failure=androidEnv->GetMethodID(failClass,"setResult","(I)V");
            if(failure) androidEnv->CallVoidMethod(next,failure,jint(1));
            androidEnv->DeleteLocalRef(failClass);
        }
        exitRequested=false;
        live->shutdown(env,androidEnv);live.reset();current->state={};
        auto cls=androidEnv->GetObjectClass(next);
        androidEnv->CallVoidMethod(next,androidEnv->GetMethodID(cls,"finish","()V"));
        androidEnv->DeleteLocalRef(cls);
        xrWanted=false;
    }
    androidEnv->DeleteLocalRef(next);
    return true;
}
