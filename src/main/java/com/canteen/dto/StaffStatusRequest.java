package com.canteen.dto;

/**
 * Request body for a staff order status change.
 */
public class StaffStatusRequest {
    private String status;

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
