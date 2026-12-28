package com.itxia.ai;

import com.itxia.common.Json;
import com.itxia.attachment.ScreenshotAttachments;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ConversationService {
    private final JdbcClient jdbc;
    private final Json json;

    public ConversationService(JdbcClient jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public ConversationRow ensure(long userId, String conversationId, String firstMessage) {
        if (conversationId != null && !conversationId.isBlank()) {
            ConversationRow existing = find(conversationId, userId);
            touch(existing.conversationId());
            return existing;
        }
        String id = UUID.randomUUID().toString();
        String title = firstMessage == null || firstMessage.isBlank() ? "新会话"
                : firstMessage.strip().substring(0, Math.min(80, firstMessage.strip().length()));
        jdbc.sql("""
                INSERT INTO ai_conversation (conversation_id, user_id, title, last_active_at)
                VALUES (:id, :user, :title, CURRENT_TIMESTAMP(6))
                """).param("id", id).param("user", userId).param("title", title).update();
        return find(id, userId);
    }

    public ConversationRow find(String conversationId, long userId) {
        return jdbc.sql("""
                SELECT id, conversation_id, user_id, title, context_slot_json, has_troubleshoot,
                       troubleshoot_outcome, linked_ticket_id, last_active_at, created_at
                FROM ai_conversation WHERE conversation_id = :id AND user_id = :user AND deleted = FALSE
                """).param("id", conversationId).param("user", userId).query(ConversationRow.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在"));
    }

    public Slot slot(String conversationId, long userId) {
        ConversationRow row = find(conversationId, userId);
        if (row.contextSlotJson() == null || row.contextSlotJson().isBlank()) {
            return new Slot();
        }
        try {
            Slot slot = json.read(row.contextSlotJson(), Slot.class);
            slot.sanitizeScreenshotContext();
            return slot;
        } catch (RuntimeException invalid) {
            return new Slot();
        }
    }

    public List<ConversationSummary> list(long userId) {
        return jdbc.sql("""
                SELECT c.id, c.conversation_id, c.title, c.has_troubleshoot, c.troubleshoot_outcome,
                       c.linked_ticket_id, t.ticket_no AS linked_ticket_no, c.last_active_at, c.created_at,
                       (SELECT COUNT(*) FROM spring_ai_chat_memory m WHERE m.conversation_id = c.conversation_id)
                           AS message_count
                FROM ai_conversation c LEFT JOIN ticket_order t ON t.id = c.linked_ticket_id
                WHERE c.user_id = :user AND c.deleted = FALSE
                ORDER BY c.last_active_at DESC, c.id DESC LIMIT 100
                """).param("user", userId).query(ConversationSummary.class).list();
    }

    public ConversationDetail detail(String conversationId, long userId) {
        ConversationRow row = find(conversationId, userId);
        return new ConversationDetail(row, messages(conversationId));
    }

    public List<Message> messages(String conversationId) {
        return jdbc.sql("""
                SELECT content, type, timestamp FROM spring_ai_chat_memory
                WHERE conversation_id = :id ORDER BY timestamp, type LIMIT 200
                """).param("id", conversationId).query(Message.class).list();
    }

    public List<Message> recentMessages(String conversationId, int limit) {
        return jdbc.sql("""
                SELECT content, type, timestamp FROM (
                    SELECT content, type, timestamp FROM spring_ai_chat_memory
                    WHERE conversation_id = :id ORDER BY timestamp DESC LIMIT :limit
                ) recent ORDER BY timestamp
                """).param("id", conversationId).param("limit", Math.min(Math.max(limit, 1), 50))
                .query(Message.class).list();
    }

    public void append(String conversationId, String type, String content) {
        jdbc.sql("""
                INSERT INTO spring_ai_chat_memory (conversation_id, content, type, timestamp)
                VALUES (:id, :content, :type, :timestamp)
                """).param("id", conversationId).param("content", content).param("type", type)
                .param("timestamp", LocalDateTime.now(ZoneOffset.UTC)).update();
        touch(conversationId);
    }

    public void saveSlot(String conversationId, Slot slot, boolean hasTroubleshoot, String outcome) {
        jdbc.sql("""
                UPDATE ai_conversation SET context_slot_json = CAST(:slot AS JSON),
                    has_troubleshoot = has_troubleshoot OR :hasTroubleshoot,
                    troubleshoot_outcome = COALESCE(:outcome, troubleshoot_outcome),
                    last_active_at = CURRENT_TIMESTAMP(6)
                WHERE conversation_id = :id
                """).param("slot", json.write(slot)).param("hasTroubleshoot", hasTroubleshoot)
                .param("outcome", outcome).param("id", conversationId).update();
    }

    public void linkTicket(String conversationId, long ticketId) {
        jdbc.sql("""
                UPDATE ai_conversation SET linked_ticket_id = :ticket,
                    troubleshoot_outcome = CASE WHEN has_troubleshoot THEN 'TICKET_CREATED' ELSE troubleshoot_outcome END,
                    last_active_at = CURRENT_TIMESTAMP(6)
                WHERE conversation_id = :id
                """).param("ticket", ticketId).param("id", conversationId).update();
    }

    @Transactional
    public void markOutcome(String conversationId, long userId, String outcome) {
        if (!"SELF_RESOLVED".equals(outcome)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "会话结果无效");
        }
        find(conversationId, userId);
        int changed = jdbc.sql("""
                UPDATE ai_conversation SET troubleshoot_outcome = :outcome, last_active_at = CURRENT_TIMESTAMP(6)
                WHERE conversation_id = :id AND user_id = :user AND has_troubleshoot = TRUE
                  AND linked_ticket_id IS NULL AND deleted = FALSE
                """).param("outcome", outcome).param("user", userId).param("id", conversationId).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅未转工单的排障会话可以确认解决");
        }
    }

    @Transactional
    public void delete(String conversationId, long userId) {
        ConversationRow row = find(conversationId, userId);
        jdbc.sql("UPDATE ai_conversation SET deleted = TRUE WHERE id = :id").param("id", row.id()).update();
        jdbc.sql("DELETE FROM spring_ai_chat_memory WHERE conversation_id = :id")
                .param("id", conversationId).update();
    }

    private void touch(String conversationId) {
        jdbc.sql("""
                UPDATE ai_conversation SET last_active_at = CURRENT_TIMESTAMP(6),
                    troubleshoot_outcome = NULLIF(troubleshoot_outcome, 'SILENT')
                WHERE conversation_id = :id
                """).param("id", conversationId).update();
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    @Transactional
    public void settleSilentTroubleshoot() {
        jdbc.sql("""
                UPDATE ai_conversation SET troubleshoot_outcome = 'SILENT'
                WHERE deleted = FALSE AND has_troubleshoot = TRUE AND troubleshoot_outcome IS NULL
                  AND linked_ticket_id IS NULL AND last_active_at < DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 30 MINUTE)
                """).update();
    }

    public static class Slot {
        public String activeAssetNo;
        public String faultCategory;
        public String symptomSummary;
        public List<String> triedWikiCodes = new ArrayList<>();
        public List<Long> uploadedAttachmentIds = new ArrayList<>();
        public List<String> ocrExtracts = new ArrayList<>();
        public int troubleshootingRounds;
        public String lastTicketNo;
        public String lastQuestion;

        // Older slots could contain raw OCR in symptomSummary. Only trust typed text and validated codes.
        void sanitizeScreenshotContext() {
            if (uploadedAttachmentIds.isEmpty() && ocrExtracts.isEmpty()) return;
            ocrExtracts = new ArrayList<>(ocrExtracts.stream()
                    .filter(code -> ScreenshotAttachments.codes(code).equals(List.of(code)))
                    .distinct().limit(15).toList());
            symptomSummary = lastQuestion != null && !lastQuestion.isBlank()
                    ? lastQuestion.substring(0, Math.min(500, lastQuestion.length()))
                    : "故障截图" + (ocrExtracts.isEmpty() ? "" : "：" + String.join("、", ocrExtracts));
        }

        public void addCodes(List<String> codes) {
            for (String code : codes) {
                if (code != null && !triedWikiCodes.contains(code)) {
                    triedWikiCodes.add(code);
                }
            }
            if (triedWikiCodes.size() > 10) {
                triedWikiCodes = new ArrayList<>(triedWikiCodes.subList(triedWikiCodes.size() - 10, triedWikiCodes.size()));
            }
        }

        public void addAttachment(Long id, List<String> codes) {
            if (id != null && !uploadedAttachmentIds.contains(id)) {
                uploadedAttachmentIds.add(id);
            }
            if (codes != null) {
                codes.stream().filter(code -> !ocrExtracts.contains(code)).forEach(ocrExtracts::add);
            }
        }
    }

    public record ConversationRow(long id, String conversationId, long userId, String title, String contextSlotJson,
                                  boolean hasTroubleshoot, String troubleshootOutcome, Long linkedTicketId,
                                  LocalDateTime lastActiveAt, LocalDateTime createdAt) {
    }

    public record ConversationSummary(long id, String conversationId, String title, boolean hasTroubleshoot,
                                      String troubleshootOutcome, Long linkedTicketId, String linkedTicketNo,
                                      LocalDateTime lastActiveAt, LocalDateTime createdAt, long messageCount) {
    }

    public record ConversationDetail(ConversationRow conversation, List<Message> messages) {
    }

    public record Message(String content, String type, LocalDateTime timestamp) {
    }
}
