package com.itxia.iam;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@Profile("demo")
class DemoLoginController {
    private static final Set<String> DEMO_USERS = Set.of(
            "employee", "employee2", "engineer", "engineer2", "engineer3", "supervisor");
    private final JdbcClient jdbc;
    private final JwtTokens tokens;

    DemoLoginController(JdbcClient jdbc, JwtTokens tokens) {
        this.jdbc = jdbc;
        this.tokens = tokens;
    }

    @GetMapping("/demo-accounts")
    Result<List<DemoAccount>> accounts() {
        return Result.ok(jdbc.sql("""
                SELECT id, username, real_name, role FROM sys_user
                WHERE username IN ('employee', 'employee2', 'engineer', 'engineer2', 'engineer3', 'supervisor')
                  AND deleted = FALSE ORDER BY FIELD(role, 'EMPLOYEE', 'ENGINEER', 'SUPERVISOR'), id
                """).query(DemoAccount.class).list());
    }

    @PostMapping("/demo-login")
    Result<SessionView> login(@Valid @RequestBody DemoLogin input) {
        if (!DEMO_USERS.contains(input.username())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "演示账号不存在");
        }
        var user = jdbc.sql("""
                SELECT id, username, real_name, role FROM sys_user
                WHERE username = :username AND deleted = FALSE
                """).param("username", input.username()).query(JwtTokens.UserRow.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "演示账号不存在"));
        return Result.ok(tokens.issue(user));
    }

    record DemoAccount(long id, String username, String realName, String role) {
    }

    record DemoLogin(@NotBlank String username) {
    }
}
