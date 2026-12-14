#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
repo="$PWD"
suite="$repo/tests/regression"
gui=true
case "${1:-}" in
    "") ;;
    --without-gui) gui=false ;;
    *) echo "Usage: $0 [--without-gui]" >&2; exit 2 ;;
esac
if [[ "$gui" == true && -z "${DISPLAY:-}" ]]; then
    echo "JavaFX needs a graphical session. Use --without-gui for XMI and API checks only." >&2
    exit 2
fi

work=$(mktemp -d "${TMPDIR:-/tmp}/coevolution-regression.XXXXXX")
echo "Test results: $work"
export COEVOLUTION_RUNTIME_DIR="$work/runtime"
export COEVOLUTION_PORT="${COEVOLUTION_PORT:-$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')}"
export OMP_NUM_THREADS="${OMP_NUM_THREADS:-4}"
export OPENBLAS_NUM_THREADS="${OPENBLAS_NUM_THREADS:-4}"
if curl --silent --max-time 1 "http://localhost:$COEVOLUTION_PORT/health" >/dev/null; then
    echo "Port $COEVOLUTION_PORT is already in use." >&2
    exit 1
fi

mvn -B -f pom.xml -pl java/gui,java/cli -am install > "$work/maven.log" 2>&1 || {
    tail -40 "$work/maven.log" >&2
    exit 1
}
mvn -B -f java/gui/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath \
    "-Dmdep.outputFile=$work/classpath" >> "$work/maven.log" 2>&1 || {
    tail -40 "$work/maven.log" >&2
    exit 1
}
classpath="$repo/java/gui/target/classes:$(cat "$work/classpath")"

python3 "$suite/xmi_fixtures.py" "$work"
java -cp "$classpath" "$suite/XmiCases.java" "$work" "$repo" > "$work/xmi.log" 2>&1 || {
    tail -40 "$work/xmi.log" >&2
    exit 1
}
python3 "$suite/check_xmi.py" "$work"

venv="$work/venv"
python3 -m venv "$venv"
"$venv/bin/python" -m pip install --no-compile -r python/requirements-app.txt > "$work/pip.log" 2>&1 || {
    tail -40 "$work/pip.log" >&2
    exit 1
}
"$venv/bin/python" -u python/ml/train.py > "$work/train.log" 2>&1 || {
    tail -40 "$work/train.log" >&2
    exit 1
}
api="http://localhost:$COEVOLUTION_PORT"
"$venv/bin/python" -u python/api/app.py > "$work/api.log" 2>&1 &
api_pid=$!
trap 'kill "$api_pid" 2>/dev/null || true' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
for attempt in {1..30}; do
    if curl -fsS --max-time 1 "$api/health" >/dev/null 2>&1; then break; fi
    if ! kill -0 "$api_pid" 2>/dev/null; then cat "$work/api.log" >&2; exit 1; fi
    sleep 1
done
curl -fsS --max-time 2 "$api/health" >/dev/null
python3 "$suite/check_api.py" "$api" "$work/api-checks.json"

if [[ "$gui" == true ]]; then
    mkdir -p "$work/gui/data"
    (
        cd "$work/gui"
        java "-Dapi.url=$api" -cp "$classpath" "$suite/GuiFlow.java" "$repo"
    ) > "$work/gui.log" 2>&1 || {
        tail -40 "$work/gui.log" >&2
        exit 1
    }
    grep '^GUI ' "$work/gui.log"
fi

echo "Regression suite passed. Reports: $work"
