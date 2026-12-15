package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceProperties;
import com.hexiao.zhiyiyunhu.platform.security.ServiceTokenFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ServiceTokenFilterTest {

    private final ServiceTokenFilter filter = new ServiceTokenFilter(
            new AiServiceProperties("http://localhost:8001", "test-service-token", 1000, 1000),
            new ObjectMapper());

    @Test
    void rejectsMissingAndIncorrectTokens() throws Exception {
        for (String token : new String[] {null, "wrong"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/v1/ai/files/1/content");
            if (token != null) {
                request.addHeader(ServiceTokenFilter.HEADER, token);
            }
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(chain.getRequest()).isNull();
            assertThat(response.getContentAsString()).contains("SERVICE_UNAUTHORIZED");
        }
    }

    @Test
    void acceptsValidTokenWithoutBrowserSession() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/ai/report-events");
        request.addHeader(ServiceTokenFilter.HEADER, "test-service-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void doesNotApplyServiceTokenToBrowserApi() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
    }
}
