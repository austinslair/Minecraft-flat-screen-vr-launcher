#pragma once

#include <GLES3/gl3.h>
#include <openxr/openxr.h>
#include <vector>
#include "multiview.h"

namespace voxy {

// Called on the session's GLES thread with the eye framebuffer bound.
// Return false to discard the pair. The callback must never throw.
using DrawEye = bool (*)(void*, unsigned eye, const XrView&, XrTime) noexcept;

using DrawViews = bool (*)(void*, const XrView (&)[2], XrTime) noexcept;

class Stereo final {
public:
    Stereo() = default;
    ~Stereo();
    Stereo(const Stereo&) = delete;
    Stereo& operator=(const Stereo&) = delete;

    // Borrow a two-layer, single-sample GL_TEXTURE_2D_ARRAY swapchain.
    // Destroy Stereo while the context and the swapchain are still alive.
    bool attach(XrSession, XrSpace, XrSwapchain, int width, int height,
                const GLuint* textures, unsigned count, bool singlePass=false);
    // Call only between a successful xrBeginSession and the STOPPING event.
    // A negative result stops the loop. Recreate the session on runtime loss.
    XrResult frame(DrawEye, void* user, bool& submitted);

    XrResult frame(DrawViews, void* user, bool& submitted);
    // Available only during an eye callback, for runtimes drawing both eyes together.
    const XrView& locatedView(unsigned index) const {return located[index];}
private:
    XrView located[2]{};
    XrResult submit(DrawEye, DrawViews, void*, bool&);
    Multiview multiview;
    unsigned imageCount=0;
    bool paired=false;
    XrSession session = XR_NULL_HANDLE;
    XrSpace space = XR_NULL_HANDLE;
    XrSwapchain chain = XR_NULL_HANDLE;
    int width = 0, height = 0;
    std::vector<GLuint> targets;
    GLuint depth = 0;
    XrResult drawPair(XrTime, DrawEye, DrawViews, void*, XrCompositionLayerProjectionView*, bool&);
};

} // namespace voxy
