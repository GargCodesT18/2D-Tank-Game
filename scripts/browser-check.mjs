// Uses the installed Chrome/Edge and Node 22's WebSocket; no npm packages or browser downloads.
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { once } from 'node:events';

const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf(name); return i < 0 ? fallback : args[i + 1]; };
const browserName = option('--browser', 'chrome');
const base = new URL(option('--url', 'http://127.0.0.1:8080')).origin;
const executable = option('--executable', browserName === 'edge' ? 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' : 'C:/Program Files/Google/Chrome/Application/chrome.exe');
const out = path.resolve(option('--output', `verification/browser/${browserName}`));
await mkdir(out, { recursive: true });
const profile = path.join(out, `profile-${Date.now()}`);
const checks = [], problems = [], networkFailures = [], contexts = [], clients = [];
let browser, cdp;
const mark = label => { checks.push(label); process.stdout.write(`PASS ${label}\n`); };
const pause = ms => new Promise(resolve => setTimeout(resolve, ms));

class CDP {
  constructor(ws) {
    this.ws = ws; this.next = 0; this.pending = new Map(); this.events = [];
    ws.addEventListener('message', event => {
      const data = JSON.parse(event.data);
      if (data.id) {
        const p = this.pending.get(data.id); if (!p) return;
        this.pending.delete(data.id); clearTimeout(p.timer);
        if (data.error) p.reject(new Error(data.error.message)); else p.resolve(data.result);
      } else for (const f of this.events) f(data);
    });
  }
  call(method, params = {}, sessionId) {
    const id = ++this.next;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error(`CDP timeout: ${method}`)); }, 12000);
      this.pending.set(id, { resolve, reject, timer });
      this.ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }));
    });
  }
}
async function evaluate(p, expression) {
  const r = await cdp.call('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }, p.session);
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ': ' + (r.exceptionDetails.exception?.description || ''));
  return r.result.value;
}
async function waitFor(test, label, timeout = 9000) {
  const deadline = Date.now() + timeout;
  while (Date.now() < deadline) { const value = await test(); if (value) return value; await pause(50); }
  throw new Error(`Timed out: ${label}`);
}
async function click(p, id) { await evaluate(p, `document.getElementById(${JSON.stringify(id)}).click()`); }
async function setValue(p, id, value) {
  await evaluate(p, `(() => { const e = document.getElementById(${JSON.stringify(id)}); e.value = ${JSON.stringify(value)}; e.dispatchEvent(new Event('change', {bubbles:true})); })()`);
}
async function shown(p, id) { return evaluate(p, `!document.getElementById(${JSON.stringify(id)}).hidden`); }
async function screenshot(p, name) {
  const r = await cdp.call('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true }, p.session);
  await writeFile(path.join(out, `${name}.png`), Buffer.from(r.data, 'base64'));
}
async function page(url = base) {
  const { browserContextId } = await cdp.call('Target.createBrowserContext'); contexts.push(browserContextId);
  const { targetId } = await cdp.call('Target.createTarget', { url: 'about:blank', browserContextId });
  const { sessionId } = await cdp.call('Target.attachToTarget', { targetId, flatten: true });
  const p = { session: sessionId, targetId, latest: {}, sent: [], states: [], stateCount: 0 }; clients.push(p);
  await cdp.call('Page.enable', {}, sessionId); await cdp.call('Runtime.enable', {}, sessionId); await cdp.call('Network.enable', {}, sessionId);
  await cdp.call('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1060, deviceScaleFactor: 1, mobile: false }, sessionId);
  await cdp.call('Page.navigate', { url }, sessionId);
  await waitFor(() => evaluate(p, `!!document.getElementById('deploy') && !document.getElementById('deploy').disabled`), 'game catalog');
  return p;
}
function commandFrames(p, type) { return p.sent.filter(m => m.type === type); }
function localTank(p) { return p.latest.state?.tanks.find(t => t.id === p.latest.session?.playerId); }

try {
  const health = await fetch(`${base}/health`); assert.equal(health.status, 200);
  browser = spawn(executable, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--no-default-browser-check', '--disable-background-networking', '--disable-component-update', '--disable-features=Translate', '--remote-allow-origins=http://localhost', 'about:blank'], { windowsHide: true, stdio: ['ignore', 'ignore', 'pipe'] });
  const endpoint = await new Promise((resolve, reject) => {
    let text = '';
    const timer = setTimeout(() => reject(new Error('Browser debugging endpoint unavailable')), 15000);
    browser.on('error', reject); browser.on('exit', code => reject(new Error(`Browser exited ${code}`)));
    browser.stderr.on('data', data => { text += data; const match = text.match(/DevTools listening on (ws:\/\/[^\s]+)/); if (match) { clearTimeout(timer); resolve(match[1]); } });
  });
  const ws = new WebSocket(endpoint); await once(ws, 'open'); cdp = new CDP(ws);
  const version = await cdp.call('Browser.getVersion');
  cdp.events.push(event => {
    const p = clients.find(p => p.session === event.sessionId); if (!p) return;
    const data = event.params;
    if (event.method === 'Runtime.exceptionThrown') problems.push({ kind: 'exception', text: data.exceptionDetails.exception?.description || data.exceptionDetails.text });
    if (event.method === 'Runtime.consoleAPICalled' && data.type === 'error') problems.push({ kind: 'console', text: data.args.map(v => v.value || v.description).join(' ') });
    if (event.method === 'Network.responseReceived' && data.response.url.startsWith(base) && data.response.status >= 400) networkFailures.push({ status: data.response.status, path: new URL(data.response.url).pathname });
    if (event.method === 'Network.requestWillBeSent' && data.request.url.startsWith(base)) assert(!data.request.url.includes('invite='), 'Invitation must not enter HTTP request URLs');
    if (event.method === 'Network.webSocketFrameReceived' && data.response.opcode === 1) {
      const message = JSON.parse(data.response.payloadData); p.latest[message.type] = message;
      if (message.type === 'state') {
        p.stateCount++; p.states.push(message); if (p.states.length > 40) p.states.shift();
        assert(!data.response.payloadData.includes('127.0.0.1'), 'No player addresses in state');
        assert(!data.response.payloadData.includes('resume'), 'No recovery credentials in state');
      }
    }
    if (event.method === 'Network.webSocketFrameSent' && data.response.opcode === 1) {
      const message = JSON.parse(data.response.payloadData); p.sent.push(message); if (p.sent.length > 200) p.sent.shift();
    }
  });

  const solo = await page();
  assert.equal(await evaluate(solo, `document.querySelectorAll('.tank-card').length`), 4);
  assert.equal(await evaluate(solo, `document.getElementById('map').options.length`), 6);
  await screenshot(solo, '01-menu'); mark('Menu, four tank classes, six arenas, catalog and assets');
  await setValue(solo, 'name', 'Browser Pilot'); await setValue(solo, 'bots', '1'); await setValue(solo, 'difficulty', 'EASY');
  await click(solo, 'deploy');
  await waitFor(() => solo.latest.state?.tanks.length === 2 && shown(solo, 'battle'), 'solo deployment');
  assert.equal(solo.latest.room.solo, true); mark('Solo deploys the real Java AI world');
  await cdp.call('Page.bringToFront', {}, solo.session);
  await evaluate(solo, `document.getElementById('game').focus()`);
  const beforeX = localTank(solo).x;
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyDown', key: 'd', code: 'KeyD', windowsVirtualKeyCode: 68 }, solo.session);
  await waitFor(() => localTank(solo).x > beforeX + 15, 'keyboard movement');
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyUp', key: 'd', code: 'KeyD', windowsVirtualKeyCode: 68 }, solo.session);
  const rect = await evaluate(solo, `(() => { const r = document.getElementById('game').getBoundingClientRect(); return {x:r.x,y:r.y,w:r.width,h:r.height}; })()`);
  await cdp.call('Input.dispatchMouseEvent', { type: 'mouseMoved', x: rect.x + rect.w * .65, y: rect.y + rect.h * .45 }, solo.session);
  await cdp.call('Input.dispatchMouseEvent', { type: 'mousePressed', button: 'left', buttons: 1, clickCount: 1, x: rect.x + rect.w * .65, y: rect.y + rect.h * .45 }, solo.session);
  await waitFor(() => localTank(solo).shots > 0, 'mouse firing');
  await cdp.call('Input.dispatchMouseEvent', { type: 'mouseReleased', button: 'left', buttons: 0, clickCount: 1, x: rect.x + rect.w * .65, y: rect.y + rect.h * .45 }, solo.session);
  mark('Real browser keyboard movement, mouse aim, firing and server snapshots');
  await click(solo, 'options'); await waitFor(() => solo.latest.room.paused, 'solo pause');
  await pause(150); const elapsed = solo.latest.state.elapsed; await pause(180); assert.equal(solo.latest.state.elapsed, elapsed);
  await evaluate(solo, `document.getElementById('settings-dialog').close()`);
  await waitFor(() => solo.latest.state.elapsed > elapsed, 'solo resume'); mark('Settings pause and resume the solo simulation');
  await screenshot(solo, '02-solo-battle');

  const identity = solo.latest.session.playerId, roomId = solo.latest.session.roomId, epoch = solo.latest.state.epoch;
  solo.latest.session = null;
  await cdp.call('Page.reload', {}, solo.session);
  await waitFor(() => solo.latest.session?.roomId === roomId && solo.latest.room?.paused && shown(solo, 'battle'), 'refresh recovery');
  assert.equal(solo.latest.session.playerId, identity); assert.equal(solo.latest.state.epoch, epoch);
  await click(solo, 'options'); await evaluate(solo, `document.getElementById('settings-dialog').close()`);
  await waitFor(() => !solo.latest.room.paused, 'resume recovered solo'); mark('Browser refresh recovers the same player and match, including paused solo');
  for (const [width, height] of [[900, 700], [1920, 1080], [640, 900]]) {
    await cdp.call('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false }, solo.session);
    await pause(100);
    const sizes = await evaluate(solo, `({scroll:document.documentElement.scrollWidth,width:innerWidth,canvas:document.getElementById('game').width})`);
    assert(sizes.scroll <= sizes.width, `No horizontal overflow at ${width}`); assert(sizes.canvas > 0);
    await screenshot(solo, `03-battle-${width}`);
  }
  mark('Canvas resize and layout at 900, 1920 and 640 pixels');
  await click(solo, 'options'); await click(solo, 'leave-game'); await waitFor(() => shown(solo, 'menu'), 'leave solo');

  // Play a genuine combat scenario through mouse/keyboard input; never inject health/results.
  const reports = await page();
  await setValue(reports, 'map', 'TRAINING_GROUNDS'); await setValue(reports, 'bots', '1'); await setValue(reports, 'difficulty', 'EASY');
  await evaluate(reports, `document.querySelector('[data-tank="GUARDIAN"]').click()`); await click(reports, 'deploy');
  await waitFor(() => reports.latest.state?.tanks.length === 2, 'report scenario deployment');
  await cdp.call('Page.bringToFront', {}, reports.session); await evaluate(reports, `document.getElementById('game').focus()`);
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyDown', key: ' ', code: 'Space', windowsVirtualKeyCode: 32 }, reports.session);
  await waitFor(async () => {
    if (reports.latest.state?.phase === 'OVER') return true;
    const enemy = reports.latest.state?.tanks.find(t => t.id === 2); if (!enemy) return false;
    const r = await evaluate(reports, `(() => {const r=document.getElementById('game').getBoundingClientRect();return {x:r.x,y:r.y,w:r.width,h:r.height};})()`);
    const s = Math.min(r.w / 1000, r.h / 620);
    await cdp.call('Input.dispatchMouseEvent', { type: 'mouseMoved', x: r.x + (r.w - 1000 * s) / 2 + enemy.x * s, y: r.y + (r.h - 620 * s) / 2 + enemy.y * s }, reports.session);
    return false;
  }, 'combat victory', 45000);
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyUp', key: ' ', code: 'Space', windowsVirtualKeyCode: 32 }, reports.session);
  await waitFor(() => shown(reports, 'results'), 'victory report');
  assert.equal(await evaluate(reports, `document.getElementById('outcome').textContent`), 'VICTORY.');
  assert.equal(reports.latest.state.winner, 1); assert(localTank(reports).kills > 0);
  await screenshot(reports, '04-victory'); mark('Genuine combat victory and correctly ranked browser match report');
  const reportEpoch = reports.latest.state.epoch; await click(reports, 'replay');
  await waitFor(() => reports.latest.state?.epoch !== reportEpoch && reports.latest.state?.phase === 'PLAYING', 'fresh replay');
  assert.equal(localTank(reports).hp, localTank(reports).maxHp); assert.equal(localTank(reports).shots, 0);
  await waitFor(() => reports.latest.state?.phase === 'OVER' && shown(reports, 'results'), 'AI defeat report', 60000);
  assert.equal(await evaluate(reports, `document.getElementById('outcome').textContent`), 'DEFEAT.');
  await screenshot(reports, '04-defeat'); mark('Replay resets health/statistics and real AI combat produces the defeat report');
  await click(reports, 'result-menu'); await waitFor(() => shown(reports, 'menu'), 'leave report');

  const host = await page();
  await evaluate(host, `document.querySelector('[data-mode="create"]').click()`); await setValue(host, 'name', 'Squad Host'); await click(host, 'deploy');
  await waitFor(() => host.latest.invite?.url && shown(host, 'lobby'), 'host private lobby');
  const invitation = host.latest.invite.url; assert.equal(new URL(invitation).origin, base); assert.match(new URL(invitation).hash, /^#invite=[\w-]{32}$/);
  const squad = [host];
  for (let i = 1; i < 6; i++) {
    const guest = await page(invitation); squad.push(guest);
    await setValue(guest, 'name', `Pilot ${i + 1}`); await click(guest, 'deploy');
    await waitFor(() => guest.latest.session?.playerId === i + 1, `guest ${i + 1} join`);
    assert.equal(await evaluate(guest, 'location.hash'), '', 'Invitation fragment scrubbed');
  }
  await waitFor(() => host.latest.room.players.length === 6, 'six-person lobby');
  await screenshot(host, '04-six-player-lobby'); mark('Invitation opens in five isolated browser sessions and fills six seats');
  for (const p of squad) await click(p, 'ready');
  await waitFor(() => evaluate(host, `!document.getElementById('start').disabled`), 'all ready'); await click(host, 'start');
  await waitFor(() => squad.every(p => p.latest.state?.tanks.length === 6), 'six synchronized browser clients');
  const match = host.latest.state.epoch; assert(squad.every(p => p.latest.state.epoch === match));
  assert(squad.every(p => p.stateCount > 0)); mark('Six browsers ready, start and render one authoritative multiplayer match');
  await cdp.call('Page.bringToFront', {}, host.session); await evaluate(host, `document.getElementById('game').focus()`);
  const multiplayerBefore = localTank(host).x;
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyDown', key: 'd', code: 'KeyD', windowsVirtualKeyCode: 68 }, host.session);
  await waitFor(() => localTank(host).x > multiplayerBefore + 15, 'multiplayer move');
  await cdp.call('Input.dispatchKeyEvent', { type: 'keyUp', key: 'd', code: 'KeyD', windowsVirtualKeyCode: 68 }, host.session);
  await waitFor(() => squad.slice(1).every(p => p.latest.state.tanks.find(t => t.id === 1).x > multiplayerBefore + 10), 'peer movement synchronization');
  mark('Host movement is synchronized to all five peers');
  await click(host, 'options'); const multiplayerTime = host.latest.state.elapsed;
  await waitFor(() => host.latest.state.elapsed > multiplayerTime + .1, 'multiplayer continues during options');
  assert.equal(host.latest.room.paused, false); await evaluate(host, `document.getElementById('settings-dialog').close()`);
  await screenshot(host, '05-six-player-battle'); mark('Multiplayer keeps running while local settings are open');
  const last = squad[5], lastRoom = last.latest.session.roomId; last.latest.session = null;
  await cdp.call('Page.reload', {}, last.session);
  await waitFor(() => last.latest.session?.roomId === lastRoom && last.latest.state?.epoch === match, 'multiplayer refresh');
  assert.equal(last.latest.session.playerId, 6); mark('Multiplayer refresh restores slot six without restarting the match');

  // A deterministic benchmark of the real Canvas loop, measured through browser frame callbacks.
  const perf = await evaluate(host, `new Promise(resolve => { const gaps=[]; let last=performance.now(); const start=last; function step(now){gaps.push(now-last);last=now;if(now-start<1800)requestAnimationFrame(step);else {gaps.sort((a,b)=>a-b);resolve({frames:gaps.length,p95ms:gaps[Math.floor(gaps.length*.95)],seconds:(now-start)/1000});}}requestAnimationFrame(step);})`);
  assert(perf.frames > 10, 'Renderer remains active under six-client load');
  mark('Canvas timing sampled during a six-client match');
  for (const p of squad) { await click(p, 'options'); await click(p, 'leave-game'); }
  await waitFor(() => squad.every(p => p.latest.left), 'all players leave');
  assert.equal(problems.length, 0, 'No browser exceptions or console errors'); assert.equal(networkFailures.length, 0, 'No failed application HTTP requests');
  mark('No browser exceptions, console errors or failed application requests');
  await writeFile(path.join(out, 'results.json'), JSON.stringify({ status: 'PASS', browser: version.product, userAgent: version.userAgent, checkedAt: new Date().toISOString(), checks, performance: perf, browserErrors: problems, networkFailures, limitation: 'Headless clients share this computer and loopback network. Public HTTPS, cross-network play, subjective sound and physical input devices need manual verification.' }, null, 2));
} catch (error) {
  await writeFile(path.join(out, 'results.json'), JSON.stringify({ status: 'FAIL', checkedAt: new Date().toISOString(), checks, error: error.message, browserErrors: problems, networkFailures }, null, 2));
  process.stderr.write(`${error.stack}\n`); process.exitCode = 1;
} finally {
  if (cdp) {
    for (const id of contexts) { try { await cdp.call('Target.disposeBrowserContext', { browserContextId: id }); } catch { /* Browser may already be shutting down. */ } }
    try { await cdp.call('Browser.close'); } catch { /* Close can end the protocol first. */ }
    cdp.ws.close();
  }
  if (browser && browser.exitCode === null) browser.kill();
}
