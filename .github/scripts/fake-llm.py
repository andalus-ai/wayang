#!/usr/bin/env python3
"""A scripted OpenAI-compatible model for the release smoke test (no network, no key). Usage: fake-llm.py PORT

The helper agent (its request has `tools`) asks its tool once ("ask-specialist"), then relays what came back; the specialist (no `tools`)
answers "specialist says 42". Anything else is a 404. Binds 127.0.0.1 only."""
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/chat/completions":
            self.send_error(404)
            return
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}")
        messages = body.get("messages", [])
        if "tools" in body:
            tool = next((m.get("content") for m in messages if m.get("role") == "tool"), None)
            if tool is None:
                message = {"role": "assistant", "tool_calls": [{"id": "c1", "type": "function", "function": {
                    "name": "ask-specialist", "arguments": json.dumps({"prompt": "how many refunds?"})}}]}
            else:
                message = {"role": "assistant", "content": "helper relays: " + str(tool)}
        else:
            message = {"role": "assistant", "content": "specialist says 42"}
        out = json.dumps({"choices": [{"message": message}]}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(out)))
        self.end_headers()
        self.wfile.write(out)

    def log_message(self, *args):  # keep the CI log quiet
        pass


if __name__ == "__main__":
    HTTPServer(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
