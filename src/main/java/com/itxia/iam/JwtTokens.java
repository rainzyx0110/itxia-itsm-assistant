package com.itxia.iam;

import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
class JwtTokens {
    static final int EXPIRES_IN = 3600;
    private final JwtEncoder encoder;

    JwtTokens(JwtEncoder encoder) {
        this.encoder = encoder;
    }

    SessionView issue(UserRow user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(SecurityConfig.ISSUER)
                .subject(Long.toString(user.id()))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(EXPIRES_IN))
                .claim("role", user.role())
                .claim("username", user.username())
                .claim("name", user.realName())
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new SessionView(user.id(), user.username(), user.realName(), user.role(), token, EXPIRES_IN);
    }

    record UserRow(long id, String username, String realName, String role) {
    }
}
