package com.canteen.service;

import com.canteen.dao.PickupSlotDao;
import com.canteen.dto.SlotResponse;
import com.canteen.model.PickupSlot;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the 30-minute notice rule with a fixed clock, so the result does not
 * depend on the real time of day.
 */
class SlotServiceNoticeTest {

    @Test
    void noticeRuleKeepsTheSlotExactlyThirtyMinutesAway() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 14);
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        Clock clock = Clock.fixed(ZonedDateTime.of(date, LocalTime.of(10, 0), zone).toInstant(), zone);

        List<PickupSlot> slots = buildDay(date);
        full(slots, LocalTime.of(11, 0));
        PickupSlotDao dao = new PickupSlotDao(null) {
            @Override
            public List<PickupSlot> findByDate(LocalDate requestedDate) {
                return slots;
            }
        };

        List<SlotResponse> result = new SlotService(dao, clock).listSlots(date);

        // 10:15 starts in 15 minutes and is too soon. 10:30 is exactly 30 minutes away.
        List<String> starts = result.stream().map(SlotResponse::getStartTime).toList();
        assertThat(starts).doesNotContain("10:15");
        assertThat(starts.get(0)).isEqualTo("10:30");
        assertThat(starts).hasSize(22);
        assertThat(result.get(result.size() - 1).getEndTime()).isEqualTo("16:00");

        // A full slot is still listed, even though it cannot be booked.
        SlotResponse fullSlot = result.stream()
                .filter(slot -> slot.getStartTime().equals("11:00"))
                .findFirst()
                .orElseThrow();
        assertThat(fullSlot.isFull()).isTrue();
        assertThat(fullSlot.getRemainingCapacity()).isZero();
    }

    private List<PickupSlot> buildDay(LocalDate date) {
        List<PickupSlot> slots = new ArrayList<>();
        for (LocalTime start = LocalTime.of(8, 0); start.isBefore(LocalTime.of(16, 0)); start = start.plusMinutes(15)) {
            PickupSlot slot = new PickupSlot();
            slot.setSlotId(slots.size() + 1);
            slot.setSlotDate(date);
            slot.setStartTime(start);
            slot.setEndTime(start.plusMinutes(15));
            slot.setMaxCapacity(20);
            slot.setBookedCount(0);
            slots.add(slot);
        }
        return slots;
    }

    private void full(List<PickupSlot> slots, LocalTime startTime) {
        slots.stream()
                .filter(slot -> slot.getStartTime().equals(startTime))
                .forEach(slot -> slot.setBookedCount(slot.getMaxCapacity()));
    }
}
