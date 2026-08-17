package com.fooddelivery.entity;

import java.time.LocalDateTime;
import java.math.BigDecimal;

/**
 * 菜品实体类 - 菜单项
 */
public class Dish {
    private Long id;
    private Long merchantId; // 关联商家ID
    private String name;
    private String description;
    private String image;
    private BigDecimal price; // 价格（分）
    private Integer salesVolume; // 销量
    private Integer status; // 0-下架, 1-上架
    private String category; // 分类，如 "主食", "饮品", "甜点"
    private Integer sort; // 排序权重
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    
    // 构造函数
    public Dish() {}
    
    public Dish(String name, BigDecimal price, Long merchantId) {
        this.name = name;
        this.price = price;
        this.merchantId = merchantId;
        this.createTime = LocalDateTime.now();
        this.updateTime = LocalDateTime.now();
        this.status = 1;
        this.salesVolume = 0;
        this.sort = 0;
    }
    
    // Getter和Setter方法
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getMerchantId() { return merchantId; }
    public void setMerchantId(Long merchantId) { this.merchantId = merchantId; }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    
    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    
    public Integer getSalesVolume() { return salesVolume; }
    public void setSalesVolume(Integer salesVolume) { this.salesVolume = salesVolume; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    
    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }
    
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    
    @Override
    public String toString() {
        return "Dish{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", price=" + price +
                ", merchantId=" + merchantId +
                '}';
    }
}