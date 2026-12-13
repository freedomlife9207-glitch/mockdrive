# Finds each car test centre in an OpenStreetMap file and matches it to MockDrive's list of names.
#   python3 tools/findcentres.py uk.osm.pbf data/centres.ts out.json
import osmium, re, sys, json, unicodedata, math
pbf, ts, out = sys.argv[1:4]
only = sys.argv[4] if len(sys.argv) > 4 else None     # e.g. 'Scotland': match only that region's centres
src = open(ts).read()
block = re.search(r'const R[^=]*=\s*\{([\s\S]*?)\n\};', src).group(1)
names = []
for reg, body in re.findall(r'(?:"([^"]+)"|(\w+)):\s*\[([^\]]*)\]', block) and [(a or b, c) for a, b, c in re.findall(r'(?:"([^"]+)"|(\w+)):\s*\[([^\]]*)\]', block)]:
    for n in re.findall(r'"([^"]+)"', body):
        if not only or re.fullmatch(only, reg): names.append((n, reg))
TC = re.compile(r'(driving )?test(ing)? (centre|center)|DVSA', re.I)
SKIP = re.compile(r'theory|pearson|vehicle test|pound|MOT|HGV|LGV|PCV|motorcycle|MPTC|ATF|enforcement|weighbridge|check ?site', re.I)
class H(osmium.SimpleHandler):
    def __init__(s):
        super().__init__(); s.tc = []; s.places = []
    def add(s, t, la, lo):
        n = t.get('name', '')
        if t.get('place') in ('city', 'town', 'village', 'suburb', 'quarter', 'neighbourhood') and n:
            s.places.append((n, t.get('place'), la, lo))
            for k in ('name:en', 'alt_name', 'official_name'):
                if t.get(k): s.places.append((t.get(k), t.get('place'), la, lo))
        if (TC.search(n) or 'Driver and Vehicle Standards' in t.get('operator', '') or t.get('operator', '') == 'DVSA') and not SKIP.search(n):
            s.tc.append((n, t.get('addr:postcode', ''), la, lo))
    def node(s, o):
        if o.tags.get('name') or o.tags.get('operator'):
            s.add(o.tags, o.location.lat, o.location.lon)
    def area(s, o):
        if not (o.tags.get('name') or o.tags.get('operator')):
            return
        try:
            ring = next(iter(o.outer_rings())); p = [(x.lat, x.lon) for x in ring]
            s.add(o.tags, sum(a for a, b in p) / len(p), sum(b for a, b in p) / len(p))
        except Exception:
            pass
h = H(); h.apply_file(pbf, locations=True, idx='flex_mem')
norm = lambda s: re.sub(r'[^a-z0-9 ]', ' ', unicodedata.normalize('NFKD', s.lower().replace("'", '').replace('’', ''))).split()
STOP = set('driving test centre center dvsa the road london glasgow and on st'.split())
res, miss = {}, []
for n, reg in names:
    toks = [t for t in norm(n) if t not in ('london',)]
    best, bs = None, 0
    for tn, pc, la, lo in h.tc:
        tt = set(norm(tn))
        sc = sum(1 for t in toks if t in tt)
        if toks and toks[0] in tt: sc += 1          # the town name matters most
        if sc > bs: best, bs = (tn, pc, la, lo), sc
    CITY = {'london', 'manchester', 'liverpool', 'leeds', 'glasgow', 'gwent'}
    base = norm(n.split('(')[0]); paren = [t for t in norm(n[n.find('('):]) if t not in CITY] if '(' in n else []
    need = paren if paren else base                    # "Birmingham (Shirley)" must say Shirley; "Barnet (London)" must say Barnet
    good = [c for c in h.tc if all(t in set(norm(c[0])) for t in need)]
    if good:
        best = max(good, key=lambda c: sum(1 for t in toks if t in set(norm(c[0])))); bs = sum(1 for t in toks if t in set(norm(best[0]))) + 1
    ok = bool(good)
    if ok:
        res[n] = {'region': reg, 'lat': round(best[2], 6), 'lon': round(best[3], 6), 'how': 'osm', 'osm': best[0], 'pc': best[1], 'score': bs}
    else:
        town = toks[0] if toks else ''
        pl = [p for p in h.places if norm(p[0]) == [town] or ' '.join(norm(p[0])) == ' '.join(norm(n.split('(')[0]))]
        rank = {'city': 0, 'town': 1, 'suburb': 2, 'village': 3, 'quarter': 4, 'neighbourhood': 5}
        full = ' '.join(norm(n.split('(')[0]))
        pl.sort(key=lambda p: (' '.join(norm(p[0])) != full, rank.get(p[1], 9)))
        if pl:
            tla, tlo = pl[0][2], pl[0][3]
            km = lambda la, lo: 111.2 * math.hypot(la - tla, (lo - tlo) * math.cos(math.radians(tla)))
            used = {(v['lat'], v['lon']) for v in res.values()}
            near = sorted((km(la, lo), tn, la, lo) for tn, pc, la, lo in h.tc if km(la, lo) < 3.5 and (not tn or re.search(r'driv|DVSA|DVLA', tn, re.I)) and (round(la, 6), round(lo, 6)) not in used)
            if near:      # a test centre in OSM close to the town, even if its name doesn't say which one
                res[n] = {'region': reg, 'lat': round(near[0][2], 6), 'lon': round(near[0][3], 6), 'how': 'near', 'osm': near[0][1], 'km': round(near[0][0], 1)}
            else:
                res[n] = {'region': reg, 'lat': round(tla, 6), 'lon': round(tlo, 6), 'how': 'town', 'osm': pl[0][0]}
        miss.append((n, reg, best[0] if best else None, bs))
json.dump(res, open(out, 'w'), indent=0)
print('near:', sum(1 for v in res.values() if v['how'] == 'near'));print('test centres in OSM:', len(h.tc), '| matched:', sum(1 for v in res.values() if v['how'] == 'osm'), '| town only:', sum(1 for v in res.values() if v['how'] == 'town'), '| none:', len(names) - len(res))
for m in miss: print('  not matched:', m)
