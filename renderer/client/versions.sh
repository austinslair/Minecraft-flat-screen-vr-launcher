#!/usr/bin/env bash
# The other Minecraft versions of the app. build.sh takes them in. On GitHub several machines make
# them at the same time: "versions.sh 2 5" makes the third of five parts and keeps it in
# $RUNNER_TEMP/ready, where build.sh finds it.
set -euo pipefail
# The other versions, next to everything else. Finished ones are kept between builds, under
# a key made of all their sources. One of the emulator tests needs one of the older ones.
classic=()
modern=()
newest=()
if [[ "${PART:-}" == older ]]; then classic=(1.20.1); fi
# The same with Forge and NeoForge, see forge/target.py.
case "${PART:-}" in
    neoforge) classic=(1.21.1-neoforge);;
    neoforge20) classic=(1.20.1-neoforge);;
    forge) classic=(1.21.1-forge);;
    forge20) classic=(1.20.1-forge);;
    # The oldest and the newest of them.
    forge18) classic=(1.18.2-forge);;
    neoforge21) classic=(1.21.5-neoforge);;
esac
if [[ "${PART:-}" == newest ]]; then newest=(26.4.1); fi
if [[ "${PART:-}" == previous ]]; then newest=(26.3); fi
if [[ "${PART:-}" == second26 ]]; then newest=(26.2); fi
if [[ "${PART:-}" == first26 ]]; then newest=(26.1.2); fi
if [[ "$TARGET" == aarch64 ]]; then
    newest=(26.1.2 26.2 26.3 26.4.1)
    modern=(1.21.8 1.21.10)
    classic=(1.18.2 1.19.2 1.19.4 1.20.1 1.20.4 1.20.6 1.21.1 1.21.3 1.21.4 1.21.5
        $(python3 -I -c 'exec(open("renderer/client/forge/versions.py").read());print(*TARGETS)'))
fi
# Several versions bring the same file at the same time. Each writes its own copy and puts it there in one go.
share() {
    cp "$1" "$2/.${1##*/}.$BASHPID"
    mv -f "$2/.${1##*/}.$BASHPID" "$2/${1##*/}"
}
export -f share
profile() {
    ready="$VOXY_READY/$2"
    mkdir -p "$3/assets/$2"
    if [[ -f "$ready/done" ]]; then
        cp "$ready"/*.{jar,txt} "$3/assets/$2/"
        if [[ -f "$ready/runtime25.xz" ]]; then share "$ready/runtime25.xz" "$3/assets"; fi
        echo "Kept profile $2"
        return
    fi
    log="build/profile-$2.log"
    if ! python3 "renderer/client/$1.py" "$2" "$ABI" > "$log" 2>&1; then cat "$log"; return 1; fi
    tail -n 1 "$log"
    cp "build/gles-$2/assets/"{bootstrap.jar,client.txt,index.txt,objects.txt,libraries.txt,voxyxr.jar,fabric.txt} "$3/assets/$2/"
    if [[ -f "build/gles-$2/assets/jvm.txt" ]]; then cp "build/gles-$2/assets/jvm.txt" "$3/assets/$2/"; fi
    rm -rf "$ready"
    mkdir -p "$ready"
    cp "$3/assets/$2"/* "$ready/"
    # All versions from 26 on share it.
    if [[ -f "build/gles-$2/assets/runtime25.xz" ]]; then cp "build/gles-$2/assets/runtime25.xz" "$ready/"; share "$ready/runtime25.xz" "$3/assets"; fi
    touch "$ready/done"
}
export -f profile
number=${1:-0} parts=${2:-1}
dst="${VOXY_APP:-$RUNNER_TEMP/versions}"
mkdir -p build "$dst/assets"
export ABI VOXY_READY="$RUNNER_TEMP/ready" VOXY_RUNTIME="$RUNNER_TEMP/java25"
# Minecraft 26 is made of classes for Java 25, and so is everything that links to them.
if [[ -n "${JAVA_HOME_25_X64:-}" ]]; then export VOXY_JDK25="$JAVA_HOME_25_X64"; fi
list() {
    for version in "${newest[@]}"; do echo named "$version" "$dst"; done
    for version in "${modern[@]}"; do echo profiles "$version" "$dst"; done
    for version in "${classic[@]}"; do echo classic "$version" "$dst"; done
}
list | awk -v n="$number" -v of="$parts" '(NR-1)%of==n' | xargs -r -P 4 -L 1 bash -c 'set -e; profile "$@"' _
