// Minimal ZIP reader/writer for theme packages (store + raw DEFLATE, UTF-8 names, CRC32 checked).

import { utf8Decode, utf8Encode } from "./assets";

export interface ZipEntry {
  path: string;
  data: Uint8Array;
}

const MAX_UNCOMPRESSED = 16 * 1024 * 1024;

export function isZipBytes(bytes: Uint8Array): boolean {
  return bytes.length >= 4 && bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 0x03 && bytes[3] === 0x04;
}

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  return table;
})();

export function crc32(bytes: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function u16(bytes: Uint8Array, off: number): number {
  return bytes[off] | (bytes[off + 1] << 8);
}

function u32(bytes: Uint8Array, off: number): number {
  return (bytes[off] | (bytes[off + 1] << 8) | (bytes[off + 2] << 16) | (bytes[off + 3] << 24)) >>> 0;
}

class BitReader {
  private pos = 0;
  private bitBuf = 0;
  private bitCount = 0;
  constructor(private readonly src: Uint8Array) {}
  bit(): number {
    if (this.bitCount === 0) {
      if (this.pos >= this.src.length) throw new Error("unexpected end of deflate stream");
      this.bitBuf = this.src[this.pos++];
      this.bitCount = 8;
    }
    const v = this.bitBuf & 1;
    this.bitBuf >>>= 1;
    this.bitCount--;
    return v;
  }
  bits(n: number): number {
    let v = 0;
    for (let i = 0; i < n; i++) v |= this.bit() << i;
    return v;
  }
  align(): void {
    this.bitBuf = 0;
    this.bitCount = 0;
  }
  readByte(): number {
    this.align();
    if (this.pos >= this.src.length) throw new Error("unexpected end of stored block");
    return this.src[this.pos++];
  }
}

class Huffman {
  counts: number[];
  symbols: number[];
  constructor(lengths: number[]) {
    let maxBits = 1;
    for (const l of lengths) if (l > maxBits) maxBits = l;
    const counts = new Array(maxBits + 1).fill(0);
    for (const l of lengths) {
      if (l === 0) continue;
      if (l > 15) throw new Error("invalid code length");
      counts[l]++;
    }
    const offsets = new Array(maxBits + 1).fill(0);
    for (let len = 1; len < maxBits; len++) offsets[len + 1] = offsets[len] + counts[len];
    const symbols = new Array(lengths.length).fill(0);
    for (let sym = 0; sym < lengths.length; sym++) {
      const l = lengths[sym];
      if (l !== 0) symbols[offsets[l]++] = sym;
    }
    // Drop trailing zero counts beyond the deepest code (puff tolerates them).
    let top = maxBits;
    while (top > 1 && counts[top] === 0) top--;
    this.counts = counts.slice(0, top + 1);
    this.symbols = symbols;
  }
  decode(r: BitReader): number {
    let code = 0;
    let first = 0;
    let index = 0;
    for (let len = 1; len < this.counts.length; len++) {
      code |= r.bit();
      const count = this.counts[len];
      if (code - count < first) return this.symbols[index + (code - first)];
      index += count;
      first += count;
      first <<= 1;
      code <<= 1;
    }
    throw new Error("invalid huffman code");
  }
}

const LEN_BASE = [3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258];
const LEN_EXTRA = [0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0];
const DIST_BASE = [1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577];
const DIST_EXTRA = [0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13];
const CL_ORDER = [16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15];

const FIXED_LIT_HUFFMAN = (() => {
  const lengths: number[] = [];
  for (let i = 0; i < 288; i++) lengths.push(i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8);
  return new Huffman(lengths);
})();
const FIXED_DIST_HUFFMAN = new Huffman(new Array(32).fill(5));

/** Decompresses raw DEFLATE (RFC 1951) bytes. */
export function inflateRaw(src: Uint8Array, limit = MAX_UNCOMPRESSED): Uint8Array {
  const r = new BitReader(src);
  const out: number[] = [];
  const push = (b: number) => {
    if (out.length >= limit) throw new Error("archive entry too large");
    out.push(b);
  };
  const decodeBlock = (lit: Huffman, dist: Huffman) => {
    for (;;) {
      const sym = lit.decode(r);
      if (sym < 256) {
        push(sym);
      } else if (sym === 256) {
        return;
      } else {
        const li = sym - 257;
        if (li >= LEN_BASE.length) throw new Error("invalid length code");
        const len = LEN_BASE[li] + r.bits(LEN_EXTRA[li]);
        if (dist.symbols.length === 32) {
          // fixed distance tree has 32 five-bit codes; codes 30-31 are invalid
        }
        const di = dist.decode(r);
        if (di >= DIST_BASE.length) throw new Error("invalid distance code");
        const distance = DIST_BASE[di] + r.bits(DIST_EXTRA[di]);
        if (distance > out.length) throw new Error("invalid back reference");
        for (let i = 0; i < len; i++) push(out[out.length - distance]);
      }
    }
  };
  let final = 0;
  while (!final) {
    final = r.bit();
    const type = r.bits(2);
    if (type === 0) {
      r.align();
      const len = r.readByte() | (r.readByte() << 8);
      const nlen = r.readByte() | (r.readByte() << 8);
      if ((len ^ 0xffff) !== nlen) throw new Error("invalid stored block");
      for (let i = 0; i < len; i++) push(r.readByte());
    } else if (type === 1) {
      decodeBlock(FIXED_LIT_HUFFMAN, FIXED_DIST_HUFFMAN);
    } else if (type === 2) {
      const hlit = r.bits(5) + 257;
      const hdist = r.bits(5) + 1;
      const hclen = r.bits(4) + 4;
      const clLengths = new Array(19).fill(0);
      for (let i = 0; i < hclen; i++) clLengths[CL_ORDER[i]] = r.bits(3);
      const clHuff = new Huffman(clLengths);
      const lengths: number[] = [];
      while (lengths.length < hlit + hdist) {
        const sym = clHuff.decode(r);
        if (sym < 16) lengths.push(sym);
        else if (sym === 16) {
          if (lengths.length === 0) throw new Error("invalid repeat");
          const prev = lengths[lengths.length - 1];
          const rep = 3 + r.bits(2);
          for (let i = 0; i < rep; i++) lengths.push(prev);
        } else if (sym === 17) {
          const rep = 3 + r.bits(3);
          for (let i = 0; i < rep; i++) lengths.push(0);
        } else if (sym === 18) {
          const rep = 11 + r.bits(7);
          for (let i = 0; i < rep; i++) lengths.push(0);
        } else {
          throw new Error("invalid code length symbol");
        }
      }
      if (lengths.length !== hlit + hdist) throw new Error("invalid code lengths");
      const lit = new Huffman(lengths.slice(0, hlit));
      const dist = new Huffman(lengths.slice(hlit));
      decodeBlock(lit, dist);
    } else {
      throw new Error("invalid block type");
    }
  }
  return new Uint8Array(out);
}

function safeEntryPath(name: string): string {
  const p = name.replace(/\\/g, "/").replace(/^\.\//, "");
  if (!p || p.startsWith("/") || p.includes(":")) throw new Error("invalid archive path");
  for (const part of p.split("/")) {
    if (part === "" || part === "." || part === "..") throw new Error("invalid archive path");
  }
  return p;
}

/** Reads a ZIP archive into entries (folders skipped). Throws on corrupt/encrypted/unsupported archives. */
export function readZip(bytes: Uint8Array): ZipEntry[] {
  if (!isZipBytes(bytes)) throw new Error("不是有效的 ZIP 文件");
  let eocd = -1;
  for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 65558); i--) {
    if (u32(bytes, i) === 0x06054b50) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) throw new Error("ZIP 文件损坏");
  const total = u16(bytes, eocd + 10);
  const cdOffset = u32(bytes, eocd + 16);
  if (total === 0xffff || cdOffset === 0xffffffff) throw new Error("不支持 ZIP64 归档");
  const entries: ZipEntry[] = [];
  let pos = cdOffset;
  for (let i = 0; i < total; i++) {
    if (pos + 46 > bytes.length || u32(bytes, pos) !== 0x02014b50) throw new Error("ZIP 目录损坏");
    const flags = u16(bytes, pos + 8);
    const method = u16(bytes, pos + 10);
    const crc = u32(bytes, pos + 16);
    const compSize = u32(bytes, pos + 20);
    const uncompSize = u32(bytes, pos + 24);
    const nameLen = u16(bytes, pos + 28);
    const extraLen = u16(bytes, pos + 30);
    const commentLen = u16(bytes, pos + 32);
    const localOffset = u32(bytes, pos + 42);
    if (compSize === 0xffffffff || uncompSize === 0xffffffff || localOffset === 0xffffffff) throw new Error("不支持 ZIP64 归档");
    const name = utf8Decode(bytes.slice(pos + 46, pos + 46 + nameLen));
    pos += 46 + nameLen + extraLen + commentLen;
    if (name.endsWith("/")) continue;
    if (flags & 0x1) throw new Error("不支持加密的 ZIP 归档");
    if (localOffset + 30 > bytes.length || u32(bytes, localOffset) !== 0x04034b50) throw new Error("ZIP 条目损坏");
    const lNameLen = u16(bytes, localOffset + 26);
    const lExtraLen = u16(bytes, localOffset + 28);
    const dataStart = localOffset + 30 + lNameLen + lExtraLen;
    const comp = bytes.slice(dataStart, dataStart + compSize);
    if (comp.length !== compSize) throw new Error("ZIP 条目截断");
    let data: Uint8Array;
    if (method === 0) data = comp;
    else if (method === 8) data = inflateRaw(comp, Math.min(MAX_UNCOMPRESSED, Math.max(uncompSize + 1, 1024)));
    else throw new Error("不支持的 ZIP 压缩方式");
    if (data.length !== uncompSize) throw new Error("ZIP 条目大小不匹配");
    if (crc32(data) !== crc) throw new Error("ZIP 条目校验失败");
    entries.push({ path: safeEntryPath(name), data });
  }
  return entries;
}

function writeU16(out: number[], v: number): void {
  out.push(v & 0xff, (v >>> 8) & 0xff);
}

function writeU32(out: number[], v: number): void {
  out.push(v & 0xff, (v >>> 8) & 0xff, (v >>> 16) & 0xff, (v >>> 24) & 0xff);
}

/** Builds a store-method ZIP archive (UTF-8 names). */
export function writeZip(entries: ZipEntry[]): Uint8Array {
  const out: number[] = [];
  const central: number[] = [];
  for (const entry of entries) {
    const name = utf8Encode(entry.path);
    const data = entry.data;
    const crc = crc32(data);
    const offset = out.length;
    // Local file header
    writeU32(out, 0x04034b50);
    writeU16(out, 20);
    writeU16(out, 0x0800);
    writeU16(out, 0); // stored
    writeU16(out, 0); // 00:00
    writeU16(out, 0x0021); // 1980-01-01 date is fine; use 2026-friendly fixed value
    writeU32(out, crc);
    writeU32(out, data.length);
    writeU32(out, data.length);
    writeU16(out, name.length);
    writeU16(out, 0);
    for (const b of name) out.push(b);
    for (let i = 0; i < data.length; i++) out.push(data[i]);
    // Central directory entry
    writeU32(central, 0x02014b50);
    writeU16(central, 20);
    writeU16(central, 20);
    writeU16(central, 0x0800);
    writeU16(central, 0);
    writeU16(central, 0);
    writeU16(central, 0x0021);
    writeU32(central, crc);
    writeU32(central, data.length);
    writeU32(central, data.length);
    writeU16(central, name.length);
    writeU16(central, 0);
    writeU16(central, 0);
    writeU16(central, 0);
    writeU16(central, 0);
    writeU32(central, 0);
    writeU32(central, offset);
    for (const b of name) central.push(b);
  }
  const cdOffset = out.length;
  for (const b of central) out.push(b);
  // End of central directory
  writeU32(out, 0x06054b50);
  writeU16(out, 0);
  writeU16(out, 0);
  writeU16(out, entries.length);
  writeU16(out, entries.length);
  writeU32(out, central.length);
  writeU32(out, cdOffset);
  writeU16(out, 0);
  return new Uint8Array(out);
}
