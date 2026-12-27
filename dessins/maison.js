// Maison dessinée en perspective. T : couleurs de la saison.
function maison(T, yaw) {
    const S = 66, CX = 540, CY = 584, F = 0.46;
    const c = Math.cos(yaw), s = Math.sin(yaw), cf = Math.cos(F), sf = Math.sin(F);
    const rot = (p) => [p[0] * c + p[2] * s, p[1], -p[0] * s + p[2] * c];
    const pr = (p) => { const r = rot(p); return [CX + S * r[0], CY - S * r[1] * cf + S * r[2] * sf]; };
    const depth = (p) => rot(p)[2];
    const path = (ps) => 'M' + ps.map((p) => pr(p).map((v) => v.toFixed(1)).join(' ')).join('L') + 'Z';
    const mix = (h, k) => { const n = parseInt(h.slice(1), 16); const t = k < 0 ? 0 : 255, a = Math.abs(k);
      return 'rgb(' + [n >> 16, (n >> 8) & 255, n & 255].map((v) => Math.round(v + (t - v) * a)).join(',') + ')'; };
    const dim = T.night ? -0.52 : 0;
    const base = (h) => { if (!dim) return h; const m = mix(h, dim).match(/\d+/g).map(Number); return '#' + m.map((v) => v.toString(16).padStart(2, '0')).join(''); };
    const face = (out, n, ps, col, extra) => {
      const r = rot(n); if (r[2] * cf + r[1] * sf <= 0.001) return;
      const k = n[1] > 0.9 ? 0.06 : r[0] * 0.13 + r[2] * 0.05 - 0.07;
      out.push([path(ps), mix(base(col), k)]);
      (extra || []).forEach((q) => out.push([path(q[0]), q[1]]));
    };
    const box = (out, x0, x1, y0, y1, z0, z1, col, top, ex = {}) => {
      face(out, [0, 0, 1], [[x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]], col, ex.f);
      face(out, [0, 0, -1], [[x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0]], col, ex.b);
      face(out, [1, 0, 0], [[x1, y0, z0], [x1, y0, z1], [x1, y1, z1], [x1, y1, z0]], col, ex.r);
      face(out, [-1, 0, 0], [[x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]], col, ex.l);
      face(out, [0, 1, 0], [[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]], top || col);
    };
    const glass = T.night ? '#FFD37A' : '#5B7F99', wood = base('#7A4A2B');
    const wz = (x, y, w, h, z) => [[x, y, z], [x + w, y, z], [x + w, y + h, z], [x, y + h, z]];
    const wx = (z, y, w, h, x) => [[x, y, z], [x, y, z + w], [x, y + h, z + w], [x, y + h, z]];
    const roof = T.snow ? '#F6FAFD' : T.roof, wall = '#F1E9DC';
    const ground = [], objs = [];
    box(ground, -6, 6, -0.5, 0, -4.8, 4.8, '#9A8B78', T.lawn);
    ground.push([path([[3.1, 0, 1.8], [4.9, 0, 1.8], [4.9, 0, 4.8], [3.1, 0, 4.8]]), base(T.snow ? '#DCE5EC' : '#C9C3B8')]);
    ground.push([path([[-0.5, 0, 2], [0.5, 0, 2], [0.5, 0, 4.8], [-0.5, 0, 4.8]]), base(T.snow ? '#DCE5EC' : '#D8CFBF')]);
    const h = [];
    face(h, [0, 0, 1], wz(-3, 0, 6, 2.7, 2), wall, [[wz(-2.4, 0.7, 1.3, 1.2, 2), glass], [wz(-0.45, 0, 0.9, 1.9, 2), wood], [wz(1.1, 0.7, 1.3, 1.2, 2), glass]]);
    face(h, [0, 0, -1], wz(-3, 0, 6, 2.7, -2), wall, [[wz(-2.2, 0.2, 1.8, 1.8, -2), glass], [wz(0.9, 0.7, 1.3, 1.2, -2), glass]]);
    [1, -1].forEach((q) => face(h, [q, 0, 0], [[3 * q, 0, -2], [3 * q, 0, 2], [3 * q, 2.7, 2], [3 * q, 4.4, 0], [3 * q, 2.7, -2]], wall,
      [[wx(-0.5, 2.3, 1, 1, 3 * q), glass]].concat(q < 0 ? [[wx(-1.2, 0.6, 1.1, 1.1, -3), glass], [wx(0.3, 0.6, 1.1, 1.1, -3), glass]] : [])));
    const L = Math.hypot(1.7, 2);
    [1, -1].forEach((q) => face(h, [0, 2 / L, 1.7 / L * q], [[-3, 2.7, 2 * q], [3, 2.7, 2 * q], [3, 4.4, 0], [-3, 4.4, 0]], roof));
    const ch = '#A8705A';
    [1, -1].forEach((q) => { face(h, [0, 0, q], wz(-2, 4.15, 0.6, 1, 0.3 * q), ch);
      const x = q > 0 ? -1.4 : -2; face(h, [q, 0, 0], [[x, 4.15, -0.3], [x, 4.4, 0], [x, 4.15, 0.3], [x, 5.15, 0.3], [x, 5.15, -0.3]], ch); });
    face(h, [0, 1, 0], [[-2, 5.15, -0.3], [-1.4, 5.15, -0.3], [-1.4, 5.15, 0.3], [-2, 5.15, 0.3]], T.snow ? '#FFFFFF' : ch);
    objs.push([0, h]);
    const g = []; box(g, 3, 5.1, 0, 2, -1.4, 1.8, '#E3D8C7', T.snow ? '#F6FAFD' : '#8F8A83', { f: [[wz(3.3, 0, 1.5, 1.6, 1.8), base('#8C99A3')]] });
    objs.push([depth([4, 0, 0]), g]);
    const v = []; box(v, 3.4, 4.6, 0.12, 0.62, 2.1, 4.1, '#2D5C8A'); box(v, 3.5, 4.5, 0.62, 1.02, 2.5, 3.8, '#24394D', T.snow ? '#FFFFFF' : '#2D5C8A');
    objs.push([depth([4, 0, 3.1]), v]);
    const r = []; box(r, -4.6, -3.9, 0.08, 0.3, 3.0, 3.5, '#F2B233', '#4A5A6A'); objs.push([depth([-4.2, 0, 3.2]), r]);
    [[-5, 2.9, 1.1], [-4.9, -2.6, 1.3], [-1.6, -3.7, 1.1], [2.6, -3.7, 1.25], [-2.6, 3.6, 0.7], [5.4, -3.4, 0.9]].forEach((t) => {
      const [x, y] = pr([t[0], 0, t[1]]), k = S * t[2], o = [];
      const P = (a) => 'M' + a.map((q) => (x + q[0] * k).toFixed(1) + ' ' + (y - q[1] * k).toFixed(1)).join('L') + 'Z';
      const O = (a, b, r) => { const R = (r * k).toFixed(1), X = (x + a * k - r * k).toFixed(1), D = (2 * r * k).toFixed(1); return `M${X} ${(y - b * k).toFixed(1)}a${R} ${R} 0 1 0 ${D} 0a${R} ${R} 0 1 0 -${D} 0`; };
      o.push([P([[-0.08, 0], [0.08, 0], [0.08, 0.8], [-0.08, 0.8]]), base('#6A4A35')]);
      if (T.nu && t[2] < 1.2) {
        // Arbre sans feuilles : quelques branches.
        const br = (x0, y0, a, l, w) => { const x1 = x0 + l * Math.sin(a), y1 = y0 + l * Math.cos(a), q = w * 0.5; o.push([P([[x0 - q, y0], [x0 + q, y0], [x1 + q * 0.6, y1], [x1 - q * 0.6, y1]]), base('#6A4A35')]); if (l > 0.16) { br(x1, y1, a - 0.5, l * 0.68, w * 0.62); br(x1, y1, a + 0.45, l * 0.72, w * 0.62); } };
        br(0, 0.6, 0, 0.42, 0.13); br(0, 0.7, -0.75, 0.36, 0.08); br(0, 0.75, 0.75, 0.36, 0.08);
      } else if (T.winter || t[2] > 1.2) {
        o.push([P([[-0.62, 0.35], [0.62, 0.35], [0, 1.5]]) + P([[-0.48, 0.95], [0.48, 0.95], [0, 1.95]]), base('#2F5D50')]);
        o.push([P([[-0.2, 1.53], [0.2, 1.53], [0, 1.95]]) + (T.snow ? P([[-0.42, 0.72], [0.1, 0.95], [-0.24, 1.05]]) : ''), base(T.snow ? '#FFFFFF' : '#3F7563')]);
      } else {
        o.push([O(-0.3, 0.95, 0.42) + O(0.32, 0.95, 0.42) + O(0, 1.35, 0.5), base(T.tree[0])]);
        o.push([O(-0.12, 1.42, 0.3) + O(0.3, 1.05, 0.2), base(T.tree[1])]);
      }
      objs.push([depth([t[0], 0, t[1]]), o]);
    });
    const fence = (a, b) => { let d = path([[a, 0.45, 4.7], [b, 0.45, 4.7], [b, 0.55, 4.7], [a, 0.55, 4.7]]); for (let x = a; x < b; x += 0.4) d += path([[x, 0, 4.7], [x + 0.14, 0, 4.7], [x + 0.14, 0.75, 4.7], [x, 0.75, 4.7]]); return d; };
    let bars = path([[3.05, 0.1, 4.7], [4.95, 0.1, 4.7], [4.95, 0.2, 4.7], [3.05, 0.2, 4.7]]) + path([[3.05, 0.85, 4.7], [4.95, 0.85, 4.7], [4.95, 0.95, 4.7], [3.05, 0.95, 4.7]]);
    for (let x = 3.05; x < 4.95; x += 0.25) bars += path([[x, 0, 4.7], [x + 0.08, 0, 4.7], [x + 0.08, 0.95, 4.7], [x, 0.95, 4.7]]);
    objs.push([depth([0, 0, 4.7]) * 2, [[fence(-5.9, -0.6) + fence(0.6, 3) + fence(5, 5.9), base('#FFFFFF')], [bars, base('#33434F')]]]);
    objs.sort((a, b) => a[0] - b[0]);
    return ground.concat(...objs.map((o) => o[1]));
}
module.exports = maison;
