#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
COOKIE_JAR=$(mktemp)
COOKIE_JAR2=$(mktemp)
RESP_FILE=$(mktemp)
HEADER_FILE=$(mktemp)
TEST_EMAIL="student_$(date +%s)_$$@canteen.local"
LOCK_EMAIL="lock_$(date +%s)_$$@canteen.local"
LOCK_PASSWORD="secret123"

# Direct database access for cleanup. Defaults match application.properties.
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

# Remove the user row this run created. The API has no delete-user endpoint,
# so the test deletes its own test data directly to keep the database clean.
# Note: older runs left rows behind. To remove them once, run:
#   DELETE FROM users
#    WHERE email LIKE 'student\_%@canteen.local'
#      AND user_id NOT IN (SELECT user_id FROM orders)
#      AND user_id NOT IN (SELECT changed_by FROM order_status_history
#                           WHERE changed_by IS NOT NULL);
# Or delete one row by its exact email.
db_cleanup() {
    if ! command -v mariadb >/dev/null 2>&1; then
        echo "[Auth] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE FROM users WHERE email IN ('${TEST_EMAIL}', '${LOCK_EMAIL}');
SQL
    then
        echo "[Auth] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Auth] Removed test user ${TEST_EMAIL}"
    return 0
}

cleanup() {
    rm -f "$COOKIE_JAR" "$COOKIE_JAR2" "$RESP_FILE" "$HEADER_FILE"
    db_cleanup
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

echo "[Auth] 10. Session cookie is HttpOnly, SameSite=Lax and has no Max-Age"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -D "$HEADER_FILE" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "200"
COOKIE_LINE=$(grep -i '^set-cookie: JSESSIONID=' "$HEADER_FILE")
test -n "$COOKIE_LINE"
echo "$COOKIE_LINE" | grep -qi 'HttpOnly'
echo "$COOKIE_LINE" | grep -qi 'SameSite=Lax'
if grep -qiE '^set-cookie:.*(Max-Age|Expires=)' "$HEADER_FILE"; then
    echo "FAILED: the session cookie must go away when the browser closes"
    cat "$HEADER_FILE"; exit 1
fi

echo "[Auth] 11. Four failed logins then a good one -> 200 and the counter resets"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/register" \
    -H "Content-Type: application/json" \
    -d "{\"name\":\"Lock Test\",\"email\":\"$LOCK_EMAIL\",\"password\":\"$LOCK_PASSWORD\"}")
test "$code" = "201"
for _ in 1 2 3 4; do
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\":\"$LOCK_EMAIL\",\"password\":\"wrongpass\"}")
    test "$code" = "401"
done
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$LOCK_EMAIL\",\"password\":\"$LOCK_PASSWORD\"}")
test "$code" = "200"

echo "[Auth] 12. Five failed logins lock the address -> 429, even with the right password"
for _ in 1 2 3 4 5; do
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\":\"$LOCK_EMAIL\",\"password\":\"wrongpass\"}")
    test "$code" = "401"
done
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$LOCK_EMAIL\",\"password\":\"$LOCK_PASSWORD\"}")
test "$code" = "429"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 429, data
assert data["message"].startswith("Too many failed login attempts. Try again in"), data
assert "passwordHash" not in data, data
PY
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$LOCK_EMAIL\",\"password\":\"wrongpass\"}")
test "$code" = "429"

echo "[Auth] 13. A locked address does not block another address -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d '{"email":"student@canteen.local","password":"student123"}')
test "$code" = "200"

echo "[Auth] 14. A very long email is still counted -> 429 on the sixth try"
LONG_EMAIL="$(printf 'a%.0s' $(seq 1 240))${RANDOM}${RANDOM}@canteen.local"
while [ ${#LONG_EMAIL} -le 254 ]; do LONG_EMAIL="a${LONG_EMAIL}"; done
for i in 1 2 3 4 5; do
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\":\"$LONG_EMAIL\",\"password\":\"wrongpass\"}")
    test "$code" = "401"
done
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$LONG_EMAIL\",\"password\":\"wrongpass\"}")
test "$code" = "429"


echo "[Auth] 15. Own password change needs the current password"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -c "$COOKIE_JAR" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -c "$COOKIE_JAR2" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" -X PUT "$BASE_URL/api/auth/password" \
    -H "Content-Type: application/json" \
    -d '{"currentPassword":"wrongpass","password":"newsecret456"}')
test "$code" = "401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" -X PUT "$BASE_URL/api/auth/password" \
    -H "Content-Type: application/json" \
    -d '{"password":"newsecret456"}')
test "$code" = "400"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" -X PUT "$BASE_URL/api/auth/password" \
    -H "Content-Type: application/json" \
    -d '{"currentPassword":"secret123","password":"short"}')
test "$code" = "400"

echo "[Auth] 16. Own password change keeps this session and ends the other one -> 200, then 401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" -c "$COOKIE_JAR" -X PUT "$BASE_URL/api/auth/password" \
    -H "Content-Type: application/json" \
    -d '{"currentPassword":"secret123","password":"newsecret456"}')
test "$code" = "200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR" "$BASE_URL/api/auth/me")
test "$code" = "200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$COOKIE_JAR2" "$BASE_URL/api/auth/me")
test "$code" = "401"

echo "[Auth] 17. Old password -> 401, new password -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"secret123\"}")
test "$code" = "401"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$TEST_EMAIL\",\"password\":\"newsecret456\"}")
test "$code" = "200"

echo "[Auth] PASS"
