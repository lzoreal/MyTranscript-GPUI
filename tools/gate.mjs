// 逐页叠图门禁：我们（MyTranscript，console 主题 1120×700）对真壳（shots/*-1120.png）。
// 用法：
//   node gate.mjs            截新图并比对
//   node gate.mjs --reuse    复用已有 g-<page>-1120.png，只比对（几秒出结果）
//   node gate.mjs --only=reader  只跑名字含 reader 的项
// 退出码：任一页超出该页阈值 → 1。
//
// 阈值为什么不是统一一个数：内容数据不同会主导像素差（真壳 15 个订阅 / 21 条历史，
// 探针 3 个订阅 / 12 条历史），结构对齐后剩下的差值主要是封面排数、列表条数。
// 阈值设在「结构坏了就一定超」的位置：普通页 16，列表/封面类 60。
//
// 性能：截帧全部交给 tools/snap-batch.ps1 在同一个 pwsh 里串行跑（省 50 次 pwsh 冷启动），
// 默认 settle 1600ms（之前 6500ms 纯等待占掉了整轮门禁大半时间；抽样对比阈值不变）。
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const reuse = process.argv.includes('--reuse');
const only = (process.argv.find(a => a.startsWith('--only=')) || '').slice(7);
const OUT = 'out/gate';
const STATE_DIR = path.resolve('out/verify-state');
fs.mkdirSync(OUT, { recursive: true });
const DEFAULT_SETTLE = 1600;
const pages = [
  // home 是数据驱动页：参考壳 15 订阅 / 21 历史，探针用的是真实用户存档（多一个 Crime Junkie 订阅 +
  // 顶部日期串随当天变化），这两处会稳稳贡献 30+ 的差值；结构坏了会到 60 以上，所以阈值单列 40。
  { page: 'home', ref: 'home', limit: 40, note: '数据漂移（多订阅/当天日期）' },
  { page: 'show', ref: 'show', limit: 20 },
  { page: 'library', ref: 'library', limit: 60 },
  { page: 'queue', ref: 'queue', limit: 16 },
  { page: 'history', ref: 'history', limit: 16 },
  { page: 'stats', ref: 'stats', limit: 16 },
  { page: 'settings', ref: 'settings', limit: 16 },
  { page: 'discover', ref: 'discover2', limit: 16 },
  { page: 'radio', ref: 'radio', limit: 16 },
  { page: 'files', ref: 'files', limit: 16 },
  { page: 'downloads', ref: 'downloads', limit: 16 },
  { page: 'inbox', ref: 'inbox', limit: 16 },
  { page: 'favorites', ref: 'favorites', limit: 16 },
  { page: 'notes', ref: 'notes', limit: 16 },
  { page: 'listening', ref: 'listening', limit: 16 },
  { page: 'search', ref: 'search', limit: 16 },
  { page: 'reader', ref: 'player', limit: 16 },
  { page: 'episode', ref: 'episode', limit: 16 },
  { page: 'subs', ref: 'subs4', limit: 16 },
  // 设置页 13 个 pane（真壳 shots/set-<key>-1120.png，按左侧菜单顺序）
  { page: 'settings', sec: 0, ref: 'set-play', limit: 14 },
  // 下拉弹层（自基线）：真壳参考帧要靠点击才能出，本机合成点击进不了窗口，
  // 用 `MYT_SEL=0` 让第一个下拉自开，只守「菜单里每行文案/高亮/宽度」不回归。
  { page: 'settings', sec: 0, ref: 'set-select', limit: 3, self: true, env: 'MYT_SEL=0', settle: 2500 },
  { page: 'settings', sec: 1, ref: 'set-modules', limit: 14 },
  { page: 'settings', sec: 2, ref: 'set-nav', limit: 14 },
  { page: 'settings', sec: 3, ref: 'set-sidebar', limit: 14 },
  { page: 'settings', sec: 4, ref: 'set-study', limit: 14 },
  // set-models 会扫模型目录，冷盘首跑常在 6.5s 时列表还没出来（历史上两次批量首项都是
  // 29.51，单独复跑 10.05）。给这一项更长的 settle，别把冷盘抖动当成回归。
  { page: 'settings', sec: 5, ref: 'set-models', limit: 14, settle: 11000 },
  { page: 'settings', sec: 6, ref: 'set-plugins', limit: 14 },
  { page: 'settings', sec: 7, ref: 'set-reader', limit: 14 },
  { page: 'settings', sec: 8, ref: 'set-theme', limit: 24 },
  { page: 'settings', sec: 9, ref: 'set-auto', limit: 14 },
  { page: 'settings', sec: 10, ref: 'set-rss', limit: 14 },
  { page: 'settings', sec: 11, ref: 'set-data', limit: 14 },
  { page: 'settings', sec: 12, ref: 'set-about', limit: 14 },
  // 视频页（真壳 shots/video-1120.png）：画面内容不同，只比页头骨架与页脚那条
  { page: 'video', ref: 'video', limit: 14, crop: '0,0,1120,230' },
  { page: 'video', ref: 'video-foot', limit: 20, crop: '0,596,1120,700' },
  // 书签页（真壳 shots/bookmarks-1120.png）
  { page: 'bookmarks', ref: 'bookmarks', limit: 16 },
  // #pv-cover 覆盖层（真壳底部那条播放器，shots/player-overlay-1120.png）
  // 参考图是真壳「阅读页 + #pv-cover」：这里也必须从阅读页起，别拿首页当背景
  { page: 'reader', player: true, ref: 'player-overlay', limit: 20 },
  // 浮层/抽屉：不再手工裁切，纳入门禁（crop 只比浮层本体，背景页差异不计）
  { page: 'reader', sheet: 'chapters', ref: 'sheet-chapters', limit: 16, crop: '780,50,1120,215' },
  { page: 'reader', sheet: 'queue', ref: 'sheet-queue', limit: 26, crop: '700,0,1120,700' },
  { page: 'library', sheet: 'builtin', ref: 'sheet-builtin', limit: 22, crop: '320,230,880,480' },
  // 另外三张浮层（睡眠 / 分享 / 工具）此前只有参考图没进门禁
  { page: 'reader', sheet: 'sleep', ref: 'sheet-sleep', limit: 16 },
  { page: 'reader', sheet: 'share', ref: 'sheet-share', limit: 16 },
  { page: 'reader', sheet: 'tools', ref: 'sheet-tools', limit: 14 },
  { page: 'reader', sheet: 'intensive', ref: 'sheet-intensive', limit: 18 },
  // —— 自基线（self）门禁 ——
  // 章节 / 金句两屏真壳侧没有可复现的参考帧：study 插件要配好 LLM 才会出这两屏，
  // 而 `refshot.mjs` 只能整页导航、点不到面板（真壳脚本全是 IIFE，CDP 也调不到内部函数）。
  // 所以这两条比对的是**我们自己的上一版**（`shots/self/`），闸口 3.0：
  // 只防回归，不证明 1:1。文案与版式仍按真壳 `ui.js` 逐条核对，见 ARCHITECTURE §10。
  {
    page: 'episode', ref: 'self-study-chapters', base: 'self-study-extra', self: true, limit: 3, scroll: 60, scrollAt: '1200,700', crop: '664,175,1112,325',
    env: `MYT_PAUSE=1;MYT_STUDY=episode;MYT_STATE_DIR=${STATE_DIR}`,
  },
  {
    page: 'episode', ref: 'self-study-quotes', base: 'self-study-extra', self: true, limit: 3, scroll: 60, scrollAt: '1200,700', crop: '664,335,1112,615',
    env: `MYT_PAUSE=1;MYT_STUDY=episode;MYT_STATE_DIR=${STATE_DIR}`,
  },
  // 逐词高亮（下划线跟着词走）：真壳侧没法把播放位置钉到 28:10 再抓帧，
  // 只能锁「我们自己的 1689.30s 一帧」——它会随 1 处回归立刻变样（下划线回到最后一个词、
  // 跟随滚动丢了、已读/未读两档亮度错了），所以自基线在这里够用。
  // 取 1689.30（词 "myself," 说到一半）而不是整秒：换词瞬间整词还在 160ms 淡入里，量到的带子是叠暗的。
  {
    page: 'reader', ref: 'self-word-follow', self: true, limit: 3, env: 'MYT_AT=1689.30', settle: 2000,
  },
  // 全屏壁纸模式（真壳 #wallpaper）：三帧守住「歌词版式（原型主题）+ 逐词带子 / 样式面板 / 监控日志版」。
  // 真实壳侧同样没法脚本化进全屏壁纸，所以走自基线；版式与配色逐条照真壳 player.css 与主题包 CSS。
  {
    page: 'reader', ref: 'self-wallpaper', self: true, limit: 3, env: 'MYT_PAUSE=1;MYT_AT=51;MYT_WP=1', settle: 2000,
  },
  {
    page: 'reader', ref: 'self-wallpaper-panel', self: true, limit: 3, env: 'MYT_PAUSE=1;MYT_AT=51;MYT_WP=1;MYT_WP_PANEL=1', settle: 2000,
  },
  {
    page: 'reader', ref: 'self-wallpaper-log', self: true, limit: 3, theme: 'surveillance', env: 'MYT_PAUSE=1;MYT_AT=51;MYT_WP=1', settle: 2000,
  },
  // 海报墙阅读页（body.player-open）：底栏控件/进度条、顶栏渐变、去分隔线、暖色光斑。
  // 真壳 clean 配置字幕关闭，底栏只显示倍速与更多，无法覆盖字幕开启的三快捷项；
  // 这一帧作为自基线，守住整块骨架、字重、间距与光斑不回归。
  {
    page: 'reader', ref: 'self-poster-reader', self: true, limit: 3, theme: 'ct-pack-folia-poster',
    env: 'MYT_PAUSE=1;MYT_AT=36', settle: 2000,
  },
  // 沉浸阅读（真壳 setImmersive）：藏底部 dock 与阅读顶栏动作，左下角浮封面缩略图（点它 / Esc 退出）。
  {
    page: 'reader', ref: 'self-immersive', self: true, limit: 3, env: 'MYT_PAUSE=1;MYT_AT=51;MYT_IMMERSIVE=1', settle: 2000,
  },
  // —— 海报墙主题（ct-pack-folia-poster）自回归基线（self）——
  // 2026-12-18 决策：海报墙美学评审（docs/reviews/海报墙美学一致性评审.md）落地后，海报墙页
  // 不再对真壳叠图——「去容器 / 暗房底 / 印在海报上」这类改动是有意偏离 1:1 的，
  // 对真壳算差只会把正确的方向判红。改为比对 shots/self/self-poster-*.png（我们自己的上一版），
  // 只守回归。console 等其它主题仍走上面对真壳的条目，逐像素 1:1 的要求不变。
  // 重写命令：node tools/gate.mjs --update-self --only=self-poster
  // 在线数据页（discover 榜单 / radio 电台目录）不进自基线：数据随时间变，守不住。
  { page: 'home', ref: 'self-poster-home', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'library', ref: 'self-poster-library', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'show', ref: 'self-poster-show', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000, env: 'MYT_SHOW=the-daily' },
  { page: 'episode', ref: 'self-poster-episode', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000, env: 'MYT_EP=35451939-87b4-4c1d-bbc6-693c40725c0b' },
  { page: 'settings', ref: 'self-poster-settings', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'queue', ref: 'self-poster-queue', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'history', ref: 'self-poster-history', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'stats', ref: 'self-poster-stats', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'inbox', ref: 'self-poster-inbox', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'favorites', ref: 'self-poster-favorites', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'notes', ref: 'self-poster-notes', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'bookmarks', ref: 'self-poster-bookmarks', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'downloads', ref: 'self-poster-downloads', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'files', ref: 'self-poster-files', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'search', ref: 'self-poster-search', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'subs', ref: 'self-poster-subs', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'listening', ref: 'self-poster-listening', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'bites', ref: 'self-poster-bites', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
  { page: 'excerpts', ref: 'self-poster-excerpts', self: true, theme: 'ct-pack-folia-poster', limit: 3, settle: 3000 },
];

const sh = (cmd, args) => execFileSync(cmd, args, { stdio: 'pipe', encoding: 'utf8' });
const rows = [];
let failed = 0;
const updateSelf = process.argv.includes('--update-self');

// 1) 先把所有要重截的条目整理出来；同一个 base 帧（章节/金句共用）只截一次。
const prepared = [];
const jobsById = new Map();
for (const item of pages) {
  const { page, ref, sec, sheet, player, base, self, env, scroll, scrollAt, theme, settle } = item;
  if (only && !ref.includes(only)) continue;
  const frame = base || ref;
  const ours = self || sheet || player ? `${OUT}/g-${frame}-1120.png` : sec === undefined ? `${OUT}/g-${page}-1120.png` : `${OUT}/g-set-${ref.replace('set-', '')}-1120.png`;
  const reference = self ? `shots/self/${frame}-1120.png` : `shots/${ref}-1120.png`;
  const snapOut = `${OUT}/` + (self || sheet || player ? `g-${frame}` : sec === undefined ? `g-${page}` : ours.replace(`${OUT}/`, '').replace('-1120.png', ''));
  const needSnap = updateSelf || !reuse || !fs.existsSync(ours);
  const itemEnv =
    env !== undefined ? env
    : page === 'show' ? 'MYT_SHOW=the-daily'
    : page === 'episode' ? 'MYT_EP=35451939-87b4-4c1d-bbc6-693c40725c0b'
    : '';
  if (needSnap) {
    const job = {
      id: snapOut,
      out: `${snapOut}.png`,
      page,
      theme: theme ?? 'console',
      settle: settle ?? DEFAULT_SETTLE,
      ...(sec !== undefined ? { sec } : {}),
      ...(sheet ? { sheet } : {}),
      ...(player ? { player: true } : {}),
      ...(itemEnv ? { env: itemEnv } : {}),
      ...(scroll ? { scroll, scrollAt: scrollAt ?? '' } : {}),
    };
    if (!jobsById.has(job.id)) jobsById.set(job.id, job);
  }
  prepared.push({ item, frame, ours, reference, snapOut, needSnap });
}

// 2) 一个 pwsh 批次串行截完全部需要的帧（每项仍独立起停 app 进程 + 干净 MYT_* 环境）。
const jobResults = new Map();
if (jobsById.size > 0) {
  const jobsFile = `${OUT}/snap-jobs.json`;
  fs.writeFileSync(jobsFile, JSON.stringify([...jobsById.values()], null, 2));
  let stdout = '';
  try {
    stdout = sh('pwsh', ['-NoProfile', '-File', 'tools/snap-batch.ps1', '-Jobs', jobsFile]);
  } catch (e) {
    stdout = `${e.stdout ?? ''}`;
  }
  const line = stdout.split(/\r?\n/).reverse().find(l => l.startsWith('SNAP_BATCH_RESULT '));
  if (line) {
    const arr = JSON.parse(line.slice('SNAP_BATCH_RESULT '.length));
    for (const r of Array.isArray(arr) ? arr : [arr]) jobResults.set(r.id, r);
  }
}

// 3) 缩放 + 比对（仍保持单进程一页，耗时已只剩几十毫秒级）。
for (const { item, frame, ours, reference, snapOut, needSnap } of prepared) {
  const { page, ref, limit, sec, self, note } = item;
  const res = jobResults.get(snapOut);
  if (needSnap && (!res || !res.ok)) {
    failed += 1;
    rows.push({ page, ref, avg: null, limit, ok: false, note: res?.error ? `截图失败：${res.error}` : '截图失败（批次无结果）' });
    continue;
  }
  if (needSnap) {
    sh('node', ['tools/resize.mjs', `${snapOut}.png`, ours, '1120', '700']);
  }
  if (self && updateSelf) {
    fs.mkdirSync('shots/self', { recursive: true });
    fs.copyFileSync(ours, reference);
    rows.push({ page, ref, avg: 0, limit, ok: true, note: '基线已更新' });
    continue;
  }
  if (!fs.existsSync(reference)) {
    rows.push({ page, ref, avg: null, limit, note: self ? '缺自基线（先跑 --update-self）' : '缺参考图' });
    continue;
  }
  const tag = sec === undefined ? page : ref;
  const diffArgs = ['tools/diff.mjs'];
  if (item.crop) diffArgs.push('--crop', item.crop);
  diffArgs.push(reference, ours, `${OUT}/d-${tag}.png`);
  const out = sh('node', diffArgs);
  const m = out.match(/总体平均差\s*([\d.]+)/);
  const avg = m ? parseFloat(m[1]) : null;
  const ok = avg !== null && avg <= limit;
  if (!ok) failed += 1;
  rows.push({ page, ref, avg, limit, ok, note });
}

console.log('item             page/ref   avg/255 limit  status');
for (const r of rows) {
  const avg = r.avg === null ? '   —  ' : r.avg.toFixed(2).padStart(6);
  const label = r.ref && r.ref !== r.page ? `${r.page}/${r.ref}` : r.page;
  console.log(`${r.ref.padEnd(16)} ${label.padEnd(18)} ${avg}  ${String(r.limit).padStart(3)}   ${r.ok ? 'ok' : 'FAIL'}${r.note ? '  ' + r.note : ''}`);
}
const passed = rows.filter(r => r.ok).length;
fs.writeFileSync(`${OUT}/gate-report.json`, JSON.stringify({
  at: new Date().toISOString(),
  reusedFrames: reuse,
  items: rows.length,
  pass: passed,
  fail: rows.length - passed,
  rows,
}, null, 2));
console.log(`\n${passed}/${rows.length} 项在阈值内`);
process.exit(failed ? 1 : 0);