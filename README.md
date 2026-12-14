# Smart Canteen Pre-Order System

A Java web application for campus canteen pre-orders built with **Spring Boot**, **JDBC**, **MariaDB**, **REST API** and plain **HTML/CSS/JS**.

## Prerequisites

- **JDK 17+** (compiled with Java 17 target)
- **Apache Maven 3.8+**
- **MariaDB 10.x / 11.x**

## Database Setup (MariaDB)

1. Ensure MariaDB is running and create the database and user (if not already present):
   ```sql
   CREATE DATABASE IF NOT EXISTS smart_canteen CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER IF NOT EXISTS 'jdbcuser'@'localhost' IDENTIFIED BY 'jdbc_user';
   GRANT ALL PRIVILEGES ON smart_canteen.* TO 'jdbcuser'@'localhost';
   FLUSH PRIVILEGES;
   ```
2. Import the schema and seed data:
   ```bash
   mariadb -h 127.0.0.1 -u jdbcuser -pjdbc_user smart_canteen < database/schema.sql
   ```
   If your database was created before `categories.is_active` existed, run once:
   ```sql
   ALTER TABLE categories ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
   ```
3. Optional environment overrides (defaults are in `src/main/resources/application.properties`):
   - `DB_URL` (default `jdbc:mariadb://127.0.0.1:3306/smart_canteen`)
   - `DB_USER` (default `jdbcuser`)
   - `DB_PASS` (default `jdbc_user`)

## Build & Run Locally

```bash
mvn clean package
java -jar target/smart-canteen.jar
```

Or run directly with Maven:

```bash
mvn spring-boot:run
```

## Verify Health Endpoints

- **App Health:** `GET http://localhost:8080/api/health`
- **Database JDBC Health:** `GET http://localhost:8080/api/health/db`
  ```json
  {
    "status": "UP",
    "database": "MariaDB",
    "categoryCount": 3,
    "timestamp": "..."
  }
  ```

## Web UI

The app serves plain HTML, CSS and JavaScript from `src/main/resources/static/`. Start the app and open `http://localhost:8080/`.

| Page | Who | What it does |
| --- | --- | --- |
| `index.html` | everyone | Log in or register a student account. A good login opens the page for the role |
| `menu.html` | STUDENT | Menu by category, cart, pickup date and slot, counter or online payment, place order |
| `orders.html` | STUDENT | Own orders, paging by 20, items, payment, status history, cancel. Refreshes the list every 15 seconds by itself, while the tab is open and visible |
| `staff.html` | STAFF, ADMIN | Queue for a date, the status steps, `NO_SHOW`, counter payment |
| `admin.html` | ADMIN | Create and edit categories and food items, availability toggle, category deactivate and activate, create staff accounts, set a staff password, sales report by day and slot |

- `app.js` holds the shared helpers: `api` (one fetch wrapper that shows the server message), the role guard, the nav bar and the money and time format.
- `styles.css` is the one stylesheet. No framework, no build step, no new dependency.
- Every page shows the server error text from the `{status, error, message}` body. A 401 sends the visitor to the login page and returns them to the page they asked for.
- The checkout screen sends one `idempotencyKey` per attempt and keeps it after a failure, so a retry cannot place a second order.
- `admin.html` reads the ADMIN lists `GET /api/admin/categories` and `GET /api/admin/foods`, because the public lists hide inactive rows and an admin must see them to activate them again.
- Static files are sent with `Cache-Control: no-cache, no-store`, so the browser never keeps a copy. The jar stamps every file with one fixed date, so a kept copy can look unchanged after the jar changes.

## Authentication & Accounts

Session-cookie authentication with BCrypt password hashing is enabled under `/api/auth`:

- `POST /api/auth/register` — Register a `STUDENT` account (`name`, `email`, `password`, optional `phone`)
- `POST /api/auth/login` — Login (`email`, `password`), sets `JSESSIONID` cookie
- `POST /api/auth/logout` — Invalidates current session
- `GET /api/auth/me` — Returns current logged-in user

Login rules:

- Five failed logins in a row for one email address lock that address for 15 minutes. The next try gives 429 with a `Too many failed login attempts. Try again in N minutes.` message, even with the right password
- A good login clears the counter for that address
- The counters live in memory. A server restart clears them, and a multi-server setup would need a shared store

Session cookie rules (`src/main/resources/application.properties`):

- `HttpOnly` is on, so page scripts cannot read the cookie
- `SameSite=Lax`, so other sites cannot send it on cross-site requests
- The idle timeout is 30 minutes. Each request restarts the timer, and an idle session gives 401
- The cookie has no `Max-Age`, so it goes away when the browser closes

### First admin

A new database has no accounts, and the app has no default password. Create the first admin once:

```bash
java -jar target/smart-canteen.jar \
  --canteen.bootstrap.admin.email=you@example.com \
  --canteen.bootstrap.admin.password='a-strong-password'
```

The app makes that `ADMIN` account only while the database has no admin. A later start with the same flags changes nothing. After you log in, change the password or make other staff accounts in `admin.html`. The settings are `canteen.bootstrap.admin.name`, `.email` and `.password` in `application.properties`. Keep the password out of the file and out of the commit.

### Demo accounts for local work

On a local machine or test database, start the app with this flag to seed the three demo accounts:

```bash
java -jar target/smart-canteen.jar --canteen.demo-data.enabled=true
```

| Role | Email | Password |
| --- | --- | --- |
| Admin | `admin@canteen.local` | `admin123` |
| Staff | `staff@canteen.local` | `staff123` |
| Student | `student@canteen.local` | `student123` |

The default is `false`, so a real deployment starts with no account that has a known password. The test suites use these demo accounts, so run them against a server started with the flag.

### Remove the demo accounts from a database

If a database still holds the demo rows, delete them. A demo row that placed orders cannot be deleted while the orders point to it. Delete its orders first, or keep the row.

```sql
SELECT user_id, email, role FROM users
 WHERE email IN ('admin@canteen.local', 'staff@canteen.local', 'student@canteen.local');

DELETE FROM users
 WHERE email IN ('admin@canteen.local', 'staff@canteen.local', 'student@canteen.local')
   AND user_id NOT IN (SELECT user_id FROM orders)
   AND user_id NOT IN (SELECT changed_by FROM order_status_history WHERE changed_by IS NOT NULL);
```

## Account APIs

ADMIN only. A staff or student session gives 403, and no session gives 401.

- `GET /api/admin/users` — Every account, with safe fields only: `userId`, `name`, `email`, `role`, `phone`, `createdAt`. The password hash is never sent
- `POST /api/admin/users` — Create one `STAFF` account (`name`, `email`, `password`, optional `phone`). Returns 201. A duplicate email gives 409, and a bad email or a password under 6 characters gives 400
- `PUT /api/admin/users/{id}/password` — Set a new password on a `STAFF` or `STUDENT` account (`password`, at least 6 characters). Returns the account. An unknown id gives 404. An `ADMIN` target gives 403

Any logged-in user can also change their own password:

- `PUT /api/auth/password` — Give the current password and the new one (`currentPassword`, `password`). A wrong current password gives 401, a missing one or a short new one gives 400. This session stays open; every other open session of the same account stops

Rules:

- The first admin comes from the bootstrap settings above. After that an admin makes the staff accounts. The API cannot make another admin
- A student creates an own account on the login page. Staff and admin accounts do not come from that page
- A password change raises `password_version` on the account. Every open session with the old version stops at once with 401. A user who changes their own password stays logged in on that one session
- The login attempt limit still applies. Five wrong passwords lock the address for 15 minutes

## Admin Report API

ADMIN only. A student or staff session gives 403, and no session gives 401.

- `GET /api/admin/report?from=YYYY-MM-DD&to=YYYY-MM-DD` — Sales report. One missing date means the other, and both missing means today. The range can be at most 366 days; a wider range, a bad date, or `from` after `to` gives 400

  ```json
  {
    "from": "2026-12-18", "to": "2026-12-18",
    "totals": { "orderCount": 3, "collectedCount": 2, "noShowCount": 0, "cancelledCount": 1, "openCount": 0, "paidAmount": 180.00, "pendingAmount": 0.00, "refundedAmount": 0.00, "onlinePaidAmount": 90.00, "counterPaidAmount": 90.00 },
    "byDay": [{ "date": "2026-12-18", "totals": { "orderCount": 3, "collectedCount": 2 } }],
    "bySlot": [{ "slotId": 412, "slotDate": "2026-12-18", "startTime": "08:00:00", "bookedCount": 2, "totals": { "orderCount": 2, "collectedCount": 2 } }]
  }
  ```

  Rules:

  - An order counts on its pickup day: the `slot_date` of its slot in `pickup_slots`, not on the day it was placed
  - `collectedCount`, `cancelledCount`, `noShowCount`, and `openCount` (`ACCEPTED`, `PREPARING`, `READY_FOR_PICKUP`) are the order statuses. The four counts sum to `orderCount`
  - `paidAmount` is the sum of the `PAID` payments. A PAID no-show counts here, because that money stayed. `paidAmount` is `onlinePaidAmount` plus `counterPaidAmount`
  - `pendingAmount` is the sum of `PENDING` payments on orders that are not `CANCELLED` or `NO_SHOW` — money that can still be taken at the counter. A cancelled order's payment is gone, so it does not count
  - `refundedAmount` is the sum of `REFUNDED` payments: paid orders that were cancelled
  - Every day in the range has a row in `byDay`, with zeros when the day has no orders. `bySlot` holds only slots that hold at least one order. `bookedCount` is the slot counter, so it counts every order except the cancelled ones
  - The query filters orders by order status, which the `idx_orders_status` index serves, and bounds the join by the slot date. So one report reads the orders of the days in the range only
  - `admin.html` shows the totals, paid online, paid at the counter and refunded, then the by-day and by-slot tables. It asks for today on load

## Menu APIs

Public (no login):
- `GET /api/categories` — List active categories
- `GET /api/foods` — List active food items in active categories; optional `?categoryId=`
- `GET /api/foods/{id}` — Food details; returns 404 for a deactivated item or a deactivated category

ADMIN only:
- `GET /api/admin/categories` — Every category, with `active`, so a deactivated category can be activated again
- `GET /api/admin/foods` — Every food item, the deactivated ones included
- `POST /api/admin/categories` — Create a category
- `PUT /api/admin/categories/{id}` — Edit a category
- `DELETE /api/admin/categories/{id}` — Deactivate a category (200, idempotent). Its food items stay in the database but are hidden from public APIs
- `PATCH /api/admin/categories/{id}/activate` — Reactivate a category
- `POST /api/admin/foods` — Create a food item (409 if the category is deactivated)
- `PUT /api/admin/foods/{id}` — Edit a food item
- `PATCH /api/admin/foods/{id}/availability?available=true|false` — Set availability
- `PATCH /api/admin/foods/{id}/deactivate` — Deactivate a food item

## Pickup Slot API

Logged in (any role):
- `GET /api/slots?date=YYYY-MM-DD` — Slots for one day, from 08:00 to 16:00 in 15-minute steps, 20 orders per slot
  - Past slots and slots that start in less than 30 minutes are left out
  - Full slots stay in the list, with `"full": true` and `"remainingCapacity": 0`; the booking is refused in checkout
  - A past date gives an empty list (200). A bad date gives 400. No login gives 401
  ```json
  {
    "slotId": 12,
    "slotDate": "2026-12-13",
    "startTime": "08:00",
    "endTime": "08:15",
    "maxCapacity": 20,
    "bookedCount": 20,
    "remainingCapacity": 0,
    "full": true
  }
  ```

## Order APIs

STUDENT only:
- `POST /api/orders` — Place one order. Returns 201 with the full order view. A repeated `idempotencyKey` returns the same order with 200
- `GET /api/orders/my` — Own order history, newest first. `?page=` (from 1) and `?size=` (1 to 100) select a page. Default page 1, size 20
- `GET /api/orders/{id}` — Own order details. STAFF and ADMIN may read any order
- `PUT /api/orders/{id}/cancel` — Cancel an own `ACCEPTED` order

`GET /api/orders/{id}` and the cancel call answer 404 for an order of another student, so a stranger cannot tell that the order id exists. Staff and admin still read any order

Checkout body:

```json
{
  "orderType": "SCHEDULED",
  "slotId": 412,
  "paymentMethod": "ONLINE",
  "simulatePaymentSuccess": true,
  "idempotencyKey": "d1f7c0a4-7e2b-4f39-9a55-6c1b2f8e0a11",
  "items": [{ "foodId": 1, "quantity": 2 }, { "foodId": 3, "quantity": 1 }]
}
```

Rules, all checked on the server:

- The server reads each price from the database and sets the total. Prices in the request are ignored
- `INSTANT` must use a pickup slot for today. `SCHEDULED` needs a slot that starts in at least 30 minutes. A past slot is refused
- A food item must be active, available, and in an active category
- Quantity is 1 to 20 per item, and one food id may appear only once
- One student may hold at most 2 live (not cancelled) orders in one slot. A third gives 409, and cancelling one frees a place for a new order
- One student may hold at most 2 live orders for one pickup day. Live means not `CANCELLED` and not `COLLECTED`; a `NO_SHOW` still counts as used. A third gives 409, and a cancel or a collect frees a place. The check runs inside the checkout transaction, under the slot lock
- A cart may hold at most 20 food lines. Line 21 gives 400
- One request body may carry at most 65536 bytes. More data gives 413 with the shared error body. The setting is `canteen.request.max-body-bytes` in `application.properties`
- The reply for a placed, cancelled or staff-changed order is built inside the same transaction, before the commit. A failed read then rolls the change back, so the client never sees an error for a change that was saved
- The slot place is reserved in the same transaction as the order, items, payment and first history row
- A full slot gives 409 `Pickup slot is full` and no order
- `COUNTER` starts with a `PENDING` payment. `ONLINE` with `simulatePaymentSuccess: true` starts `PAID` with a `SIM-...` reference
- `ONLINE` without a successful simulation gives 402 and nothing is saved
- `idempotencyKey` is optional and up to 64 characters. Make one value per checkout attempt and send the same value on a retry. The server stores one order per key and per student, so a double submit cannot place two orders. The unique index `uq_order_user_idem` enforces this, and a replay answers 200 with the first order
- Cancelling is allowed only while the order is `ACCEPTED`. It releases the slot place once and returns `CANCELLED`
- Cancelling an order whose payment is `PAID` marks that payment `REFUNDED` in the same transaction, and sets `refundedAt`. A `PENDING` counter payment stays `PENDING`, because no money was taken
- A student cannot cancel inside 30 minutes before pickup. The try gives 409. Staff can still act after that time

Order view (abbreviated):

```json
{
  "order": { "orderId": 7, "userId": 4, "slotId": 412, "orderType": "SCHEDULED", "totalAmount": 120.00, "orderStatus": "ACCEPTED" },
  "slot": { "slotId": 412, "slotDate": "2026-12-18", "startTime": "08:00", "endTime": "08:15", "maxCapacity": 20, "bookedCount": 1 },
  "items": [{ "foodId": 1, "foodNameSnapshot": "Veg Sandwich", "quantity": 2, "unitPrice": 45.00, "subtotal": 90.00 }],
  "payment": { "paymentMethod": "COUNTER", "paymentStatus": "PENDING", "amount": 120.00 },
  "statusHistory": [{ "oldStatus": null, "newStatus": "ACCEPTED", "changedBy": 4 }]
}
```

## Staff Order APIs

STAFF or ADMIN only. A STUDENT gets 403, and no login gets 401.

- `GET /api/staff/orders?date=YYYY-MM-DD` — Queue for one pickup date, sorted by slot start time, then by order id. A missing `date` means today. A bad date gives 400. Cancelled orders stay in the list, so staff can see them. `?page=` (from 1) and `?size=` (1 to 200) select a page. Default page 1, size 50. A page holds whole orders, so the food lines of the last order stay with it
- `PUT /api/staff/orders/{id}/status` — Move an order one step forward
- `PUT /api/staff/orders/{id}/payment` — Mark a `PENDING` counter payment `PAID`

Status body: `{ "status": "PREPARING" }`. Payment body: `{ "paymentStatus": "PAID" }`.

Rules:

- The only status steps are `ACCEPTED → PREPARING → READY_FOR_PICKUP → COLLECTED`. Any other step gives 409, including a repeat of the current status, a jump, and a change on a `CANCELLED` order
- `NO_SHOW` closes an order the student did not collect. The order must be `ACCEPTED`, `PREPARING` or `READY_FOR_PICKUP`, and the pickup slot must have ended. A try before the slot ends gives 409, so a missed pickup cannot be marked early. A closed or cancelled order gives 409
- A no-show keeps the slot place, so `booked_count` does not change. No money moves: a `PENDING` counter payment stays `PENDING`, and a `PAID` payment stays `PAID`. Refund a paid no-show by hand if your canteen policy needs it
- Each no-show writes one history row, for example `READY_FOR_PICKUP → NO_SHOW`, with the staff user id
- A timer also closes missed pickups. Every 15 seconds, a pass takes the open orders whose slot ended more than 2 minutes ago and sets them `NO_SHOW`. The grace lets staff still use the step by hand right after the slot ends. This row has a null `changedBy`, because no person made the change. A failed pass is logged and the app keeps running. The timer settings are `canteen.no-show.interval-ms` and `canteen.no-show.initial-delay-ms` in `application.properties`
- Each status step writes one history row with the old status, the new status and the staff user id. The row lock on the order stops two clicks from writing two rows
- `COLLECTED` gives 409 while the payment is not `PAID`, so no food leaves the counter unpaid. The check runs under the same order row lock, so a payment change cannot slip in between. Take the payment first, then collect
- Only `PENDING → PAID` is allowed for a payment. A paid or refunded payment gives 409, and a cancelled order gives 409. Only `PAID` is accepted in the body; any other value gives 400
- A counter payment records `paidBy` (the staff user id) and `paymentDate`. An online payment has a null `paidBy`. Only a refund sets `refundedAt`, so a wrong cash entry can be traced to a person and a time
- Every payment change writes one row to `payment_history` and never changes an old row: the first row at placement, then `PENDING → PAID` at the counter and `PAID → REFUNDED` on a paid cancel. The order reply carries `paymentHistory`. The `payments` row still holds the current value
- A queue row holds the order, the student name, the slot date and times, the payment method and status, and the food lines. One query builds the whole queue, so staff need no second call per order

Queue row:

```json
{
  "orderId": 7,
  "userId": 4,
  "studentName": "Asha Rao",
  "slotId": 412,
  "slotDate": "2026-12-18",
  "startTime": "08:00",
  "endTime": "08:15",
  "orderType": "SCHEDULED",
  "totalAmount": 120.00,
  "orderStatus": "ACCEPTED",
  "paymentMethod": "COUNTER",
  "paymentStatus": "PENDING",
  "items": [
    { "foodId": 3, "foodNameSnapshot": "Paneer Wrap", "quantity": 2, "unitPrice": 60.00, "subtotal": 120.00 }
  ]
}
```

The `items` list keeps the food name and price at the time of the order, as the order detail does. `foodId` lets staff match the line to the live menu.

## Error Format

Every error uses one body:

```json
{ "status": 400, "error": "Bad Request", "message": "Missing required parameter: date" }
```


---
> Made as a College Mini Project in Java using JDBC and Web Services.

