"""Pictures joined in sheets, small enough to look at many at once:  python tools/sim/sheets.py <folder> <out prefix> [names…]"""
import os, sys
from PIL import Image, ImageDraw
folder, out, names = sys.argv[1], sys.argv[2], sys.argv[3:]
files = [n if '.' in n else next((n + e for e in ('.jpg', '.png') if os.path.exists(os.path.join(folder, n + e))), n) for n in names] or sorted(f for f in os.listdir(folder) if f.endswith(('.jpg', '.png')))
files = [f for f in files if os.path.exists(os.path.join(folder, f))]
H, per = 860, 5
for k in range(0, len(files), per):
    ims = []
    for f in files[k:k + per]:
        i = Image.open(os.path.join(folder, f)).convert('RGB'); i = i.resize((round(i.width * H / i.height), H), Image.LANCZOS); ims.append((f, i))
    s = Image.new('RGB', (sum(i.width + 12 for _, i in ims), H + 22), (90, 90, 90)); d = ImageDraw.Draw(s); x = 0
    for f, i in ims:
        s.paste(i, (x, 22)); d.text((x + 4, 5), f, fill=(255, 255, 255)); x += i.width + 12
    p = f'{out}{k // per + 1}.jpg'; s.save(p, quality=82); print(p, *[f for f, _ in ims])
