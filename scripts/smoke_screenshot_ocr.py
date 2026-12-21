"""Exercise screenshot upload, attachment ownership and OCR-grounded Wiki troubleshooting."""

import json
import sys
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

import cv2
import numpy as np

from smoke import BASE, call, login

ERROR_CODE = "0x80070005"
ARTICLE = "KB-SYS-001"


def screenshot():
    canvas = np.full((420, 1280, 3), 250, dtype=np.uint8)
    cv2.rectangle(canvas, (20, 20), (1260, 100), (225, 239, 238), -1)
    for text, y, scale in [
        ("Company Software Center", 75, 1.4),
        ("Application installation failed", 180, 1.5),
        (f"Error code: {ERROR_CODE}", 270, 1.8),
        ("Access is denied.", 345, 1.4),
    ]:
        cv2.putText(canvas, text, (60, y), cv2.FONT_HERSHEY_SIMPLEX, scale, (23, 38, 40), 3, cv2.LINE_AA)
    ok, binary = cv2.imencode(".png", canvas)
    assert ok
    return binary.tobytes()


def upload(image, *, token=None, expected=200, filename="software-center.png"):
    boundary = uuid4().hex
    headers = {
        "Accept": "application/json",
        "Content-Type": f"multipart/form-data; boundary={boundary}",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    body = (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{filename}\"\r\n"
        "Content-Type: image/png\r\n\r\n"
    ).encode() + image + f"\r\n--{boundary}--\r\n".encode()
    try:
        response = urlopen(Request(BASE + "/api/attachments/upload", data=body, headers=headers), timeout=30)
    except HTTPError as error:
        response = error
    with response:
        data = json.load(response)
        if response.status != expected:
            raise RuntimeError(f"Upload expected {expected}, received {response.status}: {data.get('code')}")
        return data.get("data")


def verify():
    employee = login("employee")
    other_user = login("supervisor")
    image = screenshot()
    upload(image, expected=401)
    upload(b"not a PNG", token=employee, expected=400)
    upload(b"x" * (5 * 1024 * 1024 + 1), token=employee, expected=413)
    attachment = upload(image, token=employee)
    assert attachment["status"] == "RECOGNIZED", attachment["status"]
    assert ERROR_CODE in attachment["errorCodes"], attachment["errorCodes"]
    assert ERROR_CODE.lower() in attachment["text"].lower()
    body = {"attachmentId": attachment["attachmentId"]}
    call("/api/ai/troubleshoot", token=other_user, body=body, expected=404)
    answer = call("/api/ai/troubleshoot", token=employee, body=body)
    assert any(item["articleCode"] == ARTICLE and ERROR_CODE in item["contentMd"]
               for item in answer["sources"]), "截图未召回对应 SOP"
    expected_mode = "WIKI" if "--wiki-only" in sys.argv else "MODEL"
    assert answer["mode"] == expected_mode, answer["mode"]
    if expected_mode == "MODEL":
        assert ARTICLE in answer["answer"] and ERROR_CODE.lower() in answer["answer"].lower()
    print(f"PASS: screenshot → RapidOCR {ERROR_CODE} → {ARTICLE} → {expected_mode}; upload and owner checks passed")


if __name__ == "__main__":
    verify()
