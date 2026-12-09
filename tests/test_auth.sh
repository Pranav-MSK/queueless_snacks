#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
COOKIE_JAR=$(mktemp)
RESP_FILE=$(mktemp)
TEST_EMAIL="student_$(date +%s)_$$@canteen.local"

cleanup() {
    rm -f "$COOKIE_JAR" "$RESP_FILE"
}
trap cleanup EXIT

echo "[Auth] 1. Unauthenticated /api/auth/me -> 401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" "$BASE_URL/api/auth/me")
test "$code" = "401"

echo "[Auth] 2. Register invalid email -> 400"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/register" \
    -H "Content-Type: application/json" \
    -d '{"name":"Bad","email":"not-an-email","password":"secret123"}')
test "$code" = "400"

echo "[Auth] 3. Register new student ($TEST_EMAIL) -> 201"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/register" \
    -H "Content-Type: application/json" \
    -d "{\"name\":\"Test Student\",\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\",\"phone\":\"9876543210\"}")
cat "$RESP_FILE"; echo ""
test "$code" = "201"
python3 - "$RESP_FILE" "$TEST_EMAIL" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["email"] == sys.argv[2], data
assert data["role"] == "STUDENT", data
assert "passwordHash" not in data and "password" not in data, data
PY

echo "[Auth] 4. Duplicate email registration -> 409"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/register" \
    -H "Content-Type: application/json" \
    -d "{\"name\":\"Dup Student\",\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "409"

echo "[Auth] 5. Login with wrong password -> 401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"wrongpass\"}")
test "$code" = "401"

echo "[Auth] 6. Login with valid student credentials -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -c "$COOKIE_JAR" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "200"

echo "[Auth] 7. Authenticated /api/auth/me -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" "$BASE_URL/api/auth/me")
test "$code" = "200"
python3 - "$RESP_FILE" "$TEST_EMAIL" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["email"] == sys.argv[2], data
assert data["role"] == "STUDENT", data
PY

echo "[Auth] 8. Logout -> 200 and subsequent /me -> 401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" -c "$COOKIE_JAR" -X POST "$BASE_URL/api/auth/logout")
test "$code" = "200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" "$BASE_URL/api/auth/me")
test "$code" = "401"

echo "[Auth] 9. Seeded Admin login -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d '{"email":"admin@canteen.local","password":"admin123"}')
test "$code" = "200"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["role"] == "ADMIN", data
PY

echo "[Auth] PASS"
