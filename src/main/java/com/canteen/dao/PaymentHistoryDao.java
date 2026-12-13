package com.canteen.dao;

import com.canteen.model.PaymentHistory;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC DAO for the payment_history table.
 */
@Repository
public class PaymentHistoryDao {

    private final DbConnectionUtil dbConnectionUtil;

    public PaymentHistoryDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public PaymentHistory create(Connection conn, PaymentHistory history) throws SQLException {
        String sql = """
                INSERT INTO payment_history (order_id, old_status, new_status, changed_by)
                VALUES (?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, history.getOrderId());
            if (history.getOldStatus() != null) {
                ps.setString(2, history.getOldStatus());
            } else {
                ps.setNull(2, Types.VARCHAR);
            }
            ps.setString(3, history.getNewStatus());
            if (history.getChangedBy() != null) {
                ps.setInt(4, history.getChangedBy());
            } else {
                ps.setNull(4, Types.INTEGER);
            }
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    history.setHistoryId(keys.getInt(1));
                }
            }
            return history;
        }
    }

    public List<PaymentHistory> findByOrderId(int orderId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            return findByOrderId(conn, orderId);
        }
    }

    public List<PaymentHistory> findByOrderId(Connection conn, int orderId) throws SQLException {
        String sql = """
                SELECT history_id, order_id, old_status, new_status, changed_by, changed_at
                FROM payment_history
                WHERE order_id = ?
                ORDER BY changed_at ASC, history_id ASC
                """;
        List<PaymentHistory> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PaymentHistory h = new PaymentHistory();
                    h.setHistoryId(rs.getInt("history_id"));
                    h.setOrderId(rs.getInt("order_id"));
                    h.setOldStatus(rs.getString("old_status"));
                    h.setNewStatus(rs.getString("new_status"));
                    int changedBy = rs.getInt("changed_by");
                    h.setChangedBy(rs.wasNull() ? null : changedBy);
                    Timestamp ts = rs.getTimestamp("changed_at");
                    if (ts != null) {
                        h.setChangedAt(ts.toInstant());
                    }
                    list.add(h);
                }
            }
        }
        return list;
    }
}
