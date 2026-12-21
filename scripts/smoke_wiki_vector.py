"""Publish a Wiki revision and verify Qdrant and Spring AI against a disposable demo database."""

import json
import os
import re
from time import monotonic, sleep
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import Request, urlopen

from smoke import CODE, call, login

QDRANT = os.getenv("QDRANT_URL", "http://127.0.0.1:6333").rstrip("/")
COLLECTION = quote(os.getenv("QDRANT_WIKI_COLLECTION", "itxia_wiki"), safe="")
PATH = f"/api/kb/articles/{CODE}"


def index_point(version):
    deadline = monotonic() + 90
    headers = {"Content-Type": "application/json"}
    key = os.getenv("QDRANT_API_KEY")
    if key:
        headers["api-key"] = key
    request = Request(
        f"{QDRANT}/collections/{COLLECTION}/points/scroll",
        headers=headers,
        data=json.dumps({
            "limit": 2,
            "with_payload": True,
            "with_vector": True,
            "filter": {"must": [{"key": "code", "match": {"value": CODE}}]},
        }).encode(),
    )
    while monotonic() < deadline:
        try:
            with urlopen(request, timeout=5) as response:
                points = json.load(response)["result"]["points"]
        except HTTPError as error:
            if error.code != 404:
                raise
            points = []
        if len(points) == 1 and points[0]["payload"]["version"] == version:
            return points[0]
        sleep(1)
    raise AssertionError(f"Qdrant 未同步 {CODE} v{version}")


def verify():
    employee = login("employee")
    supervisor = login("supervisor")
    old = call(PATH, token=employee)
    old_point = index_point(old["currentVersion"])

    semantic_query = os.getenv("ITXIA_SEMANTIC_QUERY")
    if semantic_query:
        path = "/api/kb/articles?" + urlencode({"q": semantic_query})
        assert any(hit["articleCode"] == CODE for hit in call(path, token=employee)), "语义检索未召回 VPN"

    draft_path = f"/api/kb/review/{CODE}/drafts"
    marker = "KCS-VPN-" + str(old["currentVersion"] + 1)
    # Place a unique release marker near the beginning so it is included in the embedding input.
    old_content = re.sub(r"^本版排障核对代号为 KCS-VPN-\d+。\n\n", "", old["contentMd"])
    content = f"本版排障核对代号为 {marker}。\n\n" + old_content
    draft = call(draft_path, token=supervisor, body={"contentMd": content})
    assert call(PATH, token=employee) == old
    assert index_point(old["currentVersion"])["vector"] == old_point["vector"]

    version = draft["versionNo"]
    call(f"{draft_path}/{version}/decision", token=supervisor, body={"publish": True})
    assert call(PATH, token=employee)["currentVersion"] == version
    new_point = index_point(version)
    assert new_point["id"] == old_point["id"]
    assert new_point["vector"] != old_point["vector"], "发布后向量内容没有更新"

    answer = call("/api/ai/troubleshoot", token=employee, body={
        "question": "VPN 无法连接。请先用 VPN 搜索 Wiki，再读取命中词条，告诉我本版排障核对代号和词条版本。",
    })
    assert answer["mode"] == "MODEL", "AI 调用回退为 Wiki 查询"
    assert any(item["articleCode"] == CODE and item["currentVersion"] == version and marker in item["contentMd"]
               for item in answer["sources"]), "AI 引用未使用新版词条"
    assert marker in answer["answer"], "AI 回答未体现新版核对代号"
    print(f"PASS: {CODE} v{old['currentVersion']} → v{version}, Qdrant vector replaced, AI cited the new SOP")


if __name__ == "__main__":
    verify()
