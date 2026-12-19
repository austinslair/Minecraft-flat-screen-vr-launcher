#!/usr/bin/env bash
# Inspect the upstream LWJGL core sources separately from any graphics bindings.
set -euo pipefail
root="$RUNNER_TEMP/lwjgl"
git init -q "$root"
git -C "$root" remote add origin https://github.com/LWJGL/lwjgl3.git
git -C "$root" sparse-checkout set modules/lwjgl/core/src
git -C "$root" fetch -q --filter=blob:none --depth=1 origin f0ec1437a6149dae00eaa27c47268e5e4efb129f
git -C "$root" checkout -q --detach FETCH_HEAD
cd "$root/modules/lwjgl/core/src"
find main/c generated/c -maxdepth 2 -name '*.c' | grep -vE '/(macos|windows)/' | sort
ls "$root"
