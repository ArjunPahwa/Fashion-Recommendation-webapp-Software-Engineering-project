#!/usr/bin/env bash
# The frontend suite, with its output where it can be read rather than pasted.
# Companion to t.sh, which does the same for Maven.
cd "$(dirname "$0")/.." || exit 1
mkdir -p target
npm --prefix frontend test > target/last-frontend-test.log 2>&1
status=$?
echo "wrote target/last-frontend-test.log (exit=$status)"
exit $status
