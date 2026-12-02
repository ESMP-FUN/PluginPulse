#!/usr/bin/env bash
# Builds the test server the docs pictures are taken on (see SHOTS.md).
#   tools/docs-guide/install.sh          keep the world if there is one
#   tools/docs-guide/install.sh --fresh  start over with a new world and plugin folder
# It makes three harmless stand-in plugins, puts the old version of each in plugins/, and
# serves the new versions from a pretend build server on this computer (fake-ci/, port 8765):
#   (cd <profile> && python3 -m http.server 8765 --bind 127.0.0.1 --directory fake-ci)
# Then start the server with (from ../test-servers):
#   ./start.sh profiles/pluginpulse-docs-26.3 ../pluginpulse/pluginpulse-companion/build/libs/pluginpulse-companion-<version>.jar
# config-example.yml is the companion config the pictures use from "Add your plugins" on.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SERVER="$HERE/../../../test-servers/profiles/pluginpulse-docs-26.3"
CI="http://127.0.0.1:8765"

if [ "${1:-}" = "--fresh" ]; then
    rm -rf "$SERVER/world" "$SERVER/world_nether" "$SERVER/world_the_end" "$SERVER/plugins" "$SERVER/fake-ci"
fi
mkdir -p "$SERVER/plugins" "$SERVER/fake-ci"
echo "paper-26.3-258.jar" > "$SERVER/server-jar"
echo "eula=true" > "$SERVER/eula.txt"

cat > "$SERVER/server.properties" <<PROPS
server-port=25599
online-mode=false
spawn-protection=0
view-distance=4
simulation-distance=4
level-seed=emerald-smp
difficulty=peaceful
gamemode=survival
motd=Emerald SMP
white-list=false
broadcast-console-to-ops=false
PROPS

JAVA_BIN="${JAVA_BIN:-$(ls -d "$HOME"/.sdkman/candidates/java/21*/bin | head -1)}"
CP=$(find "$HOME/.gradle/caches/modules-2" \( -name "paper-api-1.21.1-R0.1-*.jar" -o -name "adventure-api-4*.jar" -o -name "adventure-key-4*.jar" -o -name "bungeecord-chat-*.jar" \) ! -name "*sources*" | tr "\n" ":")
WORK="$(mktemp -d)"
"$JAVA_BIN/javac" --release 21 -cp "$CP" -d "$WORK/classes" "$HERE"/stand-ins/*.java

# make_jar NAME VERSION OUT_DIR
make_jar() {
    local lower
    lower="$(echo "$1" | tr '[:upper:]' '[:lower:]')"
    rm -rf "$WORK/stage" && mkdir "$WORK/stage" && cp -r "$WORK/classes/docs" "$WORK/stage/"
    printf "name: %s\nversion: '%s'\nmain: docs.Stand\napi-version: '1.20'\ncommands:\n  %s: {description: Show which version runs}\n" \
        "$1" "$2" "$lower" > "$WORK/stage/plugin.yml"
    (cd "$WORK/stage" && "$JAVA_BIN/jar" cf "$3/$1-$2.jar" .)
}

# publish NAME VERSION: the pretend build server's newest build of NAME is VERSION.
publish() {
    local job="$SERVER/fake-ci/job/$1"
    mkdir -p "$job/lastSuccessfulBuild/api" "$job/2/artifact"
    make_jar "$1" "$2" "$job/2/artifact"
    printf '{"number":2,"url":"%s/job/%s/2/","result":"SUCCESS","timestamp":%s,"artifacts":[{"fileName":"%s-%s.jar","relativePath":"%s-%s.jar"}]}\n' \
        "$CI" "$1" "$(( $(date +%s) * 1000 - 3 * 86400000 ))" "$1" "$2" "$1" "$2" > "$job/lastSuccessfulBuild/api/json"
}

rm -f "$SERVER"/plugins/HomesPlus-*.jar "$SERVER"/plugins/ShopKeeper-*.jar "$SERVER"/plugins/TreeFeller-*.jar
make_jar HomesPlus 1.0 "$SERVER/plugins";  publish HomesPlus 1.1
make_jar ShopKeeper 2.3.0 "$SERVER/plugins"; publish ShopKeeper 2.4.0
make_jar TreeFeller 1.5.0 "$SERVER/plugins"; publish TreeFeller 1.5.0
rm -rf "$WORK"

cat > "$SERVER/config-example.yml" <<YML
user-agent-contact: "owner@emerald-smp.example"
default-mode: notify
check-interval-hours: 6
plugins:
  HomesPlus:
    jenkins: $CI/job/HomesPlus/
    require-hash: false
    hot-reload: true
  ShopKeeper:
    jenkins: $CI/job/ShopKeeper/
    require-hash: false
  TreeFeller:
    jenkins: $CI/job/TreeFeller/
    require-hash: false
hold-new-updates: false
hold-new-updates-hours: 18
setup-reminder: true
YML
echo "Server ready in $SERVER"
