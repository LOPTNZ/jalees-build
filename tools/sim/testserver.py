"""A stand-in for the owner's server on the check's Mac: /health, and a novel's chapters in one file as server/pack.js gives
them (gzip, a chapter to a line, asked for whole or from where it stopped). Every chapter but the last, which it says it lacks.
  python3 tools/sim/testserver.py 100.64.0.1 8790"""
import gzip, json, re, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
packs = {}


class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def reply(self, code, body, kind='application/json', **h):
        b = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code)
        for k, v in {'Content-Type': kind, 'Content-Length': str(len(b)), **{k.replace('_', '-'): v for k, v in h.items()}}.items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(b)

    def mine(self):
        return self.headers.get('x-jalees-token') == 'test'

    def do_POST(self):
        q = json.loads(self.rfile.read(int(self.headers.get('Content-Length') or 0)) or b'{}')
        if self.path != '/pack':
            return self.reply(404, {'error': 'not archived'})
        if not self.mine():
            return self.reply(401, {'error': 'token'})
        u = q['urls']
        lines = [json.dumps({'url': x, 'title': 'عنوان %d' % (i + 1), 'paras': ['السطر الأول من %d.' % (i + 1), 'نص ' * 400], 'breaks': [1]}, ensure_ascii=False) for i, x in enumerate(u[:-1])]
        i = '%032x' % (len(packs) + 1)
        packs[i] = gzip.compress(('\n'.join(lines) + '\n').encode(), mtime=0)
        self.reply(200, {'id': i, 'count': len(lines), 'bytes': len(packs[i]), 'missing': u[-1:]})

    def do_GET(self):
        m = re.match(r'/pack/([0-9a-f]{32})$', self.path)
        if m and m.group(1) in packs:
            if not self.mine():
                return self.reply(401, {'error': 'token'})
            d, r = packs[m.group(1)], re.match(r'bytes=(\d+)-', self.headers.get('Range') or '')
            if r:
                a = int(r.group(1))
                return self.reply(206, d[a:], 'application/gzip', Content_Range='bytes %d-%d/%d' % (a, len(d) - 1, len(d)), Accept_Ranges='bytes')
            return self.reply(200, d, 'application/gzip', Accept_Ranges='bytes')
        if self.path == '/health':
            return self.reply(200, {'ok': True, 'novels': 0, 'checking': False})
        self.reply(404, {'error': 'nothing here'})


ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), H).serve_forever()
