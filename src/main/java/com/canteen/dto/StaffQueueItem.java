package com.canteen.dto;

import java.math.BigDecimal;

/**
 * One food line inside a staff queue row. The field names match the order
 * detail items, so the staff page can render both with the same code.
 */
public record StaffQueueItem(
        int foodId,
        String foodNameSnapshot,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal subtotal) {
}
