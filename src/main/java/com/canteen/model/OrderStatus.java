package com.canteen.model;

/**
 * Lifecycle statuses for a canteen order.
 */
public enum OrderStatus {
    ACCEPTED,
    PREPARING,
    READY_FOR_PICKUP,
    COLLECTED,
    CANCELLED,
    NO_SHOW
}
