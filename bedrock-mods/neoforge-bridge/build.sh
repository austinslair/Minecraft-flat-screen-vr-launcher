#!/usr/bin/env bash
# build.sh <folder with the libraries of an installed NeoForge 1.21.1> <Geyser-Fabric jar> <GeckoLib 4 for NeoForge jar> <output jar>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
libraries="$(realpath "$1")" geyser="$(realpath "$2")" gecko="$(realpath "$3")" out="$(realpath -m "$4")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
universal="$(find "$libraries" -name 'neoforge-21.1.*-universal.jar' | head -1)"
unzip -qo "$universal" 'META-INF/jarjar/mixinextras-*.jar' -d "$work"
unzip -qo "$geyser" 'META-INF/jars/*' -d "$work/geyser"
mkdir "$work/jar" "$work/lan" "$work/src"
cp -r "$here/resources/." "$work/jar"
cp -r "$here/src/." "$work/src"
sed -i "s/@VIAPROXY@/d2e5a69bea90e3b5d9e1c8be182070f9af22b008d1ba2ddae998bd3961be660c/;s/@GEYSER@/dfd67a5e889db93697a17f5d97958052e5029856459a9ae5f6a84b7a1197dae0/;s/@VERSION@/1.21-1.21.1/" "$work/src/voxybridge/Translator.java"
all="$(find "$libraries" "$work/META-INF" -name '*.jar' | tr '\n' ':')$gecko"
javac -proc:none -nowarn --release 21 -cp "$geyser:$work/geyser/META-INF/jars/*:$all" -d "$work/lan" $(find "$here/lan/src" -name '*.java')
cp "$here/lan/extension.yml" "$work/lan"
python3 -I "$here/remap.py" "$work/lan" "$work/jar/voxylan.jar"
javac -proc:none -nowarn --release 21 -cp "$all" -d "$work/jar" $(find "$work/src" -name '*.java')
rm -f "$out"
(cd "$work/jar" && zip -qr "$out" .)
