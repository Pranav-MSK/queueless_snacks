package com.canteen.dto;

import com.canteen.model.OrderStatus;
import com.canteen.model.OrderType;
import com.canteen.model.PaymentMethod;
import com.canteen.model.PaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * One row of the staff queue for a pickup date, built from one joined query.
 */
public record StaffOrderSummary(
        int orderId,
        int userId,
        String studentName,
        int slotId,
        LocalDate slotDate,
        LocalTime startTime,
        LocalTime endTime,
        OrderType orderType,
        BigDecimal totalAmount,
        OrderStatus orderStatus,
        PaymentMethod paymentMethod,
        PaymentStatus paymentStatus,
        List<StaffQueueItem> items) {
}
