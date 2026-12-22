# IT侠 · 企业运维报修助手（ITXia Enterprise ITSM Assistant）

> 面向企业 IT 运维场景的智能报修与多智能体协同平台  
> 技术栈：**Java 21 · Spring Boot 4 · Spring AI 2.0（Multi-Agent + MCP 2.0） · MyBatis-Plus · MySQL 8 · Redis 7 · Qdrant · RapidOCR (ONNX) · Vue 3**

---

## 当前可运行版本

公共底座包括 Compose、15 张表的 Flyway V1、参考数据、JWT/RBAC、统一响应和 Vue 门户。成员 B 第一段实现了已发布 Wiki 全文检索、修订草稿、主管审核发布，以及调用两个只读 Wiki 工具的单轮排障助手。可单独接入 Embedding 和 Qdrant，使用 MySQL 全文与向量召回的混合检索。

### 本地启动

需要 Java 21、Maven 3.9、Docker Compose、Node 22.12+（或兼容 Vite 7 的更高版本）。

```bash
docker compose up -d --wait
export ITXIA_JWT_SECRET="$(openssl rand -hex 32)"
read -rs 'ITXIA_DEMO_PASSWORD?设置演示密码（至少 12 字符）: '
export ITXIA_DEMO_PASSWORD
mvn -Dspring-boot.run.profiles=demo spring-boot:run
```

上面的密码输入命令使用 zsh。首次启动 `demo` profile 在数据库内创建 `employee`、`engineer`、`supervisor` 三个本地演示账号，初始密码使用环境变量。已创建账号的密码由数据库持久化。请在另一个终端启动门户。

```bash
cd web
npm ci
npm run dev
```

打开 Vite 输出的本地地址。员工可在「排障助手」输入 `VPN`，或在「自助知识库」打开 `KB-NET-001`。切换主管账号，在词条页提交修订，在审核台比较内容并发布。员工刷新词条后即可看到新版本。

启用真实模型时，在运行命令前通过环境注入 `MODEL_BASE_URL`（OpenAI 兼容 API 根地址，通常包含 `/v1`）、`MODEL_NAME` 和 `MODEL_API_KEY`，将 profile 改成 `demo,ai`。仅使用仿真故障和 SOP 做外部模型联调。

### 工单与设备台账

员工可在「工单工作台」提交报修并关联本人设备。工程师可领取待处理工单并提交处理结果。员工验收后关闭，主管可查看全部工单与设备。状态流转会记录时间线。演示账号 `employee`、`engineer` 和 `supervisor` 可用于走通流程，也可运行 `python3 scripts/smoke_ticket.py`。

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/assets` | 员工查看本人设备，主管查看台账 |
| `GET /api/tickets` | 查询当前账号可见工单 |
| `POST /api/tickets` | 员工提交 `{title,description,assetId?}` |
| `POST /api/tickets/{no}/claim` | 工程师领取待处理工单 |
| `POST /api/tickets/{no}/resolve` | 工程师提交 `{steps}` |
| `POST /api/tickets/{no}/close` | 报修员工验收关闭 |

### Wiki 向量同步和混合检索

`vector` profile 可与 `demo`、`ai` 组合。Chat 继续用 `MODEL_*`，Embedding 使用自己的 OpenAI 兼容端点和模型。为同一个 Qdrant 集合配置固定的 Embedding 模型及维度。更换模型时指定新集合，即使新旧模型的维度相同。

```bash
export EMBEDDING_BASE_URL="https://<embedding-endpoint>/v1"
export EMBEDDING_MODEL="<embedding-model>"
export EMBEDDING_DIMENSIONS="<输出维度>"
export QDRANT_WIKI_COLLECTION=itxia_wiki
# 通过本地环境注入 EMBEDDING_API_KEY
mvn -Dspring-boot.run.profiles=demo,ai,vector spring-boot:run
```

默认连接 `http://127.0.0.1:6333`。远程 Qdrant 可通过 `QDRANT_URL`、`QDRANT_API_KEY` 配置。程序会创建缺失的 Cosine 集合，并核验已有集合的维度。同步任务默认每轮结束后等待 5 秒，可通过 `QDRANT_WIKI_POLL_MILLIS` 调整。它以 MySQL 已发布版本为准，启动后补齐种子词条，发现新版后覆盖同一词条的 Qdrant 向量，失败后下轮重试。向量使用标题、症状摘要及完整正文的前 4,000 字符。

检索融合 MySQL 全文排名和 Qdrant 相似度排名，返回最多 5 个候选。向量命中的词条与版本会再到 MySQL 校验，正文由 AI 读取已发布记录。新版本发布后会立刻供 MySQL 查询，在下一轮同步后参与向量检索。向量不可用时继续提供 MySQL 检索。相似度阈值默认 0.4，可用 `QDRANT_WIKI_MIN_SCORE` 按模型调整。

真机联调可在演示数据库和专用集合中运行 `python3 scripts/smoke_wiki_vector.py`。脚本会提交并发布一版 VPN SOP，验证草稿期间索引未变、发布后同一向量点被更新，以及 AI 的答案和来源都使用新版。脚本可选 `ITXIA_SEMANTIC_QUERY` 验证额外的语义查询。

### 截图 OCR 排障

`ocr` profile 使用同机的 [RapidOCR](https://rapidai.github.io/RapidOCRDocs/main/en/install_usage/rapidocr/usage/) CPU 服务，支持 PNG / JPEG，最多 5 MB 和 1,000 万像素。Python 3.12 环境下启动本地服务。首次启动会下载并预热 OCR 模型权重。

```bash
python3 -m venv services/ocr/.venv
services/ocr/.venv/bin/pip install -r services/ocr/requirements.txt
services/ocr/.venv/bin/python services/ocr/server.py
```

用 `demo,ai,ocr` profile 启动后端，若也要启用混合检索则使用 `demo,ai,vector,ocr`。默认 OCR 端口为 8092，可通过 `ITXIA_OCR_URL` 改用其他本机端口。截图保存在 `uploads/screenshots`，可用 `ITXIA_ATTACHMENT_DIR` 指定本机目录。

员工先在排障助手选择截图，页面会显示识别出的错误码和可展开的识别文字。提交排障时只需要截图 ID，也可补充故障现象。服务端检查截图是否属于当前用户。传给 Chat 模型的截图信息限于本地提取的错误码，截图和完整识别文字保留在本机。OCR 不可用或图片没有可识别错误码时，可补充文字继续排障。

在演示库运行 `services/ocr/.venv/bin/python scripts/smoke_screenshot_ocr.py`，脚本生成仿真的软件安装报错截图，验证 `0x80070005` 能引用 `KB-SYS-001`。未启用 Chat 时可加 `--wiki-only` 验证本地 Wiki 查询路径。

### 前后端接口

[OpenAPI 联调契约](docs/openapi.yaml)

业务响应为 `{code, message, data}`，成功时 `code=OK`。登录后发送 `Authorization: Bearer <accessToken>`。JWT 的 `sub` 为用户 ID，`role` 为单角色，服务端负责授权。

| 方法与路径 | 请求或说明 |
| --- | --- |
| `POST /api/auth/login` | `{username,password}` → `{accessToken,realName,role,expiresIn}` |
| `GET /api/kb/articles?q=VPN` | 已发布词条列表 |
| `GET /api/kb/articles/{code}` | 当前已发布正文和版本 |
| `POST /api/attachments/upload` | multipart 字段 `file` → `{attachmentId,status,text,errorCodes}` |
| `POST /api/ai/troubleshoot` | `{question?,attachmentId?}` → `{mode,answer,sources}` |
| `GET /api/kb/review` | 主管查询待审核草稿 |
| `POST /api/kb/review/{code}/drafts` | 主管提交 `{contentMd}` 创建修订草稿 |
| `POST /api/kb/review/{code}/drafts/{version}/decision` | 主管提交 `{publish,comment?}` 发布或驳回 |

冒烟检查请使用可写的演示数据库，并在同一个已设置演示密码的环境运行 `python3 scripts/smoke.py`。开启模型后运行 `python3 scripts/smoke.py --model`。脚本会发布一个新的 VPN 词条版本。

A/B 联调时在此版 DDL 上继续确认工单与台账接口。Redis 和 Qdrant 已纳入 Compose。自动派单、挂起与重开、催单评价、SLA 看板、多 Agent/HITL、KCS 自动起草和 MCP 是后续里程碑。

---

## 设计目标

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
