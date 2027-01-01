#!/usr/bin/env bash
# Hydraulic with hydraulic.patch. Only the changed classes are compiled, into GeyserMC's own build 144.
#   build.sh <Minecraft 26.4.1 client.jar> <folder with its libraries> <Geyser-Fabric jar> <GeckoLib-Fabric 26.4.1 jar> <output jar>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
client="$(realpath "$1")" libraries="$(realpath "$2")" geyser="$(realpath "$3")" gecko="$(realpath "$4")" out="$(realpath -m "$5")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
curl -fsSL --retry 3 https://download.geysermc.org/v2/projects/hydraulic/versions/1.0.0/builds/144/downloads/fabric -o hydraulic.jar
echo "c58c01bb1d06f1e64fe4825fc968a28325111c678b13f5533ec053991bcbf4ce  hydraulic.jar" | sha256sum -c --quiet
git init -q source
git -C source fetch -q --depth=1 https://github.com/GeyserMC/Hydraulic e4a518ffa800633d05476225f33e371ce675c8a4
git -C source checkout -q --detach FETCH_HEAD
git -C source apply "$here/hydraulic.patch"
unzip -qo hydraulic.jar 'META-INF/jars/*' -d own
unzip -qo "$geyser" 'META-INF/jars/*' -d geyser
# Only read while the original is built.
mkdir -p stub/com/google/auto/service classes
echo 'package com.google.auto.service;public @interface AutoService{Class<?>[] value();}' > stub/com/google/auto/service/AutoService.java
mapfile -t changed < <(git -C source status --porcelain -uall | awk '{print "source/"$2}' | grep java$)
javac -proc:none -nowarn -implicit:none -sourcepath stub -d classes \
    -cp "hydraulic.jar:own/META-INF/jars/*:$client:$geyser:geyser/META-INF/jars/*:$gecko:$libraries/*" "${changed[@]}"
(cd classes && find . -type f -exec touch -d 1980-02-01T00:00:00Z {} + && find . -name '*.class' | LC_ALL=C sort | TZ=UTC zip -qX ../hydraulic.jar -@)
cp hydraulic.jar "$out"
