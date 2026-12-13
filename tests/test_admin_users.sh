#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
RESP_FILE=$(mktemp)
COOKIE_ADMIN=$(mktemp)
COOKIE_STUDENT=$(mktemp)
COOKIE_NEW_STAFF=$(mktemp)
RUN_ID="$(date +%s)_$$"
STAFF_EMAIL="staff_${RUN_ID}@canteen.local"
STAFF_PASSWORD="firstpass123"
NEW_PASSWORD="secondpass456"

# Direct database access for cleanup. Defaults match application.properties.
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

db_cleanup() {
    if ! command -v mariadb >/dev/null 2>&1; then
        echo "[AdminUsers] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE FROM users WHERE email = '${STAFF_EMAIL}';
SQL
    then
        echo "[AdminUsers] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[AdminUsers] Removed test staff ${STAFF_EMAIL}"
    return 0
}

cleanup() {
    rm -f "$RESP_FILE" "$COOKIE_ADMIN" "$COOKIE_STUDENT" "$COOKIE_NEW_STAFF"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED COOKIE_JAR [JSON_BODY]
call() {
    local method="$1" path="$2" expected="$3" jar="$4" body="${5:-}"
    local args=(-s -o "$RESP_FILE" -w "%{http_code}" -X "$method" -b "$jar" -c "$jar")
    if [ -n "$body" ]; then
        args+=(-H "Content-Type: application/json" -d "$body")
    fi
    local code
    code=$(curl "${args[@]}" "${API}${path}")
    if [ "$code" != "$expected" ]; then
        echo "FAILED: ${method} ${path} -> expected ${expected}, got ${code}"
        cat "$RESP_FILE"; echo ""
        exit 1
    fi
}

json_value() {
    python3 - "$RESP_FILE" "$1" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
for key in sys.argv[2].split("."):
    data = data[key]
print(data)
PY
}

echo "[AdminUsers] 1. Anonymous account list -> 401"
call GET /admin/users 401 "$COOKIE_STUDENT"

echo "[AdminUsers] 2. Student login, then account list -> 403"
call POST /auth/login 200 "$COOKIE_STUDENT" '{"email":"student@canteen.local","password":"student123"}'
call GET /admin/users 403 "$COOKIE_STUDENT"

echo "[AdminUsers] 3. Student cannot create a staff account -> 403"
call POST /admin/users 403 "$COOKIE_STUDENT" \
    "{\"name\":\"Blocked Staff\",\"email\":\"blocked_${RUN_ID}@canteen.local\",\"password\":\"secret123\"}"

echo "[AdminUsers] 4. Admin login -> 200"
call POST /auth/login 200 "$COOKIE_ADMIN" '{"email":"admin@canteen.local","password":"admin123"}'

echo "[AdminUsers] 5. Missing name -> 400"
call POST /admin/users 400 "$COOKIE_ADMIN" \
    "{\"email\":\"staff_${RUN_ID}@canteen.local\",\"password\":\"secret123\"}"

echo "[AdminUsers] 6. Bad email -> 400"
call POST /admin/users 400 "$COOKIE_ADMIN" \
    "{\"name\":\"New Staff\",\"email\":\"not-an-email\",\"password\":\"secret123\"}"

echo "[AdminUsers] 7. Short password -> 400"
call POST /admin/users 400 "$COOKIE_ADMIN" \
    "{\"name\":\"New Staff\",\"email\":\"${STAFF_EMAIL}\",\"password\":\"short\"}"

echo "[AdminUsers] 8. Admin creates a staff account -> 201"
call POST /admin/users 201 "$COOKIE_ADMIN" \
    "{\"name\":\"New Staff\",\"email\":\"${STAFF_EMAIL}\",\"password\":\"${STAFF_PASSWORD}\",\"phone\":\"9876543210\"}"
STAFF_ID=$(json_value userId)
test -n "$STAFF_ID"
test "$(json_value role)" = "STAFF"
python3 - "$RESP_FILE" "$STAFF_EMAIL" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["email"] == sys.argv[2], data
assert "passwordHash" not in data and "password" not in data, data
PY

echo "[AdminUsers] 9. Duplicate staff email -> 409"
call POST /admin/users 409 "$COOKIE_ADMIN" \
    "{\"name\":\"Dup Staff\",\"email\":\"${STAFF_EMAIL}\",\"password\":\"secret123\"}"

echo "[AdminUsers] 10. Account list holds the new staff, with no password hash -> 200"
call GET /admin/users 200 "$COOKIE_ADMIN"
python3 - "$RESP_FILE" "$STAFF_EMAIL" <<'PY'
import json, sys
rows = json.load(open(sys.argv[1]))
assert isinstance(rows, list) and rows, rows
match = [row for row in rows if row["email"] == sys.argv[2]]
assert len(match) == 1, rows
assert match[0]["role"] == "STAFF", match[0]
assert all("passwordHash" not in row and "password" not in row for row in rows), rows
PY
ADMIN_ID=$(python3 - "$RESP_FILE" <<'PY'
import json, sys
rows = json.load(open(sys.argv[1]))
print(next(row["userId"] for row in rows if row["role"] == "ADMIN"))
PY
)
test -n "$ADMIN_ID"

echo "[AdminUsers] 11. Short new password -> 400"
call PUT "/admin/users/${STAFF_ID}/password" 400 "$COOKIE_ADMIN" '{"password":"short"}'

echo "[AdminUsers] 12. Unknown account -> 404"
call PUT /admin/users/999999/password 404 "$COOKIE_ADMIN" '{"password":"secret123"}'

echo "[AdminUsers] 13. Admin password cannot be changed here -> 403"
call PUT "/admin/users/${ADMIN_ID}/password" 403 "$COOKIE_ADMIN" '{"password":"secret123"}'

echo "[AdminUsers] 14. Admin sets a new staff password -> 200"
call PUT "/admin/users/${STAFF_ID}/password" 200 "$COOKIE_ADMIN" "{\"password\":\"${NEW_PASSWORD}\"}"

echo "[AdminUsers] 15. Old staff password -> 401, new password -> 200"
call POST /auth/login 401 "$COOKIE_NEW_STAFF" \
    "{\"email\":\"${STAFF_EMAIL}\",\"password\":\"${STAFF_PASSWORD}\"}"
call POST /auth/login 200 "$COOKIE_NEW_STAFF" \
    "{\"email\":\"${STAFF_EMAIL}\",\"password\":\"${NEW_PASSWORD}\"}"
call GET /auth/me 200 "$COOKIE_NEW_STAFF"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["role"] == "STAFF", data
PY

echo "[AdminUsers] 16. An admin password reset ends the staff account's open session -> 401"
call PUT "/admin/users/${STAFF_ID}/password" 200 "$COOKIE_ADMIN" '{"password":"thirdpass789"}'
call GET /auth/me 401 "$COOKIE_NEW_STAFF"
call POST /auth/login 200 "$COOKIE_NEW_STAFF" \
    "{\"email\":\"${STAFF_EMAIL}\",\"password\":\"thirdpass789\"}"
call GET /auth/me 200 "$COOKIE_NEW_STAFF"

echo "[AdminUsers] PASS"
