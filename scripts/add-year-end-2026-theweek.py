import json, re, unicodedata, urllib.request, urllib.parse, datetime

PATH = 'data/year-end-lists.json'
LIST_ID = 'theweek-2026'
URL = 'https://theweek.com/podcasts/best-podcasts-of-2026-by-genre-from-true-crime-to-history'

SECTIONS = [
    ('Art & Literature', [
        ('Waldy and Bendy’s Adventures in Art', 'Waldy and Bendy’s Adventures in Art'),
        ('Stories of Art', 'Stories of Art'),
        ('The Book Club', 'The Book Club'),
        ('A Great Book with Barack Obama', 'A Great Book with Barack Obama'),
    ]),
    ('Comedy', [
        ('The Harry Hill Show', 'The Harry Hill Show'),
        ('Archive of Pop Culture', "Josh Widdicombe's Archive of Pop Culture"),
        ('Conan O’Brien Needs a Friend', 'Conan O’Brien Needs A Friend'),
    ]),
    ('Society', [
        ('The Reith Lectures', 'The Reith Lectures'),
        ('Everything Is Fake (And Nobody Cares)', 'Everything Is Fake'),
        ('About the Girls', 'About the Girls'),
        ('In Our Time', 'In Our Time'),
        ('Autocracy in America', 'Autocracy in America'),
        ("Dan Taberski's Manifesto", "Dan Taberski's Manifesto"),
        ('Foundling', 'Foundling'),
        ('Stuff Matters', 'Stuff Matters with Ed Conway'),
        ('The Walkers', 'The Walkers: The real Salt Path'),
    ]),
    ('Drama', [
        ("Bram Stoker's Dracula", "Bram Stoker's Dracula"),
        ('Pride and Prejudice', 'Pride and Prejudice'),
        ('Intimacy', 'Arc'),
        ('Exoplanet', 'Exoplanet'),
        ('Sober Companion', 'Arc'),
        ('The School Run', 'The School Run'),
    ]),
    ('Music', [
        ("Key Changes: Radio 3's Essential History of Classical Music", "Key Changes: Radio 3's Essential History of Classical Music"),
        ('The Rise and Fall of... The Smiths', 'The Rise and Fall of ...'),
        ('Hit That Perfect Beat: The London Records Story', 'Hit That Perfect Beat'),
        ('Legend: The Miles Davis Story', 'Legend'),
    ]),
    ('History', [
        ('A History of the United States in 100 Objects', 'A History of the United States in 100 Objects'),
        ('Invisible Hands: The American Century', 'The History Podcast'),
        ('The Hitler Diaries Scandal', 'The History Podcast'),
        ('Tocqueville Road Trip', 'Tocqueville Road Trip from The Economist'),
        ('Real Vikings', 'Real Vikings'),
    ]),
    ('True Crime', [
        ('Blood Memory', 'Blood Memory'),
        ('Intrigue: To Catch a King', 'Intrigue'),
        ('The Mindhunter', 'The Mindhunter'),
        ('The Last 12 Weeks', 'The Last 12 Weeks'),
    ]),
    ('Science, Sport & More', [
        ('The Rest Is Science', 'The Rest Is Science'),
        ('Better Known', 'Better Known'),
        ('Foul Play', 'Foul Play'),
        ('Our Copa', 'Our Copa'),
        ('Get Birding', 'Get Birding'),
    ]),
]

NEW_SPECS = {
    'Waldy and Bendy’s Adventures in Art': {'id': 'waldy-and-bendys-adventures-in-art', 'appleId': 1510587218, 'aliases': ['Waldy and Bendy']},
    'The Harry Hill Show': {'id': 'the-harry-hill-show', 'appleId': 1742178595},
    "Josh Widdicombe's Archive of Pop Culture": {'id': 'josh-widdicombes-archive-of-pop-culture', 'appleId': 1863943807, 'aliases': ['Archive of Pop Culture']},
    'The Reith Lectures': {'id': 'the-reith-lectures', 'appleId': 318705261, 'aliases': ['Reith Lectures']},
    'Everything Is Fake': {'id': 'everything-is-fake', 'appleId': 1728044298, 'aliases': ['Everything Is Fake (And Nobody Cares)']},
    'About the Girls': {
        'id': 'about-the-girls', 'name': 'About the Girls', 'author': 'BBC Sounds', 'genre': 'Society & Culture',
        'artwork': 'https://ichef.bbci.co.uk/images/ic/400x400/p0nb9c3f.jpg', 'aliases': [],
        'resolution': 'unresolved', 'resolutionNote': 'bbc-sounds-only:no-public-rss',
    },
    'In Our Time': {'id': 'in-our-time', 'appleId': 73330895},
    'Autocracy in America': {'id': 'autocracy-in-america', 'appleId': 1763234285},
    'Stuff Matters with Ed Conway': {'id': 'stuff-matters', 'appleId': 1563573558, 'aliases': ['Stuff Matters']},
    'The Walkers: The real Salt Path': {'id': 'the-walkers', 'appleId': 1887499486, 'aliases': ['The Walkers']},
    "Bram Stoker's Dracula": {
        'id': 'bram-stokers-dracula', 'name': "Bram Stoker's Dracula", 'author': 'Audible Originals', 'genre': 'Drama',
        'artwork': 'https://m.media-amazon.com/images/I/51nLhYS-rhL._SL500_.jpg',
        'aliases': ["Bram Stoker's Dracula (Audible)"],
        'resolution': 'unresolved', 'resolutionNote': 'audible-original:no-public-rss',
    },
    'Pride and Prejudice': {
        'id': 'pride-and-prejudice', 'name': 'Pride and Prejudice', 'author': 'Audible Originals', 'genre': 'Drama',
        'artwork': 'https://m.media-amazon.com/images/I/518WZRzMndL._SL500_.jpg',
        'aliases': ['Pride and Prejudice (Audible)'],
        'resolution': 'unresolved', 'resolutionNote': 'audible-original:no-public-rss',
    },
    'Exoplanet': {
        'id': 'exoplanet', 'name': 'Exoplanet', 'author': 'Audible Originals · Andy Weir', 'genre': 'Drama',
        'artwork': 'https://m.media-amazon.com/images/I/51QMmltt5IL._SL500_.jpg',
        'aliases': ['Exoplanet (Audible)'],
        'resolution': 'unresolved', 'resolutionNote': 'audible-original:no-public-rss',
    },
    'The School Run': {
        'id': 'the-school-run', 'name': 'The School Run', 'author': 'BBC Sounds', 'genre': 'Drama',
        'artwork': None, 'aliases': [],
        'resolution': 'unresolved', 'resolutionNote': 'bbc-sounds-only:no-public-rss',
    },
    "Key Changes: Radio 3's Essential History of Classical Music": {
        'id': 'key-changes', 'name': "Key Changes: Radio 3's Essential History of Classical Music", 'author': 'BBC Radio 3', 'genre': 'Music',
        'artwork': 'https://ichef.bbci.co.uk/images/ic/400x400/p0n6kcc9.jpg',
        'aliases': ['Key Changes'],
        'resolution': 'unresolved', 'resolutionNote': 'bbc-sounds-only:no-public-rss',
    },
    'Tocqueville Road Trip from The Economist': {'id': 'tocqueville-road-trip', 'appleId': 1896918330, 'aliases': ['Tocqueville Road Trip']},
    'Real Vikings': {'id': 'real-vikings', 'appleId': 1876255143},
    'Better Known': {'id': 'better-known', 'appleId': 1302791677},
    'Our Copa': {'id': 'our-copa', 'appleId': 1896874897},
}

def norm(s):
    s = unicodedata.normalize('NFKC', s).lower().replace('&', 'and')
    return re.sub(r'[^0-9a-z\u4e00-\u9fff]+', '', s)

def slug(s):
    s = unicodedata.normalize('NFKD', s).encode('ascii', 'ignore').decode().lower()
    return re.sub(r'[^a-z0-9]+', '-', s).strip('-')

def now_iso():
    return datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat().replace('+00:00', 'Z')

def lookup_apple(apple_id):
    last = None
    for country in ('us', 'gb'):
        u = 'https://itunes.apple.com/lookup?' + urllib.parse.urlencode({'id': apple_id, 'entity': 'podcast', 'country': country})
        try:
            req = urllib.request.Request(u, headers={'User-Agent': 'MyTranscript/0.1'})
            with urllib.request.urlopen(req, timeout=25) as r:
                res = json.load(r).get('results', [])
            hit = next((x for x in res if x.get('wrapperType') == 'track' and x.get('kind') == 'podcast' and x.get('collectionId') == apple_id), None)
            if hit:
                return hit, country
        except Exception as e:
            last = e
    raise RuntimeError(f'Apple lookup failed for {apple_id}: {last}')

def add_alias(show, alias):
    if not alias or alias == show['name']:
        return
    als = show.setdefault('aliases', [])
    if alias not in als and norm(alias) != norm(show['name']):
        als.append(alias)

def build_apple_show(spec):
    hit, country = lookup_apple(spec['appleId'])
    return {
        'id': spec['id'],
        'name': spec.get('name') or hit['collectionName'],
        'language': 'en',
        'aliases': list(spec.get('aliases') or []),
        'feedUrl': hit['feedUrl'],
        'artwork': hit.get('artworkUrl600') or hit.get('artworkUrl100'),
        'author': hit.get('artistName') or '',
        'genre': hit.get('primaryGenreName') or '',
        'episodeCount': hit.get('trackCount') or 0,
        'appleId': spec['appleId'],
        'appleName': hit['collectionName'],
        'appleUrl': hit.get('collectionViewUrl') or f"https://podcasts.apple.com/{country}/podcast/id{spec['appleId']}",
        'resolution': 'apple',
        'resolutionNote': f"{country}:{hit['collectionName']}:base:{spec['appleId']}",
    }

def build_direct_show(spec):
    return {
        'id': spec['id'],
        'name': spec['name'],
        'language': 'en',
        'aliases': list(spec.get('aliases') or []),
        'feedUrl': spec.get('feedUrl'),
        'artwork': spec.get('artwork'),
        'author': spec.get('author') or '',
        'genre': spec.get('genre') or '',
        'episodeCount': spec.get('episodeCount') or 0,
        'appleId': spec.get('appleId'),
        'appleName': spec.get('appleName'),
        'appleUrl': spec.get('appleUrl'),
        'resolution': spec.get('resolution') or 'unresolved',
        'resolutionNote': spec.get('resolutionNote') or '',
    }

def main():
    d = json.load(open(PATH, encoding='utf-8'))
    shows = d['shows']
    by_norm = {}
    for s in shows:
        by_norm.setdefault(norm(s['name']), s)
        for a in s.get('aliases') or []:
            by_norm.setdefault(norm(a), s)

    created = []
    for _, entries in SECTIONS:
        for listed, key in entries:
            if key in NEW_SPECS and norm(key) not in by_norm:
                spec = NEW_SPECS[key]
                s = build_apple_show(spec) if spec.get('appleId') else build_direct_show(spec)
                shows.append(s)
                by_norm[norm(s['name'])] = s
                for a in s.get('aliases') or []:
                    by_norm[norm(a)] = s
                created.append(s)
            elif key not in NEW_SPECS and norm(key) not in by_norm:
                raise SystemExit(f'Unknown show key not in archive or specs: {key} / {listed}')

    for _, entries in SECTIONS:
        for listed, key in entries:
            s = by_norm.get(norm(key))
            if not s:
                raise SystemExit(f'Unresolved key: {key}')
            add_alias(s, listed)

    list_sections = []
    total = 0
    for sec_name, entries in SECTIONS:
        sec_entries = []
        for listed, key in entries:
            s = by_norm.get(norm(key))
            sec_entries.append({'rank': None, 'name': listed, 'showId': s['id']})
            total += 1
        list_sections.append({'name': slug(sec_name), 'title': sec_name, 'ranked': False, 'entries': sec_entries})

    new_list = {
        'id': LIST_ID,
        'outlet': 'The Week',
        'year': 2026,
        'title': 'Best podcasts of 2026 by genre: from true crime to history',
        'url': URL,
        'language': 'en',
        'kind': 'unranked',
        'sourceType': 'genre_selection',
        'completeness': 'complete',
        'coverage': {'collected': total, 'total': total},
        'note': 'The Week 2026 年度按类型编辑精选（2026-12-28 发布），覆盖过去一年左右的节目；原文无排名，按 8 个原始类别分组。',
        'sections': list_sections,
    }
    existing_idx = next((i for i, l in enumerate(d['lists']) if l['id'] == LIST_ID), None)
    if existing_idx is None:
        d['lists'].insert(0, new_list)
    else:
        d['lists'][existing_idx] = new_list
    d['generatedAt'] = now_iso()
    json.dump(d, open(PATH, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    json.dump(d, open('assets/year-end-lists.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    print('created shows:', len(created))
    for s in created:
        print('  NEW', s['id'], '|', s['name'], '|', s['resolution'], '| feed=' + str(bool(s.get('feedUrl'))))
    print('entries', total, 'lists', len(d['lists']), 'shows', len(d['shows']))
    print('sourceTypes', {k: sum(1 for l in d['lists'] if l.get('sourceType') == k) for k in sorted({l.get('sourceType') for l in d['lists']})})
    print('subscribable entries', sum(1 for l in d['lists'] for sec in l['sections'] for e in sec['entries'] if e.get('showId') and next((s for s in d['shows'] if s['id'] == e['showId']), {}).get('feedUrl')))

if __name__ == '__main__':
    main()
