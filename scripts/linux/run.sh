#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
for command in java mvn python3; do command -v "$command" >/dev/null; done
export COEVOLUTION_PORT="${COEVOLUTION_PORT:-5000}"
mvn -B -f pom.xml -pl java/gui -am install
mvn -B -f java/gui/pom.xml javafx:run
