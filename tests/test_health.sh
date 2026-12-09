#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "[Health] Testing GET $BASE_URL/api/health"
resp_file=$(mktemp)
code=$(curl -s -o "$resp_file" -w "%{http_code}" "$BASE_URL/api/health")
cat "$resp_file"; echo ""
test "$code" = "200"
python3 - "$resp_file" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == "UP", data
assert data["service"] == "smart-canteen", data
PY

echo "[Health] Testing GET $BASE_URL/api/health/db"
code=$(curl -s -o "$resp_file" -w "%{http_code}" "$BASE_URL/api/health/db")
cat "$resp_file"; echo ""
test "$code" = "200"
python3 - "$resp_file" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == "UP", data
assert data["database"] == "MariaDB", data
assert data["categoryCount"] >= 1, data
PY

rm -f "$resp_file"
echo "[Health] PASS"
