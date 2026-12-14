package uk.gov.hmcts.reform.civil.multiparty.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ExuiSessionTokenFilterTest {

    private final ExuiSessionTokenFilter filter = new ExuiSessionTokenFilter();

    @Test
    void copiesExuisTokenIntoTheAuthorizationHeaderForTheScreens() throws Exception {
        HttpServletRequest seen = filter(request("/multiparty/cases/1", new Cookie("__auth__", "eyJ.token")));

        assertThat(seen.getHeader("Authorization")).isEqualTo("Bearer eyJ.token");
    }

    @Test
    void leavesOtherPathsAlone() throws Exception {
        HttpServletRequest seen = filter(request("/cases/callbacks/about-to-submit", new Cookie("__auth__", "t")));

        assertThat(seen.getHeader("Authorization")).isNull();
    }

    @Test
    void neverReplacesAHeaderTheCallerSent() throws Exception {
        MockHttpServletRequest request = request("/multiparty/cases/1", new Cookie("__auth__", "cookie"));
        request.addHeader("Authorization", "Bearer header");

        assertThat(filter(request).getHeader("Authorization")).isEqualTo("Bearer header");
    }

    private HttpServletRequest filter(MockHttpServletRequest request) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return (HttpServletRequest) chain.getRequest();
    }

    private static MockHttpServletRequest request(String uri, Cookie cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setCookies(cookie);
        return request;
    }
}
