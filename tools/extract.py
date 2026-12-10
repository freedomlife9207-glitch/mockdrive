# Pulls everything MockDrive needs out of an OpenStreetMap .osm.pbf extract,
# in the same shape the Overpass API returns, so the app's own code can plan routes from it.
#   python3 tools/extract.py Edinburgh.osm.pbf all.json
import osmium, json, sys, re

f, out = sys.argv[1], sys.argv[2]
HW = set("trunk trunk_link primary primary_link secondary secondary_link tertiary tertiary_link "
         "unclassified residential living_street".split())
KEEP = ('highway', 'name', 'ref', 'maxspeed', 'oneway', 'junction', 'access', 'motor_vehicle', 'service')
GREEN = {('leisure', 'park'), ('leisure', 'recreation_ground'), ('leisure', 'golf_course'), ('landuse', 'grass'),
         ('landuse', 'recreation_ground'), ('landuse', 'forest'), ('natural', 'wood'), ('landuse', 'meadow'),
         ('leisure', 'common'), ('landuse', 'cemetery')}
r6 = lambda v: round(v, 6)


def tags(t, keys):
    return {k: t.get(k) for k in keys if t.get(k)}


class H(osmium.SimpleHandler):
    def __init__(s):
        super().__init__()
        s.roads, s.shopnodes, s.shopways, s.parknodes, s.parkways = [], [], [], [], []
        s.spaces, s.places, s.feats, s.schools = [], [], [], []
        s.green, s.water, s.rivers = [], [], []

    def node(s, o):
        if not o.location.valid():
            return
        t, la, lo = o.tags, r6(o.location.lat), r6(o.location.lon)
        base = {'type': 'node', 'id': o.id, 'lat': la, 'lon': lo}
        if t.get('shop') == 'supermarket':
            s.shopnodes.append({**base, 'tags': tags(t, ('shop', 'name', 'brand'))})
        if t.get('amenity') == 'parking':
            s.parknodes.append({**base, 'tags': tags(t, ('amenity', 'access', 'capacity', 'name'))})
        if t.get('amenity') == 'parking_space':
            s.spaces.append({**base, 'tags': {'amenity': 'parking_space'}})
        if re.match(r'^(city|town|village|suburb)$', t.get('place', '')) and t.get('name'):
            s.places.append({**base, 'tags': {'place': t['place'], 'name': t['name']}})
        if t.get('highway') in ('traffic_signals', 'crossing', 'stop'):
            s.feats.append({**base, 'tags': tags(t, ('highway', 'crossing'))})
        if t.get('amenity') == 'school':
            s.schools.append({**base, 'tags': tags(t, ('amenity', 'name'))})

    def way(s, o):
        t, hw = o.tags, o.tags.get('highway')
        try:
            g = [(r6(n.lat), r6(n.lon)) for n in o.nodes]
        except osmium.InvalidLocationError:
            return
        if len(g) < 2:
            return
        ok = hw in HW or (hw == 'service' and (t.get('service') == 'parking_aisle' or
                                               ('service' not in t and t.get('access') not in ('private', 'no'))))
        geom = [{'lat': a, 'lon': b} for a, b in g]
        if ok:
            s.roads.append({'type': 'way', 'id': o.id, 'tags': {k: t[k] for k in KEEP if k in t},
                            'nodes': [n.ref for n in o.nodes], 'geometry': geom})
        closed = o.nodes[0].ref == o.nodes[-1].ref
        if not closed:
            if t.get('waterway') in ('river', 'canal'):
                s.rivers.append(g)
            return
        c = {'lat': r6(sum(p[0] for p in g) / len(g)), 'lon': r6(sum(p[1] for p in g) / len(g))}
        if t.get('shop') == 'supermarket':
            s.shopways.append({'type': 'way', 'id': o.id, 'center': c, 'geometry': geom,
                               'tags': tags(t, ('shop', 'name', 'brand'))})
        if t.get('amenity') == 'parking':
            s.parkways.append({'type': 'way', 'id': o.id, 'center': c, 'geometry': geom,
                               'tags': tags(t, ('amenity', 'access', 'capacity', 'name', 'parking'))})
        if t.get('amenity') == 'parking_space':
            s.spaces.append({'type': 'way', 'id': o.id, 'center': c, 'tags': {'amenity': 'parking_space'}})
        if t.get('amenity') == 'school':
            s.schools.append({'type': 'way', 'id': o.id, 'center': c, 'tags': tags(t, ('amenity', 'name'))})
        if re.match(r'^(city|town|village|suburb)$', t.get('place', '')) and t.get('name'):
            s.places.append({'type': 'way', 'id': o.id, 'center': c, 'tags': {'place': t['place'], 'name': t['name']}})
        if any((k, t.get(k)) in GREEN for k in ('leisure', 'landuse', 'natural')):
            s.green.append(g)
        elif t.get('natural') == 'water' or t.get('waterway') == 'riverbank' or t.get('landuse') == 'reservoir':
            s.water.append(g)


h = H()
h.apply_file(f, locations=True, idx='flex_mem')
res = {k: getattr(h, k) for k in ('roads', 'shopnodes', 'shopways', 'parknodes', 'parkways', 'spaces', 'places',
                                   'feats', 'schools', 'green', 'water', 'rivers')}
print({k: len(v) for k, v in res.items()})
json.dump(res, open(out, 'w'))
