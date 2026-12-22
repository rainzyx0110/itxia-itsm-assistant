package com.itxia.ticket;

import com.itxia.common.AuthUser;
import com.itxia.common.Json;
import com.itxia.common.SettingsService;
import com.itxia.notify.NotificationService;
import com.itxia.sla.SlaService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;

@Service
public class TicketService {
    private static final Logger LOG = LoggerFactory.getLogger(TicketService.class);
    private static final Set<String> CATEGORIES = Set.of(
            "GENERAL", "NETWORK", "SOFTWARE", "HARDWARE", "PRINT", "ACCOUNT", "SECURITY");
    private static final Set<String> PRIORITIES = Set.of("P1", "P2", "P3", "P4");
    private static final Map<String, Double> PRIORITY_WEIGHTS = Map.of("P1", 2.0, "P2", 1.5, "P3", 1.0, "P4", 1.0);
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final JdbcClient jdbc;
    private final NotificationService notifications;
    private final SettingsService settings;
    private final SlaService sla;
    private final Json json;
    private final ApplicationEventPublisher events;
    private final StringRedisTemplate redis;

    public TicketService(JdbcClient jdbc, NotificationService notifications, SettingsService settings,
                         SlaService sla, Json json, ApplicationEventPublisher events,
                         org.springframework.beans.factory.ObjectProvider<StringRedisTemplate> redis) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.settings = settings;
        this.sla = sla;
        this.json = json;
        this.events = events;
        this.redis = redis.getIfAvailable();
    }

    public List<TicketSummary> list(AuthUser actor, String status, String priority, String query) {
        return jdbc.sql("""
                SELECT t.id, t.ticket_no, t.title, t.category, t.priority, t.status,
                       t.requester_id, ru.real_name AS requester_name, t.asset_id, a.asset_no, a.model AS asset_model,
                       t.assignee_id, au.real_name AS assignee_name, t.source_channel, t.urge_count, t.escalated,
                       t.reopen_count, t.response_deadline, t.resolve_deadline, t.first_responded_at,
                       t.resolved_at, t.closed_at, t.sla_paused_at, t.total_paused_seconds,
                       t.response_sla_status, t.resolve_sla_status, t.response_sla_met, t.resolve_sla_met,
                       t.created_at, t.updated_at,
                       CASE WHEN t.response_deadline IS NULL OR t.first_responded_at IS NOT NULL THEN NULL
                            ELSE TIMESTAMPDIFF(SECOND, CURRENT_TIMESTAMP(6), t.response_deadline) END
                           AS response_remaining_seconds,
                       CASE WHEN t.resolve_deadline IS NULL OR t.sla_paused_at IS NOT NULL
                                  OR t.resolved_at IS NOT NULL THEN NULL
                            ELSE TIMESTAMPDIFF(SECOND, CURRENT_TIMESTAMP(6), t.resolve_deadline) END
                           AS resolve_remaining_seconds
                FROM ticket_order t
                JOIN sys_user ru ON ru.id = t.requester_id
                LEFT JOIN sys_user au ON au.id = t.assignee_id
                LEFT JOIN asset_device a ON a.id = t.asset_id AND a.deleted = FALSE
                WHERE t.deleted = FALSE
                  AND (:supervisor = TRUE OR t.requester_id = :user
                       OR (:engineer = TRUE AND (t.assignee_id = :user OR t.status = 'PENDING_ASSIGN')))
                  AND (:status = '' OR t.status = :status)
                  AND (:priority = '' OR t.priority = :priority)
                  AND (:query = '' OR LOCATE(:query, t.ticket_no) > 0 OR LOCATE(:query, t.title) > 0
                       OR LOCATE(:query, t.description) > 0)
                ORDER BY t.created_at DESC, t.id DESC LIMIT 200
                """).param("supervisor", actor.is("SUPERVISOR")).param("engineer", actor.is("ENGINEER"))
                .param("user", actor.id()).param("status", status == null ? "" : status.strip())
                .param("priority", priority == null ? "" : priority.strip())
                .param("query", query == null ? "" : query.strip())
                .query(TicketSummary.class).list();
    }

    public TicketDetail get(String ticketNo, AuthUser actor) {
        TicketSummary summary = summary(ticketNo, actor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "工单不存在"));
        TicketExtra extra = jdbc.sql("""
                SELECT t.description, t.ai_context_summary, t.resolution_root_cause, t.resolution_steps,
                       a.sn AS asset_sn, a.location AS asset_location, a.status AS asset_status,
                       a.warranty_expire_date AS asset_warranty_expire_date,
                       (a.warranty_expire_date IS NOT NULL AND a.warranty_expire_date < CURRENT_DATE)
                           AS asset_warranty_expired
                FROM ticket_order t LEFT JOIN asset_device a ON a.id = t.asset_id AND a.deleted = FALSE
                WHERE t.id = :id
                """).param("id", summary.id()).query(TicketExtra.class).single();
        List<Timeline> timeline = jdbc.sql("""
                SELECT tl.id, tl.event_type, tl.from_status, tl.to_status, tl.operator_id, tl.operator_role,
                       u.real_name AS operator_name, tl.content, tl.extra_json, tl.created_at
                FROM ticket_timeline tl LEFT JOIN sys_user u ON u.id = tl.operator_id
                WHERE tl.ticket_id = :id AND tl.deleted = FALSE ORDER BY tl.created_at, tl.id
                """).param("id", summary.id()).query(Timeline.class).list();
        ReviewView review = jdbc.sql("""
                SELECT id, ticket_id, requester_id, engineer_id, overall_score, speed_score, quality_score,
                       tags_json, comment, created_at
                FROM ticket_review WHERE ticket_id = :id AND deleted = FALSE
                """).param("id", summary.id()).query(ReviewView.class).optional().orElse(null);
        List<AttachmentView> attachments = jdbc.sql("""
                SELECT id, file_name, content_type, file_size, ocr_text, created_at
                FROM sys_attachment WHERE biz_type = 'TICKET_SUBMIT' AND biz_id = :id AND deleted = FALSE
                ORDER BY id
                """).param("id", summary.id()).query(AttachmentView.class).list();
        return new TicketDetail(summary, extra.description(), extra.aiContextSummary(), extra.resolutionRootCause(),
                extra.resolutionSteps(), extra.assetSn(), extra.assetLocation(), extra.assetStatus(),
                extra.assetWarrantyExpireDate(), Boolean.TRUE.equals(extra.assetWarrantyExpired()), review,
                timeline, attachments);
    }

    public Optional<TicketSummary> summary(String ticketNo, AuthUser actor) {
        return jdbc.sql("""
                SELECT t.id, t.ticket_no, t.title, t.category, t.priority, t.status,
                       t.requester_id, ru.real_name AS requester_name, t.asset_id, a.asset_no, a.model AS asset_model,
                       t.assignee_id, au.real_name AS assignee_name, t.source_channel, t.urge_count, t.escalated,
                       t.reopen_count, t.response_deadline, t.resolve_deadline, t.first_responded_at,
                       t.resolved_at, t.closed_at, t.sla_paused_at, t.total_paused_seconds,
                       t.response_sla_status, t.resolve_sla_status, t.response_sla_met, t.resolve_sla_met,
                       t.created_at, t.updated_at,
                       CASE WHEN t.response_deadline IS NULL OR t.first_responded_at IS NOT NULL THEN NULL
                            ELSE TIMESTAMPDIFF(SECOND, CURRENT_TIMESTAMP(6), t.response_deadline) END
                           AS response_remaining_seconds,
                       CASE WHEN t.resolve_deadline IS NULL OR t.sla_paused_at IS NOT NULL
                                  OR t.resolved_at IS NOT NULL THEN NULL
                            ELSE TIMESTAMPDIFF(SECOND, CURRENT_TIMESTAMP(6), t.resolve_deadline) END
                           AS resolve_remaining_seconds
                FROM ticket_order t
                JOIN sys_user ru ON ru.id = t.requester_id
                LEFT JOIN sys_user au ON au.id = t.assignee_id
                LEFT JOIN asset_device a ON a.id = t.asset_id AND a.deleted = FALSE
                WHERE t.ticket_no = :no AND t.deleted = FALSE
                  AND (:supervisor = TRUE OR t.requester_id = :user
                       OR (:engineer = TRUE AND (t.assignee_id = :user OR t.status = 'PENDING_ASSIGN')))
                """).param("no", ticketNo).param("supervisor", actor.is("SUPERVISOR"))
                .param("engineer", actor.is("ENGINEER")).param("user", actor.id())
                .query(TicketSummary.class).optional();
    }

    @Transactional
    public String create(AuthUser actor, CreateInput input) {
        if (!actor.is("EMPLOYEE")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅报修员工可提交工单");
        }
        String title = required(input.title(), 160, "标题");
        String description = required(input.description(), 4000, "故障描述");
        String category = normalizeCategory(input.category());
        String priority = input.priority() == null || input.priority().isBlank() ? "P3" : input.priority().toUpperCase();
        if (!PRIORITIES.contains(priority)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "工单优先级无效");
        }
        if (input.assetId() != null && !jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM asset_device WHERE id = :id AND owner_user_id = :user AND deleted = FALSE)
                """).param("id", input.assetId()).param("user", actor.id()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本人设备");
        }
        String source = input.sourceChannel() == null ? "WEB" : input.sourceChannel().toUpperCase();
        if (!Set.of("WEB", "AI", "MCP").contains(source)) {
            source = "WEB";
        }
        String no = nextTicketNo();
        SlaService.Policy policy = sla.find(priority);
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO ticket_order
                    (ticket_no, title, description, category, priority, requester_id, asset_id, source_channel,
                     ai_context_summary, response_deadline, resolve_deadline)
                VALUES (:no, :title, :description, :category, :priority, :user, :asset, :source, :context,
                        DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL :response MINUTE),
                        DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL :resolve MINUTE))
                """).param("no", no).param("title", title).param("description", description)
                .param("category", category).param("priority", priority).param("user", actor.id())
                .param("asset", input.assetId()).param("source", source)
                .param("context", trimToNull(input.aiContextSummary(), 8000))
                .param("response", policy.responseMinutes()).param("resolve", policy.resolveMinutes())
                .update(key, "id");
        long ticketId = key.getKey().longValue();
        timeline(ticketId, "CREATED", null, "PENDING_ASSIGN", actor, "提交报修工单");
        linkAttachments(actor.id(), input.attachmentIds(), ticketId);
        Long engineerId = null;
        if (settings.autoAssignEnabled()) {
            engineerId = autoAssign(ticketId, category, priority, actor);
        }
        if (engineerId == null) {
            notifications.notifyRole("SUPERVISOR", "TICKET_PENDING",
                    "新工单待派单：" + no, "工单「" + title + "」暂无可用工程师，已进入抢单池。", ticketId);
        }
        return no;
    }

    @Transactional
    public String createForEmployee(long userId, CreateInput input) {
        AuthUser actor = user(userId);
        return create(actor, input);
    }

    private Long autoAssign(long ticketId, String category, String priority, AuthUser actor) {
        List<EngineerCandidate> candidates = jdbc.sql("""
                SELECT u.id, u.username, u.real_name, u.max_load, u.skill_tags_json,
                       COALESCE((SELECT SUM(CASE t.priority WHEN 'P1' THEN 2.0 WHEN 'P2' THEN 1.5 ELSE 1.0 END)
                           FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                             AND t.status IN ('ASSIGNED', 'IN_PROGRESS', 'WAITING_USER')), 0) AS active_load,
                       CAST(COALESCE((SELECT AVG(CASE WHEN t.resolve_sla_met THEN 1.0 ELSE 0.0 END)
                           FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                             AND t.resolve_sla_met IS NOT NULL), 0.8) AS DECIMAL(6,4)) AS sla_rate,
                       CAST(COALESCE((SELECT AVG(r.overall_score) FROM ticket_review r
                           WHERE r.engineer_id = u.id AND r.deleted = FALSE), 4.5) AS DECIMAL(6,4)) AS avg_rating
                FROM sys_user u
                WHERE u.role = 'ENGINEER' AND u.work_status = 'ONLINE' AND u.deleted = FALSE
                """).query(EngineerCandidate.class).list();
        EngineerCandidate best = candidates.stream()
                .filter(candidate -> hasSkill(candidate.skillTagsJson(), category))
                .max(Comparator.comparingDouble(candidate -> score(candidate)))
                .orElse(null);
        if (best == null) {
            return null;
        }
        LocalDateTime now = now();
        if (jdbc.sql("""
                UPDATE ticket_order SET assignee_id = :engineer, status = 'ASSIGNED', version = version + 1
                WHERE id = :id AND status = 'PENDING_ASSIGN' AND assignee_id IS NULL AND deleted = FALSE
                """).param("engineer", best.id()).param("id", ticketId).update() != 1) {
            return null;
        }
        timeline(ticketId, "ASSIGNED", "PENDING_ASSIGN", "ASSIGNED", null,
                "智能派单：" + best.realName() + "（技能组、在手负载、SLA 达标率与满意度综合评分 "
                        + String.format("%.3f", score(best)) + "）");
        notifications.notify(best.id(), "TICKET_ASSIGNED", "新工单已派给你",
                "工单 " + jdbc.sql("SELECT ticket_no FROM ticket_order WHERE id = :id").param("id", ticketId)
                        .query(String.class).single() + " 已自动派单，请及时响应。", ticketId);
        return best.id();
    }

    private double score(EngineerCandidate candidate) {
        double load = Math.min(candidate.activeLoad(), candidate.maxLoad());
        double capacity = candidate.maxLoad() <= 0 ? 0 : Math.max(0, 1 - load / candidate.maxLoad());
        return 0.50 * capacity + 0.30 * candidate.slaRate() + 0.20 * candidate.avgRating() / 5.0;
    }

    private boolean hasSkill(String tagsJson, String category) {
        if ("GENERAL".equals(category)) {
            return true;
        }
        try {
            List<String> tags = tagsJson == null || tagsJson.isBlank() ? List.of()
                    : json.mapper().readValue(tagsJson, new TypeReference<List<String>>() {
                    });
            return tags.contains(category);
        } catch (RuntimeException invalid) {
            LOG.warn("工程师技能标签 JSON 无法解析，按无技能处理");
            return false;
        }
    }

    @Transactional
    public void claim(String ticketNo, AuthUser actor) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        if ("PENDING_ASSIGN".equals(ticket.status()) && ticket.assigneeId() == null) {
            jdbc.sql("UPDATE ticket_order SET assignee_id = :user, version = version + 1 WHERE id = :id")
                    .param("user", actor.id()).param("id", ticket.id()).update();
            startWork(ticket, actor, "CLAIMED", "领取抢单池工单");
            return;
        }
        if ("ASSIGNED".equals(ticket.status()) && Long.valueOf(actor.id()).equals(ticket.assigneeId())) {
            startWork(ticket, actor, "STARTED", "开始处理已派工单");
            return;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "工单状态已变化或不属于当前工程师");
    }

    @Transactional
    public void start(String ticketNo, AuthUser actor) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        if (!"ASSIGNED".equals(ticket.status()) || !Long.valueOf(actor.id()).equals(ticket.assigneeId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅已派单工程师可开始处理");
        }
        startWork(ticket, actor, "STARTED", "开始处理工单");
    }

    private void startWork(Core ticket, AuthUser actor, String event, String content) {
        LocalDateTime now = now();
        LocalDateTime firstResponse = ticket.firstRespondedAt() == null ? now : ticket.firstRespondedAt();
        boolean met = ticket.responseDeadline() == null || !firstResponse.isAfter(ticket.responseDeadline());
        String responseStatus = ticket.firstRespondedAt() == null ? (met ? "MET" : "BREACHED") : ticket.responseSlaStatus();
        Boolean responseMet = ticket.firstRespondedAt() == null ? met : ticket.responseSlaMet();
        jdbc.sql("""
                UPDATE ticket_order SET status = 'IN_PROGRESS', assignee_id = :user,
                    first_responded_at = :first, response_sla_status = :responseStatus,
                    response_sla_met = :responseMet, version = version + 1
                WHERE id = :id
                """).param("user", actor.id()).param("first", firstResponse)
                .param("responseStatus", responseStatus).param("responseMet", responseMet)
                .param("id", ticket.id()).update();
        timeline(ticket.id(), event, ticket.status(), "IN_PROGRESS", actor, content);
        notifications.notify(ticket.requesterId(), "TICKET_STARTED", "工程师已接单：" + ticket.ticketNo(),
                "工程师 " + actor.realName() + " 已开始处理「" + ticket.title() + "」。", ticket.id());
    }

    @Transactional
    public void waiting(String ticketNo, AuthUser actor, String question) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        requireAssignee(ticket, actor);
        if (!Set.of("ASSIGNED", "IN_PROGRESS").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不能挂起等待补充");
        }
        String content = required(question, 2000, "待补充说明");
        LocalDateTime now = now();
        LocalDateTime pausedAt = ticket.slaPausedAt() == null ? now : ticket.slaPausedAt();
        jdbc.sql("""
                UPDATE ticket_order SET status = 'WAITING_USER', sla_paused_at = :paused, version = version + 1
                WHERE id = :id
                """).param("paused", pausedAt).param("id", ticket.id()).update();
        timeline(ticket.id(), "WAITING_USER", ticket.status(), "WAITING_USER", actor, content);
        notifications.notify(ticket.requesterId(), "TICKET_WAITING", "工单需要你补充信息：" + ticket.ticketNo(),
                content, ticket.id());
    }

    @Transactional
    public void reply(String ticketNo, AuthUser actor, String message) {
        Core ticket = lock(ticketNo);
        if (!actor.is("EMPLOYEE") || ticket.requesterId() != actor.id()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅报修员工可补充信息");
        }
        String content = required(message, 4000, "补充内容");
        if (!Set.of("WAITING_USER", "IN_PROGRESS").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前工单状态无需补充信息");
        }
        if ("WAITING_USER".equals(ticket.status())) {
            LocalDateTime now = now();
            SlaResume resumed = resumePaused(ticket, now);
            jdbc.sql("""
                    UPDATE ticket_order SET status = 'IN_PROGRESS', total_paused_seconds = :paused,
                        resolve_deadline = :deadline, resolve_sla_status = :status, sla_paused_at = NULL,
                        version = version + 1 WHERE id = :id
                    """).param("paused", resumed.totalPausedSeconds()).param("deadline", resumed.deadline())
                    .param("status", resumed.status()).param("id", ticket.id()).update();
            timeline(ticket.id(), "USER_REPLY", "WAITING_USER", "IN_PROGRESS", actor, content);
            if (ticket.assigneeId() != null) {
                notifications.notify(ticket.assigneeId(), "TICKET_REPLIED", "员工已补充工单信息：" + ticketNo,
                        content, ticket.id());
            }
        } else {
            timeline(ticket.id(), "USER_REPLY", ticket.status(), ticket.status(), actor, content);
        }
    }

    @Transactional
    public void resume(String ticketNo, AuthUser actor) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        requireAssignee(ticket, actor);
        if (!"WAITING_USER".equals(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅挂起中的工单可恢复处理");
        }
        LocalDateTime now = now();
        SlaResume resumed = resumePaused(ticket, now);
        jdbc.sql("""
                UPDATE ticket_order SET status = 'IN_PROGRESS', total_paused_seconds = :paused,
                    resolve_deadline = :deadline, resolve_sla_status = :status, sla_paused_at = NULL,
                    version = version + 1 WHERE id = :id
                """).param("paused", resumed.totalPausedSeconds()).param("deadline", resumed.deadline())
                .param("status", resumed.status()).param("id", ticket.id()).update();
        timeline(ticket.id(), "RESUMED", "WAITING_USER", "IN_PROGRESS", actor, "恢复处理");
        notifications.notify(ticket.requesterId(), "TICKET_RESUMED", "工单已恢复处理：" + ticketNo,
                "工程师已恢复处理工单「" + ticket.title() + "」。", ticket.id());
    }

    @Transactional
    public void transfer(String ticketNo, AuthUser actor, Long targetEngineerId, String reason) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        requireAssignee(ticket, actor);
        if (!Set.of("ASSIGNED", "IN_PROGRESS").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不能转派");
        }
        String why = required(reason, 1000, "转派原因");
        String toStatus;
        Long newAssignee = targetEngineerId;
        if (targetEngineerId == null) {
            toStatus = "PENDING_ASSIGN";
        } else {
            EngineerName target = engineer(targetEngineerId);
            toStatus = ticket.status();
            newAssignee = target.id();
        }
        jdbc.sql("""
                UPDATE ticket_order SET assignee_id = :assignee, status = :status, version = version + 1
                WHERE id = :id
                """).param("assignee", newAssignee).param("status", toStatus).param("id", ticket.id()).update();
        timeline(ticket.id(), "TRANSFERRED", ticket.status(), toStatus, actor,
                newAssignee == null ? "退回抢单池：" + why : "转派给 " + engineer(newAssignee).realName() + "：" + why);
        if (newAssignee != null) {
            notifications.notify(newAssignee, "TICKET_TRANSFERRED", "工单转派给你：" + ticketNo,
                    actor.realName() + " 转派工单「" + ticket.title() + "」：" + why, ticket.id());
        } else {
            notifications.notifyRole("SUPERVISOR", "TICKET_POOL", "工单退回抢单池：" + ticketNo,
                    actor.realName() + " 退回工单「" + ticket.title() + "」：" + why, ticket.id());
        }
    }

    @Transactional
    public void assign(String ticketNo, Long engineerId, AuthUser actor) {
        requireRole(actor, "SUPERVISOR");
        Core ticket = lock(ticketNo);
        if (Set.of("RESOLVED", "CLOSED", "CANCELLED").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已验收或已关闭的工单不能改派");
        }
        if (engineerId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择目标工程师");
        }
        EngineerName target = engineer(engineerId);
        String toStatus = "PENDING_ASSIGN".equals(ticket.status()) ? "ASSIGNED" : ticket.status();
        jdbc.sql("""
                UPDATE ticket_order SET assignee_id = :assignee, status = :status, version = version + 1
                WHERE id = :id
                """).param("assignee", target.id()).param("status", toStatus).param("id", ticket.id()).update();
        timeline(ticket.id(), ticket.assigneeId() == null ? "ASSIGNED" : "REASSIGNED",
                ticket.status(), toStatus, actor, "主管派单给 " + target.realName());
        notifications.notify(target.id(), "TICKET_ASSIGNED", "主管派单：" + ticketNo,
                "工单「" + ticket.title() + "」已指派给你，优先级 " + ticket.priority() + "。", ticket.id());
        notifications.notify(ticket.requesterId(), "TICKET_ASSIGNED_USER", "工单已分派：" + ticketNo,
                "你的工单已分派给工程师 " + target.realName() + "。", ticket.id());
    }

    @Transactional
    public void resolve(String ticketNo, AuthUser actor, ResolutionInput input) {
        requireRole(actor, "ENGINEER");
        Core ticket = lock(ticketNo);
        requireAssignee(ticket, actor);
        if (!Set.of("ASSIGNED", "IN_PROGRESS", "WAITING_USER").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不能提交处理结果");
        }
        String rootCause = trimToNull(input.rootCause(), 4000);
        String steps = required(input.steps(), 4000, "解决步骤");
        LocalDateTime now = now();
        SlaResume resumed = new SlaResume(0, ticket.resolveDeadline(), ticket.resolveSlaStatus(),
                ticket.totalPausedSeconds());
        if ("WAITING_USER".equals(ticket.status()) && ticket.slaPausedAt() != null) {
            resumed = resumePaused(ticket, now);
        }
        LocalDateTime first = ticket.firstRespondedAt() == null ? now : ticket.firstRespondedAt();
        boolean responseMet = ticket.responseDeadline() == null || !first.isAfter(ticket.responseDeadline());
        String responseStatus = ticket.firstRespondedAt() == null ? (responseMet ? "MET" : "BREACHED") : ticket.responseSlaStatus();
        Boolean responseMetValue = ticket.firstRespondedAt() == null ? responseMet : ticket.responseSlaMet();
        boolean resolveMet = resumed.deadline() == null || !now.isAfter(resumed.deadline());
        jdbc.sql("""
                UPDATE ticket_order SET status = 'RESOLVED', resolution_root_cause = :rootCause,
                    resolution_steps = :steps, resolved_at = :now, first_responded_at = :first,
                    response_sla_met = :responseMet, response_sla_status = :responseStatus,
                    total_paused_seconds = :paused, resolve_deadline = :deadline,
                    resolve_sla_met = :resolveMet, resolve_sla_status = :resolveStatus,
                    sla_paused_at = :now, version = version + 1
                WHERE id = :id
                """).param("rootCause", rootCause).param("steps", steps).param("now", now).param("first", first)
                .param("responseMet", responseMetValue).param("responseStatus", responseStatus)
                .param("paused", resumed.totalPausedSeconds()).param("deadline", resumed.deadline())
                .param("resolveMet", resolveMet).param("resolveStatus", resolveMet ? "MET" : "BREACHED")
                .param("id", ticket.id()).update();
        timeline(ticket.id(), "RESOLVED", ticket.status(), "RESOLVED", actor, steps);
        notifications.notify(ticket.requesterId(), "TICKET_RESOLVED", "工单已解决，请验收：" + ticketNo,
                "工程师 " + actor.realName() + " 已提交处理结果，请验收评价或重新打开。", ticket.id());
        events.publishEvent(new TicketResolvedEvent(ticket.id(), input.kcs() == null || input.kcs()));
    }

    @Transactional
    public void close(String ticketNo, AuthUser actor) {
        Core ticket = lock(ticketNo);
        requireRequester(ticket, actor);
        if (!"RESOLVED".equals(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅待验收工单可关闭");
        }
        LocalDateTime now = now();
        jdbc.sql("""
                UPDATE ticket_order SET status = 'CLOSED', closed_at = :now, sla_paused_at = NULL,
                    version = version + 1 WHERE id = :id
                """).param("now", now).param("id", ticket.id()).update();
        timeline(ticket.id(), "CLOSED", "RESOLVED", "CLOSED", actor, "员工验收关闭");
        if (ticket.assigneeId() != null) {
            notifications.notify(ticket.assigneeId(), "TICKET_CLOSED", "工单已验收关闭：" + ticketNo,
                    "员工已验收关闭工单「" + ticket.title() + "」。", ticket.id());
        }
    }

    @Transactional
    public void reopen(String ticketNo, AuthUser actor, String reason) {
        Core ticket = lock(ticketNo);
        requireRequester(ticket, actor);
        if (!"RESOLVED".equals(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅待验收工单可重新打开");
        }
        String why = required(reason, 1000, "重开原因");
        LocalDateTime now = now();
        SlaResume resumed = resumePaused(ticket, now);
        String nextStatus = ticket.assigneeId() == null ? "PENDING_ASSIGN" : "IN_PROGRESS";
        jdbc.sql("""
                UPDATE ticket_order SET status = :status, resolved_at = NULL, closed_at = NULL,
                    resolve_sla_met = NULL, resolve_sla_status = :slaStatus, total_paused_seconds = :paused,
                    resolve_deadline = :deadline, sla_paused_at = NULL, reopen_count = reopen_count + 1,
                    version = version + 1 WHERE id = :id
                """).param("status", nextStatus).param("slaStatus", resumed.status())
                .param("paused", resumed.totalPausedSeconds()).param("deadline", resumed.deadline())
                .param("id", ticket.id()).update();
        timeline(ticket.id(), "REOPENED", "RESOLVED", nextStatus, actor, why);
        jdbc.sql("""
                UPDATE kb_article_version SET review_status = 'ARCHIVED',
                    review_comment = '因工单返工重开作废'
                WHERE source_ticket_id = :id AND review_status = 'PENDING' AND deleted = FALSE
                """).param("id", ticket.id()).update();
        jdbc.sql("""
                UPDATE kb_article SET status = 'ARCHIVED'
                WHERE source_ticket_id = :id AND status = 'PENDING_REVIEW' AND deleted = FALSE
                """).param("id", ticket.id()).update();
        if (ticket.assigneeId() != null) {
            notifications.notify(ticket.assigneeId(), "TICKET_REOPENED", "工单被重新打开：" + ticketNo,
                    "员工反馈问题未解决：" + why, ticket.id());
        }
        notifications.notifyRole("SUPERVISOR", "TICKET_REOPENED", "工单返工：" + ticketNo,
                "工单「" + ticket.title() + "」被员工重新打开：" + why, ticket.id());
    }

    @Transactional
    public ReviewView review(String ticketNo, AuthUser actor, ReviewInput input) {
        Core ticket = lock(ticketNo);
        requireRequester(ticket, actor);
        if (!"RESOLVED".equals(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅待验收工单可评价");
        }
        if (jdbc.sql("SELECT EXISTS(SELECT 1 FROM ticket_review WHERE ticket_id = :id AND deleted = FALSE)")
                .param("id", ticket.id()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该工单已评价");
        }
        int overall = score(input.overallScore(), "总体星级");
        int speed = score(input.speedScore(), "响应速度");
        int quality = score(input.qualityScore(), "解决质量");
        List<String> tags = input.tags() == null ? List.of() : input.tags().stream()
                .filter(tag -> tag != null && !tag.isBlank()).map(String::strip).distinct().limit(6).toList();
        LocalDateTime now = now();
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO ticket_review
                    (ticket_id, requester_id, engineer_id, overall_score, speed_score, quality_score, tags_json, comment)
                VALUES (:ticket, :requester, :engineer, :overall, :speed, :quality, CAST(:tags AS JSON), :comment)
                """).param("ticket", ticket.id()).param("requester", actor.id())
                .param("engineer", ticket.assigneeId()).param("overall", overall).param("speed", speed)
                .param("quality", quality).param("tags", json.write(tags))
                .param("comment", trimToNull(input.comment(), 1000)).update(key, "id");
        jdbc.sql("""
                UPDATE ticket_order SET status = 'CLOSED', closed_at = :now, sla_paused_at = NULL,
                    version = version + 1 WHERE id = :id
                """).param("now", now).param("id", ticket.id()).update();
        timeline(ticket.id(), "REVIEWED", "RESOLVED", "CLOSED", actor,
                "总体 " + overall + " 星，响应 " + speed + " 星，质量 " + quality + " 星");
        if (ticket.assigneeId() != null) {
            notifications.notify(ticket.assigneeId(), "TICKET_REVIEWED", "收到工单评价：" + ticketNo,
                    "员工给出 " + overall + " 星评价。", ticket.id());
        }
        return jdbc.sql("""
                SELECT id, ticket_id, requester_id, engineer_id, overall_score, speed_score, quality_score,
                       tags_json, comment, created_at FROM ticket_review WHERE id = :id
                """).param("id", key.getKey().longValue()).query(ReviewView.class).single();
    }

    @Transactional
    public UrgeResult urge(String ticketNo, AuthUser actor) {
        Core ticket = lock(ticketNo);
        if (!actor.is("EMPLOYEE") || ticket.requesterId() != actor.id()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅报修员工本人可催单");
        }
        if (!Set.of("PENDING_ASSIGN", "ASSIGNED", "IN_PROGRESS").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不可催单");
        }
        Long elapsed = jdbc.sql("""
                SELECT TIMESTAMPDIFF(SECOND, MAX(created_at), CURRENT_TIMESTAMP(6))
                FROM ticket_timeline WHERE ticket_id = :id AND event_type = 'URGED'
                """).param("id", ticket.id()).query(Long.class).optional().orElse(null);
        if (elapsed != null && elapsed < 1800) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "催单过于频繁，请 30 分钟后再试");
        }
        String redisKey = "urge:cooldown:" + ticket.id();
        try {
            if (redis != null) {
                Boolean acquired = redis.opsForValue().setIfAbsent(redisKey, "1", Duration.ofMinutes(30));
                if (Boolean.FALSE.equals(acquired)) {
                    throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "催单过于频繁，请 30 分钟后再试");
                }
            }
        } catch (ResponseStatusException rateLimited) {
            throw rateLimited;
        } catch (RuntimeException unavailable) {
            LOG.warn("Redis 催单冷却不可用，回退数据库时间线校验");
        }
        int nextCount = ticket.urgeCount() + 1;
        boolean escalated = ticket.urgeCount() >= 1 || nextCount >= 2;
        jdbc.sql("""
                UPDATE ticket_order SET urge_count = urge_count + 1, escalated = :escalated,
                    version = version + 1 WHERE id = :id
                """).param("escalated", escalated).param("id", ticket.id()).update();
        timeline(ticket.id(), "URGED", ticket.status(), ticket.status(), actor,
                nextCount >= 2 ? "员工第 " + nextCount + " 次催单，已升级主管" : "员工催单");
        if (ticket.assigneeId() != null) {
            notifications.notify(ticket.assigneeId(), "TICKET_URGED", "工单被催办：" + ticketNo,
                    "报修员工已第 " + nextCount + " 次催办，请尽快处理。", ticket.id());
        }
        if (nextCount >= 2 || ticket.assigneeId() == null) {
            notifications.notifyRole("SUPERVISOR", "TICKET_ESCALATED", "催单升级：" + ticketNo,
                    "工单「" + ticket.title() + "」已累计催单 " + nextCount + " 次，请协调处理。", ticket.id());
        }
        return new UrgeResult(ticketNo, ticket.status(), nextCount, escalated, 1800,
                nextCount >= 2 ? "催单已升级至运维主管" : "催单已发送给处理工程师");
    }

    @Transactional
    public void cancel(String ticketNo, AuthUser actor) {
        Core ticket = lock(ticketNo);
        requireRequester(ticket, actor);
        if (!Set.of("PENDING_ASSIGN", "ASSIGNED").contains(ticket.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已开始处理的工单不能取消");
        }
        LocalDateTime now = now();
        jdbc.sql("""
                UPDATE ticket_order SET status = 'CANCELLED', closed_at = :now, version = version + 1
                WHERE id = :id
                """).param("now", now).param("id", ticket.id()).update();
        timeline(ticket.id(), "CANCELLED", ticket.status(), "CANCELLED", actor, "员工取消报修");
        if (ticket.assigneeId() != null) {
            notifications.notify(ticket.assigneeId(), "TICKET_CANCELLED", "工单已取消：" + ticketNo,
                    "报修员工已取消工单「" + ticket.title() + "」。", ticket.id());
        }
    }

    public Optional<TicketSummary> latestActive(long userId) {
        AuthUser actor = new AuthUser(userId, "", "", "EMPLOYEE");
        return list(actor, "", "", "").stream()
                .filter(ticket -> !Set.of("CLOSED", "CANCELLED").contains(ticket.status()))
                .findFirst();
    }

    public String progressText(String ticketNo, AuthUser actor) {
        TicketDetail detail = get(ticketNo, actor);
        TicketSummary ticket = detail.ticket();
        StringBuilder text = new StringBuilder();
        text.append(ticket.ticketNo()).append("「").append(ticket.title()).append("」\n")
                .append("状态：").append(ticket.status()).append("；优先级：").append(ticket.priority())
                .append("；分类：").append(ticket.category()).append("。\n");
        if (ticket.assigneeName() != null) {
            text.append("处理工程师：").append(ticket.assigneeName()).append("。\n");
        }
        if (ticket.resolveRemainingSeconds() != null) {
            text.append("SLA 剩余：").append(humanDuration(ticket.resolveRemainingSeconds())).append("。\n");
        } else if ("WAITING_USER".equals(ticket.status())) {
            text.append("SLA 已暂停，等待员工补充信息。\n");
        }
        if (detail.resolutionSteps() != null) {
            text.append("处理结果：").append(detail.resolutionSteps()).append("\n");
        }
        if (detail.timeline() != null && !detail.timeline().isEmpty()) {
            Timeline latest = detail.timeline().getLast();
            text.append("最新进展：").append(latest.content() == null ? latest.eventType() : latest.content());
        }
        return text.toString();
    }

    private SlaResume resumePaused(Core ticket, LocalDateTime now) {
        long paused = 0;
        if (ticket.slaPausedAt() != null) {
            paused = Math.max(0, Duration.between(ticket.slaPausedAt(), now).getSeconds());
        }
        LocalDateTime deadline = ticket.resolveDeadline() == null ? null : ticket.resolveDeadline().plusSeconds(paused);
        long total = ticket.totalPausedSeconds() + paused;
        String status = ticket.resolveSlaStatus();
        if (deadline != null && ticket.firstRespondedAt() != null) {
            SlaService.Policy policy = sla.find(ticket.priority());
            double totalSeconds = Math.max(1, policy.resolveMinutes() * 60.0);
            double elapsed = totalSeconds - Duration.between(now, deadline).getSeconds();
            double percent = elapsed / totalSeconds * 100.0;
            status = percent >= 100 ? "BREACHED" : percent >= policy.warningThresholdPct() ? "WARNING" : "NORMAL";
        }
        return new SlaResume(paused, deadline, status, total);
    }

    private Core lock(String ticketNo) {
        return jdbc.sql("""
                SELECT id, ticket_no, title, category, priority, status, requester_id, asset_id, assignee_id,
                       created_at, response_deadline, resolve_deadline, first_responded_at, resolved_at,
                       closed_at, sla_paused_at, total_paused_seconds, response_sla_status, resolve_sla_status,
                       response_sla_met, resolve_sla_met, urge_count, reopen_count
                FROM ticket_order WHERE ticket_no = :no AND deleted = FALSE FOR UPDATE
                """).param("no", ticketNo).query(Core.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "工单不存在"));
    }

    private AuthUser user(long userId) {
        var row = jdbc.sql("SELECT id, username, real_name, role FROM sys_user WHERE id = :id AND deleted = FALSE")
                .param("id", userId).query(UserRow.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在"));
        return new AuthUser(row.id(), row.username(), row.realName(), row.role());
    }

    private EngineerName engineer(long engineerId) {
        return jdbc.sql("""
                SELECT id, real_name FROM sys_user WHERE id = :id AND role = 'ENGINEER' AND deleted = FALSE
                """).param("id", engineerId).query(EngineerName.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标工程师不存在"));
    }

    private void linkAttachments(long userId, List<Long> attachmentIds, long ticketId) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return;
        }
        for (Long id : attachmentIds.stream().filter(java.util.Objects::nonNull).distinct().limit(5).toList()) {
            int updated = jdbc.sql("""
                    UPDATE sys_attachment SET biz_type = 'TICKET_SUBMIT', biz_id = :ticket
                    WHERE id = :id AND uploader_id = :user AND biz_type = 'CHAT_OCR' AND biz_id IS NULL
                      AND deleted = FALSE
                    """).param("ticket", ticketId).param("id", id).param("user", userId).update();
            if (updated == 0) {
                boolean alreadyLinked = jdbc.sql("""
                        SELECT EXISTS(SELECT 1 FROM sys_attachment WHERE id = :id AND uploader_id = :user
                            AND biz_type = 'TICKET_SUBMIT' AND biz_id = :ticket AND deleted = FALSE)
                        """).param("id", id).param("user", userId).param("ticket", ticketId)
                        .query(Boolean.class).single();
                if (!alreadyLinked) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "截图附件不存在或不属于当前用户");
                }
            }
        }
    }

    private void timeline(long ticketId, String event, String from, String to, AuthUser actor, String content) {
        jdbc.sql("""
                INSERT INTO ticket_timeline
                    (ticket_id, event_type, from_status, to_status, operator_id, operator_role, content)
                VALUES (:ticket, :event, :from, :to, :operator, :role, :content)
                """).param("ticket", ticketId).param("event", event).param("from", from).param("to", to)
                .param("operator", actor == null ? null : actor.id())
                .param("role", actor == null ? null : actor.role())
                .param("content", content).update();
    }

    private String nextTicketNo() {
        String no = "IT-" + LocalDateTime.now(ZoneOffset.UTC).format(NO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        return no;
    }

    private static void requireRole(AuthUser actor, String role) {
        if (!actor.is(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前角色无权执行此操作");
        }
    }

    private static void requireAssignee(Core ticket, AuthUser actor) {
        if (!actor.is("ENGINEER") || ticket.assigneeId() == null || ticket.assigneeId() != actor.id()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅当前负责工程师可操作该工单");
        }
    }

    private static void requireRequester(Core ticket, AuthUser actor) {
        if (!actor.is("EMPLOYEE") || ticket.requesterId() != actor.id()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅报修员工本人可操作该工单");
        }
    }

    private static int score(Integer value, String name) {
        if (value == null || value < 1 || value > 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + "必须在 1 到 5 之间");
        }
        return value;
    }

    private static String normalizeCategory(String value) {
        String category = value == null || value.isBlank() ? "GENERAL" : value.strip().toUpperCase();
        if (!CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "工单分类无效");
        }
        return category;
    }

    private static String required(String value, int max, String name) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + "不能为空");
        }
        String stripped = value.strip();
        if (stripped.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + "内容过长");
        }
        return stripped;
    }

    private static String trimToNull(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }

    private static String humanDuration(long seconds) {
        if (seconds <= 0) {
            return "已超时";
        }
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        return hours > 0 ? hours + " 小时 " + minutes + " 分钟" : minutes + " 分钟";
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    public record CreateInput(String title, String description, String category, String priority, Long assetId,
                              List<Long> attachmentIds, String aiContextSummary, String sourceChannel) {
        public CreateInput(String title, String description, String category, String priority, Long assetId,
                           String aiContextSummary, String sourceChannel) {
            this(title, description, category, priority, assetId, List.of(), aiContextSummary, sourceChannel);
        }
    }

    public record ResolutionInput(String rootCause, String steps, Boolean kcs) {
    }

    public record ReviewInput(Integer overallScore, Integer speedScore, Integer qualityScore, List<String> tags,
                              String comment) {
    }

    public record UrgeResult(String ticketNo, String status, int urgeCount, boolean escalated,
                             int cooldownSeconds, String message) {
    }

    public record TicketSummary(long id, String ticketNo, String title, String category, String priority,
                                String status, long requesterId, String requesterName, Long assetId, String assetNo,
                                String assetModel, Long assigneeId, String assigneeName, String sourceChannel,
                                int urgeCount, boolean escalated, int reopenCount, LocalDateTime responseDeadline,
                                LocalDateTime resolveDeadline, LocalDateTime firstRespondedAt, LocalDateTime resolvedAt,
                                LocalDateTime closedAt, LocalDateTime slaPausedAt, long totalPausedSeconds,
                                String responseSlaStatus, String resolveSlaStatus, Boolean responseSlaMet,
                                Boolean resolveSlaMet, LocalDateTime createdAt, LocalDateTime updatedAt,
                                Long responseRemainingSeconds, Long resolveRemainingSeconds) {
    }

    public record TicketDetail(TicketSummary ticket, String description, String aiContextSummary,
                               String resolutionRootCause, String resolutionSteps, String assetSn,
                               String assetLocation, String assetStatus, java.time.LocalDate assetWarrantyExpireDate,
                               boolean assetWarrantyExpired, ReviewView review, List<Timeline> timeline,
                               List<AttachmentView> attachments) {
    }

    public record Timeline(long id, String eventType, String fromStatus, String toStatus, Long operatorId,
                           String operatorRole, String operatorName, String content, String extraJson,
                           LocalDateTime createdAt) {
    }

    public record ReviewView(long id, long ticketId, long requesterId, Long engineerId, int overallScore,
                             int speedScore, int qualityScore, String tagsJson, String comment,
                             LocalDateTime createdAt) {
    }

    public record AttachmentView(long id, String fileName, String contentType, long fileSize, String ocrText,
                                 LocalDateTime createdAt) {
    }

    public record TicketResolvedEvent(long ticketId, boolean kcsRequested) {
    }

    private record Core(long id, String ticketNo, String title, String category, String priority, String status,
                        long requesterId, Long assetId, Long assigneeId, LocalDateTime createdAt,
                        LocalDateTime responseDeadline, LocalDateTime resolveDeadline, LocalDateTime firstRespondedAt,
                        LocalDateTime resolvedAt, LocalDateTime closedAt, LocalDateTime slaPausedAt,
                        long totalPausedSeconds, String responseSlaStatus, String resolveSlaStatus,
                        Boolean responseSlaMet, Boolean resolveSlaMet, int urgeCount, int reopenCount) {
    }

    private record EngineerCandidate(long id, String username, String realName, int maxLoad, String skillTagsJson,
                                     double activeLoad, double slaRate, double avgRating) {
    }

    private record EngineerName(long id, String realName) {
    }

    private record UserRow(long id, String username, String realName, String role) {
    }

    private record SlaResume(long pausedSeconds, LocalDateTime deadline, String status, long totalPausedSeconds) {
    }

    private record TicketExtra(String description, String aiContextSummary, String resolutionRootCause,
                               String resolutionSteps, String assetSn, String assetLocation, String assetStatus,
                               java.time.LocalDate assetWarrantyExpireDate, Boolean assetWarrantyExpired) {
    }
}
