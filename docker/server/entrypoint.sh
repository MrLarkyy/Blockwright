#!/bin/sh
# Runs one offline Paper test server: downloads the pinned jar into /cache, starts it in an empty /srv/run.
set -eu

# Before any download or write: the Minecraft EULA is accepted by the operator or not at all.
if [ "${BW_TASK_ACCEPT_EULA:-}" != "true" ]; then
    echo "paper: not started: the Minecraft EULA (https://aka.ms/MinecraftEULA) is not accepted;" \
        "BW_TASK_ACCEPT_EULA must be exactly 'true'" >&2
    exit 1
fi

# Paper 26.3 build 262. The hash in the URL path is the jar's sha256.
sha256=b2d24a0abe99f481b35504b119e35ac721013f59d9c670aa9a4d05814a81617b
url=https://fill-data.papermc.io/v1/objects/$sha256/paper-26.3-262.jar
jar=/cache/paper-26.3-262.jar

verified() {
    echo "$sha256  $1" | sha256sum --check --status
}

if ! { [ -f "$jar" ] && verified "$jar"; }; then
    rm -f "$jar" "$jar.part"
    curl --fail --silent --show-error --proto '=https' --connect-timeout 30 --max-time 600 \
        --max-filesize 268435456 --output "$jar.part" "$url"
    if ! verified "$jar.part"; then
        rm -f "$jar.part"
        echo "paper: the downloaded jar does not match the pinned sha256" >&2
        exit 1
    fi
    mv "$jar.part" "$jar"
fi

# The container keeps its file system across restarts; a run starts from nothing (the world lives in /world).
find /srv/run -mindepth 1 -delete
cd /srv/run

echo "eula=true" > eula.txt
cat > server.properties <<'PROPERTIES'
server-port=25565
online-mode=false
enforce-secure-profile=false
enable-rcon=false
enable-query=false
white-list=false
PROPERTIES

# Bukkit refuses a second join from one address within 4 s, exempting only 127.0.0.1; clients of this stack join from
# a container or gateway address, several at once. Paper fills in every other setting.
cat > bukkit.yml <<'BUKKIT'
settings:
  connection-throttle: -1
BUKKIT

exec java -Xmx1g -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 \
    -DbundlerRepoDir=/cache/bundler -jar "$jar" --nogui --universe /world
