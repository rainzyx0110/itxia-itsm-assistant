package com.itxia.ai;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai")
class AiController {
    private final AiChatService chat;
    private final TroubleshootAgent troubleshootAgent;

    @GetMapping("/model-status")
    Result<Map<String, String>> modelStatus() {
        return Result.ok(Map.of("lastTroubleshoot", troubleshootAgent.modelStatus()));
    }
    private final ConversationService conversations;

    AiController(AiChatService chat, ConversationService conversations, TroubleshootAgent troubleshootAgent) {
        this.troubleshootAgent = troubleshootAgent;
        this.chat = chat;
        this.conversations = conversations;
    }

    @PostMapping("/chat")
    Result<AiChatService.ChatResponse> chat(@Valid @RequestBody ChatRequest input,
                                            @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(chat.chat(CurrentUser.from(jwt), input.toService()));
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@Valid @RequestBody ChatRequest input, @AuthenticationPrincipal Jwt jwt) {
        AuthUser actor = CurrentUser.from(jwt);
        SseEmitter emitter = new SseEmitter(90_000L);
        CompletableFuture.runAsync(() -> {
            try {
                AiChatService.ChatResponse response = chat.chat(actor, input.toService());
                emitter.send(SseEmitter.event().name("routing").data(Map.of(
                        "intent", response.intent(), "confidence", response.confidence(),
                        "reason", response.reason(), "traceId", response.traceId())));
                for (ToolTrace trace : response.toolCalls()) {
                    emitter.send(SseEmitter.event().name("tool_call").data(trace));
                }
                emitter.send(SseEmitter.event().name("token").data(Map.of("text", response.answer())));
                for (ActionService.ActionCard card : response.actionCards()) {
                    emitter.send(SseEmitter.event().name("action_card").data(card));
                }
                emitter.send(SseEmitter.event().name("done").data(response));
                emitter.complete();
            } catch (IOException failure) {
                emitter.completeWithError(failure);
            } catch (RuntimeException failure) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(Map.of(
                            "message", failure.getMessage() == null ? "AI 服务暂不可用" : failure.getMessage())));
                } catch (IOException ignored) {
                }
                emitter.complete();
            }
        });
        return emitter;
    }

    @PostMapping("/troubleshoot")
    Result<AiChatService.LegacyAnswer> troubleshoot(@Valid @RequestBody LegacyQuestion input,
                                                    @AuthenticationPrincipal Jwt jwt) {
        AuthUser actor = CurrentUser.from(jwt);
        String question = input.question() == null ? "" : input.question().strip();
        if (question.isBlank() && input.attachmentId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入故障描述或上传含错误码的截图");
        }
        return Result.ok(chat.legacyTroubleshoot(actor, question, input.attachmentId()));
    }

    @GetMapping("/conversations")
    Result<List<ConversationService.ConversationSummary>> conversations(@AuthenticationPrincipal Jwt jwt) {
        return Result.ok(conversations.list(CurrentUser.from(jwt).id()));
    }

    @GetMapping("/conversations/{id}")
    Result<ConversationService.ConversationDetail> conversation(@PathVariable String id,
                                                                @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(conversations.detail(id, CurrentUser.from(jwt).id()));
    }

    @DeleteMapping("/conversations/{id}")
    Result<Void> deleteConversation(@PathVariable String id, @AuthenticationPrincipal Jwt jwt) {
        conversations.delete(id, CurrentUser.from(jwt).id());
        return Result.ok(null);
    }

    @PostMapping("/conversations/{id}/outcome")
    Result<Void> outcome(@PathVariable String id, @Valid @RequestBody OutcomeRequest input,
                         @AuthenticationPrincipal Jwt jwt) {
        conversations.markOutcome(id, CurrentUser.from(jwt).id(), input.outcome());
        return Result.ok(null);
    }

    record ChatRequest(@Size(max = 2000) String message, @Positive Long attachmentId,
                       @Size(max = 3) List<@Positive Long> attachmentIds,
                       @Size(max = 36) String conversationId) {
        AiChatService.ChatRequest toService() {
            return new AiChatService.ChatRequest(message, attachmentId, attachmentIds, conversationId);
        }
    }

    record LegacyQuestion(@Size(max = 200) String question, @Positive Long attachmentId) {
    }

    record OutcomeRequest(@NotBlank String outcome) {
    }
}
