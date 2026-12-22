package com.itxia.ticket;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class TicketController {
    private final JdbcClient jdbc;

    TicketController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/assets")
    Result<List<Asset>> assets(@AuthenticationPrincipal Jwt caller) {
        return Result.ok(jdbc.sql("""
                SELECT id, asset_no, category, brand, model, status FROM asset_device
                WHERE deleted = FALSE AND (:supervisor OR owner_user_id = :user)
                ORDER BY asset_no LIMIT 100
                """).param("supervisor", role(caller, "SUPERVISOR")).param("user", user(caller))
                .query(Asset.class).list());
    }

    @GetMapping("/tickets")
    Result<List<Ticket>> tickets(@AuthenticationPrincipal Jwt caller) {
        return Result.ok(jdbc.sql("""
                SELECT t.ticket_no, t.title, t.description, t.status, a.asset_no, t.resolution_steps
                FROM ticket_order t LEFT JOIN asset_device a ON a.id = t.asset_id AND a.deleted = FALSE
                WHERE t.deleted = FALSE AND (:supervisor OR t.requester_id = :user
                    OR (:engineer AND (t.assignee_id = :user OR t.status = 'PENDING_ASSIGN')))
                ORDER BY t.created_at DESC, t.id DESC LIMIT 100
                """).param("user", user(caller)).param("supervisor", role(caller, "SUPERVISOR"))
                .param("engineer", role(caller, "ENGINEER")).query(Ticket.class).list());
    }

    @PostMapping("/tickets")
    @Transactional
    Result<String> create(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody NewTicket input) {
        requireRole(caller, "EMPLOYEE");
        if (input.assetId() != null && !jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM asset_device WHERE id = :id AND owner_user_id = :user AND deleted = FALSE)
                """).param("id", input.assetId()).param("user", user(caller)).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本人设备");
        }
        String no = "IT-" + UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ticket_order (ticket_no, title, description, category, priority, requester_id, asset_id,
                                          source_channel)
                VALUES (:no, :title, :description, 'GENERAL', 'P3', :user, :asset, 'WEB')
                """).param("no", no).param("title", input.title().strip())
                .param("description", input.description().strip()).param("user", user(caller))
                .param("asset", input.assetId()).update();
        timeline(no, caller, "CREATED", null, "PENDING_ASSIGN", null);
        return Result.ok(no);
    }

    @PostMapping("/tickets/{no}/claim")
    @Transactional
    Result<Void> claim(@PathVariable String no, @AuthenticationPrincipal Jwt caller) {
        requireRole(caller, "ENGINEER");
        changed(jdbc.sql("""
                UPDATE ticket_order SET status = 'IN_PROGRESS', assignee_id = :user,
                    first_responded_at = CURRENT_TIMESTAMP(6), version = version + 1
                WHERE ticket_no = :no AND status = 'PENDING_ASSIGN' AND assignee_id IS NULL AND deleted = FALSE
                """).param("no", no).param("user", user(caller)).update());
        timeline(no, caller, "CLAIMED", "PENDING_ASSIGN", "IN_PROGRESS", null);
        return Result.ok(null);
    }

    @PostMapping("/tickets/{no}/resolve")
    @Transactional
    Result<Void> resolve(@PathVariable String no, @AuthenticationPrincipal Jwt caller,
                         @Valid @RequestBody Resolution input) {
        requireRole(caller, "ENGINEER");
        changed(jdbc.sql("""
                UPDATE ticket_order SET status = 'RESOLVED', resolution_steps = :steps,
                    resolved_at = CURRENT_TIMESTAMP(6), version = version + 1
                WHERE ticket_no = :no AND status = 'IN_PROGRESS' AND assignee_id = :user AND deleted = FALSE
                """).param("no", no).param("user", user(caller)).param("steps", input.steps().strip()).update());
        timeline(no, caller, "RESOLVED", "IN_PROGRESS", "RESOLVED", input.steps().strip());
        return Result.ok(null);
    }

    @PostMapping("/tickets/{no}/close")
    @Transactional
    Result<Void> close(@PathVariable String no, @AuthenticationPrincipal Jwt caller) {
        requireRole(caller, "EMPLOYEE");
        changed(jdbc.sql("""
                UPDATE ticket_order SET status = 'CLOSED', closed_at = CURRENT_TIMESTAMP(6), version = version + 1
                WHERE ticket_no = :no AND status = 'RESOLVED' AND requester_id = :user AND deleted = FALSE
                """).param("no", no).param("user", user(caller)).update());
        timeline(no, caller, "CLOSED", "RESOLVED", "CLOSED", null);
        return Result.ok(null);
    }

    private void timeline(String no, Jwt caller, String event, String from, String to, String content) {
        jdbc.sql("""
                INSERT INTO ticket_timeline (ticket_id, event_type, from_status, to_status, operator_id,
                                             operator_role, content)
                SELECT id, :event, :from, :to, :user, :role, :content FROM ticket_order WHERE ticket_no = :no
                """).param("no", no).param("event", event).param("from", from).param("to", to)
                .param("user", user(caller)).param("role", caller.getClaimAsString("role"))
                .param("content", content).update();
    }

    private static void changed(int count) {
        if (count != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "工单状态已变化或当前账号无法操作");
        }
    }

    private static long user(Jwt caller) {
        return Long.parseLong(caller.getSubject());
    }

    private static boolean role(Jwt caller, String role) {
        return role.equals(caller.getClaimAsString("role"));
    }

    private static void requireRole(Jwt caller, String role) {
        if (!role(caller, role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权操作");
        }
    }

    record Asset(long id, String assetNo, String category, String brand, String model, String status) {}
    record Ticket(String ticketNo, String title, String description, String status, String assetNo,
                  String resolutionSteps) {}
    record NewTicket(@NotBlank @Size(max = 160) String title, @NotBlank @Size(max = 4000) String description,
                     @Positive Long assetId) {}
    record Resolution(@NotBlank @Size(max = 4000) String steps) {}
}
