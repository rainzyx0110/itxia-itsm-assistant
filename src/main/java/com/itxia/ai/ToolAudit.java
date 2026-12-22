package com.itxia.ai;

import com.itxia.common.Json;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class ToolAudit {
    private static final Logger LOG = LoggerFactory.getLogger(ToolAudit.class);
    private final JdbcClient jdbc;
    private final Json json;

    public ToolAudit(JdbcClient jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Scope scope(String channel, long userId, String conversationId, String agentType, String traceId) {
        return new Scope(channel, userId, conversationId, agentType, traceId);
    }

    public <T> T execute(Scope scope, String toolName, Object args, Supplier<T> action) {
        long start = System.nanoTime();
        boolean success = false;
        String summary = null;
        try {
            T result = action.get();
            success = true;
            summary = summary(result);
            return result;
        } catch (RuntimeException failure) {
            summary = failure.getClass().getSimpleName();
            throw failure;
        } finally {
            record(scope, toolName, safeArgs(args), summary, success, elapsed(start), null, null);
        }
    }

    public <T> T execute(String traceId, long userId, String name, Supplier<T> action) {
        return execute(scope("WEB", userId, null, "TROUBLESHOOT", traceId), name, null, action);
    }

    public void record(Scope scope, String toolName, String argsJson, String resultSummary, boolean success,
                       long latencyMs, Integer promptTokens, Integer completionTokens) {
        String summary = resultSummary == null ? null
                : resultSummary.length() > 255 ? resultSummary.substring(0, 255) : resultSummary;
        try {
            jdbc.sql("""
                    INSERT INTO ai_tool_audit_log
                        (trace_id, conversation_id, user_id, channel, agent_type, tool_name, args_masked_json,
                         result_summary, success, latency_ms, prompt_tokens, completion_tokens)
                    VALUES (:trace, :conversation, :user, :channel, :agent, :tool, :args, :summary, :success,
                            :elapsed, :prompt, :completion)
                    """).param("trace", scope.traceId()).param("conversation", scope.conversationId())
                    .param("user", scope.userId()).param("channel", scope.channel())
                    .param("agent", scope.agentType()).param("tool", toolName)
                    .param("args", argsJson).param("summary", summary).param("success", success)
                    .param("elapsed", latencyMs).param("prompt", promptTokens)
                    .param("completion", completionTokens).update();
        } catch (DataAccessException failure) {
            LOG.warn("工具审计写入失败，traceId={}，异常类型={}", scope.traceId(), failure.getClass().getSimpleName());
        }
    }

    private String safeArgs(Object args) {
        if (args == null) {
            return null;
        }
        try {
            if (args instanceof Map<?, ?> map) {
                Map<String, Object> masked = new LinkedHashMap<>();
                map.forEach((key, value) -> {
                    String name = String.valueOf(key);
                    boolean sensitive = name.toLowerCase().matches(".*(password|token|secret|authorization).*");
                    masked.put(name, sensitive ? "***" : value);
                });
                return json.write(masked);
            }
            return json.write(args);
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private String summary(Object result) {
        if (result == null) {
            return "null";
        }
        String value = result instanceof String text ? text : json.write(result);
        return value;
    }

    private static long elapsed(long start) {
        return Math.max(0, (System.nanoTime() - start) / 1_000_000);
    }

    public record Scope(String channel, long userId, String conversationId, String agentType, String traceId) {
    }
}
