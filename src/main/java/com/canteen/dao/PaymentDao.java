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
        String sql = """
                SELECT payment_id, order_id, payment_method, payment_status, amount, transaction_ref, payment_date
                FROM payments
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

    public boolean markPaid(Connection conn, int orderId, String transactionRef, Instant paidAt) throws SQLException {
        String sql = """
                UPDATE payments
                SET payment_status = 'PAID', transaction_ref = ?, payment_date = ?
                WHERE order_id = ? AND payment_status = 'PENDING'
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, transactionRef);
            ps.setTimestamp(2, Timestamp.from(paidAt));
            ps.setInt(3, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Marks a paid order as refunded when the order is cancelled.
     * A pending payment is left as it is: no money was taken.
     */
    public void markRefunded(Connection conn, int orderId) throws SQLException {
        String sql = "UPDATE payments SET payment_status = 'REFUNDED' WHERE order_id = ? AND payment_status = 'PAID'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.executeUpdate();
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
        return payment;
    }
}
