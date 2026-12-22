package com.itxia.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class McpTokenService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcClient jdbc;

    public McpTokenService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public IssuedToken issue(long operatorId, long userId, String label, int expiresInDays) {
        if (expiresInDays < 1 || expiresInDays > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "令牌有效期必须在 1 到 365 天之间");
        }
        if (label == null || label.isBlank() || label.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写令牌用途名称");
        }
        String username = jdbc.sql("SELECT username FROM sys_user WHERE id = :id AND deleted = FALSE")
                .param("id", userId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "绑定用户不存在"));
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String raw = "itx_mcp_" + HexFormat.of().formatHex(random);
        LocalDateTime expiresAt = LocalDateTime.now(ZoneOffset.UTC).plusDays(expiresInDays);
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO sys_mcp_token (token_hash, user_id, label, enabled, expires_at)
                VALUES (:hash, :user, :label, TRUE, :expires)
                """).param("hash", hash(raw)).param("user", userId).param("label", label.strip())
                .param("expires", expiresAt).update(key, "id");
        return new IssuedToken(key.getKey().longValue(), username, label.strip(), raw, expiresAt);
    }

    public Authenticated authenticate(String raw) {
        if (raw == null || raw.length() < 20 || raw.length() > 200) {
            return null;
        }
        String hash = hash(raw);
        var user = jdbc.sql("""
                SELECT u.id, u.username, u.real_name, u.role
                FROM sys_mcp_token t JOIN sys_user u ON u.id = t.user_id AND u.deleted = FALSE
                WHERE t.token_hash = :hash AND t.enabled = TRUE AND t.deleted = FALSE
                  AND t.expires_at > CURRENT_TIMESTAMP(6)
                """).param("hash", hash).query(Authenticated.class).optional().orElse(null);
        if (user != null) {
            jdbc.sql("UPDATE sys_mcp_token SET last_used_at = CURRENT_TIMESTAMP(6) WHERE token_hash = :hash")
                    .param("hash", hash).update();
        }
        return user;
    }

    public List<TokenView> list() {
        return jdbc.sql("""
                SELECT t.id, t.label, t.user_id, u.username, u.real_name, t.enabled, t.expires_at,
                       t.last_used_at, t.created_at
                FROM sys_mcp_token t JOIN sys_user u ON u.id = t.user_id
                WHERE t.deleted = FALSE ORDER BY t.created_at DESC LIMIT 200
                """).query(TokenView.class).list();
    }

    public void revoke(long id) {
        int changed = jdbc.sql("UPDATE sys_mcp_token SET enabled = FALSE WHERE id = :id AND deleted = FALSE")
                .param("id", id).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "MCP 令牌不存在");
        }
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record Authenticated(long id, String username, String realName, String role) {
    }

    public record IssuedToken(long id, String username, String label, String token, LocalDateTime expiresAt) {
    }

    public record TokenView(long id, String label, long userId, String username, String realName, boolean enabled,
                            LocalDateTime expiresAt, LocalDateTime lastUsedAt, LocalDateTime createdAt) {
    }
}
