/* Site definitions: one per site, never per novel. The app downloads a page itself, then asks a definition to read it.
   Every function gets a parsed document and the page's address, and returns plain data.

   series(doc, url)  -> {title, author, cover, summary, status, total, listPages:[url…], rows:[…]}   (rows = list(doc,url))
   list(doc, url)    -> [{url, num, title, volume, date}]        newest first, as the site shows them
   chapter(doc, url) -> {title, paras:[…], removed, next, prev}; the app gets breaks:[…] with it: the paragraphs the
   site draws a line before (SourceRun makes them from the marks paragraphs() leaves, so paras hold only text)

   The same file runs in the app (a hidden web view) and in any desktop browser, so a site can be fixed and tested on a PC. */
(function () {
  'use strict';

  function txt(el) { return el ? (el.textContent || '').replace(/ /g, ' ').replace(/[ \t\r\n]+/g, ' ').trim() : ''; }
  function abs(href, base) { try { return new URL(href, base).href; } catch (e) { return ''; } }
  function meta(doc, name) { var m = doc.querySelector('meta[property="' + name + '"],meta[name="' + name + '"]'); return m ? (m.getAttribute('content') || '').trim() : ''; }
  function digits(s) { return String(s || '').replace(/[٠-٩]/g, function (d) { return '٠١٢٣٤٥٦٧٨٩'.indexOf(d); }).replace(/[^\d]/g, ''); }

  /* a line the site draws between scenes, among the paragraphs until splitLines takes it out */
  var LINE = '\uE0A0';
  /* a picture the translator put in the text (2.7, his answer: «أظهرها»), among the paragraphs until splitLines takes it out.
     The pictures travel as the chapter's last paragraph, «\uFFFCpics:[[i, address], …]» (before which paragraph each stands),
     as an EPUB's notes do: no other paragraph's number moves, so highlights and places stay where they are. */
  var PIC = '\uE0A1', PICS = '\uFFFCpics:';
  /* what is a drawing of the story, and what is the site's: its logo, a button, an advertisement, a tracker */
  function picture(el, url) {
    var s = '';
    ['data-src', 'data-lazy-src', 'data-original', 'data-orig-file', 'src'].some(function (a) { var v = (el.getAttribute(a) || '').trim(); if (v && !/^data:/.test(v)) { s = v; return true; } return false; });
    s = abs(s, url || (el.ownerDocument && el.ownerDocument.baseURI) || undefined);
    if (!/^https?:\/\//.test(s) || /\.(svg|gif)([?#]|$)/i.test(s)) return '';
    var w = parseInt(el.getAttribute('width'), 10), h = parseInt(el.getAttribute('height'), 10);
    if ((w && w < 120) || (h && h < 120)) return '';
    if (w && h && w / h > 3.4) return '';                       /* a banner */
    var says = [s.replace(/^https?:\/\/[^/]+/, ''), el.getAttribute('class'), el.getAttribute('alt'), el.getAttribute('id')].join(' ');
    if (/logo|avatar|emoji|smil(e|ies)|banner|advert|[\/_-]ads?[\/_.-]|discord|paypal|patreon|ko-?fi|donat|button|icon|sprite|pixel|loading|placeholder|gravatar|sponsor|telegram|qr-?code/i.test(says)) return '';
    /* in a link that leads somewhere else than to a picture: an advertisement */
    var a = el.closest('a[href]');
    if (a && !/\.(jpe?g|png|webp|avif|bmp)([?#]|$)/i.test(a.getAttribute('href') || '') && abs(a.getAttribute('href'), url) !== s) return '';
    return s;
  }
  /* The lines out of the text: {paras (text only), breaks: [i: a line is drawn before paras[i]]}. A line is never a
     paragraph of its own, so the places kept by paragraph number (highlights, bookmarks, where you stopped) stay the
     same whether a copy of the chapter knows its lines or not (2.7; in 2.6.3 a line was a paragraph and moved them). */
  function splitLines(list) {
    var paras = [], breaks = [];
    var pics = [];
    (list || []).forEach(function (t) {
      if (typeof t === 'string' && t.charAt(0) === PIC) { if (!pics.some(function (p) { return p[1] === t.slice(1); })) pics.push([paras.length, t.slice(1)]); return; }
      if (t !== LINE) paras.push(t);
      else if (paras.length && breaks[breaks.length - 1] !== paras.length) breaks.push(paras.length);
    });
    /* a line after the last paragraph separates it from nothing */
    if (breaks[breaks.length - 1] === paras.length) breaks.pop();
    if (pics.length && paras.length) paras.push(PICS + JSON.stringify(pics.slice(0, 40)));
    return { paras: paras, breaks: breaks };
  }
  function withBreaks(r) {
    if (!r || !Array.isArray(r.paras) || Array.isArray(r.breaks)) return r;
    var s = splitLines(r.paras);
    r.paras = s.paras; r.breaks = s.breaks;
    return r;
  }

  /* Paragraphs of a content block, in reading order, skipping what the site hides or injects. */
  function paragraphs(box, skipSel) {
    var out = [], seen = box.querySelectorAll('p, h1, h2, h3, h4, li, blockquote, div, hr, img');
    for (var i = 0; i < seen.length; i++) {
      var el = seen[i];
      if (skipSel && el.closest(skipSel)) continue;
      /* a line between scenes (2.6.3, his note: ملوك الروايات draws one so events do not run together): one mark,
         never two in a row, never first */
      if (isLine(el)) {
        if (out.length && out[out.length - 1] !== LINE) out.push(LINE);
        continue;
      }
      if (el.tagName === 'IMG') { if (!el.closest(NOT_TEXT) && !el.closest('[hidden], [aria-hidden="true"]')) { var pic = picture(el); if (pic) out.push(PIC + pic); } continue; }
      if (el.querySelector('p, div, li, blockquote, h1, h2, h3, h4')) continue;          /* only leaf blocks */
      if (el.closest('script, style, noscript, iframe, ins, form, button, nav')) continue;
      var st = (el.getAttribute('style') || '').replace(/\s+/g, '').toLowerCase();
      if (/display:none|visibility:hidden|opacity:0(?![.\d])|font-size:0(?![.\d])|height:0(?![.\d])|text-indent:-\d{3,}/.test(st)) continue;
      if (el.hasAttribute('hidden') || el.getAttribute('aria-hidden') === 'true') continue;
      var t = txt(el);
      if (t) out.push(t);
    }
    /* a page that keeps its text some other way (<pre> blocks, bare lines between <br>s, tables) gave only a part of it,
       or its title alone (سجلات قاتل الملك): then every block and line is read in order instead */
    var got = 0; out.forEach(function (t) { if (t.charAt(0) !== PIC) got += t.length; });
    if (got < shownLength(box, skipSel) * 0.8) { var all = everyLine(box, skipSel); if (all.length) return all; }
    return out;
  }
  var NOT_TEXT = 'script, style, noscript, iframe, ins, form, button, nav, select, textarea';
  function leftOut(el, skipSel) {
    if ((skipSel && el.matches(skipSel)) || el.matches(NOT_TEXT) || el.hasAttribute('hidden') || el.getAttribute('aria-hidden') === 'true') return true;
    return /display:none|visibility:hidden|opacity:0(?![.\d])|font-size:0(?![.\d])|height:0(?![.\d])|text-indent:-\d{3,}/.test((el.getAttribute('style') || '').replace(/\s+/g, '').toLowerCase());
  }
  /* how many letters of text the block shows */
  function shownLength(box, skipSel) {
    var n = 0;
    (function walk(el) {
      for (var c = el.firstChild; c; c = c.nextSibling) {
        if (c.nodeType === 3) n += c.nodeValue.replace(/\s+/g, ' ').trim().length;
        else if (c.nodeType === 1 && !leftOut(c, skipSel)) walk(c);
      }
    })(box);
    return n;
  }
  /* every block, and every line inside one (<br>, or a <pre>'s own lines), as a paragraph */
  var BLOCK = /^(P|DIV|SECTION|ARTICLE|MAIN|H[1-6]|LI|UL|OL|DL|DT|DD|BLOCKQUOTE|PRE|TABLE|TBODY|TR|TD|TH|FIGURE|FIGCAPTION|CENTER)$/;
  function everyLine(box, skipSel) {
    var out = [], cur = '';
    var flush = function () { var t = cur.replace(/\u00a0/g, ' ').replace(/\s+/g, ' ').trim(); if (t) out.push(t); cur = ''; };
    (function walk(el, pre) {
      for (var c = el.firstChild; c; c = c.nextSibling) {
        if (c.nodeType === 3) {
          if (!pre) { cur += c.nodeValue; continue; }
          c.nodeValue.split('\n').forEach(function (l, i) { if (i) flush(); cur += l; });
          continue;
        }
        if (c.nodeType !== 1 || leftOut(c, skipSel)) continue;
        if (c.tagName === 'BR') { flush(); continue; }
        if (isLine(c)) { flush(); if (out.length && out[out.length - 1] !== LINE) out.push(LINE); continue; }
        if (c.tagName === 'IMG') { var pic = picture(c); if (pic) { flush(); out.push(PIC + pic); } continue; }
        var b = BLOCK.test(c.tagName);
        if (b) flush();
        walk(c, pre || c.tagName === 'PRE');
        if (b) flush();
      }
    })(box, false);
    flush();
    return out;
  }
  function isLine(el) { return el.tagName === 'HR' || /(^|\s)(wp-block-separator|separator|scene-break)(\s|$)/.test((el.getAttribute && el.getAttribute('class')) || ''); }
  /* Drops site chatter from the first and last few lines only, so story text is never touched. */
  function tidy(paras, rules, edge) {
    var n = paras.length, removed = 0, keep = [];
    edge = edge || 6;
    for (var i = 0; i < n; i++) {
      var p = paras[i], nearEdge = i < 3 || i >= n - edge, hit = false;
      if (nearEdge) for (var r = 0; r < rules.length; r++) if (rules[r].test(p)) { hit = true; break; }
      if (hit) removed++; else keep.push(p);
    }
    return { paras: keep, removed: removed };
  }

  /* the answer exactly as it came (a JSON answer whose strings hold HTML is not safe to read back from the parsed page) */
  function raw(doc) { return doc && typeof doc.jaleesRaw === 'string' ? doc.jaleesRaw : (doc && doc.body ? doc.body.textContent : ''); }
  /* a piece of HTML (a comment's body) as plain text: line breaks kept, tags and spaces tidied */
  function htmlText(h) {
    var d = new DOMParser().parseFromString('<div>' + String(h == null ? '' : h) + '</div>', 'text/html'), b = d.body;
    Array.prototype.forEach.call(b.querySelectorAll('script, style'), function (e) { e.remove(); });
    Array.prototype.forEach.call(b.querySelectorAll('br'), function (e) { e.replaceWith('\n'); });
    Array.prototype.forEach.call(b.querySelectorAll('p, div, li, blockquote'), function (e) { e.appendChild(d.createTextNode('\n')); });
    return (b.textContent || '').replace(/\u00a0/g, ' ').replace(/[ \t]+\n/g, '\n').replace(/\n[ \t]+/g, '\n').replace(/\n{3,}/g, '\n\n').trim();
  }

  var S = {};

  /* ---------- ملوك الروايات (kolnovel.com) ---------- */
  S.kolnovel = {
    id: 'kolnovel', name: 'ملوك الروايات', home: 'https://kolnovel.com/', lang: 'ar', icon: 'og',
    hosts: ['kolnovel.com', 'www.kolnovel.com'],
    isSeries: function (url) { return /\/series\/[^/]+\/?/.test(url); },
    /* a chapter page links back to its novel */
    seriesUrl: function (doc, url) {
      var links = doc.querySelectorAll('.kol-chapter-bar__jump[href], a[href*="/series/"]');
      for (var i = 0; i < links.length; i++) {
        var h = abs(links[i].getAttribute('href'), url).split('#')[0];
        if (/\/series\/[^\/?#]+\/?$/.test(h)) return h;
      }
      return '';
    },
    clean: [/^أعيدت ترجمة هذا الفصل/, /^اللهم\s/, /إن لاحظتم أي خطأ/, /^ترجمة\s*[:：-]/, /^(تدقيق|المترجم|المدقق)\s*[:：-]/,
            /^(إقرأ|اقرأ) (المزيد|أيضا)/, /ملوك الروايات/, /kolnovel/i, /^\s*(تابعونا|انضم(وا)? إلى)/],

    series: function (doc, url) {
      var root = doc.querySelector('[data-kol-series-title]');
      var title = (root && root.getAttribute('data-kol-series-title')) || meta(doc, 'og:title').replace(/\s*[–-]\s*ملوك الروايات\s*$/, '') || txt(doc.querySelector('h1'));
      var all = doc.querySelector('[data-kol-chapter-volume="__kol_all__"]');
      var pages = all ? parseInt(all.getAttribute('data-kol-volume-pages') || '1', 10) : 1;
      var count = all ? parseInt(digits(txt(all.querySelector('.kol-series-editorial__volume-count'))) || '0', 10) : 0;
      var base = url.split('#')[0].split('?')[0], list = [];
      for (var i = 1; i <= Math.max(1, pages); i++) list.push(base + '?chapter_volume=__kol_all__&chapter_search&chapter_order=newest&chapter_page=' + i);
      var info = {};
      doc.querySelectorAll('[class*="series"] dt, [class*="series"] th, [class*="meta"] dt').forEach(function (k) {
        var v = k.nextElementSibling; if (v) info[txt(k).replace(/[:：]\s*$/, '')] = txt(v);
      });
      var syn = doc.querySelector('[data-kol-series-synopsis], [class*="synopsis"] [class*="content"], [class*="synopsis"], [itemprop="description"]');
      return {
        title: title, author: info['المؤلف'] || info['الكاتب'] || txt(doc.querySelector('[itemprop="author"], a[href*="/writer/"], a[href*="/author/"]')),
        cover: (function () {
          var im = doc.querySelector('.kol-series-editorial__cover img, [itemprop="image"] img, .kol-series-cover img');
          var src = im ? (im.getAttribute('src') || '') : '';
          return src ? encodeURI(decodeURI(abs(src, url))) : '';
        })(),
        summary: txt(syn).slice(0, 4000), status: info['الحالة'] || '', total: count, listPages: list, rows: this.list(doc, url),
        /* its English names under the Arabic one («Reverend Insanity | Master of GU»): NovelUpdates is searched by them */
        alt: txt(doc.querySelector('.kol-series-editorial__alt-title')),
        translator: Array.prototype.map.call(doc.querySelectorAll('.kol-series-translators__label strong'), txt).filter(Boolean).slice(0, 4).join('، '),
        genres: Array.prototype.map.call(doc.querySelectorAll('a[href*="/genre/"]'), txt).filter(function (g, i, all) { return g && all.indexOf(g) === i; }).slice(0, 10)
      };
    },

    browseURL: function (kind, page, q) {
      // the site's own page addresses (?paged=N only redirected to them); past the last page it answers 404
      var at = page > 1 ? 'page/' + page + '/' : '';
      if (kind === 'search') return 'https://kolnovel.com/' + at + '?s=' + encodeURIComponent(q || '');
      return 'https://kolnovel.com/series/' + at + (kind === 'popular' ? '?order=popular' : '');
    },
    browse: function (doc, url) {
      var cards = doc.querySelectorAll('article.kol-series-archive__item, article.kol-search__item, article[itemtype*="CreativeWork"]'), items = [], seen = {};
      Array.prototype.forEach.call(cards, function (a) {
        var link = a.querySelector('a[href*="/series/"]'); if (!link) return;
        var href = abs(link.getAttribute('href'), url).split('#')[0];
        if (!/\/series\/[^\/?#]+\/?$/.test(href) || seen[href]) return; seen[href] = 1;
        var img = a.querySelector('img'), label = link.getAttribute('aria-label') || '';
        var title = (img && img.getAttribute('alt')) || txt(a.querySelector('h2, h3, [itemprop="name"]')) || label.split('،')[0];
        var bits = label.split('،').map(function (x) { return x.trim(); }).slice(1);
        items.push({ url: href, title: title, cover: img ? encodeURI(decodeURI(abs(img.getAttribute('src') || '', url))) : '', meta: bits.join(' · ') });
      });
      var nx = doc.querySelector('a.next, a[rel="next"], .pagination a.next, a[href*="paged="]:last-of-type');
      return { items: items, next: !!(nx && items.length) };
    },
    list: function (doc, url) {
      var rows = [], seen = {};
      var scope = doc.querySelector('[data-kol-chapter-volume="__kol_all__"]') || doc;
      scope.querySelectorAll('li[data-kol-chapter-row]').forEach(function (li) {
        var a = li.querySelector('a[href]'); if (!a) return;
        var href = abs(a.getAttribute('href'), url); if (!href || seen[href]) return; seen[href] = 1;
        var n = li.querySelector('[data-kol-chapter-number]'), t = li.querySelector('[data-kol-chapter-title]'),
            v = li.querySelector('.kol-series-chapter__volume'), d = li.querySelector('time[datetime]');
        rows.push({ url: href, num: n ? n.getAttribute('data-kol-chapter-number') : '', title: txt(t), volume: txt(v), date: d ? d.getAttribute('datetime') : '' });
      });
      return rows;
    },

    chapter: function (doc, url) {
      var box = doc.querySelector('#kol_content, [data-kol-reader-content], .epcontent');
      if (!box) return { error: 'no-content' };
      var head = box.querySelector(':scope > blockquote'), title = head ? txt(head) : '';
      if (title.length > 160) title = '';
      var ps = paragraphs(box, title ? 'blockquote' : null);
      /* (a picture above the title stays, above the text) */
      var top = 0; while (top < ps.length && ps[top].charAt(0) === PIC) top++;
      if (!title && top < ps.length && /^(الفصل|فصل|chapter)\s*[\d٠-٩]/i.test(ps[top]) && ps[top].length < 160) title = ps.splice(top, 1)[0];
      if (title && top < ps.length && ps[top] === title) ps.splice(top, 1);
      var c = tidy(ps, this.clean, 6);
      var nx = doc.querySelector('a[rel="next"][href]'), pv = doc.querySelector('a[rel="prev"][href]');
      return { title: title, paras: c.paras, removed: c.removed, next: nx ? abs(nx.getAttribute('href'), url) : '', prev: pv ? abs(pv.getAttribute('href'), url) : '' };
    }
  };

  /* ---------- a section of an EPUB book (local file, read through the app) ---------- */
  S.epub = {
    id: 'epub', name: 'كتاب EPUB', home: '', lang: 'ar', hosts: [],
    /* Footnotes: a reference stays in the text as one private-use character (U+E000); the k-th one of the section
       belongs to notes[k] (plain text) or, when its note is in another file, to refs[] = [{k, href}] that the app
       resolves by asking this file's notes() for the target file. */
    chapter: function (doc, url) {
      var body = doc.body || doc.documentElement, out = [], MARK = '', NOTEBOX = '[epub\\:type~="footnote"],[epub\\:type~="endnote"],[epub\\:type~="rearnote"],[epub\\:type~="footnotes"],[epub\\:type~="endnotes"],[epub\\:type~="rearnotes"]', refs = [], notes = {}, here = String(url).split('#')[0];
      var et = function (n) { return ((n.getAttribute && (n.getAttribute('epub:type') || n.getAttribute('role'))) || '').toLowerCase(); };
      var isRef = function (a) {
        var h = a.getAttribute('href') || ''; if (!h || h.indexOf('#') < 0) return false;
        var t = et(a);
        if (/backlink/.test(t)) return false;
        if (/noteref/.test(t)) return true;
        var p = a.parentNode;
        return !!(p && p.tagName && p.tagName.toLowerCase() === 'sup' && txt(p).length <= 6 && txt(p) === txt(a));
      };
      /* a chapter that is only part of this file (the book's table of contents points into it): the url's #fragment says
         from which element (jfrom=<id>) and up to which one, not included (jto=<id>); the notes stay found in the whole file */
      var range = String(url).split('#')[1] || '', fromId = '', toId = '', rm;
      if ((rm = /(?:^|&)jfrom=([^&]*)/.exec(range))) { try { fromId = decodeURIComponent(rm[1]); } catch (e) { fromId = rm[1]; } }
      if ((rm = /(?:^|&)jto=([^&]*)/.exec(range))) { try { toId = decodeURIComponent(rm[1]); } catch (e) { toId = rm[1]; } }
      var fromEl = fromId ? doc.getElementById(fromId) : null, toEl = toId ? doc.getElementById(toId) : null;
      var started = !fromEl, stopped = false, headTitle = '';
      /* 2.5.1, the book's own look (like Apple Books): when the page was drawn with the book's stylesheets (SourceRunRendered),
         each paragraph's size, alignment, weight and slant as the book sets them; a page parsed without them has none */
      var view = doc.defaultView && doc.defaultView.getComputedStyle ? doc.defaultView : null, sized = [], looks = {};
      /* 2.7, the rest of what Apple Books shows: the book's own fonts (the ones inside it) and its headings' colours */
      var own = view ? bookFonts(doc) : [], ownNames = {};
      own.forEach(function (f) { ownNames[f.f.toLowerCase()] = f.f; });
      var rtlDoc = true;
      try { if (view) rtlDoc = view.getComputedStyle(body).direction !== 'ltr'; } catch (e0) { view = null; }
      var capture = function (el, at, t) {
        if (!view) return;
        /* (all its words inside one span: the span's look is the words') */
        var in1 = el;
        while (in1.children.length === 1 && in1.children[0].tagName !== 'IMG' && (in1.textContent || '').trim() === (in1.children[0].textContent || '').trim() && t) in1 = in1.children[0];
        var cs, cw; try { cs = view.getComputedStyle(el); cw = in1 === el ? cs : view.getComputedStyle(in1); } catch (e) { return; }
        var o = {}, a = cs.textAlign;
        if (a === 'center' || a === '-webkit-center') o.a = 'c';
        else if (a === 'end' || (a === 'left' && rtlDoc) || (a === 'right' && !rtlDoc)) o.a = 'e';
        if ((parseInt(cw.fontWeight, 10) || 400) >= 600) o.b = 1;
        if (cw.fontStyle === 'italic' || cw.fontStyle === 'oblique') o.i = 1;
        var fam = String(cw.fontFamily || '').split(',').map(function (x) { return x.trim().replace(/^["']|["']$/g, '').toLowerCase(); });
        for (var fi = 0; fi < fam.length; fi++) if (ownNames[fam[fi]]) { o.f = ownNames[fam[fi]]; break; }
        o.c = hexOf(cw.color);
        sized.push({ at: at, px: parseFloat(cw.fontSize) || 16, n: t.length, f: o.f || '', c: o.c });
        looks[at] = o;
      };
      var local = function (href) { var base = abs(href, url).split('#')[0]; return base === here || href.charAt(0) === '#'; };
      var idOf = function (href) { var i = href.indexOf('#'); var s = i < 0 ? '' : href.slice(i + 1); try { return decodeURIComponent(s); } catch (e) { return s; } };
      /* a note's words, without the link back to where it came from */
      var noteText = function (el) {
        var c = el.cloneNode(true), as = c.querySelectorAll('a'), i;
        for (i = 0; i < as.length; i++) if (/backlink/.test(et(as[i])) || /^[\s↩↑⏎^]*$/.test(txt(as[i])) || /footnote-back|backlink/.test(as[i].className || '')) as[i].parentNode.removeChild(as[i]);
        return txt(c);
      };
      /* the section's references, in reading order; those whose note is in this file give it away now */
      var skip = {};
      var all = body.querySelectorAll('a[href]'), ai;
      for (ai = 0; ai < all.length; ai++) if (isRef(all[ai]) && local(all[ai].getAttribute('href'))) skip[idOf(all[ai].getAttribute('href'))] = 1;
      var withMarks = function (n) {
        /* inside a notes section nothing is a reference (the links there point back) */
        try { if (n.closest && n.closest(NOTEBOX)) return txt(n); } catch (e) { /* a selector the engine does not know */ }
        var c = n.cloneNode(true), as = c.querySelectorAll('a[href]'), i;
        for (i = 0; i < as.length; i++) {
          var a = as[i]; if (!isRef(a)) continue;
          var href = a.getAttribute('href'), k = refs.length + 1, host = a.parentNode && a.parentNode.tagName.toLowerCase() === 'sup' && txt(a.parentNode) === txt(a) ? a.parentNode : a;
          refs.push({ k: k, href: href });
          if (local(href)) {
            var target = doc.getElementById(idOf(href)), nt = target ? noteText(target) : '';
            if (nt) notes[k] = nt;
          }
          host.parentNode.replaceChild(doc.createTextNode(MARK), host);
        }
        return txt(c);
      };
      var lines = [];
      var walk = function (el) {
        for (var n = el.firstElementChild; n; n = n.nextElementSibling) {
          if (stopped) return;
          var tag = n.tagName.toLowerCase();
          if (toEl && n === toEl) { stopped = true; return; }
          if (!started) {
            if (n === fromEl) started = true;
            else if (n.contains(fromEl)) {
              /* the contents' anchor inside a heading or a paragraph (<h2><a id="ch3"/>Chapter 3</h2>): the chapter starts
                 with that whole block, its words included; inside anything bigger, look further in */
              if (/^(p|h1|h2|h3|h4|h5|h6|li|blockquote|pre|dt|dd|figcaption)$/.test(tag) && !n.querySelector('p, div, img, image')) started = true;
              else { walk(n); continue; }
            }
            else continue;
          }
          if (toEl && n.contains(toEl) && n !== fromEl) { walk(n); continue; }
          if (n.id && skip[n.id]) continue;
          if (tag === 'aside') {
            /* a note nobody points to from here stays readable (a notes-only section); other asides are left out as before */
            if (/(footnote|endnote|rearnote)/.test(et(n))) { if (n.querySelector('p, li, div')) walk(n); else { var an = withMarks(n); if (an) out.push(an); } }
            continue;
          }
          if (/^(script|style|head|nav)$/.test(tag)) continue;
          if (tag === 'hr') { lines.push(out.length); continue; }
          if (tag === 'img' || tag === 'image') {
            var src = n.getAttribute('src') || n.getAttribute('xlink:href') || n.getAttribute('href');
            if (src) out.push('￼img:' + abs(src, url));
            continue;
          }
          if (/^(p|h1|h2|h3|h4|h5|h6|li|blockquote|pre|dt|dd|figcaption)$/.test(tag) && !n.querySelector('p, div, img, image')) {
            var t = withMarks(n);
            if (t) { if (!out.length && /^h[1-3]$/.test(tag)) headTitle = t; capture(n, out.length, t); out.push(t); }
            continue;
          }
          if (n.querySelector('img, image')) { walk(n); continue; }
          if (tag === 'div' && !n.querySelector('p, div, li, h1, h2, h3, h4, h5, h6, blockquote')) { var d = withMarks(n); if (d) { capture(n, out.length, d); out.push(d); } continue; }
          walk(n);
        }
      };
      walk(body);
      var h = doc.querySelector('h1, h2, h3'), title = (fromEl || toEl) ? headTitle : (h ? txt(h) : (doc.title || ''));
      var shifted = false;
      if (out.length && title && out[0] === title) { out.shift(); shifted = true; lines = lines.map(function (i) { return i - 1; }); }
      lines = lines.filter(function (i, k) { return i > 0 && i < out.length && lines.indexOf(i) === k; });
      /* the look: sizes against the book's usual paragraph (the size most of its words have), so the reader's own size
         setting still sets the text; the title (when it was the first paragraph) keeps its look apart */
      var look = null;
      if (view) {
        var weight = {}, best = 16, most = -1;
        /* the font and the colour most of its words have: the page's own, said once; the rest are said where they differ */
        var usual = function (key) { var w = {}, top = '', n = -1; sized.forEach(function (s) { w[s[key]] = (w[s[key]] || 0) + s.n; if (w[s[key]] > n) { n = w[s[key]]; top = s[key]; } }); return top; };
        var baseF = usual('f'), baseC = usual('c');
        sized.forEach(function (s) { var k = Math.round(s.px * 10) / 10; weight[k] = (weight[k] || 0) + s.n; if (weight[k] > most) { most = weight[k]; best = k; } });
        var styleAt = function (i) {
          var o = looks[i]; if (!o) return null;
          var r = {}, s = null; for (var j = 0; j < sized.length; j++) if (sized[j].at === i) { s = sized[j]; break; }
          /* a size the engine could not work out (none, or far off) is left to the reader */
          if (s && s.px > 0 && best > 0) { var z = s.px / best; if (z >= 0.5 && z <= 3 && Math.abs(z - 1) >= 0.06) r.z = Math.round(z * 100) / 100; }
          if (o.a) r.a = o.a; if (o.b) r.b = 1; if (o.i) r.i = 1;
          if ((o.f || '') !== baseF) r.f = o.f || '';
          if (o.c && o.c !== baseC && !gray(o.c)) r.c = o.c;
          return Object.keys(r).length ? r : null;
        };
        var p = {}, total = out.length + (shifted ? 1 : 0);
        for (var k = shifted ? 1 : 0; k < total; k++) { var st = styleAt(k); if (st) p[String(shifted ? k - 1 : k)] = st; }
        look = { p: p, t: shifted ? (styleAt(0) || {}) : null, f: baseF, fonts: own };
      }
      /* only the notes still to be found in other files go back to the app */
      var open = [];
      for (var ri = 0; ri < refs.length; ri++) if (!notes[refs[ri].k] && !local(refs[ri].href)) open.push(refs[ri]);
      return { title: title, paras: out, breaks: lines, removed: 0, next: '', prev: '', notes: notes, refs: open, look: look };
    },
    /* the notes of a file the app opened for the references of a section: the url's #fragment lists the ids, comma
       separated; the answer is {id: text} */
    notes: function (doc, url) {
      var ids = decodeURIComponent(String(url).split('#')[1] || '').split(','), out = {}, et = function (n) { return ((n.getAttribute('epub:type') || '') + '').toLowerCase(); };
      for (var i = 0; i < ids.length; i++) {
        var el = ids[i] ? doc.getElementById(ids[i]) : null; if (!el) continue;
        var c = el.cloneNode(true), as = c.querySelectorAll('a'), j;
        for (j = 0; j < as.length; j++) if (/backlink/.test(et(as[j])) || /^[\s↩↑⏎^]*$/.test(txt(as[j])) || /footnote-back|backlink/.test(as[j].className || '')) as[j].parentNode.removeChild(as[j]);
        var t = txt(c); if (t) out[ids[i]] = t;
      }
      return { notes: out };
    }
  };

  /* ---------- entry points used by the app ---------- */
  window.Sources = S;
  /* the helpers, for the sites that live in their own files (www/reader/sites/<id>.js) */
  window.SourceKit = { txt: txt, abs: abs, meta: meta, digits: digits, paragraphs: paragraphs, tidy: tidy, raw: raw, htmlText: htmlText, LINE: LINE, splitLines: splitLines };
  /* the sites whose definition reads chapter comments (README «Comments») */
  window.SourceCommentSites = function () {
    var out = [];
    for (var k in S) if (typeof S[k].comments === 'function') out.push({ id: k, lang: S[k].lang || 'ar', rare: !!S[k].commentsRare, browser: !!S[k].needsBrowser });
    return out;
  };
  window.SourceFor = function (url) {
    var h = ''; try { h = new URL(url).hostname.toLowerCase(); } catch (e) { return null; }
    for (var k in S) if (S[k].hosts.indexOf(h) >= 0) return k;
    return null;
  };
  window.SourceBrowseURL = function (site, kind, page, q) { var s = S[site]; return s && s.browseURL ? s.browseURL(kind, page, q) : ''; };
  window.SourceIsSeries = function (site, url) { var s = S[site]; return !!(s && (!s.isSeries || s.isSeries(url))); };
  window.SourceList = function () { return Object.keys(S).filter(function (k) { return S[k].browse; }).map(function (k) { return { id: k, name: S[k].name, home: S[k].home, lang: S[k].lang, icon: S[k].icon || '' }; }); };
  /* the hosts of the sites whose definition says needsBrowser: true: the app asks them through a web view that shares the
     owner's passed check (WebFetcher) instead of its own requests */
  window.SourceBrowserHosts = function () {
    var out = [];
    for (var k in S) if (S[k].needsBrowser && S[k].hosts) out = out.concat(S[k].hosts);
    return out;
  };
  /* the fonts inside a book, from its stylesheets: [{f: the family, u: the file's address, w: weight, s: style}] */
  function bookFonts(doc) {
    var out = [];
    for (var i = 0; i < doc.styleSheets.length && out.length < 24; i++) {
      var sh = doc.styleSheets[i], rules;
      try { rules = sh.cssRules || []; } catch (e) { continue; }
      for (var j = 0; j < rules.length; j++) {
        var st = rules[j].style;
        if (rules[j].type !== 5 || !st) continue;
        var fam = String(st.getPropertyValue('font-family') || '').trim().replace(/^["']|["']$/g, ''), m = /url\(\s*["']?([^"')]+)["']?\s*\)/.exec(st.getPropertyValue('src') || '');
        if (!fam || !m) continue;
        var u; try { u = new URL(m[1], sh.href || doc.baseURI).href; } catch (e2) { continue; }
        out.push({ f: fam, u: u, w: st.getPropertyValue('font-weight') || '400', s: st.getPropertyValue('font-style') || 'normal' });
      }
    }
    return out;
  }
  function hexOf(c) {
    var m = /rgba?\(\s*(\d+)[, ]+(\d+)[, ]+(\d+)/.exec(String(c || ''));
    return m ? '#' + [1, 2, 3].map(function (i) { return ('0' + (+m[i]).toString(16)).slice(-2); }).join('') : '';
  }
  /* black, white and the grays between are the page's own ink, which the reader's look decides */
  function gray(h) { var a = [1, 3, 5].map(function (i) { return parseInt(h.substr(i, 2), 16); }); return Math.max.apply(null, a) - Math.min.apply(null, a) < 24; }

  /* The same, on a page drawn with its own stylesheets (an EPUB section: its CSS files are inside the book, served at the
     section's address), so a definition can read the look the book gives each paragraph. The HTML is written into a hidden
     frame (parsed as HTML, the same as SourceRun's), with the section's address as its base; scripts never run. Waits for
     the stylesheets (at most four seconds), then calls the definition with the drawn document. */
  window.SourceRunRendered = function (site, fn, html, url) {
    return new Promise(function (resolve) {
      var s = S[site]; if (!s || typeof s[fn] !== 'function') { resolve({ error: 'unknown-source' }); return; }
      var f = document.createElement('iframe'), done = false;
      f.setAttribute('sandbox', 'allow-same-origin');
      f.style.cssText = 'position:absolute;left:-10000px;top:0;width:390px;height:844px;border:0;visibility:hidden';
      var finish = function (v) { if (done) return; done = true; setTimeout(function () { try { f.remove(); } catch (e) { /* gone */ } }, 0); resolve(v); };
      var run = function () {
        if (done) return;
        try {
          var d = f.contentDocument;
          if (!d || !d.body) { finish({ error: 'empty' }); return; }
          finish(withBreaks(s[fn](d, url)));
        } catch (e) { finish({ error: 'parse', detail: String(e && e.message || e) }); }
      };
      document.body.appendChild(f);
      var d0 = f.contentDocument;
      if (!d0) { finish({ error: 'empty' }); return; }
      var base = '<base href="' + String(url).split('#')[0].replace(/"/g, '&quot;') + '">';
      var page = /<head[^>]*>/i.test(html) ? html.replace(/<head[^>]*>/i, function (m) { return m + base; }) : base + html;
      d0.open(); d0.write(page); d0.close();
      var started = Date.now();
      (function wait() {
        if (done) return;
        var links = d0.querySelectorAll('link[rel~="stylesheet"]'), ready = true;
        for (var i = 0; i < links.length; i++) if (!links[i].sheet) { ready = false; break; }
        if (ready || Date.now() - started > 4000) run(); else setTimeout(wait, 40);
      })();
    });
  };
  window.SourceRun = function (site, fn, html, url, state) {
    var s = S[site]; if (!s || typeof s[fn] !== 'function') return { error: 'unknown-source' };
    html = html == null ? '' : String(html);
    var doc = new DOMParser().parseFromString(html, 'text/html');
    try { doc.jaleesRaw = html; } catch (e0) { /* the parsed page only */ }
    /* a check page is a refusal; an answer of a site's own API (comments) is judged by its title only, as its text can say anything */
    var probe = fn === 'comments' && state && !state.chapterPage ? (doc.title || '') : (doc.title || '') + ' ' + html.slice(0, 3000);
    if (/just a moment|cf-chl|challenge-platform|attention required|bot verification|you are being redirected|ddos-guard/i.test(probe) && !doc.querySelector('p, #arrticle, #chapters-data')) return { error: 'blocked' };
    try { return withBreaks(s[fn](doc, url, state == null ? null : state)); } catch (e) { return { error: 'parse', detail: String(e && e.message || e) }; }
  };
})();
