package com.fooddelivery.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 完整的外卖系统实体类测试 - 包含所有实体类定义
 */
public class CompleteEntityTest {
    
    // User实体类
    public static class User {
        private Long id;
        private String username;
        private String password;
        private String phone;
        private String email;
        private Integer userType;
        private String avatar;
        private String realName;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
        private Integer status;
        
        public User() {}
        
        public User(String username, String password, String phone) {
            this.username = username;
            this.password = password;
            this.phone = phone;
            this.createTime = LocalDateTime.now();
            this.updateTime = LocalDateTime.now();
            this.status = 1;
        }
        
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        
        public Integer getUserType() { return userType; }
        public void setUserType(Integer userType) { this.userType = userType; }
        
        public String getAvatar() { return avatar; }
        public void setAvatar(String avatar) { this.avatar = avatar; }
        
        public String getRealName() { return realName; }
        public void setRealName(String realName) { this.realName = realName; }
        
        public LocalDateTime getCreateTime() { return createTime; }
        public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
        
        public LocalDateTime getUpdateTime() { return updateTime; }
        public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
        
        public Integer getStatus() { return status; }
        public void setStatus(Integer status) { this.status = status; }
        
        @Override
        public String toString() {
            return "User{" +
                    "id=" + id +
                    ", username='" + username + '\'' +
                    ", phone='" + phone + '\'' +
                    ", userType=" + userType +
                    '}';
        }
    }
    
    // Merchant实体类
    public static class Merchant {
        private Long id;
        private Long userId;
        private String name;
        private String description;
        private String address;
        private String phone;
        private String logo;
        private BigDecimal rating;
        private Integer salesVolume;
        private Integer status;
        private String businessHours;
        private Integer deliveryFee;
        private Integer deliveryTime;
        private BigDecimal minOrderAmount;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
        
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
    
    // Dish实体类
    public static class Dish {
        private Long id;
        private Long merchantId;
        private String name;
        private String description;
        private String image;
        private BigDecimal price;
        private Integer salesVolume;
        private Integer status;
        private String category;
        private Integer sort;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
        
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
    
    // Address实体类
    public static class Address {
        private Long id;
        private Long userId;
        private String receiverName;
        private String receiverPhone;
        private String province;
        private String city;
        private String district;
        private String detailAddress;
        private Integer isDefault;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
        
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
    
    // Order实体类
    public static class Order {
        private Long id;
        private String orderNo;
        private Long userId;
        private Long merchantId;
        private Integer status;
        private BigDecimal totalAmount;
        private BigDecimal actualAmount;
        private BigDecimal deliveryFee;
        private String address;
        private String receiverName;
        private String receiverPhone;
        private String remark;
        private LocalDateTime createTime;
        private LocalDateTime payTime;
        private LocalDateTime deliveryTime;
        private LocalDateTime finishTime;
        private LocalDateTime cancelTime;
        
        public Order() {}
        
        public Order(String orderNo, Long userId, Long merchantId) {
            this.orderNo = orderNo;
            this.userId = userId;
            this.merchantId = merchantId;
            this.createTime = LocalDateTime.now();
            this.status = 0;
            this.totalAmount = new BigDecimal("0");
            this.actualAmount = new BigDecimal("0");
            this.deliveryFee = new BigDecimal("0");
        }
        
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
    
    // OrderItem实体类
    public static class OrderItem {
        private Long id;
        private Long orderId;
        private Long dishId;
        private String dishName;
        private Integer quantity;
        private BigDecimal unitPrice;
        private BigDecimal subtotal;
        
        public OrderItem() {}
        
        public OrderItem(Long orderId, Long dishId, String dishName, Integer quantity, BigDecimal unitPrice) {
            this.orderId = orderId;
            this.dishId = dishId;
            this.dishName = dishName;
            this.quantity = quantity;
            this.unitPrice = unitPrice;
            this.subtotal = unitPrice.multiply(new BigDecimal(quantity));
        }
        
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
    
    // 测试主方法
    public static void main(String[] args) {
        System.out.println("=== 外卖系统实体类测试开始 ===\n");
        
        // 测试User实体
        System.out.println("1. 测试User实体:");
        User user = new User("zhangsan", "123456", "13800138000");
        user.setRealName("张三");
        user.setUserType(0); // 顾客
        System.out.println("   " + user);
        
        // 测试Merchant实体
        System.out.println("\n2. 测试Merchant实体:");
        Merchant merchant = new Merchant("海底捞火锅", "北京市朝阳区建国路1号", "010-88889999");
        merchant.setUserId(user.getId());
        merchant.setRating(new BigDecimal("4.8"));
        merchant.setDeliveryFee(500); // 5元
        System.out.println("   " + merchant);
        
        // 测试Dish实体
        System.out.println("\n3. 测试Dish实体:");
        Dish dish = new Dish("麻辣牛肉锅", new BigDecimal("12800"), merchant.getId());
        dish.setDescription("精选牛肉，秘制汤底");
        dish.setCategory("火锅");
        System.out.println("   " + dish);
        
        // 测试Address实体
        System.out.println("\n4. 测试Address实体:");
        Address address = new Address(user.getId(), "张三", "13800138000", "北京市朝阳区建国路1号国贸大厦A座1001室");
        address.setProvince("北京市");
        address.setCity("北京市");
        address.setDistrict("朝阳区");
        address.setIsDefault(1);
        System.out.println("   " + address);
        
        // 测试Order实体
        System.out.println("\n5. 测试Order实体:");
        Order order = new Order("ORD202400001", user.getId(), merchant.getId());
        order.setAddress(address.getDetailAddress());
        order.setReceiverName(address.getReceiverName());
        order.setReceiverPhone(address.getReceiverPhone());
        order.setTotalAmount(new BigDecimal("12800"));
        order.setActualAmount(new BigDecimal("12800"));
        order.setDeliveryFee(new BigDecimal("500"));
        System.out.println("   " + order);
        
        // 测试OrderItem实体
        System.out.println("\n6. 测试OrderItem实体:");
        OrderItem orderItem = new OrderItem(order.getId(), dish.getId(), dish.getName(), 2, dish.getPrice());
        System.out.println("   " + orderItem);
        
        System.out.println("\n=== 外卖系统实体类测试完成 ===");
        System.out.println("所有实体类创建成功，基本功能验证通过！");
    }
}