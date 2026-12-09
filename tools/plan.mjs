// Runs MockDrive's own downloadArea + planRoutes against the local map extract.
import fs from "fs"; import vm from "vm";
const [,, SRC, ALL, OUT] = process.argv;
const lines = fs.readFileSync(SRC, "utf8").split("\n");
const code = lines.slice(58, 60).join("\n") + "\n" + lines.slice(67, 204).join("\n");
const A = JSON.parse(fs.readFileSync(ALL, "utf8"));
const rad = d => d * Math.PI / 180;
const dm = (a, b, c, d) => { const x = (d - b) * Math.cos(rad((a + c) / 2)) * 111320, y = (c - a) * 110540; return Math.hypot(x, y) };
function fake(q) {
  if (q.includes('way["highway"')) {
    const [s, w, n, e] = q.match(/\(([-\d.]+),([-\d.]+),([-\d.]+),([-\d.]+)\)/).slice(1).map(Number);
    return A.roads.filter(r => r.geometry.some(p => p.lat >= s && p.lat <= n && p.lon >= w && p.lon <= e));
  }
  const [, la, lo] = q.match(/around:4500,([-\d.]+),([-\d.]+)/).map(Number);
  return A.pois.filter(p => { const c = p.center || p; const d = dm(la, lo, c.lat, c.lon); return p.tags.place ? d < 15000 : d < 4500 });
}
const ctx = { console, Math, JSON, Date, Promise, setTimeout, clearTimeout, Map, Set, Float64Array, Int32Array, Uint8Array, Array, Object, Number, String, Error, AbortController, encodeURIComponent };
vm.createContext(ctx);
vm.runInContext(code + "\n;overpass=async(q)=>__fake(q);", Object.assign(ctx, { __fake: fake, sleep: () => Promise.resolve() }));
vm.runInContext("var sleep=()=>Promise.resolve();", ctx);
const C = { "Edinburgh (Currie)": [55.8999009, -3.3078134], "Edinburgh (Musselburgh)": [55.9427799, -3.0672137] };
const out = {};
for (const [name, home] of Object.entries(C)) {
  ctx.__h = home; ctx.__n = name;
  const r = await vm.runInContext(`(async()=>{const D=await downloadArea(__h,()=>{});const set=await planRoutes(__n,D,()=>{});delete D._g;return {D,set}})()`, ctx);
  const st = r.set.routes.map(x => `#${x.n} ${(x.leg.seconds / 60 + 4).toFixed(0)}min ${(x.leg.length / 1000).toFixed(1)}km pp:${x.pp.length} cp:${x.cpName}${x.signs ? " signs→" + x.signs.place : ""}`);
  console.log(name, "ways", r.D.ways.length, "carparks", r.D.cps.length, "places", r.D.places.length, "\n " + st.join("\n "));
  out[name] = r;
}
fs.writeFileSync(OUT, JSON.stringify(out));
console.log("bytes", fs.statSync(OUT).size);
