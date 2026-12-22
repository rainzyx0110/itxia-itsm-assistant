package com.itxia.mcp;

import com.itxia.ai.ActionService;
import com.itxia.ai.ToolAudit;
import com.itxia.asset.AssetService;
import com.itxia.common.AuthUser;
import com.itxia.common.Json;
import com.itxia.kb.WikiRetrieval;
import com.itxia.kb.WikiSearch;
import io.modelcontextprotocol.common.McpTransportContext;
import com.itxia.ticket.TicketService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class McpTools {
    public static final String USER_CONTEXT_KEY = "itxia.mcp.user";
    private final WikiRetrieval wiki;
    private final AssetService assets;
    private final TicketService tickets;
    private final ActionService actions;
    private final ToolAudit audit;
    private final Json json;
    private final JdbcClient jdbc;

    public McpTools(WikiRetrieval wiki, AssetService assets, TicketService tickets, ActionService actions,
                    ToolAudit audit, Json json, JdbcClient jdbc) {
        this.wiki = wiki;
        this.assets = assets;
        this.tickets = tickets;
        this.actions = actions;
        this.audit = audit;
        this.json = json;
        this.jdbc = jdbc;
    }

    @McpTool(name = "search_wiki_index",
            description = "检索已发布的企业 IT 排障 SOP 词条，返回最多 5 篇候选摘要",
            annotations = @McpTool.McpAnnotations(title = "检索知识库", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true))
    public String searchWikiIndex(
            McpSyncRequestContext context,
            @McpToolParam(description = "错误码、设备名称或故障关键词", required = true) String query) {
        AuthUser actor = user(context);
        String safeQuery = query == null ? "" : query.strip();
        if (safeQuery.length() > 200) {
            safeQuery = safeQuery.substring(0, 200);
        }
        final String q = safeQuery;
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "search_wiki_index");
        List<WikiSearch.ArticleSummary> result = audit.execute(scope, "search_wiki_index", Map.of("query", q),
                () -> wiki.search(q));
        return json.write(result);
    }

    @McpTool(name = "read_wiki_article", description = "按词条编号读取完整已发布排障 SOP",
            annotations = @McpTool.McpAnnotations(title = "读取知识词条", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true))
    public String readWikiArticle(
            McpSyncRequestContext context,
            @McpToolParam(description = "词条编号，例如 KB-NET-001", required = true) String code) {
        AuthUser actor = user(context);
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "read_wiki_article");
        WikiSearch.Article article = audit.execute(scope, "read_wiki_article", Map.of("code", code == null ? "" : code),
                () -> wiki.read(code == null ? "" : code.strip()).orElse(null));
        if (article == null) {
            return "未找到已发布词条 " + code;
        }
        return json.write(article);
    }

    @McpTool(name = "query_my_assets", description = "查询与当前 MCP 令牌绑定的员工本人名下设备台账",
            annotations = @McpTool.McpAnnotations(title = "查询我的设备", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true))
    public String queryMyAssets(McpSyncRequestContext context) {
        AuthUser actor = user(context);
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "query_my_assets");
        List<AssetService.AssetView> result = audit.execute(scope, "query_my_assets", Map.of(),
                () -> assets.list(actor));
        return json.write(result);
    }

    @McpTool(name = "query_ticket_progress", description = "查询当前员工本人工单状态、处理工程师、SLA 剩余时间与最新进展",
            annotations = @McpTool.McpAnnotations(title = "查询工单进度", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true))
    public String queryTicketProgress(
            McpSyncRequestContext context,
            @McpToolParam(description = "工单编号", required = true) String ticketNo) {
        AuthUser actor = user(context);
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "query_ticket_progress");
        String text = audit.execute(scope, "query_ticket_progress", Map.of("ticketNo", ticketNo == null ? "" : ticketNo),
                () -> tickets.progressText(ticketNo == null ? "" : ticketNo, actor));
        return text;
    }

    @McpTool(name = "submit_ticket",
            description = "提交报修工单。外部 Agent 必须先向用户确认标题、描述、分类、优先级和设备，再传 confirmed=true；"
                    + "同一操作重试时复用 idempotencyKey。",
            annotations = @McpTool.McpAnnotations(title = "提交报修工单", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true))
    @Transactional
    public String submitTicket(
            McpSyncRequestContext context,
            @McpToolParam(description = "报修标题", required = true) String title,
            @McpToolParam(description = "故障描述", required = true) String description,
            @McpToolParam(description = "分类：NETWORK/SOFTWARE/HARDWARE/PRINT/ACCOUNT/SECURITY/GENERAL",
                    required = false) String category,
            @McpToolParam(description = "优先级：P1/P2/P3/P4", required = false) String priority,
            @McpToolParam(description = "本人设备编号，可为空", required = false) String assetNo,
            @McpToolParam(description = "幂等键，同一提交重试必须保持不变", required = true) String idempotencyKey,
            @McpToolParam(description = "用户已在对话中明确确认提交后传 true", required = true) boolean confirmed) {
        AuthUser actor = user(context);
        if (!confirmed) {
            return "尚未提交：请先向用户确认工单标题、描述、分类、优先级和关联设备，再以 confirmed=true 调用。";
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return "尚未提交：必须提供 idempotencyKey。";
        }
        var previous = actions.idempotent(actor.id(), "submit_ticket", idempotencyKey);
        if (previous.isPresent()) {
            return json.write(previous.get());
        }
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "submit_ticket");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        args.put("category", category);
        args.put("priority", priority);
        args.put("assetNo", assetNo);
        args.put("idempotencyKey", idempotencyKey);
        return audit.execute(scope, "submit_ticket", args, () -> {
            try {
                Long assetId = null;
                if (assetNo != null && !assetNo.isBlank()) {
                    AssetService.AssetView asset = assets.list(actor).stream()
                            .filter(item -> item.assetNo().equalsIgnoreCase(assetNo.strip()))
                            .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                                    "设备不在当前员工名下"));
                    assetId = asset.id();
                }
                String ticketNo = tickets.create(actor, new TicketService.CreateInput(title, description,
                        category, priority, assetId, List.of(), null, "MCP"));
                TicketService.TicketSummary ticket = tickets.summary(ticketNo, actor).orElseThrow();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("ticketNo", ticketNo);
                result.put("status", ticket.status());
                result.put("priority", ticket.priority());
                result.put("category", ticket.category());
                result.put("assigneeName", ticket.assigneeName());
                result.put("message", ticket.assigneeName() == null ? "工单已进入抢单池"
                        : "工单已派单给 " + ticket.assigneeName());
                actions.remember(actor.id(), "submit_ticket", idempotencyKey, result);
                return json.write(result);
            } catch (ResponseStatusException failure) {
                return "提交失败：" + failure.getReason();
            }
        });
    }

    @McpTool(name = "urge_ticket",
            description = "催办本人工单。必须先向用户确认，再传 confirmed=true；同一操作重试复用 idempotencyKey。",
            annotations = @McpTool.McpAnnotations(title = "催办工单", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true))
    @Transactional
    public String urgeTicket(
            McpSyncRequestContext context,
            @McpToolParam(description = "工单编号", required = true) String ticketNo,
            @McpToolParam(description = "幂等键", required = true) String idempotencyKey,
            @McpToolParam(description = "用户已确认催单后传 true", required = true) boolean confirmed) {
        AuthUser actor = user(context);
        if (!confirmed) {
            return "尚未催单：请先向用户确认工单号和催单操作，再以 confirmed=true 调用。";
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return "尚未催单：必须提供 idempotencyKey。";
        }
        var previous = actions.idempotent(actor.id(), "urge_ticket", idempotencyKey);
        if (previous.isPresent()) {
            return json.write(previous.get());
        }
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "urge_ticket");
        return audit.execute(scope, "urge_ticket", Map.of("ticketNo", ticketNo == null ? "" : ticketNo), () -> {
            try {
                TicketService.UrgeResult result = tickets.urge(ticketNo, actor);
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("ticketNo", result.ticketNo());
                data.put("urgeCount", result.urgeCount());
                data.put("escalated", result.escalated());
                data.put("message", result.message());
                actions.remember(actor.id(), "urge_ticket", idempotencyKey, data);
                return json.write(data);
            } catch (ResponseStatusException failure) {
                return "催单失败：" + failure.getReason();
            }
        });
    }

    @McpTool(name = "review_ticket",
            description = "评价并验收本人工单（提交后自动关闭）。必须先向用户确认星级和评语，再传 confirmed=true。",
            annotations = @McpTool.McpAnnotations(title = "评价工单", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true))
    @Transactional
    public String reviewTicket(
            McpSyncRequestContext context,
            @McpToolParam(description = "工单编号", required = true) String ticketNo,
            @McpToolParam(description = "总体星级 1-5", required = true) int overallScore,
            @McpToolParam(description = "响应速度评分 1-5", required = true) int speedScore,
            @McpToolParam(description = "解决质量评分 1-5", required = true) int qualityScore,
            @McpToolParam(description = "快捷标签，逗号分隔", required = false) String tags,
            @McpToolParam(description = "文字评语", required = false) String comment,
            @McpToolParam(description = "幂等键", required = true) String idempotencyKey,
            @McpToolParam(description = "用户已确认评价后传 true", required = true) boolean confirmed) {
        AuthUser actor = user(context);
        if (!confirmed) {
            return "尚未评价：请先向用户确认三个评分、标签与评语，再以 confirmed=true 调用。";
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return "尚未评价：必须提供 idempotencyKey。";
        }
        var previous = actions.idempotent(actor.id(), "review_ticket", idempotencyKey);
        if (previous.isPresent()) {
            return json.write(previous.get());
        }
        ToolAudit.Scope scope = scope(actor, "MCP_TOOL", "review_ticket");
        Map<String, Object> args = Map.of("ticketNo", ticketNo == null ? "" : ticketNo,
                "overallScore", overallScore, "speedScore", speedScore, "qualityScore", qualityScore);
        return audit.execute(scope, "review_ticket", args, () -> {
            try {
                List<String> parsedTags = tags == null ? List.of() : java.util.Arrays.stream(tags.split(","))
                        .map(String::strip).filter(value -> !value.isEmpty()).limit(6).toList();
                TicketService.ReviewView review = tickets.review(ticketNo, actor, new TicketService.ReviewInput(
                        overallScore, speedScore, qualityScore, parsedTags, comment));
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("ticketNo", ticketNo);
                data.put("status", "CLOSED");
                data.put("overallScore", review.overallScore());
                data.put("message", "评价已提交，工单已关闭。");
                actions.remember(actor.id(), "review_ticket", idempotencyKey, data);
                return json.write(data);
            } catch (ResponseStatusException failure) {
                return "评价失败：" + failure.getReason();
            }
        });
    }

    @McpResource(uri = "wiki://index", name = "企业 IT 知识库索引",
            description = "已发布 Wiki 词条编号、标题、分类与症状摘要")
    public String wikiIndex(McpSyncRequestContext context) {
        AuthUser actor = user(context);
        ToolAudit.Scope scope = scope(actor, "MCP_RESOURCE", "wiki://index");
        List<WikiSearch.ArticleSummary> result = audit.execute(scope, "wiki://index", Map.of(), () -> wiki.search(""));
        return json.write(result);
    }

    @McpResource(uri = "wiki://article/{code}", name = "企业 IT 排障 SOP",
            description = "按词条编号读取完整已发布 SOP")
    public String wikiArticle(McpSyncRequestContext context, String code) {
        AuthUser actor = user(context);
        ToolAudit.Scope scope = scope(actor, "MCP_RESOURCE", "wiki://article");
        WikiSearch.Article article = audit.execute(scope, "wiki://article", Map.of("code", code == null ? "" : code),
                () -> wiki.read(code == null ? "" : code.strip()).orElse(null));
        return article == null ? "{\"error\":\"article_not_found\"}" : json.write(article);
    }

    private static AuthUser user(McpSyncRequestContext context) {
        McpTransportContext transport = context.transportContext();
        Object value = transport == null ? null : transport.get(USER_CONTEXT_KEY);
        if (value instanceof AuthUser user) {
            return user;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "MCP 令牌未绑定登录身份");
    }

    private ToolAudit.Scope scope(AuthUser actor, String agent, String tool) {
        return audit.scope("MCP", actor.id(), null, agent, UUID.randomUUID().toString());
    }
}
