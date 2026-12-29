# IT侠 · 企业运维报修助手（ITXia Enterprise ITSM Assistant）

> 面向企业 IT 运维场景的智能报修与多智能体协同平台
> 技术栈：**Java 21 · Spring Boot 4.1 · Spring AI 2.0.1（Multi-Agent + MCP 2.0 Streamable HTTP） · MyBatis-Plus · MySQL 8 · Redis 7 · Qdrant · RapidOCR (ONNX) · Vue 3 + ECharts**

---

## 项目文档

- [功能说明（角色、页面与操作手册）](docs/功能说明.md)
- [开发日志（架构、问题处理与验收记录）](docs/开发日志.md)
- [OpenAPI 接口契约](docs/openapi.yaml)
- [原始设计文档](docs/superpowers/specs/2026-12-21-itxia-enterprise-itsm-design.md)

---

## 当前可运行版本

项目已完成从「员工报修 / AI 排障」到「主管 SLA 治理 / KCS 知识沉淀 / 外部 MCP 接入」的完整闭环：

- **多 Agent AI 服务台**：`RouterAgent` 意图路由 → `TroubleshootAgent`（Wiki 混合检索 + 设备感知）→ `TicketOpsAgent`（工单/资产/催单/评价）；`HYBRID` 交接会把排障摘要、命中词条、OCR 错误码和截图自动带入报修确认卡片。
- **HITL 写操作保护**：所有 AI 写操作只生成带 `actionToken` 的确认卡片（5 分钟 TTL，数据库原子消费 + Redis 催单冷却），确认后在事务内落库；管理端操作全部使用服务端角色校验。
- **工单全生命周期**：`PENDING_ASSIGN → ASSIGNED → IN_PROGRESS → WAITING_USER → RESOLVED → CLOSED`，支持取消、重开返工、转派、主管改派、催单升级、验收评价；所有动作写入不可变时间线。
- **智能派单与 SLA**：按技能组、实时加权负载、近 30 天 SLA 达标率、满意度计算派单分；P1–P4 双阶段 SLA、挂起扣减、1 分钟巡检预警/违约升级、员工补充信息自动恢复、返工顺延。
- **KCS 闭环**：工程师结单勾选沉淀后，后台编译成全新词条或修订草稿，主管在 Diff 审核台发布；工单返工重开自动作废未审核草稿；发布后下一轮同步 Qdrant。
- **知识库**：MySQL ngram 全文 + Qdrant 摘要向量 RRF 融合检索，词条版本、修订草稿、驳回/发布、有用率反馈；无向量服务时自动回退 MySQL。
- **截图 OCR 排障**：本地 RapidOCR（只监听环回地址）提取错误码；截图与完整识别文字留在本机，仅错误码注入模型上下文。
- **三角色 Web 门户**：员工 AI 助手 / 我的工单 / 自助知识库 / 设备台账；工程师工作台；主管 ECharts 效能大屏 / 派单调度台 / Wiki Diff 审核台 / 台账管理 / SLA 配置 / AI 与 MCP 审计中心。
- **MCP Streamable HTTP Server `/mcp`**：7 个工具 + `wiki://index`、`wiki://article/{code}` 资源；外部令牌 SHA-256 存库，写工具强制 `confirmed=true` + `idempotencyKey`，调用统一写入审计。
- **演示数据**：3 个部门、6 个业务账号和 1 个演示管理员、12 台设备、16 篇 SOP、20 张历史工单、30 个 AI 排障会话（18 个自助解决，演示自助解决率 60%）。

> 外部 Chat / Embedding / RapidOCR 均为可选增强：没有模型密钥时系统使用确定性路由、Wiki 检索与本地工具编排完成完整演示；启用 `vector` 时使用 Qdrant；启用 `ocr` 时使用本地 RapidOCR 服务。Redis 不可用时催单冷却自动回退到 MySQL 时间线校验。

---

## 快速启动

### 本地答辩模式

需安装 Docker Compose（支持 `!override`）、Java 21、Maven、Node.js、Python 3.12、uv 和 curl。以下脚本适用于 macOS / Linux。首次准备会下载 [Xenova 的 BGE 小型中文 ONNX 模型](https://huggingface.co/Xenova/bge-small-zh-v1.5)，用于本地 512 维向量检索。更新后端后请重新打包。

```bash
./scripts/prepare-demo.sh
python3 scripts/demo.py start --full --model-env /path/to/private/model.env
```

- 打开 [本地服务台](http://127.0.0.1:18601/)，后端端口为 18600。另开终端运行 `python3 scripts/demo.py status` 检查 API 和网页。侧栏显示本次启动以来最近一次排障使用的模式。选择员工并点击「网络连接」，看到「模型推理」和带版本的知识引用，即可确认本次调用成功。
- 私有文件使用 `MODEL_BASE_URL`、`MODEL_NAME`、`MODEL_API_KEY`，也支持 `DEEPSEEK_BASE_URL`、`DEEPSEEK_MODEL`、`DEEPSEEK_API_KEY`。默认用带随机令牌的环回适配器，通过 curl 将同步聊天请求转给配置的 HTTPS 服务，地址末尾追加 `/chat/completions`。需联网且模型支持工具调用。适配器不提供上游流式转发。兼容 Spring AI 的服务可用 `--direct` 跳过适配器。省略模型文件时默认走本地知识库。省略 `--full` 时不启动 OCR 和向量服务。
- 截图及 OCR 全文由本地服务保存。未提取到有效故障码时，需要手动补充描述。手动输入的文字、模型调用的工具返回值（如知识库内容和本人设备信息）会参与模型推理，答辩请用演示数据。
- 按 Ctrl+C 停止应用，然后执行 `python3 scripts/demo.py down` 停止演示容器并保留数据。演示和测试共用本机端口，切换前先停止上一组。不要删除 `data/demo-password`，它与持久化的演示账号对应。
- 回归测试使用另一组 Docker 数据卷。把启动命令加上 `--test`，另开终端执行 `python3 scripts/demo.py verify`，仅调用 18610 测试后端。测试会创建和修改测试数据。测试后按 Ctrl+C，再运行 `python3 scripts/demo.py down --test`。

### 手动启动

需要 Java 21、Maven 3.9+、Docker Compose、Node 22.12+（或兼容 Vite 7 的更高版本）。

```bash
docker compose up -d --wait

export ITXIA_JWT_SECRET="$(openssl rand -hex 32)"
read -rs 'ITXIA_DEMO_PASSWORD?设置演示密码（至少 12 字符）: '
export ITXIA_DEMO_PASSWORD

mvn -Dspring-boot.run.profiles=demo spring-boot:run
```

默认后端监听 `127.0.0.1:8080`。如端口被占用：

```bash
mvn -Dspring-boot.run.profiles=demo -Dspring-boot.run.arguments=--server.port=8082 spring-boot:run
```

另开终端启动 Vue 门户：

```bash
cd web
npm ci
npm run dev
```

打开 Vite 输出的地址。若后端不是 8080，可用 `VITE_API_PROXY=http://127.0.0.1:8082 npm run dev`。

### 演示账号

首次以 `demo` profile 启动时，使用 `ITXIA_DEMO_PASSWORD` 创建以下账号（密码由数据库持久化，不会在重启时重置）：

| 账号 | 姓名 | 角色 | 说明 |
| --- | --- | --- | --- |
| `employee` | 林晓 | 报修员工 | 财务部；AI 助手 / 工单 / 2 台设备 |
| `employee2` | 赵敏 | 报修员工 | 运营部；用于多员工隔离验证 |
| `engineer` | 陈工 | 运维工程师 | 网络 / 软件技能组 |
| `engineer2` | 李工 | 运维工程师 | 硬件 / 打印技能组 |
| `engineer3` | 周工 | 运维工程师 | 软件 / 账号 / 安全 / 网络技能组 |
| `supervisor` | 王经理 | 运维主管 | 全部工单、SLA 看板、知识审核、审计与配置 |
| `qianyu` | 系统管理员 | 运维主管 | 本机演示默认管理员；默认密码 `123456`，可用 `ITXIA_DEMO_ADMIN_USERNAME` / `ITXIA_DEMO_ADMIN_PASSWORD` 覆盖 |

登录页会读取 `/api/auth/demo-accounts` 展示「角色体验」面板；该免密入口只在 `demo` profile 下注册并受 `itxia.demo-login-enabled` 控制，设置 `ITXIA_DEMO_LOGIN_ENABLED=false` 可关闭两个免密接口。正式部署不要启用 `demo` profile。

### 五步演示剧本

1. 用 `employee` 登录 → **智能排障** → 输入 `公司 VPN 连不上，怎么排查？`（或拖入报错截图）。观察 Agent 路由徽章、工具调用明细、引用词条和版本。
2. 点击 **未解决 · 一键转报修**（或继续回复“按步骤处理后还是不行，帮我报修”）。确认卡片自动带入设备、分类、SLA 优先级、已排查词条、OCR 错误码与截图；核对后点击 **确认提交工单**。
3. 用 `engineer` 登录 → **工单工作台** → 开始处理 → 挂起待补充（SLA 暂停）→ 结单并勾选沉淀知识库。用 `employee` 补充信息后 SLA 自动恢复。
4. 用 `supervisor` 登录 → **Wiki 审核台** 查看 AI 变更说明与左右 Diff → 批准发布；再回员工端提问，回答会引用新版本。
5. 用 `supervisor` 打开 **效能大屏**、**派单调度台**、**AI / MCP 审计**：签发 MCP 令牌，按页面配置片段从 MCP Inspector / IDE 连接 `/mcp` 调用工具，审计流水会标注 `channel=MCP`。

---

## 主要接口

业务响应统一为 `{code, message, data}`，成功时 `code=OK`。登录后发送 `Authorization: Bearer <accessToken>`；JWT `sub` 为用户 ID，`role` 为单角色，服务端再次校验权限。

### 认证与组织

| 方法与路径 | 说明 |
| --- | --- |
| `POST /api/auth/login` | `{username,password}` → `{userId,username,realName,role,accessToken,expiresIn}` |
| `GET /api/me` | 当前账号与技能标签 |
| `GET /api/users?role=ENGINEER` | 主管查看账号列表与负载 |
| `GET /api/engineers` | 工程师目录（派单/转派选择） |
| `GET /api/departments` | 部门列表 |
| `GET /api/auth/demo-accounts` / `POST /api/auth/demo-login` | 仅 demo profile |

### 工单、SLA 与设备

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/tickets?status=&priority=&q=` | 按角色返回可见工单（员工本人 / 工程师本人或抢单池 / 主管全部） |
| `GET /api/tickets/{no}` | 详情：SLA、AI 预诊摘要、设备、时间线、评价、附件 |
| `POST /api/tickets` | 员工提交 `{title,description,category,priority,assetId?,attachmentIds?}` |
| `POST /api/tickets/{no}/claim` | 领取抢单池或开始本人已派工单 |
| `POST /api/tickets/{no}/start` | 已派单工程师开始处理，锁定响应 SLA |
| `POST /api/tickets/{no}/waiting` / `reply` / `resume` | 挂起待补充 / 员工补充 / 恢复处理，自动暂停或顺延解决 SLA |
| `POST /api/tickets/{no}/transfer` | 工程师转派或退回抢单池，`{engineerId?,reason}` |
| `POST /api/tickets/{no}/assign` | 主管派单/改派，`{engineerId}` |
| `POST /api/tickets/{no}/resolve` | 提交 `{rootCause,steps,kcs}`；`kcs=true` 触发后台编译 |
| `POST /api/tickets/{no}/close` / `reopen` / `cancel` | 验收关闭 / 返工重开 / 取消 |
| `POST /api/tickets/{no}/review` | 员工验收评价，提交后自动关闭工单 |
| `POST /api/tickets/{no}/urge` | 员工催单；30 分钟冷却，累计 2 次升级主管 |
| `GET /api/assets` | 员工本人设备 / 主管全部设备（工程师可查看本人及已派工单关联设备） |
| `POST /api/assets`、`PUT /api/assets/{id}`、`DELETE /api/assets/{id}` | 主管维护设备台账（删除仍有未结工单的设备返回 409） |
| `POST /api/assets/import` | 主管上传 CSV 批量导入/更新 |
| `GET /api/assets/{id}/tickets` | 设备完整历史报修 |
| `GET /api/sla/policies`、`PUT /api/sla/policies/{priority}` | SLA 策略查询与配置 |
| `GET /api/dashboard`、`GET /api/dashboard/workload` | 主管效能大屏数据与调度负载 |
| `GET /api/notifications`、`POST /api/notifications/{id}/read`、`GET /api/notifications/stream` | 站内通知与 SSE |

### AI、KCS 与 MCP

| 方法与路径 | 说明 |
| --- | --- |
| `POST /api/ai/chat` | 多 Agent 对话 `{message?,attachmentId?,attachmentIds?,conversationId?}` → 路由、引用、工具明细、确认卡片与会话槽位 |
| `POST /api/ai/chat/stream` | SSE 版（`routing` / `tool_call` / `token` / `action_card` / `done`） |
| `POST /api/ai/actions/{token}/confirm` / `cancel` | HITL 确认或取消，确认体可覆盖卡片字段 |
| `GET /api/ai/conversations`、`GET/DELETE /api/ai/conversations/{id}` | 历史会话、消息与上下文槽位 |
| `GET /api/ai/model-status` | 最近一次排障模式，未调用时为 UNTESTED，未启用时为 DISABLED |
| `POST /api/ai/conversations/{id}/outcome` | 仅接受员工确认 `SELF_RESOLVED`，转单结果由系统关联工单后写入 |
| `POST /api/ai/troubleshoot` | 兼容原单轮排障接口（`mode=MODEL/WIKI`） |
| `POST /api/attachments/upload` | 上传 PNG/JPEG 截图，返回 `{attachmentId,status,text,errorCodes}` |
| `GET /api/kb/articles?q=&category=`、`GET /api/kb/articles/{code}` | 已发布词条混合检索与正文 |
| `POST /api/kb/articles/{code}/feedback` | 词条有用率反馈 |
| `GET/POST /api/kb/review...` | 主管待审核队列、创建草稿、发布/驳回（Diff 与 AI 变更说明） |
| `POST /api/kb/articles`、`GET /api/kb/admin/articles` | 主管新建词条与全量词条管理 |
| `GET /api/audit/logs` | 主管按渠道/Agent/工具筛选工具审计 |
| `GET/POST/DELETE /api/mcp-tokens` | 主管签发、查看与吊销 MCP 接入令牌 |
| `/mcp` | Streamable HTTP MCP Server（需 `Authorization: Bearer <mcp_api_key>`） |

完整契约见 [docs/openapi.yaml](docs/openapi.yaml)。

---

## AI 与 MCP 配置

### 外部 Chat 模型

```bash
export MODEL_BASE_URL="https://<openai-compatible-endpoint>/v1"
export MODEL_NAME="<chat-model>"
export MODEL_API_KEY="<key>"
# 在 demo 后追加 ai profile
mvn -Dspring-boot.run.profiles=demo,ai spring-boot:run
```

无模型时，`mode` 为 `WIKI`（排障）或 `LOCAL`（工单事务本地工具编排）；模型不可用时降级为 Wiki/本地路径，不影响工单、SLA、派单、台账。

### Wiki 向量同步（Qdrant + Embedding）

```bash
export EMBEDDING_BASE_URL="https://<embedding-endpoint>/v1"
export EMBEDDING_MODEL="<embedding-model>"
export EMBEDDING_DIMENSIONS="<输出维度>"
export QDRANT_WIKI_COLLECTION=itxia_wiki
export EMBEDDING_API_KEY="<key>"
mvn -Dspring-boot.run.profiles=demo,ai,vector spring-boot:run
```

Embedding 与 Chat 端点解耦。同步任务按 MySQL 已发布版本补齐/覆盖 Qdrant 点；`QDRANT_URL`、`QDRANT_API_KEY`、`QDRANT_WIKI_MIN_SCORE`、`QDRANT_WIKI_POLL_MILLIS` 可调。普通描述用 MySQL 全文与 Qdrant 语义结果做 RRF。单独搜索受支持的完整故障码时，只匹配已发布词条标题、摘要或正文中的完整代码，不用相似码替代。

### 本地截图 OCR

[下载 7 张模拟故障截图并查看预期识别结果](docs/ocr-samples/) · 软件安装、DNS、VPN、打印机、浏览器证书、系统蓝屏和无错误码的账号锁定。

```bash
python3 -m venv services/ocr/.venv
services/ocr/.venv/bin/pip install -r services/ocr/requirements.txt
services/ocr/.venv/bin/python services/ocr/server.py
```

后端启用 `ocr` profile（可与 `ai,vector` 组合），默认地址 `http://127.0.0.1:8092`。OCR 服务仅绑定环回地址，截图最多 5 MB / 1000 万像素。未启用或不可用时上传仍会落盘，状态为 `UNAVAILABLE`，可补充文字继续排障。

### MCP 接入

1. 主管登录 → **AI / MCP 审计** → **MCP 接入与令牌** → 绑定测试员工并签发令牌；令牌仅展示一次。
2. 客户端配置示例：

```json
{
  "mcpServers": {
    "itxia-itsm": {
      "type": "http",
      "url": "http://127.0.0.1:8080/mcp",
      "headers": { "Authorization": "Bearer <mcp_api_key>" }
    }
  }
}
```

3. 服务暴露 7 个工具：`search_wiki_index`、`read_wiki_article`、`query_my_assets`、`query_ticket_progress`、`submit_ticket`、`urge_ticket`、`review_ticket`；以及资源 `wiki://index`、`wiki://article/{code}`。
4. 写工具必须显式传 `confirmed=true`，并带 `idempotencyKey`；重复调用返回同一次结果。令牌绑定用户，工具内不接收任何 `userId` 参数，无法越权。

---

## 冒烟验证

请先以 `demo` profile 启动，并准备可写的演示数据库；以下脚本使用同一组环境变量：

```bash
export ITXIA_URL=http://127.0.0.1:8080
export ITXIA_DEMO_PASSWORD='<与后端一致>'

python3 scripts/smoke.py                  # JWT/RBAC、Wiki 草稿与发布、本地排障
python3 scripts/smoke.py --model          # 接入模型后验证 MODEL 路径
python3 scripts/smoke_ticket.py           # 工单状态机、SLA 暂停/恢复、催单、验收关闭
python3 scripts/smoke_full.py             # AI 路由/HYBRID/HITL、KCS 审核、评价、大屏、MCP 鉴权与幂等
python3 scripts/verify_features.py        # 逐项验收全部模块（使用可丢弃演示库）
python3 scripts/smoke_wiki_vector.py      # 需要 vector profile + Qdrant
python3 scripts/smoke_screenshot_ocr.py   # 需要 ocr profile；无模型时加 --wiki-only
python3 scripts/verify_screenshot_sops.py # 7 张样例，需 ocr + ai 和真实模型，建议启用 vector
```

`smoke_full.py` 不依赖外部模型，也可在接入模型后运行：它会验证路由、确认卡片、KCS 草稿生成/发布、主管大屏以及 MCP 工具列表与幂等写入；`verify_features.py` 逐项覆盖认证权限、设备台账、SLA、工单全生命周期、Wiki 审核、Agent 模型与卡片、通知大屏和 MCP。

---

## 工程结构

```text
com.itxia
├── common     # Result / 异常处理 / AuthUser / 设置 / JSON
├── iam        # JWT/RBAC、演示账号隔离开关、组织与账号
├── asset      # 设备台账 CRUD、CSV 导入、维保与报修历史
├── ticket     # 工单状态机、派单、催单、评价、时间线
├── sla        # SLA 策略、巡检、看板与调度统计
├── kb         # LLM-Wiki、RRF 混合检索、修订审核、KCS 编译
├── ai         # 路由/排障/工单 Agent、对话槽位、HITL、审计
├── mcp        # Streamable HTTP MCP Server、令牌与工具
├── notify     # 站内通知、SSE
└── attachment # 本地截图存储与 RapidOCR 适配
```

前端在 `web/`：Vue 3 + Vite + ECharts + markdown-it，按角色渲染 AI 工作区、工单母版、知识审核、SLA 大屏、调度、台账、审计与配置页面。

设计背景与原始分工蓝图见 [docs/superpowers/specs/2026-12-21-itxia-enterprise-itsm-design.md](docs/superpowers/specs/2026-12-21-itxia-enterprise-itsm-design.md)。

---

## 数据库迁移

| 迁移 | 内容 |
| --- | --- |
| `V1__base_schema.sql` | 冻结的 15 张业务表 |
| `V2__seed_reference_data.sql` | 部门、SLA P1–P4、基础 Wiki |
| `V3__seed_screenshot_troubleshooting.sql` | OCR 错误码词条 |
| `V4__seed_demo_device.sql` | 初始演示设备 |
| `V5__workflow_extensions.sql` | 催单升级、KCS 来源工单、OCR 状态、HITL 动作令牌、幂等记录、系统设置 |
| `V6__seed_full_knowledge_base.sql` | 补齐 15 篇企业 SOP 词条 |
| `V7__distinguish_legacy_outcomes.sql` | 非预置的旧自助结果标记为 UNVERIFIED，不计入确认解决数 |
| `V8__screenshot_sops.sql` | 新增蓝屏 SOP，更新 5 篇未改动的预置词条并保留旧版。已有后续版本或待审稿时跳过，请通过审核台合并。 |

演示历史工单、设备与 30 个 AI 会话由 `demo` profile 的 `DemoData` 启动器幂等写入（只在无 `IT-DEMO-*`/`demo-conv-*` 数据时执行）。

---

## 设计目标对照

- **AI 越权防护**：Agent 工具从当前 JWT（Web）或 MCP 令牌绑定的用户读取身份，不接受 LLM 传入的 `userId`；Guardrail 拦截 Prompt 注入与跨用户查询。
- **AI 不能直接写库**：`prepare_*` 只创建 `ai_action_token` 与卡片，确认接口原子消费 token 后调用领域服务；MCP 写工具额外要求 `confirmed=true` + 幂等键。
- **精确 SLA**：24×7 自然时，响应与解决阶段独立状态；挂起/待验收暂停，恢复自动累加暂停秒数并顺延；巡检按状态跃迁去重通知。
- **公平派单**：`0.50 × 容量 + 0.30 × 近 30 天解决 SLA 达标率 + 0.20 × 满意度 / 5.0`；P1=2.0、P2=1.5、P3/P4=1.0 加权负载。
- **KCS 闭环**：结单编译 → 主管 Diff 审核 → 发布即时可检索 → 向量下一轮同步；返工作废未审核草稿。
- **可演示降级**：模型、Qdrant、RapidOCR、Redis 任一不可用时，核心工单 / SLA / 台账 / Wiki 检索 / 演示路径仍可继续。
