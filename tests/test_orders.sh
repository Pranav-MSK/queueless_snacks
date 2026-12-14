#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
COOKIE_JAR=$(mktemp)
COOKIE_A=$(mktemp)
COOKIE_B=$(mktemp)
COOKIE_STAFF=$(mktemp)
COOKIE_ADMIN=$(mktemp)
COOKIE_C=$(mktemp)
COOKIE_D=$(mktemp)
COOKIE_E=$(mktemp)
RESP_FILE=$(mktemp)
SLOT_FILE=$(mktemp)
TODAY_SLOT_FILE=$(mktemp)
FOOD_FILE=$(mktemp)
CODE_A_FILE=$(mktemp)
CODE_B_FILE=$(mktemp)

RUN_ID="$(date +%s)_$$"
TODAY=$(date +%F)
ORDER_DATE=$(date -d "+5 days" +%F)
PAST_DATE=$(date -d "-2 days" +%F)
SOON_DATE=$(date -d "+7 minutes" +%F)
SOON_TIME=$(date -d "+7 minutes" +%H:%M:00)
SOON_END=$(date -d "+22 minutes" +%H:%M:00)
CUTOFF_DATE=$(date -d "+10 minutes" +%F)
CUTOFF_TIME=$(date -d "+10 minutes" +%H:%M:42)
CUTOFF_END=$(date -d "+25 minutes" +%H:%M:57)
EMAIL_A="order_test_a_${RUN_ID}@canteen.local"
EMAIL_B="order_test_b_${RUN_ID}@canteen.local"
EMAIL_C="order_test_c_${RUN_ID}@canteen.local"
EMAIL_D="order_test_d_${RUN_ID}@canteen.local"
EMAIL_E="order_test_e_${RUN_ID}@canteen.local"
INACTIVE_FOOD_NAME="Order Test Food ${RUN_ID}"

# Direct database access for cleanup. Defaults match application.properties.
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

have_db() {
    command -v mariadb >/dev/null 2>&1
}

# Run one SQL statement and print the result without headers.
db() {
    mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" -N -B -e "$1"
}

# Remove every row this run created: orders of the two test students (items,
# payments and history cascade), the extra food item, unused slots for the test
# date, and the test students themselves.
db_cleanup() {
    if ! have_db; then
        echo "[Orders] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE o FROM orders o
  JOIN users u ON u.user_id = o.user_id
 WHERE u.email LIKE 'order\\_test\\_%@canteen.local';
UPDATE pickup_slots
   SET booked_count = (SELECT COUNT(*) FROM orders o
                        WHERE o.slot_id = pickup_slots.slot_id
                          AND o.order_status <> 'CANCELLED')
 WHERE slot_date IN ('${ORDER_DATE}', '${TODAY}', '${PAST_DATE}', '${SOON_DATE}', '${CUTOFF_DATE}');
DELETE FROM food_items WHERE food_name = '${INACTIVE_FOOD_NAME}';
DELETE FROM pickup_slots
 WHERE slot_date = '${ORDER_DATE}'
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
DELETE FROM pickup_slots
 WHERE ((slot_date = '${PAST_DATE}' AND start_time = '08:00:00')
     OR (slot_date = '${SOON_DATE}' AND start_time = '${SOON_TIME}')
     OR (slot_date = '${CUTOFF_DATE}' AND start_time = '${CUTOFF_TIME}'))
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
DELETE FROM users WHERE email LIKE 'order\\_test\\_%@canteen.local';
SQL
    then
        echo "[Orders] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Orders] Removed test orders, slots and users for run ${RUN_ID}"
    return 0
}

cleanup() {
    rm -f "$COOKIE_JAR" "$COOKIE_A" "$COOKIE_B" "$COOKIE_C" "$COOKIE_D" "$COOKIE_E" "$COOKIE_STAFF" "$COOKIE_ADMIN" \
        "$RESP_FILE" "$SLOT_FILE" "$TODAY_SLOT_FILE" "$FOOD_FILE" "$CODE_A_FILE" "$CODE_B_FILE"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED_STATUS [JSON_BODY] [COOKIE_JAR]
call() {
    local method="$1" path="$2" expected="$3" body="${4:-}" jar="${5:-$COOKIE_JAR}"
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

# login EMAIL PASSWORD COOKIE_JAR
login() {
    local email="$1" password="$2" jar="$3"
    local code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
        -d "{\"email\":\"${email}\",\"password\":\"${password}\"}" -c "$jar" "${API}/auth/login")
    test "$code" = "200"
}

# register EMAIL NAME
register() {
    local email="$1" name="$2"
    local code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
        -d "{\"name\":\"${name}\",\"email\":\"${email}\",\"password\":\"secret123\"}" "${API}/auth/register")
    test "$code" = "201"
}

refresh_slots() {
    curl -s -b "$COOKIE_A" -c "$COOKIE_A" "${API}/slots?date=${ORDER_DATE}" -o "$SLOT_FILE"
}

# booked_count SLOT_ID -> prints the booked count from the last slot list
booked_count() {
    python3 - "$SLOT_FILE" "$1" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
slot = next(s for s in data if s["slotId"] == int(sys.argv[2]))
print(slot["bookedCount"])
PY
}

# Fail if any slot's booked_count is not the number of its live orders.
# This catches a place that was lost or released twice.
check_slot_counts() {
    local bad
    bad=$(db "SELECT s.slot_id, s.booked_count, (SELECT COUNT(*) FROM orders o WHERE o.slot_id = s.slot_id AND o.order_status <> 'CANCELLED') FROM pickup_slots s WHERE s.booked_count <> (SELECT COUNT(*) FROM orders o WHERE o.slot_id = s.slot_id AND o.order_status <> 'CANCELLED') LIMIT 5;")
    if [ -n "$bad" ]; then
        echo "FAILED: slot(s) have booked_count different from their live orders (slot, booked, live):"
        echo "$bad"
        exit 1
    fi
}

my_order_count() {
    python3 - "$RESP_FILE" <<'PY'
import json, sys
print(len(json.load(open(sys.argv[1]))))
PY
}

echo "[Orders] 1. Anonymous checkout -> 401 with the shared error body"
call POST /orders 401 '{"orderType":"SCHEDULED","slotId":1,"paymentMethod":"COUNTER","items":[{"foodId":1,"quantity":1}]}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 401 and data["error"] == "Unauthorized", data
assert data["message"], data
PY

echo "[Orders] 2. Staff checkout -> 403"
login staff@canteen.local staff123 "$COOKIE_STAFF"
call POST /orders 403 '{"orderType":"SCHEDULED","slotId":1,"paymentMethod":"COUNTER","items":[{"foodId":1,"quantity":1}]}' "$COOKIE_STAFF"

echo "[Orders] 3. Register and log in two test students"
register "$EMAIL_A" "Order Test A"
register "$EMAIL_B" "Order Test B"
register "$EMAIL_C" "Order Test C"
register "$EMAIL_D" "Order Test D"
register "$EMAIL_E" "Order Test E"
login "$EMAIL_A" secret123 "$COOKIE_A"
login "$EMAIL_B" secret123 "$COOKIE_B"
login "$EMAIL_C" secret123 "$COOKIE_C"
login "$EMAIL_D" secret123 "$COOKIE_D"
login "$EMAIL_E" secret123 "$COOKIE_E"

echo "[Orders] 4. Slot list for the order date -> 200"
refresh_slots
python3 - "$SLOT_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 32, len(data)
PY
FIRST_SLOT_ID=$(python3 - "$SLOT_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[0]["slotId"])
PY
)
LAST_SLOT_ID=$(python3 - "$SLOT_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[-1]["slotId"])
PY
)
SECOND_SLOT_ID=$(python3 - "$SLOT_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[1]["slotId"])
PY
)
THIRD_SLOT_ID=$(python3 - "$SLOT_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[2]["slotId"])
PY
)
BOOKED_BEFORE=$(booked_count "$FIRST_SLOT_ID")

curl -s -o "$FOOD_FILE" "${API}/foods"
UNAVAILABLE_FOOD_ID=$(python3 - "$FOOD_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
item = next(f for f in data if f["availability"] is False)
print(item["foodId"])
PY
)

echo "[Orders] 5. Unknown order type -> 400"
call POST /orders 400 "{\"orderType\":\"LATER\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":1,\"quantity\":1}]}" "$COOKIE_A"

echo "[Orders] 6. Empty cart -> 400"
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[]}" "$COOKIE_A"

echo "[Orders] 7. Bad quantity -> 400"
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":1,\"quantity\":0}]}" "$COOKIE_A"

echo "[Orders] 8. Unknown food -> 404"
call POST /orders 404 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":999999,\"quantity\":1}]}" "$COOKIE_A"

echo "[Orders] 9. Unavailable food -> 409"
call POST /orders 409 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":${UNAVAILABLE_FOOD_ID},\"quantity\":1}]}" "$COOKIE_A"

echo "[Orders] 10. Deactivated food -> 409"
login admin@canteen.local admin123 "$COOKIE_ADMIN"
CATEGORY_ID=$(python3 - "$FOOD_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[0]["categoryId"])
PY
)
call POST /admin/foods 201 "{\"categoryId\":${CATEGORY_ID},\"foodName\":\"${INACTIVE_FOOD_NAME}\",\"price\":10.00}" "$COOKIE_ADMIN"
INACTIVE_FOOD_ID=$(json_value foodId)
call PATCH "/admin/foods/${INACTIVE_FOOD_ID}/deactivate" 200 "" "$COOKIE_ADMIN"
call POST /orders 409 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":${INACTIVE_FOOD_ID},\"quantity\":1}]}" "$COOKIE_A"

echo "[Orders] 11. Instant order for another day -> 400"
call POST /orders 400 "{\"orderType\":\"INSTANT\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":1,\"quantity\":1}]}" "$COOKIE_A"

echo "[Orders] 12. Counter order is accepted and the server sets the total"
mapfile -t ITEM_LINES < <(python3 - "$FOOD_FILE" <<'PY'
import json, sys
foods = [f for f in json.load(open(sys.argv[1])) if f["availability"] and f["active"]]
first, second = foods[0], foods[1]
items = [{"foodId": first["foodId"], "quantity": 2}, {"foodId": second["foodId"], "quantity": 1}]
print(json.dumps(items))
print(f"{first['price'] * 2 + second['price']:.2f}")
PY
)
ITEMS_JSON="${ITEM_LINES[0]}"
EXPECTED_TOTAL="${ITEM_LINES[1]}"
COUNTER_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$COUNTER_BODY" "$COOKIE_A"
COUNTER_ORDER_ID=$(json_value order.orderId)
python3 - "$RESP_FILE" "$EXPECTED_TOTAL" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
expected = float(sys.argv[2])
assert data["order"]["orderStatus"] == "ACCEPTED", data["order"]
assert abs(float(data["order"]["totalAmount"]) - expected) < 0.001, data["order"]
assert data["payment"]["paymentMethod"] == "COUNTER", data["payment"]
assert data["payment"]["paymentStatus"] == "PENDING", data["payment"]
assert data["payment"]["transactionRef"] is None, data["payment"]
assert data["payment"]["paymentDate"] is None, data["payment"]
assert len(data["items"]) == 2, data["items"]
assert abs(sum(float(i["subtotal"]) for i in data["items"]) - float(data["order"]["totalAmount"])) < 0.001, data
assert data["statusHistory"][0]["newStatus"] == "ACCEPTED", data["statusHistory"]
assert data["statusHistory"][0]["oldStatus"] is None, data["statusHistory"]
pay_hist = [(h["oldStatus"], h["newStatus"]) for h in data["paymentHistory"]]
assert pay_hist == [(None, "PENDING")], pay_hist
PY
refresh_slots
test "$(booked_count "$FIRST_SLOT_ID")" = "$((BOOKED_BEFORE + 1))"

echo "[Orders] 13. Order details keep the food name snapshot -> 200"
call GET "/orders/${COUNTER_ORDER_ID}" 200 "" "$COOKIE_A"
python3 - "$RESP_FILE" "$COUNTER_ORDER_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderId"] == int(sys.argv[2]), data["order"]
assert data["slot"]["slotId"] == data["order"]["slotId"], data
for item in data["items"]:
    assert item["foodNameSnapshot"], item
    assert float(item["unitPrice"]) > 0, item
    assert float(item["subtotal"]) > 0, item
    assert abs(float(item["subtotal"]) - float(item["unitPrice"]) * item["quantity"]) < 0.001, item
PY

echo "[Orders] 14. Student history contains the order -> 200"
call GET /orders/my 200 "" "$COOKIE_A"
ORDER_COUNT_A=$(my_order_count)
python3 - "$RESP_FILE" "$COUNTER_ORDER_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
order = next(o for o in data if o["order"]["orderId"] == int(sys.argv[2]))
assert order["order"]["orderId"] == int(sys.argv[2]), order
PY

echo "[Orders] 15. Another student gets 404 for read and cancel, as if the order did not exist"
call GET "/orders/${COUNTER_ORDER_ID}" 404 "" "$COOKIE_B"
call PUT "/orders/${COUNTER_ORDER_ID}/cancel" 404 "" "$COOKIE_B"

echo "[Orders] 16. Failed online payment -> 402 and no order or capacity used"
FAILED_ONLINE_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"ONLINE\",\"simulatePaymentSuccess\":false,\"items\":${ITEMS_JSON}}"
call POST /orders 402 "$FAILED_ONLINE_BODY" "$COOKIE_A"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 402, data
assert data["message"], data
PY
call GET /orders/my 200 "" "$COOKIE_A"
test "$(my_order_count)" = "$ORDER_COUNT_A"
refresh_slots
test "$(booked_count "$FIRST_SLOT_ID")" = "$((BOOKED_BEFORE + 1))"

echo "[Orders] 17. Successful online payment -> 201 with a PAID payment"
ONLINE_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"ONLINE\",\"simulatePaymentSuccess\":true,\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$ONLINE_BODY" "$COOKIE_B"
ONLINE_ORDER_ID=$(json_value order.orderId)
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "ACCEPTED", data["order"]
assert data["payment"]["paymentMethod"] == "ONLINE", data["payment"]
assert data["payment"]["paymentStatus"] == "PAID", data["payment"]
assert data["payment"]["transactionRef"], data["payment"]
assert data["payment"]["paymentDate"], data["payment"]
PY
refresh_slots
test "$(booked_count "$FIRST_SLOT_ID")" = "$((BOOKED_BEFORE + 2))"

echo "[Orders] 18. Owner cancels an ACCEPTED order and capacity is released once"
call PUT "/orders/${COUNTER_ORDER_ID}/cancel" 200 "" "$COOKIE_A"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "CANCELLED", data["order"]
statuses = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert ("ACCEPTED", "CANCELLED") in statuses, statuses
PY
refresh_slots
test "$(booked_count "$FIRST_SLOT_ID")" = "$((BOOKED_BEFORE + 1))"
call PUT "/orders/${COUNTER_ORDER_ID}/cancel" 409 "" "$COOKIE_A"
call PUT "/orders/999999/cancel" 404 "" "$COOKIE_A"
refresh_slots
test "$(booked_count "$FIRST_SLOT_ID")" = "$((BOOKED_BEFORE + 1))"

echo "[Orders] 19. Two checkouts race for the last free place -> one 201, one 409"
if have_db; then
    EXISTING=$(db "SELECT COUNT(*) FROM orders WHERE slot_id = ${LAST_SLOT_ID};")
    test "$EXISTING" = "0"
    db "UPDATE pickup_slots SET booked_count = max_capacity - 1 WHERE slot_id = ${LAST_SLOT_ID};"
    RACE_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${LAST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
    curl -s -o /dev/null -w '%{http_code}' -X POST -H "Content-Type: application/json" \
        -b "$COOKIE_A" -d "$RACE_BODY" "${API}/orders" > "$CODE_A_FILE" &
    RACE_A=$!
    curl -s -o /dev/null -w '%{http_code}' -X POST -H "Content-Type: application/json" \
        -b "$COOKIE_B" -d "$RACE_BODY" "${API}/orders" > "$CODE_B_FILE" &
    RACE_B=$!
    wait "$RACE_A" "$RACE_B"
    CODES=$(printf '%s\n' "$(cat "$CODE_A_FILE")" "$(cat "$CODE_B_FILE")" | sort | tr '\n' ' ')
    echo "[Orders] race results: ${CODES}"
    test "$CODES" = "201 409 "
    test "$(db "SELECT booked_count FROM pickup_slots WHERE slot_id = ${LAST_SLOT_ID};")" = "20"
    test "$(db "SELECT max_capacity FROM pickup_slots WHERE slot_id = ${LAST_SLOT_ID};")" = "20"
    test "$(db "SELECT COUNT(*) FROM orders WHERE slot_id = ${LAST_SLOT_ID};")" = "1"
    test "$(db "SELECT COUNT(*) FROM pickup_slots WHERE booked_count > max_capacity;")" = "0"
    # The race needs an almost-full slot, so put the counter back in line with
    # the live orders. Step 30 checks this balance on every slot.
    db "UPDATE pickup_slots SET booked_count = (SELECT COUNT(*) FROM orders o WHERE o.slot_id = ${LAST_SLOT_ID} AND o.order_status <> 'CANCELLED') WHERE slot_id = ${LAST_SLOT_ID};"
else
    echo "[Orders] Skipped last-seat race: mariadb client not found"
fi

echo "[Orders] 20. Instant order for today's next slot -> 201 (skipped if no slot is left today)"
curl -s -b "$COOKIE_A" -c "$COOKIE_A" "${API}/slots?date=${TODAY}" -o "$TODAY_SLOT_FILE"
TODAY_SLOTS=$(python3 - "$TODAY_SLOT_FILE" <<'PY'
import json, sys
print(len(json.load(open(sys.argv[1]))))
PY
)
if [ "$TODAY_SLOTS" -gt 0 ]; then
    TODAY_SLOT_ID=$(python3 - "$TODAY_SLOT_FILE" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[0]["slotId"])
PY
)
    call POST /orders 201 "{\"orderType\":\"INSTANT\",\"slotId\":${TODAY_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}" "$COOKIE_A"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderType"] == "INSTANT", data["order"]
assert data["order"]["orderStatus"] == "ACCEPTED", data["order"]
PY
else
    echo "[Orders] Skipped instant order: no slot is left today"
fi

echo "[Orders] 21. Staff and admin may read an order -> 200"
call GET "/orders/${ONLINE_ORDER_ID}" 200 "" "$COOKIE_STAFF"
call GET "/orders/${ONLINE_ORDER_ID}" 200 "" "$COOKIE_ADMIN"

echo "[Orders] 22. The same checkout key twice places one order -> 201 then 200"
IDEM_KEY="idem-${RUN_ID}-repeat"
IDEM_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SECOND_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"idempotencyKey\":\"${IDEM_KEY}\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$IDEM_BODY" "$COOKIE_C"
IDEM_ORDER_ID=$(json_value order.orderId)
call GET /orders/my 200 "" "$COOKIE_C"
ORDER_COUNT_AFTER_IDEM=$(my_order_count)
refresh_slots
BOOKED_AFTER_IDEM=$(booked_count "$SECOND_SLOT_ID")
call POST /orders 200 "$IDEM_BODY" "$COOKIE_C"
test "$(json_value order.orderId)" = "$IDEM_ORDER_ID"
call GET /orders/my 200 "" "$COOKIE_C"
test "$(my_order_count)" = "$ORDER_COUNT_AFTER_IDEM"
refresh_slots
test "$(booked_count "$SECOND_SLOT_ID")" = "$BOOKED_AFTER_IDEM"
LONG_KEY=$(printf 'k%.0s' $(seq 1 65))
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"idempotencyKey\":\"${LONG_KEY}\",\"items\":${ITEMS_JSON}}" "$COOKIE_C"

if have_db; then
    echo "[Orders] 23. Two checkouts with one key at the same time place one order"
    RACE_KEY="idem-${RUN_ID}-race"
    RACE_IDEM_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SECOND_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"idempotencyKey\":\"${RACE_KEY}\",\"items\":${ITEMS_JSON}}"
    ORDERS_BEFORE=$(db "SELECT COUNT(*) FROM orders WHERE slot_id = ${SECOND_SLOT_ID};")
    BOOKED_BEFORE_RACE=$(db "SELECT booked_count FROM pickup_slots WHERE slot_id = ${SECOND_SLOT_ID};")
    curl -s -o /dev/null -w '%{http_code}' -X POST -H "Content-Type: application/json" \
        -b "$COOKIE_C" -d "$RACE_IDEM_BODY" "${API}/orders" > "$CODE_A_FILE" &
    RACE_A=$!
    curl -s -o /dev/null -w '%{http_code}' -X POST -H "Content-Type: application/json" \
        -b "$COOKIE_C" -d "$RACE_IDEM_BODY" "${API}/orders" > "$CODE_B_FILE" &
    RACE_B=$!
    wait "$RACE_A" "$RACE_B"
    echo "[Orders] idempotent race results: $(cat "$CODE_A_FILE") $(cat "$CODE_B_FILE")"
    test "$(db "SELECT COUNT(*) FROM orders WHERE slot_id = ${SECOND_SLOT_ID};")" = "$((ORDERS_BEFORE + 1))"
    test "$(db "SELECT booked_count FROM pickup_slots WHERE slot_id = ${SECOND_SLOT_ID};")" = "$((BOOKED_BEFORE_RACE + 1))"
    test "$(db "SELECT COUNT(*) FROM orders WHERE idempotency_key = '${RACE_KEY}';")" = "1"
    test "$(db "SELECT COUNT(*) FROM pickup_slots WHERE booked_count > max_capacity;")" = "0"
else
    echo "[Orders] Skipped idempotent race: mariadb client not found"
fi

echo "[Orders] 24. Duplicate food id in one cart -> 400"
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":1,\"quantity\":1},{\"foodId\":1,\"quantity\":2}]}" "$COOKIE_C"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and "Duplicate food" in data["message"], data
PY

echo "[Orders] 25. Quantity above 20 -> 400"
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${FIRST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":[{\"foodId\":1,\"quantity\":21}]}" "$COOKIE_C"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and "between 1 and 20" in data["message"], data
PY

if have_db; then
    echo "[Orders] 26. Past pickup slot -> 400"
    db "DELETE FROM pickup_slots WHERE slot_date = '${PAST_DATE}' AND start_time = '08:00:00' AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);"
    PAST_SLOT_ID=$(db "INSERT INTO pickup_slots (slot_date, start_time, end_time, max_capacity, booked_count) VALUES ('${PAST_DATE}', '08:00:00', '08:15:00', 20, 0); SELECT LAST_INSERT_ID();")
    call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${PAST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}" "$COOKIE_C"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and "past" in data["message"], data
PY

    echo "[Orders] 27. Scheduled slot with less than 30 minutes notice -> 400"
    db "DELETE FROM pickup_slots WHERE slot_date = '${SOON_DATE}' AND start_time = '${SOON_TIME}' AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);"
    SOON_SLOT_ID=$(db "INSERT INTO pickup_slots (slot_date, start_time, end_time, max_capacity, booked_count) VALUES ('${SOON_DATE}', '${SOON_TIME}', '${SOON_END}', 20, 0); SELECT LAST_INSERT_ID();")
    test -n "$SOON_SLOT_ID"
    call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SOON_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}" "$COOKIE_C"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and "30 minutes" in data["message"], data
PY

    echo "[Orders] 27b. Cancel within 30 minutes of pickup -> 409"
    db "DELETE FROM pickup_slots WHERE slot_date = '${CUTOFF_DATE}' AND start_time = '${CUTOFF_TIME}' AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);"
    CUTOFF_SLOT_ID=$(db "INSERT INTO pickup_slots (slot_date, start_time, end_time, max_capacity, booked_count) VALUES ('${CUTOFF_DATE}', '${CUTOFF_TIME}', '${CUTOFF_END}', 20, 0); SELECT LAST_INSERT_ID();")
    CUTOFF_ORDER_ID=$(db "SELECT o.order_id FROM orders o JOIN pickup_slots sl ON sl.slot_id = o.slot_id WHERE sl.slot_date = '${CUTOFF_DATE}' AND sl.start_time = '${CUTOFF_TIME}' AND o.order_status = 'ACCEPTED' LIMIT 1;")
    if [ -z "$CUTOFF_ORDER_ID" ]; then
        call POST /orders 201 "{\"orderType\":\"INSTANT\",\"slotId\":${CUTOFF_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}" "$COOKIE_B"
        CUTOFF_ORDER_ID=$(json_value order.orderId)
    fi
    call PUT "/orders/${CUTOFF_ORDER_ID}/cancel" 409 "" "$COOKIE_B"
    python3 - "$RESP_FILE" <<'PYEOF'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "within 30 minutes of pickup" in data["message"], data
PYEOF
else
    echo "[Orders] Skipped past and too-soon slot rules: mariadb client not found"
fi

echo "[Orders] 28. Cancelling a PAID order refunds the payment -> 200"
call PUT "/orders/${ONLINE_ORDER_ID}/cancel" 200 "" "$COOKIE_B"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "CANCELLED", data["order"]
assert data["payment"]["paymentStatus"] == "REFUNDED", data["payment"]
assert data["payment"]["refundedAt"], data["payment"]
assert data["payment"]["paidBy"] is None, data["payment"]
pay_hist = [(h["oldStatus"], h["newStatus"]) for h in data["paymentHistory"]]
assert pay_hist == [(None, "PAID"), ("PAID", "REFUNDED")], pay_hist
PY
call PUT "/orders/${ONLINE_ORDER_ID}/cancel" 409 "" "$COOKIE_B"
call GET "/orders/${ONLINE_ORDER_ID}" 200 "" "$COOKIE_B"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["payment"]["paymentStatus"] == "REFUNDED", data["payment"]
assert data["payment"]["refundedAt"], data["payment"]
PY

echo "[Orders] 29. One student holds at most 2 places in one slot -> 409"
LIMIT_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${THIRD_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$LIMIT_BODY" "$COOKIE_D"
LIMIT_ORDER_ID=$(json_value order.orderId)
call POST /orders 201 "$LIMIT_BODY" "$COOKIE_D"
call POST /orders 409 "$LIMIT_BODY" "$COOKIE_D"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "2 places" in data["message"], data
PY
call PUT "/orders/${LIMIT_ORDER_ID}/cancel" 200 "" "$COOKIE_D"
call POST /orders 201 "$LIMIT_BODY" "$COOKIE_D"
call GET /orders/my 200 "" "$COOKIE_D" 
python3 - "$RESP_FILE" "$THIRD_SLOT_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
active = [o for o in data
          if o["order"]["slotId"] == int(sys.argv[2]) and o["order"]["orderStatus"] != "CANCELLED"]
assert len(active) == 2, active
PY

echo "[Orders] 30. At most 2 live orders per student per day -> 409, and a cancel frees a place"
DAILY_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SECOND_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
DAILY_BODY2="{\"orderType\":\"SCHEDULED\",\"slotId\":${THIRD_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
DAILY_BODY3="{\"orderType\":\"SCHEDULED\",\"slotId\":${LAST_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
if have_db; then
    FOURTH_SLOT_DATE=$(db "SELECT slot_date FROM pickup_slots WHERE slot_id = ${THIRD_SLOT_ID};")
    call POST /orders 201 "$DAILY_BODY" "$COOKIE_E"
    DAILY_ORDER_1=$(json_value order.orderId)
    call POST /orders 201 "$DAILY_BODY2" "$COOKIE_E"
    call POST /orders 409 "$DAILY_BODY3" "$COOKIE_E"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "live orders" in data["message"], data
PY
    call PUT "/orders/${DAILY_ORDER_1}/cancel" 200 "" "$COOKIE_E"
    call POST /orders 201 "$DAILY_BODY2" "$COOKIE_E"
    call POST /orders 409 "$DAILY_BODY3" "$COOKIE_E"
    echo "[Orders] daily limit(self) on ${FOURTH_SLOT_DATE} verified"
else
    echo "[Orders] Skipped daily limit check: mariadb client not found"
fi

echo "[Orders] 31. Cart with more than 20 lines -> 400"
BIG_CART=$(python3 -c 'import json; print(json.dumps([{"foodId":1,"quantity":1}]*21))')
call POST /orders 400 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SECOND_SLOT_ID},\"paymentMethod\":\"COUNTER\",\"items\":${BIG_CART}}" "$COOKIE_A"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and "Cart can contain at most 20" in data["message"], data
PY

echo "[Orders] 32. Request data over the limit -> 413"
BIG_BODY=$(python3 -c 'import json; print(json.dumps({"email":"x"*70000+"@canteen.local","password":"secret123"}))')
call POST /auth/login 413 "$BIG_BODY" "$COOKIE_A"

echo "[Orders] 33. Every slot keeps booked_count equal to its live orders"
if have_db; then
    check_slot_counts
    echo "[Orders] all slot counts match their live orders"
else
    echo "[Orders] Skipped slot count check: mariadb client not found"
fi

echo "[Orders] 34. Order history pages with page and size"
call GET "/orders/my?page=1&size=1" 200 "" "$COOKIE_B"
PAGE_ONE_ID=$(python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 1, data
print(data[0]["order"]["orderId"])
PY
)
call GET "/orders/my?page=2&size=1" 200 "" "$COOKIE_B"
python3 - "$RESP_FILE" "$PAGE_ONE_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 1, data
assert data[0]["order"]["orderId"] != int(sys.argv[2]), data
PY
call GET "/orders/my?page=0" 400 "" "$COOKIE_A"
call GET "/orders/my?page=abc" 400 "" "$COOKIE_A"
call GET "/orders/my?size=0" 400 "" "$COOKIE_A"
call GET "/orders/my?size=101" 400 "" "$COOKIE_A"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and data["message"], data
PY

echo "[Orders] PASS"
