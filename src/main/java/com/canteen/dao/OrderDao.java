package com.canteen.dao;

import com.canteen.dto.SalesReportResponse;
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

    /**
     * Counts the live orders one student holds for one pickup day. Live means
     * not cancelled and not collected. A collected order is done, so it frees
     * the daily place. No-show orders still count: the place was used.
     */
    public int countLiveForStudentOnDate(Connection conn, int userId, LocalDate date) throws SQLException {
        String sql = """
                SELECT COUNT(*)
                FROM orders o
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                WHERE o.user_id = ? AND s.slot_date = ?
                  AND o.order_status NOT IN ('CANCELLED', 'COLLECTED')
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setDate(2, Date.valueOf(date));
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

    /**
     * Report rows per pickup day in a slot-date range. The status list matches
     * idx_orders_status, and the slot-date range bounds the join, so the
     * database reads the orders of those days only.
     */
    public List<SalesReportResponse.DayRow> findReportByDay(LocalDate from, LocalDate to) throws SQLException {
        String sql = """
                SELECT s.slot_date, """ + REPORT_SUMS + """
                FROM orders o
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                LEFT JOIN payments p ON p.order_id = o.order_id
                WHERE o.order_status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'COLLECTED', 'CANCELLED', 'NO_SHOW')
                  AND s.slot_date BETWEEN ? AND ?
                GROUP BY s.slot_date
                ORDER BY s.slot_date
                """;
        List<SalesReportResponse.DayRow> rows = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(from));
            ps.setDate(2, Date.valueOf(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new SalesReportResponse.DayRow(rs.getDate("slot_date").toLocalDate(), mapTotals(rs)));
                }
            }
        }
        return rows;
    }

    /**
     * Report rows per pickup slot in a slot-date range, for slots that hold orders.
     * bookedCount is the live slot counter; it counts every order that is not cancelled.
     */
    public List<SalesReportResponse.SlotRow> findReportBySlot(LocalDate from, LocalDate to) throws SQLException {
        String sql = """
                SELECT s.slot_id, s.slot_date, s.start_time, s.end_time, s.max_capacity, s.booked_count, """
                + REPORT_SUMS + """
                FROM orders o
                JOIN pickup_slots s ON s.slot_id = o.slot_id
                LEFT JOIN payments p ON p.order_id = o.order_id
                WHERE o.order_status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'COLLECTED', 'CANCELLED', 'NO_SHOW')
                  AND s.slot_date BETWEEN ? AND ?
                GROUP BY s.slot_id, s.slot_date, s.start_time, s.end_time, s.max_capacity, s.booked_count
                ORDER BY s.slot_date, s.start_time, s.slot_id
                """;
        List<SalesReportResponse.SlotRow> rows = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(from));
            ps.setDate(2, Date.valueOf(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new SalesReportResponse.SlotRow(
                            rs.getInt("slot_id"),
                            rs.getDate("slot_date").toLocalDate(),
                            rs.getTime("start_time").toLocalTime(),
                            rs.getTime("end_time").toLocalTime(),
                            rs.getInt("max_capacity"),
                            rs.getInt("booked_count"),
                            mapTotals(rs)));
                }
            }
        }
        return rows;
    }

    /**
     * The shared sums of both report queries. Pending money counts only orders
     * that can still be paid for: a cancelled or no-show order takes no counter
     * payment, so its PENDING row is not money still to take. Paid money counts
     * every PAID payment, a paid no-show included, because that cash stayed.
     */
    private static final String REPORT_SUMS = """
            COUNT(*) AS order_count,
            SUM(o.order_status = 'COLLECTED') AS collected_count,
            SUM(o.order_status = 'NO_SHOW') AS no_show_count,
            SUM(o.order_status = 'CANCELLED') AS cancelled_count,
            SUM(o.order_status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP')) AS open_count,
            COALESCE(SUM(CASE WHEN p.payment_status = 'PAID' THEN p.amount END), 0) AS paid_amount,
            COALESCE(SUM(CASE WHEN p.payment_status = 'PENDING'
                               AND o.order_status NOT IN ('CANCELLED', 'NO_SHOW') THEN p.amount END), 0) AS pending_amount,
            COALESCE(SUM(CASE WHEN p.payment_status = 'REFUNDED' THEN p.amount END), 0) AS refunded_amount,
            COALESCE(SUM(CASE WHEN p.payment_status = 'PAID' AND p.payment_method = 'ONLINE' THEN p.amount END), 0) AS online_paid_amount,
            COALESCE(SUM(CASE WHEN p.payment_status = 'PAID' AND p.payment_method = 'COUNTER' THEN p.amount END), 0) AS counter_paid_amount
            """;

    private SalesReportResponse.Totals mapTotals(ResultSet rs) throws SQLException {
        return new SalesReportResponse.Totals(
                rs.getLong("order_count"),
                rs.getLong("collected_count"),
                rs.getLong("no_show_count"),
                rs.getLong("cancelled_count"),
                rs.getLong("open_count"),
                rs.getBigDecimal("paid_amount"),
                rs.getBigDecimal("pending_amount"),
                rs.getBigDecimal("refunded_amount"),
                rs.getBigDecimal("online_paid_amount"),
                rs.getBigDecimal("counter_paid_amount"));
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
