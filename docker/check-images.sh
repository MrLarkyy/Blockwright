#!/usr/bin/env bash
# Usage: docker/check-images.sh <compose project>
# Fails when a layer of the project's images holds Mojang classes, a server jar or an eula.txt. Prints file names only.
set -euo pipefail

[ $# -eq 1 ] || { echo "usage: $0 <compose project>" >&2; exit 2; }
command -v unzip > /dev/null || { echo "unzip is needed to read jars" >&2; exit 2; }

images=$(docker image ls --filter "label=com.docker.compose.project=$1" --format '{{.Repository}}:{{.Tag}}')
[ -n "$images" ] || { echo "no image of project $1: nothing was checked" >&2; exit 2; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
found=0

report() {
    echo "$1: $2: $3"
    found=1
}

check_jar() {
    local image=$1 layer=$2 member=$3 entries
    # To stdout, so a member name can never write outside the work directory.
    tar -xOf "$layer" -- "$member" > "$work/member.jar"
    # A link has no content of its own; its target is checked under its own name.
    [ -s "$work/member.jar" ] || return 0
    if ! entries=$(unzip -Z1 "$work/member.jar"); then
        report "$image" "$member" "unreadable jar"
    elif grep -Eq '^(net/minecraft|com/mojang)/.*\.class$' <<< "$entries"; then
        report "$image" "$member" "Mojang classes"
    elif grep -Eq '^(io/papermc/paperclip|org/bukkit)/' <<< "$entries"; then
        report "$image" "$member" "server jar"
    fi
}

for image in $images; do
    saved="$work/image"
    rm -rf "$saved" && mkdir "$saved"
    docker save "$image" | tar -xf - -C "$saved"
    layers=$(tr -d ' \n' < "$saved/manifest.json" | grep -o '"Layers":\[[^]]*\]' | sed 's/^"Layers"://' | grep -o '[^][",]\+')
    for layer in $layers; do
        names=$(tar -tf "$saved/$layer")
        while IFS= read -r member; do
            case $member in
                */) ;;
                eula.txt | */eula.txt) report "$image" "$member" "EULA acceptance" ;;
                net/minecraft/*.class | */net/minecraft/*.class | com/mojang/*.class | */com/mojang/*.class)
                    report "$image" "$member" "Mojang class" ;;
                *.jar)
                    case ${member##*/} in
                        paper*.jar | server.jar | minecraft*.jar) report "$image" "$member" "server or game jar" ;;
                        *) check_jar "$image" "$saved/$layer" "$member" ;;
                    esac
                    ;;
            esac
        done <<< "$names"
    done
    echo "checked $image"
done

exit "$found"
