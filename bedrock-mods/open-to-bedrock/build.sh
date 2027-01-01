#!/usr/bin/env bash
# Only the changed classes are compiled, into the jar of version 1.0.0.
#   build.sh <open-to-bedrock-1.0.0.jar> <Geyser-Fabric jar> <Minecraft 26.4.1 client.jar> <folder with its libraries> <output jar>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
base="$(realpath "$1")" geyser="$(realpath "$2")" client="$(realpath "$3")" libraries="$(realpath "$4")" out="$(realpath -m "$5")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unzip -qo "$geyser" 'META-INF/jars/*' -d "$work"
mkdir "$work/classes"
javac -proc:none -nowarn --release 25 -cp "$base:$geyser:$work/META-INF/jars/*:$client:$libraries/*" -d "$work/classes" \
    "$here"/src/main/java/opentobedrock/{BedrockLan,LanPlayers,ReliableMessages}.java
cp "$base" "$out"
unzip -p "$base" fabric.mod.json | sed 's/"version": *"1.0.0"/"version": "1.0.1"/' > "$work/classes/fabric.mod.json"
(cd "$work/classes" && zip -qr "$out" .)
