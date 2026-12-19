#include "vr_transparency.h"
#include <cassert>
#include <iostream>
#include <iterator>

int main() {
    const std::string original((std::istreambuf_iterator<char>(std::cin)), {});
    std::string shader = original;
    using voxyquest::fitTransparency;
    assert(!fitTransparency(shader, 32) && shader == original);
    assert(fitTransparency(shader, 16));
    assert(!fitTransparency(shader, 16));
    assert(shader.find("CloudsDepthSampler") == std::string::npos);
    assert(shader.find("WeatherDepthSampler") == std::string::npos);
    assert(shader.find("texture(VrHandsDepthSampler") != std::string::npos);
    assert(shader.find("texture(VrUnoccludedDepthSampler") != std::string::npos);
    assert(shader.find("texture(CloudsSampler") != std::string::npos);
    assert(shader.find("texture(WeatherSampler") != std::string::npos);
    int n = 0;
    for (size_t pos = 0; (pos = shader.find("uniform sampler2D ", pos)) != std::string::npos; ++pos) ++n;
    assert(n == 16);
    auto other = original;
    other.replace(other.find("WeatherDepthSampler"), 1, "X");
    auto before = other;
    assert(!fitTransparency(other, 16) && other == before);
    std::cout << shader;
}
