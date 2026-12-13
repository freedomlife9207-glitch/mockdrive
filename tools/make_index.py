# Writes index.json for the route packs: which centres have a pack, its size and where the centre is.
#   python3 tools/make_index.py centres_found.json packs_dir
import json, os, re, sys, gzip
cj, d = sys.argv[1:3]; C = json.load(open(cj))
slug = lambda n: re.sub(r'-+', '-', re.sub(r'[^a-z0-9]+', '-', n.lower())).strip('-')
idx = {}
for n, c in sorted(C.items()):
    f = os.path.join(d, slug(n) + '.json.gz')
    if os.path.exists(f):
        idx[n] = {'r': c['region'], 'kb': max(1, os.path.getsize(f) // 1024), 'lat': c['lat'], 'lon': c['lon'], 'v': 1, **({'a': 1} if c.get('how') == 'town' else {})}
json.dump(idx, open(os.path.join(d, 'index.json'), 'w'), separators=(',', ':'))
print(len(idx), 'packs in index')
