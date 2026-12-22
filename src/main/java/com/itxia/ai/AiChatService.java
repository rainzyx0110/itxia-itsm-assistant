package com.itxia.ai;

import com.itxia.attachment.ScreenshotAttachments;
import com.itxia.common.AuthUser;
import com.itxia.kb.WikiSearch;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AiChatService {
    private final ConversationService conversations;
    private final Guardrail guardrail;
    private final RouterAgent router;
    private final TroubleshootAgent troubleshoot;
    private final TicketOpsAgent ticketOps;
    private final ScreenshotAttachments attachments;
    private final ToolAudit audit;

    public AiChatService(ConversationService conversations, Guardrail guardrail, RouterAgent router,
                         TroubleshootAgent troubleshoot, TicketOpsAgent ticketOps,
                         ScreenshotAttachments attachments, ToolAudit audit) {
        this.conversations = conversations;
        this.guardrail = guardrail;
        this.router = router;
        this.troubleshoot = troubleshoot;
        this.ticketOps = ticketOps;
        this.attachments = attachments;
        this.audit = audit;
    }

    public ChatResponse chat(AuthUser actor, ChatRequest input) {
        String message = input.message() == null ? "" : input.message().strip();
        List<Long> ids = attachmentIds(input);
        if (message.isBlank() && ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入故障描述或上传故障截图");
        }
        List<ScreenshotAttachments.AttachmentInfo> attachmentInfos = ids.isEmpty() ? List.of()
                : attachments.infos(actor.id(), ids);
        if (message.isBlank() && attachmentInfos.stream().allMatch(info ->
                info.errorCodes().isEmpty() && (info.text() == null || info.text().isBlank()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "未识别到故障码或文字，请补充故障描述");
        }
        ConversationService.ConversationRow conversation = conversations.ensure(actor.id(),
                input.conversationId(), message);
        String conversationId = conversation.conversationId();
        ConversationService.Slot slot = conversations.slot(conversationId, actor.id());
        List<ConversationService.Message> recent = conversations.recentMessages(conversationId, 12);
        conversations.append(conversationId, "USER", message.isBlank() ? "[上传故障截图]" : message);

        String traceId = UUID.randomUUID().toString();
        ToolAudit.Scope routeScope = audit.scope("WEB", actor.id(), conversationId, "ROUTER", traceId);
        List<ToolTrace> traces = new ArrayList<>();
        Optional<String> blocked = guardrail.blocked(message);
        String intent;
        double confidence;
        String reason;
        AgentResult result;
        String mode;
        if (blocked.isPresent()) {
            intent = "OUT_OF_SCOPE";
            confidence = 1.0;
            reason = "触发安全护栏";
            result = new AgentResult("BLOCKED", blocked.get(), List.of(), List.of(), List.of(), false);
            mode = "BLOCKED";
            audit.record(routeScope, "guardrail", "{\"message\":\"<redacted>\"}", "blocked", false, 0,
                    null, null);
            traces.add(new ToolTrace("guardrail", "ROUTER", false, 0, "拦截越权或注入请求"));
        } else {
            long start = System.nanoTime();
            RouterAgent.RouteResult route = router.route(actor, message, slot, !attachmentInfos.isEmpty(), recent);
            intent = route.intent();
            confidence = route.confidence();
            reason = route.reason();
            long routeMs = Math.max(0, (System.nanoTime() - start) / 1_000_000);
            audit.record(routeScope, "agent_route", "{\"messageLength\":" + message.length() + "}",
                    intent + " / " + reason, true, routeMs, null, null);
            traces.add(new ToolTrace("agent_route", "ROUTER", true, routeMs, intent + "：" + reason));
            switch (intent) {
                case "TROUBLESHOOT" -> result = troubleshoot.run(actor, message, attachmentInfos, slot,
                        conversationId);
                case "HYBRID" -> result = ticketOps.run(actor, message, slot, conversationId, true);
                case "TICKET_OPS" -> result = ticketOps.run(actor, message, slot, conversationId, false);
                default -> result = new AgentResult("LOCAL", outOfScope(), List.of(), List.of(), List.of(), false);
            }
            mode = result.mode();
        }
        List<ToolTrace> allTraces = new ArrayList<>(traces);
        allTraces.addAll(result.traces());
        boolean hasTroubleshoot = result.troubleshoot() || "HYBRID".equals(intent)
                || "TROUBLESHOOT".equals(intent);
        conversations.saveSlot(conversationId, slot, hasTroubleshoot, null);
        conversations.append(conversationId, "ASSISTANT", result.answer());
        return new ChatResponse(conversationId, traceId, intent, confidence, reason, mode, result.answer(),
                result.sources(), result.actionCards(), allTraces, slot, hasTroubleshoot);
    }

    public LegacyAnswer legacyTroubleshoot(AuthUser actor, String question, Long attachmentId) {
        List<Long> ids = attachmentId == null ? List.of() : List.of(attachmentId);
        ChatResponse response = chat(actor, new ChatRequest(question, attachmentId, ids, null));
        String mode = "MODEL".equals(response.mode()) ? "MODEL" : "WIKI";
        List<WikiSearch.Article> sources = response.sources() == null ? List.of() : response.sources();
        return new LegacyAnswer(mode, response.answer(), sources);
    }

    private static List<Long> attachmentIds(ChatRequest input) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (input.attachmentId() != null) {
            ids.add(input.attachmentId());
        }
        if (input.attachmentIds() != null) {
            input.attachmentIds().stream().filter(java.util.Objects::nonNull).limit(3).forEach(ids::add);
        }
        if (ids.size() > 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "一次最多使用 3 张故障截图");
        }
        return List.copyOf(ids);
    }

    private static String outOfScope() {
        return "我专注于企业 IT 运维与报修。你可以描述具体故障（如 VPN、打印机、蓝屏或错误码）、"
                + "上传报错截图，也可以查询本人设备、工单进度、催单或验收评价。";
    }

    public record ChatRequest(String message, Long attachmentId, List<Long> attachmentIds, String conversationId) {
    }

    public record ChatResponse(String conversationId, String traceId, String intent, double confidence,
                               String reason, String mode, String answer, List<WikiSearch.Article> sources,
                               List<ActionService.ActionCard> actionCards, List<ToolTrace> toolCalls,
                               ConversationService.Slot slot, boolean hasTroubleshoot) {
    }

    public record LegacyAnswer(String mode, String answer, List<WikiSearch.Article> sources) {
    }
}
