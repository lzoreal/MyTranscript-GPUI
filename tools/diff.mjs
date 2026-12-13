// 像素叠图：node diff.mjs a.png b.png [out.png]
// 输出每 100px 横带（分区）的平均绝对差与总差；并写一张差异热图（红=不一致）。
import fs from 'node:fs';
import zlib from 'node:zlib';

function crc32(buf) {
  let c, crc = 0xffffffff;
  for (let n = 0; n < buf.length; n++) {
    c = (crc ^ buf[n]) & 0xff;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    crc = (crc >>> 8) ^ c;
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}

function decodePng(file) {
  const buf = fs.readFileSync(file);
  let off = 8, w = 0, h = 0, bit = 0, color = 0;
  const idat = [];
  while (off < buf.length) {
    const len = buf.readUInt32BE(off);
    const type = buf.toString('ascii', off + 4, off + 8);
    const data = buf.subarray(off + 8, off + 8 + len);
    if (type === 'IHDR') {
      w = data.readUInt32BE(0); h = data.readUInt32BE(4);
      bit = data[8]; color = data[9];
    } else if (type === 'IDAT') idat.push(data);
    else if (type === 'IEND') break;
    off += 12 + len;
  }
  if (bit !== 8 || (color !== 2 && color !== 6)) throw new Error(`unsupported png bit=${bit} color=${color}`);
  const ch = color === 6 ? 4 : 3;
  const raw = zlib.inflateSync(Buffer.concat(idat));
  const stride = w * ch;
  const out = Buffer.alloc(w * h * 4);
  let prev = Buffer.alloc(stride);
  for (let y = 0; y < h; y++) {
    const f = raw[y * (stride + 1)];
    const line = Buffer.from(raw.subarray(y * (stride + 1) + 1, y * (stride + 1) + 1 + stride));
    for (let x = 0; x < stride; x++) {
      const a = x >= ch ? line[x - ch] : 0, b = prev[x], c = x >= ch ? prev[x - ch] : 0;
      if (f === 1) line[x] = (line[x] + a) & 0xff;
      else if (f === 2) line[x] = (line[x] + b) & 0xff;
      else if (f === 3) line[x] = (line[x] + ((a + b) >> 1)) & 0xff;
      else if (f === 4) {
        const p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        line[x] = (line[x] + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c)) & 0xff;
      }
    }
    for (let x = 0; x < w; x++) {
      out[(y * w + x) * 4] = line[x * ch];
      out[(y * w + x) * 4 + 1] = line[x * ch + 1];
      out[(y * w + x) * 4 + 2] = line[x * ch + 2];
      out[(y * w + x) * 4 + 3] = ch === 4 ? line[x * ch + 3] : 255;
    }
    prev = line;
  }
  return { w, h, px: out };
}

function encodePng(w, h, px) {
  const stride = w * 4;
  const raw = Buffer.alloc((stride + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (stride + 1)] = 0;
    px.copy(raw, y * (stride + 1) + 1, y * stride, (y + 1) * stride);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; ihdr[9] = 6;
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

const argv = process.argv.slice(2);
let crop = null;
if (argv[0] === '--crop') { crop = argv[1].split(',').map(Number); argv.splice(0, 2); }
const [a, b, outp] = argv;
if (!a || !b) { console.error('用法: node diff.mjs [--crop x1,y1,x2,y2] a.png b.png [out.png]'); process.exit(2); }
const A0 = decodePng(a), B0 = decodePng(b);
if (A0.w !== B0.w || A0.h !== B0.h) { console.error(`尺寸不一致: ${A0.w}x${A0.h} vs ${B0.w}x${B0.h}`); process.exit(2); }
function doCrop(I) {
  if (!crop) return I;
  const [x1, y1, x2, y2] = crop;
  const cw = x2 - x1, chh = y2 - y1;
  const px = Buffer.alloc(cw * chh * 4);
  for (let y = 0; y < chh; y++) {
    I.px.copy(px, y * cw * 4, ((y + y1) * I.w + x1) * 4, ((y + y1) * I.w + x2) * 4);
  }
  return { w: cw, h: chh, px };
}
const AA = doCrop(A0), BB = doCrop(B0);
const { w, h } = AA;
const A2 = AA, B2 = BB;
const diff = Buffer.alloc(w * h * 4);
const bands = new Map();
let total = 0;
for (let y = 0; y < h; y++) {
  for (let x = 0; x < w; x++) {
    const i = (y * w + x) * 4;
    const d = (Math.abs(A2.px[i] - B2.px[i]) + Math.abs(A2.px[i + 1] - B2.px[i + 1]) + Math.abs(A2.px[i + 2] - B2.px[i + 2])) / 3;
    total += d;
    const band = Math.floor(y / 100) * 100;
    const cur = bands.get(band) || { sum: 0, n: 0 };
    cur.sum += d; cur.n += 1; bands.set(band, cur);
    if (d > 24) { diff[i] = 255; diff[i + 1] = 40; diff[i + 2] = 40; diff[i + 3] = 255; }
    else { diff[i] = A2.px[i]; diff[i + 1] = A2.px[i + 1]; diff[i + 2] = A2.px[i + 2]; diff[i + 3] = 90; }
  }
}
console.log(`尺寸 ${w}x${h}  总体平均差 ${(total / (w * h)).toFixed(2)}/255`);
for (const [y, v] of [...bands.entries()].sort((p, q) => p[0] - q[0])) {
  console.log(`  y ${String(y).padStart(3)}–${String(y + 99).padEnd(3)}  ${(v.sum / v.n).toFixed(2)}`);
}
if (outp) { fs.writeFileSync(outp, encodePng(w, h, diff)); console.log('差异图 ->', outp); }
