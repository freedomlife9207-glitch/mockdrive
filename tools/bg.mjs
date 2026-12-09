// Adds parks/woods, lakes and rivers around each centre for MockDrive's own map, and rounds numbers.
import fs from "fs";
const [,, ALL, IN, OUT] = process.argv;
const A = JSON.parse(fs.readFileSync(ALL, "utf8")), B = JSON.parse(fs.readFileSync(IN, "utf8"));
const rad = d => d * Math.PI / 180;
function dp(pts, tol, P) { if (pts.length < 3) return pts; const xy = pts.map(P); const keep = new Uint8Array(pts.length); keep[0] = keep[pts.length - 1] = 1;
  const st = [[0, pts.length - 1]]; while (st.length) { const [a, b] = st.pop(); let m = -1, md = tol; const [ax, ay] = xy[a], [bx, by] = xy[b], dx = bx - ax, dy = by - ay, L = Math.hypot(dx, dy) || 1;
    for (let i = a + 1; i < b; i++) { const d = (dx || dy) ? Math.abs(dy * (xy[i][0] - ax) - dx * (xy[i][1] - ay)) / L : Math.hypot(xy[i][0] - ax, xy[i][1] - ay); if (d > md) { md = d; m = i } } if (m > 0) { keep[m] = 1; st.push([a, m], [m, b]) } }
  return pts.filter((_, i) => keep[i]) }
const area = xy => { let s = 0; for (let i = 0; i < xy.length; i++) { const a = xy[i], b = xy[(i + 1) % xy.length]; s += a[0] * b[1] - b[0] * a[1] } return Math.abs(s / 2) };
for (const [name, r] of Object.entries(B)) {
  const [la, lo] = r.D.home, cl = Math.cos(rad(la)), P = p => [(p[1] - lo) * cl * 111320, (p[0] - la) * 110540], R = 7000;
  const near = g => g.some(p => { const [x, y] = P(p); return Math.abs(x) < R && Math.abs(y) < R });
  const poly = (list, minA) => list.filter(near).filter(g => area(g.map(P)) > minA).map(g => dp(g, 4, P).map(p => [+p[0].toFixed(5), +p[1].toFixed(5)])).filter(g => g.length > 3);
  r.D.bg = { g: poly(A.green, 3000), w: poly(A.water, 800), r: A.rivers.filter(near).map(g => dp(g, 4, P).map(p => [+p[0].toFixed(5), +p[1].toFixed(5)])) };
  console.log(name, "green", r.D.bg.g.length, "water", r.D.bg.w.length, "rivers", r.D.bg.r.length);
}
const s = JSON.stringify(B, (k, v) => typeof v === "number" && !Number.isInteger(v) ? +v.toFixed(k === "cum" ? 1 : 6) : v);
fs.writeFileSync(OUT, s); console.log("bytes", s.length);
