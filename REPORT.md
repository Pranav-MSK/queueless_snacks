# Report: Smart Canteen Pre-Order System

## 1. What the project is

Smart Canteen is a web app for one campus canteen.
A student can see the menu, choose food, choose a pickup time, and place an order.
This saves the student from waiting in a long queue at the counter.

The app has three roles:

- `STUDENT` — sees the menu, places orders, sees own orders, cancels own order.
- `STAFF` — sees the daily queue, prepares orders, marks orders ready, marks orders collected, and confirms counter payment.
- `ADMIN` — manages categories and food items, creates staff accounts, resets staff passwords, and sees the sales report.

The student can pay in two ways:

- At the counter. The payment starts as `PENDING`. Staff later marks it `PAID`.
- Online. The app only simulates online payment. No real payment gateway is used. This was a course rule, not a missing feature.

On a successful login, the app sends each role to its own page:

- Student to `menu.html`
- Staff to `staff.html`
- Admin to `admin.html`

## 2. How the project was built

The work followed the phases in `PROJECT_SPECIFICATION.md`.
Each phase was built, tested, and committed before the next phase started.

| Phase | What was built |
| --- | --- |
| 1 — Project setup | Maven project, Spring Boot app, health check |
| 2 — Database | MariaDB tables, seed menu data, connection pool |
| 3 — Models and DAO | Domain classes and JDBC data classes |
| 4 — Login and roles | Register, login, logout, BCrypt passwords, session login |
| 5 — Menu and admin | Public menu lists, admin category and food management |
| 6 — Pickup slots | 08:00 to 16:00 slots in 15-minute steps |
| 7 — Checkout and orders | Place order, price check on the server, cancel order |
| 8 — Staff queue | Queue by date, status steps, counter payment |
| 9 — Web pages | Five plain HTML pages with shared JavaScript |

After Phase 9, we added small fixes in separate commits. Examples:

- Limit failed logins. Five wrong passwords lock the email for 15 minutes.
- Harden the session cookie. `HttpOnly`, `SameSite=Lax`, 30-minute idle timeout.
- Page the order list and the staff queue.
- Record who took the cash payment and when a refund happened.
- Close a missed pickup with `NO_SHOW` after the slot ends.
- Add a sales report for the admin.
- Turn off demo accounts by default. The first admin is now created from settings.
- Limit one student to 2 live orders per day and 2 places per slot.
- Limit the cart to 20 lines and the request body to 65536 bytes.
- Hide other students' orders. The app now answers 404, not 403.
- Stop cancel within 30 minutes of pickup.
- Let a user change their own password. Other open sessions then stop.
- Keep the full payment history, not only the current payment state.
- Split the admin page into tabs: Menu, Staff, Report, My account. The user does not need to scroll up and down.

Each change was checked with a build and with the test scripts in `tests/`.
The project has 9 test scripts. All 9 pass at the time of this report.

## 3. Architecture

The app uses a layered design. Each layer has one job.

```text
Browser (HTML / CSS / JavaScript)
        |
        |  JSON over HTTP, session cookie
        v
Resource layer  (REST controllers in resource/)
        |
        v
Service layer   (business rules in service/)
        |
        v
DAO layer       (SQL only in dao/)
        |
        v
MariaDB         (tables in database/schema.sql)
```

### 3.1 Frontend layer

The frontend is plain HTML, CSS, and JavaScript.
There is no framework and no build step.

Files:

- `index.html` — login and register
- `menu.html` — menu, cart, slot choice, payment choice, place order
- `orders.html` — student's own orders, cancel, password change
- `staff.html` — staff queue for one date
- `admin.html` — menu management, staff accounts, report, own password
- `app.js` — shared helpers for all pages
- `styles.css` — the one stylesheet

`app.js` gives every page the same tools:

- `api()` — one function to call the server. It shows the server error message.
- `guard()` — checks login and role. A visitor without login goes to the login page.
- `HOME` — the home page for each role.
- `fmtTime()` — shows `09:45:00` as `09:45`.
- `money()`, `esc()`, `today()`, `newKey()` — small shared helpers.

### 3.2 Resource layer

This layer takes HTTP requests and returns JSON.
It does not contain business rules and it does not contain SQL.

Files:

- `AuthResource` — `/api/auth/...`
- `MenuResource` — public menu lists
- `AdminMenuResource` — admin category and food APIs
- `SlotResource` — `/api/slots`
- `OrderResource` — student order APIs
- `StaffOrderResource` — staff queue and status APIs
- `AdminUserResource` — admin staff account APIs
- `AdminReportResource` — `/api/admin/report`
- `HealthResource` — `/api/health` and `/api/health/db`
- `GlobalExceptionHandler` — one error format for all failures

Every error uses one format:

```json
{ "status": 409, "error": "Conflict", "message": "The selected pickup slot is full." }
```

### 3.3 Service layer

This layer holds the business rules.
It checks input, calls DAOs, and controls transactions.

Main files:

- `AuthService` — register, login, password rules
- `MenuService` — category and food rules
- `SlotService` — slot times, 30-minute notice rule
- `OrderService` — the largest service. Checkout, cancel, staff status, payment, `NO_SHOW`
- `ReportService` — sales report totals
- `NoShowScheduler` — a timer that closes missed pickups

### 3.4 DAO layer

DAO means Data Access Object.
Each DAO class works with one table.
All SQL is in this layer. No other layer writes SQL.

Files:

- `UserDao`, `CategoryDao`, `FoodItemDao`, `PickupSlotDao`
- `OrderDao`, `OrderItemDao`, `PaymentDao`
- `OrderStatusHistoryDao`, `PaymentHistoryDao`

All SQL uses `PreparedStatement`.
The app never builds SQL from user text.
This stops SQL injection.

### 3.5 Model and DTO classes

`model/` holds domain classes, one per table, plus enums:
`Role`, `OrderStatus`, `PaymentStatus`, `PaymentMethod`, `OrderType`.

`dto/` holds request and response classes for the API.
Request classes carry only what the client sends.
Response classes carry only what the client may see.

This split matters for safety.
For example, the user response never carries `passwordHash`.
The server also ignores any price in the request.
It reads the real price from the database.

### 3.6 Utility and config classes

- `DbConnectionUtil` — gives connections from the connection pool.
- `SessionAuthHelper` — reads the logged-in user from the session and checks the role.
- `LoginAttemptLimiter` — counts failed logins per email.
- `AdminBootstrap` — creates the first admin if no admin exists.
- `DemoDataInitializer` — creates demo accounts only when the demo flag is on.
- `ApiException` — carries an HTTP status and a safe message.
- `RequestSizeFilter` — rejects a request body over 65536 bytes.
- `TimeConfig` — one `Clock` bean. All time checks use this clock.

## 4. Database design

The database is MariaDB with the InnoDB engine.
The full schema is in `database/schema.sql`.
There are 9 tables:

| Table | Holds |
| --- | --- |
| `users` | Accounts, role, BCrypt password hash, `password_version` |
| `categories` | Menu categories |
| `food_items` | Food name, price, availability flag |
| `pickup_slots` | One row per time slot, with `booked_count` |
| `orders` | One row per order, with status and total |
| `order_items` | Food lines of an order, with name and price snapshots |
| `payments` | Current payment state of an order |
| `payment_history` | Every payment state change, with who made it |
| `order_status_history` | Every order status change, with who made it |

Key design points:

- Foreign keys link orders to users, slots, and payments.
  The database refuses a row with a false link.
- `users.email` is unique. `pickup_slots(slot_date, start_time)` is unique.
- `order_items` stores `food_name_snapshot` and `unit_price`.
  So an old order still shows the correct name and price after the admin edits the menu.
- Food items are never deleted when orders use them.
  The admin deactivates a food item instead. History stays correct.
- Indexes cover the normal searches: orders by user, by slot, and by status.

## 5. Main business rules

All rules are checked on the server. The browser checks are only for user comfort.

- Slots run from 08:00 to 16:00, in 15-minute steps. Each slot holds 20 orders.
- A slot must start at least 30 minutes from now.
- A full slot stays in the slot list, with `full: true`.
  The booking is refused at checkout with 409.
- One student holds at most 2 places in one slot.
- One student holds at most 2 live orders for one pickup day.
  Live means not cancelled and not collected.
- Quantity is 1 to 20 per food line. The cart holds at most 20 lines.
- An `INSTANT` order must use a slot for today.
  A `SCHEDULED` order may use a future date.
- Order status steps are fixed:
  `ACCEPTED -> PREPARING -> READY_FOR_PICKUP -> COLLECTED`.
- `COLLECTED` needs a `PAID` payment.
- A student cancels only an own `ACCEPTED` order.
  Cancel is not allowed within 30 minutes of pickup.
- Cancel of a paid order gives a refund. The payment becomes `REFUNDED`.
- If staff does not collect an open order by slot end plus 2 minutes,
  a timer marks it `NO_SHOW`. A paid no-show keeps the money. No money moves.
- The sales report counts an order on its pickup day, not on the day it was placed.

## 6. Why certain choices were made

### 6.1 Spring Boot, not Jersey WAR

The first proposal named Jersey, JAX-RS, a WAR file, and MySQL.
The project as given already used Spring Boot with embedded Tomcat.
We kept Spring Boot.

Reason: one executable JAR runs with one command, `java -jar`.
No separate server setup is needed for a course demo.

### 6.2 Plain JDBC, no Hibernate and no JPA

This is the most important technical choice for the course.

Reason 1: The course teaches JDBC and SQL.
With plain JDBC we write the SQL ourselves and see every query.

Reason 2: Transactions stay visible.
Order creation must save the order, the items, the payment, the history,
and the slot counter in one transaction.
With JDBC we call `commit()` and `rollback()` ourselves.
A failure rolls back all rows. No half order can remain.

Reason 3: No hidden code.
An ORM writes SQL for us.
For a small course project, direct SQL is simpler to explain and to mark.

The slot counter is protected in two ways:

1. The slot row is locked inside the transaction.
2. The update is conditional:
   `UPDATE pickup_slots SET booked_count = booked_count + 1 WHERE slot_id = ? AND booked_count < max_capacity`.

If no row is updated, the slot is full.
Two students cannot take the last place at the same time.
A test checks this race: two checkouts compete for the last place.
Exactly one order is accepted. The other gets 409.

### 6.3 Session login, not JWT

Reason: The browser pages are served by the same app.
A session cookie with `HttpOnly` and `SameSite=Lax` is simple and safe enough here.
Page scripts cannot read an `HttpOnly` cookie.

We added two extra protections:

- After 5 failed logins for one email, that email is locked for 15 minutes (429).
- `users.password_version` rises on each password change.
  Every session stores the version at login and checks it on each request.
  So a password change stops all other open sessions of that account.
  The session that changed the password stays open.

The login counter lives in memory.
This is fine for one server in a course demo.
A multi-server setup would need a shared store.

### 6.4 BCrypt only from Spring Security

Passwords are stored only as BCrypt hashes.
We use only `spring-security-crypto` for the hash function.
We do not use the full Spring Security filter chain.

Reason: The course rule says no unnecessary framework.
Session login plus role checks in `SessionAuthHelper` meet the need with less code.

### 6.5 One `Clock` bean for time

All "now" checks use one Spring `Clock` bean.

Reason: Tests can fix the clock.
So a test for "slot too soon" gives the same result at any time of day.
Without this, tests would pass in the morning and fail at night.

### 6.6 Idempotency key for checkout

The browser sends one `idempotencyKey` per checkout attempt.

Reason: A network retry or a double-click must not place two orders.
If the same key comes again, the server returns the same order with 200.
The key is unique per user in the database.

### 6.7 404 for another student's order

For an order of another student, the app answers 404 "Order not found".

Reason: A 403 would tell a stranger that the order id exists.
404 hides this fact. Staff and admin can still read any order.

### 6.8 Full payment history table

At first, `payments` held only the current payment state.
We added `payment_history` later.

Reason: The canteen must be able to answer "who took the cash, and when was the refund?"
One row is written at placement, one at counter payment, one at refund.
Each row records the old state, the new state, the user, and the time.
The current state stays in `payments` for fast reads.

### 6.9 Plain HTML frontend, no framework

Reason: The specification asks for HTML, CSS, and JavaScript.
A framework would need a build step and would hide the plain HTTP and JSON work.
The course goal is to show REST APIs, not a frontend framework.

One lesson came from a real bug during development.
The JAR stamps every file with one fixed date (1980-02-01).
A browser copy could look "unchanged" and stay stale forever.
So static files now use `Cache-Control: no-cache, no-store`.
The browser always asks the server for the current file.

### 6.10 Bash and curl tests, not Java tests only

The tests in `tests/` are Bash scripts with `curl` and Python checks.

Reason: They test the real HTTP API, the real database, and the real login cookie,
exactly as the browser uses them.
They also test the race condition with two real requests.
This matches the course need: a demo can run `./tests/run_all.sh` and show all results.

## 7. Security summary

- Passwords: BCrypt hash only. Hashes are never sent in API replies.
- SQL: `PreparedStatement` only. No SQL from user text.
- Login: role check on the server for every protected API.
  No session gives 401. Wrong role gives 403. Another student's order gives 404.
- Prices: read from the database on the server. Client prices are ignored.
- Cookie: `HttpOnly`, `SameSite=Lax`, 30-minute idle timeout, no `Max-Age`.
- Login limit: 5 failures lock the email for 15 minutes.
- Request size: bodies over 65536 bytes get 413.
- Errors: one safe message format. No stack traces and no database errors to the user.
- Demo accounts: off by default. The first admin comes from bootstrap settings,
  only while no admin exists. A later start never overwrites the admin password.

## 8. How to run and test

```bash
# Start MariaDB, then import the schema once
mariadb -h 127.0.0.1 -u jdbcuser -pjdbc_user smart_canteen < database/schema.sql

# Build
mvn -DskipTests clean package

# Run with demo accounts (student / staff / admin at canteen.local)
java -jar target/smart-canteen.jar --canteen.demo-data.enabled=true

# Or, for day-to-day work
mvn spring-boot:run -Dspring-boot.run.arguments=--canteen.demo-data.enabled=true

# Open http://127.0.0.1:8080/
# Run all tests (needs a running server with the demo flag)
BASE_URL=http://127.0.0.1:8080 ./tests/run_all.sh
```

## 9. Known limits

These limits are known and accepted for a course project:

- One canteen, one menu, one pickup counter.
- Online payment is simulated. No real gateway.
- The login limiter is in memory. It works on one server only.
- The API cannot create a second admin. The first admin comes from bootstrap settings.
- The cart is kept in the page only. A page reload clears the cart.
- The app always uses the real clock. There is no fake working-day mode.
  So at night, only tomorrow's slots can be booked.
- There is no veg or allergen label on food items yet.
- There is no report download yet. The admin sees the report on the page.

## 10. What the project shows for the course

- Java 17 and Maven.
- Spring Boot REST APIs with JSON.
- Direct JDBC with `PreparedStatement` and a connection pool.
- SQL schema design: primary keys, foreign keys, unique keys, and indexes.
- Transactions: commit and rollback for order creation and cancellation.
- Concurrency: slot lock and conditional update stop overbooking.
- Session authentication, BCrypt hashing, and role-based authorization.
- Server-side validation of all business rules.
- A plain HTML/CSS/JavaScript frontend that uses the APIs.
- Automated API tests, including a concurrency race test.
- Git history with one clear commit per logical change.

## 11. Code size note

Current size (measured during this report):

- Java: 4,619 lines in 68 files. Real code is 3,647 lines.
- Frontend: 1,558 lines.
- Tests: 2,312 lines.

A 30% cut is feasible, mainly by using Java records for DTOs and models
and by sharing repeated DAO code in one helper.
A 10x cut is not feasible without removing features or adding a code
generator. The server must do real work: login, prices, orders, slots,
payments, and reports. That work needs far more than one tenth of the
current code.
