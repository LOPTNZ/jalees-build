/* The reading surface. Native code owns every control and calls JR.*; this page lays out chapter text and talks back
   through the "reader" message handler:
   {t:'ready'} {t:'loaded',id} {t:'pos',id,p,o,frac,left,end,top} {t:'tap',x,y} {t:'sel',on,rect,book} {t:'selMove'}
   {t:'act',a,id} {t:'need',dir,id} {t:'markTap',id,ch,rect} {t:'page',i,n}

   Highlight offsets count characters of the paragraph's text without tatweel (ـ), so they stay valid whether the
   letter-spacing-by-kashida setting is on or off. */
(function () {
  'use strict';
  var page = document.getElementById('page'), root = document.documentElement;
  var secs = [];              // [{id, ch, el, paras:[el], text:[string]}] in reading order
  var marks = {};             // chapter id -> [mark]
  var P = { mode: 'chapter', anim: 'slide', kashida: 0, hideHead: false, ar: true, comments: true, dir: 'auto' };
  var rtl = true;             // the book's direction (see bookDir)
  var lastSent = '', raf = 0, idle = 0, selOn = false, needing = {}, guide = null, auto = null, wentUp = false, lastY = 0;

  function post(o) {
    try { window.webkit.messageHandlers.reader.postMessage(o); }
    catch (e) { if (window.__jrDev) window.__jrDev(o); }
  }
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function num(n) { return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ','); }
  /* the English interface: the app hands over its words (JR.lang) */
  var TR = {};
  function T(s, v) { var t = TR[s] || s; return v == null ? t : t.replace('{}', v); }
  function minutesLabel(m) {
    if (TR.__en) return m <= 1 ? '1 minute' : m + ' minutes';
    return m <= 1 ? 'دقيقة' : m === 2 ? 'دقيقتان' : m <= 10 ? m + ' دقائق' : m + ' دقيقة';
  }
  function plain(s) { return String(s || '').replace(/ـ/g, ''); }
  function paged() { return P.mode === 'paged'; }
  function safeTop() {
    var t = document.getElementById('sat');
    if (!t) { t = document.createElement('div'); t.id = 'sat'; t.style.cssText = 'position:fixed;top:0;height:env(safe-area-inset-top,0px);width:0;visibility:hidden'; document.body.appendChild(t); }
    return t.getBoundingClientRect().height || 0;
  }
  function anchorY() { var v = parseFloat(getComputedStyle(root).getPropertyValue('--top')) || 64; return v + 6; }
  /* a paragraph that is only a separator written in characters: *** , ———, ⸻, ♦ ♦ ♦, ▬▬ ❃ ◈ ❃ ▬▬. Dots, quotes and
     dashes that a speaker is silent with («…», “―”, -) are words of the story and stay where they are */
  function isSep(t) {
    if (/^[\s*＊٭\-–—_=~•·.]{3,}$/.test(t)) return !/^[\s.·•]+$/.test(t) || /^\s*[•·](\s*[•·])+\s*$/.test(t);
    return t.length <= 60 && /^[\s\-–—―⸺⸻_=~*•·|\/\\\u2190-\u21FF\u2500-\u27BF\u2900-\u2BFF\u3000-\u303F\uFE0F]+$/.test(t) && /[⸺⸻\u2500-\u27BF\u2900-\u2BFF\u3000-\u303F]/.test(t);
  }
  /* a paragraph with nothing to see (only spaces and direction marks, as فضاء الروايات writes some) */
  function isBlank(t) { return /^[\s\u200B-\u200F\u202A-\u202E\u2060\u2066-\u2069\u061C\uFEFF]*$/.test(t); }
  /* a row of tatweel (ـــــ): a line between scenes written in letters; it would vanish once the tatweel is taken out */
  function isRow(t) { return /^[\sـ]*ـ[\sـ]*ـ[\sـ]*$/.test(t); }
  function kind(t) {
    if (isSep(t)) return 'sep';
    if (/^[\[【［『].*[\]】］』]$/.test(t) && t.length < 400) return 'sys';
    return '';
  }

  /* ---------- kashida: letter spacing for Arabic by stretching the joins ---------- */
  var NOJOIN = 'اأإآٱدذرزوؤةىءژ';
  function isAr(c) { var k = c.charCodeAt(0); return (k >= 0x0620 && k <= 0x064A) || (k >= 0x066E && k <= 0x06D3); }
  function isMark(c) { var k = c.charCodeAt(0); return (k >= 0x064B && k <= 0x065F) || k === 0x0670; }
  /* where a tatweel can go after the base letter at i: returns how many marks follow it, or -1 */
  function joinsNext(s, i) {
    var c = s[i];
    if (!isAr(c) || NOJOIN.indexOf(c) >= 0) return -1;
    var j = i + 1;
    while (j < s.length && isMark(s[j])) j++;
    return j < s.length && isAr(s[j]) ? j - i - 1 : -1;
  }

  /* ---------- a paragraph with its highlights ---------- */
  /* an EPUB footnote reference is one private-use character in the text (Epub.swift); fn = {n: markers before this
     paragraph, notes: {k: text}} says which note it opens. One character in the text, one in the page, so the
     highlight offsets stay what they are. */
  function fnTag(fn, k) {
    if (fn && fn.notes && fn.notes[k]) return '<a class="fn" data-fn="' + k + '" data-n="' + k + '"></a>';
    return '<span class="fn0"></span>';
  }
  function paraHTML(text, list, fn) {
    var s = plain(text), n = s.length, open = {}, close = {}, notes = {};
    (list || []).forEach(function (m) {
      var a = Math.max(0, Math.min(n, m.s)), b = Math.max(a, Math.min(n, m.e));
      if (b <= a) return;
      (open[a] = open[a] || []).push(m); (close[b] = close[b] || []).push(m);
      if (m.note && !notes[m.id]) notes[m.id] = a;
    });
    var out = '', active = [], k = P.kashida ? 'ـ'.repeat(P.kashida) : '';
    function openTag(m) { return '<mark class="hl c-' + esc(m.color || 'yellow') + (m.style === 'ul' ? ' ul' : '') + '" data-m="' + esc(m.id) + '">'; }
    for (var i = 0; i <= n; i++) {
      if (close[i] || open[i]) {
        for (var a = 0; a < active.length; a++) out += '</mark>';
        if (close[i]) active = active.filter(function (m) { return close[i].indexOf(m) < 0; });
        if (open[i]) open[i].forEach(function (m) { active.push(m); });
        for (var b = 0; b < active.length; b++) out += openTag(active[b]);
      }
      if (i === n) break;
      var c = s[i];
      if (c === '') { if (fn) fn.n++; out += fnTag(fn, fn ? fn.n : 0); continue; }
      out += c === '<' ? '&lt;' : c === '>' ? '&gt;' : c === '&' ? '&amp;' : c;
      if (k) { var mk = joinsNext(s, i); if (mk === 0) out += k; else if (mk > 0) { out += s.substr(i + 1, mk) + k; i += mk; } }
    }
    for (var z = 0; z < active.length; z++) out += '</mark>';
    /* notes sit in the margin beside the paragraph, like Apple Books */
    var ids = Object.keys(notes);
    if (ids.length) out = ids.map(function (id, j) { return '<span class="nt" data-m="' + esc(id) + '" style="top:' + (j * 1.1) + 'em" aria-label="' + T('ملاحظة') + '"></span>'; }).join('') + out;
    return out;
  }
  /* A highlight on the words it was made on. Its place is a paragraph and letters; when the chapter came again with a
     paragraph more, or a replacement rule changed the letters before it, that place holds other words: the same words
     nearest to it are its place then (the saved one is not touched). */
  function fit(sec, m) {
    var want = String(m.text || '').split('\n').map(function (x) { return plain(x).trim(); }).filter(Boolean);
    if (!want.length) return m;
    var pe = m.pe == null ? m.p : m.pe, at = function (i) { return i >= 0 && i < sec.text.length ? plain(sec.text[i]) : ''; };
    var first = want[0], last = want[want.length - 1];
    if (at(m.p).slice(m.s, m.s + first.length + 2).trim().indexOf(first.slice(0, 12)) === 0 && (want.length > 1 || at(m.p).slice(m.s, m.e).trim() === first)) return m;
    var find = function (w, from, near) {
      for (var d = 0; d <= 25; d++) for (var k = 0; k < (d ? 2 : 1); k++) {
        var i = from + (k ? -d : d), t = at(i), j = t.indexOf(w), best = -1;
        while (j >= 0) { if (best < 0 || Math.abs(j - near) < Math.abs(best - near)) best = j; j = t.indexOf(w, j + 1); }
        if (best >= 0) return { p: i, s: best };
      }
      return null;
    };
    var a = find(first, m.p, m.s), z = want.length > 1 ? find(last, a ? a.p + (pe - m.p) : pe, 0) : a;
    if (!a || !z || z.p < a.p) return m;
    return Object.assign({}, m, { p: a.p, s: a.s, pe: z.p, e: z.s + last.length });
  }
  function fitAll(sec, list) { return (list || []).map(function (m) { return fit(sec, m); }); }
  function paintPara(sec, i) {
    var el = sec.paras[i]; if (!el || /(^| )(pic|scene|void)( |$)/.test(el.className)) return;
    /* a separator's signs as signs: iOS draws ♦ as a red picture unless told it is text */
    if (el.classList.contains('sep')) { el.textContent = plain(sec.text[i]).replace(/[\u2190-\u2BFF]/g, '$&\uFE0E'); return; }
    var list = (marks[sec.id] || []).map(function (m) {
      var pe = m.pe == null ? m.p : m.pe;
      if (i < m.p || i > pe) return null;
      return { id: m.id, color: m.color, style: m.style, note: i === m.p ? m.note : '', s: i === m.p ? m.s : 0, e: i === pe ? m.e : 1e9 };
    }).filter(Boolean);
    el.innerHTML = paraHTML(sec.text[i], list, { n: sec.fnBase ? sec.fnBase[i] : 0, notes: sec.notes });
    nameIn(el);
  }
  function paintSec(sec) { for (var i = 0; i < sec.paras.length; i++) paintPara(sec, i); }

  /* ---------- characters' names ---------- */
  var names = [], nameRe = null;
  /* a letter of a word: Arabic letters, marks, tatweel, digits, Latin; never Arabic punctuation (، ؛ ؟ ٪ ۔), which the
     old class (0600-06FF) took for letters: a name before «،» was not marked (his note, 2.6) */
  var WL = '\\u0610-\\u061A\\u0620-\\u0669\\u066E-\\u06D3\\u06D5-\\u06DC\\u06DF-\\u06E8\\u06EA-\\u06FF\\u0750-\\u077FA-Za-z';
  function nameIn(el) {
    if (!nameRe || el.classList.contains('pic')) return;
    var w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT, null), t, nodes = [];
    while ((t = w.nextNode())) if (!(t.parentElement && t.parentElement.closest('.nm'))) nodes.push(t);
    nodes.forEach(function (node) {
      var v = node.nodeValue, m, last = 0, frag = null;
      nameRe.lastIndex = 0;
      while ((m = nameRe.exec(v))) {
        var bare = m[3].replace(/ـ/g, ''), who = names.find(function (n) { return n.keys.indexOf(bare) >= 0; }); if (!who) continue;
        frag = frag || document.createDocumentFragment();
        /* the name itself starts after the letter before it and its prefix (و ف ب ل ك), which stay in the text */
        var at = m.index + m[1].length + m[2].length;
        /* a prefix that joins the next letter (ف ب ل ك, or kashida) keeps joining the name across the element: a zero-width
           joiner on both sides (2.6.1, his note: «بفانغ» showed «ب» alone, as if the name were a picture stuck on) */
        var join = /[فبلكـ]$/.test(m[2]);
        frag.appendChild(document.createTextNode(v.slice(last, at) + (join ? '‍' : '')));
        var s = document.createElement('span'); s.className = 'nm'; s.setAttribute('data-c', who.id);
        if (join) s.setAttribute('data-j', '1');
        s.textContent = (join ? '‍' : '') + m[3]; frag.appendChild(s);
        last = at + m[3].length;
      }
      if (frag) { frag.appendChild(document.createTextNode(v.slice(last))); node.replaceWith(frag); }
    });
  }
  function namesAll() { secs.forEach(function (s) { s.paras.forEach(nameIn); }); }

  /* ---------- building a chapter ---------- */
  /* the lines the site draws between scenes (his note on ملوك الروايات): ch.breaks holds the paragraphs with a line before
     them. A line is not a paragraph (no data-i), so highlights and places stay by paragraph number. None where the text
     already has a separator of its own beside it */
  var LINE = '<div class="scene" aria-hidden="true"></div>';
  function linesOf(ch) {
    var on = {}, ps = ch.paras, own = function (i) { return i >= 0 && i < ps.length && (isRow(ps[i]) || isSep(ps[i])); };
    (ch.breaks || []).forEach(function (i) {
      if (i <= 0 || i >= ps.length) return;
      for (var a = i - 1; a > 0 && isBlank(ps[a]); a--) { /* over the empty ones */ }
      for (var b = i; b < ps.length - 1 && isBlank(ps[b]); b++) { /* the same */ }
      if (!own(a) && !own(b)) on[i] = 1;
    });
    return on;
  }
  function secHTML(ch) {
    var h = '';
    /* an English chapter (its title and first lines in Latin letters) gets an English heading */
    var label = ch.label;
    var latin = label && /^الفصل\s+/.test(label) && !/[؀-ۿ]/.test((ch.title || '') + ' ' + (ch.paras[0] || '') + ' ' + (ch.paras[1] || ''));
    if (latin) label = label.replace(/^الفصل\s+/, 'Chapter ');
    /* a book with its own look (an EPUB): no heading of Jalees's (its contents' name is not in the book's text); its own
       first heading where it was, as the book draws it, like Apple Books */
    if (ch.look) h += ch.look.t && ch.title ? '<header class="ch bk"><div class="bt" style="' + lookCSS(ch.look.t) + '">' + esc(ch.title) + '</div></header>' : '<div class="ch-gap"></div>';
    else if (!P.hideHead) h += '<header class="ch' + (latin ? ' lt' : '') + '">' + (label ? '<div class="n">' + esc(label) + '</div>' : '') + (ch.title ? '<div class="t">' + esc(ch.title) + '</div>' : '') + '</header>';
    else h += '<div class="ch-gap"></div>';
    h += '<article class="body">';
    var lines = linesOf(ch), pics = {};
    /* the translator's pictures, each before its paragraph (one that does not come is taken out: picGone) */
    (ch.pics || []).forEach(function (p) { pics[p[0]] = (pics[p[0]] || '') + '<figure class="pic"><img src="' + esc(p[1]) + '" alt="" onerror="JR.picGone(this)"></figure>'; });
    for (var i = 0; i < ch.paras.length; i++) {
      var t = ch.paras[i];
      if (lines[i]) h += LINE;
      if (pics[i]) h += pics[i];
      if (t.indexOf('￼img:') === 0) { h += '<p data-i="' + i + '" class="pic"><img src="' + esc(t.slice(5)) + '" alt="" loading="lazy"></p>'; continue; }
      if (isBlank(t)) { h += '<p data-i="' + i + '" class="void" aria-hidden="true"></p>'; continue; }
      if (isRow(t)) { h += '<p data-i="' + i + '" class="scene" aria-hidden="true"></p>'; continue; }
      var k = kind(t);
      /* lines of one system message (a status window is many) share one box: its first, its last, the ones between */
      if (k === 'sys') k += (i && kind(ch.paras[i - 1]) === 'sys' && !lines[i] ? '' : ' s1') + (i + 1 < ch.paras.length && kind(ch.paras[i + 1]) === 'sys' && !lines[i + 1] ? '' : ' s9');
      var ar = /[؀-ۿ]/.test(t), lk = ch.look && ch.look.p ? ch.look.p[String(i)] : null;
      h += '<p data-i="' + i + '" class="' + [k, ar ? 'ar' : 'lt', lk ? 'bk' : ''].join(' ').trim() + '"' + (lk ? ' style="' + lookCSS(lk) + '"' : '') + '></p>';
    }
    for (var pa in pics) if (+pa >= ch.paras.length) h += pics[pa];
    h += '</article><footer class="end"><div class="rule"></div>';
    var meta = [];
    if (ch.words) meta.push(T('عدد الكلمات {}', num(ch.words)));
    if (ch.minutes) meta.push(minutesLabel(ch.minutes));
    if (meta.length) h += '<div class="meta">' + meta.join(' · ') + '</div>';
    /* how long he really took to read it, once he has */
    h += '<div class="meta took">' + esc(ch.took || '') + '</div>';
    if (P.comments && ch.comments != null) h += '<button class="go cm" data-act="comments" data-id="' + ch.id + '"><span class="v">' + T('التعليقات') + (ch.comments ? ' (' + ch.comments + ')' : '') + '</span></button><div class="cms" data-cms="' + ch.id + '"></div>';
    if (P.mode !== 'continuous') {
      if (ch.next) h += '<button class="go" data-act="next"><span class="k">' + T('الفصل التالي') + '</span><span class="v">' + esc(ch.next) + '</span></button>';
      else h += '<div class="meta last">' + T('وصلت لآخر فصل منشور') + '</div>';
      if (ch.prev) h += '<button class="go prev" data-act="prev"><span class="v">' + esc(ch.prev) + '</span></button>';
    } else if (!ch.next) h += '<div class="meta last">' + T('وصلت لآخر فصل منشور') + '</div>';
    if (ch.removed) h += '<div class="clean">' + T('نظّفنا {} من إضافات الموقع', esc(ch.removed)) + '</div>';
    h += '</footer>';
    return h;
  }
  /* a paragraph's look from its book: size against the reader's own (kept between 0.8 and 1.8 of it), alignment, weight, slant */
  function lookCSS(o) {
    if (!o) return '';
    var s = '';
    if (o.z) s += 'font-size:' + Math.max(0.8, Math.min(1.8, +o.z || 1)) + 'em;';
    if (o.a === 'c') s += 'text-align:center;text-align-last:center;text-indent:0;';
    else if (o.a === 'e') s += 'text-align:end;text-align-last:end;text-indent:0;';
    if (o.b) s += 'font-weight:700;';
    if (o.i) s += 'font-style:italic;';
    if (P.book !== false) {
      if (o.f != null) s += 'font-family:' + (o.f ? '&quot;bk ' + esc(o.f) + '&quot;,' : '') + 'var(--font),serif;';
      if (o.c) s += 'color:' + inkOn(o.c) + ';';
    }
    return s;
  }
  /* a book's fonts, under names of their own so none of them takes the place of one of Jalees's */
  function bookFonts(look) {
    if (!look || !look.fonts) return;
    look.fonts.forEach(function (f) {
      var id = f.f + '|' + f.w + '|' + f.s;
      if (bookFonts[id] || !(/^wirdapp:\/\/app\/epub\//.test(f.u) || (/^http/.test(location.protocol) && String(f.u).indexOf(location.origin + '/') === 0))) return;
      bookFonts[id] = true;
      var st = document.createElement('style');
      st.textContent = '@font-face{font-family:' + JSON.stringify('bk ' + f.f) + ';src:url(' + JSON.stringify(f.u) + ');font-weight:' + String(f.w).replace(/[^\w ]/g, '') + ';font-style:' + String(f.s).replace(/[^\w ]/g, '') + ';font-display:swap}';
      document.head.appendChild(st);
    });
  }
  /* a colour of the book's on this page: its hue kept, lighter or darker until it is read easily (they are titles: three to one) */
  function rgbOf(c) { var h = /^#([0-9a-f]{6})/i.exec(String(c || '').trim()); return h ? [0, 2, 4].map(function (i) { return parseInt(h[1].substr(i, 2), 16) / 255; }) : null; }
  function lum(a) { var l = a.map(function (v) { return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }); return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2]; }
  function inkOn(c) {
    var bg = rgbOf(getComputedStyle(root).getPropertyValue('--bg')), a = rgbOf(c);
    if (!bg || !a) return c;
    var L = lum(bg), to = L < 0.4 ? 1 : 0;
    for (var i = 0; i < 20; i++) {
      var l = lum(a);
      if ((Math.max(l, L) + 0.05) / (Math.min(l, L) + 0.05) >= 3) break;
      a = a.map(function (v) { return v + (to - v) * 0.12; });
    }
    return '#' + a.map(function (v) { return ('0' + Math.round(v * 255).toString(16)).slice(-2); }).join('');
  }
  function makeSec(ch) {
    /* an EPUB section brings its footnotes as a last paragraph «￼notes:{json}» (Epub.swift): they are not text to read */
    var lastP = ch.paras.length ? ch.paras[ch.paras.length - 1] : '';
    if (typeof lastP === 'string' && lastP.indexOf('￼notes:') === 0) {
      try { ch.notes = JSON.parse(lastP.slice(7)); } catch (e) { ch.notes = ch.notes || {}; }
      ch.paras = ch.paras.slice(0, -1);
    }
    /* the chapter's pictures ride there too (sources.js); the app has turned their addresses into its own (ch.pics) */
    if (typeof lastP === 'string' && lastP.indexOf('\uFFFCpics:') === 0) ch.paras = ch.paras.slice(0, -1);
    /* 2.5.1: an EPUB section's own look (sizes, alignment, weight as the book sets them), riding with its notes */
    if (ch.notes && typeof ch.notes._look === 'string') {
      try { ch.look = JSON.parse(ch.notes._look); } catch (e) { ch.look = null; }
      delete ch.notes._look;
    }
    /* speech, thoughts and names marked one way (speech.js); a book keeps its own */
    if (!ch.asWritten) ch.asWritten = ch.paras;
    ch.paras = P.talk && !ch.look && window.Speech ? window.Speech.unify(ch.asWritten) : ch.asWritten;
    var el = document.createElement('section');
    bookFonts(P.book !== false ? ch.look : null);
    el.className = 'chap'; el.setAttribute('data-id', ch.id); el.innerHTML = secHTML(ch);
    /* the book's own font for its text (Apple Books' «original»): the fallback stays the reader's */
    if (P.book !== false && ch.look && ch.look.f) {
      var its = JSON.stringify('bk ' + ch.look.f), r0 = getComputedStyle(root);
      ['--font', '--latin', '--head'].forEach(function (v) { el.style.setProperty(v, its + ',' + r0.getPropertyValue(v).trim()); });
      el.classList.add('bkf');
    }
    var sec = { id: ch.id, ch: ch, el: el, paras: Array.prototype.slice.call(el.querySelectorAll('.body p')), text: ch.paras.slice(), notes: ch.notes || {}, fnBase: [] };
    for (var fi = 0, fc = 0; fi < sec.text.length; fi++) { sec.fnBase.push(fc); fc += (String(sec.text[fi]).match(//g) || []).length; }
    if (ch.marks) marks[ch.id] = fitAll(sec, ch.marks);
    paintSec(sec);
    return sec;
  }

  /* ---------- where the reader is ---------- */
  function secAt(y) {
    for (var i = 0; i < secs.length; i++) { var r = secs[i].el.getBoundingClientRect(); if (r.bottom > y) return secs[i]; }
    return secs[secs.length - 1];
  }
  function where() {
    if (!secs.length) return null;
    if (paged()) {
      var sec0 = secs[0], x = window.innerWidth / 2, best = 0;
      for (var q = 0; q < sec0.paras.length; q++) { var rr = sec0.paras[q].getBoundingClientRect(); if (rr.right > 0 && rr.left < window.innerWidth) { best = q; break; } }
      return { id: sec0.id, p: best, o: 0 };
    }
    var y = anchorY(), sec = secAt(y), ps = sec.paras;
    if (!ps.length) return { id: sec.id, p: 0, o: 0 };
    /* past a chapter's last paragraph (its footer, which shows the next chapter's name) is the next chapter's top:
       at the top of chapter 34 the reader is in 34, not at the end of 33 (that made a swipe forward land on the same
       chapter, a swipe back skip one, and the place saved be the end of the chapter before) */
    var lastR = ps[ps.length - 1].getBoundingClientRect(), k = secs.indexOf(sec);
    if (y > lastR.bottom && k >= 0 && k + 1 < secs.length) return { id: secs[k + 1].id, p: 0, o: 0 };
    var lo = 0, hi = ps.length - 1;
    while (lo < hi) { var mid = (lo + hi) >> 1; if (ps[mid].getBoundingClientRect().bottom > y) hi = mid; else lo = mid + 1; }
    var r = ps[lo].getBoundingClientRect(), o = r.height > 0 ? (y - r.top) / r.height : 0;
    return { id: sec.id, p: lo, o: Math.max(0, Math.min(1, +o.toFixed(4))) };
  }
  function secById(id) { for (var i = 0; i < secs.length; i++) if (secs[i].id === id) return secs[i]; return null; }
  function goTo(pos) {
    var sec = pos && pos.id != null ? secById(pos.id) : secs[0];
    if (!sec) sec = secs[0];
    if (!sec) return;
    if (paged()) {
      var tgt = pos && pos.end ? sec.el.querySelector('footer.end') : (pos && pos.p ? sec.paras[Math.min(sec.paras.length - 1, pos.p)] : null);
      pageTo(tgt ? pageOf(tgt) : 0, true);
      return;
    }
    if (pos && pos.end) { var f = sec.el.querySelector('footer.end'); window.scrollTo(0, Math.max(0, window.scrollY + f.getBoundingClientRect().bottom - window.innerHeight + 30)); return; }
    if (!pos || (!pos.p && !pos.o)) {
      if (secs[0] === sec) { window.scrollTo(0, 0); return; }
      var hd = sec.el.querySelector('header.ch, .ch-gap') || sec.el;
      window.scrollTo(0, Math.max(0, window.scrollY + hd.getBoundingClientRect().top - safeTop() - 18));
      return;
    }
    var el = sec.paras[Math.max(0, Math.min(sec.paras.length - 1, pos.p | 0))];
    if (!el) return;
    var r = el.getBoundingClientRect();
    window.scrollTo(0, Math.max(0, window.scrollY + r.top + r.height * (pos.o || 0) - anchorY()));
  }

  /* ---------- pages (slide and fade) ---------- */
  /* the book's direction: an Arabic book turns its pages to the left (scrollX goes negative), an English one to the
     right (scrollX goes positive), whatever the app's own language is */
  function pageW() { return window.innerWidth; }
  function pageCount() { return Math.max(1, Math.round(page.scrollWidth / pageW())); }
  function curPage() { return Math.round(Math.abs(window.scrollX) / pageW()); }
  /* the page holding the start of a box (a rect in viewport coordinates) */
  function pageOfRect(r) {
    var x = rtl ? Math.abs(window.scrollX) + (pageW() - r.right) : window.scrollX + r.left;
    return Math.max(0, Math.floor(x / pageW()));
  }
  function pageOf(el) { return pageOfRect(el.getBoundingClientRect()); }
  function pageTo(i, instant) {
    var n = pageCount(); i = Math.max(0, Math.min(n - 1, i));
    var x = (rtl ? -i : i) * pageW();
    if (P.anim === 'curl') { window.scrollTo(x, 0); setTimeout(function () { report(true); guideRefresh(); }, 30); return; }
    if (P.anim === 'fade' && !instant) {
      page.style.transition = 'opacity .16s ease'; page.style.opacity = '0';
      setTimeout(function () { window.scrollTo(x, 0); page.style.opacity = '1'; report(true); guideRefresh(); }, 160);
    } else window.scrollTo({ left: x, top: 0, behavior: instant || P.anim === 'fade' ? 'auto' : 'smooth' });
    setTimeout(function () { report(true); guideRefresh(); }, 60);
  }

  var held = null;   /* the last place reported */
  function report(force, still) {
    if (!secs.length) return;
    var w = where(); if (!w) return;
    held = w;
    var m;
    if (paged()) {
      var n = pageCount(), i = curPage();
      m = { t: 'pos', id: w.id, p: w.p, o: 0, frac: n > 1 ? i / (n - 1) : 1, left: n - 1 - i, end: i >= n - 1, top: i === 0, page: i, pages: n };
    } else {
      var vh = window.innerHeight, sec = secById(w.id), r = sec.el.getBoundingClientRect();
      var below = r.bottom - vh, above = -r.top;
      m = { t: 'pos', id: w.id, p: w.p, o: w.o, frac: +Math.max(0, Math.min(1, above / Math.max(1, r.height - vh))).toFixed(4),
            left: Math.max(0, Math.ceil((below - 4) / vh)), end: below <= 40, top: above <= 2 };
      /* continuous: ask for the next chapter well before the end, and say when one is far behind */
      if (P.mode === 'continuous') {
        var last = secs[secs.length - 1], lr = last.el.getBoundingClientRect();
        if (lr.bottom - vh < vh * 1.5 && last.ch.next && !needing[last.id]) { needing[last.id] = 1; post({ t: 'need', dir: 'next', id: last.id }); }
        var first = secs[0];
        if (still && wentUp && first.el.getBoundingClientRect().top > -vh && first.ch.prev && !needing['p' + first.id] && window.scrollY < vh * 0.8) { needing['p' + first.id] = 1; wentUp = false; post({ t: 'need', dir: 'prev', id: first.id }); }
      }
    }
    var k = m.id + '|' + m.left + '|' + m.end + '|' + m.top + '|' + (m.page || 0);
    if (!force && k === lastSent) return;
    lastSent = k; post(m);
  }
  window.addEventListener('scroll', function () {
    var y = window.scrollY; if (y < lastY - 2) wentUp = true; lastY = y;
    if (!raf) raf = requestAnimationFrame(function () { raf = 0; report(false); });
    clearTimeout(idle); idle = setTimeout(function () { report(true, true); guideRefresh(); }, 200);
  }, { passive: true });

  /* a book reads in the direction of its language: by the letters of its first paragraphs unless P.dir says 'rtl' or 'ltr' */
  function bookDir(ch) {
    if (P.dir === 'rtl') return true;
    if (P.dir === 'ltr') return false;
    if (!ch) return rtl;
    var a = 0, l = 0, ps = ch.paras || [];
    for (var i = 0; i < ps.length && i < 80; i++) {
      var t = String(ps[i] || ''); if (t.indexOf('￼img:') === 0) continue;
      t = t.slice(0, 400);
      a += (t.match(/[؀-ۿݐ-ݿ]/g) || []).length; l += (t.match(/[A-Za-z]/g) || []).length;
    }
    if (!a && !l) return rtl;
    return a >= l;
  }
  function applyDir(r) {
    rtl = !!r;
    root.setAttribute('dir', rtl ? 'rtl' : 'ltr'); root.setAttribute('lang', rtl ? 'ar' : 'en');
    root.classList.toggle('ltr', !rtl);
    post({ t: 'dir', rtl: rtl });   // the page turns, taps and swipes outside follow it
  }

  function keepPlace(fn) { var w = secs.length ? where() : null; fn(); if (w) { goTo(w); report(true); } }

  var JR = window.JR = {};
  JR.lang = function (d) { TR = d || {}; };
  /* a picture that does not come leaves no hole */
  JR.picGone = function (im) { var f = im && im.closest('figure.pic'); if (f) keepPlace(function () { f.remove(); }); };

  /* p: colours, fonts and sizes (see ReaderTheme.css) plus mode, anim, kashida, hideHead, comments */
  JR.setPrefs = function (p) {
    keepPlace(function () {
      var map = { bg: '--bg', fg: '--fg', soft: '--soft', line: '--line', tint: '--tint', font: '--font', head: '--head', latin: '--latin',
                  weight: '--weight', lh: '--lh', align: '--align' };
      Object.keys(map).forEach(function (k) { if (p[k] != null) root.style.setProperty(map[k], String(p[k])); });
      if (p.size != null) root.style.setProperty('--size', p.size + 'px');
      if (p.ls != null) root.style.setProperty('--ls', p.ls + 'em');
      if (p.ws != null) root.style.setProperty('--ws', p.ws + 'em');
      if (p.side != null) root.style.setProperty('--side', p.side + 'px');
      if (p.top != null) root.style.setProperty('--top', p.top + 'px');
      if (p.bottom != null) root.style.setProperty('--bottom', p.bottom + 'px');
      if (p.cols != null) root.style.setProperty('--cols', String(p.cols));
      if (p.dir != null && p.dir !== P.dir) { P.dir = p.dir; applyDir(bookDir(secs.length ? secs[0].ch : null)); }
      var rebuild = false, curId = secs.length > 1 ? where().id : null;   // read before the mode changes
      ['mode', 'anim', 'kashida', 'hideHead', 'comments', 'talk', 'book'].forEach(function (k) { if (p[k] != null && p[k] !== P[k]) { P[k] = p[k]; rebuild = true; } });
      /* a book with fonts or colours of its own is drawn again on another page colour or beside another font */
      var other = (p.bg != null && p.bg !== P.bg) || (p.font != null && p.font !== P.font);
      if (p.bg != null) P.bg = p.bg; if (p.font != null) P.font = p.font;
      if (other && secs.some(function (s) { return s.ch.look && (s.ch.look.f || Object.keys(s.ch.look.p || {}).some(function (i) { return s.ch.look.p[i].c; }) || (s.ch.look.t || {}).c); })) rebuild = true;
      root.classList.toggle('paged', paged());
      root.classList.toggle('kashida', !!P.kashida);
      if (p.sysBox != null) root.classList.toggle('nosys', !p.sysBox);
      if (rebuild && secs.length) {
        var keep = secs.map(function (s) { return s.ch; }), first = keep[0];
        /* highlights made since the chapter came in must survive the rebuild */
        keep.forEach(function (c) { if (marks[c.id]) c.marks = marks[c.id]; });
        if (P.mode !== 'continuous') keep = [curId != null ? (secById(curId) || secs[0]).ch : first];
        page.innerHTML = ''; secs = []; needing = {};
        keep.forEach(function (ch) { var s = makeSec(ch); secs.push(s); page.appendChild(s.el); });
      }
    });
    guideRefresh(true);   // the columns may have changed (rotation, mode)
  };
  JR.setSize = function (px) { keepPlace(function () { root.style.setProperty('--size', px + 'px'); }); if (guide) guideFollow(); };

  /* ch: {id,label,title,paras[],words,minutes,next,prev,removed,comments,marks}   pos: {p,o} | {end:true} | null */
  JR.load = function (ch, pos) {
    lastSent = ''; needing = {}; wentUp = false;
    page.innerHTML = ''; secs = []; marks = {};
    applyDir(bookDir(ch));
    var sec = makeSec(ch); secs.push(sec); page.appendChild(sec.el);
    var target = pos ? Object.assign({ id: ch.id }, pos) : null;
    goTo(target);
    var done = function () { goTo(target); if (target && target.q) JR.find(target.q, ch.id, target.p, target.k); report(true); guideRefresh(true); post({ t: 'loaded', id: ch.id }); };
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(function () { requestAnimationFrame(done); });
    else requestAnimationFrame(done);
  };
  /* the lines of a chapter already on the page (a copy kept before Jalees knew them: they arrive a moment later):
     the words being read stay where they are */
  JR.breaks = function (id, list) {
    var s = secById(id); if (!s) return 0;
    s.ch.breaks = list || [];
    var on = linesOf(s.ch), n = 0;
    keepPlace(function () {
      s.el.querySelectorAll('.body > div.scene').forEach(function (d) { d.remove(); });
      Object.keys(on).forEach(function (i) { var p = s.paras[i]; if (p) { p.insertAdjacentHTML('beforebegin', LINE); n++; } });
    });
    guideRefresh(true);
    return n;
  };
  /* continuous reading: the next chapter joins the page below, the previous one above (the view stays put) */
  JR.append = function (ch) {
    if (secById(ch.id)) return;
    var last = secs[secs.length - 1];
    if (last) { var f = last.el.querySelector('footer.end'); if (f && !f.querySelector('.joint')) f.insertAdjacentHTML('beforeend', '<div class="joint"><span>' + esc(ch.label) + '</span></div>'); }
    var s = makeSec(ch); secs.push(s); page.appendChild(s.el);
    while (secs.length > 6) {
      var old = secs.shift(), h = old.el.getBoundingClientRect().height; old.el.remove(); window.scrollBy(0, -h);
      delete marks[old.id]; delete needing['p' + old.id]; post({ t: 'drop', id: old.id });
    }
    if (secs[0]) delete needing['p' + secs[0].id];
    report(true);
  };
  JR.prepend = function (ch) {
    if (secById(ch.id)) return;
    var s = makeSec(ch), before = document.documentElement.scrollHeight;
    var f = s.el.querySelector('footer.end'); if (f) f.insertAdjacentHTML('beforeend', '<div class="joint"><span>' + esc(secs[0] ? secs[0].ch.label : '') + '</span></div>');
    secs.unshift(s); page.insertBefore(s.el, page.firstChild);
    window.scrollBy(0, document.documentElement.scrollHeight - before);
    /* far below the reader: let go of the last chapters (they can be asked for again) */
    while (secs.length > 6) {
      var tail = secs.pop(); tail.el.remove(); delete marks[tail.id]; delete needing[tail.id]; post({ t: 'drop', id: tail.id });
    }
    report(true);
  };

  JR.took = function (id, w) { var s = secById(id), t = s && s.el.querySelector('.took'); if (t) { s.ch.took = w; t.textContent = w; } };
  /* state: 'loading' | 'error' */
  JR.state = function (state, title, detail) {
    secs = []; marks = {};
    page.innerHTML = '<div class="state">' + (state === 'loading' ? '<div class="spin"></div>' : '') +
      (title ? '<b>' + esc(title) + '</b>' : '') + (detail ? '<div>' + esc(detail) + '</div>' : '') +
      (state === 'error' ? '<button class="go" data-act="retry" style="max-width:260px"><span class="v">' + T('حاول مرة ثانية') + '</span></button>' : '') + '</div>';
    window.scrollTo(0, 0);
  };
  JR.where = function () { return where(); };
  JR.here = function () { var w = where(); lastY = window.scrollY; return w ? { id: w.id } : null; };
  /* a chapter already on the page: at its start, or at pos ({p, o}: where the reader stopped in it) */
  JR.toChapter = function (id, pos) {
    if (paged()) return 0;
    var s = secById(id); if (!s) return 0;
    goTo(pos && (pos.p || pos.o) ? { id: id, p: pos.p, o: pos.o } : { id: id }); lastY = window.scrollY; wentUp = false; report(true); guideRefresh();
    return 1;
  };
  JR.goTo = function (pos) { goTo(pos); report(true); guideRefresh(); };
  JR.scrollBy = function (screens) { if (paged()) { pageTo(curPage() + (screens > 0 ? 1 : -1)); return; } window.scrollBy({ top: window.innerHeight * screens * 0.9, behavior: 'smooth' }); };
  JR.turn = function (dir, instant) { if (!paged()) return 0; var i = curPage(), n = pageCount(); if ((dir > 0 && i >= n - 1) || (dir < 0 && i <= 0)) return 0; pageTo(i + dir, !!instant); return 1; };
  JR.chapters = function () { return secs.map(function (s) { return s.id; }); };
  /* list: [{id, name, alias}] — names (and aliases) are matched as whole words, with common Arabic prefixes */
  JR.setNames = function (list, on, style) {
    ['tint', 'underline', 'bold', 'glow'].forEach(function (k) { root.classList.toggle('nm-' + k, (style || 'tint') === k); });
    names = (on ? list || [] : []).map(function (c) { return { id: c.id, keys: [c.name, c.alias].filter(function (k) { return k && k.trim().length > 1; }).map(function (k) { return k.trim(); }) }; }).filter(function (n) { return n.keys.length; });
    var keys = []; names.forEach(function (n) { keys = keys.concat(n.keys); });
    keys.sort(function (a, b) { return b.length - a.length; });
    var escRe = function (k) { return k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); };
    /* any letter may be followed by kashida when letter spacing is on */
    var stretchy = function (k) { return k.split('').map(escRe).join('ـ*'); };
    nameRe = keys.length ? new RegExp('(^|[^' + WL + '])((?:[وفبلك]ـ*)?)(' + keys.map(stretchy).join('|') + ')(?=$|[^' + WL + '])', 'g') : null;
    secs.forEach(function (s) { paintSec(s); });
    return 1;
  };

  /* ---------- highlights ---------- */
  JR.setMarks = function (ch, list) { var s = secById(ch); marks[ch] = s ? fitAll(s, list) : list || []; if (s) { keepPlace(function () { paintSec(s); }); } };
  JR.putMark = function (m) { var l = marks[m.ch] || (marks[m.ch] = []), i = l.findIndex(function (x) { return x.id === m.id; }); if (i >= 0) l[i] = m; else l.push(m); var s = secById(m.ch); if (s) { var pe = m.pe == null ? m.p : m.pe; for (var p = m.p; p <= pe; p++) paintPara(s, p); } };
  JR.dropMark = function (ch, id) { var l = marks[ch] || []; var m = l.find(function (x) { return x.id === id; }); marks[ch] = l.filter(function (x) { return x.id !== id; }); var s = secById(ch); if (s && m) { var pe = m.pe == null ? m.p : m.pe; for (var p = m.p; p <= pe; p++) paintPara(s, p); } };

  /* the zero-width joiners nameIn put around a name (not the book's text): {head: first char of a name, tail: last char
     before a name} */
  function zj(t) {
    var v = t.nodeValue || '', p = t.parentNode, nx = t.nextSibling;
    var isJ = function (e) { return e && e.nodeType === 1 && e.classList.contains('nm') && e.hasAttribute('data-j'); };
    return { head: v.charAt(0) === '‍' && isJ(p) && p.firstChild === t, tail: v.charAt(v.length - 1) === '‍' && isJ(nx) };
  }
  /* the characters of a text node up to off, as offsets count them: no tatweel, no joiner of Jalees's */
  function lenTo(t, off) {
    var v = t.nodeValue || '', z = zj(t), a = z.head ? 1 : 0, b = z.tail ? v.length - 1 : v.length;
    return plain(v.slice(a, Math.max(a, Math.min(off, b)))).length;
  }
  function elLen(n) {
    if (n.nodeType === 3) return lenTo(n, n.nodeValue.length);
    var c = 0, w = document.createTreeWalker(n, NodeFilter.SHOW_TEXT, null), t;
    while ((t = w.nextNode())) c += lenTo(t, t.nodeValue.length);
    return c;
  }
  /* offset of (node, off) inside a paragraph, in characters without tatweel */
  function offsetIn(pEl, node, off) {
    var n = 0, w = document.createTreeWalker(pEl, NodeFilter.SHOW_TEXT, null), t;
    while ((t = w.nextNode())) {
      if (t === node) return n + lenTo(t, off);
      n += lenTo(t, t.nodeValue.length);
    }
    if (node === pEl || pEl.contains(node)) {
      /* the boundary is an element: count the text before its off-th child */
      var count = 0, kids = node.childNodes;
      for (var i = 0; i < off && i < kids.length; i++) count += elLen(kids[i]);
      var before = 0, w2 = document.createTreeWalker(pEl, NodeFilter.SHOW_TEXT, null), t2;
      while ((t2 = w2.nextNode())) { if (node.contains(t2)) break; before += lenTo(t2, t2.nodeValue.length); }
      return before + count;
    }
    return n;
  }
  function paraOf(node) { var el = node.nodeType === 1 ? node : node.parentElement; return el && el.closest ? el.closest('.body p') : null; }
  /* the selected text as a highlight-to-be: {ch, chLabel, p, s, pe, e, text, rect} */
  /* asIs: the selected words only (to copy, look up, share), not widened to a highlight under them */
  JR.selection = function (asIs) {
    var sel = window.getSelection(); if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
    var r = sel.getRangeAt(0), a = paraOf(r.startContainer), b = paraOf(r.endContainer);
    if (!a) return null; if (!b) b = a;
    var secEl = a.closest('section.chap'), sec = secEl && secById(+secEl.getAttribute('data-id'));
    if (!sec) return null;
    if (!secEl.contains(b)) b = sec.paras[sec.paras.length - 1];
    var p = +a.getAttribute('data-i'), pe = +b.getAttribute('data-i');
    var s = offsetIn(a, r.startContainer, r.startOffset), e = offsetIn(b, r.endContainer, r.endOffset);
    var ta = plain(sec.text[p]), tb = plain(sec.text[pe]);
    /* whole words, but only the ones the selection is inside: an end that iOS puts at the start of the next word
       (after the space) or a start just after the previous one must not take that word in */
    while (s < ta.length && /\s/.test(ta[s])) s++;
    if (s < ta.length && isWordChar(ta[s])) while (s > 0 && isWordChar(ta[s - 1])) s--;
    while (e > 0 && /\s/.test(tb[e - 1])) e--;
    if (e > 0 && isWordChar(tb[e - 1])) while (e < tb.length && isWordChar(tb[e])) e++;
    var rc = r.getBoundingClientRect();
    var out = { ch: sec.id, chLabel: sec.ch.label, p: p, s: s, pe: pe, e: e, rect: { x: rc.left, y: rc.top, w: rc.width, h: rc.height } };
    /* an existing highlight under the selection grows to cover both, and any other one it touches goes */
    var over = asIs ? [] : (marks[sec.id] || []).filter(function (m) { return before(m.p, m.s, out.pe, out.e) && before(out.p, out.s, m.pe == null ? m.p : m.pe, m.e); });
    if (over.length) {
      var m0 = over[0];
      over.forEach(function (m) {
        var mpe = m.pe == null ? m.p : m.pe;
        if (before(m.p, m.s, out.p, out.s)) { out.p = m.p; out.s = m.s; }
        if (before(out.pe, out.e, mpe, m.e)) { out.pe = mpe; out.e = m.e; }
      });
      out.merge = m0.id;
      out.drop = over.slice(1).map(function (m) { return m.id; });
    }
    out.text = textOf(sec, out.p, out.s, out.pe, out.e);
    return out;
  };
  function isWordChar(c) { return !!c && /[\u0610-\u061A\u0620-\u0669\u066E-\u06D3\u06D5-\u06DC\u06DF-\u06E8\u06EA-\u06FF\u0750-\u077FA-Za-z0-9_]/.test(c); }
  /* (p1,s1) comes strictly before (p2,s2) */
  function before(p1, s1, p2, s2) { return p1 < p2 || (p1 === p2 && s1 < s2); }
  function textOf(sec, p, s, pe, e) {
    var parts = [];
    for (var i = p; i <= pe; i++) { var t = plain(sec.text[i]); parts.push(t.slice(i === p ? s : 0, i === pe ? e : t.length)); }
    return parts.join('\n').replace(//g, '').trim();   // footnote markers are not part of the quoted words
  }
  /* the selected words as they are, for copying, looking up, translating, sharing: the book's own text in the chapter
     (whole words, without the footnote markers or the joiners Jalees adds), the page's text elsewhere (a comment) */
  JR.selWords = function () {
    var o = JR.selection(true);
    if (o) return o;
    var s = window.getSelection(); if (!s || s.isCollapsed || !s.rangeCount) return null;
    var rc = s.getRangeAt(0).getBoundingClientRect();
    return { text: s.toString().replace(/‍/g, '').trim(), rect: { x: rc.left, y: rc.top, w: rc.width, h: rc.height } };
  };
  JR.clearSelection = function () { var s = window.getSelection(); if (s) s.removeAllRanges(); return 1; };
  /* the sentence around a selection, for a word's example */
  JR.sentence = function () {
    var sel = window.getSelection(); if (!sel || !sel.rangeCount) return '';
    var p = paraOf(sel.getRangeAt(0).startContainer); if (!p) return '';
    var t = plain(p.textContent).replace(/‍/g, ''), w = plain(sel.toString()).replace(/‍/g, '').trim(), i = t.indexOf(w); if (i < 0) return t.slice(0, 240);
    return sentenceAt(t, i, i + w.length);
  };
  /* the sentence that holds t[i..j]: between two stops, without the closing sign of the speech before it («” قال العجوز…»)
     and with its own */
  function sentenceAt(t, i, j) {
    var a = Math.max(t.lastIndexOf('.', i - 1), t.lastIndexOf('؟', i - 1), t.lastIndexOf('!', i - 1), t.lastIndexOf('\n', i - 1)) + 1;
    var b = Math.min.apply(null, ['.', '؟', '!', '\n'].map(function (c) { var k = t.indexOf(c, j); return k < 0 ? t.length : k + 1; }));
    while (a < i && /[\s”»’)\]]/.test(t.charAt(a))) a++;
    var pairs = { '”': '“', '»': '«', '’': '‘' };
    while (pairs[t.charAt(b)] && t.slice(a, b).lastIndexOf(pairs[t.charAt(b)]) > t.slice(a, b).lastIndexOf(t.charAt(b))) b++;
    return t.slice(a, b).trim().slice(0, 300);
  }
  JR.markRect = function (id) { var el = document.querySelector('mark[data-m="' + id + '"]'); if (!el) return null; var r = el.getBoundingClientRect(); return { x: r.left, y: r.top, w: r.width, h: r.height }; };

  /* ---------- comments at the end of a chapter ---------- */
  function cmHTML(list) {
    return list.map(function (c) {
      return '<div class="cm' + (c.spoiler ? ' spoil' : '') + '"><div class="cm-h"><b>' + esc(c.who || T('قارئ')) + '</b><small>' + esc(c.when || '') + '</small></div>' +
        '<p>' + esc(c.text).replace(/\n/g, '<br>') + '</p>' +
        (c.replies && c.replies.length ? '<div class="cm-r">' + c.replies.map(function (r) { return '<div class="cm"><div class="cm-h"><b>' + esc(r.who || T('قارئ')) + '</b>' + (r.to ? '<small class="to">' + esc(T('ردًا على {}', r.to)) + '</small>' : '') + '<small>' + esc(r.when || '') + '</small></div><p>' + esc(r.text).replace(/\n/g, '<br>') + '</p></div>'; }).join('') + '</div>' : '') + '</div>';
    }).join('');
  }
  function cmTail(box, ch, total) {
    var shown = box.querySelectorAll(':scope > .cm').length;
    return (total > shown ? '<button class="go cm more" data-act="moreComments" data-id="' + ch + '"><span class="v">' + T('تعليقات أقدم ({})', num(total - shown)) + '</span></button>' : '') +
      '<button class="go cm site" data-act="commentsSite" data-id="' + ch + '"><span class="v">' + T('افتحها في الموقع بأسماء أصحابها') + '</span></button>';
  }
  JR.comments = function (ch, list, total) {
    var box = document.querySelector('[data-cms="' + ch + '"]'); if (!box) return;
    if (list == null) { box.innerHTML = '<div class="cm-wait"><span class="spin sm"></span>' + T('أجيب التعليقات') + '</div>'; return; }
    if (!list.length) { box.innerHTML = '<p class="cm-none">' + T('ما فيه تعليقات على هالفصل.') + '</p>'; return; }
    box.innerHTML = cmHTML(list);
    box.insertAdjacentHTML('beforeend', cmTail(box, ch, total));
  };
  JR.moreComments = function (ch, list, total) {
    var box = document.querySelector('[data-cms="' + ch + '"]'); if (!box) return;
    var y = window.scrollY;
    box.querySelectorAll(':scope > button, :scope > .cm-wait').forEach(function (b) { b.remove(); });
    if (list && list.length) box.insertAdjacentHTML('beforeend', cmHTML(list));
    box.insertAdjacentHTML('beforeend', cmTail(box, ch, list && list.length ? total : 0));
    window.scrollTo(0, y);
  };

  /* ---------- find in chapter ---------- */
  /* letters as the search compares them, one for one: no marks, tatweel or joiners, one alef, one ya, ه for ة, و for ؤ,
     small letters, plain quotes, 747 for ٧٤٧. TextSearch.fold in Swift is the same: both count the same places */
  var FOLD = { 'أ': 'ا', 'إ': 'ا', 'آ': 'ا', 'ٱ': 'ا', 'ى': 'ي', 'ئ': 'ي', 'ة': 'ه', 'ؤ': 'و', '\u2018': "'", '\u2019': "'", '\u201C': '"', '\u201D': '"', '\u00A0': ' ' };
  function fold1(c) {
    if (/[\u064B-\u065F\u0670\u0640\u200C\u200D\uFE0E]/.test(c)) return '';
    if (c >= '\u0660' && c <= '\u0669') return String.fromCharCode(c.charCodeAt(0) - 0x0660 + 48);
    return FOLD[c] || (c >= 'A' && c <= 'Z' ? c.toLowerCase() : c);
  }
  function fold(s) { return Array.prototype.map.call(String(s || ''), fold1).join(''); }
  /* the places of q in a paragraph, marked (also over a name or a highlight, which split its text); in reading order */
  function markFound(el, q) {
    var w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT, null), t, nodes = [], at = [], s = '';
    while ((t = w.nextNode())) {
      for (var i = 0; i < t.nodeValue.length; i++) { var c = fold1(t.nodeValue[i]); if (c) { s += c; at.push([nodes.length, i]); } }
      nodes.push(t);
    }
    var hits = [], k = s.indexOf(q);
    while (k >= 0) { hits.push([at[k], at[k + q.length - 1]]); k = s.indexOf(q, k + q.length); }
    /* the last first: what is before it in the same piece of text keeps its place */
    return hits.reverse().map(function (h) {
      var first = null;
      for (var n = h[1][0]; n >= h[0][0]; n--) {
        var node = nodes[n], v = node.nodeValue, a = n === h[0][0] ? h[0][1] : 0, b = n === h[1][0] ? h[1][1] + 1 : v.length;
        while (b < v.length && !fold1(v[b])) b++;
        if (b <= a) continue;
        var mid = a ? node.splitText(a) : node; if (b < v.length) mid.splitText(b - a);
        var m = document.createElement('mark'); m.className = 'fd'; mid.replaceWith(m); m.appendChild(mid);
        first = m;
      }
      return first;
    }).reverse();
  }
  function clearFound() {
    var l = document.querySelectorAll('mark.fd'); if (!l.length) return;
    l.forEach(function (m) { m.replaceWith.apply(m, Array.prototype.slice.call(m.childNodes)); });
    secs.forEach(function (s) { s.el.normalize(); });
  }
  /* the k-th place of q in paragraph p of a chapter, brought to the middle of the page; the chapter's others are marked too */
  JR.find = function (q, id, p, k) {
    clearFound();
    q = fold(q).trim(); var sec = secById(id) || secs[0]; if (!q || !sec) return 0;
    var n = 0, on = null, last = null;
    sec.paras.forEach(function (el, i) {
      if (/(^| )(pic|scene|void)( |$)/.test(el.className)) return;
      var got = markFound(el, q); n += got.length;
      if (!got.length) return;
      last = got[got.length - 1];
      if (i === p || (!on && i > p)) on = got[i === p ? Math.min(k || 0, got.length - 1) : 0];
    });
    on = on || last;
    if (on) {
      on.classList.add('on');
      var r = on.getBoundingClientRect();
      if (paged()) pageTo(pageOfRect(r), true);
      else { window.scrollTo(0, Math.max(0, window.scrollY + r.top - window.innerHeight * 0.4)); report(true); }
    }
    return n;
  };

  /* ---------- line guide ---------- */
  /* The band sits exactly on a line of text; while dragging it follows the finger. In one column it spans the screen.
     Where the text runs in several columns (a landscape chapter, two pages side by side) the guide belongs to ONE of
     them: the band covers that column only, snaps to its lines, and the grip sits at the column's outer edge.
     Dragging the grip along the lines moves it on, past a column's last line into the next column (reading order
     follows the book's direction), and sideways onto another column moves it there. */

  /* the columns the text is in, in reading order: {n, cols:[{x0,x1,left}]} (left: the column is on the screen's left half) */
  function guideGeo() {
    var W = window.innerWidth, n = 1, vis = [], cs = getComputedStyle(page), k;
    if (paged()) {
      var cw = parseFloat(cs.columnWidth);
      n = cw > 0 ? Math.max(1, Math.round(W / cw)) : 1;
      for (k = 0; k < n; k++) vis.push({ x0: k * W / n, x1: (k + 1) * W / n });
    } else {
      n = parseInt(cs.columnCount, 10) || 1;
      if (n > 1) {
        var r = page.getBoundingClientRect(), pl = parseFloat(cs.paddingLeft) || 0, pr = parseFloat(cs.paddingRight) || 0;
        var gap = parseFloat(cs.columnGap); if (!(gap >= 0)) gap = parseFloat(cs.fontSize) || 22;
        var w = (r.width - pl - pr - (n - 1) * gap) / n;
        for (k = 0; k < n; k++) vis.push({ x0: r.left + pl + k * (w + gap), x1: r.left + pl + k * (w + gap) + w });
      }
    }
    if (n < 2) return { n: 1, cols: [{ x0: 0, x1: W, left: true }] };
    for (k = 0; k < n; k++) vis[k].left = k < n / 2;
    return { n: n, cols: rtl ? vis.reverse() : vis };
  }
  function colAtX(g, x) {
    var best = 0, d = 1e9;
    for (var i = 0; i < g.n; i++) { var m = Math.abs(x - (g.cols[i].x0 + g.cols[i].x1) / 2); if (m < d) { d = m; best = i; } }
    return best;
  }
  /* the text's line height (from a paragraph, where it is set) */
  function lineH() {
    var p = document.querySelector('#page .body p:not(.pic)');
    var v = parseFloat(getComputedStyle(p || document.body).lineHeight);
    return v > 0 ? v : 30;
  }
  /* the lines of text in column ci (all of the document when `all`, else those on the screen): [top] sorted, one per
     line (the middle of each line's text boxes, less half a line) */
  function colLines(g, ci, all) {
    var lh = lineH(), vh = window.innerHeight, c = g.cols[ci], rg = document.createRange(), cys = [];
    for (var i = 0; i < secs.length; i++) for (var j = 0; j < secs[i].paras.length; j++) {
      var p = secs[i].paras[j], pr = p.getBoundingClientRect();
      if (!pr.height || pr.right < c.x0 || pr.left > c.x1) continue;
      if (!all && (pr.bottom < -lh || pr.top > vh + lh)) continue;
      var w = document.createTreeWalker(p, NodeFilter.SHOW_TEXT, null), t;
      while ((t = w.nextNode())) {
        rg.selectNodeContents(t);
        var rs = rg.getClientRects();
        for (var q = 0; q < rs.length; q++) {
          var rc = rs[q];
          if (rc.width < 1 || rc.height < 1) continue;
          if (colAtX(g, (rc.left + rc.right) / 2) !== ci) continue;
          if (!all && (rc.bottom < -lh || rc.top > vh + lh)) continue;
          cys.push((rc.top + rc.bottom) / 2);
        }
      }
    }
    cys.sort(function (a, b) { return a - b; });
    var out = [];
    for (var m = 0; m < cys.length; m++) {
      if (out.length && cys[m] - out[out.length - 1].cy < lh * 0.45) continue;
      out.push({ cy: cys[m], top: cys[m] - lh / 2 });
    }
    return out.map(function (o) { return o.top; });
  }
  /* the line of column ci nearest to screen height y (a line's top and height), or y itself where there is no line */
  function nearLine(g, ci, y) {
    var lh = lineH(), tops = colLines(g, ci, false), best = null, d = 1e9;
    for (var i = 0; i < tops.length; i++) { var m = Math.abs(tops[i] - y); if (m < d) { d = m; best = tops[i]; } }
    return d <= lh * 1.2 && best != null ? { top: best, h: lh } : { top: y, h: lh };
  }
  /* the line box under screen height y: its top and height, from the paragraph there (one column) */
  function lineAtOne(y) {
    var lh = lineH();
    for (var i = 0; i < secs.length; i++) for (var j = 0; j < secs[i].paras.length; j++) {
      var r = secs[i].paras[j].getBoundingClientRect();
      if (r.bottom >= y && r.top <= y + lh) {
        var n = Math.max(0, Math.round((y - r.top) / lh));
        return { top: r.top + n * lh, h: lh };
      }
    }
    return { top: y, h: lh };
  }
  function lineAt(y) {
    var g = guideGeo();
    return g.n < 2 ? lineAtOne(y) : nearLine(g, Math.min(guide ? guide.col || 0 : 0, g.n - 1), y);
  }
  function guideFollow(free) {
    if (!guide) return;
    var g = guideGeo(), el = guide.el, W = window.innerWidth;
    if (g.n < 2) {
      el.classList.remove('mc');
      var L = lineAtOne(guide.y), top = free ? guide.y : L.top, h = L.h * guide.lines;
      el.style.setProperty('--y', (top - 2) + 'px');
      el.style.setProperty('--h', (h + 4) + 'px');
      return;
    }
    var ci = Math.min(guide.col || 0, g.n - 1), c = g.cols[ci];
    guide.col = ci;
    var L2 = nearLine(g, ci, guide.y), top2 = free ? guide.y : L2.top, h2 = L2.h * guide.lines;
    el.classList.add('mc');
    el.style.setProperty('--y', (top2 - 2) + 'px');
    el.style.setProperty('--h', (h2 + 4) + 'px');
    el.style.setProperty('--x0', c.x0 + 'px');
    el.style.setProperty('--x1', c.x1 + 'px');
    /* the grip at the column's outer edge: left of a left column, right of a right one (beside the text, not on it) */
    el.style.setProperty('--gx', (c.left ? Math.max(2, c.x0 - 32) : Math.min(W - 32, c.x1 + 2)) + 'px');
  }
  /* put the guide in place again after the text moved or reflowed (page turn, rotation, size): only where it matters,
     as the one-column scrolling guide has always stayed where it was */
  function guideRefresh(force) {
    if (!guide) return;
    if (force || paged() || guideGeo().n > 1) guideFollow();
  }
  /* is there more of the column below the screen (above it)? Only scrolling text has any */
  function moreBelow() { if (paged()) return false; var cs = getComputedStyle(page); return page.getBoundingClientRect().bottom - (parseFloat(cs.paddingBottom) || 0) > window.innerHeight + 2; }
  function moreAbove() { return !paged() && window.scrollY > 2; }
  /* move into column ci at its first (or last) line; scrolling text is scrolled to show that line. Returns the new
     screen height of the band, or null if the column has no lines to go to */
  function guideEnter(g, ci, first) {
    var lh = lineH(), vh = window.innerHeight, tops = colLines(g, ci, !paged());
    if (!tops.length) return null;
    var t = first ? tops[0] : tops[tops.length - 1];
    if (!paged() && (t < anchorY() || t > vh - 80)) {
      var dest = first ? anchorY() + 20 : vh - 110, y0 = window.scrollY;
      window.scrollTo(0, Math.max(0, y0 + t - dest));
      t -= window.scrollY - y0;
    }
    guide.col = ci;
    return Math.max(20, Math.min(vh - 60, t));
  }
  JR.lineGuide = function (o) {
    var el = document.getElementById('guide');
    if (!o || !o.on) { if (el) el.remove(); guide = null; return 0; }
    if (!el) { el = document.createElement('div'); el.id = 'guide'; el.innerHTML = '<div class="g-band"></div><div class="g-grip" aria-label="' + T('حرّك دليل السطر') + '"><i></i><i></i></div>'; document.body.appendChild(el); }
    guide = { y: guide ? guide.y : window.innerHeight * 0.42, col: guide ? guide.col : 0, lines: o.lines || 1, dim: o.dim == null ? 0.72 : o.dim, el: el };
    el.style.setProperty('--dim', String(guide.dim));
    guideFollow();
    var grip = el.querySelector('.g-grip');
    if (!grip._drag) {
      grip._drag = 1; var startY = 0, startG = 0;
      grip.addEventListener('touchstart', function (e) { startY = e.touches[0].clientY; startG = guide.y; el.classList.add('moving'); }, { passive: true });
      grip.addEventListener('touchmove', function (e) {
        e.preventDefault();
        var tc = e.touches[0], vh = window.innerHeight, g = guideGeo();
        if (g.n < 2) { guide.y = Math.max(20, Math.min(vh - 60, startG + tc.clientY - startY)); guideFollow(true); return; }
        /* sideways onto another column: the guide goes there, at the same height */
        var cc = colAtX(g, tc.clientX);
        if (cc !== guide.col) { guide.col = cc; guide.y = Math.max(20, Math.min(vh - 60, startG + tc.clientY - startY)); guideFollow(true); return; }
        var raw = startG + tc.clientY - startY, lh = lineH(), tops = colLines(g, guide.col, false), moved = null, to = guide.col;
        if (tops.length) {
          /* past a column's last line (first line): on into the next (previous) column of the book */
          if (raw > tops[tops.length - 1] + lh * 1.3 && !moreBelow() && guide.col + 1 < g.n) { to = guide.col + 1; moved = guideEnter(g, to, true); }
          else if (raw < tops[0] - lh * 0.6 && !moreAbove() && guide.col > 0) { to = guide.col - 1; moved = guideEnter(g, to, false); }
        }
        if (moved != null) { guide.y = moved; startY = tc.clientY; startG = moved; guideFollow(); return; }
        guide.y = Math.max(20, Math.min(vh - 60, raw)); guideFollow(true);
      }, { passive: false });
      var end = function () { el.classList.remove('moving'); guide.y = lineAt(guide.y).top; guideFollow(); };
      grip.addEventListener('touchend', end, { passive: true });
      grip.addEventListener('touchcancel', end, { passive: true });
    }
    return 1;
  };

  /* ---------- auto scroll ---------- */
  /* ---------- reading aloud: the sentence being read, marked and kept in view ---------- */
  /* plain offsets (without tatweel, which the page may add for letter spacing) to a range in the paragraph */
  function rangeAt(el, s, e) {
    var w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT), n, count = 0, r = document.createRange(), started = false;
    while ((n = w.nextNode())) {
      var t = n.nodeValue, z = zj(n);
      for (var i = 0; i < t.length; i++) {
        if (t[i] === 'ـ' || (z.head && i === 0) || (z.tail && i === t.length - 1)) continue;
        if (!started && count === s) { r.setStart(n, i); started = true; }
        count++;
        if (started && count >= e) { r.setEnd(n, i + 1); return r; }
      }
    }
    if (started) { r.setEnd(el, el.childNodes.length); return r; }
    return null;
  }
  /* WebKit can leave a removed highlight painted: the paragraph that had it is drawn again */
  var ttsEl = null;
  function ttsUnmark() {
    if (window.CSS && CSS.highlights) CSS.highlights.delete('tts');
    if (ttsEl) {
      var was = ttsEl; ttsEl = null;
      was.classList.add('tts-rp');
      requestAnimationFrame(function () { requestAnimationFrame(function () { was.classList.remove('tts-rp'); }); });
    }
    var old = document.querySelectorAll('.tts-p'); for (var i = 0; i < old.length; i++) old[i].classList.remove('tts-p');
  }
  JR.ttsMark = function (id, p, s, e) {
    var sec = secById(id); if (!sec) return 0;
    var el = sec.paras[p]; if (!el) return 0;
    ttsUnmark();
    ttsEl = el;
    var r = null; try { r = rangeAt(el, s, e); } catch (x) { r = null; }
    if (r && window.CSS && CSS.highlights && window.Highlight) CSS.highlights.set('tts', new Highlight(r));
    else el.classList.add('tts-p');
    var rc = (r || el).getBoundingClientRect();
    if (paged()) {
      var pg = pageOfRect(rc);
      if (pg !== curPage()) pageTo(pg);
    } else if (rc.top < anchorY() + 24 || rc.bottom > window.innerHeight - 170) {
      window.scrollBy({ top: rc.top - window.innerHeight * 0.32, behavior: 'smooth' });
    }
    return 1;
  };
  JR.ttsClear = function () { ttsUnmark(); return 1; };

  /* a picture that arrives small (an icon, an ornament) is marked so it keeps its size; the CSS already caps big ones to the page */
  document.addEventListener('load', function (e) {
    var im = e.target;
    if (im && im.tagName === 'IMG' && im.parentNode && im.parentNode.classList && im.parentNode.classList.contains('pic')) {
      if (im.naturalWidth && im.naturalWidth <= 64 && im.naturalHeight <= 64) im.parentNode.classList.add('ic');
      /* a chapter's picture coming in above what is read pushed the text down: the page stays on the same words */
      var f = im.parentNode;
      if (f.tagName === 'FIGURE') {
        var r = f.getBoundingClientRect(), grew = r.height - 40;
        if (paged()) { if (held) goTo(held); } else if (grew > 0 && r.top + 40 < 0) window.scrollBy(0, grew);
      }
    }
  }, true);

  JR.autoScroll = function (pxPerSec) {
    if (auto) { cancelAnimationFrame(auto.raf); auto = null; }
    if (!pxPerSec || paged()) return 0;
    var last = performance.now(), acc = 0;
    auto = { raf: 0 };
    var step = function (t) { if (!auto) return; acc += (t - last) * pxPerSec / 1000; last = t; if (acc >= 1) { window.scrollBy(0, Math.floor(acc)); acc -= Math.floor(acc); } auto.raf = requestAnimationFrame(step); };
    auto.raf = requestAnimationFrame(step);
    return 1;
  };

  /* ---------- footnotes in a small window (EPUB) ---------- */
  var fnPop = null;
  function fnClose() { if (fnPop) { if (fnPop.parentNode) fnPop.parentNode.removeChild(fnPop); fnPop = null; } }
  function fnOpen(a) {
    var secEl = a.closest('section.chap'), sec = secEl && secById(+secEl.getAttribute('data-id'));
    var text = sec && sec.notes && sec.notes[a.getAttribute('data-fn')];
    if (!text) return;
    var pop = document.createElement('div'); pop.id = 'fnpop'; pop._a = a;
    var body = document.createElement('div'); body.className = 'fb'; body.setAttribute('dir', 'auto'); body.textContent = text;
    pop.appendChild(body); pop.style.visibility = 'hidden';
    document.body.appendChild(pop); fnPop = pop;
    var W = window.innerWidth, H = window.innerHeight, r = a.getBoundingClientRect(), w = Math.min(W - 24, 340);
    pop.style.width = w + 'px';
    var h = pop.offsetHeight, left = Math.max(12, Math.min(W - w - 12, r.left + r.width / 2 - w / 2)), top = r.bottom + 8;
    if (top + h > H - 12) top = Math.max(safeTop() + 8, r.top - 8 - h);
    pop.style.left = left + 'px'; pop.style.top = top + 'px'; pop.style.visibility = '';
  }
  /* capture phase: a tap on a reference opens its note, a tap anywhere else only closes it; neither reaches the
     handler below, so the controls do not toggle and nothing is selected */
  document.addEventListener('click', function (e) {
    var t = e.target, a = t && t.closest ? t.closest('a.fn') : null;
    if (a) {
      e.preventDefault(); e.stopPropagation();
      var same = fnPop && fnPop._a === a; fnClose();
      if (!same) fnOpen(a);
      return;
    }
    if (fnPop) {
      e.stopPropagation();
      if (!(t && t.closest && t.closest('#fnpop'))) { e.preventDefault(); fnClose(); }
    }
  }, true);
  window.addEventListener('scroll', fnClose, { passive: true });
  window.addEventListener('resize', fnClose);
  document.addEventListener('touchmove', function (e) { if (fnPop && !(e.target && e.target.closest && e.target.closest('#fnpop'))) fnClose(); }, { passive: true });

  /* ---------- taps ---------- */
  document.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('[data-act]') : null;
    if (b) {
      e.preventDefault();
      if (b.getAttribute('data-act') === 'moreComments') { if (b.disabled) return; b.disabled = true; b.innerHTML = '<span class="v"><span class="spin sm"></span> ' + T('أجيب الأقدم') + '</span>'; }
      post({ t: 'act', a: b.getAttribute('data-act'), id: +(b.getAttribute('data-id') || 0) });
      return;
    }
    var s = window.getSelection && window.getSelection();
    if (s && !s.isCollapsed) return;
    clearFound();   // a tap anywhere: the search's marks have done their work
    var nm = e.target.closest ? e.target.closest('.nm') : null;
    if (nm && !(window.getSelection() && !window.getSelection().isCollapsed)) { var nr = nm.getBoundingClientRect(); post({ t: 'nameTap', id: nm.getAttribute('data-c'), rect: { x: nr.left, y: nr.top, w: nr.width, h: nr.height } }); return; }
    var im = e.target.closest ? e.target.closest('.pic img') : null;
    if (im) { post({ t: 'img', src: im.getAttribute('src') }); return; }
    var mk = e.target.closest ? e.target.closest('mark.hl, .nt') : null;
    if (mk) {
      var id = mk.getAttribute('data-m'), sec = mk.closest('section.chap'), r = mk.getBoundingClientRect();
      post({ t: 'markTap', id: id, ch: sec ? +sec.getAttribute('data-id') : 0, rect: { x: r.left, y: r.top, w: r.width, h: r.height } });
      return;
    }
    var tp = paraOf(e.target), tsec = tp && tp.closest('section.chap');
    post({ t: 'tap', x: +(e.clientX / window.innerWidth).toFixed(3), y: +(e.clientY / window.innerHeight).toFixed(3),
           pid: tsec ? +tsec.getAttribute('data-id') : null, pp: tp ? +tp.getAttribute('data-i') : null });
  });
  /* the selection (2.6.2): Jalees's own bar shows over it, so the page says where the words are once the handles
     rest; while they are dragged (or the page scrolls) the bar steps aside ({t:'selMove'}) */
  var selTimer = 0, selShown = false;
  function selSoon(wait) {
    clearTimeout(selTimer);
    selTimer = setTimeout(function () {
      var s = window.getSelection(); if (!selOn || !s || s.isCollapsed || !s.rangeCount) return;
      var r = s.getRangeAt(0), rc = r.getBoundingClientRect();
      selShown = true;
      post({ t: 'sel', on: true, book: !!paraOf(r.startContainer), rect: { x: rc.left, y: rc.top, w: rc.width, h: rc.height } });
    }, wait);
  }
  function selAside() { if (selShown) { selShown = false; post({ t: 'selMove' }); } }
  document.addEventListener('selectionchange', function () {
    var s = window.getSelection && window.getSelection(), on = !!(s && !s.isCollapsed);
    if (!on) { clearTimeout(selTimer); selShown = false; if (selOn) { selOn = false; post({ t: 'sel', on: false }); } return; }
    if (!selOn) { selOn = true; post({ t: 'sel', on: true }); } else selAside();
    selSoon(280);
  });
  window.addEventListener('scroll', function () { if (selOn) { selAside(); selSoon(350); } }, { passive: true });
  window.addEventListener('resize', function () {
    report(true);
    if (selOn) { selAside(); selSoon(350); }
    if (guide) { guide.y = Math.min(guide.y, window.innerHeight - 60); guideRefresh(true); setTimeout(function () { guideRefresh(true); }, 250); }
  });

  /* local preview in a desktop browser: reader.html?dev=<json file> */
  var dev = /[?&]dev=([^&]+)/.exec(location.search);
  if (dev) {
    window.__jrDev = function (o) { if (o.t === 'pos') document.title = 'ch' + o.id + ' p' + o.p + ' · left ' + o.left + (o.pages ? ' · page ' + o.page + '/' + o.pages : ''); else console.log('JR', JSON.stringify(o)); };
    fetch(decodeURIComponent(dev[1])).then(function (r) { return r.json(); }).then(function (ch) { JR.load(ch, null); });
  }
  post({ t: 'ready' });
})();
