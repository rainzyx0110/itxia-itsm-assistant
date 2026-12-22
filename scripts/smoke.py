"""Exercise JWT, Wiki visibility and the troubleshooting endpoint against a disposable demo database."""

import json
import os
import sys
from urllib.error import HTTPError
from urllib.request import Request, urlopen

BASE = os.getenv("ITXIA_URL", "http://127.0.0.1:8080")
PASSWORD = os.environ["ITXIA_DEMO_PASSWORD"]
CODE = "KB-NET-001"


def call(path, *, token=None, body=None, expected=200, method=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    resolved_method = method or ("POST" if body is not None else "GET")
    request = Request(
        BASE + path, headers=headers, method=resolved_method,
        data=None if body is None else json.dumps(body).encode(),
    )
    try:
        response = urlopen(request, timeout=90)
    except HTTPError as error:
        response = error
    with response:
        if response.status != expected:
            raise RuntimeError(f"{path}: expected {expected}, received {response.status}")
        payload = json.load(response)
        return payload.get("data", payload)


def login(user):
    return call("/api/auth/login", body={"username": user, "password": PASSWORD})["accessToken"]


def verify():
    assert call("/actuator/health")["status"] == "UP"
    call("/api/kb/articles", expected=401)
    employee = login("employee")
    supervisor = login("supervisor")
    call("/api/kb/review", token=employee, expected=403)
    found = call("/api/kb/articles?q=VPN", token=employee)
    assert found[0]["articleCode"] == CODE
    article_path = f"/api/kb/articles/{CODE}"
    old = call(article_path, token=employee)
    content = old["contentMd"] + "\n\n补充：请记录 VPN 客户端版本。"
    draft_path = f"/api/kb/review/{CODE}/drafts"
    draft = call(draft_path, token=supervisor, body={"contentMd": content})
    assert call(article_path, token=employee) == old
    call(draft_path, token=supervisor, body={"contentMd": content}, expected=409)
    pending = call("/api/kb/review", token=supervisor)
    assert any(item == draft for item in pending)
    decision_path = f"{draft_path}/{draft['versionNo']}/decision"
    call(decision_path, token=employee, body={"publish": True}, expected=403)
    call(decision_path, token=supervisor, body={"publish": True})
    call(decision_path, token=supervisor, body={"publish": True}, expected=409)
    published = call(article_path, token=employee)
    assert published["contentMd"] == content and published["currentVersion"] == draft["versionNo"]
    question = "公司 VPN 连不上，请检索 VPN 的词条并读取完整正文，给出排查步骤。"
    answer = call("/api/ai/troubleshoot", token=employee, body={"question": question})
    assert any(item["articleCode"] == CODE for item in answer["sources"])
    assert answer["mode"] == ("MODEL" if "--model" in sys.argv else "WIKI")
    print(f"PASS: JWT/RBAC, Wiki search, draft visibility, publish, troubleshooting ({answer['mode']})")


if __name__ == "__main__":
    verify()
