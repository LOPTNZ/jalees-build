"""The live session's side on the build Mac (.github/workflows/live.yml): runs what the owner's computer asks for, so the app
can be used in the simulator and changed and built again in a minute instead of a full build's two hours.

Every request is signed with an SSH key that never leaves the owner's computer; its public half is tools/live/signer.pub.
The signed words are «time, method, path, the body's hash»: a request older than two minutes, or seen before, is refused.
Nothing secret is on this machine: it is the public build repository, wiped when the job ends.

  POST /run?bg=1    the body is a bash script; {id} at once, its output from /job (a tunnel cuts long answers)
  POST /run         the same, answered when it ends (at most 80 s)
  GET  /job?id=&from=   {done, code, out (from that byte on), next}
  POST /put?path=   the body becomes that file;  POST /tar: a tar unpacked over the work folder
  GET  /get?path=   a file's bytes"""
import hashlib, io, json, os, subprocess, sys, tarfile, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

ROOT = os.getcwd()
HERE = os.path.dirname(os.path.abspath(__file__))
seen, lock, jobs = {}, threading.Lock(), {}
allowed = tempfile.mktemp()
with open(allowed, 'w') as f:
    f.write('jalees ' + open(os.path.join(HERE, 'signer.pub')).read())


def trusted(h, method, path, body):
    at, sig = h.get('X-At', ''), h.get('X-Sig', '')
    if not at.isdigit() or abs(time.time() - int(at) / 1000) > 120 or not sig:
        return False
    with lock:
        for k in [k for k, t in seen.items() if time.time() - t > 300]:
            del seen[k]
        if at in seen:
            return False
    said = f'{at}\n{method}\n{path}\n{hashlib.sha256(body).hexdigest()}\n'.encode()
    with tempfile.NamedTemporaryFile('w', suffix='.sig', delete=False) as f:
        f.write('-----BEGIN SSH SIGNATURE-----\n' + sig.replace(' ', '\n') + '\n-----END SSH SIGNATURE-----\n')
    try:
        ok = subprocess.run(['ssh-keygen', '-Y', 'verify', '-f', allowed, '-I', 'jalees', '-n', 'jalees-live', '-s', f.name],
                            input=said, capture_output=True).returncode == 0
    finally:
        os.unlink(f.name)
    if ok:
        with lock:
            seen[at] = time.time()
    return ok


def start(script):
    out = tempfile.NamedTemporaryFile(delete=False, suffix='.log')
    p = subprocess.Popen(['bash', '-c', script], cwd=ROOT, stdout=out, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, start_new_session=True)
    j = str(len(jobs) + 1)
    jobs[j] = (p, out.name)
    return j


def inside(path):
    p = os.path.realpath(os.path.join(ROOT, path))
    if not p.startswith(os.path.realpath(ROOT) + os.sep) and not p.startswith('/private/tmp/') and not p.startswith('/tmp/'):
        raise PermissionError(path)
    return p


class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *a):
        pass

    def reply(self, code, body, kind='application/json'):
        if not isinstance(body, bytes):
            body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header('Content-Type', kind)
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def handle_all(self, method):
        body = self.rfile.read(int(self.headers.get('Content-Length') or 0))
        if not trusted(self.headers, method, self.path, body):
            return self.reply(404, b'', 'text/plain')
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        try:
            if method == 'POST' and u.path == '/run':
                j = start(body.decode())
                if q.get('bg'):
                    return self.reply(200, {'id': j})
                p, name = jobs[j]
                try:
                    code = p.wait(80)
                except subprocess.TimeoutExpired:
                    code = None
                return self.reply(200, {'id': j, 'done': code is not None, 'code': code, 'out': open(name, errors='replace').read()[-60000:]})
            if method == 'GET' and u.path == '/job':
                p, name = jobs[q['id']]
                code = p.poll()
                with open(name, 'rb') as f:
                    f.seek(int(q.get('from') or 0))
                    d = f.read(200000)
                    return self.reply(200, {'done': code is not None, 'code': code, 'out': d.decode(errors='replace'), 'next': f.tell()})
            if method == 'POST' and u.path == '/put':
                p = inside(q['path'])
                os.makedirs(os.path.dirname(p), exist_ok=True)
                open(p, 'wb').write(body)
                return self.reply(200, {'ok': len(body)})
            if method == 'POST' and u.path == '/tar':
                with tarfile.open(fileobj=io.BytesIO(body)) as t:
                    for m in t.getmembers():
                        inside(m.name)
                    t.extractall(ROOT, filter='data')
                return self.reply(200, {'ok': len(body)})
            if method == 'GET' and u.path == '/get':
                return self.reply(200, open(inside(q['path']), 'rb').read(), 'application/octet-stream')
            self.reply(404, b'', 'text/plain')
        except Exception as e:
            self.reply(500, {'error': f'{type(e).__name__}: {e}'})

    def do_GET(self):
        self.handle_all('GET')

    def do_POST(self):
        self.handle_all('POST')


ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1])), H).serve_forever()
