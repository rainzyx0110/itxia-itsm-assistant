# IT侠 · 企业运维报修助手（ITXia Enterprise ITSM Assistant）

> 面向企业 IT 运维场景的智能报修与多智能体协同平台  
> 技术栈：**Java 21 · Spring Boot 4 · Spring AI 2.0（Multi-Agent + MCP 2.0） · MyBatis-Plus · MySQL 8 · Redis 7 · Qdrant · RapidOCR (ONNX) · Vue 3**

---

## 核心亮点

- **多智能体协同与工具治理（Spring AI 2.0）**：`RouterAgent` 意图路由 + `TroubleshootAgent`（排障专家）+ `TicketOpsAgent`（工单专员），配合 `ConversationSlot` 实现“排障无效一键带现场信息与截图转报修”；写操作（提单/催单/评价）全部执行 **Human-in-the-Loop（HITL）确认卡片 + 幂等防重**；全链路基于 Spring AI 2.0 Advisor 实现轮次控制、防注入护栏与审计落库。
- **Spring AI 2.0 MCP Server（Streamable HTTP）**：通过 `@McpTool` / `@McpResource` 标准化暴露 6 大运维能力与知识库索引资源，支持外部 MCP 客户端（Cursor / Claude Desktop / MCP Inspector）接入演示并纳入统一审计。
- **LLM-Wiki + Qdrant 融合知识库 & KCS 闭环**：以完整结构化 SOP 词条为最小单元，Qdrant 摘要语义召回 + MySQL 全文/标签精准召回做 RRF 融合；工单结单后由 `WikiCompilerAgent` 自动提炼新词条或生成带 Diff 说明的修订草稿，经主管审核发布后自动同步向量库。
- **本地 RapidOCR（ONNX）故障截图识图**：员工在对话中拖入蓝屏/报错弹窗截图，本地 CPU ~0.5s 提取错误码与中文提示（企业敏感截图不出内网、不强绑定高价视觉大模型），转报修时自动关联为工单附件。
- **真实企业级 ITSM 闭环**：严格工单状态机（含重开返工与 KCS 草稿联动作废）、技能组+负载均衡智能派单与防并发抢单池、P1–P4 双阶段 SLA 计时（支持等待用户挂起扣减与超时预警升级）、三角色一体化 Web 门户（员工 / 运维工程师 / 运维主管）与 ECharts 效能大屏。

---

## 文档导航

- 📘 **完整系统规划与架构设计文档**：[docs/superpowers/specs/2026-12-21-itxia-enterprise-itsm-design.md](docs/superpowers/specs/2026-12-21-itxia-enterprise-itsm-design.md)

---

## 两人并行分工方案

> 协作原则：**Phase 0 两人共同冻结 Flyway V1 数据库表结构（15 张表）与核心 OpenAPI 契约**，随后按「核心业务底座 vs AI 引擎与交互层」两条主线并行开发，互不阻塞。

| 分工模块 | 成员 A（核心业务底座 & 数据治理） | 成员 B（Spring AI 2.0 智能体 + LLM-Wiki + 交互） |
| :--- | :--- | :--- |
| **工程与底座** | `docker-compose.yml`（MySQL 8 / Redis 7 / Qdrant）、Spring Boot 4 + MyBatis-Plus + Flyway V1 + JWT/RBAC 骨架 | Spring AI 2.0 Chat/Embedding 解耦配置、Qdrant 冷启动同步、RapidOCR（`ImageUnderstandingService`）集成 |
| **后端领域模块** | `iam`（组织/角色/技能组）、`asset`（设备台账）、`ticket`（状态机/智能派单/抢单锁/直接转派/催单/评价/时间线）、`sla`（策略/挂起扣减/1分钟巡检/ECharts 聚合）、`notify`（站内通知与 SSE） | `kb`（LLM-Wiki 词条/版本 Diff/RRF 混合检索/KCS 结单编译 Agent）、`ai`（三 Agent 路由编排/`ConversationSlot`/6 大 `@Tool`/HITL 确认协议/Advisor 审计链/MCP 2.0 Streamable HTTP Server） |
| **前端页面模块** | 登录与角色切换、主管端 SLA 时效大屏（ECharts）、派单调度台、设备台账与 SLA 策略配置、通知中心 | 员工端 IT侠 AI 对话工作区（SSE 流式 + 截图上传/OCR 标签 + 路由徽章 + HITL 确认卡片）、我的工单与自助知识库、运维端工单处置台、主管端 Wiki Diff 审核台 & AI/MCP 审计中心 |

### 推荐里程碑节奏

1. **Phase 0（契约冻结）**：共同确定 `docker-compose.yml`、Flyway V1 15 张表 DDL 与企业仿真种子数据、统一 `Result` / 错误码 / JWT 上下文接口。
2. **Phase 1（底座与知识闭环）**：A 完成登录鉴权 + 设备台账 + 工单 CRUD/状态机；B 完成 LLM-Wiki CRUD + Qdrant 向量同步 + RRF 检索 + RapidOCR 附件接口。
3. **Phase 2（智能引擎与派单 SLA）**：A 完成智能派单 + 抢单锁 + 催单/评价 + 双阶段 SLA 引擎与看板统计；B 完成多 Agent 路由 + 6 大工具 + HITL 确认卡片 + Advisor 审计 + KCS 编译 Agent + MCP 2.0 Server。
4. **Phase 3（三角色前端联调）**：按角色打通员工端、运维端、主管端全链路交互与 SSE 实时推送。
5. **Phase 4（答辩彩排与压测兜底）**：按设计文档第 11 节「5 分钟端到端演示剧本」走查全流程，演练外部 API 波动优雅降级与本地 Ollama 切换。

### Git 分支协作规范建议

- `main`：主干保护分支，始终保持可启动、可演示状态；
- `feat/a-<模块>` / `feat/b-<模块>`：按分工模块拉取功能分支，完成自测后提 PR 互相 Review 合并入 `main`；
- 涉及表结构变更时新增 Flyway 迁移脚本（`V2__*.sql`），禁止修改已合并的 `V1` 脚本。
