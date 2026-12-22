package com.itxia.ai;

import com.itxia.common.Result;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/audit")
class AuditController {
    private final JdbcClient jdbc;

    AuditController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/logs")
    Result<List<AuditRow>> logs(@RequestParam(defaultValue = "") String channel,
                                @RequestParam(defaultValue = "") String agentType,
                                @RequestParam(defaultValue = "") String tool,
                                @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(jdbc.sql("""
                SELECT l.id, l.trace_id, l.conversation_id, l.user_id, u.username, u.real_name,
                       l.channel, l.agent_type, l.tool_name, l.args_masked_json, l.result_summary, l.success,
                       l.latency_ms, l.prompt_tokens, l.completion_tokens, l.created_at
                FROM ai_tool_audit_log l JOIN sys_user u ON u.id = l.user_id
                WHERE l.deleted = FALSE AND (:channel = '' OR l.channel = :channel)
                  AND (:agent = '' OR l.agent_type = :agent)
                  AND (:tool = '' OR l.tool_name = :tool)
                ORDER BY l.created_at DESC, l.id DESC LIMIT :limit
                """).param("channel", channel.strip()).param("agent", agentType.strip())
                .param("tool", tool.strip()).param("limit", Math.min(Math.max(limit, 1), 300))
                .query(AuditRow.class).list());
    }

    record AuditRow(long id, String traceId, String conversationId, long userId, String username,
                    String realName, String channel, String agentType, String toolName, String argsMaskedJson,
                    String resultSummary, boolean success, long latencyMs, Integer promptTokens,
                    Integer completionTokens, LocalDateTime createdAt) {
    }
}
