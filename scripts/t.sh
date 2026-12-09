#!/usr/bin/env bash
# Run the test suite and leave the full output where the assistant can read it.
#
# The assistant has file access to this project but no shell on this machine,
# so pasting build output back by hand was the slow part of the loop. This
# writes it to target/last-test.log instead: run the script, say "done", and
# the whole log can be read directly — including the parts a paste would cut
# off, which is where two of today's problems were hiding.
#
# Usage:  ./scripts/t.sh            run everything
#         ./scripts/t.sh SomeTest   run one test class
set -o pipefail

cd "$(dirname "$0")/.." || exit 1
mkdir -p target

if [ -n "$1" ]; then
    ./mvnw test -Dtest="$1" > target/last-test.log 2>&1
else
    ./mvnw test > target/last-test.log 2>&1
fi
status=$?

# A short summary on screen so the result is visible without opening the log.
grep -E "Tests run:.*Failures|BUILD SUCCESS|BUILD FAILURE|COMPILATION ERROR" \
    target/last-test.log | tail -5
echo "--- full output in target/last-test.log (exit $status) ---"
exit $status
