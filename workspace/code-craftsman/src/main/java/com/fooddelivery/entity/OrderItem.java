package com.fooddelivery.entity;

import java.math.BigDecimal;

/**
 * 订单项实体类 - 订单中的具体菜品
 */
public class OrderItem {
    private Long id;
    private Long orderId; // 关联订单ID
    private Long dishId; // 关联菜品ID
    private String dishName; // 菜品名称（冗余字段，便于查询）
    private Integer quantity; // 数量
    private BigDecimal unitPrice; // 单价（分）
    private BigDecimal subtotal; // 小计（分）
    
    // 构造函数
    public OrderItem() {}
    
    public OrderItem(Long orderId, Long dishId, String dishName, Integer quantity, BigDecimal unitPrice) {
        this.orderId = orderId;
        this.dishId = dishId;
        this.dishName = dishName;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.subtotal = unitPrice.multiply(new BigDecimal(quantity));
    }
    
    // Getter和Setter方法
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    
    public Long getDishId() { return dishId; }
    public void setDishId(Long dishId) { this.dishId = dishId; }
    
    public String getDishName() { return dishName; }
    public void setDishName(String dishName) { this.dishName = dishName; }
    
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    
    @Override
    public String toString() {
        return "OrderItem{" +
                "id=" + id +
                ", dishName='" + dishName + '\'' +
                ", quantity=" + quantity +
                ", unitPrice=" + unitPrice +
                '}';
    }
}