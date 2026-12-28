package com.itxia.sla;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {
    private final JdbcClient jdbc;

    public DashboardService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Dashboard load() {
        long total = count("SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE");
        long open = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE
                  AND status NOT IN ('CLOSED', 'CANCELLED')
                """);
        long pending = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND status = 'PENDING_ASSIGN'
                """);
        long inProgress = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND status IN ('ASSIGNED', 'IN_PROGRESS')
                """);
        long waiting = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND status = 'WAITING_USER'
                """);
        long resolved = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND status = 'RESOLVED'
                """);
        long closed = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND status = 'CLOSED'
                """);
        long today = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND DATE(created_at) = CURRENT_DATE
                """);
        long escalated = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND escalated = TRUE
                """);
        long breached = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE
                  AND (response_sla_status = 'BREACHED' OR resolve_sla_status = 'BREACHED')
                """);
        long troubleshootSessions = count("""
                SELECT COUNT(*) FROM ai_conversation WHERE deleted = FALSE AND has_troubleshoot = TRUE
                """);
        long selfResolved = count("""
                SELECT COUNT(*) FROM ai_conversation WHERE deleted = FALSE AND has_troubleshoot = TRUE
                  AND troubleshoot_outcome = 'SELF_RESOLVED'
                """);
        long silent = count("""
                SELECT COUNT(*) FROM ai_conversation WHERE deleted = FALSE AND has_troubleshoot = TRUE
                  AND troubleshoot_outcome = 'SILENT'
                """);
        long responseTotal = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND response_sla_met IS NOT NULL
                """);
        long responseMet = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND response_sla_met = TRUE
                """);
        long resolveTotal = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND resolve_sla_met IS NOT NULL
                """);
        long resolveMet = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND resolve_sla_met = TRUE
                """);
        long reviewCount = count("SELECT COUNT(*) FROM ticket_review WHERE deleted = FALSE");
        double avgRating = number("""
                SELECT COALESCE(AVG(overall_score), 0) FROM ticket_review WHERE deleted = FALSE
                """);
        double mtta = number("""
                SELECT COALESCE(AVG(TIMESTAMPDIFF(SECOND, created_at, first_responded_at)), 0)
                FROM ticket_order WHERE deleted = FALSE AND first_responded_at IS NOT NULL
                """);
        double mttr = number("""
                SELECT COALESCE(AVG(GREATEST(0, TIMESTAMPDIFF(SECOND, t.created_at, t.resolved_at)
                    - t.total_paused_seconds)), 0)
                FROM ticket_order t WHERE t.deleted = FALSE AND t.resolved_at IS NOT NULL
                """);
        long resolvedOrClosed = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE
                  AND status IN ('RESOLVED', 'CLOSED')
                """);
        long reopened = count("""
                SELECT COUNT(*) FROM ticket_order WHERE deleted = FALSE AND reopen_count > 0
                """);
        Overview overview = new Overview(total, open, pending, inProgress, waiting, resolved, closed, today,
                escalated, breached, troubleshootSessions, selfResolved, silent,
                percent(selfResolved, troubleshootSessions), responseTotal, responseMet,
                percent(responseMet, responseTotal), resolveTotal, resolveMet, percent(resolveMet, resolveTotal),
                round(mtta), round(mttr), percent(reopened, resolvedOrClosed), round(avgRating), reviewCount);
        return new Dashboard(overview, trends(), categories(), priorities(), engineers(), topDevices());
    }

    public List<EngineerStat> engineers() {
        return jdbc.sql("""
                SELECT u.id, u.username, u.real_name, u.work_status, u.max_load, u.skill_tags_json,
                       COALESCE((SELECT COUNT(*) FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                           AND t.status IN ('ASSIGNED', 'IN_PROGRESS', 'WAITING_USER')), 0) AS active_load,
                       COALESCE((SELECT SUM(CASE t.priority WHEN 'P1' THEN 2.0 WHEN 'P2' THEN 1.5 ELSE 1.0 END)
                           FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                             AND t.status IN ('ASSIGNED', 'IN_PROGRESS', 'WAITING_USER')), 0) AS weighted_load,
                       COALESCE((SELECT COUNT(*) FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                           AND t.status IN ('RESOLVED', 'CLOSED')), 0) AS resolved_count,
                       CAST(COALESCE((SELECT AVG(r.overall_score) FROM ticket_review r
                           WHERE r.engineer_id = u.id AND r.deleted = FALSE), 0) AS DECIMAL(6,3)) AS avg_rating,
                       CAST(COALESCE((SELECT AVG(CASE WHEN t.resolve_sla_met THEN 1.0 ELSE 0.0 END)
                           FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                             AND t.resolve_sla_met IS NOT NULL), 0) AS DECIMAL(6,4)) AS resolve_sla_rate
                FROM sys_user u
                WHERE u.role = 'ENGINEER' AND u.deleted = FALSE
                ORDER BY u.id
                """).query(EngineerStat.class).list();
    }

    private List<Trend> trends() {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
        Map<String, Long> created = dayCounts("""
                SELECT DATE_FORMAT(created_at, '%Y-%m-%d') day, COUNT(*) value FROM ticket_order
                WHERE deleted = FALSE AND created_at >= DATE_SUB(CURRENT_DATE, INTERVAL 13 DAY) GROUP BY day
                """);
        Map<String, Long> resolved = dayCounts("""
                SELECT DATE_FORMAT(resolved_at, '%Y-%m-%d') day, COUNT(*) value FROM ticket_order
                WHERE deleted = FALSE AND resolved_at IS NOT NULL
                  AND resolved_at >= DATE_SUB(CURRENT_DATE, INTERVAL 13 DAY) GROUP BY day
                """);
        Map<String, Long> ai = dayCounts("""
                SELECT DATE_FORMAT(created_at, '%Y-%m-%d') day, COUNT(*) value FROM ai_conversation
                WHERE deleted = FALSE AND has_troubleshoot = TRUE AND created_at >= DATE_SUB(CURRENT_DATE, INTERVAL 13 DAY) GROUP BY day
                """);
        Map<String, Long> self = dayCounts("""
                SELECT DATE_FORMAT(created_at, '%Y-%m-%d') day, COUNT(*) value FROM ai_conversation
                WHERE deleted = FALSE AND has_troubleshoot = TRUE AND troubleshoot_outcome = 'SELF_RESOLVED'
                  AND created_at >= DATE_SUB(CURRENT_DATE, INTERVAL 13 DAY) GROUP BY day
                """);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        List<Trend> rows = new ArrayList<>();
        for (int i = 13; i >= 0; i--) {
            String day = today.minusDays(i).format(formatter);
            rows.add(new Trend(day, created.getOrDefault(day, 0L), resolved.getOrDefault(day, 0L),
                    ai.getOrDefault(day, 0L), self.getOrDefault(day, 0L)));
        }
        return rows;
    }

    private Map<String, Long> dayCounts(String sql) {
        Map<String, Long> values = new HashMap<>();
        jdbc.sql(sql).query().listOfRows().forEach(row -> values.put(
                String.valueOf(row.get("day")), ((Number) row.get("value")).longValue()));
        return values;
    }

    private List<NameCount> categories() {
        return jdbc.sql("""
                SELECT category AS name, COUNT(*) AS value FROM ticket_order WHERE deleted = FALSE
                GROUP BY category ORDER BY value DESC
                """).query(NameCount.class).list();
    }

    private List<NameCount> priorities() {
        return jdbc.sql("""
                SELECT priority AS name, COUNT(*) AS value FROM ticket_order WHERE deleted = FALSE
                GROUP BY priority ORDER BY FIELD(priority, 'P1', 'P2', 'P3', 'P4')
                """).query(NameCount.class).list();
    }

    private List<TopDevice> topDevices() {
        return jdbc.sql("""
                SELECT a.asset_no, a.brand, a.model, COUNT(*) AS ticket_count
                FROM ticket_order t JOIN asset_device a ON a.id = t.asset_id
                WHERE t.deleted = FALSE AND a.deleted = FALSE
                GROUP BY a.id, a.asset_no, a.brand, a.model ORDER BY ticket_count DESC, a.asset_no LIMIT 5
                """).query(TopDevice.class).list();
    }

    private long count(String sql) {
        Long value = jdbc.sql(sql).query(Long.class).single();
        return value == null ? 0 : value;
    }

    private double number(String sql) {
        Double value = jdbc.sql(sql).query(Double.class).single();
        return value == null ? 0 : value;
    }

    private static double percent(long part, long total) {
        return total == 0 ? 0 : round(part * 100.0 / total);
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public record Dashboard(Overview overview, List<Trend> trends, List<NameCount> categories,
                            List<NameCount> priorities, List<EngineerStat> engineers,
                            List<TopDevice> topDevices) {
    }

    public record Overview(long totalTickets, long openTickets, long pendingAssign, long inProgress,
                           long waitingUser, long resolvedPending, long closedTickets, long todayTickets,
                           long escalatedTickets, long breachedTickets, long troubleshootSessions,
                           long selfResolvedSessions, long silentSessions, double selfServiceRate, long responseSlaTotal,
                           long responseSlaMet, double responseSlaRate, long resolveSlaTotal,
                           long resolveSlaMet, double resolveSlaRate, double mttaSeconds, double mttrSeconds,
                           double reopenRate, double avgRating, long reviewCount) {
    }

    public record Trend(String date, long created, long resolved, long aiSessions, long selfResolved) {
    }

    public record NameCount(String name, long value) {
    }

    public record EngineerStat(long id, String username, String realName, String workStatus, int maxLoad,
                               String skillTagsJson, long activeLoad, double weightedLoad, long resolvedCount,
                               double avgRating, double resolveSlaRate) {
    }

    public record TopDevice(String assetNo, String brand, String model, long ticketCount) {
    }
}
