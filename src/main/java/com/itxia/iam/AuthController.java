package com.itxia.iam;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final String dummyHash;

    AuthController(JdbcClient jdbc, BCryptPasswordEncoder passwords, JwtEncoder tokens) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode("unused");
    }

    @PostMapping("/login")
    Result<Session> login(@Valid @RequestBody Login input) {
        if (input.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
        }
        var user = jdbc.sql("""
                SELECT id, username, password_hash, real_name, role FROM sys_user
                WHERE username = :username AND deleted = FALSE
                """).param("username", input.username()).query(User.class).optional();
        boolean matches = passwords.matches(input.password(), user.map(User::passwordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
        }
        User account = user.get();
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(Long.toString(account.id()))
                .issuedAt(now).expiresAt(now.plusSeconds(3600)).claim("role", account.role()).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return Result.ok(new Session(token, account.realName(), account.role(), 3600));
    }

    record Login(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 72) String password) {}
    record User(long id, String username, String passwordHash, String realName, String role) {}
    record Session(String accessToken, String realName, String role, int expiresIn) {}
}
