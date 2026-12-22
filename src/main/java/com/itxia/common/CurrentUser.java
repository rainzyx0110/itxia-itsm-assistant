package com.itxia.common;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

public final class CurrentUser {
    private CurrentUser() {
    }

    public static AuthUser from(Jwt jwt) {
        String username = jwt.getClaimAsString("username");
        String realName = jwt.getClaimAsString("name");
        return new AuthUser(Long.parseLong(jwt.getSubject()),
                username == null ? jwt.getSubject() : username,
                realName == null ? "" : realName,
                jwt.getClaimAsString("role"));
    }

    public static AuthUser require() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)
                || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return from(jwt);
    }
}
