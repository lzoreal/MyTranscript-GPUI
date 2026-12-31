// 纯 TS 的 RFC 1951 raw DEFLATE 解码器（stored / fixed / dynamic），用于 zip 解压。
// 不依赖平台 zlib，保证桌面 / Android / Web 行为一致。

interface Huffman {
  counts: number[];
  symbols: number[];
  maxLen: number;
}

class BitReader {
  data: Uint8Array;
  bytePos = 0;
  bitPos = 0;

  constructor(data: Uint8Array) {
    this.data = data;
  }

  readBit(): number {
    if (this.bytePos >= this.data.length) throw new Error("压缩数据意外结束");
    const bit = (this.data[this.bytePos] >> this.bitPos) & 1;
    this.bitPos++;
    if (this.bitPos === 8) {
      this.bitPos = 0;
      this.bytePos++;
    }
    return bit;
  }

  readBits(count: number): number {
    let out = 0;
    for (let i = 0; i < count; i++) out |= this.readBit() << i;
    return out;
  }

  alignByte(): void {
    if (this.bitPos !== 0) {
      this.bitPos = 0;
      this.bytePos++;
    }
  }

  readByte(): number {
    if (this.bytePos >= this.data.length) throw new Error("压缩数据意外结束");
    return this.data[this.bytePos++];
  }

  readU16(): number {
    const lo = this.readByte();
    const hi = this.readByte();
    return lo | (hi << 8);
  }
}

function buildHuffman(lengths: number[]): Huffman {
  let maxLen = 0;
  for (const len of lengths) if (len > maxLen) maxLen = len;
  const counts = new Array<number>(maxLen + 1).fill(0);
  for (const len of lengths) {
    if (len < 0 || len > 15) throw new Error("无效的赫夫曼表");
    if (len > 0) counts[len]++;
  }
  if (maxLen === 0) return { counts, symbols: [], maxLen: 0 };
  const offsets = new Array<number>(maxLen + 1).fill(0);
  let sum = 0;
  for (let len = 1; len <= maxLen; len++) {
    offsets[len] = sum;
    sum += counts[len];
  }
  const symbols = new Array<number>(sum).fill(0);
  for (let sym = 0; sym < lengths.length; sym++) {
    const len = lengths[sym];
    if (len > 0) symbols[offsets[len]++] = sym;
  }
  return { counts, symbols, maxLen };
}

function decodeSymbol(br: BitReader, huff: Huffman): number {
  if (huff.maxLen === 0) throw new Error("无效的赫夫曼编码");
  let code = 0;
  let first = 0;
  let index = 0;
  for (let len = 1; len <= huff.maxLen; len++) {
    code |= br.readBit();
    const count = huff.counts[len];
    if (code - count < first) return huff.symbols[index + (code - first)];
    index += count;
    first += count;
    first <<= 1;
    code <<= 1;
  }
  throw new Error("无效的赫夫曼编码");
}

const LENGTH_BASE = [
  3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258,
];
const LENGTH_EXTRA = [
  0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
];
const DIST_BASE = [
  1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145,
  8193, 12289, 16385, 24577,
];
const DIST_EXTRA = [
  0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13,
];
const CL_ORDER = [16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15];

export class InflateLimitError extends Error {}

function ensureCapacity(out: number[], extra: number, maxOutput: number): void {
  if (out.length + extra > maxOutput) throw new InflateLimitError("输出超过上限");
}

function inflateBlock(
  br: BitReader,
  out: number[],
  maxOutput: number,
  litTree: Huffman,
  distTree: Huffman,
): void {
  for (;;) {
    const sym = decodeSymbol(br, litTree);
    if (sym < 256) {
      ensureCapacity(out, 1, maxOutput);
      out.push(sym);
      continue;
    }
    if (sym === 256) return;
    const lenIdx = sym - 257;
    if (lenIdx < 0 || lenIdx >= LENGTH_BASE.length) throw new Error("无效的长度符号");
    const length = LENGTH_BASE[lenIdx] + br.readBits(LENGTH_EXTRA[lenIdx]);
    const distSym = decodeSymbol(br, distTree);
    if (distSym < 0 || distSym >= DIST_BASE.length) throw new Error("无效的距离符号");
    const distance = DIST_BASE[distSym] + br.readBits(DIST_EXTRA[distSym]);
    if (distance > out.length) throw new Error("距离超出已解压数据");
    ensureCapacity(out, length, maxOutput);
    for (let i = 0; i < length; i++) out.push(out[out.length - distance]);
  }
}

function fixedTrees(): [Huffman, Huffman] {
  const lit = new Array<number>(288).fill(0);
  for (let i = 0; i <= 143; i++) lit[i] = 8;
  for (let i = 144; i <= 255; i++) lit[i] = 9;
  for (let i = 256; i <= 279; i++) lit[i] = 7;
  for (let i = 280; i <= 287; i++) lit[i] = 8;
  const dist = new Array<number>(32).fill(5);
  return [buildHuffman(lit), buildHuffman(dist)];
}

function dynamicTrees(br: BitReader): [Huffman, Huffman] {
  const hlit = br.readBits(5) + 257;
  const hdist = br.readBits(5) + 1;
  const hclen = br.readBits(4) + 4;
  if (hlit > 286 || hdist > 30) throw new Error("动态赫夫曼表头无效");
  const clLengths = new Array<number>(19).fill(0);
  for (let i = 0; i < hclen; i++) clLengths[CL_ORDER[i]] = br.readBits(3);
  const clTree = buildHuffman(clLengths);
  const lengths: number[] = [];
  const total = hlit + hdist;
  while (lengths.length < total) {
    const sym = decodeSymbol(br, clTree);
    if (sym < 16) {
      lengths.push(sym);
    } else if (sym === 16) {
      if (lengths.length === 0) throw new Error("无效的重复码");
      const prev = lengths[lengths.length - 1];
      const repeat = 3 + br.readBits(2);
      for (let i = 0; i < repeat; i++) lengths.push(prev);
    } else if (sym === 17) {
      const repeat = 3 + br.readBits(3);
      for (let i = 0; i < repeat; i++) lengths.push(0);
    } else if (sym === 18) {
      const repeat = 11 + br.readBits(7);
      for (let i = 0; i < repeat; i++) lengths.push(0);
    } else {
      throw new Error("无效的码长符号");
    }
    if (lengths.length > total) throw new Error("码长表越界");
  }
  const litLengths = lengths.slice(0, hlit);
  if (litLengths[256] === 0) throw new Error("缺少结束码");
  return [buildHuffman(litLengths), buildHuffman(lengths.slice(hlit))];
}

/** 解压 raw DEFLATE 数据；`maxOutput` 为输出上限，超出抛 InflateLimitError。 */
export function inflateRaw(input: Uint8Array, maxOutput: number = 16 * 1024 * 1024): Uint8Array {
  const br = new BitReader(input);
  const out: number[] = [];
  let fixed: [Huffman, Huffman] | null = null;
  for (;;) {
    if (br.bytePos > input.length) throw new Error("压缩数据意外结束");
    const final = br.readBits(1);
    const type = br.readBits(2);
    if (type === 0) {
      br.alignByte();
      const len = br.readU16();
      const nlen = br.readU16();
      if (((len ^ 0xffff) & 0xffff) !== nlen) throw new Error("stored 块长度校验失败");
      ensureCapacity(out, len, maxOutput);
      for (let i = 0; i < len; i++) out.push(br.readByte());
    } else if (type === 1) {
      if (!fixed) fixed = fixedTrees();
      inflateBlock(br, out, maxOutput, fixed[0], fixed[1]);
    } else if (type === 2) {
      const [lit, dist] = dynamicTrees(br);
      inflateBlock(br, out, maxOutput, lit, dist);
    } else {
      throw new Error("不支持的压缩块类型");
    }
    if (final === 1) break;
  }
  return new Uint8Array(out);
}
