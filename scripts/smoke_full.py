"""End-to-end smoke: AI routing, HITL ticket action, KCS review, review close, dashboard and MCP.

Run against a disposable demo database with the backend in demo profile and no external model required.
"""

import json
import os
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

from smoke import BASE, call, login


def raw_post(url, headers, body):
    request = Request(url, headers=headers, data=json.dumps(body).encode())
    with urlopen(request, timeout=30) as response:
        return response.read().decode(), response.headers


def mcp_call(session_id, token, method, params=None, request_id=1):
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
        "Accept": "application/json, text/event-stream",
    }
    if session_id:
        headers["Mcp-Session-Id"] = session_id
    body = {"jsonrpc": "2.0", "method": method, "params": params or {}}
    if request_id is not None:
        body["id"] = request_id
    text, response_headers = raw_post(BASE + "/mcp", headers, body)
    new_session = response_headers.get("Mcp-Session-Id") or session_id
    if request_id is None:
        return None, new_session
    stripped = text.strip()
    if stripped.startswith("{"):
        return json.loads(stripped), new_session
    for line in text.splitlines():
        if line.startswith("data:"):
            return json.loads(line[5:]), new_session
    raise AssertionError("MCP 响应没有 data 事件：" + text[:200])


def verify():
    suffix = uuid4().hex[:8]
    employee = login("employee")
    engineer = login("engineer")
    supervisor = login("supervisor")

    engineers = call("/api/users?role=ENGINEER", token=supervisor)
    engineer_id = next(row["id"] for row in engineers if row["username"] == "engineer")

    # 1) 排障路由 → HYBRID 交接 → HITL 报修卡片
    first = call("/api/ai/chat", token=employee, body={
        "message": f"公司的 VPN 突然无法连接，提示证书过期，编号 {suffix}",
    })
    assert first["intent"] == "TROUBLESHOOT" and first["sources"], first["intent"]
    conversation_id = first["conversationId"]
    hybrid = call("/api/ai/chat", token=employee, body={
        "message": "按步骤处理后还是不行，请帮我转报修",
        "conversationId": conversation_id,
    })
    assert hybrid["intent"] == "HYBRID", hybrid["intent"]
    card = next(item for item in hybrid["actionCards"] if item["type"] == "SUBMIT_TICKET")

    confirmed = call(f"/api/ai/actions/{card['token']}/confirm", token=employee, body={
        "title": f"VPN 证书过期仿真报修 {suffix}",
        "description": f"已按 KB-NET-001 排查仍失败，最后报错为证书过期（{suffix}）。",
        "category": "NETWORK",
        "priority": "P2",
    })
    ticket_no = confirmed["data"]["ticketNo"]
    conversation = call(f"/api/ai/conversations/{conversation_id}", token=employee)["conversation"]
    assert conversation["linkedTicketId"] and conversation["troubleshootOutcome"] == "TICKET_CREATED"

    # 2) 工程师处理、SLA 暂停恢复与 KCS 起草
    call(f"/api/tickets/{ticket_no}/assign", token=supervisor, body={"engineerId": engineer_id})
    call(f"/api/tickets/{ticket_no}/start", token=engineer, body={})
    call(f"/api/tickets/{ticket_no}/waiting", token=engineer, body={"content": "请确认 VPN 客户端版本"})
    call(f"/api/tickets/{ticket_no}/reply", token=employee, body={"content": "已升级到企业软件中心最新版"})
    call(f"/api/tickets/{ticket_no}/waiting", token=engineer, body={"content": "请确认系统时间"})
    call(f"/api/tickets/{ticket_no}/resume", token=engineer, body={})
    call(f"/api/tickets/{ticket_no}/resolve", token=engineer, body={
        "rootCause": f"VPN 证书缓存损坏（{suffix}）",
        "steps": f"1. 打开企业软件中心\n2. 重置 VPN 配置\n3. 重新登录并验证（{suffix}）",
        "kcs": True,
    })

    draft = None
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        pending = call("/api/kb/review", token=supervisor)
        draft = next((item for item in pending if item["sourceTicketNo"] == ticket_no), None)
        if draft:
            break
        time.sleep(0.5)
    assert draft and draft["aiDiffSummary"], "KCS 草稿未生成"
    call(f"/api/kb/review/{draft['articleCode']}/drafts/{draft['versionNo']}/decision",
         token=supervisor, body={"publish": True, "comment": "smoke 审核通过"})
    published = call(f"/api/kb/articles/{draft['articleCode']}", token=employee)
    assert published["currentVersion"] == draft["versionNo"] and published["contentMd"]

    # 3) 员工验收评价，工单自动关闭
    review = call(f"/api/tickets/{ticket_no}/review", token=employee, body={
        "overallScore": 5, "speedScore": 5, "qualityScore": 5,
        "tags": ["一次根治", "响应神速"], "comment": "smoke 全链路验证",
    })
    assert review["overallScore"] == 5
    assert call(f"/api/tickets/{ticket_no}", token=employee)["ticket"]["status"] == "CLOSED"

    # 4) 主管大屏与审计
    dashboard = call("/api/dashboard", token=supervisor)
    assert dashboard["overview"]["totalTickets"] >= 20
    assert dashboard["overview"]["selfServiceRate"] >= 0
    audits = call("/api/audit/logs?channel=WEB", token=supervisor)
    assert any(row["toolName"] == "prepare_ticket_submission" for row in audits)

    # 5) MCP Streamable HTTP：令牌鉴权、工具列表、只读调用与幂等写工具
    target = next(row for row in call("/api/users?role=EMPLOYEE", token=supervisor) if row["username"] == "employee")
    issued = call("/api/mcp-tokens", token=supervisor, body={
        "userId": target["id"], "label": f"smoke-{suffix}", "expiresInDays": 1,
    })
    token = issued["token"]
    try:
        _, session = mcp_call(None, token, "initialize", {
            "protocolVersion": "2025-06-18", "capabilities": {},
            "clientInfo": {"name": "itxia-smoke", "version": "1.0"},
        })
        mcp_call(session, token, "notifications/initialized", {}, request_id=None)
        tools, _ = mcp_call(session, token, "tools/list")
        names = {tool["name"] for tool in tools["result"]["tools"]}
        assert names == {
            "search_wiki_index", "read_wiki_article", "query_my_assets", "query_ticket_progress",
            "submit_ticket", "urge_ticket", "review_ticket",
        }
        assets_result, _ = mcp_call(session, token, "tools/call", {"name": "query_my_assets", "arguments": {}})
        assert "IT-LP-DEMO-001" in assets_result["result"]["content"][0]["text"]

        unconfirmed, _ = mcp_call(session, token, "tools/call", {"name": "submit_ticket", "arguments": {
            "title": "MCP 幂等仿真", "description": "未确认不应创建", "category": "SOFTWARE",
            "priority": "P4", "confirmed": False, "idempotencyKey": f"unconfirmed-{suffix}",
        }})
        assert "尚未提交" in unconfirmed["result"]["content"][0]["text"]
        args = {
            "title": f"MCP 幂等仿真 {suffix}", "description": "外部 MCP 客户端提交",
            "category": "SOFTWARE", "priority": "P4", "confirmed": True,
            "idempotencyKey": f"key-{suffix}",
        }
        first_call, _ = mcp_call(session, token, "tools/call", {"name": "submit_ticket", "arguments": args})
        second_call, _ = mcp_call(session, token, "tools/call", {"name": "submit_ticket", "arguments": args})
        first_data = json.loads(first_call["result"]["content"][0]["text"])
        second_data = json.loads(second_call["result"]["content"][0]["text"])
        assert first_data["ticketNo"] == second_data["ticketNo"]
    finally:
        call(f"/api/mcp-tokens/{issued['id']}", token=supervisor, method="DELETE")

    print("PASS: AI route/HYBRID/HITL, ticket SLA, KCS review, evaluation, dashboard, MCP auth & idempotency")


if __name__ == "__main__":
    verify()
