package com.fooddelivery.entity;

import java.time.LocalDateTime;
import java.math.BigDecimal;

/**
 * 订单实体类 - 订单主表
 */
public class Order {
    private Long id;
    private String orderNo; // 订单号
    private Long userId; // 下单用户ID
    private Long merchantId; // 商家ID
    private Integer status; // 0-待支付, 1-已支付, 2-配送中, 3-已完成, 4-已取消, 5-已关闭
    private BigDecimal totalAmount; // 总金额（分）
    private BigDecimal actualAmount; // 实付金额（分）
    private BigDecimal deliveryFee; // 配送费（分）
    private String address; // 配送地址
    private String receiverName; // 收货人姓名
    private String receiverPhone; // 收货人电话
    private String remark; // 备注
    private LocalDateTime createTime;
    private LocalDateTime payTime; // 支付时间
    private LocalDateTime deliveryTime; // 配送开始时间
    private LocalDateTime finishTime; // 完成时间
    private LocalDateTime cancelTime; // 取消时间
    
    // 构造函数
    public Order() {}
    
    public Order(String orderNo, Long userId, Long merchantId) {
        this.orderNo = orderNo;
        this.userId = userId;
        this.merchantId = merchantId;
        this.createTime = LocalDateTime.now();
        this.status = 0; // 默认待支付
        this.totalAmount = new BigDecimal("0");
        this.actualAmount = new BigDecimal("0");
        this.deliveryFee = new BigDecimal("0");
    }
    
    // Getter和Setter方法
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public Long getMerchantId() { return merchantId; }
    public void setMerchantId(Long merchantId) { this.merchantId = merchantId; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    
    public BigDecimal getActualAmount() { return actualAmount; }
    public void setActualAmount(BigDecimal actualAmount) { this.actualAmount = actualAmount; }
    
    public BigDecimal getDeliveryFee() { return deliveryFee; }
    public void setDeliveryFee(BigDecimal deliveryFee) { this.deliveryFee = deliveryFee; }
    
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    
    public String getReceiverName() { return receiverName; }
    public void setReceiverName(String receiverName) { this.receiverName = receiverName; }
    
    public String getReceiverPhone() { return receiverPhone; }
    public void setReceiverPhone(String receiverPhone) { this.receiverPhone = receiverPhone; }
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    
    public LocalDateTime getPayTime() { return payTime; }
    public void setPayTime(LocalDateTime payTime) { this.payTime = payTime; }
    
    public LocalDateTime getDeliveryTime() { return deliveryTime; }
    public void setDeliveryTime(LocalDateTime deliveryTime) { this.deliveryTime = deliveryTime; }
    
    public LocalDateTime getFinishTime() { return finishTime; }
    public void setFinishTime(LocalDateTime finishTime) { this.finishTime = finishTime; }
    
    public LocalDateTime getCancelTime() { return cancelTime; }
    public void setCancelTime(LocalDateTime cancelTime) { this.cancelTime = cancelTime; }
    
    @Override
    public String toString() {
        return "Order{" +
                "id=" + id +
                ", orderNo='" + orderNo + '\'' +
                ", status=" + status +
                ", totalAmount=" + totalAmount +
                '}';
    }
}