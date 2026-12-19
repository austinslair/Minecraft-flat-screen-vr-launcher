#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
binary=$(mktemp)
trap 'rm -f "$binary"' EXIT
g++ -std=c++17 -pthread -O2 -Wall -Werror -Wno-missing-field-initializers stereo.cpp menu.cpp tests/stereo_test.cpp -l:libEGL.so.1 -l:libGLESv2.so.2 -o "$binary"
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 "$binary"
g++ -std=c++17 -pthread -O2 -Wall -Werror -Wno-missing-field-initializers tests/parity.cpp -l:libEGL.so.1 -l:libGLESv2.so.2 -o "$binary"
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 "$binary"
