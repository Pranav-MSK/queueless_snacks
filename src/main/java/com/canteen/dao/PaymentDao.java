package com.canteen.dao;

import com.canteen.model.Payment;
import com.canteen.model.PaymentMethod;
import com.canteen.model.PaymentStatus;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

/**
 * JDBC DAO for the payments table.
 */
@Repository
public class PaymentDao {

    private final DbConnectionUtil dbConnectionUtil;

    public PaymentDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public Payment create(Connection conn, Payment payment) throws SQLException {
        String sql = """
                INSERT INTO payments (order_id, payment_method, payment_status, amount, transaction_ref, payment_date)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, payment.getOrderId());
            ps.setString(2, payment.getPaymentMethod().name());
            ps.setString(3, payment.getPaymentStatus().name());
            ps.setBigDecimal(4, payment.getAmount());
            ps.setString(5, payment.getTransactionRef());
            ps.setTimestamp(6, payment.getPaymentDate() != null ? Timestamp.from(payment.getPaymentDate()) : null);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    payment.setPaymentId(keys.getInt(1));
                }
            }
            return payment;
        }
    }

    public Optional<Payment> findByOrderId(int orderId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            return findByOrderId(conn, orderId);
        }
    }

    public Optional<Payment> findByOrderId(Connection conn, int orderId) throws SQLException {
        String sql = """
                SELECT payment_id, order_id, payment_method, payment_status, amount, transaction_ref,
                       payment_date, paid_by, refunded_at
                FROM payments
                WHERE order_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Reads the payment status inside an open transaction, so the caller can
     * check it under the order row lock.
     */
    public Optional<PaymentStatus> findStatusByOrderId(Connection conn, int orderId) throws SQLException {
        String sql = "SELECT payment_status FROM payments WHERE order_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(PaymentStatus.valueOf(rs.getString(1))) : Optional.empty();
            }
        }
    }

    /**
     * Marks a PENDING payment PAID and records who took the cash and when.
     */
    public boolean markPaid(Connection conn, int orderId, String transactionRef, Instant paidAt,
                            Integer paidBy) throws SQLException {
        String sql = """
                UPDATE payments
                SET payment_status = 'PAID', transaction_ref = ?, payment_date = ?, paid_by = ?
                WHERE order_id = ? AND payment_status = 'PENDING'
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, transactionRef);
            ps.setTimestamp(2, Timestamp.from(paidAt));
            if (paidBy == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, paidBy);
            }
            ps.setInt(4, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Marks a paid order as refunded when the order is cancelled, and records
     * when. A pending payment is left as it is: no money was taken.
     */
    public boolean markRefunded(Connection conn, int orderId, Instant refundedAt) throws SQLException {
        String sql = """
                UPDATE payments
                SET payment_status = 'REFUNDED', refunded_at = ?
                WHERE order_id = ? AND payment_status = 'PAID'
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(refundedAt));
            ps.setInt(2, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    private Payment mapRow(ResultSet rs) throws SQLException {
        Payment payment = new Payment();
        payment.setPaymentId(rs.getInt("payment_id"));
        payment.setOrderId(rs.getInt("order_id"));
        payment.setPaymentMethod(PaymentMethod.valueOf(rs.getString("payment_method")));
        payment.setPaymentStatus(PaymentStatus.valueOf(rs.getString("payment_status")));
        payment.setAmount(rs.getBigDecimal("amount"));
        payment.setTransactionRef(rs.getString("transaction_ref"));
        Timestamp ts = rs.getTimestamp("payment_date");
        if (ts != null) {
            payment.setPaymentDate(ts.toInstant());
        }
        int paidBy = rs.getInt("paid_by");
        payment.setPaidBy(rs.wasNull() ? null : paidBy);
        Timestamp refunded = rs.getTimestamp("refunded_at");
        if (refunded != null) {
            payment.setRefundedAt(refunded.toInstant());
        }
        return payment;
    }
}
