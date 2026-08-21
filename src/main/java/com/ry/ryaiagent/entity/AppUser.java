package com.ry.ryaiagent.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 系统用户实体（纯 POJO，配合 JdbcTemplate 使用）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppUser {

    private UUID id;
    private String username;
    private String passwordHash;
    @Builder.Default
    private UserRole role = UserRole.USER;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
