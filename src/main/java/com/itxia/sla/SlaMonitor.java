package com.itxia.sla;

import com.itxia.notify.NotificationService;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class SlaMonitor {
    private static final Logger LOG = LoggerFactory.getLogger(SlaMonitor.class);
    private final JdbcClient jdbc;
    private final SlaService policies;
    private final NotificationService notifications;

    public SlaMonitor(JdbcClient jdbc, SlaService policies, NotificationService notifications) {
        this.jdbc = jdbc;
        this.policies = policies;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString = "${itxia.sla.monitor-millis:60000}", initialDelayString = "${itxia.sla.monitor-initial-delay:30000}")
    public void check() {
        List<Candidate> candidates = jdbc.sql("""
                SELECT id, ticket_no, title, priority, status, requester_id, assignee_id, first_responded_at,
                       response_deadline, resolve_deadline, response_sla_status, resolve_sla_status,
                       sla_paused_at, resolved_at
                FROM ticket_order
                WHERE deleted = FALSE AND status NOT IN ('CLOSED', 'CANCELLED', 'RESOLVED')
                """).query(Candidate.class).list();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (Candidate ticket : candidates) {
            try {
                SlaService.Policy policy = policies.find(ticket.priority());
                if (!policy.enabled()) {
                    continue;
                }
                monitorResponse(ticket, policy, now);
                monitorResolve(ticket, policy, now);
            } catch (RuntimeException failure) {
                LOG.warn("SLA 巡检跳过工单 {}，异常={}", ticket.ticketNo(), failure.getClass().getSimpleName());
            }
        }
    }

    private void monitorResponse(Candidate ticket, SlaService.Policy policy, LocalDateTime now) {
        if (ticket.firstRespondedAt() != null || ticket.responseDeadline() == null
                || ticket.status().equals("WAITING_USER")) {
            return;
        }
        double total = Math.max(1, policy.responseMinutes() * 60.0);
        double elapsed = total - java.time.Duration.between(now, ticket.responseDeadline()).getSeconds();
        double percent = elapsed / total * 100.0;
        String status = percent >= 100 ? "BREACHED" : percent >= policy.warningThresholdPct() ? "WARNING" : "NORMAL";
        transition(ticket, "response", ticket.responseSlaStatus(), status, policy, now);
    }

    private void monitorResolve(Candidate ticket, SlaService.Policy policy, LocalDateTime now) {
        if (ticket.firstRespondedAt() == null || ticket.resolveDeadline() == null || ticket.slaPausedAt() != null) {
            return;
        }
        double total = Math.max(1, policy.resolveMinutes() * 60.0);
        double elapsed = total - java.time.Duration.between(now, ticket.resolveDeadline()).getSeconds();
        double percent = elapsed / total * 100.0;
        String status = percent >= 100 ? "BREACHED" : percent >= policy.warningThresholdPct() ? "WARNING" : "NORMAL";
        transition(ticket, "resolve", ticket.resolveSlaStatus(), status, policy, now);
    }

    private void transition(Candidate ticket, String stage, String current, String target,
                            SlaService.Policy policy, LocalDateTime now) {
        if (current.equals(target) || target.equals("NORMAL")) {
            return;
        }
        if (List.of("MET", "BREACHED").contains(current) && target.equals("WARNING")) {
            return;
        }
        String column = stage.equals("response") ? "response_sla_status" : "resolve_sla_status";
        int changed = jdbc.sql("UPDATE ticket_order SET " + column + " = :target, updated_at = :now "
                        + "WHERE id = :id AND " + column + " = :current AND deleted = FALSE")
                .param("target", target).param("current", current).param("now", now).param("id", ticket.id())
                .update();
        if (changed != 1) {
            return;
        }
        String stageName = stage.equals("response") ? "响应" : "解决";
        Long notifyUser = ticket.assigneeId();
        if (target.equals("BREACHED") || notifyUser == null) {
            notifications.notifyRole("SUPERVISOR", "SLA_" + target,
                    "SLA " + stageName + "超时预警：" + ticket.ticketNo(),
                    "工单「" + ticket.title() + "」的" + stageName + "SLA 已" + (target.equals("BREACHED") ? "违约" : "接近超时")
                            + "，请立即介入。", ticket.id());
        }
        if (notifyUser != null) {
            notifications.notify(notifyUser, "SLA_" + target,
                    "工单 SLA " + stageName + (target.equals("BREACHED") ? "已违约" : "即将超时") + "：" + ticket.ticketNo(),
                    "请优先处理工单「" + ticket.title() + "」，当前优先级 " + ticket.priority() + "。", ticket.id());
        }
    }

    record Candidate(long id, String ticketNo, String title, String priority, String status, long requesterId,
                     Long assigneeId, LocalDateTime firstRespondedAt, LocalDateTime responseDeadline,
                     LocalDateTime resolveDeadline, String responseSlaStatus, String resolveSlaStatus,
                     LocalDateTime slaPausedAt, LocalDateTime resolvedAt) {
    }
}
