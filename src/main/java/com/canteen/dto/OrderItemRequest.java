package com.canteen.dto;

/**
 * Single cart item inside a checkout request.
 */
public class OrderItemRequest {
    private Integer foodId;
    private Integer quantity;

    public Integer getFoodId() { return foodId; }
    public void setFoodId(Integer foodId) { this.foodId = foodId; }

    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
}
