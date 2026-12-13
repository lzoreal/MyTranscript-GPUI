// 桌面形态的「参考图」：内置静态服务器 + Edge headless + CDP，按 1440×900 截真实站点。
// 用法：node refshot.mjs "#/home" D:/gpui-probe/ref-home.png [--wait 2500]
import { spawn } from 'node:child_process';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const ROUTE = process.argv[2] || '#/home';
const OUT = process.argv[3] || 'D:/gpui-probe/ref.png';
const argOf = n => (process.argv.indexOf(n) > -1 ? process.argv[process.argv.indexOf(n) + 1] : null);
const WAIT = Number(argOf('--wait') || 2500);
const W = Number(argOf('--width') || 1440);
const H = Number(argOf('--height') || 900);
const THEME = argOf('--theme') || '';
const SERVE_PORT = 8767;
const CDP_PORT = 9336;

const edge = [
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
].find(p => fs.existsSync(p));
if (!edge) throw new Error('找不到 Edge');

const siteRoot = path.resolve('D:/MyTranscript/site');
const sleep = ms => new Promise(r => setTimeout(r, ms));
const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.webp': 'image/webp',
};
const server = http.createServer((req, res) => {
  let rel = decodeURIComponent(String(req.url || '/').split('?')[0]);
  if (rel === '/' || rel === '') rel = '/player.html';
  const abs = path.join(siteRoot, rel);
  if (!abs.startsWith(siteRoot)) return res.writeHead(403).end();
  fs.readFile(abs, (err, buf) => {
    if (err) return res.writeHead(404, { 'content-type': 'text/plain' }).end('404');
    res.writeHead(200, { 'content-type': MIME[path.extname(abs).toLowerCase()] || 'application/octet-stream', 'cache-control': 'no-store' });
    res.end(buf);
  });
});
await new Promise(r => server.listen(SERVE_PORT, '127.0.0.1', r));

const profileDir = path.join(os.tmpdir(), 'myt-refshot-' + Date.now());
fs.mkdirSync(profileDir, { recursive: true });
const child = spawn(edge, [
  '--headless=new', `--user-data-dir=${profileDir}`, `--disk-cache-dir=${path.join(profileDir, 'cache')}`,
  '--disable-sync', '--disable-background-networking', '--disable-component-update',
  '--disable-default-apps', '--no-first-run', '--no-default-browser-check',
  `--remote-debugging-port=${CDP_PORT}`, '--hide-scrollbars', `--window-size=${W},${H}`,
  '--force-device-scale-factor=1', 'about:blank',
], { stdio: 'ignore' });

async function waitTargets() {
  for (let i = 0; i < 80; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${CDP_PORT}/json/list`)).json();
      const p = list.find(t => t.type === 'page');
      if (p) return p;
    } catch {}
    await sleep(150);
  }
  throw new Error('调试端口没起来');
}

const page = await waitTargets();
const ws = new WebSocket(page.webSocketDebuggerUrl);
let seq = 0;
const pending = new Map();
ws.addEventListener('message', e => {
  const m = JSON.parse(e.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); }
});
await new Promise((res, rej) => { ws.addEventListener('open', res); ws.addEventListener('error', rej); });
const send = (method, params = {}) => new Promise(res => { const id = ++seq; pending.set(id, res); ws.send(JSON.stringify({ id, method, params })); });
const evaluate = async expr => (await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })).result?.result?.value;

await send('Page.enable');
await send('Network.enable');
await send('Network.setCacheDisabled', { cacheDisabled: true });
await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: false });
if (THEME) { /* 先把主题塞进 localStorage，页面加载时就会落到 data-theme */ }
await send('Page.navigate', { url: `http://127.0.0.1:${SERVE_PORT}/player.html` });
await sleep(WAIT);
if (THEME) {
  await evaluate(`(() => { localStorage.setItem('myt-theme', ${JSON.stringify(THEME)}); return 1; })()`);
  await send('Page.navigate', { url: `http://127.0.0.1:${SERVE_PORT}/player.html` });
  await sleep(WAIT);
}
await evaluate(`(() => { if (location.hash !== ${JSON.stringify(ROUTE)}) { location.hash = ${JSON.stringify(ROUTE)}; window.dispatchEvent(new HashChangeEvent('hashchange')); } return location.hash; })()`);
await sleep(1200);
const extra = argOf('--js');
if (extra) {
  const out = await evaluate(extra);
  console.log('js =>', JSON.stringify(out));
  await sleep(Number(argOf('--after') || 1400));
}

const ui = await evaluate('document.documentElement.dataset.ui');
const theme = await evaluate('document.documentElement.dataset.theme');
const title = await evaluate('document.title');
console.log(`route=${ROUTE} ui=${ui} theme=${theme} title=${title}`);
const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, Buffer.from(shot.result.data, 'base64'));
console.log(`saved ${OUT}`);
ws.close();
child.kill();
server.close();
process.exit(0);
