#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export TANKARENA_PUBLIC_URL="${TANKARENA_PUBLIC_URL:-${RENDER_EXTERNAL_URL:?Render public URL is missing}}"
exec .render-tools/jdk/bin/java -Djava.awt.headless=true -Xms64m -Xmx320m -jar target/tank-arena-2.0.0.jar
