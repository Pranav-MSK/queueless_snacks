package com.canteen.dao;

import com.canteen.model.PickupSlot;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC DAO for the pickup_slots table, including atomic capacity updates.
 */
@Repository
public class PickupSlotDao {

    private final DbConnectionUtil dbConnectionUtil;

    public PickupSlotDao(DbConnectionUtil dbConnectionUtil) {
        this.dbConnectionUtil = dbConnectionUtil;
    }

    public List<PickupSlot> findByDate(LocalDate date) throws SQLException {
        String sql = """
                SELECT slot_id, slot_date, start_time, end_time, max_capacity, booked_count
                FROM pickup_slots
                WHERE slot_date = ?
                ORDER BY start_time
                """;
        List<PickupSlot> slots = new ArrayList<>();
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(mapRow(rs));
                }
            }
        }
        return slots;
    }

    public Optional<PickupSlot> findById(int slotId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            return findById(conn, slotId);
        }
    }

    public Optional<PickupSlot> findById(Connection conn, int slotId) throws SQLException {
        String sql = """
                SELECT slot_id, slot_date, start_time, end_time, max_capacity, booked_count
                FROM pickup_slots
                WHERE slot_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, slotId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public void insertIgnoreBatch(List<PickupSlot> slots) throws SQLException {
        String sql = """
                INSERT IGNORE INTO pickup_slots (slot_date, start_time, end_time, max_capacity, booked_count)
                VALUES (?, ?, ?, ?, 0)
                """;
        try (Connection conn = dbConnectionUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (PickupSlot slot : slots) {
                ps.setDate(1, Date.valueOf(slot.getSlotDate()));
                ps.setTime(2, Time.valueOf(slot.getStartTime()));
                ps.setTime(3, Time.valueOf(slot.getEndTime()));
                ps.setInt(4, slot.getMaxCapacity());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Atomically reserves one unit of slot capacity inside an active transaction.
     *
     * @return true if capacity was reserved; false if slot was full or missing.
     */
    public boolean incrementBookedCount(Connection conn, int slotId) throws SQLException {
        String sql = """
                UPDATE pickup_slots
                SET booked_count = booked_count + 1
                WHERE slot_id = ? AND booked_count < max_capacity
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, slotId);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Releases one unit of slot capacity inside an active transaction upon cancellation.
     */
    public boolean decrementBookedCount(Connection conn, int slotId) throws SQLException {
        String sql = """
                UPDATE pickup_slots
                SET booked_count = booked_count - 1
                WHERE slot_id = ? AND booked_count > 0
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, slotId);
            return ps.executeUpdate() == 1;
        }
    }

    private PickupSlot mapRow(ResultSet rs) throws SQLException {
        PickupSlot slot = new PickupSlot();
        slot.setSlotId(rs.getInt("slot_id"));
        slot.setSlotDate(rs.getDate("slot_date").toLocalDate());
        slot.setStartTime(rs.getTime("start_time").toLocalTime());
        slot.setEndTime(rs.getTime("end_time").toLocalTime());
        slot.setMaxCapacity(rs.getInt("max_capacity"));
        slot.setBookedCount(rs.getInt("booked_count"));
        return slot;
    }
}
