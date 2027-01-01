// 截图新鲜度：`gate --reuse` 只比对 `out/gate/` 里的旧图，改完代码不重截也能全绿。
// 这个脚本把「最新源码时间 vs 最新门禁截图时间」摆到台面上，过期就报错并给出重截命令。
// 用法：node tools/stale.mjs [--max-age=<秒>]
//
// 默认容忍窗是 0：源码只要比门禁截图新就必须重截。确实需要给本机开发留缓冲时显式传
// `--max-age=300`，不要用默认值把绿灯放水。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// 从脚本位置推导仓库根，换机器/克隆目录都能用（与 verify.ps1 的 $PSScriptRoot 同口径）。
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const argOf = n => {
  const hit = process.argv.find(a => a.startsWith(n + '='));
  return hit ? hit.slice(n.length + 1) : null;
};
const rawMaxAge = argOf('--max-age');
const MAX_AGE = rawMaxAge === null ? 0 : Math.max(0, Number(rawMaxAge) || 0);

const newest = (dir, exts, accept = () => true) => {
  let best = { mtime: 0, file: '' };
  const walk = d => {
    for (const e of fs.readdirSync(d, { withFileTypes: true })) {
      const p = path.join(d, e.name);
      if (e.isDirectory()) {
        if (e.name === 'target' || e.name === 'out') continue;
        walk(p);
      } else if (exts.includes(path.extname(e.name)) && accept(e.name)) {
        const m = fs.statSync(p).mtimeMs;
        if (m > best.mtime) best = { mtime: m, file: p };
      }
    }
  };
  if (fs.existsSync(dir)) walk(dir);
  return best;
};

const src = [newest(path.join(root, 'src'), ['.rs']), newest(path.join(root, 'crates'), ['.rs'])].sort(
  (a, b) => b.mtime - a.mtime,
)[0];

const gateDir = path.join(root, 'out', 'gate');
if (!fs.existsSync(gateDir)) {
  console.log('STALE 没有 out/gate：先跑一次全量门禁 `node tools/gate.mjs`');
  process.exit(1);
}
// 只认门禁自身产出的 g-*.png；d-*.png 是 diff 图，可能是旧图算出来的，不能代表最新一次截图。
const shot = newest(gateDir, ['.png'], name => name.startsWith('g-'));
if (!shot.file) {
  console.log('STALE out/gate 里没有 g-*.png 截图：先跑 `node tools/gate.mjs`');
  process.exit(1);
}

const fmt = ms => new Date(ms).toLocaleString('zh-CN', { hour12: false });
const gap = src.mtime - shot.mtime;
console.log(`源码最新  ${fmt(src.mtime)}  ${path.relative(root, src.file)}`);
console.log(`截图最新  ${fmt(shot.mtime)}  ${path.relative(root, shot.file)}`);

if (gap > MAX_AGE * 1000) {
  const secs = (gap / 1000).toFixed(0);
  console.log(`STALE 截图比源码旧 ${secs} 秒（容忍窗 ${MAX_AGE}s），--reuse 的绿灯不代表当前代码`);
  console.log('      重截：node tools/gate.mjs            （全量，约 2 分钟）');
  console.log('      局部：node tools/gate.mjs --only=<ref>');
  process.exit(1);
}
console.log('OK    截图不比源码旧，--reuse 结果可代表当前代码');