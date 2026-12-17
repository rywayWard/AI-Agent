package com.ry.ryaiagent.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

class RateLimitFilterTest {
    @Test
    void localQuotaEmitsRetryAfterAndDoesNotChargeAnotherUser() throws Exception {
        var provider = new DefaultListableBeanFactory().getBeanProvider(StringRedisTemplate.class);
        var filter = new RateLimitFilter("local", "test:", provider);
        ReflectionTestUtils.setField(filter, "enabled", true);
        ReflectionTestUtils.setField(filter, "rateLimit", 1);
        try {
            authenticate("first");
            filter.doFilter(request(), new MockHttpServletResponse(), (req, response) -> {});
            var denied = new MockHttpServletResponse();
            filter.doFilter(request(), denied, (req, response) -> fail("quota should be exhausted"));
            assertEquals(429, denied.getStatus());
            assertNotNull(denied.getHeader("Retry-After"));
            authenticate("second");
            var allowed = new MockHttpServletResponse();
            filter.doFilter(request(), allowed, (req, response) -> {});
            assertEquals(200, allowed.getStatus());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static void authenticate(String userId) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of()));
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/api/router/chat/sse");
    }
}
