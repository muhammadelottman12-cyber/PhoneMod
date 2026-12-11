import json, os, tempfile, threading, unittest, urllib.request, urllib.error
from server import make

class T(unittest.TestCase):
    def start(self):
        self.s = make(0, self.db, lambda n, sid: {"id": "id-" + n, "name": n})
        threading.Thread(target=self.s.serve_forever, daemon=True).start()
    def call(self, path, body=None, token=""):
        r = urllib.request.Request(f"http://127.0.0.1:{self.s.server_port}{path}",
            None if body is None else json.dumps(body).encode(), {"Authorization": "Bearer " + token})
        try: return json.load(urllib.request.urlopen(r))
        except urllib.error.HTTPError as e: return json.load(e)
    def login(self, n):
        sid = self.call("/auth/start", {"name": n})["serverId"]
        return self.call("/auth/finish", {"serverId": sid})["token"]
    def test_flow(self):
        self.db = os.path.join(tempfile.mkdtemp(), "t.db"); self.start()
        a, b = self.login("Alex"), self.login("Steve")
        self.assertIn("error", self.call("/messages", {"name": "Steve", "text": "x"}, a))
        self.call("/contacts", {"name": "Steve"}, a); self.call("/contacts", {"name": "Alex"}, b)
        self.call("/messages", {"name": "Steve", "text": "hi"}, a)
        self.s.shutdown(); self.s.server_close(); self.start()   # restart: data must persist
        got = self.call("/sync", token=b)
        self.assertEqual(got["messages"][0]["text"], "hi")
        self.assertEqual(got["contacts"], [{"name": "Alex", "state": "accepted"}])
        self.call("/block", {"name": "Alex"}, b)
        self.assertIn("error", self.call("/messages", {"name": "Steve", "text": "y"}, a))
        self.assertIn("error", self.call("/sync", token="forged"))
        self.s.shutdown(); self.s.server_close()
unittest.main()
