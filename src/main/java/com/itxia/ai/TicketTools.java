package com.itxia.ai;

import com.itxia.asset.AssetService;
import com.itxia.common.AuthUser;
import com.itxia.ticket.TicketService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

final class TicketTools {
    private static final Pattern TICKET_NO = Pattern.compile("\\b(?:IT|TK)[A-Z0-9-]{6,32}\\b",
            Pattern.CASE_INSENSITIVE);
    private static final List<String> URGENT = List.of("紧急", "瘫痪", "全公司", "部门级", "断网", "蓝屏");
    private static final java.util.Set<String> CATEGORIES = java.util.Set.of(
            "GENERAL", "NETWORK", "SOFTWARE", "HARDWARE", "PRINT", "ACCOUNT", "SECURITY");

    private final TicketService tickets;
    private final AssetService assets;
    private final ActionService actions;
    private final ToolAudit audit;
    private final JdbcClient jdbc;
    private final AuthUser actor;
    private final ConversationService.Slot slot;
    private final String conversationId;
    private final String originalMessage;
    private final ToolAudit.Scope scope;
    private final List<ActionService.ActionCard> cards = new ArrayList<>();
    private final List<ToolTrace> traces = new ArrayList<>();

    TicketTools(TicketService tickets, AssetService assets, ActionService actions, ToolAudit audit,
                JdbcClient jdbc, AuthUser actor, ConversationService.Slot slot, String conversationId,
                String originalMessage, ToolAudit.Scope scope) {
        this.tickets = tickets;
        this.assets = assets;
        this.actions = actions;
        this.audit = audit;
        this.jdbc = jdbc;
        this.actor = actor;
        this.slot = slot;
        this.conversationId = conversationId;
        this.originalMessage = originalMessage;
        this.scope = scope;
    }

    @Tool(name = "query_my_assets", description = "查询当前登录员工本人名下的设备台账")
    public List<AssetService.AssetView> queryMyAssets() {
        long start = System.nanoTime();
        try {
            List<AssetService.AssetView> result = audit.execute(scope, "query_my_assets", Map.of(),
                    () -> assets.list(actor));
            trace("query_my_assets", true, start, "返回 " + result.size() + " 台本人设备");
            return result;
        } catch (RuntimeException failure) {
            trace("query_my_assets", false, start, failure.getClass().getSimpleName());
            throw failure;
        }
    }

    @Tool(name = "prepare_ticket_submission",
            description = "校验设备归属与重复提单后生成提交报修确认卡片。不会直接创建工单，必须等用户在页面点击确认。")
    public String prepareTicketSubmission(
            @ToolParam(description = "报修标题，可为空由系统根据故障摘要生成", required = false) String title,
            @ToolParam(description = "故障描述和已尝试步骤，可为空", required = false) String description,
            @ToolParam(description = "分类：NETWORK/SOFTWARE/HARDWARE/PRINT/ACCOUNT/SECURITY/GENERAL", required = false)
            String category,
            @ToolParam(description = "优先级：P1/P2/P3/P4，可为空", required = false) String priority,
            @ToolParam(description = "本人设备编号，例如 IT-LP-DEMO-001，可为空", required = false) String assetNo) {
        long start = System.nanoTime();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        args.put("category", category);
        args.put("priority", priority);
        args.put("assetNo", assetNo);
        try {
            String result = audit.execute(scope, "prepare_ticket_submission", args,
                    () -> prepareSubmission(title, description, category, priority, assetNo));
            trace("prepare_ticket_submission", cards.size() > 0, start, result);
            return result;
        } catch (RuntimeException failure) {
            trace("prepare_ticket_submission", false, start, failure.getMessage());
            throw failure;
        }
    }

    @Tool(name = "query_ticket_progress", description = "查询当前员工本人工单的处理状态、处理工程师、SLA 剩余时间和最新时间线")
    public String queryTicketProgress(
            @ToolParam(description = "工单编号；为空时查询最近一张进行中的本人工单", required = false) String ticketNo) {
        long start = System.nanoTime();
        try {
            String result = audit.execute(scope, "query_ticket_progress",
                    Map.of("ticketNo", ticketNo == null ? "" : ticketNo), () -> progress(ticketNo));
            trace("query_ticket_progress", true, start, result);
            return result;
        } catch (RuntimeException failure) {
            trace("query_ticket_progress", false, start, failure.getMessage());
            throw failure;
        }
    }

    @Tool(name = "prepare_ticket_urge",
            description = "校验工单归属、状态与 30 分钟催单冷却后生成催单确认卡片，不会直接催单")
    public String prepareTicketUrge(
            @ToolParam(description = "工单编号；为空时使用最近一张本人工单", required = false) String ticketNo) {
        long start = System.nanoTime();
        try {
            String result = audit.execute(scope, "prepare_ticket_urge",
                    Map.of("ticketNo", ticketNo == null ? "" : ticketNo), () -> prepareUrge(ticketNo));
            trace("prepare_ticket_urge", cards.size() > 0, start, result);
            return result;
        } catch (RuntimeException failure) {
            trace("prepare_ticket_urge", false, start, failure.getMessage());
            throw failure;
        }
    }

    @Tool(name = "prepare_ticket_review",
            description = "校验工单为待验收且未评价后生成评价确认卡片，不会直接提交评价")
    public String prepareTicketReview(
            @ToolParam(description = "工单编号；为空时使用最近一张待验收本人工单", required = false) String ticketNo) {
        long start = System.nanoTime();
        try {
            String result = audit.execute(scope, "prepare_ticket_review",
                    Map.of("ticketNo", ticketNo == null ? "" : ticketNo), () -> prepareReview(ticketNo));
            trace("prepare_ticket_review", cards.size() > 0, start, result);
            return result;
        } catch (RuntimeException failure) {
            trace("prepare_ticket_review", false, start, failure.getMessage());
            throw failure;
        }
    }

    private String prepareSubmission(String title, String description, String category, String priority,
                                     String assetNo) {
        String resolvedAssetNo = firstNonBlank(assetNo, slot.activeAssetNo);
        if (resolvedAssetNo.isBlank()) {
            resolvedAssetNo = null;
        }
        List<AssetService.AssetView> ownAssets = assets.list(actor);
        AssetService.AssetView asset = null;
        if (resolvedAssetNo != null) {
            final String wantedAssetNo = resolvedAssetNo;
            asset = ownAssets.stream().filter(item -> item.assetNo().equalsIgnoreCase(wantedAssetNo))
                    .findFirst().orElse(null);
            if (asset == null) {
                return "设备编号 " + resolvedAssetNo + " 不在你名下，请从本人设备中选择。";
            }
        } else if (!ownAssets.isEmpty()) {
            asset = ownAssets.stream().filter(item -> "LAPTOP".equals(item.category()))
                    .findFirst().orElse(ownAssets.getFirst());
        }
        String normalizedCategory = resolveCategory(category);
        String resolvedPriority = resolvePriority(priority);
        String resolvedTitle = firstNonBlank(title, slot.symptomSummary, originalMessage, "IT 故障报修");
        resolvedTitle = trim(resolvedTitle, 160);
        String resolvedDescription = firstNonBlank(description, slot.symptomSummary, originalMessage,
                "用户请求提交 IT 报修工单。");
        resolvedDescription = trim(resolvedDescription, 4000);
        Long assetId = asset == null ? null : asset.id();
        Optional<String> duplicate = duplicateTicket(assetId, normalizedCategory, resolvedTitle);
        if (duplicate.isPresent()) {
            return "你在 24 小时内已有相似且未关闭的工单 " + duplicate.get()
                    + "，建议先查询进度，避免重复提交。如问题已变化，请先补充信息。";
        }
        List<String> context = new ArrayList<>();
        context.add("AI 预诊摘要：" + firstNonBlank(slot.symptomSummary, originalMessage, "无"));
        if (!slot.triedWikiCodes.isEmpty()) {
            context.add("已排查词条：" + String.join("、", slot.triedWikiCodes));
        }
        if (!slot.ocrExtracts.isEmpty()) {
            context.add("截图识别故障码：" + String.join("、", slot.ocrExtracts));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", resolvedTitle);
        data.put("description", resolvedDescription);
        data.put("category", normalizedCategory);
        data.put("priority", resolvedPriority);
        data.put("assetId", assetId);
        data.put("assetNo", asset == null ? "" : asset.assetNo());
        data.put("assetLabel", asset == null ? "暂不关联设备" : asset.assetNo() + " · " + asset.model());
        data.put("attachmentIds", List.copyOf(slot.uploadedAttachmentIds));
        data.put("aiContextSummary", String.join("\n", context));
        data.put("assetOptions", ownAssets.stream().map(item -> new AssetOption(item.id(), item.assetNo(),
                item.category(), item.model(), item.ownerName())).toList());
        ActionService.ActionCard card = actions.prepare(actor.id(), conversationId, ActionService.SUBMIT_TICKET,
                "提交报修工单", "请核对标题、描述、分类、优先级和关联设备，确认后才会创建工单。", data);
        cards.add(card);
        return "已生成 SUBMIT_TICKET 确认卡片（含设备、分类、优先级和已上传截图），等待用户在页面核对并点击确认。"
                + "请勿直接声称工单已经创建。";
    }

    private String progress(String ticketNo) {
        String resolvedNo = resolveTicketNo(ticketNo);
        if (resolvedNo == null) {
            return "你当前没有进行中的工单。如需报修，可以直接描述故障。";
        }
        try {
            String text = tickets.progressText(resolvedNo, actor);
            slot.lastTicketNo = resolvedNo;
            return text;
        } catch (ResponseStatusException failure) {
            if (failure.getStatusCode() == HttpStatus.NOT_FOUND) {
                return "没有找到你名下的工单 " + resolvedNo + "。";
            }
            throw failure;
        }
    }

    private String prepareUrge(String ticketNo) {
        String resolvedNo = resolveTicketNo(ticketNo);
        if (resolvedNo == null) {
            return "你当前没有可催办的工单。";
        }
        var summary = tickets.summary(resolvedNo, actor).orElse(null);
        if (summary == null) {
            return "没有找到你名下的工单 " + resolvedNo + "。";
        }
        if (!List.of("PENDING_ASSIGN", "ASSIGNED", "IN_PROGRESS").contains(summary.status())) {
            return "工单 " + resolvedNo + " 当前状态为 " + summary.status() + "，不可催单。";
        }
        long cooldown = cooldownRemaining(summary.id());
        if (cooldown > 0) {
            return "工单 " + resolvedNo + " 在 30 分钟冷却期内，约 " + ((cooldown + 59) / 60)
                    + " 分钟后才能再次催单。";
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ticketNo", summary.ticketNo());
        data.put("title", summary.title());
        data.put("status", summary.status());
        data.put("assigneeName", summary.assigneeName() == null ? "抢单池" : summary.assigneeName());
        data.put("urgeCount", summary.urgeCount());
        ActionService.ActionCard card = actions.prepare(actor.id(), conversationId, ActionService.URGE_TICKET,
                "催办工单 " + summary.ticketNo(),
                "30 分钟内仅可催单一次；累计 2 次将自动升级运维主管。", data);
        cards.add(card);
        return "已生成 URGE_TICKET 确认卡片，等待用户核对并点击确认。请勿直接声称已经催单。";
    }

    private String prepareReview(String ticketNo) {
        String resolvedNo = resolveTicketNo(ticketNo);
        if (resolvedNo == null) {
            return "你当前没有待验收的工单。";
        }
        var summary = tickets.summary(resolvedNo, actor).orElse(null);
        if (summary == null) {
            return "没有找到你名下的工单 " + resolvedNo + "。";
        }
        if (!"RESOLVED".equals(summary.status())) {
            return "工单 " + resolvedNo + " 当前状态为 " + summary.status() + "，只有待验收工单可以评价。";
        }
        boolean reviewed = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM ticket_review WHERE ticket_id = :id AND deleted = FALSE)
                """).param("id", summary.id()).query(Boolean.class).single();
        if (reviewed) {
            return "工单 " + resolvedNo + " 已经评价过了。";
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ticketNo", summary.ticketNo());
        data.put("title", summary.title());
        data.put("engineerName", summary.assigneeName() == null ? "未分配" : summary.assigneeName());
        data.put("overallScore", 5);
        data.put("speedScore", 5);
        data.put("qualityScore", 5);
        data.put("tags", List.of("一次根治", "响应神速"));
        data.put("comment", "");
        ActionService.ActionCard card = actions.prepare(actor.id(), conversationId, ActionService.REVIEW_TICKET,
                "验收并评价工单 " + summary.ticketNo(),
                "提交评价后工单将自动关闭，并计入工程师绩效。", data);
        cards.add(card);
        return "已生成 REVIEW_TICKET 确认卡片，等待用户选择星级、标签并点击确认。";
    }

    private Optional<String> duplicateTicket(Long assetId, String category, String title) {
        return jdbc.sql("""
                SELECT ticket_no, title FROM ticket_order
                WHERE requester_id = :user AND deleted = FALSE AND category = :category
                  AND status NOT IN ('CLOSED', 'CANCELLED')
                  AND created_at >= DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 24 HOUR)
                  AND (:asset IS NULL OR asset_id = :asset)
                ORDER BY created_at DESC LIMIT 20
                """).param("user", actor.id()).param("category", category).param("asset", assetId)
                .query(DuplicateCandidate.class).list().stream()
                .filter(candidate -> similarTitle(title, candidate.title()))
                .map(DuplicateCandidate::ticketNo).findFirst();
    }

    private static boolean similarTitle(String left, String right) {
        String a = normalizeTitle(left);
        String b = normalizeTitle(right);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        int common = 0;
        for (int i = 0; i < a.length() - 1; i++) {
            if (b.contains(a.substring(i, i + 2))) {
                common++;
            }
        }
        return common >= 4;
    }

    private static String normalizeTitle(String value) {
        return value == null ? "" : value.replaceAll("[\\s\\p{Punct}，。！？、：；（）]", "").toLowerCase();
    }

    private long cooldownRemaining(long ticketId) {
        Long elapsed = jdbc.sql("""
                SELECT TIMESTAMPDIFF(SECOND, MAX(created_at), CURRENT_TIMESTAMP(6))
                FROM ticket_timeline WHERE ticket_id = :id AND event_type = 'URGED'
                """).param("id", ticketId).query(Long.class).optional().orElse(null);
        return elapsed == null || elapsed >= 1800 ? 0 : 1800 - elapsed;
    }

    private String resolveTicketNo(String ticketNo) {
        if (ticketNo != null && !ticketNo.isBlank()) {
            return extractTicketNo(ticketNo);
        }
        if (slot.lastTicketNo != null && !slot.lastTicketNo.isBlank()) {
            return slot.lastTicketNo;
        }
        String fromMessage = extractTicketNo(originalMessage);
        if (fromMessage != null) {
            return fromMessage;
        }
        return tickets.latestActive(actor.id()).map(TicketService.TicketSummary::ticketNo).orElse(null);
    }

    static String extractTicketNo(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = TICKET_NO.matcher(text);
        return matcher.find() ? matcher.group().toUpperCase() : null;
    }

    private String resolveCategory(String category) {
        if (category != null && !category.isBlank()) {
            String normalized = category.strip().toUpperCase();
            if (CATEGORIES.contains(normalized)) {
                return normalized;
            }
        }
        if (slot.faultCategory != null && !slot.faultCategory.isBlank()) {
            return slot.faultCategory;
        }
        String text = (originalMessage == null ? "" : originalMessage) + " "
                + (slot.symptomSummary == null ? "" : slot.symptomSummary);
        String lower = text.toLowerCase();
        if (lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("vpn") || lower.contains("网络")
                || lower.contains("dns") || lower.contains("掉线") || lower.contains("断网")) {
            return "NETWORK";
        }
        if (lower.contains("打印")) {
            return "PRINT";
        }
        if (lower.contains("密码") || lower.contains("账号") || lower.contains("mfa") || lower.contains("验证码")) {
            return "ACCOUNT";
        }
        if (lower.contains("蓝屏") || lower.contains("开机") || lower.contains("电池") || lower.contains("显示器")) {
            return "HARDWARE";
        }
        if (lower.contains("安全") || lower.contains("证书") || lower.contains("钓鱼")) {
            return "SECURITY";
        }
        if (lower.contains("软件") || lower.contains("office") || lower.contains("teams") || lower.contains("安装")) {
            return "SOFTWARE";
        }
        return "GENERAL";
    }

    private String resolvePriority(String priority) {
        if (priority != null && !priority.isBlank()) {
            String value = priority.strip().toUpperCase();
            return List.of("P1", "P2", "P3", "P4").contains(value) ? value : "P3";
        }
        String text = (originalMessage == null ? "" : originalMessage) + " "
                + (slot.symptomSummary == null ? "" : slot.symptomSummary);
        if (text.contains("全公司") || text.contains("核心业务") || text.contains("部门级断网")) {
            return "P1";
        }
        if (URGENT.stream().anyMatch(text::contains) || text.toLowerCase().contains("vpn")) {
            return "P2";
        }
        return "P3";
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        }
        return "";
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private void trace(String tool, boolean success, long start, String summary) {
        traces.add(new ToolTrace(tool, "TICKET_OPS", success,
                Math.max(0, (System.nanoTime() - start) / 1_000_000), summary));
    }

    List<ActionService.ActionCard> cards() {
        return cards;
    }

    List<ToolTrace> traces() {
        return traces;
    }

    record AssetOption(long id, String assetNo, String category, String model, String ownerName) {
    }

    private record DuplicateCandidate(String ticketNo, String title) {
    }
}
