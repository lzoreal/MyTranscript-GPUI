import json, re, copy
from datetime import datetime, timezone

LIB = 'data/year-end-source-library.json'
ARC = 'data/year-end-lists.json'
YEARS = [str(y) for y in range(2022, 2027)]

NEW_SOURCES = {
    'theweek': {
        'name': 'The Week', 'tier': 1, 'category': 'magazine', 'region': 'UK', 'language': 'en',
        'sourceType': 'genre_selection', 'cadence': 'fixed_annual', 'officialUrl': 'https://theweek.com/',
        'status': 'active',
        'note': '2026 年度按类型编辑精选（2026-12-28）；8 个类别、40 档节目，原文无排名。',
    },
    'edison': {
        'name': 'Edison Research at SSRS', 'tier': 1, 'category': 'research', 'region': 'US', 'language': 'en',
        'sourceType': 'audience_metric', 'cadence': 'quarterly', 'officialUrl': 'https://www.edisonresearch.com/',
        'status': 'active',
        'note': 'Edison Podcast Metrics 美国 Top 50，按每周播客消费者受众覆盖率排名；已收录 2025 Q4 与 2026 Q1–Q3。',
    },
    'podtrac': {
        'name': 'Podtrac', 'tier': 2, 'category': 'measurement', 'region': 'US', 'language': 'en',
        'sourceType': 'audience_metric', 'cadence': 'monthly', 'officialUrl': 'https://analytics.podtrac.com/podcast-rankings',
        'status': 'active',
        'note': '美国月度独立受众规模 Top 20；当前月公开榜可读，历史回溯需付费 Excel；已收录 2026-09 至 2026-11。',
    },
    'iheartradio': {
        'name': 'iHeartRadio', 'tier': 3, 'category': 'platform', 'region': 'US', 'language': 'en',
        'sourceType': 'platform_chart', 'cadence': 'platform_annual', 'officialUrl': 'https://www.iheart.com/',
        'status': 'active',
        'note': '平台内年度收听排名；2026 Top Podcasts 100 已收录，不代表全行业总收听量。',
    },
    'goldenglobes': {
        'name': 'Golden Globes', 'tier': 3, 'category': 'award', 'region': 'US', 'language': 'en',
        'sourceType': 'industry_award', 'cadence': 'award_annual', 'officialUrl': 'https://goldenglobes.com/',
        'status': 'active',
        'note': '2026 年首次设立 Best Podcast；收录获奖节目（1 项）。',
    },
    'astra': {
        'name': 'Astra Podcast Awards', 'tier': 3, 'category': 'award', 'region': '', 'language': 'en',
        'sourceType': 'industry_award', 'cadence': 'award_annual', 'officialUrl': 'https://theastras.com/',
        'status': 'active',
        'note': '2026 年节目类提名/获奖名单（17 项）已收录。',
    },
}

NOTE_OVERRIDES = {
    'nytimes': '年度播客盘点，12 月底发布；2022–2026 连续 5 年，2026 年 13 档（2026-12-28）。',
    'esquire': '2022、2024–2026 入档；2026 为 The 10 Best Podcasts of 2026（2026-12-28）。',
    'rollingstone': '2025–2026 入档；2026 为 10 Best New Podcasts of 2026。',
    'vulture': '2022–2025 入档；2022–2023 每年两组（行业问卷 + 编辑精选）；2026 未检出。',
    'apple': '年度精选与分类热门榜；现有档案覆盖 2025–2026 中国区与美国区年度榜（含频道、单集、分享、订阅等分类榜）。',
    'britishpodcastawards': '英国播客行业奖项；2026 年榜单已收录 28/31（partial），含听众选择奖。',
}

PUBLISHED_OVERRIDES = {
    'theweek-2026': '2026-12-28',
    'nytimes-2026': '2026-12-28',
    'esquire-2026': '2026-12-28',
}

PREFIX_MAP = [
    ('iheart-top-', 'iheartradio'),
    ('iheart-', 'iheart'),
    ('apple-', 'apple'),
    ('spotify-', 'spotify'),
    ('xiaoyuzhou-', 'xiaoyuzhou'),
    ('douban-', 'douban'),
    ('harmonyos-', 'harmonyos'),
    ('nio-radio-', 'nio'),
    ('ambies-', 'ambies'),
    ('webby-', 'webby'),
    ('signal-', 'signal'),
    ('britishpodcastawards-', 'britishpodcastawards'),
    ('goldenglobes-', 'goldenglobes'),
    ('astra-', 'astra'),
    ('edison-top50-', 'edison'),
    ('podtrac-us-', 'podtrac'),
    ('theweek-', 'theweek'),
    ('conversation-', 'theconversation'),
    ('crimewriterson-', 'crimewriterson'),
    ('noroadlongenough-', 'noroadlongenough'),
    ('deadant-', 'deadant'),
]

def norm_url(s):
    return (s or '').strip().rstrip('/').lower()

def now_iso():
    return datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')

def source_id_for_list(l, known_ids):
    lid = l['id']
    for prefix, sid in PREFIX_MAP:
        if lid.startswith(prefix):
            return sid
    for sid in sorted(known_ids, key=len, reverse=True):
        if lid.startswith(sid + '-'):
            return sid
    raise SystemExit(f'No source mapping for {lid} / {l["outlet"]}')

def new_record(l, index_url=None, published=None, index_numbered=False):
    cov = l.get('coverage') or {}
    total = cov.get('total')
    if total is None:
        total = sum(len(sec.get('entries', [])) for sec in l.get('sections', []))
    return {
        'title': l['title'],
        'published': published,
        'originalUrl': l['url'],
        'indexUrl': index_url,
        'entryCount': total,
        'indexNumbered': bool(index_numbered),
        'inArchive': True,
        'archiveListIds': [l['id']],
        'sourceType': l.get('sourceType') or 'editorial',
        'scopeNote': l.get('note') or '',
    }

def main():
    lib = json.load(open(LIB, encoding='utf-8'))
    arc = json.load(open(ARC, encoding='utf-8'))
    arc_by_id = {l['id']: l for l in arc['lists']}
    arc_by_url = {norm_url(l['url']): l for l in arc['lists']}
    src_by_id = {s['id']: s for s in lib['sources']}
    known_ids = set(src_by_id) | set(NEW_SOURCES)

    # 1. Preserve/refresh records already in sources; mark archived and reconcile list IDs by URL.
    referenced = {}
    old_missing = lib.get('gaps', {}).get('missingIndexedLists', [])
    for s in lib['sources']:
        years = s.setdefault('years', {})
        for y in YEARS:
            years.setdefault(y, [])
        for y in YEARS:
            for rec in years[y]:
                l = None
                for lid in rec.get('archiveListIds') or []:
                    if lid in arc_by_id:
                        l = arc_by_id[lid]; break
                if l is None and rec.get('originalUrl'):
                    l = arc_by_url.get(norm_url(rec['originalUrl']))
                if l is not None:
                    rec['inArchive'] = True
                    rec['archiveListIds'] = [l['id']]
                    cov = l.get('coverage') or {}
                    if cov.get('total') is not None:
                        rec['entryCount'] = cov['total']
                    rec.setdefault('sourceType', l.get('sourceType') or 'editorial')
                    rec.setdefault('scopeNote', l.get('note') or '')
                    referenced[l['id']] = s['id']

    # 2. Match old missing indexed records to archived lists by URL; move them into source years if not present.
    for g in old_missing:
        l = arc_by_url.get(norm_url(g.get('originalUrl')))
        if not l:
            continue
        sid = g.get('sourceId')
        if sid not in src_by_id:
            continue
        s = src_by_id[sid]
        y = str(l['year'])
        if l['id'] in referenced:
            continue
        rec = {
            'title': g['title'], 'published': g.get('published'), 'originalUrl': g.get('originalUrl'),
            'indexUrl': g.get('indexUrl'), 'entryCount': g.get('entryCount') or (l.get('coverage') or {}).get('total') or 0,
            'indexNumbered': True, 'inArchive': True, 'archiveListIds': [l['id']],
            'sourceType': l.get('sourceType') or 'editorial', 'scopeNote': l.get('note') or '',
        }
        s['years'].setdefault(y, []).append(rec)
        referenced[l['id']] = sid

    # 3. Add archive lists not yet referenced to mapped sources.
    for l in arc['lists']:
        if l['id'] in referenced:
            continue
        sid = source_id_for_list(l, known_ids)
        if sid not in src_by_id:
            meta = dict(NEW_SOURCES[sid])
            meta.update({'id': sid, 'years': {y: [] for y in YEARS}, 'tracking': {}})
            lib['sources'].append(meta)
            src_by_id[sid] = meta
        s = src_by_id[sid]
        y = str(l['year'])
        rec = new_record(l)
        s['years'].setdefault(y, []).append(rec)
        referenced[l['id']] = sid

    # 4. Ensure every archive list is referenced exactly once; dedupe duplicate records for same archive list.
    for s in lib['sources']:
        seen = set()
        for y in YEARS:
            out = []
            for rec in s['years'].get(y, []):
                ids = rec.get('archiveListIds') or []
                if len(ids) == 1 and ids[0] in seen:
                    continue
                out.append(rec)
                for lid in ids:
                    seen.add(lid)
            s['years'][y] = out

    # 5. Apply metadata overrides and recompute tracking.
    for s in lib['sources']:
        sid = s['id']
        if sid in NOTE_OVERRIDES:
            s['note'] = NOTE_OVERRIDES[sid]
        if sid in NEW_SOURCES:
            s['note'] = NEW_SOURCES[sid]['note']
        ids = []
        months = set()
        indexed = 0
        verified_years = 0
        for y in YEARS:
            recs = s['years'].get(y, [])
            if recs:
                verified_years += 1
            for rec in recs:
                for lid in rec.get('archiveListIds') or []:
                    if lid in PUBLISHED_OVERRIDES:
                        rec['published'] = PUBLISHED_OVERRIDES[lid]
                if rec.get('indexUrl'):
                    indexed += 1
                for lid in rec.get('archiveListIds') or []:
                    if lid not in ids:
                        ids.append(lid)
                p = rec.get('published')
                if p and re.match(r'20\d\d-\d\d', str(p)):
                    months.add(int(str(p)[5:7]))
        old_track = s.get('tracking') or {}
        if not months and old_track.get('observedPublishMonths'):
            months = set(old_track['observedPublishMonths'])
        s['tracking'] = {
            'observedPublishMonths': sorted(months),
            'verifiedYearsCount': verified_years,
            'indexedLists': indexed,
            'archivedLists': len(ids),
            'archiveListIds': ids,
        }

    # 6. Rebuild gaps.
    missing = []
    archive_only = []
    for s in lib['sources']:
        for y in YEARS:
            for rec in s['years'][y]:
                if rec.get('indexUrl') and not rec.get('inArchive'):
                    missing.append({
                        'sourceId': s['id'], 'sourceName': s['name'], 'year': int(y),
                        'title': rec.get('title'), 'published': rec.get('published'),
                        'originalUrl': rec.get('originalUrl'), 'indexUrl': rec.get('indexUrl'),
                        'entryCount': rec.get('entryCount'),
                    })
                if rec.get('inArchive') and not rec.get('indexUrl'):
                    archive_only.append({
                        'sourceId': s['id'], 'sourceName': s['name'], 'year': int(y),
                        'title': rec.get('title'), 'url': rec.get('originalUrl'),
                        'archiveListIds': rec.get('archiveListIds') or [],
                    })
    missing.sort(key=lambda g: (-g['year'], g['sourceName'], g['title'] or ''))
    archive_only.sort(key=lambda g: (-g['year'], g['sourceName'], g['title'] or ''))

    # 7. Recompute stats.
    src_types = [s.get('sourceType') for s in lib['sources']]
    lib['stats'] = {
        'sources': len(lib['sources']),
        'editorialSources': sum(1 for t in src_types if t == 'editorial'),
        'platformSources': sum(1 for t in src_types if t == 'platform_chart'),
        'awardSources': sum(1 for t in src_types if t == 'industry_award'),
        'genreSources': sum(1 for t in src_types if t == 'genre_selection'),
        'audienceMetricSources': sum(1 for t in src_types if t == 'audience_metric'),
        'indexedLists': sum(1 for s in lib['sources'] for y in YEARS for r in s['years'][y] if r.get('indexUrl')),
        'archiveLists': len(arc['lists']),
        'matchedLists': sum(1 for s in lib['sources'] for y in YEARS for r in s['years'][y] if r.get('indexUrl') and r.get('inArchive')),
        'missingIndexedLists': len(missing),
        'archiveOnlyLists': len(archive_only),
        'indexedSources': sum(1 for s in lib['sources'] if any(r.get('indexUrl') for y in YEARS for r in s['years'][y])),
    }
    lib['generatedAt'] = now_iso()
    lib['scope'] = '2022–2026 annual podcast lists; Year-End Lists index audit + existing archive cross-check, synced 2026-12-29'
    lib['methodology'] = ('原始链接、发布日期、条目数来自 Year-End Lists 详情页、媒体官网与官方 API；'
                          '2026-12-29 按当前年度档案同步来源状态，补齐 The Week、Edison Research、Podtrac、iHeartRadio、Golden Globes、Astra Podcast Awards 与 2025/2026 Apple 分类榜；'
                          'Year-End Lists 会给所有条目按顺序编号，不等于原媒体声明了排名。')
    lib['gaps'] = {'missingIndexedLists': missing, 'archiveOnlyLists': archive_only}
    with open(LIB, 'w', encoding='utf-8') as f:
        json.dump(lib, f, ensure_ascii=False, indent=1)
        f.write('\n')
    print('stats', json.dumps(lib['stats'], ensure_ascii=False))
    print('sources', len(lib['sources']))
    print('archiveOnly', len(archive_only), 'missing', len(missing))
    for sid in ('nytimes','esquire','rollingstone','apple','britishpodcastawards','theweek','edison','podtrac','iheartradio','goldenglobes','astra'):
        s = src_by_id[sid]
        print(sid, '|', s['name'], '|', {y: len(s['years'][y]) for y in YEARS if s['years'][y]}, '|', s['tracking']['archivedLists'], '|', s['note'][:60])

if __name__ == '__main__':
    main()
