package com.icc.common.security;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.icc.common.error.ErrorCode;
import com.icc.common.jwt.InvalidTokenException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.JwtVerifier;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Servlet filter authenticating requests via Bearer JWT tokens or internal service key headers.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtVerifier verifier;
    private final ErrorResponseWriter errorWriter;
    private final String internalServiceKey;

    /**
     * Creates a filter without an internal service key.
     */
    public JwtAuthenticationFilter(JwtVerifier verifier, ErrorResponseWriter errorWriter) {
        this(verifier, errorWriter, "");
    }

    /**
     * Creates a filter configured with a JWT verifier, error response writer, and optional internal service key.
     */
    public JwtAuthenticationFilter(JwtVerifier verifier, ErrorResponseWriter errorWriter, String internalServiceKey) {
        this.verifier = verifier;
        this.errorWriter = errorWriter;
        this.internalServiceKey = internalServiceKey == null ? "" : internalServiceKey;
    }

    /**
     * Populates {@link SecurityContextHolder} from a verified Bearer JWT or valid {@code /internal/} service key, returning 401 on invalid tokens.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (header == null || !header.startsWith(BEARER)) {
            if (request.getRequestURI().startsWith("/internal/")) {
                String providedKey = request.getHeader(InternalServiceAuth.HEADER);
                if (InternalServiceAuth.matches(internalServiceKey, providedKey)) {
                    UsernamePasswordAuthenticationToken internalAuth = new UsernamePasswordAuthenticationToken(
                            "internal-service", null,
                            List.of(new SimpleGrantedAuthority(InternalServiceAuth.ROLE_INTERNAL_SERVICE)));
                    SecurityContextHolder.getContext().setAuthentication(internalAuth);
                }
            }
            chain.doFilter(request, response);
            return;
        }

        try {
            JwtClaims claims = verifier.verify(header.substring(BEARER.length()));
            List<GrantedAuthority> authorities = new ArrayList<>();
            for (String role : claims.roles()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }
            for (String group : claims.groups()) {
                authorities.add(new SimpleGrantedAuthority("GROUP_" + group));
            }
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(claims, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (InvalidTokenException e) {
            SecurityContextHolder.clearContext();
            errorWriter.write(request, response, ErrorCode.UNAUTHORIZED, "Invalid or expired token");
            return;
        }

        chain.doFilter(request, response);
    }
}
