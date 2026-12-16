#!/usr/bin/env bash
# Runs the Gradle test suite inside a Docker container, so no JDK is needed on the host.
# The Docker socket is mounted so Testcontainers can start a throwaway Postgres.
# Usage: scripts/test.sh [extra gradle args, e.g. --tests '*LedgerServiceIT']
set -euo pipefail
cd "$(dirname "$0")/.."

docker run --rm \
  -v "$PWD":/home/gradle/src -w /home/gradle/src \
  -v payments-gradle-cache:/home/gradle/.gradle \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e TESTCONTAINERS_RYUK_DISABLED=true \
  --add-host host.docker.internal:host-gateway \
  gradle:8.11.1-jdk21 gradle test --no-daemon "$@"
