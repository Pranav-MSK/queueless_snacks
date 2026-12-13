package com.canteen.dao;

import com.canteen.model.OrderItem;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC DAO for the order_items table.
 */
@Repository
public class OrderItemDao {

    private final DbConnectionUtil dbConnectionUtil;

    public OrderItemDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public void createBatch(Connection conn, List<OrderItem> items) throws SQLException {
        String sql = """
                INSERT INTO order_items (order_id, food_id, food_name_snapshot, quantity, unit_price, subtotal)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (OrderItem item : items) {
                ps.setInt(1, item.getOrderId());
                ps.setInt(2, item.getFoodId());
                ps.setString(3, item.getFoodNameSnapshot());
                ps.setInt(4, item.getQuantity());
                ps.setBigDecimal(5, item.getUnitPrice());
                ps.setBigDecimal(6, item.getSubtotal());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public List<OrderItem> findByOrderId(int orderId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            return findByOrderId(conn, orderId);
        }
    }

    public List<OrderItem> findByOrderId(Connection conn, int orderId) throws SQLException {
        String sql = """
                SELECT order_item_id, order_id, food_id, food_name_snapshot, quantity, unit_price, subtotal
                FROM order_items
                WHERE order_id = ?
                ORDER BY order_item_id
                """;
        List<OrderItem> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    OrderItem item = new OrderItem();
                    item.setOrderItemId(rs.getInt("order_item_id"));
                    item.setOrderId(rs.getInt("order_id"));
                    item.setFoodId(rs.getInt("food_id"));
                    item.setFoodNameSnapshot(rs.getString("food_name_snapshot"));
                    item.setQuantity(rs.getInt("quantity"));
                    item.setUnitPrice(rs.getBigDecimal("unit_price"));
                    item.setSubtotal(rs.getBigDecimal("subtotal"));
                    items.add(item);
                }
            }
        }
        return items;
    }
}
