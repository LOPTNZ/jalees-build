'use strict';
/* A made-up friends' service beside the simulator, to see «المجتمع» with people in it: node friends.js <social.js> <data dir>
   Every account here is invented for the checks, and it listens on this machine alone. The app signs in as jalees_test
   with the password below. */
const path = require('path'), fs = require('fs');
const { start } = require(path.resolve(process.argv[2]));
const data = path.resolve(process.argv[3]), OWNER = 'made-up-owner-code', PASS = 'made-up-pass';
fs.rmSync(data, { recursive: true, force: true });
const { server, svc } = start({ port: 8792, host: '127.0.0.1', data, adminCode: OWNER, trustProxy: false });
let n = 0;
const api = async (method, p, body, token) => {
  const r = await svc.call({ method, pathname: p.split('?')[0], query: Object.fromEntries(new URLSearchParams(p.split('?')[1] || '')), body, token, ip: 'x' + (++n) });
  if (r.status !== 200) throw new Error(method + ' ' + p + ' ' + JSON.stringify(r));
  return r.body;
};
const H = 3600000, now = Date.now(), day = (d) => new Date(now + d * 24 * H).toISOString().slice(0, 10);
const books = (process.argv[4] ? JSON.parse(process.argv[4]) : ['البؤساء', 'أنتيخريستوس', 'جريمة في قطار الشرق السريع']);
(async () => {
  const people = [['sarah_q', 'سارة القحطاني'], ['faisal_1', 'فيصل'], ['noura', 'نورة العتيبي'], ['majed_r', 'ماجد']];
  const T = {};
  const add = async (u, name, extra) => { T[u] = (await api('POST', '/register', { username: u, name, password: PASS, ...extra })).token; };
  await add('jalees_test', 'أبو علي', { signup: OWNER });
  const code = async (max) => (await api('POST', '/invites', { max, days: 7 }, T.jalees_test)).code;
  for (const [u, name] of people.slice(0, 3)) await add(u, name, { invite: await code(1) });
  await add('majed_r', 'ماجد', { invite: (await api('POST', '/invites', { max: 1, days: 7 }, T.noura)).code });
  await api('POST', '/friends/request', { username: 'jalees_test' }, T.majed_r);
  for (const [a, b] of [['sarah_q', 'noura'], ['faisal_1', 'sarah_q']]) { await api('POST', '/friends/request', { username: b }, T[a]); await api('POST', '/friends/accept', { username: a }, T[b]); }
  const ev = (u, title, x, ago = 0) => api('POST', '/sync', { events: [{ type: 'book', cid: 'c' + (++n), at: now - ago * H, book: { title, author: x.author || '', hue: (n * 47) % 360 }, ...x }] }, T[u]);
  await ev('sarah_q', books[0], { status: 'reading', kinds: ['started'], place: 'ص 212 من 340', pct: 0.62, n: 212 }, 1);
  await ev('sarah_q', 'رجال في الشمس', { status: 'done', kinds: ['finished', 'rated', 'reviewed'], rating: 4.5, review: 'قصيرة وموجعة. النهاية ظلت معي أيام.', finish: now - 30 * H }, 30);
  await ev('faisal_1', 'ظل الإمبراطور', { status: 'reading', kinds: ['started'], place: '690 من 2334', pct: 0.296, n: 690 }, 3);
  await ev('noura', books[1], { status: 'reading', kinds: ['started'], place: 'ص 48 من 512', pct: 0.09, n: 48 }, 26);
  await api('POST', '/sync', { events: [{ type: 'quote', cid: 'q1', at: now - 5 * H, book: { title: 'رجال في الشمس', author: 'غسان كنفاني' }, text: 'لماذا لم تدقوا جدران الخزان؟' }] }, T.sarah_q);
  await api('POST', '/recs', { username: 'jalees_test', book: { title: 'أولاد الغيتو', author: 'إلياس خوري', hue: 22 }, text: 'كأنها مكتوبة لك، لا تأجلها' }, T.sarah_q);
  await api('POST', '/recs', { username: 'jalees_test', book: { title: books[2], author: '' , hue: 200 }, text: '' }, T.faisal_1);
  const club = (await api('POST', '/clubs', { kind: 'read', name: 'نادي الخميس', book: { title: books[0], author: '' }, end: day(20), invite: ['jalees_test', 'noura'] }, T.sarah_q)).club;
  await api('POST', '/clubs/answer', { id: club.id, yes: true }, T.noura);
  await ev('noura', books[0], { author: '', status: 'reading', place: 'ص 90 من 340', pct: 0.26, n: 90 }, 2);
  await ev('sarah_q', books[0], { author: '', status: 'reading', place: 'ص 212 من 340', pct: 0.62, n: 212 }, 1);
  await api('POST', '/clubs/note', { id: club.id, n: 1, label: 'ص 1', text: 'أول سطر وأنا متحمسة، يلا!' }, T.noura);
  await api('POST', '/clubs/note', { id: club.id, n: 212, label: 'ص 212', text: 'ما توقعت اللي صار هنا أبدًا.' }, T.sarah_q);
  const race = (await api('POST', '/clubs', { kind: 'minutes', name: 'سباق نهاية الأسبوع', start: day(-2), end: day(3), invite: ['jalees_test', 'sarah_q'] }, T.faisal_1)).club;
  await api('POST', '/clubs/answer', { id: race.id, yes: true }, T.sarah_q);
  await api('POST', '/clubs/answer', { id: race.id, yes: true }, T.jalees_test);
  await api('PUT', '/me/days', { days: { [day(-1)]: [42, 6, 0, 0], [day(0)]: [35, 4, 0, 0] } }, T.faisal_1);
  await api('PUT', '/me/days', { days: { [day(-1)]: [20, 0, 31, 0], [day(0)]: [12, 0, 18, 1] } }, T.sarah_q);
  svc.flush();
  console.log('ready');
})().catch((e) => { console.error(e); server.close(); process.exit(1); });
