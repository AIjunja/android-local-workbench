"""Run with python3 -B -m unittest discover -s runtime-tests. No account or network required."""
import base64
import contextlib
import http.client
import importlib.util
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/runtime"
spec = importlib.util.spec_from_file_location("worker", ASSETS / "worker.py")
w = importlib.util.module_from_spec(spec)
spec.loader.exec_module(w)


class Protocol(unittest.TestCase):
    def test_only_visible_deltas_and_one_text(self):
        state = w.Conversation(False)
        messages = [
            {"type": "system", "subtype": "init", "session_id": "af3c226a-ff11-41ce-8b24-e3d80f728783"},
            {"type": "stream_event", "event": {"type": "content_block_delta",
                                              "delta": {"type": "thinking_delta", "thinking": "not visible"}}},
            {"type": "stream_event", "event": {"type": "content_block_delta",
                                              "delta": {"type": "text_delta", "text": "안녕"}}},
            {"type": "assistant", "message": {"content": [{"type": "text", "text": "안녕"}]}},
            {"type": "assistant", "message": {"content": [{"type": "text", "text": "하세요"}]}},
            {"type": "result", "subtype": "success", "result": "안녕하세요"}
        ]
        with patch.object(w, "event") as emit:
            for m in messages:
                state.line(json.dumps(m))
            self.assertEqual([x.args[1] for x in emit.call_args_list if x.args[0] == "TEXT"], ["안녕", "하세요"])
            self.assertNotIn("not visible", str(emit.call_args_list))
            self.assertTrue(state.success)

    def test_account_filter(self):
        for method, allowed in [("api_key", False), ("oauth_token", False), ("claude.ai", True)]:
            value = json.dumps({"loggedIn": True, "authMethod": method, "email": "unused"})
            response = subprocess.CompletedProcess([], 0, value.encode())
            with patch.object(w.subprocess, "run", return_value=response), patch.object(w, "event") as emit:
                if allowed:
                    w.auth_status()
                else:
                    with self.assertRaises(w.UserIssue):
                        w.auth_status()
                emit.assert_not_called()

    def test_prompt_not_in_argv(self):
        with tempfile.TemporaryDirectory() as tmp:
            request = {"kind": "CHAT", "project": "a" * 64, "tools": [], "model": "sonnet",
                       "session": "af3c226a-ff11-41ce-8b24-e3d80f728783", "prompt": "private prompt",
                       "image": {"type": "base64", "media_type": "image/png", "data": "abc"}}

            def capture(args, cwd, timeout, listener, data, api):
                self.assertIn("--restricted", args)
                self.assertIn("--strict-mcp-config", args)
                self.assertIn(request["session"], args)
                self.assertNotIn(request["prompt"], str(args))
                self.assertEqual(args[args.index("--tools") + 1], "")
                config = Path(args[args.index("--mcp-config") + 1])
                self.assertTrue(config.is_file())
                content = json.loads(data)["message"]["content"]
                self.assertEqual(content[0]["source"], request["image"])
                self.assertEqual(content[1]["text"], request["prompt"])
                listener('{"type":"result","subtype":"success","result":"ok"}')
                return 0

            with patch.object(w, "auth_status"), patch.object(w.os, "access", return_value=True), \
                    patch.object(w, "execute", side_effect=capture), patch.object(w, "event"), \
                    patch.object(w.Path, "home", return_value=Path(tmp)):
                self.assertEqual(w.run_claude(request), "작업 완료")

    def test_no_traversal(self):
        with tempfile.TemporaryDirectory() as t:
            root = Path(t)
            for name in ["/root", "../outside", "a/../b", ".git/config", ".npmrc", ".claude/settings.json", ".env.local"]:
                with self.assertRaises(w.UserIssue):
                    w.local_file(root, name)
            self.assertEqual(w.local_file(root, "src/한글.js"), root / "src/한글.js")

    def test_loopback_mcp(self):
        with w.GatewayServer([{"name": "check_syntax"}]) as server:
            self.assertEqual(server.server_address[0], "127.0.0.1")
            threading.Thread(target=server.serve_forever, daemon=True).start()

            def post(method, token, params=None, origin=None):
                client = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                headers = {"Authorization": "Bearer " + token}
                if origin:
                    headers["Origin"] = origin
                client.request("POST", "/mcp", json.dumps({"jsonrpc": "2.0", "id": 7,
                                                             "method": method, "params": params or {}}), headers)
                response = client.getresponse()
                body = response.read()
                client.close()
                return response.status, json.loads(body or b"{}")

            try:
                self.assertEqual(post("tools/list", "invalid")[0], 403)
                self.assertEqual(post("tools/list", server.token, origin="https://example.com")[0], 403)
                self.assertEqual(post("initialize", server.token)[1]["result"]["serverInfo"]["name"], "Mobile Workbench")
                self.assertEqual(post("tools/list", server.token)[1]["result"]["tools"], server.tools)
                self.assertIn("error", post("tools/call", server.token, {"name": "shell"})[1])

                def deny(**frame):
                    w.answers.put({"id": frame["id"], "result": {"isError": True, "content": []}})

                with patch.object(w, "send", side_effect=deny):
                    result = post("tools/call", server.token, {"name": "check_syntax"})
                    self.assertTrue(result[1]["result"]["isError"])
            finally:
                server.shutdown()


@unittest.skipUnless(sys.platform.startswith("linux"), "Linux shell needed (WSL supported)")
class LinuxWorker(unittest.TestCase):
    @contextlib.contextmanager
    def task(self, kind, prompt="", check=False):
        # Substitute only the PRoot launcher. Exercise the actual socket bootstrap and Ubuntu worker.
        with tempfile.TemporaryDirectory() as tmp, socket.socket() as sock:
            shim = Path(tmp) / "proot-distro"
            shim.write_text('#!/bin/sh\nshift 4\nexec "$@"\n')
            shim.chmod(0o700)
            sock.bind(("127.0.0.1", 0))
            sock.settimeout(6)
            sock.listen(1)
            command = ["/bin/bash", "--noprofile", "--norc", "-c", (ASSETS / "start.sh").read_text(),
                       "mobileworkbench", str(sock.getsockname()[1]), kind, (ASSETS / "worker.py").read_text()]
            child = subprocess.Popen(command, env={"LANG": "C.UTF-8", "PATH": tmp + ":/usr/bin:/bin", "HOME": tmp},
                                     stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            child.stdin.write(b"test-only\n")
            child.stdin.close()
            try:
                connection, _ = sock.accept()
                with connection:
                    connection.settimeout(8)
                    with connection.makefile("rwb") as channel:
                        self.assertEqual(channel.readline(), b"test-only\n")

                        def send(frame):
                            channel.write(json.dumps(frame).encode() + b"\n")
                            channel.flush()

                        send({"kind": kind, "project": "a" * 64, "prompt": prompt, "checkSyntax": check})

                        def files(inputs):
                            for filename, body in inputs.items():
                                send({"path": filename, "data": base64.b64encode(body.encode()).decode()})
                            send({"end": True})

                        def response():
                            results = []
                            while True:
                                raw = channel.readline()
                                self.assertTrue(raw, "unexpected EOF")
                                obj = json.loads(raw)
                                results.append(obj)
                                if obj["type"] in {"RESULT", "URL", "ERROR"}:
                                    return results
                        yield files, response
                self.assertEqual(child.wait(timeout=6), 0)
            finally:
                if child.poll() is None:
                    child.kill()
                    child.wait()

    def test_python_socket(self):
        with self.task("PYTHON", "src/실행.py") as (files, read):
            files({"src/실행.py": 'print("코드 실행 성공")'})
            messages = read()
            self.assertEqual(messages[-1]["type"], "RESULT", messages)
            self.assertTrue(any("코드 실행 성공" in m["text"] for m in messages))

    def test_python_syntax_no_execution(self):
        with self.task("PYTHON", "test.py", check=True) as (files, read):
            files({"test.py": 'raise Exception("must not run")'})
            self.assertEqual(read()[-1]["type"], "RESULT")
        with self.task("PYTHON", "test.py", check=True) as (files, read):
            files({"test.py": "def invalid syntax"})
            self.assertEqual(read()[-1]["type"], "ERROR")

    def test_git_compare(self):
        with self.task("GIT_DIFF") as (files, read):
            files({"index.html": "OLD\n"})
            files({"index.html": "NEW\n"})
            messages = read()
            self.assertEqual(messages[-1]["type"], "RESULT", messages)
            self.assertTrue(any("+NEW" in m["text"] for m in messages))

    def test_server_shutdown(self):
        with self.task("PYTHON_SERVER") as (files, read):
            files({"index.html": "rendered"})
            result = read()[-1]
            self.assertEqual(result["type"], "URL", result)
            self.assertRegex(result["text"], r"^http://127\.0\.0\.1:[0-9]+/[a-f0-9]{48}/$")
            port = w.urlsplit(result["text"]).port
            path = w.urlsplit(result["text"]).path
            for blocked in ("/", "/wrong/index.html", path + "%2e%2e/index.html"):
                client = http.client.HTTPConnection("127.0.0.1", port, timeout=3)
                client.request("GET", blocked)
                self.assertEqual(client.getresponse().status, 403)
                client.close()
            client = http.client.HTTPConnection("127.0.0.1", port, timeout=3)
            client.request("GET", path)
            self.assertEqual(client.getresponse().read(), b"rendered")
            client.close()
        with self.assertRaises(OSError):
            socket.create_connection(("127.0.0.1", port), timeout=1)
