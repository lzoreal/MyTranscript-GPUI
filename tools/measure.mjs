// 真壳量测：node measure.mjs <route> <width> <height> [outDir]
// 产出 shots/<slug>-<w>.png（参考图）与 shots/<slug>-<w>.json（顶层 rect/字号/内距指纹）。
import fs from 'node:fs';
import path from 'node:path';

const route = process.argv[2] || '#/home';
const W = Number(process.argv[3] || 1067);
const H = Number(process.argv[4] || 700);
const outDir = process.argv[5] || path.resolve('shots');
const slug = route.replace(/[#/]/g, '').replace(/[^\w-]/g, '') || 'home';
fs.mkdirSync(outDir, { recursive: true });

const sleep = ms => new Promise(r => setTimeout(r, ms));
const list = await (await fetch('http://127.0.0.1:9333/json/list')).json();
const page = list.find(t => t.type === 'page' && /player\.html/.test(t.url));
if (!page) throw new Error('没找到真壳页面（先起 exe + --remote-debugging-port=9333）');
const ws = new WebSocket(page.webSocketDebuggerUrl);
let seq = 0; const pend = new Map();
ws.addEventListener('message', e => { const m = JSON.parse(e.data); if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); } });
await new Promise(r => ws.addEventListener('open', r));
const send = (m, p = {}) => new Promise(res => { const id = ++seq; pend.set(id, res); ws.send(JSON.stringify({ id, method: m, params: p })); });
const ev = async e => (await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true }))?.result?.result?.value;

await send('Page.enable');
await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: false });
await sleep(350);
await ev(`location.hash=${JSON.stringify(route)}`);
await sleep(1000);

const geo = await ev(`(() => {
  const r = e => { const b = e.getBoundingClientRect(), s = getComputedStyle(e);
    return { c: (e.className || '').toString().slice(0, 40), x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height),
      f: s.fontSize + '/' + s.fontWeight, ls: s.letterSpacing, pad: s.padding, gap: s.gap === 'normal' ? '' : s.gap }; };
  const sel = ['.sidebar', '.topbar', '.page.active', '.ledger-mast', '.page-head', '.card', '.pod-grid', '#mini-player', '.mini-main'];
  const out = { route: location.hash, size: innerWidth + 'x' + innerHeight };
  for (const s of sel) { const e = document.querySelector(s); if (e) out[s] = r(e); }
  return out;
})()`);
const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
const png = path.join(outDir, `${slug}-${W}.png`);
fs.writeFileSync(png, Buffer.from(shot.result.data, 'base64'));
fs.writeFileSync(path.join(outDir, `${slug}-${W}.json`), JSON.stringify(geo, null, 1));
console.log(`real ${route} @${W} -> ${png}`);
console.log(JSON.stringify(geo));
ws.close();
process.exit(0);
