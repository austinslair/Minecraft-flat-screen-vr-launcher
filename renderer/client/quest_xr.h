#pragma once
// Included once by gpu.cpp. ART owns the Activity. Only the Minecraft GL
// thread uses the OpenXR session and the JVM callback during xrWaitFrame.
namespace {
JavaVM* art=nullptr;
jobject requested=nullptr;
struct LiveSession : Session<LiveSession> {
    std::unique_ptr<voxy::Stereo> stereo;
    jobject activity=nullptr;
    bool active=false,focused=false;
    int w=0,h=0;
    GLuint read=0;
    XrSpace head{};
    XrActionSet set{};
    XrAction actions[10]{};
    XrSpace aims[2]{};
    jlong textures[2]{};
    float input[7]{};
    JNIEnv* game=nullptr;
    jclass bridge=nullptr;
    jmethodID render=nullptr;
    bool controls(){
        XrActionSetCreateInfo info{XR_TYPE_ACTION_SET_CREATE_INFO};
        strcpy(info.actionSetName,"game");
        strcpy(info.localizedActionSetName,"Minecraft");
        CHECK(xrCreateActionSet(instance,&info,&set));
        const char* paths[]={"left/input/thumbstick","right/input/thumbstick","right/input/trigger/value",
            "left/input/trigger/value","right/input/a/click","right/input/b/click","left/input/x/click","left/input/y/click","right/input/aim/pose","left/input/aim/pose"};
        const char* names[]={"move","turn","attack","use","jump","menu","inventory","return_to_launcher","right_aim","left_aim"};
        XrActionSuggestedBinding bindings[10]{};
        for(int i=0;i<10;++i){
            XrActionCreateInfo action{XR_TYPE_ACTION_CREATE_INFO};
            action.actionType=i<2?XR_ACTION_TYPE_VECTOR2F_INPUT:i<4?XR_ACTION_TYPE_FLOAT_INPUT:i<8?XR_ACTION_TYPE_BOOLEAN_INPUT:XR_ACTION_TYPE_POSE_INPUT;
            strcpy(action.actionName,names[i]);
            strcpy(action.localizedActionName,names[i]);
            CHECK(xrCreateAction(set,&action,&actions[i]));
            bindings[i].action=actions[i];
            auto path=std::string("/user/hand/")+paths[i];
            CHECK(xrStringToPath(instance,path.c_str(),&bindings[i].binding));
        }
        XrInteractionProfileSuggestedBinding hints{XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING};
        CHECK(xrStringToPath(instance,"/interaction_profiles/oculus/touch_controller",&hints.interactionProfile));
        hints.countSuggestedBindings=10;
        hints.suggestedBindings=bindings;
        CHECK(xrSuggestInteractionProfileBindings(instance,&hints));
        XrSessionActionSetsAttachInfo attach{XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO};
        attach.countActionSets=1;attach.actionSets=&set;
        CHECK(xrAttachSessionActionSets(session,&attach));
        for(int i=0;i<2;i++){
            XrActionSpaceCreateInfo where{XR_TYPE_ACTION_SPACE_CREATE_INFO};
            where.action=actions[i+8];
            where.poseInActionSpace.orientation.w=1;
            CHECK(xrCreateActionSpace(session,&where,&aims[i]));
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
        int bits=0;
        for(int i=0;i<8;i++){
            XrActionStateGetInfo get{XR_TYPE_ACTION_STATE_GET_INFO};
            get.action=actions[i];
            if(i<2){
                XrActionStateVector2f v{XR_TYPE_ACTION_STATE_VECTOR2F};
                if(xrGetActionStateVector2f(session,&get,&v)==XR_SUCCESS && v.isActive){
                    input[2*i]=v.currentState.x;input[2*i+1]=v.currentState.y;
                }
            }else if(i<4){
                XrActionStateFloat v{XR_TYPE_ACTION_STATE_FLOAT};
                if(xrGetActionStateFloat(session,&get,&v)==XR_SUCCESS && v.isActive && v.currentState>.55f) bits|=1<<(i-2);
            }else{
                XrActionStateBoolean v{XR_TYPE_ACTION_STATE_BOOLEAN};
                if(xrGetActionStateBoolean(session,&get,&v)==XR_SUCCESS && v.isActive && v.currentState) bits|=1<<(i-2);
            }
        }
        input[4]=float(bits);
    }
    bool start(JNIEnv* env){
        ANativeActivity app{};
        app.vm=art;app.clazz=activity;
        if(!open(&app,current->config) || !controls()) return false;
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
        std::vector<GLuint> images;
        if(!makeChain(ci,images)) return false;
        w=ci.width;h=ci.height;
        stereo=std::make_unique<voxy::Stereo>();
        if(!stereo->attach(session,space,chain,w,h,images.data(),images.size())) return false;
        glGenFramebuffers(1,&read);
        auto cls=env->FindClass("dev/voxyquest/runtime/QuestLoop");
        if(!cls) return false;
        bridge=static_cast<jclass>(env->NewGlobalRef(cls));
        render=env->GetStaticMethodID(bridge,"render","(II[F[F)[J");
        return render!=nullptr;
    }
    static bool draw(void* user,unsigned eye,const XrView& view,XrTime time) noexcept{
        auto& s=*static_cast<LiveSession*>(user);
        auto env=s.game;
        GLint dest=0;
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&dest);
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        if(eye==0){
            constexpr auto valid=XR_SPACE_LOCATION_POSITION_VALID_BIT|XR_SPACE_LOCATION_ORIENTATION_VALID_BIT;
            XrSpaceLocation center{XR_TYPE_SPACE_LOCATION};
            if(xrLocateSpace(s.head,s.space,time,&center)!=XR_SUCCESS ||
               (center.locationFlags&valid)!=valid) return false;
            float data[45]{};
            auto pose=[](float* out,const XrPosef& p){
                out[0]=p.position.x;out[1]=p.position.y;out[2]=p.position.z;
                out[3]=p.orientation.x;out[4]=p.orientation.y;out[5]=p.orientation.z;out[6]=p.orientation.w;
            };
            pose(data,center.pose);
            for(int i=0;i<2;i++){
                const auto& v=s.stereo->locatedView(i);
                float* out=data+7+i*11;
                pose(out,v.pose);
                out[7]=v.fov.angleLeft;out[8]=v.fov.angleRight;out[9]=v.fov.angleDown;out[10]=v.fov.angleUp;
                XrSpaceLocation aim{XR_TYPE_SPACE_LOCATION};
                if(s.focused && xrLocateSpace(s.aims[i],s.space,time,&aim)==XR_SUCCESS &&
                   (aim.locationFlags&valid)==valid){
                    data[29+i*8]=1;
                    pose(data+30+i*8,aim.pose);
                }
            }
            auto values=env->NewFloatArray(45);
            if(!values) return false;
            auto controls=env->NewFloatArray(5);
            if(!controls){env->DeleteLocalRef(values);return false;}
            env->SetFloatArrayRegion(values,0,45,data);
            env->SetFloatArrayRegion(controls,0,5,s.input);
            auto ids=static_cast<jlongArray>(env->CallStaticObjectMethod(s.bridge,s.render,s.w,s.h,values,controls));
            env->DeleteLocalRef(values);env->DeleteLocalRef(controls);
            if(env->ExceptionCheck() || !ids) return false;
            env->GetLongArrayRegion(ids,0,2,s.textures);
            env->DeleteLocalRef(ids);
            if(env->ExceptionCheck()) return false;
        }
        jlong frame=s.textures[eye];
        if(!frame) return false;
        glBindFramebuffer(GL_READ_FRAMEBUFFER,s.read);
        glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,GLuint(frame>>32),0);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
        glDisable(GL_SCISSOR_TEST);
        glBlitFramebuffer(0,0,(frame>>16)&65535,frame&65535,0,0,s.w,s.h,GL_COLOR_BUFFER_BIT,GL_LINEAR);
        glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
        return glGetError()==GL_NO_ERROR;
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
            if(state==XR_SESSION_STATE_READY && !active){
                XrSessionBeginInfo begin{XR_TYPE_SESSION_BEGIN_INFO};
                begin.primaryViewConfigurationType=XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
                CHECK(xrBeginSession(session,&begin));
                active=true;prefer120();
            }else if(state==XR_SESSION_STATE_STOPPING && active){
                active=false;CHECK(xrEndSession(session));
            }else if(state==XR_SESSION_STATE_EXITING || state==XR_SESSION_STATE_LOSS_PENDING) return false;
        }
        if(!active){std::this_thread::sleep_for(std::chrono::milliseconds(8));return true;}
        pollControls();
        if((int(input[4])&32)!=0) return false;
        bool sent=false;
        CHECK(stereo->frame(draw,this,sent));
        return !env->ExceptionCheck();
    }
    void shutdown(JNIEnv* env,JNIEnv* androidEnv){
        if(bridge) env->DeleteGlobalRef(bridge);
        if(read) glDeleteFramebuffers(1,&read);
        stereo.reset();
        for(auto aim:aims) if(aim) xrDestroySpace(aim);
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
extern "C" JNIEXPORT jboolean JNICALL GPU(xrFrame)(JNIEnv* env,jclass){
    if(!current || (!xrWanted && !live && !current->detached)) return false;
    if(!xrWanted && !live){
        std::lock_guard<std::mutex> lock(displayLock);
        if(replacement){
            if(current->changeSurface(replacement)){ANativeWindow_release(output);output=replacement;}
            else ANativeWindow_release(replacement);
            replacement=nullptr;
        }
        return false;
    }
    JNIEnv* androidEnv=nullptr;
    if(art->GetEnv(reinterpret_cast<void**>(&androidEnv),JNI_VERSION_1_6)!=JNI_OK &&
       art->AttachCurrentThread(&androidEnv,nullptr)!=JNI_OK) return false;
    jobject next=nullptr;
    ANativeWindow* window=nullptr;
    {
        std::lock_guard<std::mutex> lock(displayLock);
        if(requested && xrWanted) next=androidEnv->NewLocalRef(requested);
        else {window=replacement;replacement=nullptr;}
    }
    if(live && !androidEnv->IsSameObject(live->activity,next)){
        live->shutdown(env,androidEnv);live.reset();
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
    }
    if(!ok || !live->tick(env) || exitRequested){
        INFO("%s","Ending immersive client session");
        if(!exitRequested && (int(live->input[4])&32)==0){
            auto failClass=androidEnv->GetObjectClass(next);
            auto failure=androidEnv->GetMethodID(failClass,"setResult","(I)V");
            if(failure) androidEnv->CallVoidMethod(next,failure,jint(1));
            androidEnv->DeleteLocalRef(failClass);
        }
        exitRequested=false;
        live->shutdown(env,androidEnv);live.reset();
        auto cls=androidEnv->GetObjectClass(next);
        androidEnv->CallVoidMethod(next,androidEnv->GetMethodID(cls,"finish","()V"));
        androidEnv->DeleteLocalRef(cls);
        xrWanted=false;
    }
    androidEnv->DeleteLocalRef(next);
    return true;
}
