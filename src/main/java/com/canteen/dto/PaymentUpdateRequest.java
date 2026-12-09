package com.canteen.dto;

/**
 * Request payload for staff to mark a counter payment as PAID.
 */
public class PaymentUpdateRequest {
    private String paymentStatus;
    private String transactionRef;

    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }

    public String getTransactionRef() { return transactionRef; }
    public void setTransactionRef(String transactionRef) { this.transactionRef = transactionRef; }
}
