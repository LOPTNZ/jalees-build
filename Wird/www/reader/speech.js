/* One way of marking what is said (2.7), on the chapters as their sites write them. His rule (2026-12-23): speech in “ ”,
   thoughts in « », a marked name (a technique, a book, a title) in ‘ ’. Every translator has a way of his own, and amateurs
   open with one sign and close with another («"أهلًا'»).

   Each sign becomes one sign, never more or fewer letters: highlights, places and the voice are kept by letter, so the
   text's length must not change. What is not sure is left as it was written. Speech.unify(paras) → the same paragraphs. */
(function (root) {
  'use strict';
  var AR = /[\u0600-\u06FF]/, DOUBLE = '"“”„‟«»', ONE = "'‘’‚‛`´";
  var WJ = '\u2060';   /* an invisible letter, where two signs became one */
  /* who is thinking, in the words around */
  var THINK = /(فك[ّ]?ر|يفكر|تفكر|تساءل|يتساءل|تتساءل|حد[ّ]?ث نفسه|حدثت نفسها|قال في نفسه|قالت في نفسها|في نفسه|في نفسها|لنفسه|لنفسها|في سره|في سرها|في قلبه|في قلبها|داخلي[ًا]*|خطر (له|لها|بباله|ببالها)|داخله|داخلها|في داخل|في ذهنه|في ذهنها|في عقله|في باله|أفكار)/;
  /* a word that a name comes after */
  var NAMES = /(تقنية|التقنية|مهارة|المهارة|كتاب|الكتاب|رواية|لقب|اللقب|لقبه|لقبها|اسم|الاسم|اسمه|اسمها|باسم|يدعى|تدعى|يُدعى|تُدعى|المدعو|يسمى|تسمى|يُسمى|تُسمى|المسمى|المسماة|سمي|سميت|المعروف|المعروفة|المعروفة بـ|طائفة|عشيرة|قبيلة|منظمة|سيف|فن|أسلوب|تعويذة|تشكيل|حبة|حبوب|إكسير|مدينة|جبل|قصر|وادي|نظام|رتبة|عالم|مجال|كلمة|الكلمة|عبارة|مصطلح|كنز|سلاح|قدرة|تعبير|ما يسمى|ب)$/;
  var END = /[.!؟?…]\s*$/;

  function words(s) { return s.trim().split(/\s+/).filter(Boolean).length; }
  /* the pairs of a sign in a line: [open, close] places */
  function pairs(s, open, close) {
    var out = [], a = -1;
    for (var i = 0; i < s.length; i++) {
      var c = s.charAt(i);
      if (a < 0 && open.indexOf(c) >= 0) a = i;
      else if (a >= 0 && close.indexOf(c) >= 0) { out.push([a, i]); a = -1; }
    }
    return out;
  }
  function put(s, i, c) { return s.slice(0, i) + c + s.slice(i + 1); }
  /* whether a sign at i opens: nothing, a space or an opening sign before it, a letter after it */
  function opens(s, i) {
    var b = s.charAt(i - 1), a = s.charAt(i + 1);
    var before = !b || /[\s(\[{:،؛,\-–—“«‘]/.test(b), after = !!a && !/[\s.،؛,!؟?…)\]}:]/.test(a);
    return before && (after || !!a && /[.…]/.test(a) || !b);
  }

  /* how this chapter marks its speech: 'd' with " or “ ”, 'g' with « », 's' with ' ' */
  function habit(paras) {
    var d = 0, g = 0, s = 0, sw = 0;
    paras.forEach(function (p) {
      if (!AR.test(p)) return;
      d += Math.floor((p.match(/["“”„‟]/g) || []).length / 2);
      g += pairs(p, '«', '»').length;
      pairs(p, "'‘", "'’").forEach(function (x) { var n = words(p.slice(x[0] + 1, x[1])); if (n) { s++; sw += n; } });
    });
    if (g >= 2 && g > d * 3) return 'g';
    if (!d && !g && s >= 3 && sw / s >= 3) return 's';
    return 'd';
  }

  function line(p, how) {
    if (!p || p.indexOf('\uFFFC') === 0 || (!AR.test(p) && /[A-Za-z]/.test(p))) return p;
    var s = p, i, x;
    /* the curly single signs written the wrong way round («؟‘ تساءل. ’لا»): each by where it stands */
    s = s.replace(/[‘’]/g, function (c, at) {
      var b = s.charAt(at - 1), a = s.charAt(at + 1), gapB = !b || /[\s(\[:،“«]/.test(b), gapA = !a || /[\s.،؛:!؟?…)\]”»]/.test(a);
      return gapB && !gapA ? '‘' : (gapA && !gapB ? '’' : c);
    });
    /* two single signs for one («''…''»): a thought, as the ones who write so mean it */
    s = s.replace(/(^|[^'‘’])(['‘’]{2})([^'‘’]+)(['‘’]{2})(?!['‘’])/g, function (all, b, o, t) { return b + '«' + WJ + t + WJ + '»'; });
    if (how === 'g') s = s.replace(/[“”„‟"]/g, '"').replace(/[«]/g, '“').replace(/[»]/g, '”');
    if (how === 's') pairs(s, "'‘", "'’").forEach(function (y) { if (words(s.slice(y[0] + 1, y[1])) >= 2 || END.test(s.slice(y[0] + 1, y[1]))) { s = put(s, y[0], '“'); s = put(s, y[1], '”'); } });
    /* the double signs, each by where it stands (many sites have them the wrong way round) */
    var n = 0, seen = 0;
    for (i = 0; i < s.length; i++) if (/["“”„‟]/.test(s.charAt(i))) n++;
    var open = false;
    for (i = 0; i < s.length; i++) {
      if (!/["“”„‟]/.test(s.charAt(i))) continue;
      seen++;
      var o = n % 2 === 0 ? !open : opens(s, i);
      s = put(s, i, o ? '“' : '”'); open = o;
    }
    /* opened with one sign and closed with another: the single one at the far edge is the missing half */
    if (n % 2) {
      x = s.match(/“[^“”]*?(['‘’`])\s*[.!؟?…،]*\s*$/);
      if (x) { i = s.lastIndexOf(x[1]); s = put(s, i, '”'); }
      else { x = s.match(/^(\s*)['‘’`][^“”]*”/); if (x) s = put(s, x[1].length, '“'); }
    }
    /* what is left in single signs: a sentence is a thought, a few words are a name */
    pairs(s, "'‘", "'’").forEach(function (y) {
      /* (the thinking is said in its own sentence: just before it, or right after) */
      var t = s.slice(y[0] + 1, y[1]), out = s.slice(0, y[0]).split(/[.!؟»”]/).pop() + ' ' + s.slice(y[1] + 1).split(/[.!؟«“]/)[0].slice(0, 24);
      if (!t.trim() || !AR.test(t) || !(y[0] === 0 || /[\s(:،«“]/.test(s.charAt(y[0] - 1)))) return;
      var thought = END.test(t) || words(t) >= 5 || (THINK.test(out) && words(t) >= 2);
      s = put(s, y[0], thought ? '«' : '‘'); s = put(s, y[1], thought ? '»' : '’');
    });
    /* a name in the signs of thoughts or of speech («تقنية "سيف القمر"»): only where the word before says it is one */
    [['«', '»'], ['“', '”']].forEach(function (q) {
      pairs(s, q[0], q[1]).forEach(function (y) {
        var t = s.slice(y[0] + 1, y[1]), before = s.slice(0, y[0]).replace(/[\s:]+$/, '');
        if (/:\s*$/.test(s.slice(0, y[0])) || END.test(t) || /،/.test(t) || words(t) > 4 || t.indexOf(WJ) >= 0 || !NAMES.test(before)) return;
        s = put(s, y[0], '‘'); s = put(s, y[1], '’');
      });
    });
    return s;
  }

  function unify(paras) {
    var how = habit(paras);
    return paras.map(function (p) { var s = line(String(p), how); return s.length === String(p).length ? s : p; });
  }
  root.Speech = { unify: unify, line: line, habit: habit };
  if (typeof module !== 'undefined' && module.exports) module.exports = root.Speech;
})(typeof globalThis !== 'undefined' ? globalThis : this);
