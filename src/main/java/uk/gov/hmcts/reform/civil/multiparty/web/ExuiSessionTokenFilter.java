package uk.gov.hmcts.reform.civil.multiparty.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;

/**
 * Local stack only: lets a browser that ExUI sent to the PoC screens reach them with the user's own IDAM token.
 *
 * <p>civil-service authenticates every request by its bearer token, which a browser following ExUI's {@code ext:}
 * redirect does not send. ExUI keeps the user's access token in its {@code __auth__} cookie, and cookies are not scoped
 * by port, so on {@code localhost} the browser sends it to this service too. This filter copies it into the
 * {@code Authorization} header for {@code /multiparty/} requests that have none, before Spring Security authenticates
 * them with IDAM as usual. In a deployment the screens would sit in a frontend with its own IDAM session, so this is off
 * unless {@code civil.multiparty-poc.screens.cookie-auth=true}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name = "civil.multiparty-poc.screens.cookie-auth", havingValue = "true")
public class ExuiSessionTokenFilter extends OncePerRequestFilter {

    static final String COOKIE = "__auth__";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/multiparty/") || request.getHeader(HttpHeaders.AUTHORIZATION) != null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        Optional<String> token = Optional.ofNullable(request.getCookies()).stream()
            .flatMap(Arrays::stream)
            .filter(cookie -> COOKIE.equals(cookie.getName()))
            .map(Cookie::getValue)
            .filter(value -> !value.isBlank())
            .findFirst();
        if (token.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        String bearer = token.get().startsWith("Bearer ") ? token.get() : "Bearer " + token.get();
        chain.doFilter(new WithAuthorization(request, bearer), response);
    }

    /** The request with an Authorization header added. */
    private static final class WithAuthorization extends HttpServletRequestWrapper {

        private final String bearer;

        WithAuthorization(HttpServletRequest request, String bearer) {
            super(request);
            this.bearer = bearer;
        }

        @Override
        public String getHeader(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? bearer : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name)
                ? Collections.enumeration(List.of(bearer)) : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = Collections.list(super.getHeaderNames());
            names.add(HttpHeaders.AUTHORIZATION);
            return Collections.enumeration(names);
        }
    }
}
