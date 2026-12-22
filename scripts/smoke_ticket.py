"""Verify the role-based ticket lifecycle against a demo database."""

from smoke import call, login

employee, engineer, supervisor = (login(role) for role in ("employee", "engineer", "supervisor"))
asset = call("/api/assets", token=employee)[0]
assert asset["assetNo"] == "IT-LP-DEMO-001"
assert not call("/api/assets", token=engineer)
assert any(row["id"] == asset["id"] for row in call("/api/assets", token=supervisor))

payload = {"title": "仿真办公软件故障", "description": "安装失败，请检查软件分配。", "assetId": asset["id"]}
call("/api/tickets", token=engineer, body=payload, expected=403)
no = call("/api/tickets", token=employee, body=payload)
path = "/api/tickets/" + no


def status(token):
    row = next(item for item in call("/api/tickets", token=token) if item["ticketNo"] == no)
    assert row["assetNo"] == asset["assetNo"]
    return row["status"]


assert status(engineer) == "PENDING_ASSIGN"
call(path + "/claim", token=employee, body={}, expected=403)
call(path + "/claim", token=engineer, body={})
call(path + "/claim", token=engineer, body={}, expected=409)
assert status(employee) == "IN_PROGRESS"
call(path + "/resolve", token=engineer, body={"steps": "已通过企业软件中心重新分配应用。"})
assert status(employee) == "RESOLVED"
call(path + "/close", token=employee, body={})
assert status(supervisor) == "CLOSED"
print("PASS: asset visibility, ticket role checks, claim, resolve, close")
