#include <android/native_activity.h>
#include <android/log.h>
#include <android/input.h>
#include <android/looper.h>
#include <android/window.h>
#include <cstdio>
#include <string>
#include <EGL/egl.h>
#include "scene.h"
#define XR_USE_PLATFORM_ANDROID
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <openxr/openxr_platform.h>
#include <atomic>
#include <thread>
#include <cstring>
#include <algorithm>

// Only the OpenXR worker writes the rolling log. Keep the prior run across restarts.
struct SessionLog {
    FILE* file=nullptr;
    using Clock=std::chrono::steady_clock;
    Clock::time_point start=Clock::now();
    void open(const char* dir) {
        if (!dir) return;
        std::string path=std::string(dir)+"/valley.log";
        std::rename(path.c_str(),(std::string(dir)+"/previous.log").c_str());
        file=std::fopen(path.c_str(),"w");
    }
    template<class... Args> void write(const char* format, Args... args) {
        char line[384];
        std::snprintf(line,sizeof(line),format,args...);
        double seconds=std::chrono::duration<double>(Clock::now()-start).count();
        __android_log_print(ANDROID_LOG_INFO,"VoxyStereo","%.3f %s",seconds,line);
        if(file) { std::fprintf(file,"%.3f %s\n",seconds,line); std::fflush(file); }
    }
    ~SessionLog(){if(file) std::fclose(file);}
};
static thread_local SessionLog journal;
#define INFO(...) journal.write(__VA_ARGS__)
#define CHECK(call) do { XrResult code = (call); if (code != XR_SUCCESS) { INFO("%s XR result %d", #call, code); return false; } } while (0)

struct Test {
    std::atomic_bool stop{false};
    std::thread worker;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    XrInstance instance{};
    XrSession session{};
    XrSpace space{};
    XrSwapchain chain{};
    XrSystemId system{};

    PFN_xrGetDisplayRefreshRateFB readRate{};
    PFN_xrRequestDisplayRefreshRateFB requestRate{};
    PFN_xrEnumerateDisplayRefreshRatesFB listRates{};

    int currentHz() const {
        float hz=0;
        return readRate && readRate(session,&hz)==XR_SUCCESS ? int(std::round(hz)) : 0;
    }

    void prefer120() {
        uint32_t n=0;
        if (!listRates || !requestRate || listRates(session,0,&n,nullptr)!=XR_SUCCESS || !n) return;
        std::vector<float> rates(n);
        if (listRates(session,n,&n,rates.data())!=XR_SUCCESS) return;
        for (float hz:rates) if (std::abs(hz-120.f)<.1f) {
            XrResult result=requestRate(session,hz);
            INFO("120 Hz request result %d",result);
            return;
        }
    }

    void close() {
        if (chain) xrDestroySwapchain(chain);
        if (space) xrDestroySpace(space);
        if (session) xrDestroySession(session);
        if (instance) xrDestroyInstance(instance);
        if (display) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (surface) eglDestroySurface(display, surface);
            if (context) eglDestroyContext(display, context);
            eglTerminate(display);
        }
    }

    bool open(ANativeActivity* app) {
        PFN_xrInitializeLoaderKHR init{};
        CHECK(xrGetInstanceProcAddr(XR_NULL_HANDLE, "xrInitializeLoaderKHR",
                                    reinterpret_cast<PFN_xrVoidFunction*>(&init)));
        XrLoaderInitInfoAndroidKHR loader{XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR};
        loader.applicationVM = app->vm;
        loader.applicationContext = app->clazz;
        CHECK(init(reinterpret_cast<XrLoaderInitInfoBaseHeaderKHR*>(&loader)));
        XrInstanceCreateInfoAndroidKHR android{XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR};
        android.applicationVM = app->vm;
        android.applicationActivity = app->clazz;
        const char* extensions[] = {"XR_KHR_android_create_instance", "XR_KHR_opengl_es_enable",
                                    XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME};
        uint32_t total=0;
        CHECK(xrEnumerateInstanceExtensionProperties(nullptr,0,&total,nullptr));
        std::vector<XrExtensionProperties> supported(total,XrExtensionProperties{XR_TYPE_EXTENSION_PROPERTIES});
        CHECK(xrEnumerateInstanceExtensionProperties(nullptr,total,&total,supported.data()));
        bool canRequest=false;
        for(const auto& ext:supported)
            if(!std::strcmp(ext.extensionName,extensions[2])) canRequest=true;
        XrInstanceCreateInfo ci{XR_TYPE_INSTANCE_CREATE_INFO, &android};
        strcpy(ci.applicationInfo.applicationName, "VoxyQuest Stereo Test");
        ci.applicationInfo.apiVersion = XR_MAKE_VERSION(1,0,0);
        ci.enabledExtensionCount = canRequest ? 3 : 2;
        ci.enabledExtensionNames = extensions;
        CHECK(xrCreateInstance(&ci, &instance));
        if(canRequest) {
            xrGetInstanceProcAddr(instance,"xrGetDisplayRefreshRateFB",reinterpret_cast<PFN_xrVoidFunction*>(&readRate));
            xrGetInstanceProcAddr(instance,"xrRequestDisplayRefreshRateFB",reinterpret_cast<PFN_xrVoidFunction*>(&requestRate));
            xrGetInstanceProcAddr(instance,"xrEnumerateDisplayRefreshRatesFB",reinterpret_cast<PFN_xrVoidFunction*>(&listRates));
        }
        XrSystemGetInfo sys{XR_TYPE_SYSTEM_GET_INFO};
        sys.formFactor = XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY;
        CHECK(xrGetSystem(instance, &sys, &system));
        PFN_xrGetOpenGLESGraphicsRequirementsKHR requirements{};
        CHECK(xrGetInstanceProcAddr(instance, "xrGetOpenGLESGraphicsRequirementsKHR",
                                    reinterpret_cast<PFN_xrVoidFunction*>(&requirements)));
        XrGraphicsRequirementsOpenGLESKHR req{XR_TYPE_GRAPHICS_REQUIREMENTS_OPENGL_ES_KHR};
        CHECK(requirements(instance, system, &req));
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (!eglInitialize(display, nullptr, nullptr)) return false;
        EGLint attrs[] = {EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_SAMPLES,0,EGL_NONE};
        EGLConfig config;
        EGLint n;
        if (!eglChooseConfig(display, attrs, &config, 1, &n) || !n) return false;
        EGLint ver[] = {EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        EGLint dims[] = {EGL_WIDTH,16,EGL_HEIGHT,16,EGL_NONE};
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, ver);
        surface = eglCreatePbufferSurface(display, config, dims);
        if (!context || !surface || !eglMakeCurrent(display, surface, surface, context)) return false;
        XrGraphicsBindingOpenGLESAndroidKHR binding{XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR};
        binding.display = display;
        binding.config = config;
        binding.context = context;
        XrSessionCreateInfo info{XR_TYPE_SESSION_CREATE_INFO, &binding};
        info.systemId = system;
        CHECK(xrCreateSession(instance, &info, &session));
        XrReferenceSpaceCreateInfo ref{XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
        ref.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL;
        ref.poseInReferenceSpace.orientation.w = 1;
        CHECK(xrCreateReferenceSpace(session, &ref, &space));
        return true;
    }

    bool run(JNIEnv* env,jobject activity) {
        constexpr auto stereo = XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
        XrViewConfigurationView views[2]{{XR_TYPE_VIEW_CONFIGURATION_VIEW},{XR_TYPE_VIEW_CONFIGURATION_VIEW}};
        uint32_t count;
        CHECK(xrEnumerateViewConfigurationViews(instance, system, stereo, 2, &count, views));
        if (count != 2) return false;
        CHECK(xrEnumerateSwapchainFormats(session, 0, &count, nullptr));
        std::vector<int64_t> formats(count);
        CHECK(xrEnumerateSwapchainFormats(session, count, &count, formats.data()));
        XrSwapchainCreateInfo ci{XR_TYPE_SWAPCHAIN_CREATE_INFO};
        ci.format = std::find(formats.begin(), formats.end(), GL_RGBA8) != formats.end() ? GL_RGBA8 : GL_SRGB8_ALPHA8;
        ci.usageFlags = XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT;
        ci.width = views[0].recommendedImageRectWidth;
        ci.height = views[0].recommendedImageRectHeight;
        ci.arraySize = 2;
        ci.mipCount = ci.faceCount = ci.sampleCount = 1;
        CHECK(xrCreateSwapchain(session, &ci, &chain));
        CHECK(xrEnumerateSwapchainImages(chain, 0, &count, nullptr));
        std::vector<XrSwapchainImageOpenGLESKHR> images(count, XrSwapchainImageOpenGLESKHR{XR_TYPE_SWAPCHAIN_IMAGE_OPENGL_ES_KHR});
        CHECK(xrEnumerateSwapchainImages(chain, count, &count, reinterpret_cast<XrSwapchainImageBaseHeader*>(images.data())));
        std::vector<GLuint> names;
        for (auto& image : images) names.push_back(image.image);
        voxy::Stereo renderer;
        Scene scene;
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
        if (!renderer.attach(session, space, chain, ci.width, ci.height, names.data(), count)) return false;
        bool active = false;
        unsigned pairs = 0;
        auto start = std::chrono::steady_clock::now();
        auto previous = decltype(start){};
        double maxGap=0;
        while (!stop) {
            XrEventDataBuffer event{XR_TYPE_EVENT_DATA_BUFFER};
            XrResult result = xrPollEvent(instance, &event);
            if (result == XR_SUCCESS) {
                if (event.type == XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) {
                    INFO("%s","OpenXR instance loss pending");
                    return true;
                }
                if (event.type != XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) continue;
                auto state = reinterpret_cast<XrEventDataSessionStateChanged*>(&event)->state;
                INFO("Session state %d", state);
                if (state == XR_SESSION_STATE_READY && !active) {
                    XrSessionBeginInfo begin{XR_TYPE_SESSION_BEGIN_INFO};
                    begin.primaryViewConfigurationType = stereo;
                    CHECK(xrBeginSession(session, &begin));
                    prefer120();
                    scene.timing.reset();
                    active = true;
                    start = std::chrono::steady_clock::now();
                    pairs = 0;
                    previous={};
                    maxGap=0;
                } else if (state == XR_SESSION_STATE_STOPPING && active) {
                    active = false;
                    CHECK(xrEndSession(session));
                } else if (state == XR_SESSION_STATE_EXITING || state == XR_SESSION_STATE_LOSS_PENDING) return true;
                continue;
            }
            if (result != XR_EVENT_UNAVAILABLE) {
                INFO("xrPollEvent failed %d",result);
                return false;
            }
            if (!active) {
                std::this_thread::sleep_for(std::chrono::milliseconds(10));
                continue;
            }
            bool sent;
            auto before=std::chrono::steady_clock::now();
            XrResult frame=renderer.frame(Scene::draw, &scene, sent);
            double ms=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-before).count();
            if (ms>=100 || frame!=XR_SUCCESS)
                INFO("Frame took %.1f ms, XR result %d, chunk %u",ms,frame,scene.nextChunk);
            if (frame!=XR_SUCCESS) return false;
            pairs += sent;
            auto now = std::chrono::steady_clock::now();
            if(sent){
                if(previous!=decltype(start){})
                    maxGap=std::max(maxGap,std::chrono::duration<double,std::milli>(now-previous).count());
                previous=now;
            }
            double seconds = std::chrono::duration<double>(now-start).count();
            if (seconds >= 2) {
                GLenum error=glGetError();
                if(error!=GL_NO_ERROR) INFO("GLES error 0x%x",error);
                int hz=currentHz();
                INFO("display %d Hz, draw CPU %.1f ms, GPU %.1f ms, chunk replacements %u",
                     hz,scene.timing.cpu()/10.,scene.timing.gpu()/10.,scene.nextChunk-8);
                scene.results(hz,int(std::round(pairs/seconds)),int(std::round(10*maxGap)));
                INFO("Max submission gap %.1f ms",maxGap);
                maxGap=0;
                INFO("%.1f submitted pairs/s at %ux%u per eye", pairs/seconds, ci.width, ci.height);
                pairs = 0;
                start = now;
            }
        }
        return true;
    }
};

extern "C" void ANativeActivity_onCreate(ANativeActivity* activity, void*, size_t) {
    ANativeActivity_setWindowFlags(activity, AWINDOW_FLAG_KEEP_SCREEN_ON, 0);
    // NativeActivity hands its input channel to the app. Drain it on the UI
    // looper even while xrWaitFrame blocks the separate rendering thread.
    activity->callbacks->onInputQueueCreated=[](ANativeActivity*, AInputQueue* queue) {
        AInputQueue_attachLooper(queue, ALooper_forThread(), ALOOPER_POLL_CALLBACK,
            [](int, int, void* data) -> int {
                auto* input=static_cast<AInputQueue*>(data);
                AInputEvent* event=nullptr;
                while(AInputQueue_getEvent(input,&event)>=0) {
                    if(AInputQueue_preDispatchEvent(input,event)) continue;
                    AInputQueue_finishEvent(input,event,0);
                }
                return 1;
            },queue);
    };
    activity->callbacks->onInputQueueDestroyed=[](ANativeActivity*, AInputQueue* queue) {
        AInputQueue_detachLooper(queue);
    };
    auto* test = new Test;
    activity->instance = test;
    activity->callbacks->onDestroy = [](ANativeActivity* app) {
        auto* t = static_cast<Test*>(app->instance);
        t->stop = true;
        t->worker.join();
        delete t;
    };
    test->worker = std::thread([activity,test] {
        journal.open(activity->internalDataPath);
        INFO("%s","Block section test started");
        JNIEnv* env = nullptr;
        if (activity->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            ANativeActivity_finish(activity);
            return;
        }
        if (!test->open(activity) || !test->run(env,activity->clazz)) INFO("Test stopped, EGL %x", eglGetError());
        INFO("Closing session, Android destroy requested=%d",int(test->stop.load()));
        test->close();
        INFO("%s","Session closed");
        if (!test->stop) ANativeActivity_finish(activity);
        activity->vm->DetachCurrentThread();
    });
}
