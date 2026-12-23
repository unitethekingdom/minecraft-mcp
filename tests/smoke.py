import base64
import http.client
import json
import os
import re
import subprocess
import tempfile
import zlib
from pathlib import Path

os.chdir(Path(__file__).resolve().parents[1])
jdk = Path(os.environ["JAVA_HOME"]) if os.getenv("JAVA_HOME") else next(Path(".jdk").glob("jdk*"))


def wait_ready(proc):
    line = proc.stderr.readline().decode("utf-8", errors="replace").strip()
    match = re.search(r"http://127\.0\.0\.1:(\d+)/mcp", line)
    assert match, f"Unexpected agent startup log: {line!r}"
    return int(match.group(1))


def http_req(port, method="POST", path="/mcp", body=None, headers=None):
    hdrs = {"Host": f"127.0.0.1:{port}"}
    if body is not None:
        hdrs["Content-Type"] = "application/json"
        hdrs["Accept"] = "application/json, text/event-stream"
    if headers:
        hdrs.update(headers)
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    try:
        conn.request(method, path, body=body, headers=hdrs)
        resp = conn.getresponse()
        data = resp.read()
        return resp.status, dict(resp.getheaders()), data
    finally:
        conn.close()


def rpc(port, method, req_id=1, headers=None, chunked=False, **params):
    msg = {"jsonrpc": "2.0", "id": req_id, "method": method}
    if params:
        msg["params"] = params
    raw = json.dumps(msg).encode("utf-8")
    req_headers = dict(headers or {})
    if chunked:
        body = f"{len(raw):x}\r\n".encode("ascii") + raw + b"\r\n0\r\n\r\n"
        req_headers["Transfer-Encoding"] = "chunked"
    else:
        body = raw
    status, _, data = http_req(port, body=body, headers=req_headers)
    assert status == 200, (status, data)
    return json.loads(data)


with tempfile.TemporaryDirectory() as home:
    subprocess.run([jdk / "bin/javac", "-d", home, *Path("tests").glob("*.java")], check=True)

    # 1. Main flow: server starts immediately before Minecraft class is loaded.
    game = subprocess.Popen(
        [jdk / "bin/java", f"-Duser.home={home}", "-javaagent:dist/minecraft-mcp.jar=port=0",
         "-cp", home, "Launcher"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    try:
        port = wait_ready(game)

        # Works before Minecraft class is loaded.
        init = rpc(port, "initialize", protocolVersion="2025-11-25")["result"]
        assert init["protocolVersion"] == "2025-11-25"
        assert init["serverInfo"]["name"] == "minecraft-mcp"

        # Notification returns 202 Accepted with empty body.
        notif = json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}).encode()
        st, _, data = http_req(port, body=notif)
        assert st == 202 and data == b"", (st, data)

        # Client JSON-RPC response returns 202 Accepted.
        cresp = json.dumps({"jsonrpc": "2.0", "id": 9, "result": {}}).encode()
        st, _, data = http_req(port, body=cresp)
        assert st == 202 and data == b"", (st, data)

        assert rpc(port, "ping", req_id="ping-1")["id"] == "ping-1"
        assert len(rpc(port, "tools/list", chunked=True)["result"]["tools"]) == 3

        # Game not loaded yet -> tool error, not transport failure.
        pos_err = rpc(port, "tools/call", name="position")["result"]
        assert pos_err["isError"] and "starting" in pos_err["content"][0]["text"].lower()

        # Protocol & JSON-RPC error handling.
        st, _, data = http_req(port, body=b"{bad json")
        assert st == 400 and json.loads(data)["error"]["code"] == -32700
        st, _, data = http_req(port, body=b"[]")
        assert st == 400 and json.loads(data)["error"]["code"] == -32600
        assert rpc(port, "unknown/method")["error"]["code"] == -32601
        st, _, data = http_req(port, body=json.dumps({"jsonrpc": "2.0", "id": 1, "method": "ping", "params": []}).encode())
        assert st == 200 and json.loads(data)["error"]["code"] == -32602

        # Security checks.
        assert http_req(port, method="GET")[0] == 405
        assert http_req(port, method="DELETE")[0] == 405
        assert http_req(port, path="/other", body=b"{}")[0] == 404
        assert http_req(port, body=b"{}", headers={"Host": "evil.example"})[0] == 403
        assert http_req(port, body=b"{}", headers={"Origin": "https://evil.example"})[0] == 403
        assert http_req(port, body=b"{}", headers={"Content-Type": "text/plain"})[0] == 415
        assert http_req(port, body=b"{}", headers={"Accept": "text/html"})[0] == 406
        assert http_req(port, body=b"{}", headers={"MCP-Protocol-Version": "1999-01-01"})[0] == 400
        assert http_req(port, body=b" " * 70000)[0] == 413
        assert http_req(port, body=notif, headers={"MCP-Protocol-Version": "2025-11-25"})[0] == 202

        # Load Minecraft and verify live tools.
        game.stdin.write(b"load\n")
        game.stdin.flush()

        pos_ok = rpc(port, "tools/call", name="position")["result"]
        assert not pos_ok.get("isError")
        assert "x=-1.25" in pos_ok["content"][0]["text"]

        for cmd in ["ping", "/say x\nstop", "/say x\u00a7a", "//test", "/", "/say " + "x" * 256]:
            bad = rpc(port, "tools/call", name="command", arguments={"command": cmd})["result"]
            assert bad["isError"], f"Expected error for {cmd!r}"

        cmd = "/fill ~ ~-1 ~ ~2 ~-1 ~2 stone"
        sent = rpc(port, "tools/call", name="command", arguments={"command": cmd})["result"]
        assert "Sent" in sent["content"][0]["text"]
        assert game.stdout.readline().strip().decode() == cmd[1:]

        shot = rpc(port, "tools/call", name="screenshot")["result"]
        png = base64.b64decode(shot["content"][0]["data"])
        assert png.startswith(b"\x89PNG")
        assert zlib.decompress(png[png.index(b"IDAT") + 4:]) == bytes([0, 255, 0, 0, 0, 0, 255])
    finally:
        game.kill()
        game.wait()

    # 2. Optional Bearer token mode.
    authed = subprocess.Popen(
        [jdk / "bin/java", f"-Duser.home={home}", "-javaagent:dist/minecraft-mcp.jar=port=0,token=s3cr3t",
         "-cp", home, "Launcher"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    try:
        aport = wait_ready(authed)
        ping = json.dumps({"jsonrpc": "2.0", "id": 1, "method": "ping"}).encode()
        assert http_req(aport, body=ping)[0] == 401
        assert http_req(aport, body=ping, headers={"Authorization": "Bearer wrong"})[0] == 401
        assert rpc(aport, "ping", headers={"Authorization": "Bearer s3cr3t"})["result"] == {}
    finally:
        authed.kill()
        authed.wait()

print("OK: immediate startup, Streamable HTTP, chunked, security, auth, position, validation, fill, PNG colors")
