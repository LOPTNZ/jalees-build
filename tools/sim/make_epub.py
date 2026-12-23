"""Builds tools/sim/sample.epub: a tiny Arabic EPUB 3 book (two sections, a table of contents, a picture, a stylesheet
like a Hindawi book's: a heading as small as the text and at the start, a centred section number), used by the simulator
check to test adding and reading EPUB files and that a section keeps the book's own look (2.5.1), its own fonts and its
headings' colour (2.7: a Hindawi book has a naskh for its text and a kufi, orange, for its titles)."""
import base64
import os
import zipfile

here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "sample.epub")

# an 8x8 teal PNG
png = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGNk2CZ/hQEDMA42QwBDAgK4HD4Y/QAAAABJRU5ErkJggg=="
)

container = """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"""

opf = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="id">jalees-sample</dc:identifier>
    <dc:title>كتاب تجريبي</dc:title>
    <dc:creator>جليس</dc:creator>
    <dc:language>ar</dc:language>
    <meta name="cover" content="cover"/>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="c1" href="Text/one.xhtml" media-type="application/xhtml+xml"/>
    <item id="c2" href="Text/two%20b.xhtml" media-type="application/xhtml+xml"/>
    <item id="cover" href="Images/cover.png" media-type="image/png" properties="cover-image"/>
    <item id="css" href="Styles/book.css" media-type="text/css"/>
    <item id="f1" href="Fonts/text.woff2" media-type="font/woff2"/>
    <item id="f2" href="Fonts/titles.woff2" media-type="font/woff2"/>
  </manifest>
  <spine><itemref idref="c1"/><itemref idref="c2"/></spine>
</package>"""

nav = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>المحتويات</title></head>
<body><nav epub:type="toc"><ol>
<li><a href="Text/one.xhtml">البداية</a></li>
<li><a href="Text/two%20b.xhtml#x">الطريق إلى المكتبة</a></li>
</ol></nav></body></html>"""


css = """@font-face { font-family: "Book Text"; src: url(../Fonts/text.woff2); }
@font-face { font-family: 'Book Titles'; font-weight: 600; src: url("../Fonts/titles.woff2") format("woff2"); }
body { direction: rtl; font-size: 1em; font-family: "Book Text", serif; }
h1 { font-family: "Book Titles", sans-serif; font-weight: 600; font-size: 1.3em; color: #e8731a; text-align: right; margin: 0 0 1em; }
p.lead { font-size: 1.4em; font-weight: bold; text-align: center; }
p.num { text-align: center; }
"""


def section(title, paras, img=False, head=""):
    body = head + "".join("<p>%s</p>" % p for p in paras)
    pic = '<div class="fig"><img src="../Images/cover.png" alt=""/></div>' if img else ""
    return ('<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>%s</title>'
            '<link rel="stylesheet" type="text/css" href="../Styles/book.css"/></head>'
            "<body><h1>%s</h1>%s%s</body></html>") % (title, title, body, pic)


one = section("البداية", ["كان المساء هادئًا حين فتح سالم الكتاب أول مرة.", "قرأ السطر الأول مرتين، ثم ابتسم: «هنا تبدأ الحكاية»."] * 6, img=True,
              head='<p class="lead">كلمة من المؤلف</p><p class="num">١</p>')
two = section("الطريق إلى المكتبة", ["مشى في الشارع القديم حتى وصل الباب الخشبي.", "<i>المكتبة لا تنام</i>، قال العجوز، «لكنها تحلم»."] * 6)

with zipfile.ZipFile(out, "w") as z:
    z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
    z.writestr("META-INF/container.xml", container, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/content.opf", opf, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/nav.xhtml", nav, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/Text/one.xhtml", one, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/Text/two b.xhtml", two, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/Images/cover.png", png, compress_type=zipfile.ZIP_STORED)
    z.writestr("OEBPS/Styles/book.css", css, compress_type=zipfile.ZIP_DEFLATED)
    for name, file in (("text", "amiri-arabic-400-normal"), ("titles", "reem-kufi-arabic-600-normal")):
        z.writestr("OEBPS/Fonts/%s.woff2" % name, open(os.path.join(here, "../../Wird/www/fonts", file + ".woff2"), "rb").read(), compress_type=zipfile.ZIP_STORED)
print(out, os.path.getsize(out))


# ---------------------------------------------------------------------------------------------------------------------
# tools/sim/sample-split.epub: the shapes that used to open as many tiny «sections» and a huge picture:
#   - chapter 1 cut over three files (c1a, c1b, c1c), chapter 2 over two (c2a, c2b)
#   - one file (long.xhtml) holding two chapters, the table of contents pointing into it by #fragments
#   - a cover page with a 3000x4500 picture (an SVG wrapper around it) and a tiny 8x8 ornament inside a chapter
import struct
import zlib


def solid_png(w, h, rgb):
    row = b"\x00" + bytes(rgb) * w
    raw = row * h
    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def xhtml(title, body):
    return ('<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>%s</title></head><body>%s</body></html>' % (title, body))


def paras(n, seed):
    return "".join("<p>%s %d. كان المساء هادئًا والطريق طويلًا والمدينة نائمة تحت ضوء القمر.</p>" % (seed, i) for i in range(n))


split_files = {
    "cover.xhtml": xhtml("الغلاف", '<div><svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 3000 4500"><image width="3000" height="4500" xlink:href="../Images/huge.png"/></svg></div>'),
    "c1a.xhtml": xhtml("الفصل الأول", '<h1 id="c1">الفصل الأول</h1>' + paras(4, "أ")),
    "c1b.xhtml": xhtml("", paras(4, "ب") + '<p><img src="../Images/tiny.png" width="8" height="8" alt=""/></p>'),
    "c1c.xhtml": xhtml("", paras(4, "ج")),
    "long.xhtml": xhtml("طويل", '<h1 id="s2">الفصل الثاني</h1>' + paras(6, "د") + '<h1 id="s3">الفصل الثالث</h1>' + paras(6, "هـ")),
    "c4a.xhtml": xhtml("الفصل الرابع", '<h1>الفصل الرابع</h1>' + paras(4, "و")),
    "c4b.xhtml": xhtml("", paras(4, "ز")),
}
split_opf = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">jalees-split</dc:identifier><dc:title>كتاب مقسّم</dc:title><dc:language>ar</dc:language></metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
""" + "".join('    <item id="f%d" href="Text/%s" media-type="application/xhtml+xml"/>\n' % (i, n) for i, n in enumerate(split_files)) + """    <item id="huge" href="Images/huge.png" media-type="image/png"/>
    <item id="tiny" href="Images/tiny.png" media-type="image/png"/>
  </manifest>
  <spine>""" + "".join('<itemref idref="f%d"/>' % i for i in range(len(split_files))) + """</spine>
</package>"""
split_nav = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>المحتويات</title></head>
<body><nav epub:type="toc"><ol>
<li><a href="Text/c1a.xhtml#c1">الفصل الأول</a></li>
<li><a href="Text/long.xhtml#s2">الفصل الثاني</a></li>
<li><a href="Text/long.xhtml#s3">الفصل الثالث</a></li>
<li><a href="Text/c4a.xhtml">الفصل الرابع</a></li>
</ol></nav></body></html>"""
out2 = os.path.join(here, "sample-split.epub")
with zipfile.ZipFile(out2, "w") as z:
    z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
    z.writestr("META-INF/container.xml", container, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/content.opf", split_opf, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/nav.xhtml", split_nav, compress_type=zipfile.ZIP_DEFLATED)
    for name, body in split_files.items():
        z.writestr("OEBPS/Text/" + name, body, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/Images/huge.png", solid_png(3000, 4500, (20, 110, 120)), compress_type=zipfile.ZIP_STORED)
    z.writestr("OEBPS/Images/tiny.png", png, compress_type=zipfile.ZIP_STORED)
print(out2, os.path.getsize(out2))
