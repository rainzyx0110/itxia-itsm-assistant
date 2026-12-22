package com.itxia.sla;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
@RestController
@RequestMapping("/api/sla")
public class SlaService {
    private final JdbcClient jdbc;

    public SlaService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/policies")
    public com.itxia.common.Result<List<Policy>> policies() {
        return com.itxia.common.Result.ok(jdbc.sql("""
                SELECT id, priority, response_minutes, resolve_minutes, warning_threshold_pct, enabled
                FROM sla_policy WHERE deleted = FALSE ORDER BY FIELD(priority, 'P1', 'P2', 'P3', 'P4')
                """).query(Policy.class).list());
    }

    @PutMapping("/policies/{priority}")
    @Transactional
    public com.itxia.common.Result<Policy> update(@PathVariable String priority,
                                                   @Valid @RequestBody PolicyInput input) {
        int changed = jdbc.sql("""
                UPDATE sla_policy SET response_minutes = :response, resolve_minutes = :resolve,
                    warning_threshold_pct = :threshold, enabled = :enabled
                WHERE priority = :priority AND deleted = FALSE
                """).param("priority", priority).param("response", input.responseMinutes())
                .param("resolve", input.resolveMinutes()).param("threshold", input.warningThresholdPct())
                .param("enabled", input.enabled()).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "SLA 策略不存在");
        }
        return com.itxia.common.Result.ok(find(priority));
    }

    public Policy find(String priority) {
        return jdbc.sql("""
                SELECT id, priority, response_minutes, resolve_minutes, warning_threshold_pct, enabled
                FROM sla_policy WHERE priority = :priority AND deleted = FALSE
                """).param("priority", priority).query(Policy.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "SLA 策略未配置"));
    }

    public record Policy(long id, String priority, int responseMinutes, int resolveMinutes,
                         int warningThresholdPct, boolean enabled) {
    }

    record PolicyInput(@Min(1) @Max(10080) int responseMinutes,
                       @Min(1) @Max(43200) int resolveMinutes,
                       @Min(1) @Max(100) int warningThresholdPct, @NotNull Boolean enabled) {
    }
}
