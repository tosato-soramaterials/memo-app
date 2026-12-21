// 流し聞きアプリ用の中継（/api/feed）。ブラウザからは直接読めない（CORS）番組フィードを
// サーバー側で取ってきて、再生に要る項目だけの JSON にして返す。
//   ?url=<RSS>        ポッドキャストの RSS
//   ?yt=<UC…|@handle> YouTube チャンネルの新着
//   ?search=<語>      Apple Podcasts の番組検索（番組を追加するとき）
const UA = 'Mozilla/5.0 (compatible; listening-app/1.0)';
const MAX_BYTES = 15 * 1024 * 1024;
const TIMEOUT_MS = 8000; // Netlify の関数は 10 秒で打ち切られるので、その前にエラーとして返す

export const config = { path: '/api/feed' };

export default async (req) => {
  const q = new URL(req.url).searchParams;
  try {
    if (q.get('search')) return json(await search(q.get('search')), 86400);
    if (q.get('yt')) return json(await youtube(q.get('yt')), 3600);
    if (q.get('url')) return json(await podcast(q.get('url')), 3600);
    return json({ error: 'url / yt / search のどれかを指定してください' }, 0, 400);
  } catch (e) {
    return json({ error: String(e.message || e) }, 0, 502);
  }
};

function json(body, cacheSec, status = 200) {
  const h = { 'content-type': 'application/json; charset=utf-8' };
  if (cacheSec) h['netlify-cdn-cache-control'] = `public, s-maxage=${cacheSec}, stale-while-revalidate=${cacheSec * 6}`;
  return new Response(JSON.stringify(body), { status, headers: h });
}

// 社内アドレスなどを踏み台にされないよう、公開ホスト名の http(s) だけ取りに行く
function checkUrl(s) {
  const u = new URL(s);
  if (!/^https?:$/.test(u.protocol)) throw new Error('http(s) の URL だけ使えます');
  const h = u.hostname.toLowerCase();
  if (h === 'localhost' || h.endsWith('.local') || h.endsWith('.internal') || /^[\d.]+$/.test(h) || h.includes(':') || !h.includes('.'))
    throw new Error('このアドレスは使えません');
  return u.toString();
}

async function getText(url, redirects = 5) {
  const res = await fetch(checkUrl(url), { headers: { 'user-agent': UA, accept: 'application/rss+xml, application/xml, text/xml, */*' }, redirect: 'manual', signal: AbortSignal.timeout(TIMEOUT_MS) });
  if (res.status >= 300 && res.status < 400 && res.headers.get('location')) {
    if (!redirects) throw new Error('リダイレクトが多すぎます');
    return getText(new URL(res.headers.get('location'), url).toString(), redirects - 1);
  }
  if (!res.ok) throw new Error(`取得できませんでした（${res.status}）`);
  const reader = res.body.getReader(); const chunks = []; let n = 0;
  for (;;) {
    const { done, value } = await reader.read(); if (done) break;
    n += value.length; if (n > MAX_BYTES) { reader.cancel(); throw new Error('フィードが大きすぎます'); }
    chunks.push(value);
  }
  return Buffer.concat(chunks).toString('utf8');
}

const ENT = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ' };
function decode(s) {
  return (s || '').replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
    .replace(/&(#x[0-9a-f]+|#\d+|\w+);/gi, (m, e) => e[0] === '#' ? String.fromCodePoint(e[1].toLowerCase() === 'x' ? parseInt(e.slice(2), 16) : +e.slice(1)) : (ENT[e.toLowerCase()] ?? m));
}
function plain(s, max = 400) {
  const t = decode(decode(s).replace(/<[^>]+>/g, ' ')).replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
  return t.length > max ? t.slice(0, max) + '…' : t;
}
const tag = (x, name) => { const m = x.match(new RegExp(`<${name}(?:\\s[^>]*)?>([\\s\\S]*?)</${name}>`, 'i')); return m ? m[1] : ''; };
const attr = (x, name, a) => { const m = x.match(new RegExp(`<${name}\\s[^>]*?\\b${a}\\s*=\\s*["']([^"']*)["']`, 'i')); return m ? decode(m[1]) : ''; };

function seconds(d) {
  d = decode(d).trim(); if (!d) return 0;
  if (/^\d+(\.\d+)?$/.test(d)) return Math.round(+d);
  return d.split(':').map(Number).reduce((a, b) => a * 60 + (b || 0), 0);
}

// 新しい回をたくさん＋古い回を全期間から均等に。古くからの定番回も混ざるようにする
function pick(items, recent = 60, older = 60) {
  items.sort((a, b) => b.date - a.date);
  if (items.length <= recent + older) return items;
  const rest = items.slice(recent), step = rest.length / older, out = items.slice(0, recent);
  for (let i = 0; i < older; i++) out.push(rest[Math.floor(i * step)]);
  return out;
}

async function podcast(url) {
  const xml = await getText(url);
  if (!/<(rss|feed|channel)[\s>]/i.test(xml)) throw new Error('RSS ではないようです');
  const head = xml.split(/<item[\s>]/i)[0];
  const show = { title: plain(tag(head, 'title'), 120), image: attr(head, 'itunes:image', 'href') || decode(tag(tag(head, 'image'), 'url')).trim(), author: plain(tag(head, 'itunes:author'), 80) };
  const items = [];
  for (const m of xml.matchAll(/<item[\s>]([\s\S]*?)<\/item>/gi)) {
    const x = m[1];
    const audio = attr(x, 'enclosure', 'url');
    const type = attr(x, 'enclosure', 'type');
    if (!audio || (type && !/audio|mpeg|mp4|m4a|octet/i.test(type))) continue;
    items.push({
      id: decode(tag(x, 'guid')).trim() || audio,
      title: plain(tag(x, 'title'), 200),
      audio,
      dur: seconds(tag(x, 'itunes:duration')),
      date: Date.parse(decode(tag(x, 'pubDate')).trim()) || 0,
      desc: plain(tag(x, 'itunes:summary') || tag(x, 'description'), 400),
      link: decode(tag(x, 'link')).trim(),
    });
  }
  return { show, total: items.length, items: pick(items) };
}

async function youtube(id) {
  id = id.trim();
  if (!/^UC[\w-]{22}$/.test(id)) {
    const handle = id.replace(/^https?:\/\/(www\.|m\.)?youtube\.com\//, '').replace(/^\/?/, '');
    const page = await getText('https://www.youtube.com/' + (handle.startsWith('@') || handle.startsWith('channel/') || handle.startsWith('c/') ? handle : '@' + handle));
    // ページには関連チャンネルの ID も並ぶので、そのチャンネル自身を指す canonical / externalId を先に見る
    const m = page.match(/<link rel="canonical" href="https:\/\/www\.youtube\.com\/channel\/(UC[\w-]{22})"/)
      || page.match(/"externalId":"(UC[\w-]{22})"/) || page.match(/itemprop="identifier" content="(UC[\w-]{22})"/);
    if (!m) throw new Error('チャンネルが見つかりませんでした');
    id = m[1];
  }
  const xml = await getText('https://www.youtube.com/feeds/videos.xml?channel_id=' + id);
  const items = [];
  for (const m of xml.matchAll(/<entry>([\s\S]*?)<\/entry>/gi)) {
    const x = m[1], vid = tag(x, 'yt:videoId').trim();
    if (!vid) continue;
    const link = attr(x, 'link', 'href');
    if (link.includes('/shorts/')) continue; // 縦型ショートは除く
    items.push({ id: 'yt:' + vid, yt: vid, title: plain(tag(x, 'title'), 200), dur: 0, date: Date.parse(tag(x, 'published')) || 0, desc: plain(tag(x, 'media:description'), 400), link });
  }
  return { show: { title: plain(xml.split('<entry>')[0].match(/<title>([\s\S]*?)<\/title>/)?.[1] || '', 120), channelId: id, image: '' }, total: items.length, items };
}

async function search(term) {
  const r = await fetch('https://itunes.apple.com/search?media=podcast&entity=podcast&limit=15&term=' + encodeURIComponent(term), { signal: AbortSignal.timeout(10000) });
  if (!r.ok) throw new Error('検索できませんでした（' + r.status + '）');
  const d = await r.json();
  return { results: (d.results || []).filter(x => x.feedUrl).map(x => ({ name: x.collectionName, author: x.artistName, feed: x.feedUrl, image: x.artworkUrl100, genre: x.primaryGenreName, count: x.trackCount, lang: x.languageCodesISO2A })) };
}
