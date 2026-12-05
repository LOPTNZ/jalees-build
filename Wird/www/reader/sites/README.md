# Site definitions (one file per site)

Each file registers one site: `Sources.<id> = { … }`. It runs inside a hidden web view in the app (and in any
desktop browser). The app downloads every page itself (plain HTTPS GET with an iPhone Safari user agent, no cookies,
no JavaScript run) and hands the text to the definition, parsed with `DOMParser` as `text/html`. A JSON answer can be
read with `JSON.parse(doc.body ? doc.body.textContent : html)`; many Next.js/Nuxt sites carry their data in
`<script id="__NEXT_DATA__">` or similar JSON inside the HTML.

Helpers: `SourceKit.txt(el)`, `abs(href, base)`, `meta(doc, name)`, `digits(s)` (Arabic-Indic digits to Western, digits
only), `paragraphs(box, skipSelector)` (leaf blocks in reading order, skipping hidden or injected ones), `tidy(paras,
rules, edge)` (drops site chatter matching `rules` from the first 3 and last `edge` lines; returns `{paras, removed}`).

```js
Sources.mysite = {
  id: 'mysite', name: 'اسم الموقع كما يكتبه', home: 'https://…/', lang: 'ar' /* or 'en' */,
  hosts: ['mysite.com', 'www.mysite.com'],
  isSeries: function (url) { return true when url is a novel's page (not a chapter) },
  seriesUrl: function (doc, url) { from a CHAPTER page, the novel's page address },
  clean: [ /regexes for site chatter at a chapter's start or end/ ],
  series: function (doc, url) {
    return { title, author, cover /* absolute URL */, summary, status /* site's words, e.g. مستمرة / مكتملة */,
             total /* chapter count if shown */, translator, genres: [..],
             listPages: [ every URL that lists chapters, page 1 first; [] if all on the novel page ],
             rows: this.list(doc, url) /* chapters on THIS page */ };
  },
  list: function (doc, url) { return [{ url, num /* '691' */, title /* without the number */, volume, date }] NEWEST FIRST },
  chapter: function (doc, url) { return { title, paras: [..plain text paragraphs..], removed, next, prev } },
  browseURL: function (kind /* 'latest' | 'popular' | 'search' */, page, q) { return a URL },
  browse: function (doc, url) { return { items: [{ url /* novel page */, title, cover, meta }], next: bool } }
};
```

Rules: `list` returns the newest chapter first (the app reverses). `listPages[0]` is the page already read (the app
fetches the rest). Chapter `paras` hold no HTML, no site ads, no hidden decoy paragraphs. Images inside a chapter go
as `'￼img:' + absoluteURL`. Never throw: return `{ error: '…' }` when the page is not what was expected.

**Fetch steps.** When a chapter's text needs more than its page (a POST, or a second address the page names),
`chapter` may answer `{ fetch: { url, method /* 'GET' (default) or 'POST' */, json /* POST body, sent as JSON */,
headers } }`. The app fetches that and calls `chapter(doc, url)` again with the answer (`url` stays the chapter's
address), up to three times.


**Comments.** A site whose chapters have reader comments has `comments(doc, url, state)` (`url` is always the chapter's
address). The app and the server call it first with an empty page and `state` null. It answers one of:
- `{ needPage: true }`: read the chapter's page first; it is called again with that page and `state = { chapterPage: true }`;
- `{ fetch: { url, method, json /* POST as JSON */, form /* POST as a form: {name: value} */, headers, state } }`: fetch this,
  then call `comments(answer, url, fetch.state)` (up to five steps);
- `{ items, total, next }`: the comments. `items`: `[{ id, created /* ISO time, or '' */, when /* the site's words for the
  time when it gives no time */, name /* the reader's name, '' when the site gives none */, author /* a stable id, or '' */,
  text /* plain text, \n between lines */, spoiler, replies: [same shape] }]`, newest first. `total`: all comments when the
  site says. `next`: the next page as a fetch (`{ url, method, json, form, headers, state }`), or null.
An answer of an API is read with `SourceKit.raw(doc)` (the text as it came: JSON whose strings hold HTML is not safe to read
back from the parsed page); `SourceKit.htmlText(html)` turns a comment's HTML into plain text. A reader with no name gets one
from Jalees's names (server/names.js), in the site's language. `commentsRare: true` (a site whose readers almost never
comment on a chapter): its comments are read only when opened in the reader, never archived or fetched in the background. Sites without chapter comments (WTR-LAB, realmnovel) have none.
