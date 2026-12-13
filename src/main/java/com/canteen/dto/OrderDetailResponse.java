package com.canteen.dto;

import com.canteen.model.Order;
import com.canteen.model.OrderItem;
import com.canteen.model.OrderStatusHistory;
import com.canteen.model.Payment;
import com.canteen.model.PaymentHistory;
import com.canteen.model.PickupSlot;

import java.util.List;

/**
 * Combined order view including slot, line items, payment, and status history.
 */
public class OrderDetailResponse {
    private Order order;
    private PickupSlot slot;
    private List<OrderItem> items;
    private Payment payment;
    private List<OrderStatusHistory> statusHistory;
    private List<PaymentHistory> paymentHistory;

    public Order getOrder() { return order; }
    public void setOrder(Order order) { this.order = order; }

    public PickupSlot getSlot() { return slot; }
    public void setSlot(PickupSlot slot) { this.slot = slot; }

    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }

    public Payment getPayment() { return payment; }
    public void setPayment(Payment payment) { this.payment = payment; }

    public List<OrderStatusHistory> getStatusHistory() { return statusHistory; }
    public void setStatusHistory(List<OrderStatusHistory> statusHistory) { this.statusHistory = statusHistory; }

    public List<PaymentHistory> getPaymentHistory() { return paymentHistory; }
    public void setPaymentHistory(List<PaymentHistory> paymentHistory) { this.paymentHistory = paymentHistory; }
}
