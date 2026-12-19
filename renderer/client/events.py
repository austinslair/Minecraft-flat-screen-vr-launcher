"""Make the pinned GLFW null platform event-only. Keep the upstream license."""
from pathlib import Path

window = Path('src/null_window.c')
source = window.read_text()
begin = source.index('    if (ctxconfig->client != GLFW_NO_API)',source.index('_glfwCreateWindowNull('))
end = source.index('    if (wndconfig->mousePassthrough)',begin)
assert '_glfwInitOSMesa' in source[begin:end] and '_glfwInitEGL' in source[begin:end]
source = source[:begin]+'''    // VoxyQuest modification: OpenXR owns rendering and presentation.
    if (ctxconfig->client != GLFW_NO_API)
    {
        __android_log_print(ANDROID_LOG_INFO, "VoxyWindow",
            "Context request api=%x version=%d.%d size=%dx%d",
            ctxconfig->client, ctxconfig->major, ctxconfig->minor, wndconfig->width, wndconfig->height);
        _glfwInputError(GLFW_API_UNAVAILABLE, "VoxyQuest supports event-only windows");
        return GLFW_FALSE;
    }

'''+source[end:]
window.write_text('#include <android/log.h>\n'+source)
init = Path('src/null_init.c')
source = init.read_text()
for line in ('    _glfwTerminateOSMesa();','    _glfwTerminateEGL();'):
    assert source.count(line)==1
    source=source.replace(line,'')
init.write_text('// VoxyQuest modification: no external graphics contexts.\n'+source)
