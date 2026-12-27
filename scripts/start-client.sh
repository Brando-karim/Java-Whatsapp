#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
host=${1:-localhost}
port=${2:-5000}
if ! command -v mvn >/dev/null; then
    echo "Maven and JDK 21 are required. Check mvn -version." >&2
    exit 1
fi
exec mvn -q compile exec:java \
    -Dexec.mainClass=com.whatsapp.ui.UiLauncher \
    "-Dwhatsapp.server.host=$host" \
    "-Dwhatsapp.server.port=$port"
