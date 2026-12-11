import hashlib, json, os, re, secrets, sqlite3, threading, time, urllib.parse, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

def mojang(name, sid):
    q = urllib.parse.urlencode({"username": name, "serverId": sid})
    with urllib.request.urlopen("https://sessionserver.mojang.com/session/minecraft/hasJoined?" + q, timeout=10) as r:
        return json.load(r) if r.status == 200 else None

class Error(Exception): pass

def make(port=8080, db_path="minephone.db", verify=mojang):
    db = sqlite3.connect(db_path, check_same_thread=False)
    db.executescript("""
    CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY, name TEXT);
    CREATE TABLE IF NOT EXISTS sessions(hash TEXT PRIMARY KEY, user TEXT, expires REAL);
    CREATE TABLE IF NOT EXISTS links(a TEXT, b TEXT, state TEXT, PRIMARY KEY(a,b));
    CREATE TABLE IF NOT EXISTS messages(id INTEGER PRIMARY KEY, src TEXT, dst TEXT, text TEXT, at REAL);""")
    lock, pending, hits = threading.Lock(), {}, {}
    h = lambda t: hashlib.sha256(t.encode()).hexdigest()
    one = lambda s, *a: db.execute(s, a).fetchone()
    def state(a, b):
        r = one("SELECT state FROM links WHERE a=? AND b=?", a, b)
        return r and r[0]
    def link(a, b, s): db.execute("INSERT OR REPLACE INTO links VALUES(?,?,?)", (a, b, s))

    def route(method, path, query, body, token):
        now = time.time()
        if (method, path) == ("POST", "/auth/start"):
            for k in [k for k, v in pending.items() if v[1] < now]: del pending[k]
            if len(pending) > 1000: raise Error("busy, try later")
            sid = secrets.token_hex(20); pending[sid] = (body["name"], now + 60)
            return {"serverId": sid}
        if (method, path) == ("POST", "/auth/finish"):
            name, exp = pending.pop(body["serverId"], (None, 0))
            who = verify(name, body["serverId"]) if exp > now else None
            if not who: raise Error("Minecraft verification failed")
            t = secrets.token_urlsafe(32)
            with lock, db:
                db.execute("INSERT OR REPLACE INTO users VALUES(?,?)", (who["id"], who["name"]))
                db.execute("INSERT INTO sessions VALUES(?,?,?)", (h(t), who["id"], now + 7 * 86400))
            return {"token": t, "id": who["id"]}
        with lock, db:
            s = one("SELECT user FROM sessions WHERE hash=? AND expires>?", h(token), now)
            if not s: raise Error("not signed in")
            me = s[0]
            if method == "POST":
                recent = hits[me] = [x for x in hits.get(me, []) if x > now - 60] + [now]
                if len(recent) > 30: raise Error("rate limited")
            if (method, path) == ("GET", "/sync"):
                after = int(query.get("after", ["0"])[0])
                contacts = db.execute("""SELECT u.name, l.state FROM links l JOIN users u ON u.id=l.b
                    WHERE l.a=? AND l.state!='blocked'""", (me,)).fetchall()
                msgs = db.execute("""SELECT m.id, s.name, d.name, m.text, m.at FROM messages m
                    JOIN users s ON s.id=m.src JOIN users d ON d.id=m.dst
                    WHERE m.id>? AND (m.src=? OR m.dst=?) ORDER BY m.id LIMIT 200""", (after, me, me)).fetchall()
                return {"contacts": [dict(zip(("name", "state"), c)) for c in contacts],
                        "messages": [dict(zip(("id", "from", "to", "text", "at"), m)) for m in msgs]}
            r = one("SELECT id FROM users WHERE name=? COLLATE NOCASE ORDER BY rowid DESC", body.get("name", ""))
            if method != "POST" or not r or r[0] == me: raise Error("player not found on MinePhone")
            them = r[0]
            if path == "/block":
                link(me, them, "blocked")
                db.execute("DELETE FROM links WHERE a=? AND b=? AND state!='blocked'", (them, me))
                return {}
            if "blocked" in (state(me, them), state(them, me)): raise Error("unavailable")
            if path == "/contacts":
                if state(me, them) in ("incoming", "accepted"):
                    link(me, them, "accepted"); link(them, me, "accepted")
                else:
                    link(me, them, "outgoing"); link(them, me, "incoming")
                return {}
            if path == "/messages":
                text = str(body.get("text", "")).strip()
                if state(me, them) != "accepted": raise Error("not a contact")
                if not 0 < len(text) <= 500: raise Error("message must be 1-500 characters")
                db.execute("INSERT INTO messages(src,dst,text,at) VALUES(?,?,?,?)", (me, them, text, now))
                return {}
            raise Error("unknown route")

    class Handler(BaseHTTPRequestHandler):
        timeout = 15
        def log_message(self, *a): pass
        def do_GET(self): self.handle_any()
        def do_POST(self): self.handle_any()
        def handle_any(self):
            try:
                n = int(self.headers.get("Content-Length", 0))
                if not 0 <= n <= 4096: raise Error("request too large")
                body = json.loads(self.rfile.read(n) or b"{}")
                u = urllib.parse.urlparse(self.path)
                code, out = 200, route(self.command, u.path, urllib.parse.parse_qs(u.query), body,
                                       self.headers.get("Authorization", "")[7:])
            except Error as e: code, out = 400, {"error": str(e)}
            except Exception: code, out = 400, {"error": "bad request"}
            data = json.dumps(out).encode()
            self.send_response(code); self.send_header("Content-Length", str(len(data))); self.end_headers()
            self.wfile.write(data)
    return ThreadingHTTPServer((os.environ.get("HOST", "127.0.0.1"), port), Handler)

if __name__ == "__main__": make().serve_forever()
