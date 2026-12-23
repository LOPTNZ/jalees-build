"""Steps on the live phone, then its pictures side by side here:  python tools/live/look.py out.jpg '<json step>' …
Each {"do":"shot"} is a picture; {"do":"tree"} prints what is on the screen."""
import json, os, re, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__))
ff = 'ffmpeg'
out, steps = sys.argv[1], [json.loads(x) for x in sys.argv[2:]]
names = []
for s in steps:
    if s['do'] == 'shot':
        s['to'] = f'/tmp/look{len(names)}.png'
        names.append(s['to'])
# (pictures of an earlier look were shown when a step ended the finger half way)
if names: subprocess.run([sys.executable, os.path.join(HERE, 'live.py'), 'run', 'rm -f /tmp/look*.png /tmp/look*.jpg'], capture_output=True)
r = subprocess.run([sys.executable, os.path.join(HERE, 'live.py'), 'ui'] + [json.dumps(s, ensure_ascii=False) for s in steps], capture_output=True, text=True, encoding='utf-8')
try:
    for a in json.loads(r.stdout or '[]') or [{'do': 'finger', 'error': 'no answer: ' + r.stderr[-300:]}]:
        if a.get('error'): print('!', a['do'], a['error'])
        if 'tree' in a: print('\n'.join(a['tree']))
except ValueError:
    print(r.stdout[-600:], r.stderr[-600:])
if names:
    # one strip made there, so one small file comes here
    vf = ';'.join(f'[{i}]scale=-1:900[v{i}]' for i in range(len(names)))
    local = []
    b = "sips -Z 1000 -s format jpeg -s formatOptions 70 " + ' '.join(names) + " > /dev/null 2>&1; for f in " + ' '.join(names) + "; do sips -Z 1000 -s format jpeg -s formatOptions 70 $f --out ${f%.png}.jpg > /dev/null; done; cd /tmp && tar cf look.tar $(ls look*.jpg)"
    subprocess.run([sys.executable, os.path.join(HERE, 'live.py'), 'run', b], capture_output=True)
    d = os.path.join(HERE, '../../build/look'); os.makedirs(d, exist_ok=True)
    subprocess.run([sys.executable, os.path.join(HERE, 'live.py'), 'get', '/tmp/look.tar', os.path.join(d, 'look.tar')], capture_output=True)
    import tarfile
    with tarfile.open(os.path.join(d, 'look.tar')) as t:
        t.extractall(d, filter='data')
        have = t.getnames()
    ins = [os.path.join(d, os.path.basename(n)[:-4] + '.jpg') for n in names if os.path.basename(n)[:-4] + '.jpg' in have]
    if len(ins) < len(names): print('! only', len(ins), 'of', len(names), 'pictures')
    args = [ff, '-y', '-loglevel', 'error'] + sum((['-i', i] for i in ins), [])
    n = len(ins)
    f = ''.join(f'[{i}]scale=-2:900,pad=iw+8:ih:4:0:white[v{i}];' for i in range(n)) + ''.join(f'[v{i}]' for i in range(n)) + (f'hstack=inputs={n}' if n > 1 else 'null')
    subprocess.run(args + ['-filter_complex', f, '-frames:v', '1', '-q:v', '4', out])
    print(out, n, 'pictures')
