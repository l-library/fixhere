"""Loopback-only development stack, separate from Compose and normal application startup."""
import argparse
from contextlib import ExitStack
import os
from pathlib import Path
import secrets
import shutil
import signal
import socket
import subprocess
import time
from urllib.request import build_opener, ProxyHandler
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
STATE = ROOT / ".demo-v3"
DATA = STATE / "postgres"
DB = "fixhere_b_demo_v3"
HOST = "127.0.0.1"
PG_PORT, API_PORT, WEB_PORT = 55439, 18081, 15173
# Pass only explicitly selected settings into the demo processes.
BASE = {k: os.environ[k] for k in ("PATH", "JAVA_HOME", "HOME", "LANG", "TMPDIR", "USER") if k in os.environ}


def run(*args, cwd=ROOT, env=BASE, **kw):
    return subprocess.run(args, cwd=cwd, env=env, check=True, **kw)


def campus_settings(enabled):
    if not enabled:
        return {}
    values = {}
    for line in (ROOT / ".env").read_text().splitlines():
        key, _, value = line.partition("=")
        if key in {"FIXHERE_AI_BASE_URL", "FIXHERE_AI_API_KEY", "FIXHERE_AI_MODEL", "FIXHERE_AI_TIMEOUT"}:
            values[key] = value.strip().strip("\"'")
    if values.get("FIXHERE_AI_BASE_URL", "").rstrip("/") not in (
        "https://agi.tongji.edu.cn/v1", "https://agi.tongji.edu.cn/v1/chat/completions"
    ):
        raise SystemExit("校内演示只使用同济大学的服务，请核对 .env 中的 FIXHERE_AI_BASE_URL。")
    if not values.get("FIXHERE_AI_API_KEY") or not values.get("FIXHERE_AI_MODEL"):
        raise SystemExit("校内演示需先在 .env 填写模型和密钥。去掉 --campus 可在无 AI 模式启动。")
    return values


def secret(name):
    path = STATE / name
    if not path.exists():
        with path.open("x") as f:
            f.write(secrets.token_urlsafe(18) + "\n")
    return path.read_text().strip()


def database(stack):
    password = secret("postgres.txt")
    if not (DATA / "PG_VERSION").exists():
        run("initdb", "-D", DATA, "-U", "demo", "--encoding=UTF8", "--locale=C",
            "--auth=scram-sha-256", "--pwfile", STATE / "postgres.txt")
    pg = ("pg_ctl", "-D", DATA, "-w")
    run(*pg, "-l", STATE / "postgres.log", "-o", f"-p {PG_PORT} -h {HOST} -k ''", "start")
    stack.callback(run, *pg, "-m", "fast", "stop")
    client = {**BASE, "PGHOST": HOST, "PGPORT": str(PG_PORT), "PGUSER": "demo", "PGPASSWORD": password}
    exists = run("psql", "-XAt", "-d", "postgres", "-c",
                 f"SELECT 1 FROM pg_database WHERE datname='{DB}'", env=client, capture_output=True)
    if not exists.stdout.strip():
        run("createdb", DB, env=client)
    return {"DB_URL": f"jdbc:postgresql://{HOST}:{PG_PORT}/{DB}",
            "POSTGRES_USER": "demo", "POSTGRES_PASSWORD": password}


def launch(stack, cwd, cmd, env, check_url):
    log = STATE / (cwd + ".log")
    with log.open("w") as output:
        proc = subprocess.Popen(cmd, cwd=ROOT / cwd, env={**BASE, **env}, stdout=output,
                                stderr=subprocess.STDOUT, start_new_session=True)

    def stop():
        if proc.poll() is None:
            os.killpg(proc.pid, signal.SIGTERM)
            proc.wait(timeout=25)
    stack.callback(stop)
    opener = build_opener(ProxyHandler({}))
    for _ in range(180):
        if proc.poll() is not None:
            break
        try:
            with opener.open(check_url, timeout=1) as response:
                if response.status == 200:
                    return proc
        except OSError:
            pass
        time.sleep(.25)
    raise SystemExit(f"{cwd} 启动失败，检查 {log}")


def main():
    parser = argparse.ArgumentParser(allow_abbrev=False)
    parser.add_argument("--campus", action="store_true", help="仅后端读取本地 .env 的校内 AI 配置")
    parser.add_argument("--offline", action="store_true", help="Maven 只使用缓存")
    parser.add_argument("--stop", action="store_true", help="仅通知本项目的 v3 演示进程正常退出")
    args = parser.parse_args()
    control = STATE / "control"
    if args.stop:
        if control.is_file() and control.read_text() == "running":
            control.write_text("stop")
            for _ in range(120):
                if control.read_text() == "stopped":
                    print("演示已停止，数据保留。")
                    return
                time.sleep(.25)
            raise SystemExit("已请求停止，请查看 .demo-v3 中的日志确认退出状态。")
        else:
            print("没有正在运行的 v3 演示。旧版演示请在原启动终端按 Ctrl+C。")
        return
    ai = campus_settings(args.campus)
    for program in ("node", "java", "initdb", "pg_ctl", "psql", "createdb"):
        if not shutil.which(program):
            raise SystemExit(f"缺少运行工具 {program}")
    if not (ROOT / "frontend/node_modules/vite/bin/vite.js").exists():
        raise SystemExit("请先在 frontend 执行 npm ci。")
    for port in (WEB_PORT, API_PORT, PG_PORT):
        with socket.socket() as sock:
            if sock.connect_ex((HOST, port)) == 0:
                raise SystemExit(f"端口 {port} 已占用，未更改已有服务。若旧版演示正在运行，"
                                 "请在原启动终端按 Ctrl+C，等待退出后重试。新版 --stop 只停止 v3 演示。")

    # Maven's incremental build can leave the replaced V2 migration and moved components behind.
    classes = ROOT / "backend/target/classes"
    if ((classes / "db/migration/V2__reporting.sql").exists()
            or any((classes / "com/fixhere/report").rglob("*.class"))):
        raise SystemExit("检测到旧版报修构建缓存。请在 backend 执行 ./mvnw clean 清理构建产物后重试，"
                         "无需删除数据库或旧演示目录。")

    STATE.mkdir(mode=0o700, exist_ok=True)
    # The regular Maven test lifecycle resolves the entire test classpath, even offline.
    run("./mvnw", *(["-o"] if args.offline else []), "-q", "-B", "-ntp",
        "-Dtest=AiPropertiesTest", "test", cwd=ROOT / "backend")
    report = ROOT / "backend/target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    cp = ET.parse(report).find("./properties/property[@name='java.class.path']").get("value")
    with ExitStack() as stack:
        stack.callback(control.write_text, "stopped")
        backend_env = {**database(stack), **ai, "SERVER_PORT": str(API_PORT),
                       "FIXHERE_DEMO_PASSWORD": secret("login.txt")}
        backend = launch(stack, "backend", ["java", "-cp", cp, "com.fixhere.demo.LocalDemo"], backend_env,
                         f"http://{HOST}:{API_PORT}/actuator/health/readiness")
        frontend = launch(stack, "frontend", ["node", "node_modules/vite/bin/vite.js", "--mode", "local-demo",
                          "--host", HOST], {}, f"http://{HOST}:{WEB_PORT}/api/v1/system/status")
        control.write_text("running")
        print(f"本机演示 http://{HOST}:{WEB_PORT}/login  用户 demo，密码见 {STATE / 'login.txt'}")
        print("启用校内 AI，点击助手时才会调用。" if ai else "AI 已关闭，不消耗校内额度。")
        print("按 Ctrl+C 可停止演示，数据保留。", flush=True)
        while backend.poll() is None and frontend.poll() is None:
            if control.read_text() == "stop":
                return
            time.sleep(1)
        raise SystemExit("演示进程异常结束，请检查 .demo-v3 目录中的日志。")


if __name__ == "__main__":
    os.umask(0o077)
    signal.signal(signal.SIGTERM, signal.default_int_handler)
    try:
        main()
    except KeyboardInterrupt:
        pass
