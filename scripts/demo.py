"""Run an isolated local demo. Ctrl+C stops all child processes."""
import argparse
import json
import os
from pathlib import Path
import secrets
import shlex
import shutil
import signal
import socket
import subprocess
import sys
import time
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
DATA = ROOT / "data"

WEB = "http://127.0.0.1:18601"
COMPOSE = ["docker", "compose", "-f", "docker-compose.yml", "-f", "docker-compose.demo.yml"]
children = []


def model_config(path):
    if not path:
        return {}
    values = {}
    for line in Path(path).expanduser().read_text().splitlines():
        key, _, value = line.removeprefix("export ").partition("=")
        if key.strip() in ("MODEL_BASE_URL", "MODEL_NAME", "MODEL_API_KEY",
                            "DEEPSEEK_BASE_URL", "DEEPSEEK_MODEL", "DEEPSEEK_API_KEY"):
            values[key.strip()] = next(iter(shlex.split(value, comments=True)), "")
    for prefix, name in [("MODEL", "MODEL_NAME"), ("DEEPSEEK", "DEEPSEEK_MODEL")]:
        keys = [prefix + "_BASE_URL", name, prefix + "_API_KEY"]
        if all(values.get(k) for k in keys):
            return dict(zip(["MODEL_BASE_URL", "MODEL_NAME", "MODEL_API_KEY"], [values[k] for k in keys]))
    sys.exit("模型配置不完整，请检查配置文件。")


def child(label, command, env=None, cwd=ROOT):
    with (DATA / (label + ".log")).open("w") as log:
        proc = subprocess.Popen(command, cwd=cwd, env={**os.environ, **(env or {})},
                                stdout=log, stderr=log, start_new_session=True)
    children.append((label, proc))


def check_children():
    for label, proc in children:
        if proc.poll() is not None:
            sys.exit(f"{label} 已退出，请检查 data/{label}.log")


def wait_for(port, url=None):
    for _ in range(180):
        check_children()
        try:
            if url:
                with urlopen(url, timeout=3) as response:
                    if response.status == 200:
                        return
            else:
                with socket.create_connection(("127.0.0.1", port), timeout=1):
                    return
        except OSError:
            time.sleep(.5)
    sys.exit(f"服务启动超时，端口 {port}")


def run(args):
    testing = args.test or args.action == "verify"
    port = 18610 if testing else 18600
    api = f"http://127.0.0.1:{port}"
    compose = COMPOSE + ["-p", "itxia-preview" if testing else "itxia-showcase"]
    if args.action == "down":
        return subprocess.run(compose + ["stop"], check=True)
    if args.action == "status":
        with urlopen(api + "/actuator/health", timeout=4) as res, urlopen(WEB, timeout=4) as page:
            print("API", json.load(res)["status"], "WEB", page.status)
        return
    DATA.mkdir(exist_ok=True)
    password = DATA / "demo-password"
    if not password.exists():
        with open(password, "x", opener=lambda p, flags: os.open(p, flags, 0o600)) as f:
            f.write(secrets.token_urlsafe(24))
    env = dict(ITXIA_DEMO_PASSWORD=password.read_text().strip(), ITXIA_URL=api,
               QDRANT_URL="http://127.0.0.1:18733", QDRANT_WIKI_COLLECTION="itxia_preview")
    python = str(ROOT / ".venv/bin/python") if Path(".venv/bin/python").exists() else sys.executable
    if args.action == "verify":
        with urlopen(api + "/actuator/health", timeout=4) as response:
            if json.load(response)["status"] != "UP":
                sys.exit("请先启动测试环境")
        for script in ["verify_features", "smoke_wiki_vector", "smoke_screenshot_ocr"]:
            subprocess.run([python, "-u", f"scripts/{script}.py"], env={**os.environ, **env}, check=True)
        return
    config = model_config(args.model_env)
    profiles = ["demo"]
    env.update(ITXIA_JWT_SECRET=secrets.token_urlsafe(48), REDIS_PORT="18709", SERVER_PORT=str(port),
               ITXIA_DB_URL="jdbc:mysql://127.0.0.1:18706/itxia?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true")
    java = next(ROOT.glob("data/tools/zulu*/zulu*/Contents/Home/bin/java"), None) or shutil.which("java")
    jar = next(ROOT.glob("target/itxia-*.jar"), None)
    if not jar or not java:
        sys.exit("请先使用 Java 21 运行 mvn package")
    for check_port in [port, 18601, 18604, 18692]:
        with socket.socket() as sock:
            if sock.connect_ex(("127.0.0.1", check_port)) == 0:
                sys.exit(f"端口 {check_port} 已占用，请先关闭旧服务")
    subprocess.run(compose + ["up", "-d", "--wait"], check=True)
    token = secrets.token_urlsafe(32)
    local = dict(ADAPTER_TOKEN=token)
    if args.full:
        profiles.extend(["ocr", "vector"])
        local.update(LOCAL_BGE="1")
        env.update(ITXIA_OCR_URL="http://127.0.0.1:18692", EMBEDDING_BASE_URL="http://127.0.0.1:18604/v1",
                   EMBEDDING_MODEL="bge-small-zh-v1.5", EMBEDDING_DIMENSIONS="512", EMBEDDING_API_KEY=token)
        child("ocr", [python, "services/ocr/server.py", "--port", "18692"])
    if config:
        profiles.append("ai")
        if args.direct:
            env.update(config)
        else:
            local.update(config)
            env.update(MODEL_BASE_URL="http://127.0.0.1:18604/v1", MODEL_API_KEY=token, MODEL_NAME=config["MODEL_NAME"])
    if args.full or "MODEL_API_KEY" in local:
        child("adapter", [python, "services/demo/adapter.py"], local)
        wait_for(18604)
    if args.full:
        wait_for(18692)
    env.update(SPRING_PROFILES_ACTIVE=",".join(profiles))
    child("backend", [java, "-jar", jar], env)
    wait_for(port, api + "/actuator/health")
    child("web", ["node", "node_modules/vite/bin/vite.js", "--host", "127.0.0.1", "--port", "18601",
                  "--strictPort"], dict(VITE_API_PROXY=api), ROOT / "web")
    wait_for(18601, WEB)
    print(WEB, env["SPRING_PROFILES_ACTIVE"], "按 Ctrl+C 停止应用", flush=True)
    while True:
        check_children()
        time.sleep(2)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["start", "status", "verify", "down"], nargs="?", default="start")
    parser.add_argument("--test", action="store_true", help="使用回归测试数据卷与 18610 后端")
    parser.add_argument("--full", action="store_true", help="启用本地 OCR 与 BGE 向量服务")
    parser.add_argument("--model-env", default=os.getenv("ITXIA_MODEL_ENV"))
    parser.add_argument("--direct", action="store_true", help="直接使用 Spring AI 调用上游")
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        run(parser.parse_args())
    except KeyboardInterrupt:
        pass
    finally:
        for _, process in reversed(children):
            if process.poll() is None:
                os.killpg(process.pid, signal.SIGTERM)
        for _, process in children:
            process.wait(timeout=20)
