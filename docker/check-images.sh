#!/usr/bin/env bash
# Usage: docker/check-images.sh <compose project>
#        docker/check-images.sh --image REF...
# Fails when a layer of the images holds Mojang classes, a server jar or an eula.txt, as a file or inside a jar (nested
# jars too), Mojang downloads (asset objects and indexes, the version manifest, assets/minecraft in a jar) or any file
# under /cache. The project form also reads the images a rebuild left untagged. Prints file names only.
set -euo pipefail

usage() {
    echo "usage: $0 <compose project> | --image REF..." >&2
    exit 2
}
[ $# -ge 1 ] || usage
command -v unzip > /dev/null || { echo "unzip is needed to read jars" >&2; exit 2; }

if [ "$1" = "--image" ]; then
    shift
    [ $# -ge 1 ] || usage
    images=
    for ref in "$@"; do
        id=$(docker image inspect --format '{{.Id}}' "$ref") || { echo "no image $ref: nothing was checked" >&2; exit 2; }
        images="$images $id"
    done
else
    [ $# -eq 1 ] || usage
    # By id: an image a rebuild replaced has no name any more, but still holds its layers.
    images=$(docker image ls -a -q --no-trunc --filter "label=com.docker.compose.project=$1" | sort -u)
    [ -n "$images" ] || { echo "no image of project $1: nothing was checked" >&2; exit 2; }
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
found=0

report() {
    echo "$1: $2: $3"
    found=1
}

# The entries of one jar, and of every jar inside it. `path` names the jar in reports.
check_entries() {
    local image=$1 jar=$2 path=$3 depth=$4 entries entry pattern
    if ! entries=$(unzip -Z1 "$jar"); then
        report "$image" "$path" "unreadable jar"
        return 0
    fi
    if grep -Eq '(^|/)(net/minecraft|com/mojang)/.*\.class$' <<< "$entries"; then
        report "$image" "$path" "Mojang classes"
    elif grep -Eq '^(io/papermc/paperclip|org/bukkit)/' <<< "$entries"; then
        report "$image" "$path" "server jar"
    fi
    if grep -Eq '(^|/)assets/minecraft/.*[^/]$' <<< "$entries"; then
        report "$image" "$path" "Mojang assets"
    fi
    while IFS= read -r entry; do
        case $entry in
            eula.txt | */eula.txt) report "$image" "$path!$entry" "EULA acceptance" ;;
            *.jar)
                case ${entry##*/} in
                    paper*.jar | server.jar | minecraft*.jar) report "$image" "$path!$entry" "server or game jar" ;;
                    *)
                        # unzip reads an entry name as a wildcard pattern.
                        pattern=$(sed 's/[][*?\\]/\\&/g' <<< "$entry")
                        if [ "$depth" -ge 5 ]; then
                            report "$image" "$path!$entry" "nested too deep to check"
                        elif ! unzip -p "$jar" "$pattern" > "$work/nested$depth.jar"; then
                            report "$image" "$path!$entry" "unreadable jar"
                        else
                            check_entries "$image" "$work/nested$depth.jar" "$path!$entry" $((depth + 1))
                        fi
                        ;;
                esac
                ;;
        esac
    done <<< "$entries"
}

check_jar() {
    local image=$1 layer=$2 member=$3
    # To stdout, so a member name can never write outside the work directory.
    tar -xOf "$layer" -- "$member" > "$work/member.jar"
    # A link has no content of its own; its target is checked under its own name.
    [ -s "$work/member.jar" ] || return 0
    check_entries "$image" "$work/member.jar" "$member" 1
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
                cache/*) report "$image" "$member" "file in the download cache" ;;
                assets/objects/??/* | */assets/objects/??/* | assets/indexes/*.json | */assets/indexes/*.json | \
                    *version_manifest_v2.json) report "$image" "$member" "Mojang download" ;;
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
