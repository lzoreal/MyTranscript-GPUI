// 截图新鲜度：`gate --reuse` 只比对 `out/gate/` 里的旧图，改完代码不重截也能全绿。
// 这个脚本把「最新源码时间 vs 最新门禁截图时间」摆到台面上，过期就报错并给出重截命令。
// 用法：node tools/stale.mjs [--max-age=86400]
import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve('D:/gpui-probe');
const argOf = n => {
  const hit = process.argv.find(a => a.startsWith(n + '='));
  return hit ? hit.slice(n.length + 1) : null;
};
// 门禁截图本来就会比源码旧一点（先改代码、再截图、再提交），所以给一个容忍窗。
const MAX_AGE = Number(argOf('--max-age') || 0) || 60 * 60 * 24; // 默认一天

const newest = (dir, exts) => {
  let best = { mtime: 0, file: '' };
  const walk = d => {
    for (const e of fs.readdirSync(d, { withFileTypes: true })) {
      const p = path.join(d, e.name);
      if (e.isDirectory()) {
        if (e.name === 'target' || e.name === 'out') continue;
        walk(p);
      } else if (exts.includes(path.extname(e.name))) {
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
const shot = newest(gateDir, ['.png']);
if (!shot.file) {
  console.log('STALE out/gate 里没有截图：先跑 `node tools/gate.mjs`');
  process.exit(1);
}

const fmt = ms => new Date(ms).toLocaleString('zh-CN', { hour12: false });
const gap = src.mtime - shot.mtime;
console.log(`源码最新  ${fmt(src.mtime)}  ${path.relative(root, src.file)}`);
console.log(`截图最新  ${fmt(shot.mtime)}  ${path.relative(root, shot.file)}`);

if (gap > MAX_AGE * 1000) {
  const hours = (gap / 3600000).toFixed(1);
  console.log(`STALE 截图比源码旧 ${hours} 小时，--reuse 的绿灯不代表当前代码`);
  console.log('      重截：node tools/gate.mjs            （全量，约 5–10 分钟）');
  console.log('      局部：node tools/gate.mjs --only=<ref>');
  process.exit(1);
}
console.log('OK    截图不比源码旧，--reuse 结果可代表当前代码');