package com.itxia.iam;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@Profile("demo")
@ConditionalOnProperty(prefix = "itxia", name = "demo-login-enabled", havingValue = "true")
class DemoLoginController {
    private final JdbcClient jdbc;
    private final JwtTokens tokens;
    private final String adminUsername;

    DemoLoginController(JdbcClient jdbc, JwtTokens tokens,
                        @Value("${itxia.demo-admin-username:qianyu}") String adminUsername) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.adminUsername = adminUsername;
    }

    @GetMapping("/demo-accounts")
    Result<List<DemoAccount>> accounts() {
        return Result.ok(jdbc.sql("""
                SELECT id, username, real_name, role FROM sys_user
                WHERE username IN ('employee', 'employee2', 'engineer', 'engineer2', 'engineer3',
                                   'supervisor', :adminUsername)
                  AND deleted = FALSE ORDER BY FIELD(role, 'SUPERVISOR', 'ENGINEER', 'EMPLOYEE'), id
                """).param("adminUsername", adminUsername).query(DemoAccount.class).list());
    }

    @PostMapping("/demo-login")
    Result<SessionView> login(@Valid @RequestBody DemoLogin input) {
        if (!List.of("employee", "employee2", "engineer", "engineer2", "engineer3", "supervisor",
                adminUsername).contains(input.username())) {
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
