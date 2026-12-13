package com.canteen.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Admin sales report for a date range, by pickup day and by pickup slot.
 * Money follows the payment row: paid money is PAID, money still to take is a
 * PENDING payment on an order that is not cancelled or a no-show, and refunded
 * money went back on a cancelled paid order.
 */
public record SalesReportResponse(LocalDate from, LocalDate to, Totals totals,
                                  List<DayRow> byDay, List<SlotRow> bySlot) {

    /** Money and order counts over one group of orders. */
    public record Totals(long orderCount, long collectedCount, long noShowCount,
                         long cancelledCount, long openCount,
                         BigDecimal paidAmount, BigDecimal pendingAmount, BigDecimal refundedAmount,
                         BigDecimal onlinePaidAmount, BigDecimal counterPaidAmount) {

        public static Totals zero() {
            return new Totals(0, 0, 0, 0, 0,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        public Totals plus(Totals other) {
            return new Totals(
                    orderCount + other.orderCount,
                    collectedCount + other.collectedCount,
                    noShowCount + other.noShowCount,
                    cancelledCount + other.cancelledCount,
                    openCount + other.openCount,
                    paidAmount.add(other.paidAmount),
                    pendingAmount.add(other.pendingAmount),
                    refundedAmount.add(other.refundedAmount),
                    onlinePaidAmount.add(other.onlinePaidAmount),
                    counterPaidAmount.add(other.counterPaidAmount));
        }
    }

    /** One pickup day. Days without orders show zero counts. */
    public record DayRow(LocalDate date, Totals totals) {}

    /** One pickup slot that holds at least one order in the range. */
    public record SlotRow(int slotId, LocalDate slotDate, LocalTime startTime, LocalTime endTime,
                          int maxCapacity, int bookedCount, Totals totals) {}
}
