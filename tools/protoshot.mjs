// 原型交互截图：起静态服务器 + Edge headless，点迷你条打开 #pv-cover 后截图。
// node protoshot.mjs --out x.png --width 390 --height 844 --dpr 2 [--q "only=phone&theme=dark"] [--js "selector"]
import { spawn } from 'node:child_process';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const args = process.argv.slice(2);
const argOf = (n, d) => { const i = args.indexOf(n); return i > -1 ? args[i + 1] : d; };
const OUT = argOf('--out', path.resolve('proto.png'));
const W = Number(argOf('--width', 390));
const H = Number(argOf('--height', 844));
const DPR = Number(argOf('--dpr', 2));
const Q = argOf('--q', 'only=phone&theme=dark');
const CLICK = argOf('--click', '.minibar');
const WAIT = Number(argOf('--wait', 1400));
const SERVE_PORT = 8793, CDP_PORT = 9343;
const root = 'D:/MyTranscript/prototypes/android-redesign-2026';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png' };
const server = http.createServer((req, res) => {
  const rel = decodeURIComponent(String(req.url || '').split('?')[0]);
  const abs = path.join(root, rel === '/' ? '/index.html' : rel);
  fs.readFile(abs, (err, buf) => {
    if (err) { res.writeHead(404).end('404'); return; }
    res.writeHead(200, { 'content-type': MIME[path.extname(abs).toLowerCase()] || 'application/octet-stream', 'cache-control': 'no-store' }).end(buf);
  });
});
await new Promise(r => server.listen(SERVE_PORT, '127.0.0.1', r));
const edge = ['C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', 'C:/Program Files/Microsoft/Edge/Application/msedge.exe'].find(p => fs.existsSync(p));
const profileDir = path.join(os.tmpdir(), 'myt-ps-' + process.pid);
const child = spawn(edge, ['--headless=new', `--user-data-dir=${profileDir}`, '--disable-sync', '--disable-gpu',
  `--remote-debugging-port=${CDP_PORT}`, `--window-size=${W},${H}`, `--force-device-scale-factor=${DPR}`, '--no-first-run', 'about:blank'], { stdio: 'ignore' });
let page = null;
for (let i = 0; i < 80 && !page; i++) {
  try { page = (await (await fetch(`http://127.0.0.1:${CDP_PORT}/json/list`)).json()).find(t => t.type === 'page'); } catch {}
  if (!page) await sleep(150);
}
const ws = new WebSocket(page.webSocketDebuggerUrl);
let seq = 0; const pend = new Map();
ws.addEventListener('message', e => { const m = JSON.parse(e.data); if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); } });
await new Promise((r, j) => { ws.addEventListener('open', r); ws.addEventListener('error', j); });
const send = (method, params = {}) => new Promise(res => { const id = ++seq; pend.set(id, res); ws.send(JSON.stringify({ id, method, params })); });
const evaluate = async expr => (await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })).result?.result?.value;
await send('Page.enable');
await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: DPR, mobile: true });
await send('Page.navigate', { url: `http://127.0.0.1:${SERVE_PORT}/index.html?${Q}` });
await sleep(WAIT);
console.log('click =>', await evaluate(`(()=>{const e=document.querySelector(${JSON.stringify(CLICK)});if(!e)return 'missing';e.click();return 'ok';})()`));
await sleep(900);
const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
fs.writeFileSync(OUT, Buffer.from(shot.result.data, 'base64'));
console.log('saved', OUT);
ws.close(); child.kill(); server.close(); process.exit(0);
