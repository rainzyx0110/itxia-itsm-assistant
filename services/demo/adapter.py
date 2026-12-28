"""Loopback-only synchronous Chat and CPU embedding adapters for the demo."""
import hmac
import json
import os
import subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Lock

lock = Lock()


def chat(body):
    # Pass headers and body through stdin. No key or conversation in command-line arguments.
    target = os.environ["MODEL_BASE_URL"].rstrip("/") + "/chat/completions"
    if not target.startswith("https://"):
        raise ValueError("Expected an HTTPS provider")
    auth = "Authorization: Bearer " + os.environ["MODEL_API_KEY"]
    config = "\n".join([f"header = {json.dumps(auth)}", 'header = "Content-Type: application/json"',
                         f"data-binary = {json.dumps(json.dumps(body))}"])
    result = subprocess.run(["curl", "-q", "-s", "--max-time", "35", "--config", "-", "-w",
                             "\n%{http_code}", "--url", target], input=config.encode(),
                            stdout=subprocess.PIPE, timeout=40, check=True)
    payload, code = result.stdout.rsplit(b"\n", 1)
    return int(code), payload


def embed(body):
    import numpy as np
    texts = body["input"]
    if isinstance(texts, str):
        texts = [texts]
    if not 1 <= len(texts) <= 64:
        raise ValueError("Invalid batch")
    items = []
    with lock:
        for i, text in enumerate(texts):
            seq = tokenizer.encode(text)
            args = dict(input_ids=[seq.ids], attention_mask=[seq.attention_mask], token_type_ids=[seq.type_ids])
            vector = model.run(None, {k: np.asarray(v, dtype=np.int64) for k, v in args.items()})[0][0, 0]
            vector /= max(np.linalg.norm(vector), 1e-12)
            items.append(dict(index=i, object="embedding", embedding=vector.tolist()))
    return 200, json.dumps(dict(object="list", data=items, model=body["model"],
                                 usage=dict(prompt_tokens=0, total_tokens=0))).encode()


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if not hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + os.environ["ADAPTER_TOKEN"]):
            return self.send_error(403)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 2_000_000:
                return self.send_error(413)
            body = json.loads(self.rfile.read(size))
            if self.path == "/v1/chat/completions" and "MODEL_API_KEY" in os.environ:
                status, data = chat(body)
            elif self.path == "/v1/embeddings" and model is not None:
                status, data = embed(body)
            else:
                return self.send_error(404)
        except Exception as exc:
            print(type(exc).__name__, flush=True)
            return self.send_error(502)
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    model = None
    if os.getenv("LOCAL_BGE"):
        import onnxruntime as ort
        from tokenizers import Tokenizer
        tokenizer = Tokenizer.from_file("data/bge/tokenizer.json")
        tokenizer.enable_truncation(max_length=512)
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        model = ort.InferenceSession("data/bge/model_quantized.onnx", options)
    ThreadingHTTPServer(("127.0.0.1", 18604), Handler).serve_forever()
