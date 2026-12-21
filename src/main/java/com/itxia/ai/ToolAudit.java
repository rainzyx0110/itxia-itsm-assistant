package com.itxia.ai;

import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class ToolAudit {
    private static final Logger LOG = LoggerFactory.getLogger(ToolAudit.class);
    private final JdbcClient jdbc;

    ToolAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    <T> T execute(String traceId, long userId, String name, Supplier<T> action) {
        long start = System.nanoTime();
        boolean success = false;
        try {
            T result = action.get();
            success = true;
            return result;
        } finally {
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            try {
                jdbc.sql("""
                        INSERT INTO ai_tool_audit_log
                            (trace_id, user_id, channel, agent_type, tool_name, success, latency_ms)
                        VALUES (:trace, :user, 'WEB', 'TROUBLESHOOT', :tool, :success, :elapsed)
                        """).param("trace", traceId).param("user", userId).param("tool", name)
                        .param("success", success).param("elapsed", elapsed).update();
            } catch (DataAccessException failure) {
                LOG.warn("排障工具审计写入失败，traceId={}，异常类型={}", traceId, failure.getClass().getSimpleName());
            }
        }
    }
}
