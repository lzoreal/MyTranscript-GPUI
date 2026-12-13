// 缩放 PNG（盒式采样）：node resize.mjs in.png out.png W H
import fs from 'node:fs';
import zlib from 'node:zlib';

function crc32(buf) { let c, crc = 0xffffffff; for (let n = 0; n < buf.length; n++) { c = (crc ^ buf[n]) & 0xff; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; crc = (crc >>> 8) ^ c; } return (crc ^ 0xffffffff) >>> 0; }
function chunk(type, data) { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type, 'ascii'), data]); const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td)); return Buffer.concat([len, td, crc]); }

function decodePng(file) {
  const buf = fs.readFileSync(file);
  let off = 8, w = 0, h = 0, bit = 0, color = 0; const idat = [];
  while (off < buf.length) {
    const len = buf.readUInt32BE(off); const type = buf.toString('ascii', off + 4, off + 8);
    const data = buf.subarray(off + 8, off + 8 + len);
    if (type === 'IHDR') { w = data.readUInt32BE(0); h = data.readUInt32BE(4); bit = data[8]; color = data[9]; }
    else if (type === 'IDAT') idat.push(data);
    else if (type === 'IEND') break;
    off += 12 + len;
  }
  const ch = color === 6 ? 4 : 3;
  const raw = zlib.inflateSync(Buffer.concat(idat));
  const stride = w * ch, out = Buffer.alloc(w * h * 4), prev = Buffer.alloc(stride);
  let prevLine = prev;
  for (let y = 0; y < h; y++) {
    const f = raw[y * (stride + 1)];
    const line = Buffer.from(raw.subarray(y * (stride + 1) + 1, y * (stride + 1) + 1 + stride));
    for (let x = 0; x < stride; x++) {
      const a = x >= ch ? line[x - ch] : 0, b = prevLine[x], c = x >= ch ? prevLine[x - ch] : 0;
      if (f === 1) line[x] = (line[x] + a) & 0xff;
      else if (f === 2) line[x] = (line[x] + b) & 0xff;
      else if (f === 3) line[x] = (line[x] + ((a + b) >> 1)) & 0xff;
      else if (f === 4) { const p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c); line[x] = (line[x] + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c)) & 0xff; }
    }
    for (let x = 0; x < w; x++) { out[(y * w + x) * 4] = line[x * ch]; out[(y * w + x) * 4 + 1] = line[x * ch + 1]; out[(y * w + x) * 4 + 2] = line[x * ch + 2]; out[(y * w + x) * 4 + 3] = ch === 4 ? line[x * ch + 3] : 255; }
    prevLine = line;
  }
  return { w, h, px: out };
}

function encodePng(w, h, px) {
  const stride = w * 4, raw = Buffer.alloc((stride + 1) * h);
  for (let y = 0; y < h; y++) { raw[y * (stride + 1)] = 0; px.copy(raw, y * (stride + 1) + 1, y * stride, (y + 1) * stride); }
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw, { level: 9 })), chunk('IEND', Buffer.alloc(0))]);
}

const [, , inp, outp, Ws, Hs] = process.argv;
const A = decodePng(inp);
const W = Number(Ws || A.w), H = Number(Hs || A.h);
const out = Buffer.alloc(W * H * 4);
for (let y = 0; y < H; y++) {
  const y0 = Math.floor(y * A.h / H), y1 = Math.max(y0 + 1, Math.floor((y + 1) * A.h / H));
  for (let x = 0; x < W; x++) {
    const x0 = Math.floor(x * A.w / W), x1 = Math.max(x0 + 1, Math.floor((x + 1) * A.w / W));
    let r = 0, g = 0, b = 0, n = 0;
    for (let yy = y0; yy < y1; yy++) for (let xx = x0; xx < x1; xx++) {
      const i = (yy * A.w + xx) * 4; r += A.px[i]; g += A.px[i + 1]; b += A.px[i + 2]; n++;
    }
    const o = (y * W + x) * 4; out[o] = r / n; out[o + 1] = g / n; out[o + 2] = b / n; out[o + 3] = 255;
  }
}
fs.writeFileSync(outp, encodePng(W, H, out));
console.log(`${inp} ${A.w}x${A.h} -> ${outp} ${W}x${H}`);
