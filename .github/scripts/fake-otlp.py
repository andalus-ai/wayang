#!/usr/bin/env python3
"""A fake OTLP/HTTP collector for the release e2e test. Usage: fake-otlp.py PORT DIR

Every POST is stored as DIR/<n>.json holding {"path", "headers" (names lower-cased), "body"} and answered 200 with {}. Nothing else is
accepted (404). Binds 127.0.0.1 only, so the test can tell what the release sent without any network."""
import itertools
import json
import os
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

OUT = sys.argv[2]
COUNTER = itertools.count(1)


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/v1/traces":
            self.send_error(404)
            return
        raw = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        try:
            body = json.loads(raw or b"{}")
        except ValueError:
            body = {"unparsed": raw.decode("utf-8", "replace")}
        record = {"path": self.path, "headers": {k.lower(): v for k, v in self.headers.items()}, "body": body}
        target = os.path.join(OUT, "%06d.json" % next(COUNTER))
        with open(target + ".tmp", "w") as handle:
            json.dump(record, handle)
        os.replace(target + ".tmp", target)  # a reader never sees half a file
        payload = b"{}"
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, *args):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
