"""Verify the role-based ticket lifecycle, SLA pause/resume and review against a demo database."""

from smoke import call, login

employee, engineer, supervisor = (login(role) for role in ("employee", "engineer", "supervisor"))
asset = call("/api/assets", token=employee)[0]
assert asset["assetNo"] == "IT-LP-DEMO-001"
assert not any(row["id"] == asset["id"] for row in call("/api/assets", token=engineer))
assert any(row["id"] == asset["id"] for row in call("/api/assets", token=supervisor))

engineers = call("/api/users?role=ENGINEER", token=supervisor)
engineer_id = next(row["id"] for row in engineers if row["username"] == "engineer")

payload = {
    "title": "仿真办公软件故障",
    "description": "安装失败，请检查软件分配。",
    "category": "SOFTWARE",
    "priority": "P3",
    "assetId": asset["id"],
}
call("/api/tickets", token=engineer, body=payload, expected=403)
no = call("/api/tickets", token=employee, body=payload)
path = "/api/tickets/" + no


def detail(token):
    return call(path, token=token)


def status(token):
    row = detail(token)["ticket"]
    assert row["assetNo"] == asset["assetNo"]
    return row["status"]


# Auto-assignment may assign any online engineer. The supervisor deterministically assigns this ticket.
call(path + "/assign", token=supervisor, body={"engineerId": engineer_id})
assert status(engineer) == "ASSIGNED"
call(path + "/assign", token=employee, body={"engineerId": engineer_id}, expected=403)
call(path + "/start", token=employee, body={}, expected=403)
call(path + "/start", token=engineer, body={})
assert status(employee) == "IN_PROGRESS"
urge = call(path + "/urge", token=employee, body={})
assert urge["urgeCount"] >= 1

call(path + "/waiting", token=engineer, body={"content": "请补充软件版本和错误提示"})
paused = detail(employee)["ticket"]
assert paused["status"] == "WAITING_USER" and paused["slaPausedAt"] is not None

call(path + "/reply", token=employee, body={"content": "版本 16.4，提示许可证不可用"})
assert status(employee) == "IN_PROGRESS"

call(path + "/waiting", token=engineer, body={"content": "再确认系统时间"})
call(path + "/resume", token=engineer, body={})
assert status(employee) == "IN_PROGRESS"

call(path + "/resolve", token=engineer, body={
    "rootCause": "企业软件中心应用分配未同步",
    "steps": "重新同步应用分配并重启客户端。",
    "kcs": False,
})
assert status(employee) == "RESOLVED"

call(path + "/close", token=employee, body={})
assert status(supervisor) == "CLOSED"

print("PASS: asset visibility, role checks, assignment, start, waiting pause, reply resume, resolve and close")
