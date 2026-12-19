// SPDX-License-Identifier: LGPL-2.1-only
#pragma once

namespace voxyquest {
// LWJGL's scalar query checks the number of values written. Poll the fence
// directly instead of depending on a driver-supplied count for this one enum.
// No flush, blocking wait, or assumption that an error means GPU completion.
template<class Poll>
inline bool pollFence(GLsync sync, GLenum pname, GLsizei capacity,
                      GLsizei* length, GLint* values, Poll poll) {
    if (pname != GL_SYNC_STATUS || capacity < 1 || !values || !sync) return false;
    GLint state;
    switch (poll(sync, 0, 0)) {
        case GL_ALREADY_SIGNALED:
        case GL_CONDITION_SATISFIED:
            state = GL_SIGNALED;
            break;
        case GL_TIMEOUT_EXPIRED:
            state = GL_UNSIGNALED;
            break;
        default:
            return false;
    }
    values[0] = state;
    if (length) *length = 1;
    return true;
}
}
