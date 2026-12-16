// 存档 schema 体检：
// 1) `Saved` 的每个字段都必须带 `#[serde(default...)]` —— 给老档读不出的字段兜底；
// 2) `impl Default for Saved` 必须显式初始化每个字段 —— 新增字段不能漏默认值；
// 3) 字段总数与 `store::tests` 的往返用例至少守住标量/表类（由 cargo test 跑）。
// 用法：`node tools/schema-audit.mjs`，非零退出即失败。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const file = path.join(root, 'crates', 'mt-core', 'src', 'store', 'mod.rs');
const src = fs.readFileSync(file, 'utf8');

function structBody(name) {
  const at = src.indexOf(`pub struct ${name} {`);
  if (at < 0) throw new Error(`找不到 pub struct ${name}`);
  const start = src.indexOf('\n', at) + 1;
  const end = src.indexOf('\n}', start);
  return src.slice(start, end);
}

const body = structBody('Saved');
const lines = body.split('\n');
let attrs = [];
const fields = [];
const missingDefault = [];
for (const raw of lines) {
  const line = raw.trim();
  if (!line) continue;
  if (line.startsWith('//')) continue;
  if (line.startsWith('#[')) {
    attrs.push(line);
    continue;
  }
  if (line.startsWith('pub ')) {
    const m = line.match(/^pub\s+([A-Za-z_][A-Za-z0-9_]*)\s*:/);
    if (m) {
      const name = m[1];
      fields.push(name);
      if (!attrs.some((a) => a.includes('serde(default'))) missingDefault.push(name);
    }
    attrs = [];
    continue;
  }
  attrs = [];
}

const defAt = src.indexOf('impl Default for Saved {');
if (defAt < 0) throw new Error('找不到 impl Default for Saved');
const defStart = src.indexOf('{', defAt);
let depth = 0;
let defEnd = -1;
for (let i = defStart; i < src.length; i++) {
  if (src[i] === '{') depth++;
  else if (src[i] === '}') {
    depth--;
    if (depth === 0) {
      defEnd = i;
      break;
    }
  }
}
const defBody = src.slice(defStart, defEnd);
const missingDefaultFn = fields.filter((f) => !new RegExp(`\\b${f}\\s*:`).test(defBody));

if (missingDefault.length || missingDefaultFn.length) {
  if (missingDefault.length) {
    console.error(`缺少 #[serde(default)] 的 Saved 字段（老档会整档读不出）：${missingDefault.join(', ')}`);
  }
  if (missingDefaultFn.length) {
    console.error(`Default for Saved 漏初始化的字段：${missingDefaultFn.join(', ')}`);
  }
  process.exit(1);
}
console.log(`OK    Saved ${fields.length} 个字段全部带 serde(default)，且 Default 全部显式初始化`);