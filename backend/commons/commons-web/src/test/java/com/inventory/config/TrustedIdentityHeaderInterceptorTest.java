package com.inventory.config;

import com.inventory.common.TrustedIdentityHeaders;
import com.inventory.common.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrustedIdentityHeaderInterceptorTest {
    private final TrustedIdentityHeaderInterceptor interceptor =
            new TrustedIdentityHeaderInterceptor("internal-test-token");

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void shouldRejectSpoofedIdentityWithoutInternalToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/inventory");
        request.addHeader(TrustedIdentityHeaders.USER_ID, "99");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request, response, new Object());

        assertFalse(allowed);
        assertEquals(401, response.getStatus());
    }

    @Test
    void shouldRestoreTrustedIdentityFromGatewayHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/inventory");
        request.addHeader(TrustedIdentityHeaders.INTERNAL_TOKEN, "internal-test-token");
        request.addHeader(TrustedIdentityHeaders.USER_ID, "10");
        request.addHeader(TrustedIdentityHeaders.ROLE_ID, "2");
        request.addHeader(TrustedIdentityHeaders.MERCHANT_ID, "30");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request, response, new Object());

        assertTrue(allowed);
        assertEquals(10L, UserContext.getUserId());
        assertEquals(2L, UserContext.getRoleId());
        assertEquals(30L, UserContext.getMerchantId());
    }
}
