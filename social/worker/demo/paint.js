// Pictures for the demo, painted by formula so none has to be kept in the
// repository: covers, faces and banners as PNG files.

import { deflateSync, crc32 } from 'node:zlib';

function chunk(type, data) {
  const head = Buffer.alloc(4);
  head.writeUInt32BE(data.length);
  const body = Buffer.concat([Buffer.from(type, 'latin1'), data]);
  const tail = Buffer.alloc(4);
  tail.writeUInt32BE(crc32(body) >>> 0);
  return Buffer.concat([head, body, tail]);
}

/** A PNG of [w] by [h] where [at](x, y) gives [r, g, b] for x and y from 0 to 1 (y up to h/w). */
function png(w, h, at) {
  const raw = Buffer.alloc((w * 3 + 1) * h);
  for (let y = 0; y < h; y++) {
    const row = y * (w * 3 + 1);
    for (let x = 0; x < w; x++) {
      const c = at(x / w, y / w, x, y);
      for (let k = 0; k < 3; k++) raw[row + 1 + x * 3 + k] = Math.max(0, Math.min(255, Math.round(c[k])));
    }
  }
  const head = Buffer.alloc(13);
  head.writeUInt32BE(w, 0);
  head.writeUInt32BE(h, 4);
  head.set([8, 2, 0, 0, 0], 8);
  return new Uint8Array(Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', head), chunk('IDAT', deflateSync(raw, { level: 6 })), chunk('IEND', Buffer.alloc(0))]));
}

const mix = (a, b, t) => a.map((x, i) => x + (b[i] - x) * Math.max(0, Math.min(1, t)));
const hex = (s) => [1, 3, 5].map((i) => parseInt(s.slice(i, i + 2), 16));
const hash = (n) => { const s = Math.sin(n * 127.1) * 43758.5453; return s - Math.floor(s); };
const smooth = (a, b, x) => { const t = Math.max(0, Math.min(1, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
const grain = (x, y) => (hash(x * 1.3 + y * 911.7) - 0.5) * 7;

/** A hooded figure against the light, with a glow of its own. */
export function face(a, b, seed = 1, size = 320) {
  const [top, low, skin] = [hex(a), hex(b), mix([92, 58, 42], [196, 150, 118], hash(seed))];
  const hat = hash(seed + 3) > 0.5;
  return png(size, size, (x, y, px, py) => {
    let c = mix(top, low, y * 0.9 + 0.25 * Math.sin(x * 5 + seed));
    c = mix(c, [255, 255, 255], 0.35 * Math.exp(-((x - 0.5) ** 2 + (y - 0.4) ** 2) * 9));
    const head = Math.hypot((x - 0.5) / 0.155, (y - 0.43) / 0.2);
    const hood = Math.hypot((x - 0.5) / 0.235, (y - 0.42) / 0.275);
    const body = y - (0.66 + 0.9 * (x - 0.5) ** 2);
    if (body > 0 || (hood < 1 && !hat)) c = mix([16, 18, 30], top, 0.12 + 0.18 * smooth(0.9, 1, hood) * (body > 0 ? 0 : 1));
    if (head < 1) {
      c = mix(skin, [18, 14, 20], 0.55 * smooth(0.35, 1, head) + 0.25 * smooth(0.5, 0.65, x));
      if (Math.hypot((x - 0.44) / 0.045, (y - 0.415) / 0.026) < 1 || Math.hypot((x - 0.56) / 0.045, (y - 0.415) / 0.026) < 1) c = [14, 14, 22];
      if (y > 0.5) c = mix(c, [20, 16, 20], 0.5 * smooth(0.5, 0.62, y));
    }
    if (hat && y < 0.385 && head < 1.14) c = mix(low, [10, 10, 16], 0.45);
    if (hat && Math.abs(y - 0.385) < 0.014 && Math.abs(x - 0.5) < 0.215) c = mix(low, [10, 10, 16], 0.6);
    const g = grain(px, py);
    return c.map((v) => v + g);
  });
}

const COVERS = {
  // A low sun behind bars of heat.
  sun: (a, b, seed) => (x, y) => {
    let c = mix(hex(a), hex(b), y * 1.05);
    const d = Math.hypot(x - 0.5, y - 0.46);
    if (d < 0.27 && !(y > 0.46 && ((y - 0.46) * 22) % 1 < 0.2 + (y - 0.46) * 1.8)) c = mix([255, 226, 140], [255, 92, 110], (y - 0.2) * 1.9);
    if (y > 0.74 + 0.03 * Math.sin(x * 9 + seed)) c = mix([22, 12, 40], [6, 6, 18], (y - 0.74) * 4);
    return c;
  },
  // A block at night, some windows still lit.
  city: (a, b, seed) => (x, y) => {
    let c = mix(hex(a), hex(b), y * 1.2);
    const moon = Math.hypot(x - 0.73, y - 0.22);
    c = mix(c, [255, 244, 214], moon < 0.085 ? 1 : 0.35 * Math.exp(-moon * 9));
    for (const [n, base, tone] of [[9, 0.5, 0.45], [7, 0.63, 0.16]]) {
      const i = Math.floor(x * n + hash(n));
      const roof = base + 0.2 * (hash(i + n * 7 + seed) - 0.5);
      if (y > roof) {
        c = mix([8, 9, 20], hex(a), tone * 0.6);
        const wx = (x * n + hash(n)) % 1 * 5, wy = (y - roof) * 34;
        if (tone < 0.3 && wx % 1 > 0.35 && wy % 1 > 0.5 && wy > 1 && hash(Math.floor(wx) * 7 + Math.floor(wy) * 13 + i * 31 + seed) > 0.62) c = [255, 205, 110];
      }
    }
    return c;
  },
  // A record that glows from its middle.
  record: (a, b) => (x, y) => {
    const d = Math.hypot(x - 0.5, y - 0.5), t = Math.atan2(y - 0.5, x - 0.5);
    let c = mix(hex(b), [8, 8, 16], d * 1.5);
    if (d < 0.42) c = mix([14, 14, 22], hex(a), 0.1 + 0.3 * Math.max(0, Math.cos(t * 2 + 0.7)) ** 6 + 0.05 * Math.sin(d * 420));
    if (d < 0.15) c = mix(hex(a), hex(b), y);
    if (d < 0.018) c = [240, 240, 250];
    return c;
  },
  // Ridge behind ridge, the far ones pale.
  hills: (a, b, seed) => (x, y) => {
    let c = mix(hex(a), hex(b), y * 1.1);
    for (let i = 0; i < 5; i++) {
      const ridge = 0.42 + i * 0.115 + 0.055 * Math.sin(x * (5 + i * 2.3) + seed + i * 2) + 0.022 * Math.sin(x * 23 + i * 5);
      if (y > ridge) c = mix(hex(b), [10, 10, 24], 0.25 + i * 0.19);
    }
    return c;
  },
  // A crown in gold leaf.
  crown: (a, b) => (x, y) => {
    let c = mix(hex(a), hex(b), Math.hypot(x - 0.5, y - 0.5) * 1.6);
    const u = (x - 0.24) / 0.52, spikes = 0.36 + 0.17 * Math.abs(((u * 2.5 + 0.25) % 1) * 2 - 1);
    if (u > 0 && u < 1 && y > spikes && y < 0.66) c = mix([255, 224, 130], [168, 104, 26], (y - 0.36) * 3 + 0.25 * Math.sin(x * 70 + y * 30));
    if (u > 0 && u < 1 && y > 0.685 && y < 0.725) c = mix([255, 224, 130], [150, 92, 20], u);
    return c;
  },
  // Slow smoke in two colours.
  smoke: (a, b, seed) => (x, y) => {
    let v = 0;
    for (let i = 1; i < 6; i++) v += Math.sin(x * i * 3.1 + seed * i + 2.2 * Math.sin(y * i * 2.3 + seed)) / i;
    return mix(mix([8, 8, 18], hex(a), 0.5 + v * 0.45), hex(b), smooth(0.4, 1.6, v + y));
  },
};

export function cover(kind, a, b, seed = 1, w = 400, h = w) {
  const at = COVERS[kind](a, b, seed);
  // A banner is the middle of a square; hills are squeezed into it.
  const row = kind === 'hills' ? (y) => (y * w) / h : (y) => y + (1 - h / w) / 2;
  return png(w, h, (x, y, px, py) => { const g = grain(px, py); return at(x, h < w ? row(y) : y).map((v) => v + g); });
}

/** The shape of a song: quiet start, verses, louder hooks. */
export const peaks = (seed) => Array.from({ length: 120 }, (_, i) => {
  const hook = Math.sin(i / 120 * Math.PI * 6 + seed) > 0 ? 1 : 0.68;
  const v = (0.35 + 0.65 * hash(i * 3.7 + seed)) * hook * Math.min(1, (i + 3) / 14, (123 - i) / 12);
  return Math.round(v * 35).toString(36);
}).join('');
