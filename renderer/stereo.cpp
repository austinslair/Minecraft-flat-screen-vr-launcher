#include "stereo.h"

namespace voxy {

Stereo::~Stereo() {
    if (!targets.empty()) glDeleteFramebuffers(targets.size(), targets.data());
    if (depth) glDeleteRenderbuffers(1, &depth);
}

bool Stereo::attach(XrSession s, XrSpace origin, XrSwapchain images, int w, int h,
                    const GLuint* textures, unsigned count, bool singlePass) {
    if (session || depth || !targets.empty() || !s || !origin || !images || !textures ||
        !count || count > 1024 || w <= 0 || h <= 0) return false;
    if (singlePass) {
        if (!multiview.attach(w,h,textures,count)) return false;
    } else {
        // Prebuild both views of every image. Color storage belongs to OpenXR.
        // Eye draws run serially and clear depth, so only one depth buffer is needed.
        targets.resize(count * 2);
        glGenFramebuffers(targets.size(), targets.data());
        glGenRenderbuffers(1, &depth);
        if (!depth) return false;
        glBindRenderbuffer(GL_RENDERBUFFER, depth);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, w, h);
        glBindRenderbuffer(GL_RENDERBUFFER, 0);
        for (unsigned i = 0; i < targets.size(); ++i) {
            if (!textures[i / 2] || !targets[i]) return false;
            glBindFramebuffer(GL_FRAMEBUFFER, targets[i]);
            glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, textures[i / 2], 0, i % 2);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depth);
            bool complete = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            if (!complete) return false;
        }
        if (glGetError() != GL_NO_ERROR) return false;
    }
    paired=singlePass;
    imageCount=count;
    session = s;
    space = origin;
    chain = images;
    width = w;
    height = h;
    return true;
}

XrResult Stereo::drawPair(XrTime time, DrawEye draw, DrawViews both, void* user,
                          XrCompositionLayerProjectionView* projection, bool& ready) {
    XrViewLocateInfo where{XR_TYPE_VIEW_LOCATE_INFO};
    where.viewConfigurationType = XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
    where.displayTime = time;
    where.space = space;
    XrViewState state{XR_TYPE_VIEW_STATE};
    XrView views[2]{{XR_TYPE_VIEW}, {XR_TYPE_VIEW}};
    uint32_t count = 0;
    XrResult r = xrLocateViews(session, &where, &state, 2, &count, views);
    if (r != XR_SUCCESS) return r;
    constexpr auto valid = XR_VIEW_STATE_POSITION_VALID_BIT | XR_VIEW_STATE_ORIENTATION_VALID_BIT;
    if (count != 2 || (state.viewStateFlags & valid) != valid) return XR_SUCCESS;

    located[0]=views[0];located[1]=views[1];
    uint32_t index = 0;
    XrSwapchainImageAcquireInfo acquire{XR_TYPE_SWAPCHAIN_IMAGE_ACQUIRE_INFO};
    r = xrAcquireSwapchainImage(chain, &acquire, &index);
    if (r != XR_SUCCESS) return r;
    XrSwapchainImageWaitInfo wait{XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO};
    wait.timeout = XR_INFINITE_DURATION;
    r = xrWaitSwapchainImage(chain, &wait);
    // Releasing an image that never became writable is invalid.
    if (r != XR_SUCCESS) return r == XR_TIMEOUT_EXPIRED ? XR_ERROR_RUNTIME_FAILURE : r;

    bool complete = index < imageCount;
    for (unsigned eye = 0; complete && eye < 2; ++eye) {
        auto& layer = projection[eye];
        layer.type = XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW;
        layer.pose = views[eye].pose;
        layer.fov = views[eye].fov;
        layer.subImage = {chain, {{0, 0}, {width, height}}, eye};

    }
    for (unsigned eye=0; complete && eye<(paired?1u:2u); ++eye) {
        GLuint target=paired ? multiview.target(index) : targets[index*2+eye];
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glViewport(0, 0, width, height);
        glDisable(GL_SCISSOR_TEST);
        glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
        glDepthMask(GL_TRUE);
        glStencilMask(~0u);
        constexpr GLfloat black[] = {0, 0, 0, 1};
        glClearBufferfv(GL_COLOR, 0, black);
        glClearBufferfi(GL_DEPTH_STENCIL, 0, 1, 0);
        complete = paired ? both(user, views, time) : draw(user, eye, views[eye], time);
        // Depth and stencil are private scratch, cleared again on the next eye.
        // Rebind in case the callback finished on a different framebuffer.
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
        constexpr GLenum scratch[] = {GL_DEPTH_ATTACHMENT, GL_STENCIL_ATTACHMENT};
        glInvalidateFramebuffer(GL_DRAW_FRAMEBUFFER, 2, scratch);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glFlush();
    XrSwapchainImageReleaseInfo release{XR_TYPE_SWAPCHAIN_IMAGE_RELEASE_INFO};
    r = xrReleaseSwapchainImage(chain, &release);
    if (r != XR_SUCCESS) return r;
    if (index >= imageCount) return XR_ERROR_RUNTIME_FAILURE;
    ready = complete;
    return XR_SUCCESS;
}

XrResult Stereo::frame(DrawEye draw, void* user, bool& submitted) {
    return submit(draw,nullptr,user,submitted);
}

XrResult Stereo::frame(DrawViews both, void* user, bool& submitted) {
    return submit(nullptr,both,user,submitted);
}

XrResult Stereo::submit(DrawEye draw, DrawViews both, void* user, bool& submitted) {
    submitted = false;
    if (!session || (paired ? !both : !draw)) return XR_ERROR_VALIDATION_FAILURE;
    XrFrameState state{XR_TYPE_FRAME_STATE};
    XrFrameWaitInfo wait{XR_TYPE_FRAME_WAIT_INFO};
    XrResult r = xrWaitFrame(session, &wait, &state);
    if (r != XR_SUCCESS) return r;
    XrFrameBeginInfo begin{XR_TYPE_FRAME_BEGIN_INFO};
    r = xrBeginFrame(session, &begin);
    if (XR_FAILED(r)) return r;
    // XR_FRAME_DISCARDED refers to the preceding frame. This frame has begun.
    if (r == XR_FRAME_DISCARDED) r = XR_SUCCESS;
    XrCompositionLayerProjectionView views[2]{};
    bool ready = false;
    if (state.shouldRender && r != XR_SESSION_LOSS_PENDING)
        r = drawPair(state.predictedDisplayTime, draw, both, user, views, ready);

    XrCompositionLayerProjection pair{XR_TYPE_COMPOSITION_LAYER_PROJECTION};
    pair.space = space;
    pair.viewCount = 2;
    pair.views = views;
    auto* layer = reinterpret_cast<const XrCompositionLayerBaseHeader*>(&pair);
    XrFrameEndInfo end{XR_TYPE_FRAME_END_INFO};
    end.displayTime = state.predictedDisplayTime;
    end.environmentBlendMode = XR_ENVIRONMENT_BLEND_MODE_OPAQUE;
    end.layerCount = ready ? 1 : 0;
    end.layers = ready ? &layer : nullptr;
    XrResult ended = xrEndFrame(session, &end);
    submitted = ready && ended == XR_SUCCESS;
    return ended != XR_SUCCESS ? ended : r;
}

} // namespace voxy
