package com.ry.ryaiagent.repository;

import com.ry.ryaiagent.entity.AppUser;
import com.ry.ryaiagent.entity.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 用户 Repository（JdbcTemplate 实现，与项目现有风格一致）
 */
@Repository
@RequiredArgsConstructor
public class AppUserRepository {

    private final JdbcTemplate jdbcTemplate;

    private final RowMapper<AppUser> rowMapper = (rs, rowNum) -> AppUser.builder()
            .id(rs.getObject("id", UUID.class))
            .username(rs.getString("username"))
            .passwordHash(rs.getString("password_hash"))
            .role(UserRole.valueOf(rs.getString("role")))
            .createdAt(rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null)
            .updatedAt(rs.getTimestamp("updated_at") != null ? rs.getTimestamp("updated_at").toLocalDateTime() : null)
            .build();

    public Optional<AppUser> findByUsername(String username) {
        String sql = "SELECT id, username, password_hash, role, created_at, updated_at FROM app_user WHERE username = ?";
        List<AppUser> results = jdbcTemplate.query(sql, rowMapper, username);
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    public boolean existsByUsername(String username) {
        String sql = "SELECT COUNT(*) FROM app_user WHERE username = ?";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, username);
        return count != null && count > 0;
    }

    public AppUser save(AppUser user) {
        if (user.getId() == null) {
            // INSERT
            UUID id = UUID.randomUUID();
            String sql = "INSERT INTO app_user (id, username, password_hash, role) VALUES (?, ?, ?, ?)";
            jdbcTemplate.update(sql, id, user.getUsername(), user.getPasswordHash(), user.getRole().name());
            user.setId(id);
            return user;
        } else {
            // UPDATE
            String sql = "UPDATE app_user SET password_hash = ?, role = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?";
            jdbcTemplate.update(sql, user.getPasswordHash(), user.getRole().name(), user.getId());
            return user;
        }
    }

    public List<AppUser> findAll() {
        String sql = "SELECT id, username, password_hash, role, created_at, updated_at FROM app_user ORDER BY created_at ASC";
        return jdbcTemplate.query(sql, rowMapper);
    }

    public void deleteByUsername(String username) {
        String sql = "DELETE FROM app_user WHERE username = ?";
        jdbcTemplate.update(sql, username);
    }
}
