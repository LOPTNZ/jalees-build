/* What a page of NovelUpdates is, and the novel read from it (both phones run it in the page): {k: 'check' | 'results' | 'series' | 'other'}. */
(function () {
  function t(sel) { var e = document.querySelector(sel); return e ? e.textContent.replace(/\s+/g, ' ').trim() : ''; }
  function list(sel) { return Array.prototype.map.call(document.querySelectorAll(sel), function (a) { return a.textContent.replace(/\s+/g, ' ').trim(); }).filter(Boolean); }
  if (/just a moment|attention required/i.test(document.title) || document.querySelector('#challenge-form, .cf-turnstile, #cf-wrapper, [name="cf-turnstile-response"]')) return JSON.stringify({ k: 'check' });
  var title = t('.seriestitlenu');
  if (title) {
    var a = document.querySelector('#editassociated'), names = [];
    if (a) a.innerHTML.split(/<br\s*\/?>/i).forEach(function (h) { var d = document.createElement('div'); d.innerHTML = h; var s = d.textContent.trim(); if (s) names.push(s); });
    var votes = t('.seriesother .uvotes, .uvotes'), m = votes.match(/([\d.]+)\s*\/\s*([\d.]+)\s*,\s*([\d,]+)\s*votes?/i);
    var img = document.querySelector('.seriesimg img, .serieseditimg img');
    var rl = (t('b.rlist') || '').replace(/[^\d]/g, '');
    function after(label) {
      var hs = document.querySelectorAll('h5.seriesother'), out = [];
      for (var i = 0; i < hs.length; i++) {
        if (hs[i].textContent.trim().toLowerCase().indexOf(label) !== 0) continue;
        for (var n = hs[i].nextSibling; n && !(n.nodeType === 1 && /^H[1-5]$/.test(n.tagName)); n = n.nextSibling) {
          var links = n.nodeType !== 1 ? [] : (n.tagName === 'A' ? [n] : Array.prototype.slice.call(n.querySelectorAll('a')));
          links.forEach(function (l) {
            if (!/\/series\//.test(l.href)) return;
            var note = '', s = l.nextSibling;
            if (s && s.nodeType === 3) { var mm = s.textContent.match(/\(([^)]+)\)/); if (mm) note = mm[1].trim(); }
            out.push({ title: l.textContent.replace(/\s+/g, ' ').trim(), url: l.href, note: note });
          });
        }
        break;
      }
      return out;
    }
    var desc = document.querySelector('#editdescription');
    return JSON.stringify({ k: 'series', info: {
      url: location.href.split('#')[0], title: title, names: names, type: t('#showtype'), genres: list('#seriesgenre a'),
      tags: list('#showtags a'), lang: t('#showlang'), authors: list('#showauthors a'), year: t('#edityear'),
      status: t('#editstatus'), licensed: t('#showlicensed'), translated: t('#showtranslated'), publisher: list('#showopublisher a'),
      desc: desc ? desc.innerText.trim() : '', rating: m ? +m[1] : null, ratingMax: m ? +m[2] : null,
      votes: m ? +m[3].replace(/,/g, '') : null, readers: rl ? +rl : null, cover: img ? img.src : '',
      related: after('related series'), recs: after('recommendations'), fetched: 0 } });
  }
  var rs = document.querySelectorAll('.search_main_box_nu .search_title a');
  if (rs.length || document.querySelector('.search_main_box_nu, .search_body_nu')) {
    return JSON.stringify({ k: 'results', items: Array.prototype.map.call(rs, function (a) { return { title: a.textContent.trim(), url: a.href }; }) });
  }
  return JSON.stringify({ k: 'other' });
})()
