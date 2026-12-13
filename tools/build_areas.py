# Builds one downloadable route pack per test centre from a UK OpenStreetMap file.
#   python3 tools/build_areas.py maps_dir centres_found.json out_dir [name filter]
# maps_dir holds the Geofabrik region files (scotland.osm.pbf, wales.osm.pbf, north-east.osm.pbf, ...),
# or one file for every centre: pass a .pbf instead of a folder.
# For each centre: cut out the roads within 16 km, pull out what MockDrive needs (extract.py),
# plan 10 routes with the app's own code (plan.mjs), add parks/water (bg.mjs), gzip.
import json, sys, os, re, math, subprocess, gzip, time, shutil
maps, cj, outd = sys.argv[1:4]
REG = {'Scotland': 'scotland', 'Wales': 'wales', 'North East England': 'north-east', 'North West England': 'north-west',
       'Yorkshire and the Humber': 'yorkshire-and-the-humber', 'East Midlands': 'east-midlands', 'West Midlands': 'west-midlands',
       'East of England': 'east', 'London': 'greater-london', 'South East England': 'south-east', 'South West England': 'south-west'}
def src_for(n):
    if maps.endswith('.pbf'): return maps
    f = C[n].get('file') or REG[C[n]['region']]
    return os.path.join(maps, f + '.osm.pbf')
flt = sys.argv[4] if len(sys.argv) > 4 else None
T = os.path.dirname(os.path.abspath(__file__)); SRC = os.path.join(T, '..', 'webapp', 'src.html')
C = json.load(open(cj)); os.makedirs(outd, exist_ok=True)
work = '/tmp/mdwork-' + str(os.getpid()); os.makedirs(work, exist_ok=True)
slug = lambda n: re.sub(r'-+', '-', re.sub(r'[^a-z0-9]+', '-', n.lower())).strip('-')
names = [n for n in C if (not flt or re.search(flt, n, re.I)) and not os.path.exists(os.path.join(outd, slug(n) + '.json.gz'))]
print(len(names), 'centres to build', flush=True)
R = 16000
if os.environ.get('REVERSE'): names.reverse()          # a second worker can run from the other end
for n in names:                                         # one area per pass: osmium needs ~2 GB for each cut
    if os.path.exists(os.path.join(outd, slug(n) + '.json.gz')): continue
    batch = [n]
    la, lo = C[n]['lat'], C[n]['lon']; dla = R / 110540; dlo = R / (111320 * math.cos(math.radians(la)))
    t0 = time.time()
    pre = C[n].get('file') == slug(n)                   # already cut to this centre's box (England): use it as it is
    try:
        if pre: raise StopIteration
        subprocess.run(['osmium', 'extract', '-b', f'{lo-dlo},{la-dla},{lo+dlo},{la+dla}', '-s', 'simple', '--overwrite',
                        '-o', f'{work}/{slug(n)}.osm.pbf', src_for(n)], check=True, capture_output=True)
    except StopIteration:
        pass
    except Exception as e:
        print(f'  FAIL {n}: cut failed {e}', flush=True); continue
    for n in batch:
        s = slug(n); a = src_for(n) if pre else f'{work}/{s}.osm.pbf'; t1 = time.time()
        try:
            subprocess.run(['python3', os.path.join(T, 'extract.py'), a, work + '/all.json'], check=True, capture_output=True)
            json.dump({n: [C[n]['lat'], C[n]['lon']]}, open(work + '/c.json', 'w'))
            r = subprocess.run(['node', os.path.join(T, 'plan.mjs'), SRC, work + '/all.json', work + '/p.json', work + '/c.json'], capture_output=True, text=True, timeout=900)
            if r.returncode: raise RuntimeError(r.stderr[-400:])
            subprocess.run(['node', os.path.join(T, 'bg.mjs'), work + '/all.json', work + '/p.json', work + '/f.json'], check=True, capture_output=True)
            raw = open(work + '/f.json', 'rb').read(); d = json.loads(raw)[n]
            with gzip.open(os.path.join(outd, s + '.json.gz'), 'wb', 9) as g: g.write(raw)
            rs = d['set']['routes']
            info = {'n': len(rs), 'cps': len(d['D']['cps']), 'lights': sum(len(x['leg']['feat']['sig']) for x in rs), 'kb': os.path.getsize(os.path.join(outd, s + '.json.gz')) // 1024}
            print(f'  ok  {n}: {info} {time.time()-t1:.0f}s', flush=True)
        except Exception as e:
            print(f'  FAIL {n}: {str(e)[-300:]}', flush=True)
        finally:
            if not pre and os.path.exists(a): os.remove(a)
