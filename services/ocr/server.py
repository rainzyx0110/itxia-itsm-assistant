"""Loopback HTTP adapter for local RapidOCR CPU inference."""

import argparse
import json
import logging
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Lock

import cv2
import numpy as np
from rapidocr import RapidOCR

MAX_BYTES = 48 * 1024 * 1024
PNG_HEADER = b"\x89PNG\r\n\x1a\n"
INFERENCE = Lock()
LOG = logging.getLogger(__name__)


class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(5)

    def do_POST(self):
        if self.path != "/recognize":
            self.send_error(404)
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self.send_error(400)
            return
        if not 0 < size <= MAX_BYTES or self.headers.get_content_type() != "image/png":
            self.send_error(400)
            return
        if not INFERENCE.acquire(blocking=False):
            self.send_error(503)
            return
        try:
            image = self.rfile.read(size)
            if len(image) != size or not image.startswith(PNG_HEADER):
                self.send_error(400)
                return
            result = self.server.engine(image)
            text = "\n".join(result.txts or ())[:4000]
        except Exception as failure:
            LOG.warning("RapidOCR inference failed: %s", type(failure).__name__)
            self.send_error(503)
            return
        finally:
            INFERENCE.release()
        data = json.dumps({"text": text}, ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8092)
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO)
    engine = RapidOCR(params={
        "Global.log_level": "warning",
        "Det.limit_type": "max",
        "Det.limit_side_len": 1280,
        "EngineConfig.onnxruntime.intra_op_num_threads": 2,
        "EngineConfig.onnxruntime.inter_op_num_threads": 1,
    })
    warmup = np.full((180, 800, 3), 255, dtype=np.uint8)
    cv2.putText(warmup, "Error 0x80070005", (20, 100), cv2.FONT_HERSHEY_SIMPLEX, 2, (0, 0, 0), 3)
    engine(warmup)
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.engine = engine
        LOG.info("RapidOCR ready on loopback port %d", args.port)
        server.serve_forever()


if __name__ == "__main__":
    main()
