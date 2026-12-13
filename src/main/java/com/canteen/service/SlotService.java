package com.canteen.service;

import com.canteen.dao.PickupSlotDao;
import com.canteen.dto.SlotResponse;
import com.canteen.model.PickupSlot;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds and lists pickup slots for one operating day.
 *
 * Slots run from 08:00 to 16:00 in 15-minute steps, 20 orders each. Slots are
 * created on demand and are idempotent, because (slot_date, start_time) is unique.
 */
@Service
public class SlotService {

    public static final LocalTime OPENING_TIME = LocalTime.of(8, 0);
    public static final LocalTime CLOSING_TIME = LocalTime.of(16, 0);
    public static final int SLOT_MINUTES = 15;
    public static final int MAX_CAPACITY = 20;
    public static final int SLOTS_PER_DAY = (8 * 60) / SLOT_MINUTES;
    public static final Duration MIN_NOTICE = Duration.ofMinutes(30);

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final PickupSlotDao pickupSlotDao;
    private final Clock clock;

    public SlotService(PickupSlotDao pickupSlotDao, Clock clock) {
        this.pickupSlotDao = pickupSlotDao;
        this.clock = clock;
    }

    /**
     * Returns the slots a student can pick for the date. Past slots and slots
     * that start in less than 30 minutes are left out. Full slots stay in the list.
     *
     * @return an empty list for a date before today; the date itself is still valid.
     */
    public List<SlotResponse> listSlots(LocalDate date) throws SQLException {
        if (date.isBefore(LocalDate.now(clock))) {
            return List.of();
        }
        ensureSlots(date);

        LocalDateTime earliestPickup = LocalDateTime.now(clock).plus(MIN_NOTICE);
        return pickupSlotDao.findByDate(date).stream()
                .filter(slot -> !LocalDateTime.of(slot.getSlotDate(), slot.getStartTime()).isBefore(earliestPickup))
                .map(this::toResponse)
                .toList();
    }

    private void ensureSlots(LocalDate date) throws SQLException {
        if (pickupSlotDao.findByDate(date).size() >= SLOTS_PER_DAY) {
            return;
        }
        pickupSlotDao.insertIgnoreBatch(buildDay(date));
    }

    private List<PickupSlot> buildDay(LocalDate date) {
        List<PickupSlot> slots = new ArrayList<>(SLOTS_PER_DAY);
        for (LocalTime start = OPENING_TIME; start.isBefore(CLOSING_TIME); start = start.plusMinutes(SLOT_MINUTES)) {
            LocalTime end = start.plusMinutes(SLOT_MINUTES);
            if (end.isAfter(CLOSING_TIME)) {
                break;
            }
            PickupSlot slot = new PickupSlot();
            slot.setSlotDate(date);
            slot.setStartTime(start);
            slot.setEndTime(end);
            slot.setMaxCapacity(MAX_CAPACITY);
            slot.setBookedCount(0);
            slots.add(slot);
        }
        return slots;
    }

    private SlotResponse toResponse(PickupSlot slot) {
        int remaining = slot.getRemainingCapacity();
        return new SlotResponse(
                slot.getSlotId(),
                slot.getSlotDate().toString(),
                slot.getStartTime().format(TIME_FORMAT),
                slot.getEndTime().format(TIME_FORMAT),
                slot.getMaxCapacity(),
                slot.getBookedCount(),
                remaining,
                remaining == 0);
    }
}
