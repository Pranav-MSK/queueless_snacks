package com.canteen.dto;

import java.util.List;

/**
 * Request payload for placing an order at checkout.
 */
public class CheckoutRequest {
    private String orderType;
    private Integer slotId;
    private String paymentMethod;
    private Boolean simulatePaymentSuccess;
    private String idempotencyKey;
    private List<OrderItemRequest> items;

    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }

    public Integer getSlotId() { return slotId; }
    public void setSlotId(Integer slotId) { this.slotId = slotId; }

    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }

    public Boolean getSimulatePaymentSuccess() { return simulatePaymentSuccess; }
    public void setSimulatePaymentSuccess(Boolean simulatePaymentSuccess) { this.simulatePaymentSuccess = simulatePaymentSuccess; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }

    public List<OrderItemRequest> getItems() { return items; }
    public void setItems(List<OrderItemRequest> items) { this.items = items; }
}
