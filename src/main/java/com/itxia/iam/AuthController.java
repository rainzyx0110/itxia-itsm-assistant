package com.itxia.iam;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder passwords;
    private final JwtTokens tokens;
    private final String dummyHash;

    AuthController(JdbcClient jdbc, BCryptPasswordEncoder passwords, JwtTokens tokens) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode("unused");
    }

    @PostMapping("/login")
    Result<SessionView> login(@Valid @RequestBody Login input) {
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
        return Result.ok(tokens.issue(new JwtTokens.UserRow(account.id(), account.username(),
                account.realName(), account.role())));
    }

    record Login(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 72) String password) {}
    record User(long id, String username, String passwordHash, String realName, String role) {}
}
