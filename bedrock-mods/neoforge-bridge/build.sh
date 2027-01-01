#!/usr/bin/env bash
# build.sh <folder with the libraries of an installed NeoForge 1.21.1> <output jar>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
libraries="$(realpath "$1")" out="$(realpath -m "$2")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
universal="$(find "$libraries" -name 'neoforge-21.1.*-universal.jar' | head -1)"
unzip -qo "$universal" 'META-INF/jarjar/mixinextras-*.jar' -d "$work"
mkdir "$work/jar"
cp -r "$here/resources/." "$work/jar"
javac -proc:none -nowarn --release 21 -cp "$(find "$libraries" "$work/META-INF" -name '*.jar' | tr '\n' ':')" -d "$work/jar" $(find "$here/src" -name '*.java')
rm -f "$out"
(cd "$work/jar" && zip -qr "$out" .)
