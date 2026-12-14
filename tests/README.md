# Feature Test Scripts

Executable API feature tests using `curl` and `python3` assertions against a running Smart Canteen server.

## Usage

1. Start the application with the demo accounts (and ensure MariaDB is running). Most suites log in as the demo admin, staff and student:
   ```bash
   java -jar target/smart-canteen.jar --canteen.demo-data.enabled=true
   ```
2. Run all feature tests:
   ```bash
   ./tests/run_all.sh
   ```
   Or target a custom port/host:
   ```bash
   BASE_URL=http://localhost:8081 ./tests/run_all.sh
   ```
3. Run an individual feature script:
   ```bash
   ./tests/test_health.sh
   ./tests/test_auth.sh
   ```

## Suites
- `test_ui.sh` — The five pages and their assets load, the menu, slot and queue data load for the role that may see them, a student is refused the staff page, the ADMIN lists answer 401/403/200, and `orders.html` holds the self-refresh timer code with per-card sync (`syncOrders`) and the `Ready to collect` label
- `test_health.sh` — Application and MariaDB JDBC health endpoints (`/api/health`, `/api/health/db`)
- `test_auth.sh` — Registration, validation, duplicate email, BCrypt login, the session cookie flags, the login attempt limit and its reset, session `/me`, logout, seeded admin login, own password change with the current password (wrong current 401, missing 400, short new 400), this session stays open while a second session of the same account stops (401), and the old password then fails
- `test_admin_users.sh` — The account endpoints: 401 for anonymous and 403 for a student, staff account creation and its validation (missing name, bad email, short password, duplicate email), the account list with no password hash, a password change (short password 400, unknown id 404, admin target 403), and the login with the old password (401) and the new one (200), and an admin reset ends the staff account's open session (401)
- `test_menu.sh` — Public menu read APIs, the `?categoryId=` filter, ADMIN-only category and food writes, role checks (401/403), category deactivate/reactivate, and inactive-item filtering
- `test_report.sh` — The admin sales report: 401 for anonymous and 403 for a student and staff, bad dates and a range over 366 days give 400, five test orders across two days (collected online, collected at the counter, cancelled, still open, cancelled and refunded), by-day, by-slot and range totals that match, zero rows for empty days, and the `from`-only and no-date forms
- `test_slots.sh` — Slot list for one date (32 slots, 08:00–16:00), full slots shown with `full: true`, past/too-soon slots omitted, login required, 400 on a missing or bad date, and the shared error body
- `test_orders.sh` — Checkout rules (401/403, bad type, empty cart, bad quantity, unknown, unavailable and deactivated food), server-side total, item snapshots, order history and details, failed and successful online payment, cancellation and capacity release, staff/admin read, the last-seat race, the idempotency key (repeat and same-key race), a duplicate food id, a quantity above 20, a past slot, the 30-minute notice, the cancel cut-off inside 30 minutes of pickup (409), another student's order answers 404 for read and cancel, payment history rows, the refund on a cancelled PAID order, the 2-places-per-slot limit, the 2-live-orders-per-day limit (a cancel frees a place), a cart over 20 lines (400), request data over the limit (413), order history paging, and a balance check that every slot's `booked_count` equals its live orders
- `test_staff.sh` — Staff queue by date (default today, bad date 400, sorted by slot), 401 for anonymous and 403 for a student, the status steps and their history rows, refusal of a skip, a repeat, a change on a cancelled order, refusal of a collect while the payment is pending, counter payment `PENDING → PAID` with its `paidBy` staff id and payment history rows, refusal of a second payment and of a paid online order, 404 for an unknown order, ADMIN access, the food lines in each queue row, queue paging, the slot balance check, and the `NO_SHOW` step (refused before the slot ends, allowed after it, one history row, no money moved), and the timer that closes a missed pickup by itself (null `changedBy`) while a future slot stays open

`test_ui.sh` only reads. It makes no rows and needs no cleanup.

`test_menu.sh` adds a test category and food item to the database on each run. It uses unique names, so repeated runs do not conflict. When the run ends, it deletes its own test rows from the database. Cleanup needs the `mariadb` client and database access. It uses `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER` and `DB_PASS` (defaults: `127.0.0.1`, `3306`, `smart_canteen`, `jdbcuser`, `jdbc_user`). If the client or the database is not available, the test prints a message and skips cleanup.

`test_slots.sh` creates slots for today and for three days ahead. When the run ends, it deletes those slot rows. Slots that hold orders are kept. It uses the same `DB_*` variables as `test_menu.sh`, and skips the cleanup and the full-slot check if the `mariadb` client is missing.

`test_admin_users.sh` creates one staff account. When the run ends, it deletes that account by its email. It uses the same `DB_*` variables, and skips cleanup if the `mariadb` client is missing.

`test_report.sh` registers one test student and orders for two dates eight and nine days ahead. When the run ends, it deletes those orders, the unused slots for the two dates, and the student. It uses the same `DB_*` variables, and skips cleanup if the `mariadb` client is missing.

`test_staff.sh` registers one test student and places orders for a date six days ahead. When the run ends, it deletes the orders of its student (items, payments and history cascade), the unused slots for that date, and the student. It uses the same `DB_*` variables, and skips the database checks if the `mariadb` client is missing.

`test_orders.sh` registers five test students and orders for a date five days ahead. When the run ends, it deletes their orders (items, payments and history cascade), its extra food item, the unused slots for that date, and the five students. It uses the same `DB_*` variables. The race tests need the `mariadb` client and database access. Without them, the script prints a message and skips those checks.

## Unit tests

`mvn test` runs the unit tests in `src/test/java`. `SlotServiceNoticeTest` replaces the Clock bean with a fixed time, so it checks the 30-minute notice rule exactly: a slot 15 minutes away is left out, and a slot exactly 30 minutes away is kept.

## Clean up old menu test data

Earlier runs of `test_menu.sh` left deactivated test categories and food items in the database. Remove them with:

```bash
mariadb -h 127.0.0.1 -u jdbcuser -pjdbc_user smart_canteen <<'SQL'
DELETE f FROM food_items f
  JOIN categories c ON c.category_id = f.category_id
 WHERE c.category_name LIKE 'Test Category %'
    OR c.category_name LIKE 'Empty Category %';
DELETE FROM categories
 WHERE category_name LIKE 'Test Category %'
    OR category_name LIKE 'Empty Category %';
SQL
```

This deletes only rows that the menu tests created.
