package com.canteen.dto;

/**
 * Request payload for staff to advance an order status.
 */
public class OrderStatusUpdateRequest {
    private String status;

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
