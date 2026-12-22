package com.itxia.ai;

import com.itxia.common.AuthUser;
import com.itxia.common.Json;
import com.itxia.common.Result;
import com.itxia.ticket.TicketService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;

@Service
@RestController
@RequestMapping("/api/ai/actions")
public class ActionService {
    public static final String SUBMIT_TICKET = "SUBMIT_TICKET";
    public static final String URGE_TICKET = "URGE_TICKET";
    public static final String REVIEW_TICKET = "REVIEW_TICKET";
    private static final int TTL_MINUTES = 5;
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private final JdbcClient jdbc;
    private final Json json;
    private final TicketService tickets;
    private final ConversationService conversations;

    public ActionService(JdbcClient jdbc, Json json, TicketService tickets, ConversationService conversations) {
        this.jdbc = jdbc;
        this.json = json;
        this.tickets = tickets;
        this.conversations = conversations;
    }

    public ActionCard prepare(long userId, String conversationId, String type, String title, String summary,
                              Map<String, Object> data) {
        if (!List.of(SUBMIT_TICKET, URGE_TICKET, REVIEW_TICKET).contains(type)) {
            throw new IllegalArgumentException("不支持的动作类型");
        }
        byte[] random = new byte[24];
        RANDOM.nextBytes(random);
        String token = "act_" + HexFormat.of().formatHex(random);
        LocalDateTime expiresAt = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(TTL_MINUTES);
        jdbc.sql("""
                INSERT INTO ai_action_token (token_hash, user_id, conversation_id, action_type, payload_json,
                                             status, expires_at)
                VALUES (:hash, :user, :conversation, :type, :payload, 'PENDING', :expires)
                """).param("hash", hash(token)).param("user", userId).param("conversation", conversationId)
                .param("type", type).param("payload", json.write(data)).param("expires", expiresAt).update();
        return new ActionCard(token, type, title, summary, data, expiresAt);
    }

    @Transactional
    public ActionResult confirm(String token, long userId, Map<String, Object> overrides) {
        if (token == null || token.length() > 100) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "确认卡片不存在");
        }
        ActionRow action = jdbc.sql("""
                SELECT id, user_id, conversation_id, action_type, payload_json, status, expires_at
                FROM ai_action_token WHERE token_hash = :hash AND user_id = :user AND deleted = FALSE FOR UPDATE
                """).param("hash", hash(token)).param("user", userId).query(ActionRow.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "确认卡片不存在"));
        if (!"PENDING".equals(action.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "确认卡片已处理或已取消");
        }
        if (action.expiresAt().isBefore(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.GONE, "确认卡片已过期，请重新发起");
        }
        int changed = jdbc.sql("""
                UPDATE ai_action_token SET status = 'CONFIRMED', consumed_at = CURRENT_TIMESTAMP(6)
                WHERE id = :id AND status = 'PENDING'
                """).param("id", action.id()).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "确认卡片已处理");
        }
        Map<String, Object> payload = json.read(action.payloadJson(), new TypeReference<Map<String, Object>>() {
        });
        if (overrides != null) {
            merge(payload, overrides, action.actionType());
        }
        AuthUser actor = user(userId);
        Map<String, Object> result = switch (action.actionType()) {
            case SUBMIT_TICKET -> submit(actor, action.conversationId(), payload);
            case URGE_TICKET -> urge(actor, payload);
            case REVIEW_TICKET -> review(actor, payload);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的动作类型");
        };
        return new ActionResult(action.actionType(), "OK", result);
    }

    @Transactional
    public void cancel(String token, long userId) {
        int changed = jdbc.sql("""
                UPDATE ai_action_token SET status = 'CANCELLED'
                WHERE token_hash = :hash AND user_id = :user AND status = 'PENDING' AND deleted = FALSE
                """).param("hash", hash(token)).param("user", userId).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "确认卡片已处理或不存在");
        }
    }

    public Optional<Map<String, Object>> idempotent(long userId, String action, String key) {
        if (key == null || key.isBlank() || key.length() > 128) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT result_json FROM idempotency_record
                WHERE user_id = :user AND action_name = :action AND idempotency_key = :key AND deleted = FALSE
                """).param("user", userId).param("action", action).param("key", key).query(String.class).optional()
                .map(value -> json.read(value, new TypeReference<Map<String, Object>>() {
                }));
    }

    public void remember(long userId, String action, String key, Map<String, Object> result) {
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "idempotencyKey 不能为空且不得超过 128 字符");
        }
        jdbc.sql("""
                INSERT INTO idempotency_record (user_id, channel, action_name, idempotency_key, result_json)
                VALUES (:user, 'MCP', :action, :key, :result)
                """).param("user", userId).param("action", action).param("key", key)
                .param("result", json.write(result)).update();
    }

    private Map<String, Object> submit(AuthUser actor, String conversationId, Map<String, Object> payload) {
        String title = string(payload.get("title"));
        String description = string(payload.get("description"));
        String category = string(payload.get("category"));
        String priority = string(payload.get("priority"));
        Long assetId = longValue(payload.get("assetId"));
        List<Long> attachmentIds = listLong(payload.get("attachmentIds"));
        String context = string(payload.get("aiContextSummary"));
        String ticketNo = tickets.create(actor, new TicketService.CreateInput(title, description, category,
                priority, assetId, attachmentIds, context, "AI"));
        TicketService.TicketDetail detail = tickets.get(ticketNo, actor);
        if (conversationId != null && !conversationId.isBlank()) {
            conversations.linkTicket(conversationId, detail.ticket().id());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ticketNo", ticketNo);
        result.put("status", detail.ticket().status());
        result.put("priority", detail.ticket().priority());
        result.put("category", detail.ticket().category());
        result.put("assigneeName", detail.ticket().assigneeName());
        result.put("message", detail.ticket().assigneeName() == null
                ? "工单已提交并进入抢单池，请等待工程师接单。"
                : "工单已提交，已派单给 " + detail.ticket().assigneeName() + "。");
        return result;
    }

    private Map<String, Object> urge(AuthUser actor, Map<String, Object> payload) {
        String ticketNo = string(payload.get("ticketNo"));
        TicketService.UrgeResult result = tickets.urge(ticketNo, actor);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ticketNo", result.ticketNo());
        data.put("status", result.status());
        data.put("urgeCount", result.urgeCount());
        data.put("escalated", result.escalated());
        data.put("message", result.message());
        return data;
    }

    private Map<String, Object> review(AuthUser actor, Map<String, Object> payload) {
        String ticketNo = string(payload.get("ticketNo"));
        TicketService.ReviewView review = tickets.review(ticketNo, actor, new TicketService.ReviewInput(
                intValue(payload.get("overallScore"), 5), intValue(payload.get("speedScore"), 5),
                intValue(payload.get("qualityScore"), 5), listString(payload.get("tags")),
                string(payload.get("comment"))));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ticketNo", ticketNo);
        data.put("status", "CLOSED");
        data.put("overallScore", review.overallScore());
        data.put("message", "评价已提交，工单已关闭。");
        return data;
    }

    private void merge(Map<String, Object> payload, Map<String, Object> overrides, String type) {
        if (type.equals(SUBMIT_TICKET)) {
            copy(overrides, payload, "title");
            copy(overrides, payload, "description");
            copy(overrides, payload, "category");
            copy(overrides, payload, "priority");
            copy(overrides, payload, "assetId");
            copy(overrides, payload, "attachmentIds");
        } else if (type.equals(REVIEW_TICKET)) {
            copy(overrides, payload, "overallScore");
            copy(overrides, payload, "speedScore");
            copy(overrides, payload, "qualityScore");
            copy(overrides, payload, "tags");
            copy(overrides, payload, "comment");
        }
    }

    private static void copy(Map<String, Object> from, Map<String, Object> to, String key) {
        if (from.containsKey(key)) {
            to.put(key, from.get(key));
        }
    }

    private AuthUser user(long userId) {
        return jdbc.sql("""
                SELECT id, username, real_name AS realName, role FROM sys_user
                WHERE id = :id AND deleted = FALSE
                """).param("id", userId).query(AuthUser.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在"));
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Long longValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数字参数格式无效");
        }
    }

    private static int intValue(Object value, int fallback) {
        Long parsed = longValue(value);
        return parsed == null ? fallback : parsed.intValue();
    }

    private static List<Long> listLong(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Long> result = new ArrayList<>();
        for (Object item : list) {
            Long parsed = longValue(item);
            if (parsed != null) {
                result.add(parsed);
            }
        }
        return result;
    }

    private static List<String> listString(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(String::valueOf).toList();
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @PostMapping("/{token}/confirm")
    Result<ActionResult> confirmEndpoint(@PathVariable String token, @RequestBody(required = false) Map<String, Object> overrides,
                                         @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(confirm(token, Long.parseLong(jwt.getSubject()), overrides));
    }

    @PostMapping("/{token}/cancel")
    Result<Void> cancelEndpoint(@PathVariable String token, @AuthenticationPrincipal Jwt jwt) {
        cancel(token, Long.parseLong(jwt.getSubject()));
        return Result.ok(null);
    }

    public record ActionCard(String token, String type, String title, String summary,
                             Map<String, Object> data, LocalDateTime expiresAt) {
    }

    public record ActionResult(String type, String status, Map<String, Object> data) {
    }

    private record ActionRow(long id, long userId, String conversationId, String actionType, String payloadJson,
                             String status, LocalDateTime expiresAt) {
    }

    private record User(long id, String username, String realName, String role) {
    }
}
