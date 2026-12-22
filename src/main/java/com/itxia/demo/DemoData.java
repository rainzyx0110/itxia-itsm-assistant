package com.itxia.demo;

import com.itxia.common.Json;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
@Order(2)
class DemoData implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final Json json;

    DemoData(JdbcClient jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Map<String, Long> users = new HashMap<>();
        jdbc.sql("SELECT id, username FROM sys_user WHERE deleted = FALSE").query().listOfRows()
                .forEach(row -> users.put(String.valueOf(row.get("username")), ((Number) row.get("id")).longValue()));
        Map<String, Long> depts = new HashMap<>();
        jdbc.sql("SELECT id, dept_code FROM sys_dept").query().listOfRows()
                .forEach(row -> depts.put(String.valueOf(row.get("dept_code")), ((Number) row.get("id")).longValue()));
        seedAssets(users, depts);
        seedTickets(users);
        seedConversations(users);
        jdbc.sql("""
                UPDATE kb_article SET hit_count = GREATEST(hit_count, 6 + MOD(id * 7, 19)),
                    resolved_count = GREATEST(resolved_count, 3 + MOD(id * 5, 9))
                WHERE deleted = FALSE
                """).update();
    }

    private void seedAssets(Map<String, Long> users, Map<String, Long> depts) {
        List<AssetSeed> assets = List.of(
                new AssetSeed("IT-LP-DEMO-001", "LAPTOP", "Lenovo", "ThinkPad T14", "ITXIA-DEMO-001",
                        "employee", "FIN", "上海 5F 东区", LocalDate.of(2023, 3, 15), LocalDate.of(2026, 3, 14), "IN_USE"),
                new AssetSeed("IT-MN-2022-002", "MONITOR", "Dell", "U2723QE", "MON-DELL-002", "employee",
                        "FIN", "上海 5F 东区", LocalDate.of(2022, 8, 1), LocalDate.of(2025, 7, 31), "IN_USE"),
                new AssetSeed("IT-LP-2024-003", "LAPTOP", "Dell", "Latitude 5440", "SN-DELL-003", "employee2",
                        "OPS", "上海 3F 运营区", LocalDate.of(2024, 6, 10), LocalDate.of(2027, 6, 9), "IN_USE"),
                new AssetSeed("IT-MN-2023-004", "MONITOR", "Lenovo", "ThinkVision T27", "MON-LEN-004", "employee2",
                        "OPS", "上海 3F 运营区", LocalDate.of(2023, 1, 20), LocalDate.of(2026, 1, 19), "IN_USE"),
                new AssetSeed("IT-LP-2023-005", "LAPTOP", "Lenovo", "ThinkPad X1 Carbon", "SN-LEN-005", "engineer",
                        "IT", "IT 运维工位 A1", LocalDate.of(2023, 5, 6), LocalDate.of(2026, 5, 5), "IN_USE"),
                new AssetSeed("IT-LP-2023-006", "LAPTOP", "HP", "EliteBook 840", "SN-HP-006", "engineer2",
                        "IT", "IT 运维工位 A2", LocalDate.of(2023, 9, 12), LocalDate.of(2026, 9, 11), "IN_USE"),
                new AssetSeed("IT-LP-2024-007", "LAPTOP", "Apple", "MacBook Pro 14", "SN-APPLE-007", "engineer3",
                        "IT", "IT 运维工位 A3", LocalDate.of(2024, 2, 2), LocalDate.of(2027, 2, 1), "IN_USE"),
                new AssetSeed("IT-LP-2024-008", "LAPTOP", "Lenovo", "ThinkPad T14", "SN-LEN-008", "supervisor",
                        "IT", "IT 主管办公室", LocalDate.of(2024, 4, 18), LocalDate.of(2027, 4, 17), "IN_USE"),
                new AssetSeed("IT-LP-2023-009", "LAPTOP", "Dell", "Latitude 5430", "SN-DELL-009", null,
                        "IT", "IT 备件库 B-03", LocalDate.of(2023, 7, 7), LocalDate.of(2026, 7, 6), "IDLE"),
                new AssetSeed("IT-PR-2022-010", "PRINTER", "HP", "LaserJet M479", "PR-HP-010", null,
                        "OPS", "上海 3F 打印区", LocalDate.of(2022, 11, 11), LocalDate.of(2025, 11, 10), "IDLE"),
                new AssetSeed("IT-PR-2024-011", "PRINTER", "Canon", "iR-ADV 3835", "PR-CANON-011", null,
                        "FIN", "上海 5F 打印区", LocalDate.of(2024, 1, 8), LocalDate.of(2027, 1, 7), "IN_USE"),
                new AssetSeed("IT-NW-2021-012", "NETWORK", "H3C", "S5130-28S", "NW-H3C-012", null,
                        "IT", "上海机房机柜 B2", LocalDate.of(2021, 10, 1), LocalDate.of(2024, 9, 30), "REPAIRING")
        );
        for (AssetSeed asset : assets) {
            jdbc.sql("""
                    INSERT INTO asset_device (asset_no, category, brand, model, sn, owner_user_id, dept_id, location,
                                              purchase_date, warranty_expire_date, status)
                    VALUES (:no, :category, :brand, :model, :sn, :owner, :dept, :location, :purchase, :warranty, :status)
                    ON DUPLICATE KEY UPDATE category = VALUES(category), brand = VALUES(brand), model = VALUES(model),
                        sn = VALUES(sn), owner_user_id = VALUES(owner_user_id), dept_id = VALUES(dept_id),
                        location = VALUES(location), purchase_date = VALUES(purchase_date),
                        warranty_expire_date = VALUES(warranty_expire_date), status = VALUES(status), deleted = FALSE
                    """).param("no", asset.assetNo()).param("category", asset.category())
                    .param("brand", asset.brand()).param("model", asset.model()).param("sn", asset.sn())
                    .param("owner", asset.owner() == null ? null : users.get(asset.owner()))
                    .param("dept", depts.get(asset.dept())).param("location", asset.location())
                    .param("purchase", asset.purchase()).param("warranty", asset.warranty())
                    .param("status", asset.status()).update();
        }
    }

    private void seedTickets(Map<String, Long> users) {
        Long existing = jdbc.sql("SELECT COUNT(*) FROM ticket_order WHERE ticket_no LIKE 'IT-DEMO-%'")
                .query(Long.class).single();
        if (existing != null && existing > 0) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<TicketSeed> seeds = List.of(
                new TicketSeed("新 Wi-Fi 证书告警无法上网", "办公 Wi-Fi 提示无法验证服务器证书，重启后仍无法连接。",
                        "NETWORK", "P2", "PENDING_ASSIGN", "employee", "IT-LP-DEMO-001", null, "AI",
                        25, 0, 0, 0, 0, 0, 0, false, 0, null, null),
                new TicketSeed("共享打印机显示脱机", "5F 打印区 Canon 打印机一直显示脱机，无法提交打印任务。",
                        "PRINT", "P3", "PENDING_ASSIGN", "employee", null, null, "WEB",
                        300, 0, 0, 0, 0, 0, 0, false, 0, null, null),
                new TicketSeed("桌面文件无法同步到共享盘", "共享盘映射丢失，重新登录后仍提示无权限。",
                        "ACCOUNT", "P4", "PENDING_ASSIGN", "employee2", "IT-LP-2024-003", null, "WEB",
                        30, 0, 0, 0, 0, 0, 0, false, 0, null, null),
                new TicketSeed("Outlook 无法发送带附件邮件", "发送超过 10 MB 的邮件时报连接服务器失败。",
                        "SOFTWARE", "P2", "ASSIGNED", "employee2", "IT-LP-2024-003", "engineer", "AI",
                        20, 0, 0, 0, 0, 0, 0, false, 0, null, null),
                new TicketSeed("财务部 VPN 网关连续超时", "整组同事无法连接 VPN，影响月结系统访问。",
                        "NETWORK", "P1", "IN_PROGRESS", "employee", "IT-LP-DEMO-001", "engineer3", "AI",
                        60, 12, 50, 0, 0, 2, 0, false, 0, null, null),
                new TicketSeed("Office 激活提示许可证不可用", "打开 Excel 提示此账号没有产品许可证。",
                        "SOFTWARE", "P3", "WAITING_USER", "employee2", "IT-LP-2024-003", "engineer2", "WEB",
                        480, 30, 120, 0, 0, 0, 0, false, 0, null, null),
                new TicketSeed("显示器无信号且自动休眠", "外接显示器偶发黑屏并提示无 HDMI 信号。",
                        "HARDWARE", "P2", "RESOLVED", "employee", "IT-MN-2022-002", "engineer2", "AI",
                        1560, 18, 95, 0, 0, 0, 0, false, 0,
                        "视频线接口松动，且显示器节能模式固件版本较旧。", "更换 DisplayPort 线并升级显示器固件，关闭自动休眠。"),
                new TicketSeed("Teams 登录缓存损坏", "Teams 一直转圈，网页版可以正常登录。",
                        "SOFTWARE", "P3", "RESOLVED", "employee2", "IT-LP-2024-003", "engineer3", "AI",
                        2900, 22, 80, 0, 0, 0, 0, false, 0,
                        "客户端缓存损坏且系统时间偏差 9 分钟。", "重置系统时间，清理 Teams 缓存并重新登录。"),
                new TicketSeed("核心交换机端口异常告警", "3F 接入交换机端口 Err-Disable，影响部分有线网络。",
                        "NETWORK", "P1", "RESOLVED", "employee2", "IT-NW-2021-012", "engineer3", "MCP",
                        720, 20, 55, 0, 0, 1, 0, false, 0,
                        "端口安全策略检测到异常广播风暴。", "隔离异常终端，恢复端口并补充端口安全白名单。"),
                new TicketSeed("笔记本电池无法充电", "插电显示已接通电源但电量一直停在 12%。",
                        "HARDWARE", "P4", "RESOLVED", "employee", "IT-LP-DEMO-001", "engineer2", "WEB",
                        420, 40, 180, 0, 0, 0, 0, false, 0,
                        "电池控制器需要重置，接口存在灰尘。", "清洁充电接口，执行电池重置并观察 30 分钟充电曲线。"),
                new TicketSeed("新员工域账号无法登录", "入职首日登录域账号提示账号被锁定。",
                        "ACCOUNT", "P2", "CLOSED", "employee2", "IT-LP-2024-003", "engineer3", "WEB",
                        2880, 14, 70, 180, 600, 0, 0, true, 5,
                        "旧设备缓存的过期密码导致账号连续验证失败被锁定。", "解锁账号，更新旧设备凭据并开启 MFA 重新绑定。"),
                new TicketSeed("VPN 更换电脑后无法连接", "更换新电脑后 VPN 提示证书不受信任。",
                        "NETWORK", "P2", "CLOSED", "employee", "IT-LP-DEMO-001", "engineer", "AI",
                        4320, 16, 110, 240, 900, 0, 0, true, 5,
                        "新电脑未安装企业根证书和批准的 VPN 客户端。", "从企业软件中心安装 VPN 客户端并重新安装设备配置。"),
                new TicketSeed("共享盘权限缺失", "财务部共享目录提示拒绝访问。",
                        "ACCOUNT", "P3", "CLOSED", "employee", null, "engineer3", "WEB",
                        5760, 24, 190, 200, 0, 0, 0, true, 4,
                        "用户调岗后未加入新的财务共享组。", "将账号加入财务共享只读组，重新登录后验证访问。"),
                new TicketSeed("打印机驱动安装失败", "安装打印管理工具时提示 0x80070005。",
                        "PRINT", "P3", "CLOSED", "employee2", "IT-PR-2024-011", "engineer2", "AI",
                        7200, 28, 300, 420, 0, 0, 0, true, 5,
                        "企业软件中心的应用分配未同步到该用户。", "补充软件分配，重新运行打印管理工具安装。"),
                new TicketSeed("浏览器证书错误", "访问公司门户提示证书无效，主页被改为陌生导航。",
                        "SECURITY", "P2", "CLOSED", "employee", "IT-LP-DEMO-001", "engineer3", "MCP",
                        8640, 11, 85, 300, 300, 1, 0, true, 4,
                        "浏览器安装了来源不明的代理扩展并注入了根证书。", "禁用扩展、重置代理并删除未知根证书，完成全盘扫描。"),
                new TicketSeed("MFA 验证码始终失败", "手机验证器显示 6 位码但系统提示验证失败。",
                        "ACCOUNT", "P3", "CLOSED", "employee2", "IT-LP-2024-003", "engineer3", "AI",
                        10080, 20, 160, 120, 0, 0, 0, true, 5,
                        "手机时间与认证服务器偏差超过 2 分钟。", "开启手机自动校时并重新绑定验证器。"),
                new TicketSeed("ThinkPad 无法开机", "按下电源键无反应，电源指示灯不亮。",
                        "HARDWARE", "P2", "CLOSED", "employee", "IT-LP-DEMO-001", "engineer2", "WEB",
                        11520, 15, 360, 600, 1200, 0, 1, true, 4,
                        "静电积累导致电源管理芯片锁定。", "长按电源键释放静电，检查电源适配器后恢复正常开机。"),
                new TicketSeed("有线网络频繁掉线", "3F 工位每隔几分钟掉线，视频会议卡顿。",
                        "NETWORK", "P3", "CLOSED", "employee2", "IT-LP-2024-003", "engineer", "AI",
                        12960, 30, 260, 180, 600, 0, 0, true, 4,
                        "工位网线水晶头老化，端口存在丢包。", "更换网线并切换至备用墙上网口。"),
                new TicketSeed("邮箱容量不足无法收信", "邮箱提示超出配额，无法接收新邮件。",
                        "SOFTWARE", "P4", "CLOSED", "employee", null, "engineer3", "WEB",
                        14400, 45, 500, 200, 0, 0, 0, false, 0,
                        "归档策略未生效，历史大附件占用邮箱配额。", "执行邮箱归档并清理超过 2 GB 的超大附件。"),
                new TicketSeed("重复提交的 VPN 报修", "VPN 已恢复，员工自行取消重复工单。",
                        "NETWORK", "P4", "CANCELLED", "employee2", "IT-LP-2024-003", null, "WEB",
                        6000, 0, 0, 0, 0, 0, 0, false, 0, null, null)
        );
        int index = 0;
        List<Long> resolvedOrClosed = new ArrayList<>();
        for (TicketSeed seed : seeds) {
            index++;
            LocalDateTime created = now.minusMinutes(seed.minutesAgo());
            Map<String, Integer> limits = Map.of("P1", 120, "P2", 240, "P3", 720, "P4", 1440);
            Map<String, Integer> responseLimits = Map.of("P1", 15, "P2", 30, "P3", 120, "P4", 240);
            LocalDateTime responseDeadline = created.plusMinutes(responseLimits.get(seed.priority()));
            LocalDateTime resolveDeadline = created.plusMinutes(limits.get(seed.priority()))
                    .plusSeconds(seed.pauseSeconds());
            boolean hasFirst = List.of("IN_PROGRESS", "WAITING_USER", "RESOLVED", "CLOSED").contains(seed.status());
            LocalDateTime first = hasFirst ? created.plusMinutes(seed.firstMinutes()) : null;
            LocalDateTime resolved = List.of("RESOLVED", "CLOSED").contains(seed.status())
                    ? created.plusMinutes(seed.resolveMinutes()) : null;
            LocalDateTime closed = "CLOSED".equals(seed.status()) && resolved != null
                    ? resolved.plusMinutes(seed.closeMinutes()) : null;
            LocalDateTime paused = "WAITING_USER".equals(seed.status()) ? now.minusMinutes(65)
                    : "RESOLVED".equals(seed.status()) ? resolved : null;
            boolean responseMet = first != null && !first.isAfter(responseDeadline);
            String responseStatus = first != null ? (responseMet ? "MET" : "BREACHED")
                    : urgency(created, responseDeadline, responseLimits.get(seed.priority()), now);
            boolean resolveMet = resolved != null && !resolved.isAfter(resolveDeadline);
            String resolveStatus = resolved != null ? (resolveMet ? "MET" : "BREACHED")
                    : first != null && paused == null
                    ? urgency(created, resolveDeadline, limits.get(seed.priority()), now) : "NORMAL";
            Long requester = users.get(seed.requester());
            Long assignee = seed.assignee() == null ? null : users.get(seed.assignee());
            Long assetId = seed.assetNo() == null ? null : jdbc.sql("""
                    SELECT id FROM asset_device WHERE asset_no = :no
                    """).param("no", seed.assetNo()).query(Long.class).optional().orElse(null);
            var key = new GeneratedKeyHolder();
            jdbc.sql("""
                    INSERT INTO ticket_order
                        (ticket_no, created_at, updated_at, title, description, category, priority, status,
                         requester_id, asset_id, assignee_id, source_channel, ai_context_summary, urge_count,
                         escalated, reopen_count, response_deadline, resolve_deadline, first_responded_at,
                         resolved_at, closed_at, sla_paused_at, total_paused_seconds, response_sla_status,
                         resolve_sla_status, response_sla_met, resolve_sla_met, resolution_root_cause,
                         resolution_steps)
                    VALUES (:no, :created, :updated, :title, :description, :category, :priority, :status,
                            :requester, :asset, :assignee, :source, :context, :urge, :escalated, :reopen,
                            :responseDeadline, :resolveDeadline, :first, :resolved, :closed, :paused,
                            :pausedSeconds, :responseStatus, :resolveStatus, :responseMet, :resolveMet,
                            :rootCause, :steps)
                    """).param("no", String.format("IT-DEMO-%04d", index)).param("created", created)
                    .param("updated", closed != null ? closed : resolved != null ? resolved : created)
                    .param("title", seed.title()).param("description", seed.description())
                    .param("category", seed.category()).param("priority", seed.priority())
                    .param("status", seed.status()).param("requester", requester).param("asset", assetId)
                    .param("assignee", assignee).param("source", seed.source())
                    .param("context", "AI".equals(seed.source()) || "MCP".equals(seed.source())
                            ? "AI 预诊已完成基础排查，附现场摘要。" : null)
                    .param("urge", seed.urgeCount()).param("escalated", seed.urgeCount() >= 2)
                    .param("reopen", seed.reopenCount()).param("responseDeadline", responseDeadline)
                    .param("resolveDeadline", resolveDeadline).param("first", first).param("resolved", resolved)
                    .param("closed", closed).param("paused", paused).param("pausedSeconds", seed.pauseSeconds())
                    .param("responseStatus", responseStatus).param("resolveStatus", resolveStatus)
                    .param("responseMet", first != null ? responseMet : null)
                    .param("resolveMet", resolved != null ? resolveMet : null)
                    .param("rootCause", seed.rootCause()).param("steps", seed.steps())
                    .update(key, "id");
            long ticketId = key.getKey().longValue();
            timeline(ticketId, "CREATED", null, "PENDING_ASSIGN", requester, "EMPLOYEE", "提交报修工单", created);
            if (assignee != null) {
                timeline(ticketId, "ASSIGNED", "PENDING_ASSIGN", "ASSIGNED", null, "SYSTEM",
                        "智能派单", created.plusMinutes(1));
            }
            if (hasFirst) {
                timeline(ticketId, "STARTED", assignee == null ? "PENDING_ASSIGN" : "ASSIGNED", "IN_PROGRESS",
                        assignee, "ENGINEER", "开始处理工单", first);
            }
            if (resolved != null) {
                timeline(ticketId, "RESOLVED", "IN_PROGRESS", "RESOLVED", assignee, "ENGINEER",
                        seed.steps(), resolved);
                resolvedOrClosed.add(ticketId);
            }
            if (closed != null) {
                timeline(ticketId, seed.review() ? "REVIEWED" : "CLOSED", "RESOLVED", "CLOSED", requester,
                        "EMPLOYEE", seed.review() ? "验收评价" : "验收关闭", closed);
            }
            if ("CANCELLED".equals(seed.status())) {
                timeline(ticketId, "CANCELLED", "PENDING_ASSIGN", "CANCELLED", requester, "EMPLOYEE",
                        "员工取消重复报修", created.plusMinutes(8));
            }
            if ("WAITING_USER".equals(seed.status())) {
                timeline(ticketId, "WAITING_USER", "IN_PROGRESS", "WAITING_USER", assignee, "ENGINEER",
                        "请确认 Office 登录账号是否为企业账号。", paused);
            }
            if (seed.review() && closed != null) {
                jdbc.sql("""
                        INSERT INTO ticket_review
                            (ticket_id, requester_id, engineer_id, overall_score, speed_score, quality_score,
                             tags_json, comment, created_at)
                        VALUES (:ticket, :requester, :engineer, :rating, :rating, :rating,
                                CAST(:tags AS JSON), :comment, :created)
                        """).param("ticket", ticketId).param("requester", requester).param("engineer", assignee)
                        .param("rating", seed.rating())
                        .param("tags", json.write(List.of("一次根治", "沟通耐心")))
                        .param("comment", "问题已解决，处理过程清晰。").param("created", closed).update();
            }
            if (seed.reopenCount() > 0) {
                timeline(ticketId, "REOPENED", "RESOLVED", "IN_PROGRESS", requester, "EMPLOYEE",
                        "首次处理后又复现，重新打开。", resolved == null ? now.minusHours(2) : resolved.plusMinutes(30));
            }
        }
    }

    private String urgency(LocalDateTime created, LocalDateTime deadline, int policyMinutes, LocalDateTime now) {
        if (now.isAfter(deadline)) {
            return "BREACHED";
        }
        double total = Math.max(1, policyMinutes * 60.0);
        double elapsed = total - java.time.Duration.between(now, deadline).getSeconds();
        return elapsed / total * 100 >= 80 ? "WARNING" : "NORMAL";
    }

    private void seedConversations(Map<String, Long> users) {
        Long existing = jdbc.sql("""
                SELECT COUNT(*) FROM ai_conversation WHERE conversation_id LIKE 'demo-conv-%'
                """).query(Long.class).single();
        if (existing != null && existing > 0) {
            return;
        }
        List<Long> linked = jdbc.sql("""
                SELECT id FROM ticket_order WHERE ticket_no LIKE 'IT-DEMO-%'
                  AND status IN ('RESOLVED', 'CLOSED') ORDER BY id LIMIT 12
                """).query(Long.class).list();
        String[] titles = {
                "VPN 无法连接", "办公 Wi-Fi 证书告警", "共享打印机脱机", "0x80070005 安装失败",
                "Outlook 附件发送失败", "Teams 登录转圈", "域账号被锁定", "MFA 验证码失败",
                "显示器无信号", "笔记本电池不充电", "浏览器证书错误", "DNS 解析失败",
                "Office 产品未激活", "内网共享盘无权限", "有线网络频繁掉线"};
        String[] categories = {"NETWORK", "NETWORK", "PRINT", "SOFTWARE", "SOFTWARE", "SOFTWARE", "ACCOUNT",
                "ACCOUNT", "HARDWARE", "HARDWARE", "SECURITY", "NETWORK", "SOFTWARE", "ACCOUNT", "NETWORK"};
        String[] codes = {"KB-NET-001", "KB-NET-002", "KB-PRINT-001", "KB-SYS-001", "KB-NET-004", "KB-SOFT-002",
                "KB-ACCT-001", "KB-ACCT-002", "KB-HW-002", "KB-HW-001", "KB-SOFT-003", "KB-NET-003",
                "KB-SOFT-001", "KB-ACCT-001", "KB-NET-005"};
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (int i = 0; i < 30; i++) {
            int n = i % 15;
            String conversationId = String.format("demo-conv-%02d", i + 1);
            String user = i % 3 == 0 ? "employee2" : "employee";
            String outcome = i < 18 ? "SELF_RESOLVED" : "TICKET_CREATED";
            Long ticketId = "TICKET_CREATED".equals(outcome) && !linked.isEmpty()
                    ? linked.get((i - 18) % linked.size()) : null;
            LocalDateTime created = now.minusDays(13 - (i % 14)).minusMinutes(11L * i).minusHours(1);
            Map<String, Object> slot = Map.of("symptomSummary", titles[n] + "，已按知识库步骤排查。",
                    "faultCategory", categories[n], "triedWikiCodes", List.of(codes[n]),
                    "troubleshootingRounds", 1);
            jdbc.sql("""
                    INSERT INTO ai_conversation
                        (conversation_id, user_id, title, context_slot_json, has_troubleshoot, troubleshoot_outcome,
                         linked_ticket_id, last_active_at, created_at)
                    VALUES (:id, :user, :title, CAST(:slot AS JSON), TRUE, :outcome, :ticket, :active, :created)
                    """).param("id", conversationId).param("user", users.get(user))
                    .param("title", titles[n] + "（历史会话）").param("slot", json.write(slot))
                    .param("outcome", outcome).param("ticket", ticketId).param("active", created.plusMinutes(6))
                    .param("created", created).update();
            jdbc.sql("""
                    INSERT INTO spring_ai_chat_memory (conversation_id, content, type, timestamp)
                    VALUES (:id, :content, 'USER', :time), (:id, :answer, 'ASSISTANT', :answerTime)
                    """).param("id", conversationId).param("content", titles[n] + "，怎么排查？")
                    .param("time", created).param("answer", "已根据 " + codes[n] + " 给出排查步骤。")
                    .param("answerTime", created.plusMinutes(1)).update();
        }
    }

    private void timeline(long ticketId, String event, String from, String to, Long operator, String role,
                          String content, LocalDateTime createdAt) {
        jdbc.sql("""
                INSERT INTO ticket_timeline
                    (ticket_id, event_type, from_status, to_status, operator_id, operator_role, content, created_at,
                     updated_at)
                VALUES (:ticket, :event, :from, :to, :operator, :role, :content, :created, :created)
                """).param("ticket", ticketId).param("event", event).param("from", from).param("to", to)
                .param("operator", operator).param("role", role).param("content", content)
                .param("created", createdAt).update();
    }

    private record AssetSeed(String assetNo, String category, String brand, String model, String sn,
                             String owner, String dept, String location, LocalDate purchase, LocalDate warranty,
                             String status) {
    }

    private record TicketSeed(String title, String description, String category, String priority, String status,
                              String requester, String assetNo, String assignee, String source, long minutesAgo,
                              int firstMinutes, int resolveMinutes, int closeMinutes, int pauseSeconds,
                              int urgeCount, int reopenCount, boolean review, int rating, String rootCause,
                              String steps) {
    }
}
