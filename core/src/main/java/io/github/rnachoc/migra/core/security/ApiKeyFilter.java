package io.github.rnachoc.migra.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads the API key of a request from the header {@code X-Api-Key}. A request without a valid key goes on as nobody,
 * and the rules in {@link SecurityConfiguration} refuse it.
 *
 * @author Ignacio Rodriguez Caro
 */
class ApiKeyFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Api-Key";

    private final ApiKeys keys;

    /** Creates it for a list of keys. */
    ApiKeyFilter(ApiKeys keys) {
        this.keys = keys;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key != null) {
            keys.find(key).ifPresent(ApiKeyFilter::signIn);
        }
        chain.doFilter(request, response);
    }

    /** Remembers the owner for the rest of the request. */
    private static void signIn(ApiKeys.Owner owner) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(owner.name(), null,
                AuthorityUtils.createAuthorityList("ROLE_" + owner.role())));
        SecurityContextHolder.setContext(context);
    }
}
