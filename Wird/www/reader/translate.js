/* Jalees's own translation (2.7): a chapter into Arabic, or an Arabic one proofread.
   One file for the phone (JavaScriptCore) and the server (node): the prompts, the steps and the checks are the same in
   both; each only carries a question to Gemini and brings its answer back. No page, no network, no clock in here: a job
   is a plain object that can be written to disk between any two questions and go on after a restart.

     var s = JT.start(job), q;
     while ((q = JT.ask(s))) JT.answer(s, <Gemini's answer to q as text, or null>);
     JT.result(s)  →  { title, paras, terms, note, left }

   job: { mode: 'quick' | 'slow' | 'proof', style: 'plain' | 'rich' | 'high', marks: 'guil' | 'quote' | 'dash' | '',
          title, paras, novel: { title, summary }, terms: [{ s, t, k, g }], before: [last lines of the chapter before, in
          Arabic], notes: [what happened in the last chapters] }
   quick: one careful pass (a chapter or a paragraph asked for by hand). slow: translated, then compared with the original,
   then proofread as Arabic alone (a whole novel, on the server). proof: an Arabic text put right.
   A paragraph stays a paragraph: result.paras has the job's own length and order, so highlights, places and the lines
   between scenes stay where they are. */
(function (root) {
  'use strict';
  var AR = /[\u0600-\u06FF]/, CJK = /[\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF]/;
  var KINDS = ['person', 'place', 'power', 'org', 'item', 'title', 'other'];

  /* a paragraph there is nothing to translate in: a picture, an empty one, a row of signs, a bare number */
  function mute(p) { return !p || p.indexOf('\uFFFC') === 0 || !/[A-Za-z\u00C0-\u024F\u0400-\u04FF\u0600-\u06FF\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF]/.test(p); }
  function tidy(s) { return String(s == null ? '' : s).replace(/[\u200B\u200E\u200F\u202A-\u202E\u2066-\u2069\uFEFF]/g, '').replace(/\u0640+/g, '').replace(/[ \t\u00A0]+/g, ' ').replace(/ +([،؛؟.!:»])/g, '$1').trim(); }
  function digits(s) { return String(s).replace(/[\u0660-\u0669]/g, function (c) { return String(c.charCodeAt(0) - 0x660); }); }

  /* ---------- what is asked ---------- */
  var STYLE = {
    plain: 'أسلوبك سهل مباشر: جمل قصيرة واضحة ومفردات قريبة، بلا زخرفة.',
    /* his own words for it (2026-12-23): eloquence is the meaning whole, in fewer words and finer ones; never longer, never ornate */
    rich: 'أسلوبك بليغ، والبلاغة هنا هي الإيجاز: المعنى كاملًا بأقل الكلمات وأجملها، يُفهم من أول قراءة. إن أغنت كلمة عن ثلاث فاكتب الكلمة («حدّق» لا «نظر نظرة طويلة»، «همس» لا «قال بصوت منخفض»)، واحذف ما يُفهم بدونه: ضمير ظاهر، أو «كان» و«قد» لا حاجة إليهما، أو صفة تكرر معنى فعلها. اختر المفردة الأجمل ما دام القارئ اليوم يعرفها، ودع الغريب والمهجور والسجع والتزويق. لا تطوّل جملة لتبدو أدبية: إن ترددت بين عبارتين فالأقصر الأوضح.'
  };
  var MARKS = {
    guil: 'الكلام المنطوق بين «»، والأفكار التي في نفس الشخصية بين ‘’.',
    /* his rule (2026-12-23): speech in quotation marks, thoughts in the Arabic brackets, a marked name in single quotes */
    quote: 'الكلام المنطوق بين “”، والأفكار التي في نفس الشخصية بين «»، والاسم الذي يُعلَّم عليه في السرد (تقنية أو كتاب أو كنز أو لقب) بين ‘’.',
    dash: 'الكلام المنطوق يبدأ بشرطة طويلة ومسافة (– ) في أول السطر، والأفكار التي في نفس الشخصية بين ‘’.',
    '': 'أبقِ علامات الحوار كما هي في الأصل.'
  };
  function rules(j) {
    return [
      STYLE[j.style] || STYLE.rich,
      'اكتب جملًا عربية لا ظلال ترجمة فيها: قدّم الفعل حين يحسن، ونوّع الروابط، ولا تكرر الضمائر. تجنب «قام بـ» و«تم» و«بشكل كذا» و«من قِبل» والتعابير المنقولة حرفيًا؛ هات ما يقوله العربي في الموقف نفسه.',
      MARKS[j.marks] || MARKS[''],
      'الأسماء والمصطلحات كما في القاموس حرفيًا، في كل مرة. راعِ جنس كل شخصية في الضمائر والأفعال.',
      'رسائل النظام بين [ ] تبقى بين قوسيها وبأسلوبها المختصر. الأرقام تُكتب 123.',
      'آلهة القصص «إله» أو «حاكم» بحسب السياق، ولا يُكتب لفظ الجلالة إلا حيث يقصده المتكلم حقًا؛ و«Oh my god» ونحوها «يا إلهي».',
      'املأ الهمزات والتاء المربوطة والألف المقصورة على وجهها الصحيح، ولا تشكّل إلا ما يلتبس.'
    ];
  }
  function list(a) { return a.map(function (x, i) { return (i + 1) + '. ' + x; }).join('\n'); }
  var SYS = {
    tr: function (j) {
      return 'أنت مترجم أدبي محترف، تنقل الروايات إلى عربية فصحى حديثة يقرؤها القارئ كأنها كُتبت بها أول مرة.\n' + list([
        'انقل المعنى والنبرة كاملين: لا تحذف جملة، ولا تلخص، ولا تشرح، ولا تعلّق.'
      ].concat(rules(j), [
        'كل عنصر له رقم i: أعد لكل رقم ترجمته وحده بالرقم نفسه. لا تدمج عنصرين ولا تقسم عنصرًا.',
        'اسم أو مصطلح ليس في القاموس: اكتبه كما يُنطق في لغته (Xiao شياو، Qi تشي، Zhang تشانغ) أو ترجم معناه إن كان له معنى (Heavenly Sword Sect طائفة السيف السماوي)، وأضفه إلى terms: s الأصل، t العربية، k نوعه (' + KINDS.join('، ') + ')، g جنسه m أو f للأشخاص. لا تضف الكلمات العادية.',
        'note: جملة أو جملتان بالعربية عما حدث في هذا المقطع، لمن سيترجم ما بعده.'
      ]));
    },
    review: function (j) {
      return 'أنت مراجع ترجمة أدبية دقيق. أمامك الأصل (s) وترجمته (t). قارن كل عنصر بأصله وابحث عن: معنى خاطئ أو ناقص أو زائد، ضمير أو جنس خاطئ، اسم أو مصطلح يخالف القاموس، رقم تغيّر، جملة حرفية أو ركيكة. ما كُتب في w ملاحظة آلية تحقق منها.\n' + list(rules(j).concat([
        'أعد العناصر التي تستحق التصحيح فقط، كل عنصر كاملًا بعد تصحيحه، برقمه i. العنصر السليم لا تُعده. إن كان كل شيء سليمًا أعد قائمة فارغة.'
      ]));
    },
    proof: function (j) {
      return 'أنت مدقق لغوي عربي ومحرر أدبي. أمامك فصل من رواية، كثيرًا ما كتبه مترجم هاوٍ. صحّح: الإملاء (الهمزات، ة/ه، ى/ي، ض/ظ)، والنحو والإعراب، والتذكير والتأنيث، والكلمات الملتصقة أو المقطوعة، وعلامات الترقيم، وعلامات حوار تُفتح بشيء وتُقفل بغيره، والجمل الركيكة.\n' + list(rules(j).concat([
        'هذا تدقيق لا إعادة كتابة: لا تغيّر حدثًا ولا معنى ولا اسمًا ولا ترتيب الجمل، ولا تحذف ولا تضف. الجملة السليمة اتركها كما هي ولو كنت تكتبها بغير ذلك.',
        'ميّز الحوار من الفكرة من السرد بحسب السياق، لا بحسب العلامة التي وضعها المترجم.',
        'أعد العناصر التي تغيّرت فقط، كل عنصر كاملًا بعد تصحيحه، برقمه i. إن كان كل شيء سليمًا أعد قائمة فارغة.'
      ]));
    }
  };
  var ITEM = { type: 'OBJECT', properties: { i: { type: 'INTEGER' }, t: { type: 'STRING' } }, required: ['i', 't'] };
  var TERM = { type: 'OBJECT', properties: { s: { type: 'STRING' }, t: { type: 'STRING' }, k: { type: 'STRING' }, g: { type: 'STRING' } }, required: ['s', 't', 'k'] };
  function schema(full) {
    var p = { items: { type: 'ARRAY', items: ITEM } };
    if (full) { p.title = { type: 'STRING' }; p.terms = { type: 'ARRAY', items: TERM }; p.note = { type: 'STRING' }; }
    return { type: 'OBJECT', properties: p, required: ['items'] };
  }

  /* ---------- the glossary ---------- */
  function has(text, term) { return !!term && String(text).toLowerCase().indexOf(String(term).toLowerCase()) >= 0; }
  /* only what this passage names (a novel's glossary grows to hundreds) */
  function termsIn(terms, text) { return (terms || []).filter(function (x) { return x && x.t && (has(text, x.s) || has(text, x.t)); }).slice(0, 120); }
  function showTerms(l) { return l.length ? 'القاموس:\n' + l.map(function (x) { return '- ' + (x.s && x.s !== x.t ? x.s + ' = ' : '') + x.t + (x.g === 'm' ? ' (ذكر)' : x.g === 'f' ? ' (أنثى)' : ''); }).join('\n') + '\n\n' : ''; }
  /* a term's words written another way: the letters that writers swap are one, and a joined و ف ب ك ل or لل stays */
  function loose(w) {
    return tidy(w).split('').map(function (c) {
      return (/[اأإآ]/.test(c) ? '[اأإآ]' : /[يىئ]/.test(c) ? '[يىئ]' : /[هة]/.test(c) ? '[هة]' : /[وؤ]/.test(c) ? '[وؤ]' : c === ' ' ? '\\s+' : c.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')) + '[\\u064B-\\u065F]*';
    }).join('');
  }
  /* a term changed in the glossary is changed in what was already translated */
  function swap(paras, from, to) {
    var f = tidy(from), t = tidy(to), n = 0;
    if (!f || !t || f === t) return { paras: paras, changed: 0 };
    var al = /^ال/.test(f), core = al ? f.slice(2) : f;
    var re = new RegExp('(^|[^\\u0621-\\u064A\\u066E-\\u06D3])((?:[وف])?(?:[بك]|ل)?)' + (al ? '(ال|ل)' : '()') + loose(core) + '(?![\\u0621-\\u064A\\u066E-\\u06D3])', 'g');
    var tAl = /^ال/.test(t), tCore = tAl ? t.slice(2) : t;
    var out = paras.map(function (p) {
      return mute(p) ? p : p.replace(re, function (all, a, pre, art) {
        n++;
        /* «للطائفة»: the joined ل takes the article's alef with it */
        var lam = /ل$/.test(pre);
        return a + pre + (tAl ? (lam ? 'ل' : 'ال') : '') + tCore;
      });
    });
    return { paras: out, changed: n };
  }

  /* ---------- checks a machine can make ---------- */
  function numbers(s) { return (digits(s).match(/\d+/g) || []).filter(function (x) { return x.length > 1; }); }
  function faults(src, out, terms) {
    var w = [];
    if (!out) return ['بلا ترجمة'];
    if (CJK.test(out)) w.push('بقيت فيه كلمات بلغتها الأصلية');
    if (!AR.test(src)) {
      var lat = (out.match(/[A-Za-z]{4,}/g) || []).filter(function (x) { return !/^(http|www|HP|MP|EXP|NPC|BOSS|Lv)/i.test(x); });
      if (lat.length) w.push('بقيت فيه كلمات لاتينية: ' + lat.slice(0, 4).join('، '));
    }
    var have = digits(out), lost = numbers(src).filter(function (x) { return have.indexOf(x) < 0; });
    if (lost.length) w.push('أرقام لا تظهر فيه: ' + lost.slice(0, 4).join('، '));
    (terms || []).forEach(function (x) { if (x.s && has(src, x.s) && !new RegExp(loose(x.t.replace(/^ال/, ''))).test(out)) w.push('القاموس يقول: ' + x.s + ' = ' + x.t); });
    var ls = src.length, lo = out.length, min = CJK.test(src) ? 1.1 : 0.42;
    if (ls > 60 && lo < ls * min) w.push('أقصر من أصله كثيرًا، قد يكون ناقصًا');
    return w;
  }
  /* speech marks opened with one sign and closed with another («"أهلًا'»), and the chosen signs everywhere */
  function speech(p, marks) {
    if (!marks || mute(p)) return p;
    var o = marks === 'quote' ? '“' : '«', c = marks === 'quote' ? '”' : '»';
    /* (with “ ” for speech, « » is a thought's: left alone) */
    var s = p.replace(marks === 'quote' ? /[“”„‟"]{1,2}/g : /[“”„‟"«»]{1,2}/g, '\u0001').replace(/\u0001+/g, '\u0001'), n = 0;
    if ((s.match(/\u0001/g) || []).length % 2) {
      /* one of the pair is a single mark at the line's edge */
      var t = s.replace(/^(\s*)['‘’‹›]/, '$1\u0001'); if (t === s) t = s.replace(/['‘’‹›](\s*[.!؟…]*\s*)$/, '\u0001$1');
      if (t === s) return p;   /* a speech that goes on in the next paragraph: left as it was written */
      s = t;
    }
    s = s.replace(/\u0001/g, function () { return n++ % 2 ? c : o; });
    if (marks === 'dash') { var m = s.match(/^\s*«([^«»]*)»\s*$/); if (m) return '– ' + m[1].trim(); }
    return s.replace(/([«“])\s+/g, '$1').replace(/\s+([»”])/g, '$1');
  }

  /* ---------- a job, question by question ---------- */
  function parts(items, limit) {
    var out = [], cur = [], n = 0;
    items.forEach(function (x) { if (cur.length && (n + x.s.length > limit || cur.length >= 60)) { out.push(cur); cur = []; n = 0; } cur.push(x); n += x.s.length; });
    if (cur.length) out.push(cur);
    return out.map(function (p) { return p.map(function (x) { return x.i; }); });
  }
  function start(j) {
    var job = { mode: j.mode === 'slow' || j.mode === 'proof' ? j.mode : 'quick', style: STYLE[j.style] ? j.style : 'rich', marks: MARKS[j.marks] == null ? 'quote' : j.marks,
                title: tidy(j.title), novel: j.novel || {}, before: (j.before || []).slice(-4), notes: (j.notes || []).slice(-5) };
    var src = (j.paras || []).map(String), items = [];
    src.forEach(function (p, i) { if (!mute(p)) items.push({ i: i, s: tidy(p) }); });
    var cjk = items.filter(function (x) { return CJK.test(x.s); }).length > items.length / 2;
    var steps = job.mode === 'proof' ? ['proof'] : job.mode === 'slow' ? ['tr', 'review', 'proof'] : ['tr', 'mend'];
    var s = { v: 1, job: job, src: src, out: src.map(function (p) { return mute(p) ? p : null; }), title: '', note: [], terms: [], known: (j.terms || []).filter(function (x) { return x && x.t; }),
              steps: steps, step: 0, parts: parts(items, cjk ? 1800 : 4200), at: 0, left: null, tries: 0, bad: 0 };
    if (job.mode === 'proof') s.out = src.slice();
    return s;
  }
  function gloss(s) { return s.known.concat(s.terms); }
  function here(s) { return s.left || s.parts[s.at] || []; }

  function ask(s) {
    while (s.step < s.steps.length) {
      var step = s.steps[s.step], ids = here(s), j = s.job;
      if (s.at >= s.parts.length) { s.step++; s.at = 0; s.left = null; s.tries = 0; continue; }
      if (step === 'mend') {
        /* the quick way looks again only at what the checks do not like */
        ids = ids.filter(function (i) { return faults(s.src[i], s.out[i], termsIn(gloss(s), s.src[i])).length; });
        if (!ids.length) { s.at++; continue; }
      }
      var text = ids.map(function (i) { return s.src[i] + ' ' + (s.out[i] || ''); }).join('\n'), g = termsIn(gloss(s), text), u = '';
      if (step === 'tr' && s.at === 0 && !s.left) {
        if (j.novel.title) u += 'الرواية: ' + j.novel.title + '\n';
        if (j.novel.summary) u += 'عنها: ' + tidy(j.novel.summary).slice(0, 600) + '\n';
        if (j.notes.length) u += 'ما حدث قبل هذا الفصل: ' + j.notes.join(' ') + '\n';
      }
      if (step === 'tr') {
        var prev = s.at > 0 ? s.parts[s.at - 1].slice(-3).map(function (i) { return s.out[i]; }).filter(Boolean) : j.before;
        if (prev.length) u += 'آخر ما تُرجم قبله (للسياق فقط):\n' + prev.join('\n') + '\n';
        if (s.at === 0 && j.title) u += 'عنوان الفصل (ترجمه في title): ' + j.title + '\n';
        if (u) u += '\n';
        u += showTerms(g) + 'ترجم:\n' + JSON.stringify(ids.map(function (i) { return { i: i, s: s.src[i] }; }));
        return { step: step, system: SYS.tr(j), user: u, schema: schema(true), temperature: 0.4 };
      }
      if (step === 'proof') {
        u += showTerms(g) + 'دقّق:\n' + JSON.stringify(ids.map(function (i) { return { i: i, t: s.out[i] }; }));
        return { step: step, system: SYS.proof(j), user: u, schema: schema(false), temperature: 0.1 };
      }
      u += showTerms(g) + 'راجع:\n' + JSON.stringify(ids.map(function (i) {
        var w = faults(s.src[i], s.out[i], termsIn(g, s.src[i])), o = { i: i, s: s.src[i], t: s.out[i] || '' };
        if (w.length) o.w = w.join('؛ ');
        return o;
      }));
      return { step: step, system: SYS.review(j), user: u, schema: schema(false), temperature: 0.2 };
    }
    return null;
  }

  function parse(text) {
    var t = String(text || '').replace(/^\s*```(?:json)?/i, '').replace(/```\s*$/, '').trim(), o = null;
    try { o = JSON.parse(t); } catch (e) { var a = t.indexOf('{'), b = t.lastIndexOf('}'); if (a >= 0 && b > a) try { o = JSON.parse(t.slice(a, b + 1)); } catch (e2) { /* not an answer */ } }
    if (Array.isArray(o)) o = { items: o };
    return o && Array.isArray(o.items) ? o : null;
  }
  /* What came back for the last question (null: nothing usable). Returns true when it moved the job on; after three bad
     answers to one question a translation goes on without it (what is missing is asked for at the end), a review or a
     proofreading of that part is skipped: the text is there already. */
  function answer(s, text) {
    var step = s.steps[s.step], o = parse(text), ids = here(s), next = function () { s.at++; s.left = null; s.tries = 0; };
    if (!o) {
      s.bad++;
      if (++s.tries < 3) return false;
      next(); return true;
    }
    var ok = {}; ids.forEach(function (i) { ok[i] = 1; });
    o.items.forEach(function (x) {
      var i = x && Number(x.i), t = tidy(x && x.t);
      if (!x || !ok[i] || !t) return;
      /* a review that shortens a line to nothing, or a proofreading that rewrites it, is not taken */
      if (step !== 'tr' && s.out[i]) {
        var was = s.out[i].length, r = t.length / Math.max(1, was);
        if (was > 40 && (r < (step === 'proof' ? 0.7 : 0.45) || r > (step === 'proof' ? 1.45 : 2.4))) return;
      }
      s.out[i] = t;
    });
    if (step === 'tr') {
      if (o.title && !s.title) s.title = tidy(o.title);
      if (o.note) s.note.push(tidy(o.note).slice(0, 400));
      (Array.isArray(o.terms) ? o.terms : []).forEach(function (x) {
        var a = tidy(x && x.s), b = tidy(x && x.t);
        if (!a || !b || a.length > 60 || b.length > 60 || !AR.test(b) || a === b) return;
        if (gloss(s).some(function (y) { return String(y.s).toLowerCase() === a.toLowerCase(); })) return;
        s.terms.push({ s: a, t: b, k: KINDS.indexOf(x.k) >= 0 ? x.k : 'other', g: x.g === 'm' || x.g === 'f' ? x.g : '' });
      });
      var miss = ids.filter(function (i) { return !s.out[i]; });
      if (miss.length && ++s.tries < 3) { s.left = miss; return true; }
    }
    next();
    return true;
  }
  /* how far it is, 0 to 1 */
  function progress(s) { var n = Math.max(1, s.parts.length); return s.step >= s.steps.length ? 1 : (s.step * n + Math.min(n, s.at)) / (s.steps.length * n); }
  function result(s) {
    var left = [];
    var paras = s.out.map(function (t, i) { if (t == null) { left.push(i); return s.src[i]; } return mute(t) ? t : speech(t, s.job.marks); });
    return { title: s.title || (s.job.mode === 'proof' ? s.job.title : ''), paras: paras, terms: s.terms, note: s.note.join(' '), left: left };
  }

  var JT = { start: start, ask: ask, answer: answer, progress: progress, result: result, swap: swap, speech: speech, faults: faults, mute: mute };
  root.JT = JT;
  if (typeof module !== 'undefined' && module.exports) module.exports = JT;
})(typeof globalThis !== 'undefined' ? globalThis : this);
