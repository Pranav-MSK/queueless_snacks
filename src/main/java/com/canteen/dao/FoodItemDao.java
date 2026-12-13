package com.canteen.dao;

import com.canteen.model.FoodItem;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC DAO for the food_items table.
 */
@Repository
public class FoodItemDao {

    private final DbConnectionUtil dbConnectionUtil;

    public FoodItemDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public List<FoodItem> findAll(boolean includeInactive) throws SQLException {
        String sql = """
                SELECT f.food_id, f.category_id, c.category_name, f.food_name, f.description,
                       f.price, f.availability, f.is_active, f.image_path
                FROM food_items f
                JOIN categories c ON c.category_id = f.category_id
                WHERE c.is_active = TRUE
                """ + (includeInactive ? "" : "AND f.is_active = TRUE ") + """
                ORDER BY c.category_name, f.food_name
                """;
        List<FoodItem> list = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    public List<FoodItem> findByCategoryId(int categoryId, boolean includeInactive) throws SQLException {
        String sql = """
                SELECT f.food_id, f.category_id, c.category_name, f.food_name, f.description,
                       f.price, f.availability, f.is_active, f.image_path
                FROM food_items f
                JOIN categories c ON c.category_id = f.category_id
                WHERE f.category_id = ? AND c.is_active = TRUE
                """ + (includeInactive ? "" : "AND f.is_active = TRUE ") + """
                ORDER BY f.food_name
                """;
        List<FoodItem> list = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public Optional<FoodItem> findById(int foodId) throws SQLException {
        String sql = """
                SELECT f.food_id, f.category_id, c.category_name, f.food_name, f.description,
                       f.price, f.availability, f.is_active, f.image_path
                FROM food_items f
                JOIN categories c ON c.category_id = f.category_id
                WHERE f.food_id = ?
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, foodId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public FoodItem create(FoodItem item) throws SQLException {
        String sql = """
                INSERT INTO food_items (category_id, food_name, description, price, availability, is_active, image_path)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, item.getCategoryId());
            ps.setString(2, item.getFoodName());
            ps.setString(3, item.getDescription());
            ps.setBigDecimal(4, item.getPrice());
            ps.setBoolean(5, item.isAvailability());
            ps.setBoolean(6, item.isActive());
            ps.setString(7, item.getImagePath());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    item.setFoodId(keys.getInt(1));
                }
            }
            return findById(item.getFoodId()).orElse(item);
        }
    }

    public boolean update(FoodItem item) throws SQLException {
        String sql = """
                UPDATE food_items
                SET category_id = ?, food_name = ?, description = ?, price = ?, availability = ?, image_path = ?
                WHERE food_id = ?
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, item.getCategoryId());
            ps.setString(2, item.getFoodName());
            ps.setString(3, item.getDescription());
            ps.setBigDecimal(4, item.getPrice());
            ps.setBoolean(5, item.isAvailability());
            ps.setString(6, item.getImagePath());
            ps.setInt(7, item.getFoodId());
            return ps.executeUpdate() > 0;
        }
    }

    public boolean updateAvailability(int foodId, boolean availability) throws SQLException {
        String sql = "UPDATE food_items SET availability = ? WHERE food_id = ?";
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, availability);
            ps.setInt(2, foodId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean deactivate(int foodId) throws SQLException {
        String sql = "UPDATE food_items SET is_active = FALSE, availability = FALSE WHERE food_id = ?";
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, foodId);
            return ps.executeUpdate() > 0;
        }
    }

    private FoodItem mapRow(ResultSet rs) throws SQLException {
        FoodItem item = new FoodItem();
        item.setFoodId(rs.getInt("food_id"));
        item.setCategoryId(rs.getInt("category_id"));
        item.setCategoryName(rs.getString("category_name"));
        item.setFoodName(rs.getString("food_name"));
        item.setDescription(rs.getString("description"));
        item.setPrice(rs.getBigDecimal("price"));
        item.setAvailability(rs.getBoolean("availability"));
        item.setActive(rs.getBoolean("is_active"));
        item.setImagePath(rs.getString("image_path"));
        return item;
    }
}
