# Smart Canteen Pre-Order System

A Java web application for campus canteen pre-orders built with **Spring Boot (embedded Tomcat)**, **JDBC (`PreparedStatement`)**, **MariaDB**, and plain **HTML/CSS/JS**.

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

## Authentication & Demo Accounts

Session-cookie authentication with BCrypt password hashing is enabled under `/api/auth`:

- `POST /api/auth/register` — Register a `STUDENT` account (`name`, `email`, `password`, optional `phone`)
- `POST /api/auth/login` — Login (`email`, `password`), sets `JSESSIONID` cookie
- `POST /api/auth/logout` — Invalidates current session
- `GET /api/auth/me` — Returns current logged-in user

Seeded demo accounts (created automatically on startup if missing):
- **Admin:** `admin@canteen.local` / `admin123`
- **Staff:** `staff@canteen.local` / `staff123`
- **Student:** `student@canteen.local` / `student123`

## Menu APIs

Public (no login):
- `GET /api/categories` — List active categories
- `GET /api/foods` — List active food items in active categories; optional `?categoryId=`
- `GET /api/foods/{id}` — Food details; returns 404 for a deactivated item or a deactivated category

ADMIN only:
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

## Error Format

Every error uses one body:

```json
{ "status": 400, "error": "Bad Request", "message": "Missing required parameter: date" }
```

