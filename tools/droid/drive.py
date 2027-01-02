#!/usr/bin/env python3
"""The Android app used by a hand on a real Android (GitHub's emulator): python3 tools/droid/drive.py <part>
Every part keeps pictures in out-droid, fails when something is not where it should be, and when the app stops or stands still."""
import os, re, subprocess, sys, time, zipfile, html
P = 'com.abdullah.jalees.demo'; O = 'out-droid'; os.makedirs(O, exist_ok=True); part = sys.argv[1]; bad = []; n = 0
def sh(*a, t=60, raw=False):
    try: r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    except subprocess.TimeoutExpired: return b'' if raw else ''
    return r.stdout if raw else (r.stdout + r.stderr).decode('utf-8', 'replace')
def s(c, t=60): return sh('shell', c, t=t)
def fail(w): bad.append(w); print('::error::' + w, flush=True); shot('FAIL-' + re.sub(r'\W+', '-', w)[:40])
def shot(name):
    global n; n += 1
    open(f'{O}/{n:02d}-{name}.png', 'wb').write(sh('exec-out', 'screencap', '-p', raw=True)); print('shot', name, flush=True)
def nodes():
    for _ in range(4):
        s('uiautomator dump /sdcard/u.xml', 30); x = sh('exec-out', 'cat', '/sdcard/u.xml', raw=True).decode('utf-8', 'replace')
        if '<node' in x: break
        time.sleep(1)
    out = []
    for m in re.finditer(r'<node [^>]*>', x):
        a = {k: html.unescape(v) for k, v in re.findall(r'([\w-]+)="([^"]*)"', m.group(0))}; b = [int(v) for v in re.findall(r'-?\d+', a.get('bounds', '[0,0][0,0]'))]
        a['b'] = b; a['w'] = a.get('text') or a.get('content-desc') or ''; a['all'] = (a.get('text', '') + ' ' + a.get('content-desc', '')).strip(); out.append(a)
    return out
def look(w, exact=False, last=False):
    l = [a for a in nodes() if ((w in (a.get('text'), a.get('content-desc'))) if exact else w in a['all']) and a['b'][2] > a['b'][0] and a['b'][3] > a['b'][1]]
    l = sorted(l, key=lambda a: a['all'] != w) if not exact else l
    return (l[-1] if last else l[0]) if l else None
def wait(w, t=15, exact=False):
    z = time.time() + t
    while time.time() < z:
        a = look(w, exact)
        if a: return a
        time.sleep(0.6)
    return None
def see(w, t=12, exact=False):
    a = wait(w, t, exact)
    if not a: fail('not seen: ' + w)
    return a
def press(x, y): s(f'input tap {x} {y}')
def tap(w, t=12, exact=False, after=1.3, last=False, must=True):
    a = wait(w, t, exact)
    if last and a: a = look(w, exact, True)
    if not a:
        if must: fail('not found: ' + w)
        return False
    b = a['b']; press((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); time.sleep(after); return True
W, H = 1080, 2400
def swipe(x0, y0, x1, y1, ms=250, after=1.0): s(f'input swipe {int(x0*W)} {int(y0*H)} {int(x1*W)} {int(y1*H)} {ms}'); time.sleep(after)
def down(w, tries=8):
    for _ in range(tries):
        a = look(w)
        if a and a['b'][3] < H * 0.86: return a
        swipe(.5, .72, .5, .38, 350, .7)
    fail('not reached: ' + w); return None
def back(k=1):
    for _ in range(k): s('input keyevent BACK'); time.sleep(1.2)
def go(link): s(f"am start -W -a android.intent.action.VIEW -d '{link}' {P}"); time.sleep(1.8)
def start(): s(f'am start -W -n {P}/com.abdullah.jalees.MainActivity', 90); time.sleep(4)
def stop(): s(f'am force-stop {P}'); time.sleep(1)
def here(): return P in s('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"')
def typed(t): s("input text '" + t.replace(' ', '%s') + "'"); time.sleep(1)
def field(label, words):
    """the field under its label: pressed, and written in"""
    l = look(label)
    if not l: fail('no label: ' + label); return
    f = [e for e in nodes() if e.get('class', '').endswith('EditText') and e['b'][1] >= l['b'][1] - 10]
    if not f: fail('no field under ' + label); return
    b = min(f, key=lambda e: e['b'][1])['b']; press((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); time.sleep(1.5); typed(words)
def rows(): return [a['all'] for a in nodes() if a['all']]

def epub(path):
    """a small Arabic book of ours: three chapters, a picture, a scene line"""
    para = ''.join(f'<p>هذي الفقرة رقم {i} من الفصل، مكتوبة عشان تمتلئ الصفحة وتنقلب. كان الليل طويل، والمطر يضرب الشباك، وقال سالم: «اسمع، فيه أحد عند الباب».</p>' for i in range(1, 26))
    with zipfile.ZipFile(path, 'w') as z:
        z.writestr('mimetype', 'application/epub+zip'); z.writestr('META-INF/container.xml', '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="o.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
        z.writestr('o.opf', '<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="i"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="i">jalees-try</dc:identifier><dc:title>حارس المطر</dc:title><dc:creator>كاتب التجربة</dc:creator><dc:language>ar</dc:language></metadata><manifest><item id="n" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>' + ''.join(f'<item id="c{i}" href="c{i}.xhtml" media-type="application/xhtml+xml"/>' for i in (1, 2, 3)) + '</manifest><spine page-progression-direction="rtl">' + ''.join(f'<itemref idref="c{i}"/>' for i in (1, 2, 3)) + '</spine></package>')
        z.writestr('nav.xhtml', '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol>' + ''.join(f'<li><a href="c{i}.xhtml">الفصل {i}</a></li>' for i in (1, 2, 3)) + '</ol></nav></body></html>')
        for i in (1, 2, 3): z.writestr(f'c{i}.xhtml', f'<html xmlns="http://www.w3.org/1999/xhtml" dir="rtl" lang="ar"><head><title>الفصل {i}</title></head><body><h1>الفصل {i}</h1>{para}<p>***</p>{para}</body></html>')

def book():
    """our EPUB taken in from the phone's files, as he would"""
    epub('/tmp/haris.epub'); sh('push', '/tmp/haris.epub', '/sdcard/Download/haris.epub'); go('wird://open?tab=library')
    tap('إضافة كتاب'); down('كتاب EPUB من ملفاتك'); tap('كتاب EPUB من ملفاتك', after=3)
    if not wait('haris', 8):
        shot('files'); tap('Show roots', must=False); tap('Downloads', must=False, after=2)
    shot('files'); tap('haris', after=5); shot('epub-in')

def p_tabs():
    for mode in ('yes', 'no'):
        k = 'dark' if mode == 'yes' else 'light'; s(f'cmd uimode night {mode}'); stop(); start()
        for t, w in (('library', 'المكتبة'), ('notebook', 'دفتري'), ('progress', 'المجتمع'), ('settings', 'الإعدادات'), ('browse', 'تصفّح'), ('updates', 'التحديثات'), ('downloads', 'التحميلات'), ('history', 'السجل')):
            go('wird://open?tab=' + t); see(w); shot(f'{k}-{t}')
    go('wird://open?tab=settings')
    for w in ('المظهر واللغة', 'القراءة والدفتر', 'الروايات', 'القراءة الصوتية', 'الخصوصية والبيانات', 'السيرفر'):
        if not look(w): swipe(.5, .7, .5, .4)
        if tap(w, 5, must=False): shot('set-' + w); swipe(.5, .8, .5, .3); shot('set-' + w + '-2'); (None if W > H else back()); see('الإعدادات')
        else: print('rows:', rows()[:40]); fail('no settings page ' + w)
    # bigger letters, and the phone on its side
    s('settings put system font_scale 1.3'); time.sleep(3)
    for t in ('library', 'notebook', 'settings'): go('wird://open?tab=' + t); shot('big-' + t)
    s('settings put system font_scale 1.0'); time.sleep(2); s('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(3)
    for t in ('library', 'notebook', 'browse'): go('wird://open?tab=' + t); shot('side-' + t)
    s('settings put system user_rotation 0'); time.sleep(2); see('تصفّح')

def p_library():
    go('wird://open?tab=library'); swipe(.3, .4, .8, .4, 180); shot('swiped')
    tap('كل الكتب'); shot('status-menu'); tap('أقرأه الآن', after=1.5); shot('reading-only'); tap('أقرأه الآن'); tap('كل الكتب')
    for v in ('رفوف', 'شبكة', 'دائري'): tap('طريقة العرض'); tap(v, after=2); shot('view-' + v)
    tap('تحديث التقدم'); shot('progress'); back()
    swipe(.5, .56, .5, .2, 220, 2); shot('book'); see('حالتك', 6) if look('حالتك') else None
    swipe(.5, .8, .5, .3); shot('book-lower'); swipe(.5, .8, .5, .3); shot('book-lowest'); back(); see('المكتبة')
    # a book written by hand, and there again after the app is closed for good
    tap('إضافة كتاب'); tap('كتاب واحد', after=2); shot('form'); rowsnow = rows(); print('form:', rowsnow[:40])
    edits = [a for a in nodes() if a.get('class', '').endswith('EditText')]; print('fields:', [(e['all'], e['b']) for e in edits])
    swipe(.5, .75, .5, .35, 400); field('العنوان *', 'Rain keeper'); shot('form-typed'); back(); down('عدد الصفحات'); field('عدد الصفحات', '240'); shot('form-pages'); back(); tap('حفظ', after=2.5); shot('form-saved')
    stop(); start(); go('wird://open?tab=library'); tap('بحث', after=1.5); edits = [a for a in nodes() if a.get('class', '').endswith('EditText')]
    if edits: b = edits[0]['b']; press((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); typed('Rain'); time.sleep(1.5); shot('found'); see('Rain keeper')
    back(2)
    # a running session keeps its notice, and comes back after the app is closed
    go('wird://open?tab=library'); swipe(.5, .56, .5, .2, 220, 2)
    if tap('تابع القراءة', 5, must=False) or tap('تابع الاستماع', 3, must=False): time.sleep(2); tap('Allow', 3, must=False); shot('session'); s('input keyevent HOME'); time.sleep(2); s('cmd statusbar expand-notifications'); time.sleep(2); shot('session-notice'); s('cmd statusbar collapse'); start(); shot('session-again')
    else: print('rows:', rows()[:60]); fail('no session button')

def p_notebook():
    go('wird://open?tab=notebook'); see('دفتري'); shot('lists')
    if look('شكل الدفتر'): fail('the real notebook shows before he asks for it')
    tap('اقتباسات', after=2); shot('quotes'); back()
    go('wird://open?tab=settings'); tap('القراءة والدفتر'); down('الدفتر الحقيقي'); tap('الدفتر الحقيقي'); shot('switch'); down('شكل الدفتر'); tap('شكل الدفتر', after=2); shot('look'); tap('تم')
    go('wird://open?tab=notebook'); shot('cover'); tap('شخصيات', after=0.2); (shot('opening') if os.environ.get('API', '34') == '28' else None); time.sleep(5); shot('open')
    swipe(.12, .6, .92, .6, 350, 6); shot('next-page'); see('دفاتر كتبك', 4); (swipe(.44, .6, .04, .6, 350, 6) if W > H else swipe(.92, .6, .12, .6, 350, 6)); shot('page-back'); see('كلاين موريتي', 4); back(); time.sleep(1); shot('shut')
    go('wird://open?tab=settings'); (look('الدفتر الحقيقي') or tap('القراءة والدفتر')); down('الدفتر الحقيقي'); tap('الدفتر الحقيقي'); go('wird://open?tab=notebook'); shot('lists-again'); see('من دفترك اليوم')
    if look('شكل الدفتر'): fail('something of the real notebook is left')
    f = sh('shell', f'dumpsys gfxinfo {P}'); print('\n'.join(l for l in f.splitlines() if re.search('Total frames|Janky frames:|th percentile', l)))

def p_reader():
    book()
    if not look('حارس المطر'): fail('the EPUB did not come in')
    for w in ('ابدأ القراءة', 'تابع القراءة', 'كمّل القراءة'):
        if tap(w, 3, must=False, after=6): break
    shot('reader'); see('الفقرة', 15)
    x = [a for a in nodes() if 'الفقرة رقم' in a['all'] and a['b'][1] > 0 and a['b'][3] < H and a['b'][3] - a['b'][1] > 120]; print('paragraphs:', [a['b'] for a in x][:6])
    if any(a['b'][2] - a['b'][0] < W * .6 for a in x): fail('the phone stands upright and its text is in columns')
    if x and min(a['b'][1] for a in x) < 60: fail('words under the clock')
    swipe(.5, .8, .5, .2, 300, 1.2); swipe(.5, .8, .5, .2, 300, 1.2); shot('scrolled'); swipe(.15, .5, .85, .5, 200, 2.5); shot('next-chapter'); see('الفصل 2')
    shot('read-on'); press(W // 2, int(H * .74)); time.sleep(1.5); shot('buttons'); print('reader:', rows()[:40])
    if tap('القائمة', 5): shot('menu')
    if tap('السمات والإعدادات', 4, must=False, after=2): shot('themes'); tap('إغلاق', must=False)
    (tap('إغلاق القائمة', 2, must=False) or press(W // 4, int(H * .3))); time.sleep(1.5); shot('menu-closed')
    # a word held: the bar over it
    hold(); shot('selected'); see('تظليل', 6); tap('تظليل', after=2, must=False); shot('marked'); press(W // 2, int(H * .74)); time.sleep(1)
    s('input keyevent HOME'); time.sleep(2); s(f'am kill {P}'); time.sleep(1); start(); shot('after-killed'); stop(); start(); go('wird://continue'); time.sleep(4); shot('carried-on'); see('الفقرة', 15)
    s('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(4); shot('on-its-side'); s('settings put system user_rotation 0'); time.sleep(3); shot('upright'); see('الفقرة', 10)
    back(); time.sleep(1); shot('left')
    if not here(): fail('back from the reader left the app')

def hold():
    """a word of the page held, in the middle of a paragraph"""
    x = [a['b'] for a in nodes() if 'الفقرة رقم' in a['all'] and a['b'][1] > 300 and a['b'][3] < H * .8]
    if not x: fail('no paragraph to hold'); return
    b = x[len(x) // 2]; x, y = b[2] - 260, b[1] + 45; s(f'input swipe {x} {y} {x} {y} 900'); time.sleep(2)

def p_paged():
    """the book turned like pages, each way it can"""
    book(); tap('ابدأ القراءة', after=6); see('الفقرة', 15)
    press(W // 2, int(H * .74)); time.sleep(1.5); tap('القائمة'); tap('السمات والإعدادات', after=2); tap('إعدادات القراءة', after=2); shot('reading-settings')
    tap('الكتب (EPUB)', after=1.5); shot('ways'); print('menu:', [(a['all'], a['b']) for a in nodes() if a['all']][:12]); tap('تقليب', exact=True, after=2); shot('picked'); print('after:', rows()[:12]); back(); time.sleep(1); shot('menu-gone'); tap('تم', after=2); shot('settings-gone'); print('left:', rows()[:12]); (press(W // 4, int(H * .3)) if look('المحتويات') else None); time.sleep(1.5); shot('paged'); first = [r for r in rows() if 'الفقرة رقم' in r][:1]
    swipe(.15, .5, .85, .5, 200, 1.5); shot('page-2'); swipe(.15, .5, .85, .5, 200, 1.5); shot('page-3'); swipe(.85, .5, .15, .5, 200, 1.5); shot('page-2-again'); press(int(W * .06), int(H * .5)); time.sleep(1.5); shot('edge-pressed')
    stop(); start(); go('wird://continue'); time.sleep(4); shot('carried-on'); print('first', first)

def p_web():
    go('wird://open?tab=browse'); time.sleep(3); shot('sites'); print('sites:', rows()[:60])
    if tap('نادي الروايات', after=14): shot('site'); print('site:', rows()[:40]); press(W // 4, int(H * .28)); wait('أضف لمكتبتك', 40); shot('site-novel'); print('novel:', rows()[:50])
    if tap('أضف لمكتبتك', 4, after=3): shot('site-added')
    if tap('ابدأ القراءة', 6, must=False, after=14) or tap('اقرأ الفصل الأول', 4, after=14): shot('site-chapter'); print('chapter:', rows()[:20]); back(); time.sleep(2); shot('site-left')
    go('wird://open?tab=browse')
    s(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://www.royalroad.com/fiction/21220/mother-of-learning' -n {P}/com.abdullah.jalees.MainActivity"); time.sleep(12); shot('shared-link'); print('shared:', rows()[:60])
    for w in ('أضفها لمكتبتي',):
        if tap(w, 4, must=False, after=6): break
    shot('added'); print('added:', rows()[:60])
    for w in ('ابدأ القراءة', 'تابع القراءة', 'اقرأ الفصل الأول'):
        if tap(w, 4, must=False, after=12): break
    shot('chapter'); print('chapter:', rows()[:30])
    go('wird://open?tab=downloads'); shot('downloads'); go('wird://open?tab=history'); shot('history')

def p_system():
    print(s(f'dumpsys appwidget | grep -i -A2 "{P}" | head -30'))
    if s(f'dumpsys appwidget').count(P + '/com.abdullah.jalees.') < 3: fail('the three widgets are not known to the phone')
    c = f'{P}/com.abdullah.jalees.ContinueTile'; s(f'cmd statusbar add-tile {c}'); time.sleep(1); s('cmd statusbar expand-settings'); time.sleep(2); shot('tile'); s(f'cmd statusbar click-tile {c}'); time.sleep(4); s('cmd statusbar collapse'); time.sleep(2); shot('tile-pressed')
    if not here(): fail('the quick tile did not open Jalees')
    # a copy of everything, saved by the phone's own page and brought back
    go('wird://open?tab=settings'); tap('الخصوصية والبيانات'); down('تصدير نسخة احتياطية'); tap('تصدير نسخة احتياطية', after=4); shot('save-to')
    (tap('SAVE', 6, must=False, after=4) or tap('Save', 6, after=4)); shot('saved'); f = s('ls -la /sdcard/Download /sdcard/Documents'); print(f)
    down('استعادة نسخة'); tap('استعادة نسخة', after=3); shot('pick-copy'); x = [r for r in rows() if '.json' in r or 'jalees' in r.lower() or 'جليس' in r]; print('copies:', x)
    if x: print('files:', [(a['all'], a['b'], a.get('clickable')) for a in nodes() if a['all']][-8:]); tap('jalees-backup', after=5, last=True); shot('restore-asks'); print('restore:', rows()[:40]); see('النسخة فيها', 8) and tap('استعادة', exact=True, after=6); shot('restored'); print('restored:', rows()[:12])
    else: fail('the copy is not in the phone\'s files')
    back(3); start()
    # the lock: the phone's code opens it
    s('locksettings set-pin 1234'); go('wird://open?tab=settings'); (look('قفل جليس') or tap('الخصوصية والبيانات')); a = None
    for _ in range(6):
        a = look('قفل جليس بالبصمة')
        if a: break
        swipe(.5, .4, .5, .7, 350, .7)
    if a: tap('قفل جليس بالبصمة', after=3); shot('lock-asks'); typed('1234'); s('input keyevent ENTER'); time.sleep(2); shot('lock-on'); s('input keyevent HOME'); time.sleep(3); start(); shot('locked'); typed('1234'); s('input keyevent ENTER'); time.sleep(2.5); shot('unlocked')
    else: fail('no lock in the settings')
    s('locksettings clear --old 1234')

def pdf(path):
    """a PDF of our own: six pages with a number on each"""
    o = ['<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Count 6 /Kids [' + ' '.join(f'{3 + 2 * i} 0 R' for i in range(6)) + '] >>']
    for i in range(6): t = f'BT /F1 60 Tf 120 480 Td (Page {i + 1}) Tj ET'; o += [f'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 420 595] /Contents {4 + 2 * i} 0 R /Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>', f'<< /Length {len(t)} >>\nstream\n{t}\nendstream']
    b = b'%PDF-1.4\n'; at = []
    for i, x in enumerate(o): at.append(len(b)); b += f'{i + 1} 0 obj\n{x}\nendobj\n'.encode()
    z = len(b); b += f'xref\n0 {len(o) + 1}\n0000000000 65535 f \n'.encode() + b''.join(f'{n:010d} 00000 n \n'.encode() for n in at) + f'trailer << /Size {len(o) + 1} /Root 1 0 R >>\nstartxref\n{z}\n%%EOF'.encode(); open(path, 'wb').write(b)

def p_pdf():
    pdf('/tmp/pages.pdf'); sh('push', '/tmp/pages.pdf', '/sdcard/Download/pages.pdf'); go('wird://open?tab=library'); tap('إضافة كتاب'); tap('كتاب PDF من ملفاتك', after=3)
    if not wait('pages', 8): tap('Show roots', must=False); tap('Downloads', must=False, after=2)
    for k in range(4):
        a = next((a for a in nodes() if a.get('text') == 'pages.pdf'), None)
        if not a: break
        print('the file:', a['b']); press(a['b'][0] + 20, a['b'][1] - (150 if k % 2 else -10)); time.sleep(4)
    shot('pdf-in'); (tap('حفظ', 3, must=False, after=3)); shot('pdf-kept'); print('pdf:', rows()[:30])
    tap('ابدأ القراءة', 5, must=False, after=5) or tap('تابع القراءة', 5, after=5); shot('pdf-page'); swipe(.5, .8, .5, .2, 300, 1.5); swipe(.5, .8, .5, .2, 300, 1.5); shot('pdf-on'); press(W // 2, H // 2); time.sleep(1); shot('pdf-buttons'); back(); time.sleep(1); shot('pdf-left')
    stop(); start(); go('wird://continue'); time.sleep(4); shot('pdf-again')

def p_english():
    go('wird://open?tab=settings'); tap('المظهر واللغة'); down('لغة جليس'); tap('لغة جليس', after=1.5); shot('languages'); tap('English', after=3); shot('turned'); back()
    for t, w in (('library', 'Library'), ('notebook', 'My notebook'), ('progress', 'Community'), ('settings', 'Settings'), ('browse', 'Browse'), ('updates', 'Updates'), ('downloads', 'Downloads'), ('history', 'History')): go('wird://open?tab=' + t); see(w); shot('en-' + t)
    for t in ('library', 'notebook', 'progress', 'settings', 'updates', 'downloads'):
        go('wird://open?tab=' + t); l = [r for r in rows() if re.search('[\u0621-\u064a]', r)]; print('arabic left in', t, l[:12])
    stop(); start(); see('Library'); shot('en-after-closed'); swipe(.5, .56, .5, .2, 220, 2); shot('en-book')

def p_aloud():
    """read aloud by the phone's own voice, going on in the background, with its notice"""
    book(); tap('ابدأ القراءة', after=6); see('الفقرة', 15); press(W // 2, int(H * .74)); time.sleep(1.5); tap('القائمة'); tap('القراءة الصوتية', after=0.8); shot('aloud-asked'); time.sleep(4); shot('aloud'); print('aloud:', rows()[:14]); time.sleep(4); shot('aloud-on')
    s('input keyevent HOME'); time.sleep(3); s('cmd statusbar expand-notifications'); time.sleep(2); shot('aloud-notice'); s('cmd statusbar collapse'); print(s(f'dumpsys activity services {P} | grep -E "ServiceRecord|isForeground" | head')); start(); shot('aloud-back'); tap('إيقاف القراءة الصوتية', 6, must=False, after=2); shot('aloud-off')

def p_download():
    """a novel of a real site, a few chapters of it kept, read with no connection, and kept as a file"""
    go('wird://open?tab=browse'); tap('نادي الروايات', after=12); press(W // 4, int(H * .28)); wait('أضف لمكتبتك', 40); tap('أضف لمكتبتك', after=4); tap('ابدأ القراءة', after=14); shot('chapter'); back(); time.sleep(1)
    go('wird://open?tab=downloads'); shot('kept'); print('kept:', rows()[:24]); s('cmd connectivity airplane-mode enable'); time.sleep(3); go('wird://continue'); time.sleep(5); shot('no-connection'); print('offline:', rows()[:4]); swipe(.15, .5, .85, .5, 200, 3); shot('next-without-a-net'); print('next:', rows()[:4]); s('cmd connectivity airplane-mode disable'); time.sleep(4); back()

def p_monkeynb():
    go('wird://open?tab=settings'); tap('القراءة والدفتر'); down('الدفتر الحقيقي'); tap('الدفتر الحقيقي'); go('wird://open?tab=notebook'); time.sleep(1); p_monkey()

def p_monkey():
    seed = part.split('-')[-1]; out = s(f'monkey -p {P} -s {seed} --throttle 90 --pct-syskeys 0 --pct-anyevent 0 --pct-appswitch 3 --pct-rotation 1 --pct-pinchzoom 3 --pct-touch 61 --pct-motion 25 --pct-nav 3 --pct-majornav 4 --pct-trackball 0 --pct-flip 0 --ignore-security-exceptions -v 9000', 1500)
    open(f'{O}/monkey.txt', 'w').write(out); print(out[-900:])
    if 'Events injected: 9000' not in out: fail('the random hand did not finish')
    shot('after'); s('cmd statusbar collapse; cmd connectivity airplane-mode disable'); stop(); start(); go('wird://open?tab=library'); see('المكتبة'); shot('opens-again')

def main():
    global W, H
    sh('wait-for-device'); s('settings put global hide_error_dialogs 1; settings put secure show_ime_with_hard_keyboard 0'); print(sh('install', '-r', '-g', 'app.apk', t=240)[-200:])
    W, H = [int(v) for v in re.findall(r'(\d+)x(\d+)', s('wm size'))[-1]]; print('screen', W, H)
    for _ in range(24):
        try: l = float(s('cat /proc/loadavg').split()[0])
        except Exception: l = 9
        if l < 3: break
        time.sleep(5)
    s('logcat -c'); s('logcat -b crash -c'); subprocess.Popen('adb logcat -v time > ' + O + '/live.txt', shell=True); start(); shot('opened'); k = re.sub(r'^tablet-', '', part).split('-')[0]
    try: globals()['p_' + k]()
    except Exception as e:
        import traceback; traceback.print_exc(); fail('the try itself stopped: ' + repr(e)[:120])
    c = s(f'logcat -d -b crash'); log = s('logcat -d', 90); open(f'{O}/log.txt', 'w').write('\n'.join(l for l in log.splitlines() if re.search('jalees|AndroidRuntime|chromium|ANR|StrictMode', l, re.I))[-400000:])
    if P in c: i = c.find(P); open(f'{O}/crash.txt', 'w').write(c); print(c[max(0, i - 600):i + 5000]); bad.append('the app stopped'); print('::error::the app stopped')
    a = [l for l in log.splitlines() if 'ANR in ' + P in l]
    if a: bad.append('stood still'); print('::error::stood still:', *a[:5], sep='\n'); open(f'{O}/anr.txt', 'w').write(s('dumpsys activity lastanr') + s('ls /data/anr'))
    sh('kill-server') if False else None; l = open(f'{O}/live.txt', encoding='utf-8', errors='replace').read(); open(f'{O}/live.txt', 'w').write(l[-600000:])
    print('\n'.join(x[-160:] for x in l.splitlines() if 'nbdbg' in x))
    print(f'{part}:', 'PASSED' if not bad else 'FAILED: ' + ' | '.join(bad)); sys.exit(1 if bad else 0)
main()
