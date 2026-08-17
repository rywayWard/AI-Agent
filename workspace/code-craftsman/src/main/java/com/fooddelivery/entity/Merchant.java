package com.fooddelivery.entity;

import java.time.LocalDateTime;
import java.math.BigDecimal;

/**
 * 商家实体类 - 餐厅或店铺信息
 */
public class Merchant {
    private Long id;
    private Long userId; // 关联用户ID
    private String name;
    private String description;
    private String address;
    private String phone;
    private String logo;
    private BigDecimal rating; // 评分
    private Integer salesVolume; // 销量
    private Integer status; // 0-审核中, 1-营业中, 2-休息中, 3-已关闭
    private String businessHours; // 营业时间，如 "09:00-22:00"
    private Integer deliveryFee; // 配送费（分）
    private Integer deliveryTime; // 预计配送时间（分钟）
    private BigDecimal minOrderAmount; // 起送价（分）
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    
    // 构造函数
    public Merchant() {}
    
    public Merchant(String name, String address, String phone) {
        this.name = name;
        this.address = address;
        this.phone = phone;
        this.createTime = LocalDateTime.now();
        this.updateTime = LocalDateTime.now();
        this.status = 1;
        this.rating = new BigDecimal("0.0");
        this.salesVolume = 0;
        this.deliveryFee = 0;
        this.deliveryTime = 30;
        this.minOrderAmount = new BigDecimal("0");
    }
    
    // Getter和Setter方法
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    
    public String getLogo() { return logo; }
    public void setLogo(String logo) { this.logo = logo; }
    
    public BigDecimal getRating() { return rating; }
    public void setRating(BigDecimal rating) { this.rating = rating; }
    
    public Integer getSalesVolume() { return salesVolume; }
    public void setSalesVolume(Integer salesVolume) { this.salesVolume = salesVolume; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public String getBusinessHours() { return businessHours; }
    public void setBusinessHours(String businessHours) { this.businessHours = businessHours; }
    
    public Integer getDeliveryFee() { return deliveryFee; }
    public void setDeliveryFee(Integer deliveryFee) { this.deliveryFee = deliveryFee; }
    
    public Integer getDeliveryTime() { return deliveryTime; }
    public void setDeliveryTime(Integer deliveryTime) { this.deliveryTime = deliveryTime; }
    
    public BigDecimal getMinOrderAmount() { return minOrderAmount; }
    public void setMinOrderAmount(BigDecimal minOrderAmount) { this.minOrderAmount = minOrderAmount; }
    
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    
    @Override
    public String toString() {
        return "Merchant{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", address='" + address + '\'' +
                ", status=" + status +
                '}';
    }
}