// 抓外部节目（真壳订阅里有、站内 catalog 没有的，例如 Crime Junkie）→ data/extra-shows.json
// 用法：node scripts/fetch-extra.mjs
const feeds = [
  { slug: 'crime-junkie', feed: 'https://feeds.simplecast.com/qm_9xx0g', categories: ['True Crime', 'Society & Culture'] },
];
const fs = await import('node:fs');
const out = [];
const txt = (s) => (s || '').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
  .replace(/&#39;/g, "'").replace(/&quot;/g, '"').replace(/\s+/g, ' ').trim();
for (const f of feeds) {
  const xml = await (await fetch(f.feed, { headers: { 'user-agent': 'MyTranscript/1.0' } })).text();
  const items = [...xml.matchAll(/<item>([\s\S]*?)<\/item>/g)].map(m => m[1]);
  const pick = (s, tag) => (s.match(new RegExp(`<${tag}[^>]*>([\\s\\S]*?)</${tag}>`)) || [])[1] || '';
  const chanTitle = txt((xml.match(/<channel>[\s\S]*?<title>([\s\S]*?)<\/title>/) || [])[1] || f.slug);
  const artwork = (xml.match(/<itunes:image[^>]*href="([^"]+)"/) || [])[1]
    || (items[0] && (items[0].match(/<itunes:image[^>]*href="([^"]+)"/) || [])[1]) || '';
  const latest = items.slice(0, 20).map((it) => {
    const guid = pick(it, 'guid');
    const enc = (it.match(/<enclosure[^>]*url="([^"]+)"/) || [])[1] || '';
    return {
      id: guid || enc,
      title: txt(pick(it, 'title')),
      date: pick(it, 'pubDate'),
      duration: txt(pick(it, 'itunes:duration')),
      url: txt(pick(it, 'link')),
      directUrl: enc,
      img: (it.match(/<itunes:image[^>]*href="([^"]+)"/) || [])[1] || artwork,
      description: txt(pick(it, 'description') || pick(it, 'content:encoded')).slice(0, 600),
      transcript: (it.match(/<podcast:transcript[^>]*url="([^"]+)"/) || [])[1] ? { url: (it.match(/<podcast:transcript[^>]*url="([^"]+)"/) || [])[1] } : null,
    };
  });
  out.push({
    slug: f.slug,
    name: 'Crime Junkie',
    feed: f.feed,
    artwork,
    description: txt(pick(xml, 'description')).slice(0, 600),
    language: 'en-us',
    categories: f.categories,
    episode_count: items.length,
    transcript_count: items.filter(i => /podcast:transcript/.test(i)).length,
    latest_transcript_count: latest.filter(l => l.transcript).length,
    latest_published_at: new Date(latest[0]?.date || Date.now()).toISOString(),
    latest,
  });
}
fs.mkdirSync('data', { recursive: true });
fs.writeFileSync('data/extra-shows.json', JSON.stringify({ shows: out }, null, 1), 'utf8');
console.log('wrote', out.map(o => `${o.slug}: ${o.episode_count} eps, art=${!!o.artwork}`).join(' | '));
