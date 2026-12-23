"""The live session from this computer (see server.py). The key is made on the first `start` and stays in ~/.ssh.

  python tools/live/live.py start [macos-26-intel]   push the app to the build repo and open a Mac (about 10 min)
  python tools/live/live.py up               wait for it; prints when the app is built and the simulator is on
  python tools/live/live.py sync             send the files changed since the last sync
  python tools/live/live.py run '<bash>'     run something there and print its output (follows long ones)
  python tools/live/live.py build            sync, build again, install (only what changed is compiled)
  python tools/live/live.py ui '<json>' ...  touch the app like a finger (WirdUITests/LiveDriver.swift): several in order
  python tools/live/live.py get <path> <to>  bring a file here
  python tools/live/live.py stop"""
import hashlib, io, json, os, socket, subprocess, sys, tarfile, tempfile, time, urllib.error, urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../..'))
KEY = os.path.expanduser('~/.ssh/jalees_live')
STATE = os.path.join(ROOT, 'build', 'live.json')
REPO = 'LOPTNZ/jalees-build'
KEYGEN = r'C:\Windows\System32\OpenSSH\ssh-keygen.exe' if os.name == 'nt' else 'ssh-keygen'
# what the public build repository may see (tools/push_build.sh sends the same)
PATHS = ['project.yml', 'Wird', 'WirdWidget', 'WirdShare', 'Shared', 'WirdTests', 'WirdUITests', 'tools/sim', 'tools/live']


def sh(*a, **k):
    return subprocess.run(a, cwd=ROOT, capture_output=True, text=True, encoding='utf-8', **k)


def state():
    try:
        return json.load(open(STATE))
    except OSError:
        return {}


def keep(**k):
    s = dict(state(), **k)
    os.makedirs(os.path.dirname(STATE), exist_ok=True)
    json.dump(s, open(STATE, 'w'))


_named = socket.getaddrinfo


def _resolve(host, *a, **k):
    """The home network's name server (AdGuard) does not answer for a tunnel's new name: Google's is asked for it."""
    if host and str(host).endswith('.trycloudflare.com'):
        ip = state().get('ip')
        if not ip or state().get('ip_for') != host:
            # (a new name is sometimes never published: the tunnels' own machines answer for it all the same)
            for name in (host, 'trycloudflare.com'):
                q = urllib.request.Request(f'https://dns.google/resolve?name={name}&type=A', headers={'accept': 'application/dns-json'})
                ips = [x['data'] for x in json.load(urllib.request.urlopen(q, timeout=15)).get('Answer', []) if x['type'] == 1]
                if ips:
                    break
            if not ips:
                raise socket.gaierror('the tunnel has no address yet')
            ip = ips[0]
            keep(ip=ip, ip_for=host)
        host = ip
    return _named(host, *a, **k)


socket.getaddrinfo = _resolve
last_at = 0


def call(method, path, body=b'', timeout=100):
    global last_at
    if isinstance(body, str):
        body = body.encode()
    at = max(int(time.time() * 1000), last_at + 1)
    last_at = at
    said = f'{at}\n{method}\n{path}\n{hashlib.sha256(body).hexdigest()}\n'.encode()
    with tempfile.TemporaryDirectory() as d:
        f = os.path.join(d, 'm')
        open(f, 'wb').write(said)
        r = subprocess.run([KEYGEN, '-Y', 'sign', '-f', KEY, '-n', 'jalees-live', f], capture_output=True)
        if r.returncode:
            sys.exit(r.stderr.decode())
        sig = ' '.join(open(f + '.sig').read().split('\n')[1:-2])
    q = urllib.request.Request(state()['url'] + path, data=body if method == 'POST' else None, method=method,
                               headers={'X-At': str(at), 'X-Sig': sig, 'User-Agent': 'jalees-live'})
    for i in range(3):
        try:
            return urllib.request.urlopen(q, timeout=timeout).read()
        except urllib.error.HTTPError as e:
            t = e.read().decode(errors='replace')
            if e.code in (502, 503, 524, 530) and i < 2:
                time.sleep(6)
                continue
            sys.exit(f'{e.code} ' + (t if len(t) < 500 else 'the tunnel does not answer now'))
        except (urllib.error.URLError, TimeoutError) as e:
            if i == 2:
                sys.exit(f'no answer: {e}')
            time.sleep(2)


def run(script, quiet=False, limit=900):
    j = json.loads(call('POST', '/run?bg=1', script))['id']
    at, out, t0 = 0, '', time.time()
    while True:
        r = json.loads(call('GET', f'/job?id={j}&from={at}'))
        at = r['next']
        out += r['out']
        if not quiet and r['out']:
            print(r['out'], end='', flush=True)
        if r['done'] and not r['out']:
            return r['code'], out
        if time.time() - t0 > limit:
            print(f'\nstill running there: job {j}')
            return None, out
        time.sleep(0.4 if time.time() - t0 < 10 else 2)


def changed():
    """The app's files as they are now, by their hashes (what git sees; never what it is told to leave out)."""
    names = sh('git', 'ls-files', '-co', '--exclude-standard', '--', *PATHS).stdout.split('\n')
    out = {}
    for n in names:
        p = os.path.join(ROOT, n)
        if n and 'hmanyah' not in n.lower() and 'EpubFonts' not in n and os.path.isfile(p):
            out[n] = hashlib.sha1(open(p, 'rb').read()).hexdigest()
    return out


def sync():
    now, had = changed(), state().get('files', {})
    todo = [n for n, h in now.items() if had.get(n) != h]
    gone = [n for n in had if n not in now]
    if todo:
        b = io.BytesIO()
        with tarfile.open(fileobj=b, mode='w:gz') as t:
            for n in todo:
                t.add(os.path.join(ROOT, n), n)
        call('POST', '/tar', b.getvalue())
    if gone:
        run('rm -f ' + ' '.join("'" + g.replace("'", '') + "'" for g in gone), quiet=True)
    keep(files=now)
    print('sent', len(todo), 'removed', len(gone))


def main():
    a = sys.argv[1:] or ['']
    if a[0] == 'start':
        if not os.path.exists(KEY):
            subprocess.run([KEYGEN, '-q', '-t', 'ed25519', '-N', '', '-C', 'jalees-live', '-f', KEY], check=True)
        pub = open(KEY + '.pub').read()
        open(os.path.join(ROOT, 'tools/live/signer.pub'), 'w', newline='\n').write(' '.join(pub.split()[:2]) + '\n')
        env = dict(os.environ, SKIP='1')   # main gets the files without starting a check
        r = subprocess.run(['bash', 'tools/push_build.sh'], cwd=ROOT, env=env, capture_output=True, text=True)
        print(r.stdout.strip()[-200:])
        time.sleep(3)
        mac = a[1] if len(a) > 1 else 'macos-26'
        print(sh('gh', 'workflow', 'run', 'live.yml', '-R', REPO, '--ref', 'main', '-f', 'mac=' + mac).stderr)
        time.sleep(8)
        i = json.loads(sh('gh', 'run', 'list', '-R', REPO, '--workflow', 'live.yml', '-L', '1', '--json', 'databaseId').stdout)[0]['databaseId']
        keep(run=i, url='', files=changed())
        print('run', i)
    elif a[0] == 'up':
        s = state()
        t0 = time.time()
        while not state().get('url') and time.time() - t0 < 85:
            with tempfile.TemporaryDirectory() as d:
                if sh('gh', 'run', 'download', str(s['run']), '-R', REPO, '-n', 'address', '-D', d).returncode == 0:
                    keep(url=open(os.path.join(d, 'address.txt')).read().strip())
                    break
            time.sleep(6)
        if not state().get('url'):
            sys.exit('not up yet')
        print(run('echo up; tail -3 /tmp/live-ready 2>/dev/null; ls build/Build/Products 2>/dev/null', quiet=True)[1])
    elif a[0] == 'sync':
        sync()
    elif a[0] == 'run':
        sys.exit(run(a[1])[0] or 0)
    elif a[0] == 'build':
        sync()
        sys.exit(run('bash tools/live/build.sh' + (' ui' if 'ui' in a[1:] else ''))[0] or 0)
    elif a[0] == 'ui':
        r = run("curl -s -m 75 --data-binary @- http://127.0.0.1:7788/ <<'JSON'\n" + '[' + ','.join(a[1:]) + ']\nJSON', quiet=True)
        print(r[1])
    elif a[0] == 'get':
        d = call('GET', '/get?path=' + a[1])
        os.makedirs(os.path.dirname(os.path.abspath(a[2])), exist_ok=True)
        open(a[2], 'wb').write(d)
        print(len(d))
    elif a[0] == 'stop':
        print(sh('gh', 'run', 'cancel', str(state()['run']), '-R', REPO).stderr or 'stopped')
        keep(url='')
    else:
        print(__doc__)


main()
