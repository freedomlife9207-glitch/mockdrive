// Runs MockDrive's own downloadArea + planRoutes against a local map extract (from tools/extract.py),
// answering the app's Overpass queries from the file instead of the internet.
//   node tools/plan.mjs webapp/src.html all.json builtin.json [centres.json  {name:[lat,lon]}]
import fs from "fs"; import vm from "vm";
const [,, SRC, ALL, OUT] = process.argv;
const src = fs.readFileSync(SRC, "utf8");
const line = start => src.split("\n").find(l => l.startsWith(start));
const from = src.indexOf("/* ================= geo"), to = src.indexOf("async function prepareCentre");
if (from < 0 || to < 0) throw new Error("markers not found in src.html");
const code = line("const SIGNS_ROUTES") + "\nvar sleep=()=>Promise.resolve();\n" + src.slice(from, to);
const A = JSON.parse(fs.readFileSync(ALL, "utf8"));
const rad = d => d * Math.PI / 180;
const dm = (a, b, c, d) => Math.hypot((d - b) * Math.cos(rad((a + c) / 2)) * 111320, (c - a) * 110540);
const cOf = e => e.center || e;
const bbox = q => q.match(/\(([-\d.]+),([-\d.]+),([-\d.]+),([-\d.]+)\)/).slice(1).map(Number);
const inBox = ([s, w, n, e], p) => p.lat >= s && p.lat <= n && p.lon >= w && p.lon <= e;
const around = (q, r) => { const m = q.match(/around:\d+,([-\d.]+),([-\d.]+)/); return e => dm(+m[1], +m[2], cOf(e).lat, cOf(e).lon) < r };
function fake(q) {
  if (q.includes("traffic_signals")) { const b = bbox(q); return [...A.feats, ...A.schools].filter(e => inBox(b, cOf(e))) }
  if (q.includes("parking_space")) { const n = around(q, 4500); return [...A.parkways, ...A.shopways, ...A.spaces].filter(n) }
  if (q.includes('way["highway"')) { const b = bbox(q); return A.roads.filter(r => r.geometry.some(p => inBox(b, p))) }
  const n = around(q, 4500), far = around(q, 15000);
  return [...A.shopnodes.filter(n), ...A.parknodes.filter(n), ...A.places.filter(far)];
}
const ctx = { console, Math, JSON, Date, Promise, setTimeout, clearTimeout, Map, Set, Float64Array, Int32Array, Uint8Array, Array, Object, Number, String, Error, AbortController, encodeURIComponent, parseInt, parseFloat };
vm.createContext(ctx);
const mem = {};
Object.assign(ctx, { __fake: fake, store: { get: k => mem[k] ?? null, set: (k, v) => { mem[k] = v } } });
vm.runInContext(code + "\n;overpass=async(q)=>__fake(q);", ctx);
const C = process.argv[5] ? JSON.parse(fs.readFileSync(process.argv[5], "utf8")) : { "Edinburgh (Currie)": [55.8999009, -3.3078134], "Edinburgh (Musselburgh)": [55.9427799, -3.0672137] };
const out = {};
for (const [name, home] of Object.entries(C)) {
  ctx.__h = home; ctx.__n = name;
  const r = await vm.runInContext(`(async()=>{const D=await downloadArea(__h,()=>{});const set=await planRoutes(__n,D,()=>{});delete D._g;delete D._f;return {D,set}})()`, ctx);
  console.log(name, "ways", r.D.ways.length, "car parks", r.D.cps.length, "signals", r.D.feat.sig.length, "crossings", r.D.feat.cross.length, "stops", r.D.feat.stop.length, "schools", r.D.feat.sch.length);
  console.log("  car parks:", r.D.cps.map(c => `${c.name} (q${c.q}, ${c.area}m², ${c.bays} bays)`).join("; "));
  for (const x of r.set.routes) { const f = x.leg.feat;
    console.log(`  #${x.n} ${(x.leg.seconds / 60 + 4).toFixed(0)}min ${(x.leg.length / 1000).toFixed(1)}km cp:${x.cpName} q${x.cpq.q} lights:${f.sig.length} cross:${f.cross.length} stop:${f.stop.length} school:${f.sch.length} pp:${x.pp.length}${x.signs ? " signs→" + x.signs.place : ""}`) }
  out[name] = r;
}
fs.writeFileSync(OUT, JSON.stringify(out));
console.log("bytes", fs.statSync(OUT).size);
