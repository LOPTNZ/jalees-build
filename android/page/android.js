/* What the iPhone's web view does for the reading page (reader.html), done here for Android's: the way to the app, two
   fingers that resize the text, a swipe to another chapter, and pages that follow the finger. Loaded before reader.js. */
(function () {
  'use strict';
  var root = document.documentElement, how = 'scroll';
  function post(o) { Jalees.said(JSON.stringify(o)); }
  window.webkit = { messageHandlers: { reader: { postMessage: post } } };
  /* (Chrome keeps the page on its words by itself when something joins above; reader.js does it too: twice is a jump) */
  var st = document.createElement('style');
  st.textContent = 'html{overflow-anchor:none;scrollbar-width:none}::-webkit-scrollbar{display:none}html.paged{overflow:hidden}html.paged,html.paged body{touch-action:none}html.keys:not(.paged) body::after{content:"";position:fixed;z-index:5;left:0;right:0;bottom:0;height:calc(var(--sab,0px) + 8px);background:linear-gradient(transparent,var(--bg) 24%);pointer-events:none}mark,p{-webkit-touch-callout:none}';
  document.head.appendChild(st);
  window.JaleesMoves = function (h) { how = h; };

  function selected() { var s = window.getSelection && window.getSelection(); return !!(s && !s.isCollapsed); }
  function size() { return parseFloat(getComputedStyle(root).getPropertyValue('--size')) || 22; }
  function dist(t) { return Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY); }
  function rtl() { return root.getAttribute('dir') !== 'ltr'; }
  function width() { return window.innerWidth; }
  function pages() { return Math.max(1, Math.round(document.getElementById('page').scrollWidth / width())); }

  var t0 = null, pinch = null, anim = 0;
  function glide(to, from, done) {
    cancelAnimationFrame(anim); var a = performance.now(), ms = 240;
    (function step(t) { var k = Math.min(1, Math.max(0, (t - a) / ms)), e = 1 - Math.pow(1 - k, 3); window.scrollTo(from + (to - from) * e, 0); if (k < 1) anim = requestAnimationFrame(step); else done(); })(a);
  }
  document.addEventListener('touchstart', function (e) {
    if (e.touches.length === 2) { t0 = null; pinch = { d: dist(e.touches), s: size(), at: 0 }; return; }
    if (e.touches.length !== 1 || (e.target.closest && e.target.closest('#guide .g-grip,#fnpop'))) { t0 = null; return; }
    cancelAnimationFrame(anim); var t = e.touches[0];
    t0 = { x: t.clientX, y: t.clientY, at: e.timeStamp, x0: window.scrollX, way: '', lx: t.clientX, lt: e.timeStamp, v: 0 };
  }, { passive: true });
  document.addEventListener('touchmove', function (e) {
    if (pinch && e.touches.length === 2) {
      e.preventDefault(); var s = Math.max(12, Math.min(48, Math.round(pinch.s * dist(e.touches) / pinch.d)));
      if (s !== pinch.at) { pinch.at = s; JR.setSize(s); } return;
    }
    if (!t0 || e.touches.length !== 1) return;
    if (selected()) { t0 = null; return; }
    var t = e.touches[0], dx = t.clientX - t0.x, dy = t.clientY - t0.y;
    if (!t0.way) {
      if (Math.hypot(dx, dy) < 9) return;
      t0.way = Math.abs(dx) > Math.abs(dy) * 1.3 ? 'x' : 'y';
      if (t0.way === 'y' || how === 'slide') post({ t: 'drag' });
    }
    if (e.timeStamp > t0.lt) { t0.v = 0.7 * (t.clientX - t0.lx) / (e.timeStamp - t0.lt) + 0.3 * t0.v; t0.lx = t.clientX; t0.lt = e.timeStamp; }
    if (t0.way === 'x' && how === 'slide') {
      e.preventDefault(); var w = width(), last = (pages() - 1) * w, x = t0.x0 - dx, lo = rtl() ? -last : 0, hi = rtl() ? 0 : last;
      /* past the first page or the last: it follows less and less */
      t0.over = x < lo ? lo - x : x > hi ? hi - x : 0; t0.edge = x < lo ? lo : hi;
      window.scrollTo(Math.max(lo, Math.min(hi, x)), 0);
      document.getElementById('page').style.transform = t0.over ? 'translateX(' + (t0.over * 0.35) + 'px)' : '';
    }
  }, { passive: false });
  function end(e) {
    if (pinch) { if (e.touches.length < 2) { if (pinch.at) post({ t: 'size', s: pinch.at }); pinch = null; } return; }
    var g = t0; t0 = null; if (!g || g.way !== 'x') return;
    var t = e.changedTouches[0], dx = t.clientX - g.x, quick = Math.abs(g.v) > 0.35, w = width();
    if (how === 'slide') {
      var pg = document.getElementById('page');
      if (g.over) {
        pg.style.transition = 'transform .2s ease-out'; pg.style.transform = ''; /* (moved aside, the page's end moved too: back on it) */
        setTimeout(function () { pg.style.transition = ''; window.scrollTo(g.edge, 0); }, 220);
        /* pulled past the left edge: after the last page of an Arabic book, before the first of an English one */
        if (Math.abs(g.over) > 60) post({ t: 'past', d: (g.over > 0) === rtl() ? 1 : -1 });
        return;
      }
      var from = window.scrollX, at = Math.round(g.x0 / w), to = at;
      if (e.type !== 'touchcancel' && (Math.abs(dx) > w * 0.28 || quick && (g.v < 0) === (dx < 0))) to = at + (dx < 0 ? 1 : -1);
      var last = pages() - 1; to = Math.max(rtl() ? -last : 0, Math.min(rtl() ? 0 : last, to));
      glide(to * w, from, function () { window.dispatchEvent(new Event('scroll')); });
      return;
    }
    if (e.type !== 'touchcancel' && Math.abs(dx) > 60 && e.timeStamp - g.at < 700 && !selected()) post({ t: 'swipe', to: dx > 0 ? 'right' : 'left' });
  }
  document.addEventListener('touchend', end, { passive: true });
  document.addEventListener('touchcancel', end, { passive: true });
})();
