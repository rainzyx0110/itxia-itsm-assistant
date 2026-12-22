package com.itxia.notify;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class NotificationService {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);
    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;
    private final JdbcClient jdbc;
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public NotificationService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void notify(long userId, String type, String title, String content, Long bizId) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO sys_notification (user_id, type, title, content, biz_id)
                VALUES (:user, :type, :title, :content, :biz)
                """).param("user", userId).param("type", type).param("title", title)
                .param("content", content).param("biz", bizId).update(key, "id");
        NotificationRow row = new NotificationRow(key.getKey().longValue(), userId, type, title, content,
                bizId, false, LocalDateTime.now(ZoneOffset.UTC));
        push(userId, row);
    }

    public void notifyRole(String role, String type, String title, String content, Long bizId) {
        List<Long> users = jdbc.sql("""
                SELECT id FROM sys_user WHERE role = :role AND deleted = FALSE
                """).param("role", role).query(Long.class).list();
        for (Long userId : users) {
            notify(userId, type, title, content, bizId);
        }
    }

    public List<NotificationRow> list(long userId, int limit) {
        return jdbc.sql("""
                SELECT id, user_id, type, title, content, biz_id, is_read, created_at
                FROM sys_notification WHERE user_id = :user AND deleted = FALSE
                ORDER BY created_at DESC, id DESC LIMIT :limit
                """).param("user", userId).param("limit", Math.min(Math.max(limit, 1), 100))
                .query(NotificationRow.class).list();
    }

    public long unread(long userId) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM sys_notification
                WHERE user_id = :user AND is_read = FALSE AND deleted = FALSE
                """).param("user", userId).query(Long.class).single();
    }

    public void markRead(long id, long userId) {
        jdbc.sql("""
                UPDATE sys_notification SET is_read = TRUE
                WHERE id = :id AND user_id = :user AND deleted = FALSE
                """).param("id", id).param("user", userId).update();
    }

    public void markAllRead(long userId) {
        jdbc.sql("UPDATE sys_notification SET is_read = TRUE WHERE user_id = :user AND is_read = FALSE")
                .param("user", userId).update();
    }

    public SseEmitter subscribe(long userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        subscribers.computeIfAbsent(userId, key -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove = () -> remove(userId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("connected").data(Map.of("userId", userId)));
        } catch (IOException failure) {
            remove.run();
        }
        return emitter;
    }

    private void remove(long userId, SseEmitter emitter) {
        var list = subscribers.get(userId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                subscribers.remove(userId, list);
            }
        }
    }

    private void push(long userId, NotificationRow row) {
        var list = subscribers.get(userId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : new ArrayList<>(list)) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(row));
            } catch (IOException | RuntimeException failure) {
                remove(userId, emitter);
            }
        }
    }

    @Scheduled(fixedDelay = 20_000)
    void heartbeat() {
        subscribers.forEach((userId, list) -> {
            for (SseEmitter emitter : new ArrayList<>(list)) {
                try {
                    emitter.send(SseEmitter.event().name("heartbeat").data("ping"));
                } catch (IOException | RuntimeException failure) {
                    remove(userId, emitter);
                }
            }
        });
    }

    public record NotificationRow(long id, long userId, String type, String title, String content, Long bizId,
                                  boolean isRead, LocalDateTime createdAt) {
    }
}
