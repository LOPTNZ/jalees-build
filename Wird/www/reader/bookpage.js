/* What the page of a book site says about its book (the small browser on both phones runs it in the page): JSON-LD first, then site specifics (Amazon), then meta tags and the page text. */
(function(){
  function tx(s){s=String(s||'');if(/&[#a-z0-9]+;/i.test(s)){var t=document.createElement('textarea');t.innerHTML=s;s=t.value}return s.replace(/\s+/g,' ').trim()}
  function abs(u){try{return new URL(u,location.href).href}catch(e){return ''}}
  function meta(n){var m=document.querySelector('meta[property="'+n+'"],meta[name="'+n+'"],meta[itemprop="'+n+'"]');return m?(m.getAttribute('content')||''):''}
  var o={title:'',author:'',pages:0,isbn:'',lang:'',cover:'',images:[],publisher:'',year:'',book:false};
  function visit(x){if(!x||typeof x!=='object')return;if(Array.isArray(x)){x.forEach(visit);return}
    if(x['@graph'])visit(x['@graph']);
    var t=[].concat(x['@type']||[]).join(' ');
    if(/Book|Product|CreativeWork/.test(t)){
      if(/Book|Product/.test(t))o.book=true;
      if(!o.title&&x.name)o.title=tx(x.name);
      if(!o.author&&x.author){o.author=[].concat(x.author).map(function(a){return typeof a==='string'?a:(a&&a.name)}).filter(Boolean).slice(0,3).join('، ')}
      if(!o.pages&&x.numberOfPages)o.pages=parseInt(x.numberOfPages,10)||0;
      if(!o.isbn&&x.isbn)o.isbn=String(x.isbn);
      if(!o.lang&&x.inLanguage)o.lang=String(typeof x.inLanguage==='object'?(x.inLanguage.name||x.inLanguage.alternateName||''):x.inLanguage);
      var im=x.image;if(im){im=[].concat(im)[0];if(im&&typeof im==='object')im=im.url||im.contentUrl;if(im&&!o.cover)o.cover=abs(im)}
      if(!o.publisher&&x.publisher)o.publisher=tx(typeof x.publisher==='object'?x.publisher.name:x.publisher);
      if(!o.year&&x.datePublished)o.year=String(x.datePublished).slice(0,4);
      if(x.workExample)visit(x.workExample);
    }}
  [].slice.call(document.querySelectorAll('script[type="application/ld+json"]')).forEach(function(s){try{visit(JSON.parse(s.textContent))}catch(e){}});
  var h=location.hostname,body=document.body?document.body.innerText:'';
  if(/amazon\./.test(h)){
    var pt=document.getElementById('productTitle');if(pt){o.title=tx(pt.textContent);o.book=true}
    var by=[].slice.call(document.querySelectorAll('#bylineInfo .author > a, #bylineInfo .author .a-link-normal'));if(by.length)o.author=by.map(function(a){return tx(a.textContent)}).filter(Boolean).slice(0,3).join('، ');
    var li=document.querySelector('#landingImage,#imgBlkFront,#ebooksImgBlkFront,#main-image');
    if(li){var hi=li.getAttribute('data-old-hires'),dyn=li.getAttribute('data-a-dynamic-image');
      if(hi)o.cover=hi;else if(dyn){try{var m=JSON.parse(dyn),best='',bw=0;Object.keys(m).forEach(function(k){if(m[k][0]>bw){bw=m[k][0];best=k}});if(best)o.cover=best}catch(e){}}else if(li.src)o.cover=li.src}
  }
  if(/book|product/i.test(meta('og:type')))o.book=true;
  if(!o.title)o.title=tx(meta('og:title')||document.title);
  if(!o.cover)o.cover=abs(meta('og:image'));
  if(!o.author)o.author=tx(meta('books:author')||meta('book:author')||meta('author'));
  if(!o.isbn)o.isbn=meta('books:isbn')||meta('book:isbn')||meta('isbn');
  if(!o.pages){var ip=document.querySelector('[itemprop="numberOfPages"]');if(ip)o.pages=parseInt(tx(ip.textContent||ip.getAttribute('content')),10)||0}
  if(!o.pages){var mm=body.match(/(?:عدد الصفحات|الصفحات|Print length|Pages|Length)\s*[:：]?\s*(\d{2,5})/i)||body.match(/(\d{2,5})\s*(?:pages|صفحة|صفحه)/i);if(mm)o.pages=parseInt(mm[1],10)||0}
  if(!o.isbn){var mi=body.match(/97[89][-\s]?\d{1,5}[-\s]?\d{1,7}[-\s]?\d{1,7}[-\s]?\d/);if(mi)o.isbn=mi[0].replace(/[^\d]/g,'')}
  if(!o.lang){var ml=body.match(/(?:Edition language|Language|اللغة)\s*[:：]?\s*([A-Za-z\u0600-\u06FF]+)/);if(ml)o.lang=ml[1]}
  var seen={},imgs=[];function add(u,a){if(!u||seen[u])return;if(u.indexOf('data:')===0&&u.length>600000)return;seen[u]=1;imgs.push({u:u,a:a})}
  if(o.cover)add(o.cover,1e9);
  [].slice.call(document.images).forEach(function(im){var w=im.naturalWidth,hh=im.naturalHeight;if(w<90||hh<120)return;var r=w/hh;if(r<.4||r>1.1)return;
    var src=im.currentSrc||im.src;if(!src||/sprite|logo|avatar|icon|badge|banner/i.test(src))return;var hi2=im.getAttribute('data-old-hires');add(hi2||src,w*hh)});
  imgs.sort(function(a,b){return b.a-a.a});o.images=imgs.slice(0,12).map(function(x){return x.u});
  return o;
})()
