// Captura una URL a un ancho/alto dado usando el Chrome/Edge local por DevTools Protocol.
// Sin dependencias (Node >= 22). Uso:
//   node capture.mjs <url> <ancho> <alto> <salida.png> [js-a-evaluar] [fullPage=0|1]
// Variables opcionales: CHROME_PATH; MOCK_API=<archivo.json> con {"/api/ruta": cuerpo, ...} para simular
// respuestas (p. ej. /api/auth/me con un usuario ficticio) sin credenciales ni backend de datos reales.
// Los anchos <= 768 se emulan como móvil con DPR 2.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const [url, w, h, out, evalJs = '', full = '0'] = process.argv.slice(2);
if (!url || !w || !h || !out) {
  console.error('Uso: node capture.mjs <url> <ancho> <alto> <salida.png> [js] [fullPage=0|1]');
  process.exit(2);
}
const candidates = [
  process.env.CHROME_PATH,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/usr/bin/google-chrome',
  '/usr/bin/chromium',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
].filter(Boolean);
const chromePath = candidates.find((p) => existsSync(p));
if (!chromePath) {
  console.error('No se encontró Chrome/Edge. Define CHROME_PATH.');
  process.exit(2);
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const profile = mkdtempSync(join(tmpdir(), 'sn-capture-'));
const port = 9300 + Math.floor(Math.random() * 500);
const chrome = spawn(
  chromePath,
  ['--headless=new', '--disable-gpu', '--hide-scrollbars', `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`, 'about:blank'],
  { stdio: 'ignore' },
);
const cleanup = () => {
  chrome.kill();
  try { rmSync(profile, { recursive: true, force: true }); } catch { /* el perfil puede seguir bloqueado un instante */ }
};

try {
  let page;
  for (let i = 0; i < 50 && !page; i++) {
    try { page = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find((t) => t.type === 'page'); } catch { /* aún arrancando */ }
    if (!page) await sleep(200);
  }
  if (!page) throw new Error('Chrome no expuso el puerto de depuración');
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((r) => (ws.onopen = r));
  let id = 0;
  const pending = new Map();
  const mocks = process.env.MOCK_API ? JSON.parse(readFileSync(process.env.MOCK_API, 'utf8')) : null;
  const send = (method, params = {}) => new Promise((res) => { const i = ++id; pending.set(i, res); ws.send(JSON.stringify({ id: i, method, params })); });
  ws.onmessage = (m) => {
    const d = JSON.parse(m.data);
    if (d.method === 'Fetch.requestPaused') {
      const { requestId, request } = d.params;
      const path = new URL(request.url).pathname;
      if (request.method !== 'GET') console.log('REQ', request.method, path, request.postData ?? '');
      // Claves "METODO /ruta" (p. ej. "POST /api/x") toman prioridad; el valor puede ser {"__status":409,"__body":{...}}.
      const key = Object.keys(mocks ?? {}).find((k) => k === `${request.method} ${path}`)
        ?? Object.keys(mocks ?? {}).find((k) => !k.includes(' ') && (path === k || (k.endsWith('*') && path.startsWith(k.slice(0, -1)))));
      if (key && !(request.method !== 'GET' && !key.includes(' '))) {
        const v = mocks[key];
        const status = v && v.__status ? v.__status : 200;
        const body = v && v.__status ? v.__body : v;
        send('Fetch.fulfillRequest', { requestId, responseCode: status, responseHeaders: [{ name: 'Content-Type', value: 'application/json' }], body: Buffer.from(JSON.stringify(body)).toString('base64') });
      } else {
        if (mocks) console.log('PASS', request.method, path);
        send('Fetch.continueRequest', { requestId });
      }
      return;
    }
    pending.get(d.id)?.(d);
    pending.delete(d.id);
  };

  const W = +w, H = +h;
  await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: W <= 768 ? 2 : 1, mobile: W <= 768 });
  await send('Page.enable');
  if (mocks) await send('Fetch.enable', { patterns: [{ urlPattern: '*/api/*' }] });
  await send('Page.navigate', { url });
  await sleep(3500);
  if (evalJs) {
    const r = await send('Runtime.evaluate', { expression: evalJs, awaitPromise: true, returnByValue: true });
    if (r.result?.result?.value !== undefined) console.log(JSON.stringify(r.result.result.value));
    await sleep(1200);
  }
  const m = await send('Runtime.evaluate', {
    expression: 'JSON.stringify({scrollWidth:document.documentElement.scrollWidth,clientWidth:document.documentElement.clientWidth,scrollHeight:document.documentElement.scrollHeight})',
    returnByValue: true,
  });
  const dims = JSON.parse(m.result.result.value);
  console.log('metrics', m.result.result.value, dims.scrollWidth > dims.clientWidth ? 'DESBORDE HORIZONTAL' : 'sin desborde horizontal');
  const params = { format: 'png' };
  if (full === '1') {
    params.clip = { x: 0, y: 0, width: W, height: Math.min(dims.scrollHeight, 4000), scale: 1 };
    params.captureBeyondViewport = true;
  }
  const shot = await send('Page.captureScreenshot', params);
  writeFileSync(out, Buffer.from(shot.result.data, 'base64'));
  ws.close();
} finally {
  cleanup();
}
process.exit(0);
