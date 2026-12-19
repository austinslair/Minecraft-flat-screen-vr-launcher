// SPDX-License-Identifier: LGPL-2.1-only
#pragma once
#include <string>

namespace voxyquest {
// Quest's fragment stage can expose only 16 samplers. The 1.21.11 stereo
// compositor uses 18. Preserve all nine color layers and the exact depths
// of the world, translucent geometry, particles, items, hands and overlays.
// Weather and clouds have already undergone the world depth test. Approximate
// their sort depth at the far edge of the visible scene in BOTH eye passes.
inline bool fitTransparency(std::string& source, int limit) {
    if (limit < 16 || limit >= 18 ||
        source.find("VrHandsDepthSampler") == std::string::npos ||
        source.find("VrUnoccludedDepthSampler") == std::string::npos ||
        source.find("VrOccludedDepthSampler") == std::string::npos ||
        source.find("depth_layers[0] = texture(MainDepthSampler") == std::string::npos)
        return false;
    std::string copy = source;
    for (const char* layer : {"Clouds", "Weather"}) {
        std::string name = std::string(layer) + "DepthSampler";
        std::string decl = "uniform sampler2D " + name + ";";
        std::string sample = "texture(" + name + ", texCoord).r";
        auto pos = copy.find(decl);
        if (pos == std::string::npos) return false;
        copy.erase(pos, decl.size());
        pos = copy.find(sample);
        if (pos == std::string::npos) return false;
        // Keep weather immediately in front of clouds when both overlap.
        copy.replace(pos, sample.size(), layer[0] == 'C' ? "depth_layers[0]" :
                     "max(0.0, depth_layers[0] - 0.000001)");
        if (copy.find(name) != std::string::npos) return false;
    }
    source.swap(copy);
    return true;
}
}
