"""Run the seven public screenshots against a disposable demo API with OCR and real Chat."""
from pathlib import Path
import json
import re
import sys
from urllib.parse import urlencode

from smoke import call, login
from smoke_screenshot_ocr import upload
from verify_features import raw_request

SAMPLES = Path(__file__).resolve().parents[1] / "docs" / "ocr-samples"
CASES = [
    ("01-install.png", "0x80070005", "KB-SYS-001", ("权限|分配", "软件中心|企业账号")),
    ("02-dns.png", "ERR_NAME_NOT_RESOLVED", "KB-NET-003", ("域名|网址", "办公网络|VPN")),
    ("03-vpn.png", "ERR_VPN_TIMEOUT", "KB-NET-001", ("网关", "网络|网页")),
    ("04-printer.png", "ERR_PRINTER_OFFLINE", "KB-PRINT-001", ("电源|开机", "队列|脱机")),
    ("05-certificate.png", "ERR_CERT_DATE_INVALID", "KB-SOFT-003", ("时间|时区|日期", "停止访问|不要继续|勿继续|不要绕过|不可绕过|禁止绕过|切勿|不能绕过")),
    ("06-stop-code.png", "CRITICAL_PROCESS_DIED", "KB-SYS-002", ("重启|重新启动", "备份", "报修|服务台|联系 IT")),
    ("07-account-no-code.png", "", "KB-ACCT-001", ("停止|不要反复|勿再|不要再", "核验|验证身份|身份验证", "解锁")),
]


def verify_one(token, filename, code, article, checks):
    shot = upload((SAMPLES / filename).read_bytes(), token=token, filename=filename)
    assert shot["status"] == "RECOGNIZED" and shot["text"].strip(), shot["status"]
    assert shot["errorCodes"] == ([code] if code else []), shot["errorCodes"]
    body = {"attachmentIds": [shot["attachmentId"]], "message": ""}
    if not code:
        rejection = raw_request("/api/ai/chat", token=token, body=json.dumps(body).encode(), expected=400)
        assert "补充故障描述" in rejection["message"]
        body["message"] = "域账号已锁定，无法登录"
        print("  PASS 无错误码时要求补充描述，使用同一附件继续")
    hits = call("/api/kb/articles?" + urlencode({"q": code or body["message"]}), token=token)
    reply = call("/api/ai/chat", token=token, body=body)
    sources = {a["articleCode"]: a for a in reply["sources"]}
    answer = reply["answer"]
    print(" ", reply["mode"], reply["intent"], list(sources), answer, flush=True)
    assert reply["mode"] == "MODEL" and reply["intent"] == "TROUBLESHOOT", "未使用真实排障模型"
    assert not reply["actionCards"], "不应发起写操作"
    tools = {t["toolName"] for t in reply["toolCalls"] if t["success"]}
    assert {"search_wiki_index", "read_wiki_article"} <= tools, tools
    assert "query_my_assets" not in tools, "截图排障不应主动读取设备台账"
    assert hits and hits[0]["articleCode"] == article, "首条检索结果不匹配"
    assert set(sources) == {article} and article in answer, "词条缺失或混入无关指引"
    assert set(re.findall(r"KB-[A-Z]+-\d+", answer)) <= sources.keys(), "引用未读词条"
    current = call("/api/kb/articles/" + article, token=token)
    assert sources[article] == current, "引用不是当前发布版"
    assert re.search(rf"{article}\s+v{current['currentVersion']}\b", answer, re.I), "版本标注错误"
    if code:
        assert code in answer and code in current["contentMd"], "回答或正文遗漏故障码"
    if not code:
        assert not re.search(r"(重试|尝试|登录).{0,10}(只会|必然|一定会|将会)延长", answer), "臆测锁定时长"
    for pattern in checks:
        assert re.search(pattern, answer, re.I), f"请复核关键建议 {pattern}"


if __name__ == "__main__":
    selected = sys.argv[1:]
    cases = [case for case in CASES if not selected or case[0][:2] in selected]
    if not cases or set(selected) - {case[0][:2] for case in CASES}:
        sys.exit("用法：verify_screenshot_sops.py [01 ... 07]")
    token = login("employee")
    # Neither partial identifiers nor similar unknown codes should return a different SOP.
    for query in ("ERR_CERT_DATE", "ERR_CERT_DATE_INVALID_OTHER", "0x80070006"):
        assert not call("/api/kb/articles?" + urlencode({"q": query}), token=token), query
    failed = []
    for case in cases:
        print(case[0], flush=True)
        try:
            verify_one(token, *case)
        except Exception as error:
            print("FAIL", type(error).__name__, str(error), flush=True)
            failed.append(case[0])
    if failed:
        sys.exit(f"需复核：{failed}")
    print(f"PASS {len(cases)}/{len(cases)}")
