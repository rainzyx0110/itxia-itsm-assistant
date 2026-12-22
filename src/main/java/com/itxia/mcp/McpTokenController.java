package com.itxia.mcp;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/mcp-tokens")
class McpTokenController {
    private final McpTokenService tokens;

    McpTokenController(McpTokenService tokens) {
        this.tokens = tokens;
    }

    @GetMapping
    Result<List<McpTokenService.TokenView>> list() {
        return Result.ok(tokens.list());
    }

    @PostMapping
    Result<McpTokenService.IssuedToken> issue(@Valid @RequestBody IssueInput input,
                                              @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(tokens.issue(Long.parseLong(jwt.getSubject()), input.userId(), input.label(),
                input.expiresInDays()));
    }

    @DeleteMapping("/{id}")
    Result<Void> revoke(@PathVariable long id) {
        tokens.revoke(id);
        return Result.ok(null);
    }

    @GetMapping("/config")
    Result<Map<String, Object>> config() {
        String endpoint = ServletUriComponentsBuilder.fromCurrentContextPath().path("/mcp").build().toUriString();
        return Result.ok(Map.of("mcpServers", Map.of("itxia-itsm", Map.of(
                "type", "http",
                "url", endpoint,
                "headers", Map.of("Authorization", "Bearer <在令牌列表中签发后仅展示一次的 mcp_api_key>")
        ))));
    }

    record IssueInput(@NotNull @Positive Long userId, @NotBlank @Size(max = 100) String label,
                      @Min(1) @Max(365) int expiresInDays) {
    }
}
