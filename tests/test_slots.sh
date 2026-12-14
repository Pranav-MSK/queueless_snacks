#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL}/api"
COOKIE_JAR=$(mktemp)
RESP_FILE=$(mktemp)
FIRST_LIST=$(mktemp)
TODAY=$(date +%F)
PAST_DATE=$(date -d "yesterday" +%F)
FUTURE_DATE=$(date -d "+3 days" +%F)

# Direct database access, used to fill one slot and to clean up test slots.
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-smart_canteen}"
DB_USER="${DB_USER:-jdbcuser}"
DB_PASS="${DB_PASS:-jdbc_user}"

have_db() {
    command -v mariadb >/dev/null 2>&1
}

# Remove slots created for the two test dates. Slots that hold orders stay.
db_cleanup() {
    if ! have_db; then
        echo "[Slots] Skipped test data cleanup: mariadb client not found"
        return 0
    fi
    if ! mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" <<SQL
DELETE FROM pickup_slots
 WHERE slot_date IN ('${TODAY}', '${FUTURE_DATE}')
   AND slot_id NOT IN (SELECT slot_id FROM orders WHERE slot_id IS NOT NULL);
SQL
    then
        echo "[Slots] Skipped test data cleanup: cannot connect to ${DB_NAME} at ${DB_HOST}:${DB_PORT}"
        return 0
    fi
    echo "[Slots] Removed test slots for ${TODAY} and ${FUTURE_DATE}"
    return 0
}

cleanup() {
    rm -f "$COOKIE_JAR" "$RESP_FILE" "$FIRST_LIST"
    db_cleanup
}
trap cleanup EXIT

# call METHOD PATH EXPECTED_STATUS
call() {
    local method="$1" path="$2" expected="$3"
    local code
    code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X "$method" \
        -b "$COOKIE_JAR" -c "$COOKIE_JAR" "${API}${path}")
    if [ "$code" != "$expected" ]; then
        echo "FAILED: ${method} ${path} -> expected ${expected}, got ${code}"
        cat "$RESP_FILE"; echo ""
        exit 1
    fi
}

echo "[Slots] 1. Anonymous slot list -> 401 with error body"
call GET "/slots?date=${TODAY}" 401
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 401, data
assert data["error"] == "Unauthorized", data
assert data["message"], data
PY

echo "[Slots] 2. Student login -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
    -d '{"email":"student@canteen.local","password":"student123"}' -c "$COOKIE_JAR" "${API}/auth/login")
test "$code" = "200"

echo "[Slots] 3. Missing date -> 400"
call GET "/slots" 400
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data["status"] == 400 and data["error"] == "Bad Request", data
PY

echo "[Slots] 4. Malformed date -> 400"
call GET "/slots?date=not-a-date" 400

echo "[Slots] 5. Past date -> 200 with an empty list"
call GET "/slots?date=${PAST_DATE}" 200
python3 - "$RESP_FILE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert data == [], data
PY

echo "[Slots] 6. Future date -> 32 slots from 08:00 to 16:00"
call GET "/slots?date=${FUTURE_DATE}" 200
cp "$RESP_FILE" "$FIRST_LIST"
python3 - "$RESP_FILE" "$FUTURE_DATE" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
assert len(data) == 32, len(data)
assert data[0]["startTime"] == "08:00" and data[0]["endTime"] == "08:15", data[0]
assert data[-1]["startTime"] == "15:45" and data[-1]["endTime"] == "16:00", data[-1]
assert all(s["slotDate"] == sys.argv[2] for s in data), data[0]
assert all(s["maxCapacity"] == 20 for s in data), data[0]
assert all(s["bookedCount"] == 0 and s["remainingCapacity"] == 20 for s in data), data[0]
assert all(s["full"] is False for s in data), data[0]
starts = [s["startTime"] for s in data]
assert starts == sorted(starts), starts
PY

echo "[Slots] 7. Second call returns the same 32 slots, no duplicates"
call GET "/slots?date=${FUTURE_DATE}" 200
python3 - "$FIRST_LIST" "$RESP_FILE" <<'PY'
import json, sys
first = json.load(open(sys.argv[1]))
second = json.load(open(sys.argv[2]))
assert len(second) == 32, len(second)
assert [s["slotId"] for s in first] == [s["slotId"] for s in second], "slot ids changed"
assert len({s["slotId"] for s in second}) == 32, "duplicate slot ids"
PY

echo "[Slots] 8. Today omits past and too-soon slots"
call GET "/slots?date=${TODAY}" 200
python3 - "$RESP_FILE" <<'PY'
import datetime, json, sys
data = json.load(open(sys.argv[1]))
now = datetime.datetime.now()
earliest = now + datetime.timedelta(minutes=30)
day = now.date()
start = datetime.datetime.combine(day, datetime.time(8, 0))
close = datetime.datetime.combine(day, datetime.time(16, 0))
all_starts = []
while start < close:
    all_starts.append(start)
    start += datetime.timedelta(minutes=15)
assert all(s["slotDate"] == day.isoformat() for s in data), data
def to_dt(text):
    h, m = map(int, text.split(":"))
    return datetime.datetime.combine(day, datetime.time(h, m))
for s in data:
    assert to_dt(s["startTime"]) >= earliest - datetime.timedelta(minutes=1), s
returned = {s["startTime"] for s in data}
for missing in {t.strftime("%H:%M") for t in all_starts} - returned:
    assert to_dt(missing) < earliest + datetime.timedelta(minutes=1), missing
PY

echo "[Slots] 9. Full slot stays in the list with full=true"
if have_db; then
    SLOT_ID=$(python3 - "$FIRST_LIST" <<'PY'
import json, sys
print(json.load(open(sys.argv[1]))[0]["slotId"])
PY
)
    mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" \
        -e "UPDATE pickup_slots SET booked_count = max_capacity WHERE slot_id = ${SLOT_ID};"
    call GET "/slots?date=${FUTURE_DATE}" 200
    python3 - "$RESP_FILE" "$SLOT_ID" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
slot = next(s for s in data if s["slotId"] == int(sys.argv[2]))
assert slot["full"] is True, slot
assert slot["remainingCapacity"] == 0, slot
assert slot["bookedCount"] == slot["maxCapacity"] == 20, slot
PY
    mariadb -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" \
        -e "UPDATE pickup_slots SET booked_count = (SELECT COUNT(*) FROM orders o WHERE o.slot_id = ${SLOT_ID} AND o.order_status <> 'CANCELLED') WHERE slot_id = ${SLOT_ID};"
else
    echo "[Slots] Skipped full-slot check: mariadb client not found"
fi

echo "[Slots] 10. Staff may read slots -> 200"
code=$(curl -s -o "$RESP_FILE" -w "%{http_code}" -X POST -H "Content-Type: application/json" \
    -d '{"email":"staff@canteen.local","password":"staff123"}' -c "$COOKIE_JAR" "${API}/auth/login")
test "$code" = "200"
call GET "/slots?date=${FUTURE_DATE}" 200

echo "[Slots] PASS"
