#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "Running Smart Canteen feature tests against $BASE_URL"
echo "======================================================"

passed=0
for test_script in "$SCRIPT_DIR"/test_*.sh; do
    echo ""
    echo ">>> Running $(basename "$test_script")"
    bash "$test_script"
    passed=$((passed + 1))
done

echo ""
echo "======================================================"
echo "All $passed test suite(s) PASSED."
