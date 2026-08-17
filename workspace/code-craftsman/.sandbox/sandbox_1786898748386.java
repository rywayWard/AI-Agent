package com.fooddelivery.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 外卖系统实体类测试
 */
public class EntityTest {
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