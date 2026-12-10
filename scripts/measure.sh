#!/usr/bin/env bash
# Runs the measurement harness behind docs/measurements.md.
#
#   ./scripts/measure.sh latency        recommendation latency, per stage and over HTTP,
#                                       with three representative policies enabled
#                                       (MEASURE_POLICIES=none for no policies)
#   ./scripts/measure.sh jobs           scheduler job run times
#   ./scripts/measure.sh explanations   explanation validation rates against Ollama
#
# Each part runs in its own JVM so that one does not warm or load the other:
# in particular the model must not be generating on the same CPU while
# latency is measured. Results land in target/measurements/<part>.json, with
# the machine description in target/measurements/machine.txt.
#
# Needs Docker (the harness imports the real artifacts into the same
# PostgreSQL 16 container the integration tests use) and, for explanations,
# Ollama with the model pulled. Overrides, all optional:
#   MEASURE_RUNS=1000 MEASURE_WARMUP=200 MEASURE_JOB_ROUNDS=10
#   MEASURE_MODEL=qwen2.5:3b MEASURE_SEED=42 MEASURE_CUSTOMERS=20
#   MEASURE_OLLAMA_URL=http://localhost:11434
set -o pipefail
cd "$(dirname "$0")/.." || exit 1

part="$1"
case "$part" in
    latency|jobs|explanations) ;;
    *) echo "usage: $0 latency|jobs|explanations" >&2; exit 2 ;;
esac

# A laptop on battery or in power-saver clocks its cores down several-fold.
# A run taken like that measures the power profile, not the code: on
# 2026-12-10 one came out four times slower than a run an hour earlier. So the
# power state is checked, and recorded with the results.
on_ac="$(cat /sys/class/power_supply/A*/online 2>/dev/null | head -1)"
profile="$(powerprofilesctl get 2>/dev/null || echo unknown)"
if [ "$on_ac" = 0 ] || [ "$profile" = power-saver ]; then
    echo "On battery (AC online: ${on_ac:-unknown}) or in power-saver (profile: $profile)." >&2
    echo "Plug in and leave power-saver before measuring; nothing measured." >&2
    exit 1
fi

mkdir -p target/measurements
{
    echo "date:   $(date -Iseconds)"
    echo "cpu:    $(lscpu | sed -n 's/^Model name: *//p')"
    echo "cores:  $(nproc) logical"
    echo "memory: $(free -h | awk '/^Mem:/ {print $2}')"
    echo "os:     $(uname -sr)"
    echo "java:   $(java -version 2>&1 | head -1)"
    echo "ollama: $(ollama --version 2>/dev/null || echo 'not installed')"
    echo "commit: $(git rev-parse --short HEAD)$(git diff --quiet || echo ' (uncommitted changes)')"
    echo "power:  AC online ${on_ac:-unknown}, profile $profile, governor $(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null)"
    echo "policies: ${MEASURE_POLICIES:-representative}"
} > "target/measurements/machine-$part.txt"

# Only the explanations part may reach the model. Every recommendation request
# queues an explanation, so pointing the latency part at a live Ollama would
# have the model generating on the same CPU while latency is measured. Port 1
# refuses at once, which is the model-unavailable path.
url="http://localhost:1"
if [ "$part" = explanations ]; then
    url="${MEASURE_OLLAMA_URL:-http://localhost:11434}"
    model="${MEASURE_MODEL:-qwen2.5:3b}"
    if ! curl -sf --max-time 5 "$url/api/tags" | grep -q "\"$model\""; then
        echo "Ollama at $url does not have $model; nothing measured" >&2
        exit 1
    fi
fi

./mvnw -q test \
    -Dtest=MeasurementHarness \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmeasurement.excluded=none \
    -Dmeasure.parts="$part" \
    -Dmeasure.policies="${MEASURE_POLICIES:-representative}" \
    -Dmeasure.runs="${MEASURE_RUNS:-1000}" \
    -Dmeasure.warmup="${MEASURE_WARMUP:-200}" \
    -Dmeasure.job.rounds="${MEASURE_JOB_ROUNDS:-10}" \
    -Dmeasure.model="${MEASURE_MODEL:-qwen2.5:3b}" \
    -Dmeasure.seed="${MEASURE_SEED:-42}" \
    -Dmeasure.explanation.customers="${MEASURE_CUSTOMERS:-20}" \
    -Dmeasure.ollama.url="$url" \
    > "target/measurements/$part.log" 2>&1
status=$?

echo "--- $part: exit $status; log in target/measurements/$part.log"
[ -f "target/measurements/$part.json" ] && echo "--- results in target/measurements/$part.json"
exit $status
