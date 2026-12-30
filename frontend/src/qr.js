/* Makes a QR code for a short web address (up to 106 characters, medium error correction). Returns rows of true/false. */
const PLAN = [null, [1, 16, 10], [1, 28, 16], [1, 44, 26], [2, 32, 18], [2, 43, 24], [4, 27, 16]];   // blocks, data and check bytes in each
const EXP = [], LOG = [];
for (let i = 0, x = 1; i < 255; i++) { EXP[i] = x; LOG[x] = i; x = x * 2 ^ (x > 127 ? 285 : 0); }
const mul = (a, b) => a && b ? EXP[(LOG[a] + LOG[b]) % 255] : 0;

function checkBytes(data, n) {
  let g = [1];
  for (let i = 0; i < n; i++) g = [...g, 0].map((v, k) => v ^ (k ? mul(g[k - 1], EXP[i]) : 0));
  const r = [...data, ...Array(n).fill(0)];
  for (let i = 0; i < data.length; i++) { const f = r[i]; if (f) g.forEach((v, k) => { r[i + k] ^= mul(v, f); }); }
  return r.slice(data.length);
}
export function qr(text) {
  const bytes = [...new TextEncoder().encode(text)], v = PLAN.findIndex(p => p && p[0] * p[1] >= bytes.length + 2);
  if (v < 0) throw new Error('This address is too long for the QR code.');
  const [blocks, size, check] = PLAN[v], room = blocks * size;
  let bits = '0100' + [bytes.length, ...bytes].map(b => b.toString(2).padStart(8, '0')).join('') + '0000';
  bits = bits.slice(0, room * 8); bits = bits.padEnd(Math.ceil(bits.length / 8) * 8, '0');
  const data = bits.match(/.{8}/g).map(b => parseInt(b, 2));
  for (let i = 0; data.length < room; i++) data.push(i % 2 ? 17 : 236);
  const D = Array.from({ length: blocks }, (_, i) => data.slice(i * size, (i + 1) * size)), C = D.map(d => checkBytes(d, check)), all = [];
  for (let i = 0; i < size; i++) D.forEach(d => all.push(d[i]));
  for (let i = 0; i < check; i++) C.forEach(c => all.push(c[i]));
  const stream = all.map(b => b.toString(2).padStart(8, '0')).join('');

  const n = 17 + 4 * v, m = Array.from({ length: n }, () => Array(n).fill(null)), put = (r, c, x) => { if (r >= 0 && c >= 0 && r < n && c < n) m[r][c] = x; };
  for (const [r, c] of [[3, 3], [3, n - 4], [n - 4, 3]]) for (let y = -4; y <= 4; y++) for (let x = -4; x <= 4; x++) { const d = Math.max(Math.abs(y), Math.abs(x)); put(r + y, c + x, d !== 2 && d !== 4); }
  if (v > 1) for (let y = -2; y <= 2; y++) for (let x = -2; x <= 2; x++) put(n - 7 + y, n - 7 + x, Math.max(Math.abs(y), Math.abs(x)) !== 1);
  for (let i = 8; i < n - 8; i++) { m[6][i] = m[i][6] = i % 2 === 0; }
  const format = (g, mask) => {
    let f = mask, rem = f; for (let i = 0; i < 10; i++) rem = rem << 1 ^ (rem >> 9) * 0x537;
    f = (f << 10 | rem) ^ 0x5412; const bit = i => (f >> i & 1) === 1;
    for (let i = 0; i < 6; i++) g[i][8] = bit(i);
    g[7][8] = bit(6); g[8][8] = bit(7); g[8][7] = bit(8); for (let i = 9; i < 15; i++) g[8][14 - i] = bit(i);
    for (let i = 0; i < 8; i++) g[8][n - 1 - i] = bit(i); for (let i = 8; i < 15; i++) g[n - 15 + i][8] = bit(i);
    g[n - 8][8] = true;
  };
  format(m, 0);
  const free = m.map(r => r.map(x => x === null)); let k = 0;
  for (let right = n - 1; right > 0; right -= 2) { if (right === 6) right = 5; for (let i = 0; i < n; i++) for (const c of [right, right - 1]) { const r = (right + 1 & 2) === 0 ? n - 1 - i : i; if (free[r][c]) m[r][c] = stream[k++] === '1'; } }
  const MASKS = [(r, c) => (r + c) % 2, r => r % 2, (r, c) => c % 3, (r, c) => (r + c) % 3, (r, c) => ((r >> 1) + Math.floor(c / 3)) % 2, (r, c) => r * c % 2 + r * c % 3, (r, c) => (r * c % 2 + r * c % 3) % 2, (r, c) => ((r + c) % 2 + r * c % 3) % 2];
  const clumps = g => { let s = 0; for (const t of [g, g[0].map((_, c) => g.map(r => r[c]))]) for (const r of t) { let run = 1; for (let i = 1; i <= n; i++) if (r[i] === r[i - 1]) run++; else { if (run > 4) s += run - 2; run = 1; } } for (let r = 1; r < n; r++) for (let c = 1; c < n; c++) if (g[r][c] === g[r - 1][c] && g[r][c] === g[r][c - 1] && g[r][c] === g[r - 1][c - 1]) s += 3; return s; };
  return MASKS.map((f, i) => { const g = m.map((row, r) => row.map((x, c) => free[r][c] ? x !== (f(r, c) === 0) : x)); format(g, i); return g; }).sort((a, b) => clumps(a) - clumps(b))[0];
}
