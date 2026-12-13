package com.canteen.dto;

/**
 * Request body for a staff counter payment change.
 */
public class StaffPaymentRequest {
    private String paymentStatus;

    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
}
