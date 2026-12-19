#include <cassert>
#include <cstdint>
using GLenum = unsigned;
using GLsizei = int;
using GLint = int;
using GLsync = void*;
enum : unsigned {
    GL_SYNC_STATUS=0x9114, GL_SIGNALED=0x9119, GL_UNSIGNALED=0x9118,
    GL_ALREADY_SIGNALED=0x911A, GL_TIMEOUT_EXPIRED=0x911B,
    GL_CONDITION_SATISFIED=0x911C, GL_WAIT_FAILED=0x911D
};
#include "fence_status.h"

int main() {
    using voxyquest::pollFence;
    int count = 0, output[] = {-1, 73}, calls = 0;
    GLsync fence = &count;
    GLenum result = GL_TIMEOUT_EXPIRED;
    auto poll = [&](GLsync handle, unsigned flags, uint64_t timeout) {
        assert(handle == fence && !flags && !timeout);
        ++calls;
        return result;
    };
    assert(pollFence(fence, GL_SYNC_STATUS, 1, &count, output, poll));
    assert(count == 1 && output[0] == GL_UNSIGNALED);
    result = GL_ALREADY_SIGNALED;
    assert(pollFence(fence, GL_SYNC_STATUS, 2, nullptr, output, poll));
    assert(output[0] == GL_SIGNALED && output[1] == 73);
    result = GL_CONDITION_SATISFIED;
    count = 0;
    assert(pollFence(fence, GL_SYNC_STATUS, 1, &count, output, poll));
    assert(count == 1 && output[0] == GL_SIGNALED);
    result = GL_WAIT_FAILED;
    count = 0;
    output[0] = -1;
    assert(!pollFence(fence, GL_SYNC_STATUS, 1, &count, output, poll));
    assert(!pollFence(fence, GL_SYNC_STATUS, 0, &count, output, poll));
    assert(!pollFence(fence, GL_SYNC_STATUS, 1, &count, nullptr, poll));
    assert(!pollFence(nullptr, GL_SYNC_STATUS, 1, &count, output, poll));
    assert(!pollFence(fence, 0, 1, &count, output, poll));
    assert(calls == 4 && count == 0 && output[0] == -1 && output[1] == 73);
}
