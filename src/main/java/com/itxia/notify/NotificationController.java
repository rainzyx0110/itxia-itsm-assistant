package com.itxia.notify;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {
    private final NotificationService notifications;

    NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    Result<Page> list(@RequestParam(defaultValue = "30") int limit, @AuthenticationPrincipal Jwt jwt) {
        long userId = CurrentUser.from(jwt).id();
        return Result.ok(new Page(notifications.unread(userId), notifications.list(userId, limit)));
    }

    @GetMapping("/unread-count")
    Result<Map<String, Long>> unread(@AuthenticationPrincipal Jwt jwt) {
        long userId = CurrentUser.from(jwt).id();
        return Result.ok(Map.of("unread", notifications.unread(userId)));
    }

    @PostMapping("/{id}/read")
    Result<Void> read(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        notifications.markRead(id, CurrentUser.from(jwt).id());
        return Result.ok(null);
    }

    @PostMapping("/read-all")
    Result<Void> readAll(@AuthenticationPrincipal Jwt jwt) {
        notifications.markAllRead(CurrentUser.from(jwt).id());
        return Result.ok(null);
    }

    @GetMapping("/stream")
    SseEmitter stream(@AuthenticationPrincipal Jwt jwt) {
        AuthUser user = CurrentUser.from(jwt);
        return notifications.subscribe(user.id());
    }

    record Page(long unread, java.util.List<NotificationService.NotificationRow> items) {
    }
}
