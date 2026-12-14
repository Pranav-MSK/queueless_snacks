#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
RESP_FILE=$(mktemp)
COOKIE_STUDENT=$(mktemp)
COOKIE_STAFF=$(mktemp)
COOKIE_ADMIN=$(mktemp)
TODAY=$(date +%F)

cleanup() {
    rm -f "$RESP_FILE" "$COOKIE_STUDENT" "$COOKIE_STAFF" "$COOKIE_ADMIN"
}
trap cleanup EXIT

# page PATH TEXT
page() {
    local path="$1" text="$2" code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" "${BASE_URL}${path}")
    if [ "$code" != "200" ]; then
        echo "FAILED: GET ${path} -> expected 200, got ${code}"
        exit 1
    fi
    if ! grep -qF "$text" "$RESP_FILE"; then
        echo "FAILED: GET ${path} does not contain: ${text}"
        exit 1
    fi
}

login() {
    local email="$1" password="$2" jar="$3" code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
        -d "{\"email\":\"${email}\",\"password\":\"${password}\"}" -c "$jar" "${API}/auth/login")
    test "$code" = "200"
}

# call PATH EXPECTED [COOKIE_JAR]
call() {
    local path="$1" expected="$2" jar="${3:-}" code
    if [ -n "$jar" ]; then
        code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -b "$jar" "${API}${path}")
    else
        code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" "${API}${path}")
    fi
    if [ "$code" != "$expected" ]; then
        echo "FAILED: GET ${path} -> expected ${expected}, got ${code}"
        cat "$RESP_FILE"; echo ""
        exit 1
    fi
}

echo "[UI] 1. Every page and its assets load"
page / "id=\"login-form\""
page /index.html "app.js"
page /menu.html "id=\"foods\""
page /orders.html "id=\"orders\""
page /staff.html "id=\"queue\""
page /admin.html "id=\"category-rows\""
page /app.js "function guard"
page /styles.css ".queue-row"

echo "[UI] 2. The menu page data loads for a student"
login student@canteen.local student123 "$COOKIE_STUDENT"
call /categories 200 "$COOKIE_STUDENT"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list) and data, data
assert "categoryName" in data[0], data[0]
PY
call /foods 200 "$COOKIE_STUDENT"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list) and data, data
row = data[0]
for key in ("foodId", "foodName", "price", "availability", "categoryId"):
    assert key in row, row
PY
call "/slots?date=${TODAY}" 200 "$COOKIE_STUDENT"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list), data
PY

echo "[UI] 3. The staff queue loads and the student page is refused"
login staff@canteen.local staff123 "$COOKIE_STAFF"
call "/staff/orders?date=${TODAY}" 200 "$COOKIE_STAFF"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list), data
PY
call /staff/orders 403 "$COOKIE_STUDENT"

echo "[UI] 4. The admin list endpoints show inactive rows to an admin only"
call /admin/categories 401
call /admin/foods 403 "$COOKIE_STUDENT"
login admin@canteen.local admin123 "$COOKIE_ADMIN"
call /admin/categories 200 "$COOKIE_ADMIN"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list) and data, data
assert all("active" in row for row in data), data
PY
call /admin/foods 200 "$COOKIE_ADMIN"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list) and data, data
assert all("active" in row for row in data), data
PY
page /admin.html "id=\"report-day-rows\""
page /admin.html "id=\"report-slot-rows\""
page /orders.html "scheduleRefresh"
page /orders.html "syncOrders"
page /app.js "Ready to Collect"
page /app.js "No Show"
page /staff.html "function nextStep"
page /staff.html "' disabled'"
page /staff.html "function slotGroup"
page /staff.html "CURRENT"
page /staff.html "FUTURE"
page /staff.html "function groupRows"
page /staff.html "<details"
page /styles.css ".queue-group"
page /staff.html "class=\"danger\""
page /styles.css "button.success"

echo "[UI] PASS"
