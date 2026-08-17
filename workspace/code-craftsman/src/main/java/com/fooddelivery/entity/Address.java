package com.fooddelivery.entity;

import java.time.LocalDateTime;

/**
 * 地址实体类 - 用户收货地址
 */
public class Address {
    private Long id;
    private Long userId; // 关联用户ID
    private String receiverName; // 收货人姓名
    private String receiverPhone; // 收货人电话
    private String province; // 省份
    private String city; // 城市
    private String district; // 区县
    private String detailAddress; // 详细地址
    private Integer isDefault; // 是否默认地址：0-否, 1-是
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    
    // 构造函数
    public Address() {}
    
    public Address(Long userId, String receiverName, String receiverPhone, String detailAddress) {
        this.userId = userId;
        this.receiverName = receiverName;
        this.receiverPhone = receiverPhone;
        this.detailAddress = detailAddress;
        this.createTime = LocalDateTime.now();
        this.updateTime = LocalDateTime.now();
        this.isDefault = 0;
    }
    
    // Getter和Setter方法
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getReceiverName() { return receiverName; }
    public void setReceiverName(String receiverName) { this.receiverName = receiverName; }
    
    public String getReceiverPhone() { return receiverPhone; }
    public void setReceiverPhone(String receiverPhone) { this.receiverPhone = receiverPhone; }
    
    public String getProvince() { return province; }
    public void setProvince(String province) { this.province = province; }
    
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    
    public String getDetailAddress() { return detailAddress; }
    public void setDetailAddress(String detailAddress) { this.detailAddress = detailAddress; }
    
    public Integer getIsDefault() { return isDefault; }
    public void setIsDefault(Integer isDefault) { this.isDefault = isDefault; }
    
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    
    @Override
    public String toString() {
        return "Address{" +
                "id=" + id +
                ", receiverName='" + receiverName + '\'' +
                ", receiverPhone='" + receiverPhone + '\'' +
                ", detailAddress='" + detailAddress + '\'' +
                '}';
    }
}