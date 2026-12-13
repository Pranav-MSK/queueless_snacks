package com.canteen.dao;

import com.canteen.dto.StaffOrderSummary;
import com.canteen.dto.StaffQueueItem;
import com.canteen.model.Order;
import com.canteen.model.OrderStatus;
import com.canteen.model.OrderType;
import com.canteen.model.PaymentMethod;
import com.canteen.model.PaymentStatus;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC DAO for the orders table.
 */
@Repository
public class OrderDao {

    private final DbConnectionUtil dbConnectionUtil;

    public OrderDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public Order create(Connection conn, Order order) throws SQLException {
        String sql = """
                INSERT INTO orders (user_id, slot_id, order_type, total_amount, order_status, idempotency_key)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, order.getUserId());
            ps.setInt(2, order.getSlotId());
            ps.setString(3, order.getOrderType().name());
            ps.setBigDecimal(4, order.getTotalAmount());
            ps.setString(5, order.getOrderStatus().name());
            ps.setString(6, order.getIdempotencyKey());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    order.setOrderId(keys.getInt(1));
                }
            }
            return order;
        }
    }

    /**
     * Ids of open orders whose pickup slot ended before the cutoff, oldest first.
     */
    public List<Integer> findOverdueOpenOrderIds(LocalDateTime cutoff, int limit) throws SQLException {
        String sql = """
                SELECT o.order_id
                FROM orders o
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                WHERE o.order_status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP')
                  AND TIMESTAMP(s.slot_date, s.end_time) <= ?
                ORDER BY o.order_id
                LIMIT ?
                """;
        List<Integer> ids = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(cutoff));
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt("order_id"));
                }
            }
        }
        return ids;
    }

    public Optional<Order> findById(int orderId) throws SQLException {
        String sql = """
                SELECT order_id, user_id, slot_id, order_type, order_date, total_amount, order_status
                FROM orders
                WHERE order_id = ?
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Reads one order and locks the row until the transaction ends.
     * Cancellation uses this lock to release slot capacity exactly once.
     */
    public Optional<Order> findByIdForUpdate(Connection conn, int orderId) throws SQLException {
        String sql = """
                SELECT order_id, user_id, slot_id, order_type, order_date, total_amount, order_status
                FROM orders
                WHERE order_id = ?
                FOR UPDATE
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Finds the order that one student already placed with this key.
     */
    public Optional<Order> findByUserIdAndKey(int userId, String idempotencyKey) throws SQLException {
        String sql = """
                SELECT order_id, user_id, slot_id, order_type, order_date, total_amount, order_status
                FROM orders
                WHERE user_id = ? AND idempotency_key = ?
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, idempotencyKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Counts the orders one student still holds in a slot. Cancelled orders
     * do not count, so a student can order again after a cancellation.
     */
    public int countActiveForStudentInSlot(Connection conn, int userId, int slotId) throws SQLException {
        String sql = """
                SELECT COUNT(*)
                FROM orders
                WHERE user_id = ? AND slot_id = ? AND order_status <> 'CANCELLED'
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, slotId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public List<Order> findByUserId(int userId, int limit, long offset) throws SQLException {
        String sql = """
                SELECT order_id, user_id, slot_id, order_type, order_date, total_amount, order_status
                FROM orders
                WHERE user_id = ?
                ORDER BY order_date DESC, order_id DESC
                LIMIT ? OFFSET ?
                """;
        List<Order> orders = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, limit);
            ps.setLong(3, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapRow(rs));
                }
            }
        }
        return orders;
    }

    public List<Order> findBySlotDate(LocalDate date) throws SQLException {
        String sql = """
                SELECT o.order_id, o.user_id, o.slot_id, o.order_type, o.order_date, o.total_amount, o.order_status
                FROM orders o
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                WHERE s.slot_date = ?
                ORDER BY s.start_time ASC, o.order_id ASC
                """;
        List<Order> orders = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapRow(rs));
                }
            }
        }
        return orders;
    }

    /**
     * Reads the staff queue for one pickup date with a single query:
     * the order, its slot, the student name, the payment and the food lines.
     * The query returns one row per food line, so the rows are grouped back
     * into one queue row per order. Staff need no second call per order.
     */
    public List<StaffOrderSummary> findStaffQueue(LocalDate date, int limit, long offset) throws SQLException {
        // The page holds order ids, so a page never cuts an order in half: the
        // food lines of the last order on the page stay with it.
        String sql = """
                SELECT o.order_id, o.user_id, u.name AS student_name, o.slot_id,
                       s.slot_date, s.start_time, s.end_time,
                       o.order_type, o.total_amount, o.order_status,
                       p.payment_method, p.payment_status,
                       i.food_id, i.food_name_snapshot, i.quantity, i.unit_price, i.subtotal
                FROM (
                    SELECT o2.order_id, s2.start_time
                    FROM orders o2
                    JOIN pickup_slots s2 ON s2.slot_id = o2.slot_id
                    WHERE s2.slot_date = ?
                    ORDER BY s2.start_time ASC, o2.order_id ASC
                    LIMIT ? OFFSET ?
                ) page
                JOIN orders o ON o.order_id = page.order_id
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                JOIN users u ON u.user_id = o.user_id
                LEFT JOIN payments p ON p.order_id = o.order_id
                LEFT JOIN order_items i ON i.order_id = o.order_id
                ORDER BY page.start_time ASC, o.order_id ASC, i.order_item_id ASC
                """;
        List<StaffOrderSummary> queue = new ArrayList<>();
        StaffOrderSummary current = null;
        List<StaffQueueItem> items = List.of();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(date));
            ps.setInt(2, limit);
            ps.setLong(3, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int orderId = rs.getInt("order_id");
                    if (current == null || current.orderId() != orderId) {
                        items = new ArrayList<>();
                        String method = rs.getString("payment_method");
                        String status = rs.getString("payment_status");
                        current = new StaffOrderSummary(
                                orderId,
                                rs.getInt("user_id"),
                                rs.getString("student_name"),
                                rs.getInt("slot_id"),
                                rs.getDate("slot_date").toLocalDate(),
                                rs.getTime("start_time").toLocalTime(),
                                rs.getTime("end_time").toLocalTime(),
                                OrderType.valueOf(rs.getString("order_type")),
                                rs.getBigDecimal("total_amount"),
                                OrderStatus.valueOf(rs.getString("order_status")),
                                method == null ? null : PaymentMethod.valueOf(method),
                                status == null ? null : PaymentStatus.valueOf(status),
                                items);
                        queue.add(current);
                    }
                    int foodId = rs.getInt("food_id");
                    if (!rs.wasNull()) {
                        items.add(new StaffQueueItem(
                                foodId,
                                rs.getString("food_name_snapshot"),
                                rs.getInt("quantity"),
                                rs.getBigDecimal("unit_price"),
                                rs.getBigDecimal("subtotal")));
                    }
                }
            }
        }
        return queue;
    }

    public boolean updateStatus(Connection conn, int orderId, OrderStatus newStatus) throws SQLException {
        String sql = "UPDATE orders SET order_status = ? WHERE order_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newStatus.name());
            ps.setInt(2, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    private Order mapRow(ResultSet rs) throws SQLException {
        Order order = new Order();
        order.setOrderId(rs.getInt("order_id"));
        order.setUserId(rs.getInt("user_id"));
        order.setSlotId(rs.getInt("slot_id"));
        order.setOrderType(OrderType.valueOf(rs.getString("order_type")));
        Timestamp ts = rs.getTimestamp("order_date");
        if (ts != null) {
            order.setOrderDate(ts.toInstant());
        }
        order.setTotalAmount(rs.getBigDecimal("total_amount"));
        order.setOrderStatus(OrderStatus.valueOf(rs.getString("order_status")));
        return order;
    }
}
