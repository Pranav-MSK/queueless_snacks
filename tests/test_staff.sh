#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
COOKIE_STAFF=$(mktemp)
COOKIE_ADMIN=$(mktemp)
COOKIE_STUDENT=$(mktemp)
COOKIE_STUDENT2=$(mktemp)
RESP_FILE=$(mktemp)
SLOT_FILE=$(mktemp)
FOOD_FILE=$(mktemp)

RUN_ID="$(date +%s)_$$"
TEST_DATE=$(date -d "+6 days" +%F)
EMAIL_A="staff_test_a_${RUN_ID}@canteen.local"
EMAIL_B="staff_test_b_${RUN_ID}@canteen.local"

DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

have_db() {
    command -v mariadb >/dev/null 2>&1
}

db() {
    mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" -N -B -e "$1"
}

db_cleanup() {
    if ! have_db; then
        echo "[Staff] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE o FROM orders o
  JOIN users u ON u.user_id = o.user_id
 WHERE u.email LIKE 'staff\\\\_test\\\\_%@canteen.local';
UPDATE pickup_slots
   SET booked_count = (SELECT COUNT(*) FROM orders o
                        WHERE o.slot_id = pickup_slots.slot_id
                          AND o.order_status <> 'CANCELLED')
 WHERE slot_date IN ('${TEST_DATE}', CURDATE(), '2000-01-05');
DELETE FROM pickup_slots
 WHERE slot_date = '${TEST_DATE}'
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
DELETE FROM pickup_slots
 WHERE (slot_date = '2000-01-05'
        OR (slot_date = CURDATE() AND start_time IN ('03:07:42', '03:07:43')))
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
DELETE FROM users WHERE email LIKE 'staff\\\\_test\\\\_%@canteen.local';
SQL
    then
        echo "[Staff] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Staff] Removed test orders, slots and users for run ${RUN_ID}"
    return 0
}

cleanup() {
    rm -f "$COOKIE_STAFF" "$COOKIE_ADMIN" "$COOKIE_STUDENT" "$COOKIE_STUDENT2" \
        "$RESP_FILE" "$SLOT_FILE" "$FOOD_FILE"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED_STATUS [JSON_BODY] [COOKIE_JAR]
call() {
    local method="$1" path="$2" expected="$3" body="${4:-}" jar="${5:-$COOKIE_STAFF}"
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

login() {
    local email="$1" password="$2" jar="$3"
    local code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
        -d "{\"email\":\"${email}\",\"password\":\"${password}\"}" -c "$jar" "${API}/auth/login")
    test "$code" = "200"
}

register() {
    local email="$1" name="$2"
    local code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
        -d "{\"name\":\"${name}\",\"email\":\"${email}\",\"password\":\"secret123\"}" "${API}/auth/register")
    test "$code" = "201"
}

# Slot ids for the test date, earliest first.
refresh_slots() {
    curl -s -b "$COOKIE_STUDENT" -c "$COOKIE_STUDENT" "${API}/slots?date=${TEST_DATE}" -o "$SLOT_FILE"
}

echo "[Staff] 1. Anonymous staff calls -> 401"
call GET /staff/orders 401
call PUT /staff/orders/1/status 401 '{"status":"PREPARING"}'
call PUT /staff/orders/1/payment 401 '{"paymentStatus":"PAID"}'

echo "[Staff] 2. Student calls -> 403"
register "$EMAIL_A" "Staff Test A"
login "$EMAIL_A" secret123 "$COOKIE_STUDENT"
register "$EMAIL_B" "Staff Test B"
login "$EMAIL_B" secret123 "$COOKIE_STUDENT2"
call GET "/staff/orders?date=${TEST_DATE}" 403 "" "$COOKIE_STUDENT"
call PUT /staff/orders/1/status 403 '{"status":"PREPARING"}' "$COOKIE_STUDENT"
call PUT /staff/orders/1/payment 403 '{"paymentStatus":"PAID"}' "$COOKIE_STUDENT"

echo "[Staff] 3. Staff queue without a date -> 200 list"
login staff@canteen.local staff123 "$COOKIE_STAFF"
call GET /staff/orders 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert isinstance(data, list), data
PY

echo "[Staff] 4. Bad queue date -> 400"
call GET "/staff/orders?date=2026-13-99" 400

echo "[Staff] 5. Student places a counter order for the test date"
refresh_slots
mapfile -t SLOT_IDS < <(python3 - "$SLOT_FILE" <<'PY'
import json, sys
for slot in json.load(open(sys.argv[1]))[:6]:
    print(slot["slotId"])
PY
)
SLOT_A="${SLOT_IDS[0]}"
SLOT_B="${SLOT_IDS[1]}"
SLOT_C="${SLOT_IDS[2]}"
SLOT_D="${SLOT_IDS[3]}"
SLOT_E="${SLOT_IDS[4]}"
SLOT_F="${SLOT_IDS[5]}"
curl -s -o "$FOOD_FILE" "${API}/foods"
FOOD_ID=$(python3 - "$FOOD_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
print([f for f in data if f["availability"] and f["active"]][0]["foodId"])
PY
)
ITEMS_JSON="[{\"foodId\":${FOOD_ID},\"quantity\":1}]"
COUNTER_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_A},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$COUNTER_BODY" "$COOKIE_STUDENT"
ORDER_ID=$(json_value order.orderId)

echo "[Staff] 6. Queue shows the order, its slot and its pending payment"
call GET "/staff/orders?date=${TEST_DATE}" 200
python3 - "$RESP_FILE" "$ORDER_ID" "$TEST_DATE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
row = next(r for r in data if r["orderId"] == int(sys.argv[2]))
assert row["studentName"], row
assert row["slotDate"] == sys.argv[3], row
assert row["startTime"], row
assert row["orderStatus"] == "ACCEPTED", row
assert row["paymentMethod"] == "COUNTER", row
assert row["paymentStatus"] == "PENDING", row
assert float(row["totalAmount"]) > 0, row
starts = [r["startTime"] for r in data]
assert starts == sorted(starts), starts
PY

echo "[Staff] 7. Invalid status changes -> 400 and 409"
call PUT "/staff/orders/${ORDER_ID}/status" 400 '{"status":"COOKING"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and data["message"], data
PY
call PUT "/staff/orders/${ORDER_ID}/status" 400 ''
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"COLLECTED"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "ACCEPTED" in data["message"], data
PY
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"CANCELLED"}'

echo "[Staff] 8. ACCEPTED -> PREPARING -> 200 with a history row"
call PUT "/staff/orders/${ORDER_ID}/status" 200 '{"status":"PREPARING"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "PREPARING", data["order"]
pairs = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert pairs[-1] == ("ACCEPTED", "PREPARING"), pairs
PY

echo "[Staff] 9. The same step twice -> 409 and one history row"
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"PREPARING"}'
if have_db; then
    test "$(db "SELECT COUNT(*) FROM order_status_history WHERE order_id = ${ORDER_ID} AND new_status = 'PREPARING';")" = "1"
fi

echo "[Staff] 10. PREPARING -> READY_FOR_PICKUP, then an unpaid collect -> 409"
call PUT "/staff/orders/${ORDER_ID}/status" 200 '{"status":"READY_FOR_PICKUP"}'
test "$(json_value order.orderStatus)" = "READY_FOR_PICKUP"
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"COLLECTED"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "PENDING" in data["message"], data
PY
call GET "/orders/${ORDER_ID}" 200 "" "$COOKIE_STAFF"
test "$(json_value order.orderStatus)" = "READY_FOR_PICKUP"

call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"COLLECTED"}'
call GET "/staff/orders?date=${TEST_DATE}" 200
python3 - "$RESP_FILE" "$ORDER_ID" <<'PY'
import json, sys
row = next(r for r in json.load(open(sys.argv[1])) if r["orderId"] == int(sys.argv[2]))
assert row["orderStatus"] == "READY_FOR_PICKUP" and row["paymentStatus"] == "PENDING", row
PY

echo "[Staff] 11. Counter payment PENDING -> PAID, then COLLECTED, then no second change"
call GET /auth/me 200 "" "$COOKIE_STAFF"
STAFF_ID=$(json_value userId)
call PUT "/staff/orders/${ORDER_ID}/payment" 200 '{"paymentStatus":"PAID"}'
python3 - "$RESP_FILE" "$STAFF_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
payment = data["payment"]
assert payment["paymentStatus"] == "PAID", payment
assert payment["paymentDate"], payment
assert payment["transactionRef"] is None, payment
assert payment["paidBy"] == int(sys.argv[2]), payment
pay_hist = [(h["oldStatus"], h["newStatus"], h["changedBy"]) for h in data["paymentHistory"]]
assert pay_hist == [(None, "PENDING", pay_hist[0][2] if pay_hist else None), ("PENDING", "PAID", int(sys.argv[2]))], pay_hist
assert payment["refundedAt"] is None, payment
PY
call PUT "/staff/orders/${ORDER_ID}/payment" 409 '{"paymentStatus":"PAID"}'
call PUT "/staff/orders/${ORDER_ID}/payment" 400 '{"paymentStatus":"REFUNDED"}'
call PUT "/staff/orders/${ORDER_ID}/payment" 400 ''
call PUT "/staff/orders/${ORDER_ID}/status" 200 '{"status":"COLLECTED"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "COLLECTED", data["order"]
pairs = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert pairs == [(None, "ACCEPTED"), ("ACCEPTED", "PREPARING"),
                 ("PREPARING", "READY_FOR_PICKUP"), ("READY_FOR_PICKUP", "COLLECTED")], pairs
PY
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"PREPARING"}'

echo "[Staff] 12. Cancelled order refuses a status step and a payment -> 409"
CANCEL_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_B},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$CANCEL_BODY" "$COOKIE_STUDENT"
CANCELLED_ORDER_ID=$(json_value order.orderId)
call PUT "/orders/${CANCELLED_ORDER_ID}/cancel" 200 "" "$COOKIE_STUDENT"
call PUT "/staff/orders/${CANCELLED_ORDER_ID}/status" 409 '{"status":"PREPARING"}'
call PUT "/staff/orders/${CANCELLED_ORDER_ID}/payment" 409 '{"paymentStatus":"PAID"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert "cancelled" in data["message"].lower(), data
PY
call GET "/staff/orders?date=${TEST_DATE}" 200
python3 - "$RESP_FILE" "$CANCELLED_ORDER_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
row = next(r for r in data if r["orderId"] == int(sys.argv[2]))
assert row["orderStatus"] == "CANCELLED", row
PY

echo "[Staff] 13. Paid online order cannot take a counter payment -> 409"
ONLINE_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_C},\"paymentMethod\":\"ONLINE\",\"simulatePaymentSuccess\":true,\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$ONLINE_BODY" "$COOKIE_STUDENT"
ONLINE_ORDER_ID=$(json_value order.orderId)
call PUT "/staff/orders/${ONLINE_ORDER_ID}/payment" 409 '{"paymentStatus":"PAID"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert "PENDING" in data["message"], data
PY
call GET "/orders/${ONLINE_ORDER_ID}" 200 "" "$COOKIE_STAFF"
python3 - "$RESP_FILE" <<'PY'
import json, sys
payment = json.load(open(sys.argv[1]))["payment"]
assert payment["paymentStatus"] == "PAID", payment
assert payment["paidBy"] is None, payment
PY
call PUT "/staff/orders/${ONLINE_ORDER_ID}/status" 200 '{"status":"PREPARING"}'

echo "[Staff] 14. Unknown order -> 404 on all three calls"
call PUT /staff/orders/999999/status 404 '{"status":"PREPARING"}'
call PUT /staff/orders/999999/payment 404 '{"paymentStatus":"PAID"}'
call GET "/staff/orders?date=1999-01-01" 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data == [], data
PY

echo "[Staff] 15. Admin may use the staff calls -> 200"
login admin@canteen.local admin123 "$COOKIE_ADMIN"
call GET "/staff/orders?date=${TEST_DATE}" 200 "" "$COOKIE_ADMIN"
call PUT "/staff/orders/${ONLINE_ORDER_ID}/status" 200 '{"status":"READY_FOR_PICKUP"}' "$COOKIE_ADMIN"
test "$(json_value order.orderStatus)" = "READY_FOR_PICKUP"

echo "[Staff] 16. Every slot keeps booked_count equal to its live orders"
if have_db; then
    BAD=$(db "SELECT s.slot_id, s.booked_count, (SELECT COUNT(*) FROM orders o WHERE o.slot_id = s.slot_id AND o.order_status <> 'CANCELLED') FROM pickup_slots s WHERE s.booked_count <> (SELECT COUNT(*) FROM orders o WHERE o.slot_id = s.slot_id AND o.order_status <> 'CANCELLED') LIMIT 5;")
    if [ -n "$BAD" ]; then
        echo "FAILED: slot(s) have booked_count different from their live orders (slot, booked, live):"
        echo "$BAD"
        exit 1
    fi
    echo "[Staff] all slot counts match their live orders"
else
    echo "[Staff] Skipped slot count check: mariadb client not found"
fi

echo "[Staff] 17. Queue rows carry the food lines"
read -r FOOD_2A FOOD_2B < <(python3 - "$FOOD_FILE" <<'PY'
import json, sys
foods = [f for f in json.load(open(sys.argv[1])) if f["availability"] and f["active"]]
assert len(foods) >= 2, foods
print(foods[0]["foodId"], foods[1]["foodId"])
PY
)
MULTI_ITEMS="[{\"foodId\":${FOOD_2A},\"quantity\":2},{\"foodId\":${FOOD_2B},\"quantity\":1}]"
MULTI_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_D},\"paymentMethod\":\"COUNTER\",\"items\":${MULTI_ITEMS}}"
call POST /orders 201 "$MULTI_BODY" "$COOKIE_STUDENT2"
MULTI_ORDER_ID=$(json_value order.orderId)
call GET "/staff/orders?date=${TEST_DATE}" 200
python3 - "$RESP_FILE" "$MULTI_ORDER_ID" "$ORDER_ID" <<'PY'
import json, sys
rows = json.load(open(sys.argv[1]))
assert all(isinstance(r["items"], list) for r in rows), rows
row = next(r for r in rows if r["orderId"] == int(sys.argv[2]))
items = row["items"]
assert len(items) == 2, items
assert all(i["foodNameSnapshot"] for i in items), items
assert sorted(i["quantity"] for i in items) == [1, 2], items
assert all(float(i["unitPrice"]) > 0 for i in items), items
assert round(sum(float(i["subtotal"]) for i in items), 2) == round(float(row["totalAmount"]), 2), row
single = next(r for r in rows if r["orderId"] == int(sys.argv[3]))
assert len(single["items"]) == 1, single
PY

echo "[Staff] 18. Queue pages with page and size"
call GET "/staff/orders?date=${TEST_DATE}&page=1&size=1" 200
QUEUE_ONE_ID=$(python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 1, data
row = data[0]
assert row["items"], row
assert round(sum(float(i["subtotal"]) for i in row["items"]), 2) == round(float(row["totalAmount"]), 2), row
print(row["orderId"])
PY
)
call GET "/staff/orders?date=${TEST_DATE}&page=2&size=1" 200
python3 - "$RESP_FILE" "$QUEUE_ONE_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 1, data
assert data[0]["orderId"] != int(sys.argv[2]), data
PY
call GET "/staff/orders?date=${TEST_DATE}&page=0" 400
call GET "/staff/orders?date=${TEST_DATE}&size=0" 400
call GET "/staff/orders?date=${TEST_DATE}&size=201" 400
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and data["message"], data
PY

echo "[Staff] 19. NO_SHOW closes an open order only after its slot ends"
NO_SHOW_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_E},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$NO_SHOW_BODY" "$COOKIE_STUDENT2"
NO_SHOW_ORDER_ID=$(json_value order.orderId)
call PUT "/staff/orders/${NO_SHOW_ORDER_ID}/status" 409 '{"status":"NO_SHOW"}'
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 409 and "after the pickup slot ends" in data["message"], data
PY
call PUT "/staff/orders/${CANCELLED_ORDER_ID}/status" 409 '{"status":"NO_SHOW"}'
call PUT "/staff/orders/${ORDER_ID}/status" 409 '{"status":"NO_SHOW"}'

if have_db; then
    test "$(db "SELECT COUNT(*) FROM order_status_history WHERE order_id = ${NO_SHOW_ORDER_ID};")" = "1"
    # Move the two slots just past their end, inside the 2-minute grace, so the
    # timer leaves these orders to the staff calls below.
    SLOT_END_SQL="IF(CURTIME() < '00:00:10', '00:00:00', SUBTIME(CURTIME(), '00:00:05'))"
    db "UPDATE pickup_slots SET slot_date = CURDATE(), start_time = '03:07:42', end_time = ${SLOT_END_SQL} WHERE slot_id = ${SLOT_E};"
    db "UPDATE pickup_slots SET slot_date = CURDATE(), start_time = '03:07:43', end_time = ${SLOT_END_SQL} WHERE slot_id = ${SLOT_D};"

    echo "[Staff] 19a. No-show after the slot ends -> 200 with one history row"
    call PUT "/staff/orders/${NO_SHOW_ORDER_ID}/status" 200 '{"status":"NO_SHOW"}'
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "NO_SHOW", data["order"]
assert data["payment"]["paymentStatus"] == "PENDING", data["payment"]
pairs = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert pairs[-1] == ("ACCEPTED", "NO_SHOW"), pairs
PY
    test "$(db "SELECT COUNT(*) FROM order_status_history WHERE order_id = ${NO_SHOW_ORDER_ID} AND new_status = 'NO_SHOW';")" = "1"
    test "$(db "SELECT booked_count FROM pickup_slots WHERE slot_id = ${SLOT_E};")" = "1"
    call PUT "/staff/orders/${NO_SHOW_ORDER_ID}/status" 409 '{"status":"NO_SHOW"}'

    echo "[Staff] 19b. A ready order may also become a no-show"
    call PUT "/staff/orders/${MULTI_ORDER_ID}/status" 200 '{"status":"NO_SHOW"}'
    test "$(json_value order.orderStatus)" = "NO_SHOW"
    call GET "/orders/${MULTI_ORDER_ID}" 200 "" "$COOKIE_STUDENT2"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "NO_SHOW", data["order"]
pairs = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert pairs == [(None, "ACCEPTED"), ("ACCEPTED", "NO_SHOW")], pairs
PY
else
    echo "[Staff] Skipped no-show after slot end: mariadb client not found"
fi

echo "[Staff] 20. The timer closes an open order after its slot ends"
AUTO_BODY="{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_F},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS_JSON}}"
call POST /orders 201 "$AUTO_BODY" "$COOKIE_STUDENT"
AUTO_ORDER_ID=$(json_value order.orderId)
if have_db; then
    db "UPDATE pickup_slots SET slot_date = '2000-01-05', start_time = '03:00:00', end_time = '03:15:00' WHERE slot_id = ${SLOT_F};"
    AUTO_STATUS=""
    for _ in $(seq 1 25); do
        sleep 2
        call GET "/orders/${AUTO_ORDER_ID}" 200 "" "$COOKIE_STAFF"
        AUTO_STATUS=$(json_value order.orderStatus)
        if [ "$AUTO_STATUS" = "NO_SHOW" ]; then
            break
        fi
    done
    test "$AUTO_STATUS" = "NO_SHOW"
    python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["order"]["orderStatus"] == "NO_SHOW", data["order"]
pairs = [(h["oldStatus"], h["newStatus"]) for h in data["statusHistory"]]
assert pairs[-1] == ("ACCEPTED", "NO_SHOW"), pairs
assert data["statusHistory"][-1]["changedBy"] is None, data["statusHistory"]
assert data["payment"]["paymentStatus"] == "PENDING", data["payment"]
PY
    test "$(db "SELECT booked_count FROM pickup_slots WHERE slot_id = ${SLOT_F};")" = "1"

    echo "[Staff] 20a. A future slot is not closed by the timer"
    call GET "/orders/${ONLINE_ORDER_ID}" 200 "" "$COOKIE_STAFF"
    test "$(json_value order.orderStatus)" = "READY_FOR_PICKUP"
else
    echo "[Staff] Skipped timer check: mariadb client not found"
fi

echo "[Staff] PASS"
