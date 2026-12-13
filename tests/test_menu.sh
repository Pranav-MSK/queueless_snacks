#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
COOKIE_JAR=$(mktemp)
RESP_FILE=$(mktemp)
RUN_ID="$(date +%s)_$$"
CATEGORY_NAME="Test Category ${RUN_ID}"
EMPTY_CATEGORY_NAME="Empty Category ${RUN_ID}"

# Direct database access for cleanup. Defaults match application.properties.
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

# Remove the rows this run created. The API only deactivates rows, so the test
# deletes its own test data directly to keep the database clean.
db_cleanup() {
    if ! command -v mariadb >/dev/null 2>&1; then
        echo "[Menu] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE FROM food_items WHERE food_name = 'Test Food ${RUN_ID}';
DELETE FROM categories WHERE category_name = '${CATEGORY_NAME}' OR category_name = '${EMPTY_CATEGORY_NAME}';
SQL
    then
        echo "[Menu] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Menu] Removed test rows for run ${RUN_ID}"
    return 0
}

cleanup() {
    rm -f "$COOKIE_JAR" "$RESP_FILE"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED_STATUS [JSON_BODY]
call() {
    local method="$1" path="$2" expected="$3" body="${4:-}"
    local args=(-s -o "$RESP_FILE" -w "%{http_code}" -X "$method" -b "$COOKIE_JAR" -c "$COOKIE_JAR")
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

echo "[Menu] 1. Public category listing -> 200"
call GET /categories 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert any(c["categoryName"] == "Snacks" for c in data), data
assert all(c["active"] for c in data), data
PY

echo "[Menu] 2. Public food listing contains only active items -> 200"
call GET /foods 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data, "expected seeded food items"
assert all(f["active"] for f in data), data
PY

echo "[Menu] 3. Anonymous admin call -> 401"
call POST /admin/categories 401 "{\"categoryName\":\"Blocked ${RUN_ID}\"}"

echo "[Menu] 4. Student admin call -> 403"
call POST /auth/login 200 '{"email":"student@canteen.local","password":"student123"}'
call POST /admin/categories 403 "{\"categoryName\":\"Blocked ${RUN_ID}\"}"

echo "[Menu] 5. Staff admin call -> 403"
call POST /auth/login 200 '{"email":"staff@canteen.local","password":"staff123"}'
call POST /admin/foods 403 "{\"categoryId\":1,\"foodName\":\"Blocked ${RUN_ID}\",\"price\":10.00}"

echo "[Menu] 6. Admin login -> 200"
call POST /auth/login 200 '{"email":"admin@canteen.local","password":"admin123"}'

echo "[Menu] 7. Admin creates category -> 201"
call POST /admin/categories 201 "{\"categoryName\":\"${CATEGORY_NAME}\",\"description\":\"Menu test category\"}"
CATEGORY_ID=$(json_value categoryId)
test -n "$CATEGORY_ID"
test "$(json_value active)" = "True"

echo "[Menu] 8. Duplicate category name -> 409"
call POST /admin/categories 409 "{\"categoryName\":\"${CATEGORY_NAME}\"}"

echo "[Menu] 9. Invalid price -> 400"
call POST /admin/foods 400 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"Bad Price ${RUN_ID}\",\"price\":0}"

echo "[Menu] 10. Unknown category -> 404"
call POST /admin/foods 404 "{\"categoryId\":999999,\"foodName\":\"No Category ${RUN_ID}\",\"price\":10.00}"

echo "[Menu] 11. Admin creates food -> 201"
call POST /admin/foods 201 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"Test Food ${RUN_ID}\",\"description\":\"Menu test item\",\"price\":12.50,\"availability\":true}"
FOOD_ID=$(json_value foodId)
test -n "$FOOD_ID"

echo "[Menu] 12. Public food details -> 200"
call GET "/foods/${FOOD_ID}" 200
test "$(json_value foodName)" = "Test Food ${RUN_ID}"

echo "[Menu] 13. Filter foods by categoryId -> only that category"
call GET "/foods?categoryId=${CATEGORY_ID}" 200
python3 - "$RESP_FILE" "$CATEGORY_ID" "$FOOD_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
category_id, food_id = int(sys.argv[2]), int(sys.argv[3])
assert data, "expected at least the new food item"
assert all(f["categoryId"] == category_id for f in data), data
assert any(f["foodId"] == food_id for f in data), data
PY

echo "[Menu] 14. Filter foods by unknown categoryId -> empty list"
call GET "/foods?categoryId=999999" 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data == [], data
PY

echo "[Menu] 15. Admin updates food price -> 200"
call PUT "/admin/foods/${FOOD_ID}" 200 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"Test Food ${RUN_ID}\",\"description\":\"Updated item\",\"price\":99.50,\"availability\":true}"
test "$(json_value price)" = "99.5"

echo "[Menu] 16. Update unknown food -> 404"
call PUT /admin/foods/999999 404 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"Missing ${RUN_ID}\",\"price\":10.00}"

echo "[Menu] 17. Update unknown category -> 404"
call PUT /admin/categories/999999 404 "{\"categoryName\":\"Missing ${RUN_ID}\"}"

echo "[Menu] 18. Toggle availability off -> 200"
call PATCH "/admin/foods/${FOOD_ID}/availability?available=false" 200
test "$(json_value availability)" = "False"

echo "[Menu] 19. Unavailable food still appears in public list -> 200"
call GET /foods 200
python3 - "$RESP_FILE" "$FOOD_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
item = next(f for f in data if f["foodId"] == int(sys.argv[2]))
assert item["availability"] is False, item
PY

echo "[Menu] 20. Deactivate category that still has food -> 200"
call DELETE "/admin/categories/${CATEGORY_ID}" 200
test "$(json_value active)" = "False"

echo "[Menu] 21. Deactivated category is hidden from public list"
call GET /categories 200
python3 - "$RESP_FILE" "$CATEGORY_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert not any(c["categoryId"] == int(sys.argv[2]) for c in data), data
PY

echo "[Menu] 22. Foods of a deactivated category are hidden from public list"
call GET /foods 200
python3 - "$RESP_FILE" "$FOOD_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert not any(f["foodId"] == int(sys.argv[2]) for f in data), data
PY

echo "[Menu] 23. Food of a deactivated category -> 404"
call GET "/foods/${FOOD_ID}" 404

echo "[Menu] 24. Create food in a deactivated category -> 409"
call POST /admin/foods 409 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"Hidden ${RUN_ID}\",\"price\":10.00}"

echo "[Menu] 25. Reactivate category -> 200"
call PATCH "/admin/categories/${CATEGORY_ID}/activate" 200
test "$(json_value active)" = "True"

echo "[Menu] 26. Food is visible again after reactivation -> 200"
call GET "/foods/${FOOD_ID}" 200

echo "[Menu] 27. Deactivate food -> 200"
call PATCH "/admin/foods/${FOOD_ID}/deactivate" 200
test "$(json_value active)" = "False"

echo "[Menu] 28. Deactivated food details -> 404"
call GET "/foods/${FOOD_ID}" 404

echo "[Menu] 29. Deactivated food is hidden from public list"
call GET /foods 200
python3 - "$RESP_FILE" "$FOOD_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert not any(f["foodId"] == int(sys.argv[2]) for f in data), data
PY

echo "[Menu] 30. Deactivate empty category twice -> 200 both times"
call POST /admin/categories 201 "{\"categoryName\":\"${EMPTY_CATEGORY_NAME}\"}"
EMPTY_CATEGORY_ID=$(json_value categoryId)
call DELETE "/admin/categories/${EMPTY_CATEGORY_ID}" 200
test "$(json_value active)" = "False"
call DELETE "/admin/categories/${EMPTY_CATEGORY_ID}" 200
test "$(json_value active)" = "False"

echo "[Menu] 31. Deactivate missing category -> 404"
call DELETE "/admin/categories/999999" 404

echo "[Menu] PASS"
