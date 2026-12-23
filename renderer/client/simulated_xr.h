#pragma once
// Included once by gpu.cpp, only in the x86 emulator build. A file named
// simulated-headset stands in for OpenXR. It holds head pitch and yaw in degrees, then, if
// wanted, how far the lenses shift to the side and how far the head turns with every frame.
// Both eyes appear side by side in the window, so CI can look at the VR picture.
#include <cmath>
#include <cstdio>
#include <vector>
namespace {
EyeCopy simulatedCopy;
bool simulatedReady=false;
float shownPitch=1e9f,shownYaw=0,shownLens=0,shownSpin=0;
int steady=0;
// The eye now in the read framebuffer, top row first, as a PPM image.
void saveEye(int eye,int size){
    std::vector<unsigned char> rgba(size*size*4);
    // Older versions of the game leave their own transfer settings behind.
    GLint buffer=0,old[4];
    const GLenum names[]={GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS,GL_PACK_ALIGNMENT};
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&buffer);
    glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
    for(int i=0;i<4;i++){glGetIntegerv(names[i],&old[i]);glPixelStorei(names[i],i==3?4:0);}
    glReadPixels(0,0,size,size,GL_RGBA,GL_UNSIGNED_BYTE,rgba.data());
    for(int i=0;i<4;i++) glPixelStorei(names[i],old[i]);
    glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
    FILE* out=std::fopen(eye?"right.part":"left.part","wb");
    if(!out) return;
    std::fprintf(out,"P6 %d %d 255\n",size,size);
    for(int y=size-1;y>=0;y--) for(int x=0;x<size;x++) std::fwrite(&rgba[(y*size+x)*4],1,3,out);
    std::fclose(out);
    std::rename(eye?"right.part":"left.part",eye?"right.ppm":"left.ppm");
}
}
extern "C" {
JNIEXPORT void JNICALL GPU(worldBoost)(JNIEnv*,jclass,jboolean){}
JNIEXPORT jboolean JNICALL GPU(loadingFrame)(JNIEnv*,jclass){return false;}
JNIEXPORT void JNICALL GPU(exitVr)(JNIEnv*,jclass){}
JNIEXPORT jboolean JNICALL GPU(xrFrame)(JNIEnv* env,jclass loop){
    float pitch=0,yaw=0,lens=0,spin=0;
    FILE* file=std::fopen("simulated-headset","r");
    simulating=file!=nullptr;
    if(!file || !current) return false;
    if(std::fscanf(file,"%f %f %f %f",&pitch,&yaw,&lens,&spin)<1) pitch=yaw=0;
    std::fclose(file);
    steady=pitch==shownPitch && yaw==shownYaw && lens==shownLens && spin==shownSpin?steady+1:0;
    shownPitch=pitch;shownYaw=yaw;shownLens=lens;shownSpin=spin;
    if(steady<25) yaw-=spin*float(25-steady); // Still turning when the picture is taken.
    if(!simulatedReady && !(simulatedReady=simulatedCopy.init(env,false,true))) return false;
    constexpr float rad=3.14159265f/360; // Half angles in degrees.
    float cp=std::cos(pitch*rad),sp=std::sin(pitch*rad),cy=std::cos(yaw*rad),sy=std::sin(yaw*rad);
    float q[]={cy*sp,sy*cp,-sy*sp,cy*cp}; // Yaw, then pitch.
    float data[61]{};
    auto pose=[&](float* out,float side,float y,float z,const float* turn){
        out[0]=side*std::cos(2*yaw*rad);out[1]=y;out[2]=z-side*std::sin(2*yaw*rad);
        for(int i=0;i<4;i++) out[3+i]=turn[i];
    };
    pose(data,0,1.62f,0,q);
    for(int i=0;i<2;i++){
        float* eye=data+7+i*11;
        pose(eye,i?.032f:-.032f,1.62f,0,q);
        eye[7]=i?-.7f:-.8f;eye[8]=i?.8f:.7f;eye[9]=-.85f;eye[10]=.75f; // Uneven, like a Quest.
        eye[7]+=i?-lens:lens;eye[8]+=i?-lens:lens;
    }
    // The hands stay in front of the body, with the handles 45 degrees above the aim.
    const float level[]={0,sy,0,cy},handle[]={cy*.3827f,sy*.9239f,-sy*.3827f,cy*.9239f};
    for(int i=0;i<4;i++){
        data[29+i*8]=1;
        pose(data+30+i*8,i%2?-.2f:.2f,1.25f,0,i<2?level:handle);
        data[30+i*8]-=.35f*std::sin(2*yaw*rad);
        data[32+i*8]-=.35f*std::cos(2*yaw*rad);
    }
    float input[16]={1};
    auto cls=env->FindClass("dev/voxyquest/runtime/QuestLoop");
    auto render=cls?env->GetStaticMethodID(cls,"render","(II[F[F)[J"):nullptr;
    if(!render) return false;
    auto values=env->NewFloatArray(61),controls=env->NewFloatArray(16);
    env->SetFloatArrayRegion(values,0,61,data);
    env->SetFloatArrayRegion(controls,0,16,input);
    constexpr int size=640;
    auto ids=static_cast<jlongArray>(env->CallStaticObjectMethod(cls,render,size,size,values,controls));
    env->DeleteLocalRef(values);env->DeleteLocalRef(controls);env->DeleteLocalRef(cls);
    if(env->ExceptionCheck() || !ids) return true;
    jlong textures[2]{};
    env->GetLongArrayRegion(ids,0,2,textures);
    env->DeleteLocalRef(ids);
    EGLDisplay display=eglGetCurrentDisplay();
    EGLSurface surface=eglGetCurrentSurface(EGL_DRAW);
    EGLint w=0,h=0;
    eglQuerySurface(display,surface,EGL_WIDTH,&w);
    eglQuerySurface(display,surface,EGL_HEIGHT,&h);
    for(int i=0;i<2;i++){
        // Same copy as the headset, into an image, then one half of the window.
        GLuint image=0,target=0;
        glGenTextures(1,&image);
        glBindTexture(GL_TEXTURE_2D,image);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,size,size);
        glGenFramebuffers(1,&target);
        glBindFramebuffer(GL_FRAMEBUFFER,target);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,image,0);
        simulatedCopy.draw(GLuint(textures[i]>>32),size,size);
        if(steady==25) saveEye(i,size);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,0);
        glBlitFramebuffer(0,0,size,size,i*w/2,0,(i+1)*w/2,h,GL_COLOR_BUFFER_BIT,GL_LINEAR);
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glDeleteFramebuffers(1,&target);
        glDeleteTextures(1,&image);
    }
    current->state={};
    eglSwapBuffers(display,surface);
    current->endFrame();
    return true;
}
}
