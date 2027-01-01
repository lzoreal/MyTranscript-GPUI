import { expect, test } from "nsh/test";
import {
  buildOpml,
  fetchPodcastFeed,
  findEpisode,
  normalizeFeedUrl,
  opmlFromSubscriptions,
  parseDurationSeconds,
  parseFeed,
  parseOpml,
  parseTimecode,
  stableHash,
  subscriptionFromFeed,
  updateSubscriptionFromFeed,
} from "./podcast";

const RSS = `<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0" xmlns:psc="http://podlove.org/simple-chapters">
  <channel>
    <title>深夜漫谈 &amp; 科学</title>
    <description><![CDATA[<p>一档关于 <b>夜晚</b> 的播客</p>]]></description>
    <link>https://show.example/</link>
    <image><url>https://show.example/cover.jpg</url></image>
    <item>
      <title><![CDATA[第 1 期：睡眠]]></title>
      <guid isPermaLink="false">ep-001</guid>
      <pubDate>Wed, 31 Dec 2026 22:00:00 GMT</pubDate>
      <itunes:duration>1:02:03</itunes:duration>
      <description><![CDATA[<p>聊聊<b>睡眠</b> &amp; 梦</p>]]></description>
      <link>https://show.example/1</link>
      <enclosure url="https://cdn.example/ep1.mp3" length="123456" type="audio/mpeg" />
      <itunes:image href="https://cdn.example/ep1.jpg" />
      <podcast:transcript url="https://cdn.example/ep1.vtt" type="text/vtt" />
      <podcast:chapters url="https://cdn.example/chapters.json" type="application/json+chapters" />
      <psc:chapter start="00:00" title="开场" />
      <psc:chapter start="00:05:00" title="正文" />
      <podcast:person role="host" href="https://show.example/host">林夜</podcast:person>
    </item>
    <item>
      <title>第 2 期：视频版</title>
      <guid>ep-002</guid>
      <enclosure url="https://cdn.example/ep2.mp4" type="video/mp4" length="999" />
      <itunes:duration>45:10</itunes:duration>
    </item>
  </channel>
</rss>`;

const ATOM = `<?xml version="1.0"?>
<feed xmlns="http://www.w3.org/2005/Atom">
  <title>Atom Show</title>
  <subtitle>Summary</subtitle>
  <link rel="alternate" href="https://atom.example/" />
  <entry>
    <id>tag:example,2027:1</id>
    <title>Atom Episode</title>
    <published>2027-01-01T08:00:00Z</published>
    <link rel="alternate" href="https://atom.example/1" />
    <link rel="enclosure" href="https://cdn.example/atom.mp3" type="audio/mpeg" />
    <summary>Atom summary</summary>
    <itunes:duration>120</itunes:duration>
  </entry>
</feed>`;

test("parses RSS channel, items, media, chapters, persons and rich metadata", () => {
  const feed = parseFeed(RSS);
  expect(feed.title).toBe("深夜漫谈 & 科学");
  expect(feed.description).toBe("一档关于 夜晚 的播客");
  expect(feed.link).toBe("https://show.example/");
  expect(feed.imageUrl).toBe("https://show.example/cover.jpg");
  expect(feed.items.length).toBe(2);
  const first = feed.items[0];
  expect(first.guid).toBe("ep-001");
  expect(first.title).toBe("第 1 期：睡眠");
  expect(first.durationSec).toBe(3723);
  expect(first.audioUrl).toBe("https://cdn.example/ep1.mp3");
  expect(first.videoUrl).toBeNull();
  expect(first.description).toBe("聊聊 睡眠 & 梦");
  expect(first.pubDateMillis).toBe(Date.parse("Wed, 31 Dec 2026 22:00:00 GMT"));
  expect(first.transcriptUrl).toBe("https://cdn.example/ep1.vtt");
  expect(first.chaptersUrl).toBe("https://cdn.example/chapters.json");
  expect(first.chapters.map((c) => [c.startSec, c.title])).toEqual([[0, "开场"], [300, "正文"]]);
  expect(first.persons[0].name).toBe("林夜");
  expect(first.persons[0].role).toBe("host");
  expect(first.imageUrl).toBe("https://cdn.example/ep1.jpg");
  const second = feed.items[1];
  expect(second.videoUrl).toBe("https://cdn.example/ep2.mp4");
  expect(second.videoMime).toBe("video/mp4");
  expect(second.audioUrl).toBeNull();
  expect(second.durationSec).toBe(2710);
  expect(second.imageUrl).toBe("https://show.example/cover.jpg");
});

test("parses Atom fallback feeds and duration/timecode helpers", () => {
  const feed = parseFeed(ATOM);
  expect(feed.title).toBe("Atom Show");
  expect(feed.description).toBe("Summary");
  expect(feed.link).toBe("https://atom.example/");
  expect(feed.items.length).toBe(1);
  expect(feed.items[0].guid).toBe("tag:example,2027:1");
  expect(feed.items[0].audioUrl).toBe("https://cdn.example/atom.mp3");
  expect(feed.items[0].durationSec).toBe(120);
  expect(parseTimecode("1:02:03")).toBe(3723);
  expect(parseTimecode("02:03")).toBe(123);
  expect(parseTimecode("90.4")).toBe(90.4);
  expect(parseTimecode("bad")).toBeNull();
  expect(parseDurationSeconds("59:59")).toBe(3599);
  expect(parseDurationSeconds("")).toBe(0);
});

test("handles OPML parse/build with folders, entities, duplicates and comments", () => {
  const opml = `<?xml version="1.0"?>
<opml version="2.0"><head><title>Subs</title></head><body>
  <!-- <outline xmlUrl="https://bad.example/feed" text="Bad" /> -->
  <outline text="Daily">
    <outline text="The Daily" title="The Daily &amp; Co" type="rss" xmlUrl="https://feeds.example/daily?a=1&amp;b=2" htmlUrl="https://show.example/daily" />
    <outline text="No Feed" />
  </outline>
  <outline xmlUrl='https://feeds.example/single' text="Single" />
  <outline xmlUrl="https://feeds.example/daily?a=1&amp;b=2" text="Duplicate" />
</body></opml>`;
  const feeds = parseOpml(opml);
  expect(feeds.length).toBe(2);
  expect(feeds[0]).toEqual({
    title: "The Daily & Co",
    xmlUrl: "https://feeds.example/daily?a=1&b=2",
    htmlUrl: "https://show.example/daily",
  });
  expect(feeds[1].title).toBe("Single");
  const built = buildOpml("清单 & 备份", feeds);
  expect(built).toContain('xmlUrl="https://feeds.example/daily?a=1&amp;b=2"');
  expect(built).toContain("<title>清单 &amp; 备份</title>");
  expect(parseOpml(built)).toEqual(feeds);
  expect(() => parseOpml("  ")).toThrow();
});

test("normalizes feed URL, validates feeds and updates subscriptions", () => {
  expect(normalizeFeedUrl("https://show.example/feed")).toBe("https://show.example/feed");
  expect(normalizeFeedUrl(" //show.example/feed ")).toBe("https://show.example/feed");
  expect(normalizeFeedUrl("ftp://show.example/feed")).toBeNull();
  expect(normalizeFeedUrl("")).toBeNull();
  expect(() => parseFeed("")).toThrow();
  expect(() => parseFeed("<html><body>nope</body></html>")).toThrow();
  const feed = parseFeed(RSS);
  const sub = subscriptionFromFeed(feed, "https://show.example/feed", 1000);
  expect(sub.id).toBe(stableHash("feed:https://show.example/feed", 12));
  expect(sub.title).toBe("深夜漫谈 & 科学");
  expect(sub.lastFetchedAt).toBe(1000);
  expect(findEpisode([sub], sub.id, "ep-002")?.item.title).toBe("第 2 期：视频版");
  expect(findEpisode([sub], sub.id, "missing")).toBeNull();
  const updated = updateSubscriptionFromFeed(sub, { ...feed, title: "新标题", imageUrl: "" }, 2000);
  expect(updated.title).toBe("新标题");
  expect(updated.imageUrl).toBe(sub.imageUrl);
  expect(updated.lastFetchedAt).toBe(2000);
  const exported = opmlFromSubscriptions([sub]);
  expect(parseOpml(exported)[0].xmlUrl).toBe("https://show.example/feed");
});

test("fetches feed XML and rejects invalid network responses", async () => {
  const impl = (async () => ({ ok: true, status: 200, text: async () => RSS })) as unknown as typeof fetch;
  const { feed, feedUrl } = await fetchPodcastFeed("https://show.example/feed", impl);
  expect(feedUrl).toBe("https://show.example/feed");
  expect(feed.items.length).toBe(2);
  const bad = (async () => ({ ok: false, status: 404, text: async () => "" })) as unknown as typeof fetch;
  let message = "";
  try {
    await fetchPodcastFeed("https://show.example/404", bad);
  } catch (err) {
    message = String(err);
  }
  expect(message).toContain("404");
});
