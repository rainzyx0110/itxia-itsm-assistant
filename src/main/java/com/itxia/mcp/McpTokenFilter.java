package com.itxia.mcp;

import com.itxia.common.AuthUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

public class McpTokenFilter extends OncePerRequestFilter {
    public static final String USER_ATTRIBUTE = McpTokenFilter.class.getName() + ".user";
    private final McpTokenService tokens;

    public McpTokenFilter(McpTokenService tokens) {
        this.tokens = tokens;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path.equals("/mcp") || path.startsWith("/mcp/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            reject(response, "MCP 请求需要 Authorization: Bearer <mcp_api_key>");
            return;
        }
        McpTokenService.Authenticated authenticated = tokens.authenticate(header.substring(7).strip());
        if (authenticated == null) {
            reject(response, "MCP 令牌无效、已吊销或已过期");
            return;
        }
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("mcp-token")
                .header("alg", "none")
                .subject(Long.toString(authenticated.id()))
                .claim("role", authenticated.role())
                .claim("username", authenticated.username())
                .claim("name", authenticated.realName())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();
        request.setAttribute(USER_ATTRIBUTE, new AuthUser(authenticated.id(), authenticated.username(),
                authenticated.realName(), authenticated.role()));
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + authenticated.role()));
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(jwt, authorities,
                authenticated.username());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static void reject(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("WWW-Authenticate", "Bearer realm=\"itxia-mcp\"");
        response.getWriter().write("""
                {"code":"MCP_UNAUTHORIZED","message":"%s","data":null}
                """.formatted(message));
    }
}
