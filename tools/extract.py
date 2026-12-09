import osmium,json,sys,re
f,out=sys.argv[1],sys.argv[2]
HW=set("trunk trunk_link primary primary_link secondary secondary_link tertiary tertiary_link unclassified residential living_street".split())
KEEP=('highway','name','ref','maxspeed','oneway','junction','access','motor_vehicle','service')
GREEN={('leisure','park'),('leisure','recreation_ground'),('leisure','golf_course'),('landuse','grass'),('landuse','recreation_ground'),('landuse','forest'),('natural','wood'),('landuse','meadow'),('leisure','common'),('landuse','cemetery')}
r6=lambda v:round(v,6)
class H(osmium.SimpleHandler):
    def __init__(s):
        super().__init__();s.roads=[];s.pois=[];s.green=[];s.water=[];s.rivers=[]
    def poi(s,o,c):
        t=o.tags
        if t.get('shop')=='supermarket' or t.get('amenity')=='parking':
            s.pois.append({'center':{'lat':c[0],'lon':c[1]},'tags':{k:t.get(k) for k in('shop','amenity','name','brand','access') if t.get(k)}})
        if 'place' in t and re.match(r'^(city|town|village|suburb)$',t.get('place','')) and t.get('name'):
            s.pois.append({'lat':c[0],'lon':c[1],'tags':{'place':t['place'],'name':t['name']}})
    def node(s,o):
        if not o.location.valid():return
        s.poi(o,(r6(o.location.lat),r6(o.location.lon)))
    def way(s,o):
        t=o.tags;hw=t.get('highway')
        try:g=[(r6(n.lat),r6(n.lon)) for n in o.nodes]
        except osmium.InvalidLocationError:return
        if len(g)<2:return
        ok=hw in HW or (hw=='service' and (t.get('service')=='parking_aisle' or ('service' not in t and t.get('access') not in('private','no'))))
        if ok:
            s.roads.append({'id':o.id,'tags':{k:t[k] for k in KEEP if k in t},'nodes':[n.ref for n in o.nodes],'geometry':[{'lat':a,'lon':b} for a,b in g]})
        closed=o.nodes[0].ref==o.nodes[-1].ref
        if closed:
            c=(r6(sum(p[0] for p in g)/len(g)),r6(sum(p[1] for p in g)/len(g)))
            s.poi(o,c)
            if any((k,t.get(k)) in GREEN for k in('leisure','landuse','natural')):s.green.append(g)
            elif t.get('natural')=='water' or t.get('waterway')=='riverbank' or t.get('landuse')=='reservoir':s.water.append(g)
        elif t.get('waterway') in('river','canal'):s.rivers.append(g)
h=H();h.apply_file(f,locations=True,idx='flex_mem')
print(len(h.roads),len(h.pois),len(h.green),len(h.water),len(h.rivers))
json.dump({'roads':h.roads,'pois':h.pois,'green':h.green,'water':h.water,'rivers':h.rivers},open(out,'w'))
