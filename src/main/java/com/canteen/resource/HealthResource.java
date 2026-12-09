package com.canteen.resource;

import com.canteen.util.DbConnectionUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Health-check endpoints for application and MariaDB JDBC connectivity.
 */
@RestController
@RequestMapping("/api/health")
public class HealthResource {

    private final DbConnectionUtil dbConnectionUtil;

    public HealthResource(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", "UP");
        payload.put("service", "smart-canteen");
        payload.put("timestamp", Instant.now().toString());
        return ResponseEntity.ok(payload);
    }

    @GetMapping("/db")
    public ResponseEntity<Map<String, Object>> dbHealth() {
        Map<String, Object> payload = new LinkedHashMap<>();
        String sql = "SELECT COUNT(*) AS category_count FROM categories";

        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            int categoryCount = rs.next() ? rs.getInt("category_count") : 0;
            payload.put("status", "UP");
            payload.put("database", "MariaDB");
            payload.put("categoryCount", categoryCount);
            payload.put("timestamp", Instant.now().toString());
            return ResponseEntity.ok(payload);
        } catch (SQLException ex) {
            payload.put("status", "DOWN");
            payload.put("database", "MariaDB");
            payload.put("error", "Database connection failed");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(payload);
        }
    }
}
