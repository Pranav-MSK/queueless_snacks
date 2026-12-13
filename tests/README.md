# Feature Test Scripts

Executable API feature tests using `curl` and `python3` assertions against a running Smart Canteen server.

## Usage

1. Start the application (and ensure MariaDB is running):
   ```bash
   java -jar target/smart-canteen.jar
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
- `test_health.sh` — Application and MariaDB JDBC health endpoints (`/api/health`, `/api/health/db`)
- `test_auth.sh` — Registration, validation, duplicate email, BCrypt login, session `/me`, logout, and seeded admin login
- `test_menu.sh` — Public menu read APIs, the `?categoryId=` filter, ADMIN-only category and food writes, role checks (401/403), category deactivate/reactivate, and inactive-item filtering

`test_menu.sh` adds a test category and food item to the database on each run. It uses unique names, so repeated runs do not conflict. It leaves one deactivated category behind on each run.
