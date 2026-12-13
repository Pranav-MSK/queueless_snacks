-- Smart Canteen Pre-Order System - MariaDB Schema
-- Engine: InnoDB with foreign key and check constraints

CREATE DATABASE IF NOT EXISTS smart_canteen
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE smart_canteen;

-- 1. Users
CREATE TABLE IF NOT EXISTS users (
    user_id       INT AUTO_INCREMENT PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(150) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          ENUM('STUDENT', 'STAFF', 'ADMIN') NOT NULL DEFAULT 'STUDENT',
    phone         VARCHAR(20) NULL,
    password_version INT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- 2. Categories
CREATE TABLE IF NOT EXISTS categories (
    category_id   INT AUTO_INCREMENT PRIMARY KEY,
    category_name VARCHAR(80) NOT NULL UNIQUE,
    description   VARCHAR(255) NULL,
    is_active     BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB;

-- Existing database without the is_active column: run once
-- ALTER TABLE categories ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;

-- 3. Food Items
CREATE TABLE IF NOT EXISTS food_items (
    food_id      INT AUTO_INCREMENT PRIMARY KEY,
    category_id  INT NOT NULL,
    food_name    VARCHAR(120) NOT NULL,
    description  VARCHAR(255) NULL,
    price        DECIMAL(10, 2) NOT NULL CHECK (price > 0),
    availability BOOLEAN NOT NULL DEFAULT TRUE,
    is_active    BOOLEAN NOT NULL DEFAULT TRUE,
    image_path   VARCHAR(255) NULL,
    CONSTRAINT fk_food_category
        FOREIGN KEY (category_id) REFERENCES categories(category_id)
        ON UPDATE CASCADE
        ON DELETE RESTRICT
) ENGINE=InnoDB;

-- 4. Pickup Slots (15-minute intervals, 08:00 to 16:00, max 20 orders)
CREATE TABLE IF NOT EXISTS pickup_slots (
    slot_id      INT AUTO_INCREMENT PRIMARY KEY,
    slot_date    DATE NOT NULL,
    start_time   TIME NOT NULL,
    end_time     TIME NOT NULL,
    max_capacity INT NOT NULL DEFAULT 20 CHECK (max_capacity > 0),
    booked_count INT NOT NULL DEFAULT 0,
    CONSTRAINT chk_slot_capacity CHECK (booked_count >= 0 AND booked_count <= max_capacity),
    CONSTRAINT uq_slot_date_start UNIQUE (slot_date, start_time)
) ENGINE=InnoDB;

-- 5. Orders
CREATE TABLE IF NOT EXISTS orders (
    order_id     INT AUTO_INCREMENT PRIMARY KEY,
    user_id      INT NOT NULL,
    slot_id      INT NOT NULL,
    order_type   ENUM('INSTANT', 'SCHEDULED') NOT NULL,
    order_date   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    total_amount DECIMAL(10, 2) NOT NULL CHECK (total_amount >= 0),
    order_status ENUM('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'COLLECTED', 'CANCELLED', 'NO_SHOW')
                 NOT NULL DEFAULT 'ACCEPTED',
    idempotency_key VARCHAR(64) NULL,
    CONSTRAINT uq_order_user_idem UNIQUE (user_id, idempotency_key),
    CONSTRAINT fk_order_user
        FOREIGN KEY (user_id) REFERENCES users(user_id)
        ON UPDATE CASCADE
        ON DELETE RESTRICT,
    CONSTRAINT fk_order_slot
        FOREIGN KEY (slot_id) REFERENCES pickup_slots(slot_id)
        ON UPDATE CASCADE
        ON DELETE RESTRICT
) ENGINE=InnoDB;

-- Existing database without the idempotency key: run once
-- ALTER TABLE orders ADD COLUMN idempotency_key VARCHAR(64) NULL,
--   ADD CONSTRAINT uq_order_user_idem UNIQUE (user_id, idempotency_key);

-- 6. Order Items (with food name & price snapshots)
CREATE TABLE IF NOT EXISTS order_items (
    order_item_id      INT AUTO_INCREMENT PRIMARY KEY,
    order_id           INT NOT NULL,
    food_id            INT NOT NULL,
    food_name_snapshot VARCHAR(120) NOT NULL,
    quantity           INT NOT NULL CHECK (quantity > 0),
    unit_price         DECIMAL(10, 2) NOT NULL CHECK (unit_price > 0),
    subtotal           DECIMAL(10, 2) NOT NULL CHECK (subtotal > 0),
    CONSTRAINT fk_order_item_order
        FOREIGN KEY (order_id) REFERENCES orders(order_id)
        ON UPDATE CASCADE
        ON DELETE CASCADE,
    CONSTRAINT fk_order_item_food
        FOREIGN KEY (food_id) REFERENCES food_items(food_id)
        ON UPDATE CASCADE
        ON DELETE RESTRICT
) ENGINE=InnoDB;

-- 7. Payments
CREATE TABLE IF NOT EXISTS payments (
    payment_id      INT AUTO_INCREMENT PRIMARY KEY,
    order_id        INT NOT NULL UNIQUE,
    payment_method  ENUM('ONLINE', 'COUNTER') NOT NULL,
    payment_status  ENUM('PENDING', 'PAID', 'REFUNDED', 'FAILED') NOT NULL,
    amount          DECIMAL(10, 2) NOT NULL CHECK (amount >= 0),
    transaction_ref VARCHAR(100) NULL,
    payment_date    TIMESTAMP NULL,
    paid_by         INT NULL,
    refunded_at     TIMESTAMP NULL,
    CONSTRAINT fk_payment_taken_by
        FOREIGN KEY (paid_by) REFERENCES users(user_id)
        ON UPDATE CASCADE
        ON DELETE SET NULL,
    CONSTRAINT fk_payment_order
        FOREIGN KEY (order_id) REFERENCES orders(order_id)
        ON UPDATE CASCADE
        ON DELETE CASCADE
) ENGINE=InnoDB;

-- Existing database without the refund state: run once
-- ALTER TABLE payments MODIFY payment_status
--   ENUM('PENDING', 'PAID', 'REFUNDED', 'FAILED') NOT NULL;

-- Existing database without the password version: run once
-- ALTER TABLE users ADD COLUMN password_version INT NOT NULL DEFAULT 0;

-- Existing database without the cash trail: run once
-- paid_by is the staff user who took the counter payment. refunded_at is when
-- a paid payment went back.
-- ALTER TABLE payments
--   ADD COLUMN paid_by INT NULL,
--   ADD COLUMN refunded_at TIMESTAMP NULL,
--   ADD CONSTRAINT fk_payment_taken_by FOREIGN KEY (paid_by) REFERENCES users(user_id)
--     ON UPDATE CASCADE ON DELETE SET NULL;

-- 7b. Payment History (one row per payment change, never updated)
CREATE TABLE IF NOT EXISTS payment_history (
    history_id  INT AUTO_INCREMENT PRIMARY KEY,
    order_id    INT NOT NULL,
    old_status  VARCHAR(30) NULL,
    new_status  VARCHAR(30) NOT NULL,
    changed_by  INT NULL,
    changed_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payhist_order
        FOREIGN KEY (order_id) REFERENCES orders(order_id)
        ON UPDATE CASCADE
        ON DELETE CASCADE,
    CONSTRAINT fk_payhist_user
        FOREIGN KEY (changed_by) REFERENCES users(user_id)
        ON UPDATE CASCADE
        ON DELETE SET NULL
) ENGINE=InnoDB;

-- 8. Order Status History
CREATE TABLE IF NOT EXISTS order_status_history (
    history_id INT AUTO_INCREMENT PRIMARY KEY,
    order_id   INT NOT NULL,
    old_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    changed_by INT NULL,
    changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_history_order
        FOREIGN KEY (order_id) REFERENCES orders(order_id)
        ON UPDATE CASCADE
        ON DELETE CASCADE,
    CONSTRAINT fk_history_user
        FOREIGN KEY (changed_by) REFERENCES users(user_id)
        ON UPDATE CASCADE
        ON DELETE SET NULL
) ENGINE=InnoDB;

-- Order indexes.
-- The foreign keys already index orders.user_id, orders.slot_id and
-- order_status_history.order_id, so those need no second index. The status
-- index serves any lookup or report that filters by order status. The staff
-- queue does not use it: that queue filters by pickup date.
-- IF NOT EXISTS keeps this file re-runnable.
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders (order_status);

-- Seed Data: Categories
INSERT INTO categories (category_name, description) VALUES
    ('Snacks', 'Quick bites, sandwiches, and samosas'),
    ('Beverages', 'Hot and cold drinks'),
    ('Meals', 'Filling rice bowls, thalis, and noodles')
ON DUPLICATE KEY UPDATE description = VALUES(description);

-- Seed Data: Food Items (idempotent insert when empty)
INSERT INTO food_items (category_id, food_name, description, price, availability, is_active)
SELECT c.category_id, v.food_name, v.description, v.price, v.availability, TRUE
FROM (
    SELECT 'Snacks' AS category_name, 'Veg Sandwich' AS food_name, 'Grilled vegetable and cheese sandwich' AS description, 45.00 AS price, TRUE AS availability
    UNION ALL
    SELECT 'Snacks', 'Samosa (2 pcs)', 'Crispy potato samosas with chutney', 30.00, TRUE
    UNION ALL
    SELECT 'Beverages', 'Masala Chai', 'Hot spiced Indian tea', 15.00, TRUE
    UNION ALL
    SELECT 'Beverages', 'Cold Coffee', 'Chilled blended coffee', 50.00, TRUE
    UNION ALL
    SELECT 'Meals', 'Veg Fried Rice', 'Wok-tossed rice with mixed vegetables', 80.00, TRUE
    UNION ALL
    SELECT 'Meals', 'Paneer Wrap', 'Spiced paneer in whole-wheat wrap', 75.00, FALSE
) v
JOIN categories c ON c.category_name = v.category_name
WHERE NOT EXISTS (
    SELECT 1 FROM food_items f WHERE f.food_name = v.food_name
);
