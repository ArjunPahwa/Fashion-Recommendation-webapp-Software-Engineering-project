#!/usr/bin/env bash
# Runs the application with the configuration in .env.
#
# Spring Boot does not read .env itself, so this exports it first. Written
# because twice in one morning the application failed to start in a terminal
# that happened not to have a variable exported, which is a configuration
# problem wearing the costume of a code problem.
cd "$(dirname "$0")/.." || exit 1

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
else
  echo "No .env found. Copy .env.example to .env first." >&2
  exit 1
fi

: "${JWT_SECRET:?JWT_SECRET must be set in .env}"

mkdir -p target
echo "Starting on 8080; output in target/last-run.log"
exec ./mvnw spring-boot:run > target/last-run.log 2>&1
