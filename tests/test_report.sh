#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
RUN_ID="$(date +%s)_$$"
TEST_DATE=$(date -d "+8 days" +%F)
DAY2_DATE=$(date -d "+9 days" +%F)
EMAIL="report_test_${RUN_ID}@canteen.local"
EMAIL2="report_test2_${RUN_ID}@canteen.local"
RESP_FILE=$(mktemp)
SLOT_FILE=$(mktemp)
COOKIE_STUDENT=$(mktemp)
COOKIE_STAFF=$(mktemp)
COOKIE_ADMIN=$(mktemp)
COOKIE_STUDENT2=$(mktemp)

DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

have_db() {
    command -v mariadb >/dev/null 2>&1
}

db_cleanup() {
    if ! have_db; then
        echo "[Report] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE o FROM orders o
  JOIN users u ON u.user_id = o.user_id
 WHERE u.email IN ('${EMAIL}', '${EMAIL2}');
UPDATE pickup_slots
   SET booked_count = (SELECT COUNT(*) FROM orders o
                        WHERE o.slot_id = pickup_slots.slot_id
                          AND o.order_status <> 'CANCELLED')
 WHERE slot_date IN ('${TEST_DATE}', '${DAY2_DATE}');
DELETE FROM pickup_slots
 WHERE slot_date IN ('${TEST_DATE}', '${DAY2_DATE}')
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
DELETE FROM users WHERE email IN ('${EMAIL}', '${EMAIL2}');
SQL
    then
        echo "[Report] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Report] Removed test orders, slots and user for run ${RUN_ID}"
    return 0
}

cleanup() {
    rm -f "$RESP_FILE" "$SLOT_FILE" "$COOKIE_STUDENT" "$COOKIE_STAFF" "$COOKIE_ADMIN" "$COOKIE_STUDENT2"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED [JSON_BODY] [COOKIE_JAR]
call() {
    local method="$1" path="$2" expected="$3" body="${4:-}" jar="${5:-$COOKIE_STUDENT}"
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

echo "[Report] 1. Anonymous report -> 401"
call GET "/admin/report?from=${TEST_DATE}&to=${TEST_DATE}" 401

echo "[Report] 2. Student and staff report -> 403"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
    -d "{\"name\":\"Report Test\",\"email\":\"${EMAIL}\",\"password\":\"secret123\"}" "${API}/auth/register")
test "$code" = "201"
login "$EMAIL" secret123 "$COOKIE_STUDENT"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
    -d "{\"name\":\"Report Test 2\",\"email\":\"${EMAIL2}\",\"password\":\"secret123\"}" "${API}/auth/register")
test "$code" = "201"
login "$EMAIL2" secret123 "$COOKIE_STUDENT2"
call GET "/admin/report?from=${TEST_DATE}&to=${TEST_DATE}" 403 "" "$COOKIE_STUDENT"
login staff@canteen.local staff123 "$COOKIE_STAFF"
call GET "/admin/report?from=${TEST_DATE}&to=${TEST_DATE}" 403 "" "$COOKIE_STAFF"

echo "[Report] 3. Admin login -> 200"
login admin@canteen.local admin123 "$COOKIE_ADMIN"

echo "[Report] 4. Bad dates -> 400"
call GET "/admin/report?from=bad&to=${TEST_DATE}" 400 "" "$COOKIE_ADMIN"
call GET "/admin/report?from=${TEST_DATE}&to=${DAY2_DATE}" 200 "" "$COOKIE_ADMIN"
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
# no orders on these days yet: every day shows, with zero counts
assert data["from"] < data["to"] and len(data["byDay"]) == 2, data
assert all(day["totals"]["orderCount"] == 0 for day in data["byDay"]), data
assert data["totals"]["paidAmount"] == 0, data
PY
call GET "/admin/report?from=${DAY2_DATE}&to=${TEST_DATE}" 400 "" "$COOKIE_ADMIN"
call GET "/admin/report?from=2020-01-01&to=$(date -d "2022-01-01" +%F)" 400 "" "$COOKIE_ADMIN"

echo "[Report] 5. Make four orders in two slots on two days"
curl -s -b "$COOKIE_STUDENT" -c "$COOKIE_STUDENT" "${API}/slots?date=${TEST_DATE}" -o "$SLOT_FILE"
read -r SLOT_A SLOT_B < <(python3 - "$SLOT_FILE" <<'PY'
import json, sys
slots = json.load(open(sys.argv[1]))
assert len(slots) >= 2, slots
print(slots[0]["slotId"], slots[1]["slotId"])
PY
)
curl -s -b "$COOKIE_STUDENT" -c "$COOKIE_STUDENT" "${API}/slots?date=${DAY2_DATE}" -o "$SLOT_FILE"
read -r SLOT_C SLOT_D < <(python3 - "$SLOT_FILE" <<'PY'
import json, sys
slots = json.load(open(sys.argv[1]))
print(slots[0]["slotId"], slots[1]["slotId"])
PY
)
FOOD_ID=$(curl -s "${API}/foods" | python3 -c 'import json,sys; print(next(f["foodId"] for f in json.load(sys.stdin) if f["availability"] and f["active"]))')
ITEMS="[{\"foodId\":${FOOD_ID},\"quantity\":1}]"

call POST /orders 201 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_A},\"paymentMethod\":\"ONLINE\",\"simulatePaymentSuccess\":true,\"items\":${ITEMS}}" "$COOKIE_STUDENT"
ONLINE_ID=$(json_value order.orderId)
ONLINE_TOTAL=$(json_value order.totalAmount)
call POST /orders 201 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_A},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS}}" "$COOKIE_STUDENT"
COUNTER_ID=$(json_value order.orderId)
call POST /orders 201 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_B},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS}}" "$COOKIE_STUDENT2"
CANCEL_ID=$(json_value order.orderId)
call POST /orders 201 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_C},\"paymentMethod\":\"COUNTER\",\"items\":${ITEMS}}" "$COOKIE_STUDENT"
OPEN_ID=$(json_value order.orderId)
call POST /orders 201 "{\"orderType\":\"SCHEDULED\",\"slotId\":${SLOT_D},\"paymentMethod\":\"ONLINE\",\"simulatePaymentSuccess\":true,\"items\":${ITEMS}}" "$COOKIE_STUDENT"
REFUND_ID=$(json_value order.orderId)
REFUND_TOTAL=$(json_value order.totalAmount)

echo "[Report] 6. Collect the online order, pay the counter order, then collect it"
call PUT "/staff/orders/${ONLINE_ID}/status" 200 '{"status":"PREPARING"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${ONLINE_ID}/status" 200 '{"status":"READY_FOR_PICKUP"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${ONLINE_ID}/status" 200 '{"status":"COLLECTED"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${COUNTER_ID}/payment" 200 '{"paymentStatus":"PAID"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${COUNTER_ID}/status" 200 '{"status":"PREPARING"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${COUNTER_ID}/status" 200 '{"status":"READY_FOR_PICKUP"}' "$COOKIE_STAFF"
call PUT "/staff/orders/${COUNTER_ID}/status" 200 '{"status":"COLLECTED"}' "$COOKIE_STAFF"

echo "[Report] 7. Cancel the third order; keep the day-2 counter order open; refund the day-2 online order"
call PUT "/orders/${CANCEL_ID}/cancel" 200 "" "$COOKIE_STUDENT2"
call PUT "/orders/${REFUND_ID}/cancel" 200 "" "$COOKIE_STUDENT"

echo "[Report] 8. Day totals, slot totals and the range total match the five orders"
call GET "/admin/report?from=${TEST_DATE}&to=${DAY2_DATE}" 200 "" "$COOKIE_ADMIN"
python3 - "$RESP_FILE" "$TEST_DATE" "$DAY2_DATE" "$SLOT_A" "$SLOT_B" "$SLOT_C" "$SLOT_D" \
        "$ONLINE_TOTAL" "$REFUND_TOTAL" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
day1, day2 = sys.argv[2], sys.argv[3]
slot_a, slot_b, slot_c, slot_d = (int(x) for x in sys.argv[4:8])
online, refund = float(sys.argv[8]), float(sys.argv[9])
def money(value): return round(float(value), 2)
assert [row["date"] for row in data["byDay"]] == [day1, day2], data["byDay"]
d1 = data["byDay"][0]["totals"]
d2 = data["byDay"][1]["totals"]
# day 1: online collected, counter collected, one cancelled pending order
assert d1["orderCount"] == 3 and d1["collectedCount"] == 2 and d1["cancelledCount"] == 1, d1
assert d1["noShowCount"] == 0 and d1["openCount"] == 0, d1
assert money(d1["paidAmount"]) == money(2 * online), d1
assert money(d1["pendingAmount"]) == 0 and money(d1["refundedAmount"]) == 0, d1
assert money(d1["onlinePaidAmount"]) == money(d1["counterPaidAmount"]) == money(online), d1
# day 2: one open counter order, one cancelled paid order
assert d2["orderCount"] == 2 and d2["openCount"] == 1 and d2["cancelledCount"] == 1, d2
assert money(d2["pendingAmount"]) == money(online), d2
assert money(d2["paidAmount"]) == 0 and money(d2["refundedAmount"]) == money(refund), d2
# slot rows
slots = {row["slotId"]: row for row in data["bySlot"]}
for row in (slots[slot_a], slots[slot_b], slots[slot_c], slots[slot_d]):
    assert row["maxCapacity"] == 20, row
assert slots[slot_a]["bookedCount"] == 2 and slots[slot_a]["totals"]["orderCount"] == 2, slots[slot_a]
assert slots[slot_a]["totals"]["collectedCount"] == 2, slots[slot_a]
assert slots[slot_b]["bookedCount"] == 0 and slots[slot_b]["totals"]["cancelledCount"] == 1, slots[slot_b]
assert slots[slot_c]["totals"]["openCount"] == 1, slots[slot_c]
assert slots[slot_d]["totals"]["refundedAmount"] == refund and slots[slot_d]["bookedCount"] == 0, slots[slot_d]
# range totals are the sum of the days
t = data["totals"]
assert t["orderCount"] == 5 and t["collectedCount"] == 2 and t["cancelledCount"] == 2 and t["openCount"] == 1, t
assert money(t["paidAmount"]) == money(2 * online) and money(t["refundedAmount"]) == money(refund), t
assert money(t["pendingAmount"]) == money(online), t
assert money(t["paidAmount"]) == money(t["onlinePaidAmount"]) + money(t["counterPaidAmount"]), t
assert data["from"] == day1 and data["to"] == day2, data
PY

echo "[Report] 9. One day only, and no dates at all (today)"
call GET "/admin/report?from=${TEST_DATE}" 200 "" "$COOKIE_ADMIN"
python3 - "$RESP_FILE" "$TEST_DATE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["from"] == data["to"] == sys.argv[2] and len(data["byDay"]) == 1, data
assert data["totals"]["orderCount"] == 3, data["totals"]
PY
call GET /admin/report 200 "" "$COOKIE_ADMIN"
python3 - "$RESP_FILE" <<'PY'
import json, sys, datetime
data = json.load(open(sys.argv[1]))
assert data["from"] == data["to"] == datetime.date.today().isoformat(), data
assert len(data["byDay"]) == 1, data
PY

echo "[Report] 10. The five orders are still there after the report"
call GET "/orders/${ONLINE_ID}" 200 "" "$COOKIE_ADMIN"
test "$(json_value order.orderStatus)" = "COLLECTED"
call GET "/orders/${OPEN_ID}" 200 "" "$COOKIE_ADMIN"
test "$(json_value order.orderStatus)" = "ACCEPTED"

echo "[Report] PASS"
