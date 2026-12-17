package com.ry.ryaiagent.config;

import com.ry.ryaiagent.security.JwtAuthenticationEntryPoint;
import com.ry.ryaiagent.security.JwtAuthenticationFilter;
import com.ry.ryaiagent.security.RateLimitFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import jakarta.servlet.DispatcherType;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 配置
 * - JWT 无状态认证
 * - CORS 白名单（从 application.yml 读取）
 * - 放行登录接口，其余接口需认证
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity  // 启用 @PreAuthorize 方法级权限
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    private final RateLimitFilter rateLimitFilter;

    @Value("${app.auth.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
    private List<String> allowedOrigins;

    @Value("${app.auth.cors.allow-localhost-pattern:true}")
    private boolean allowLocalhostPattern;

    @Value("${app.auth.swagger-public:true}")
    private boolean swaggerPublic;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // CORS 配置（替代原 CorsConfig，统一在 Security 层管理）
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                // 禁用 CSRF（JWT 无状态，不需要 CSRF 保护）
                .csrf(AbstractHttpConfigurer::disable)

                // 无状态 Session
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // 未认证请求处理
                .exceptionHandling(ex ->
                        ex.authenticationEntryPoint(jwtAuthenticationEntryPoint))

                // 接口权限
                .authorizeHttpRequests(auth -> {
                    auth
                        // 放行：SSE 异步 dispatch（Tomcat asyncDispatch 回收时 SecurityContext 丢失，必须放行）
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        // 放行：登录 + 注册接口
                        .requestMatchers("/auth/login", "/auth/register", "/auth/status").permitAll()
                        // Swagger/Knife4j：本地开发 permitAll，生产环境需认证
                        .requestMatchers("/doc.html", "/swagger-ui/**", "/v3/api-docs/**",
                                "/webjars/**", "/swagger-resources/**")
                        .access((authentication, context) -> swaggerPublic
                                ? new AuthorizationDecision(true)
                                : new AuthorizationDecision(false))
                        // 放行：健康检查
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        // 放行：OPTIONS 预检请求
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // 其余接口全部需要认证
                        .anyRequest().authenticated();
                })

                // JWT 过滤器在 UsernamePasswordAuthenticationFilter 之前
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                // 速率限制过滤器在 JWT 之后（需要知道 userId）
                .addFilterAfter(rateLimitFilter, JwtAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // 从配置读取允许的域名
        config.setAllowedOrigins(allowedOrigins);

        // dev profile 下允许任意 localhost:xxxx 端口（避免 vite 端口漂移导致 CORS 失败）
        if (allowLocalhostPattern) {
            config.setAllowedOriginPatterns(List.of("http://localhost:*", "http://127.0.0.1:*"));
        }

        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        // 暴露自定义响应头
        config.setExposedHeaders(List.of("Authorization", "Content-Type"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
