(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const colors = ['#cadf8e', '#e29772', '#76bfd4', '#c8a2d6', '#e4cb7d', '#80c3a0'];
  const labels = { SHIELD: 'SHIELD', SPEED: 'SPEED', REPAIR: 'REPAIR', DAMAGE: 'DAMAGE', RAPID_FIRE: 'RAPID FIRE' };
  const boostNames = Object.keys(labels);
  const errors = {
    INVITE_INVALID: 'This invitation is invalid or expired. Ask the host for a new link.',
    ROOM_FULL: 'All six seats are occupied. Try again when a player leaves.',
    MATCH_RUNNING: 'This battle is already underway. Join when the host returns to the lobby.',
    SESSION_EXPIRED: 'Your recovery window ended. Rejoin with a new invitation.',
    SERVICE_FULL: 'All arenas are occupied. Please try again shortly.',
    HOST_ONLY: 'Only the host can give that order.', HOST_LOBBY_ONLY: 'Only the host can change this in the lobby.',
    NOT_READY: 'At least two connected players must be ready.', SLOW_DOWN: 'One order at a time. Please wait a moment.',
    LOBBY_ONLY: 'That order is only available in the lobby.', SOLO_ONLY: 'Multiplayer continues while options are open.'
  };
  let catalog, mode = 'solo', selectedTank = 'ASSAULT', socket, connecting, seq = 0;
  let room = null, state = null, me = 0, invite = '', inviteExpires = 0, expectedClose = false;
  let retry = 0, reconnectTimer, toastTimer, pendingDeploy = false, resumeAfterSettings = false;
  let recovery = storage(sessionStorage, 'tankarena-session', null);
  const settings = Object.assign({ sound: true, volume: 45, quality: 'medium', reduced: matchMedia('(prefers-reduced-motion: reduce)').matches }, storage(localStorage, 'tankarena-settings', {}));
  const keys = new Set(), particles = [], presented = new Map(), lastShots = new Map();
  let firing = false, pointer = { x: 500, y: 310 }, camera = { x: 0, y: 0 };
  let transform = { scale: 1, x: 0, y: 0 }, lastFrame = performance.now(), hudAt = 0, soundAt = 0;
  let audio, shake = 0, lastStateAt = 0;
  const canvas = $('game'), ctx = canvas.getContext('2d', { alpha: false });

  function storage(store, key, fallback) {
    try { return JSON.parse(store.getItem(key)) ?? fallback; } catch { return fallback; }
  }
  function saveSession(value) {
    recovery = value;
    try { if (value) sessionStorage.setItem('tankarena-session', JSON.stringify(value)); else sessionStorage.removeItem('tankarena-session'); } catch { /* Recovery remains available in this tab. */ }
  }
  function toast(text) {
    $('toast').textContent = text; $('toast').hidden = false;
    clearTimeout(toastTimer); toastTimer = setTimeout(() => { $('toast').hidden = true; }, 5500);
  }
  function status(text, online = false) { $('connection').textContent = text; $('connection').classList.toggle('online', online); }
  function view(name) {
    for (const id of ['menu', 'lobby', 'battle', 'results']) $(id).hidden = id !== name;
    $('footer').hidden = name === 'battle';
    if (name === 'battle') { resize(); canvas.focus({ preventScroll: true }); }
  }
  function send(type, fields = {}) {
    if (socket?.readyState !== WebSocket.OPEN || socket.bufferedAmount > 4096) return false;
    socket.send(JSON.stringify({ type, seq: ++seq, ...fields })); return true;
  }
  function connect() {
    if (socket?.readyState === WebSocket.OPEN) return Promise.resolve();
    if (connecting) return connecting;
    expectedClose = false;
    status(recovery ? 'RECOVERING SESSION' : 'CONNECTING');
    connecting = new Promise((resolve, reject) => {
      const ws = new WebSocket(`${location.protocol === 'https:' ? 'wss:' : 'ws:'}//${location.host}/ws`);
      socket = ws; seq = 0;
      let greeted = false;
      const deadline = setTimeout(() => ws.close(), 9000);
      ws.addEventListener('message', event => {
        let message;
        try { message = JSON.parse(event.data); } catch { toast('The server sent an unreadable update.'); ws.close(); return; }
        if (message.type === 'hello') {
          greeted = true; clearTimeout(deadline); retry = 0; connecting = null;
          status('CONNECTED', true); resolve();
        } else receive(message);
      });
      ws.addEventListener('close', event => {
        clearTimeout(deadline); connecting = null; releaseInput();
        if (socket !== ws) return;
        if (!greeted) reject(new Error('Connection unavailable'));
        if (expectedClose) return;
        if (event.code === 4001) {
          saveSession(null); room = state = null; view('menu'); status('SESSION MOVED');
          toast('This session was opened in another tab.'); return;
        }
        status('DISCONNECTED');
        if (recovery) reconnect();
        else if (pendingDeploy) { pendingDeploy = false; $('deploy').disabled = false; toast('Unable to connect. Try again in a moment.'); }
      });
      ws.addEventListener('error', () => { status('CONNECTION UNAVAILABLE'); });
    });
    return connecting;
  }
  function reconnect() {
    clearTimeout(reconnectTimer);
    if (++retry > 9) {
      showRecovery('Connection lost. Refresh to try session recovery again.'); return;
    }
    showRecovery('Connection lost. Recovering your seat…');
    reconnectTimer = setTimeout(async () => {
      if (!recovery) return;
      try { await connect(); if (recovery) send('resume', { token: recovery.resume }); }
      catch { /* close schedules the next bounded retry. */ }
    }, Math.min(600 * 2 ** (retry - 1), 5000));
  }
  function showRecovery(text) { $('recovery-banner').textContent = text; $('recovery-banner').hidden = false; }
  function receive(m) {
    switch (m.type) {
      case 'session':
        me = m.playerId; saveSession({ resume: m.resume, playerId: me, roomId: m.roomId });
        $('recovery-banner').hidden = true; pendingDeploy = false; $('deploy').disabled = false; break;
      case 'room': {
        const changed = room?.epoch !== m.epoch;
        room = m;
        if (changed) { state = null; particles.length = 0; presented.clear(); lastShots.clear(); camera = { x: 0, y: 0 }; }
        if (room.phase === 'LOBBY') { view('lobby'); renderLobby(); }
        else if (room.phase === 'PLAYING') {
          if (!$('settings-dialog').open) view('battle');
          $('battle-map').textContent = room.mapData.name;
          $('battle-mode').textContent = room.solo ? 'SOLO SKIRMISH / LIVE OPERATION' : 'PRIVATE FREE FOR ALL / LIVE OPERATION';
          $('battle-banner').hidden = !room.paused;
          $('battle-banner').textContent = 'PAUSED · ESC TO RESUME';
        }
        else if (room.phase === 'OVER' && state?.epoch === room.epoch && state.phase === 'OVER') renderResults();
        break;
      }
      case 'state':
        if (!room || m.epoch !== room.epoch || state && m.tick < state.tick) return;
        effects(m); state = m; lastStateAt = performance.now();
        if (m.phase === 'OVER') { if ($('settings-dialog').open) $('settings-dialog').close(); renderResults(); }
        else if (!$('settings-dialog').open && $('battle').hidden) view('battle');
        break;
      case 'invite':
        invite = m.url; inviteExpires = m.expiresAt; renderInvite(); break;
      case 'left': resetToMenu(); break;
      case 'expired': resetToMenu(); toast('This operation expired. Create a new lobby to play again.'); break;
      case 'error':
        toast(errors[m.code] || 'That order could not be completed.');
        pendingDeploy = false; $('deploy').disabled = !catalog;
        if (m.code === 'SESSION_EXPIRED') resetToMenu();
        break;
    }
  }
  function resetToMenu() {
    saveSession(null); room = state = null; me = 0; invite = ''; inviteExpires = 0;
    releaseInput(); particles.length = 0; presented.clear(); lastShots.clear();
    clearTimeout(reconnectTimer); $('recovery-banner').hidden = true;
    if ($('settings-dialog').open) $('settings-dialog').close();
    view('menu');
    expectedClose = true; socket?.close(1000, 'Returned to menu'); status('SERVER READY', true);
  }
  function leave() {
    if (room && socket?.readyState === WebSocket.OPEN) {
      send('leave'); // Wait for acknowledgement before clearing the recovery capability.
    } else resetToMenu();
  }
  function chooseMode(next) {
    mode = next;
    document.querySelectorAll('[data-mode]').forEach(b => { b.classList.toggle('active', b.dataset.mode === next); b.setAttribute('aria-pressed', String(b.dataset.mode === next)); });
    $('solo-options').hidden = next !== 'solo'; $('join-options').hidden = next !== 'join';
    $('deploy').firstElementChild.textContent = next === 'solo' ? 'DEPLOY TO BATTLE' : next === 'create' ? 'CREATE PRIVATE LOBBY' : 'JOIN THE SQUAD';
    $('mode-note').textContent = next === 'solo' ? `One commander. ${$('bots').value} hostile tank${$('bots').value === '1' ? '' : 's'}. Ten minutes to claim the arena.` : next === 'create' ? 'Create your arena, share a private invitation, and deploy together.' : 'Your host chooses the battlefield. Your tank selection comes with you.';
  }
  function invitationToken() {
    const value = $('invitation').value.trim();
    if (/^[\w-]{32}$/.test(value)) return value;
    try {
      const url = new URL(value);
      if (url.origin !== location.origin) return '';
      const token = new URLSearchParams(url.hash.slice(1)).get('invite');
      return /^[\w-]{32}$/.test(token || '') ? token : '';
    } catch { return ''; }
  }
  async function deploy() {
    if (pendingDeploy || !catalog) return;
    const token = mode === 'join' ? invitationToken() : '';
    if (mode === 'join' && !token) { toast('Paste an invitation from this Tank Arena server.'); $('invitation').focus(); return; }
    unlockAudio(); pendingDeploy = true; $('deploy').disabled = true;
    try {
      await connect();
      const common = { name: $('name').value.trim() || 'Commander', tank: selectedTank };
      if (mode === 'join') send('join', { ...common, token });
      else if (mode === 'create') send('create', { ...common, map: $('map').value });
      else send('solo', { ...common, map: $('map').value, bots: Number($('bots').value), difficulty: $('difficulty').value });
    } catch { pendingDeploy = false; $('deploy').disabled = false; toast('The game server is unavailable. Please try again.'); }
  }
  function populate() {
    for (const id of ['map', 'lobby-map']) {
      $(id).replaceChildren(...catalog.maps.map(m => new Option(m.name, m.id)));
      $(id).value = 'INDUSTRIAL_WARZONE';
    }
    $('lobby-tank').replaceChildren(...catalog.tanks.map(t => new Option(t.id, t.id)));
    $('tank-cards').replaceChildren(...catalog.tanks.map((t, i) => {
      const b = document.createElement('button'); b.className = 'tank-card' + (!i ? ' active' : ''); b.dataset.tank = t.id;
      b.setAttribute('aria-pressed', String(!i)); b.title = `${t.role}. Health ${t.health}, speed ${t.speed}, damage ${t.damage}, cooldown ${t.cooldown}s.`;
      const art = document.createElement('canvas'); art.width = 190; art.height = 130; art.setAttribute('aria-hidden', 'true');
      const g = art.getContext('2d'); g.scale(2, 2); g.translate(47, 34); g.rotate(-.48); drawTank(g, { tank: t.id, body: 0, aim: -.35, hp: t.health, maxHp: t.health, boosts: [] }, colors[0], 0, false);
      const title = document.createElement('strong'); title.textContent = t.id;
      const stats = document.createElement('small'); stats.textContent = `${t.health} HP / ${t.damage} DMG`;
      b.append(art, title, stats); b.addEventListener('click', () => {
        selectedTank = t.id;
        document.querySelectorAll('.tank-card').forEach(card => { card.classList.toggle('active', card === b); card.setAttribute('aria-pressed', String(card === b)); });
      });
      return b;
    }));
    preview(); $('deploy').disabled = false;
  }
  function preview() {
    const m = catalog.maps.find(m => m.id === $('map').value);
    $('map-label').textContent = m.name; $('map-description').textContent = m.description;
    $('map-size').textContent = `${m.width} × ${m.height} M`;
    drawMapPreview($('map-preview'), m);
  }
  function renderLobby() {
    const host = room.owner === me, mine = room.players.find(p => p.id === me);
    $('player-count').textContent = `${room.players.length} / 6 COMMANDERS`;
    $('host-label').textContent = host ? 'YOU ARE THE HOST' : 'HOST CONTROLS';
    $('lobby-tank').value = mine?.tank || selectedTank; $('lobby-map').value = room.map;
    $('lobby-map').disabled = !host; $('ready').textContent = mine?.ready ? 'CANCEL READY' : 'READY UP';
    $('ready').classList.toggle('secondary', !!mine?.ready);
    $('invite-controls').hidden = !host; $('start').hidden = !host;
    const canStart = room.players.length >= 2 && room.players.every(p => p.ready && p.connected);
    $('start').disabled = !canStart;
    $('lobby-note').textContent = host ? (canStart ? 'Your squad is ready. Give the order.' : 'Waiting for at least two connected, ready commanders.') : 'Share your ready status. The host will start the operation.';
    $('roster').replaceChildren(...Array.from({ length: 6 }, (_, i) => {
      const p = room.players.find(p => p.id === i + 1), div = document.createElement('div');
      div.className = 'roster-slot' + (p?.id === me ? ' mine' : '') + (!p ? ' empty' : '');
      if (!p) { div.textContent = `0${i + 1} / OPEN POSITION`; return div; }
      const top = document.createElement('div'); top.className = 'slot-top';
      const dot = document.createElement('span'); dot.className = 'player-dot'; dot.style.backgroundColor = colors[i];
      const name = document.createElement('span'); name.textContent = p.name + (p.id === me ? ' / YOU' : '');
      top.append(dot, name);
      const detail = document.createElement('small'); detail.textContent = p.tank + (p.id === room.owner ? ' · HOST' : '');
      const ready = document.createElement('span'); ready.className = 'ready-tag'; ready.textContent = !p.connected ? 'RECONNECTING · SEAT RESERVED' : p.ready ? '✓ READY FOR DEPLOYMENT' : 'AWAITING ORDERS';
      div.append(top, detail, ready); return div;
    }));
    drawMapPreview($('lobby-preview'), room.mapData); renderInvite();
  }
  function renderInvite() {
    $('invite-link').value = invite;
    $('copy-invite').disabled = !invite || inviteExpires <= Date.now();
    $('invite-expiry').textContent = invite ? `Invitation expires in ${Math.max(0, Math.ceil((inviteExpires - Date.now()) / 60000))} min. New links replace old links.` : 'Generate a new invitation to share with your squad.';
  }
  function renderResults() {
    view('results'); releaseInput();
    const local = state.tanks.find(t => t.id === me);
    const outcome = room.solo ? state.soloOutcome : state.winner === 0 ? 'DRAW' : state.winner === me ? 'VICTORY' : 'DEFEAT';
    $('outcome').textContent = outcome + '.';
    const winner = state.tanks.find(t => t.id === state.winner);
    $('result-summary').textContent = `${room.mapData.name} · ${timeText(state.elapsed)} · ${outcome === 'DRAW' ? 'No sole survivor.' : room.solo && outcome === 'DEFEAT' ? 'The AI held the field.' : `${winner?.name || 'Commander'} held the field.`}`;
    $('result-stats').replaceChildren(...[['ELIMINATIONS', local?.kills || 0], ['DAMAGE DEALT', Math.round(local?.damage || 0)], ['ACCURACY', `${local?.shots ? Math.round(100 * local.hits / local.shots) : 0}%`], ['SUPPLIES', local?.pickups || 0]].map(([label, value]) => {
      const div = document.createElement('div'); div.className = 'result-stat'; const strong = document.createElement('strong'); strong.textContent = value; const small = document.createElement('small'); small.textContent = label; div.append(strong, small); return div;
    }));
    const order = (a, b) => Number(b.id === state.winner) - Number(a.id === state.winner) || b.kills - a.kills || b.damage - a.damage;
    const rows = [...state.tanks].sort(order); let rank = 0;
    $('result-rows').replaceChildren(...rows.map((t, i) => {
      if (i === 0 || order(rows[i - 1], t)) rank = i + 1;
      const tr = document.createElement('tr'); if (t.id === me) tr.className = 'mine';
      for (const value of [`0${rank} / ${t.name}${t.id === me ? ' · YOU' : ''}`, t.tank, t.kills, Math.round(t.damage), `${t.shots ? Math.round(100 * t.hits / t.shots) : 0}%`, t.pickups]) {
        const td = document.createElement('td'); td.textContent = value; tr.append(td);
      }
      return tr;
    }));
    $('replay').disabled = room.owner !== me;
    $('replay').textContent = room.solo ? 'PLAY AGAIN →' : 'RETURN SQUAD TO LOBBY →';
    $('replay-note').textContent = room.owner === me ? 'Keep your loadout and go again, or return to the main menu.' : 'Waiting for the host to return the squad to the lobby.';
  }
  function openSettings() {
    if ($('settings-dialog').open) return;
    releaseInput(); resumeAfterSettings = !!(room?.solo && room.phase === 'PLAYING');
    if (resumeAfterSettings && !room.paused) send('pause', { paused: true });
    $('settings-note').textContent = room ? room.solo ? 'Your solo operation is paused.' : 'Your multiplayer operation continues.' : 'Fine-tune your field view.';
    $('leave-game').hidden = !room; $('settings-dialog').showModal();
  }
  function releaseInput() { keys.clear(); firing = false; }
  function unlockAudio() {
    if (!settings.sound) return;
    try { audio ||= new AudioContext(); if (audio.state === 'suspended') audio.resume().catch(() => {}); } catch { settings.sound = false; }
  }
  function sound(hit = false) {
    if (!settings.sound || !audio || audio.state !== 'running' || performance.now() - soundAt < 65) return;
    soundAt = performance.now();
    const oscillator = audio.createOscillator(), gain = audio.createGain();
    oscillator.type = hit ? 'triangle' : 'sawtooth';
    oscillator.frequency.setValueAtTime(hit ? 160 : 95, audio.currentTime);
    oscillator.frequency.exponentialRampToValueAtTime(32, audio.currentTime + .12);
    gain.gain.setValueAtTime(.11 * settings.volume / 100, audio.currentTime);
    gain.gain.exponentialRampToValueAtTime(.001, audio.currentTime + .15);
    oscillator.connect(gain); gain.connect(audio.destination); oscillator.start(); oscillator.stop(audio.currentTime + .16);
    oscillator.onended = () => { oscillator.disconnect(); gain.disconnect(); };
  }
  function effects(next) {
    if (next.epoch !== room?.epoch) return;
    for (const t of next.tanks) {
      const old = state?.tanks.find(v => v.id === t.id);
      if (old && t.hp < old.hp) { burst(t.x, t.y, 8, '#e8a66e'); if (t.id === me) { sound(true); if (!settings.reduced) shake = 4; } }
      if (old?.hp > 0 && t.hp <= 0) burst(t.x, t.y, 22, '#e6a86c');
      if (lastShots.has(t.id) && t.shots > lastShots.get(t.id)) {
        const barrel = catalog.tanks.find(v => v.id === t.tank)?.barrel || 37;
        burst(t.x + Math.cos(t.aim) * barrel, t.y + Math.sin(t.aim) * barrel, 4, '#f1de91');
        if (t.id === me) sound();
      }
      lastShots.set(t.id, t.shots);
    }
  }
  function burst(x, y, count, color) {
    if (settings.quality === 'low' || settings.reduced) return;
    const max = settings.quality === 'high' ? 220 : 100;
    for (let i = 0; i < count && particles.length < max; i++) {
      const angle = Math.random() * Math.PI * 2, speed = 30 + Math.random() * 90;
      particles.push({ x, y, dx: Math.cos(angle) * speed, dy: Math.sin(angle) * speed, life: .3 + Math.random() * .3, color });
    }
  }
  function resize() {
    const ratio = settings.quality === 'low' ? 1 : Math.min(devicePixelRatio || 1, 2);
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    canvas.width = Math.round(rect.width * ratio); canvas.height = Math.round(rect.height * ratio);
    const scale = Math.min(canvas.width / 1000, canvas.height / 620);
    transform = { scale, x: (canvas.width - 1000 * scale) / 2, y: (canvas.height - 620 * scale) / 2 };
  }
  function drawTank(g, t, color, phase, world = true) {
    const spec = catalog?.tanks.find(v => v.id === t.tank), scale = spec?.scale || 1, barrel = spec?.barrel || 37;
    if (t.hp <= 0) {
      g.save(); g.rotate(t.body); g.fillStyle = '#111713'; g.fillRect(-23, -19, 46, 38); g.strokeStyle = '#6c4b38'; g.lineWidth = 3; g.beginPath(); g.moveTo(-15, -10); g.lineTo(15, 10); g.moveTo(15, -10); g.lineTo(-15, 10); g.stroke(); g.restore(); return;
    }
    g.save(); g.rotate(t.body); g.scale(scale, scale);
    g.fillStyle = '#060b0877'; g.fillRect(-22, -16, 51, 39);
    for (const y of [-20, 13]) {
      g.fillStyle = '#0b1310'; g.fillRect(-25, y, 49, 9);
      g.fillStyle = '#384138';
      for (let x = -24; x < 24; x += 5) g.fillRect(x, y + 1, 3, 7);
      g.fillStyle = '#69705e'; g.fillRect(-22, y, 41, 1);
    }
    g.fillStyle = color; g.beginPath(); g.moveTo(-23, -12); g.lineTo(17, -12); g.lineTo(24, -6); g.lineTo(24, 6); g.lineTo(17, 12); g.lineTo(-23, 12); g.closePath(); g.fill();
    g.fillStyle = '#10201866'; g.fillRect(-19, -8, 13, 16); g.fillRect(-17, -6, 9, 2); g.fillRect(-17, -1, 9, 2); g.fillRect(-17, 4, 9, 2);
    g.strokeStyle = '#eff6b366'; g.lineWidth = 1; g.beginPath(); g.moveTo(-19, -11); g.lineTo(17, -11); g.stroke();
    g.fillStyle = '#ecebb9'; g.fillRect(18, -10, 3, 4); g.fillRect(18, 6, 3, 4);
    g.restore();
    g.save(); g.rotate(t.aim); g.scale(scale, scale);
    g.fillStyle = '#080f0c99'; g.fillRect(3, -2, barrel, 7);
    g.fillStyle = '#a9b99a'; g.fillRect(5, -3, barrel - 5, 6);
    g.fillStyle = '#d7ddbd'; g.fillRect(barrel - 5, -4, 7, 8); g.fillStyle = '#26362b'; g.fillRect(barrel, -2, 2, 4);
    g.fillStyle = color; g.beginPath(); g.roundRect(-10, -10, 24, 20, 5); g.fill();
    g.strokeStyle = '#f1f6c777'; g.lineWidth = 1; g.stroke();
    g.fillStyle = '#19271ccc'; g.beginPath(); g.arc(0, 0, 5, 0, Math.PI * 2); g.fill();
    g.strokeStyle = '#e5eed899'; g.lineWidth = 2; g.beginPath(); g.moveTo(-5, -7); g.lineTo(5, -7); g.stroke();
    g.restore();
    if (world && t.boosts?.[0] > 0) { g.strokeStyle = '#9edaf4aa'; g.lineWidth = 2; g.beginPath(); g.arc(0, 0, 31, 0, Math.PI * 2); g.stroke(); }
    if (world && t.regen) { g.strokeStyle = '#a9dd89'; g.lineWidth = 1; g.beginPath(); g.arc(0, 0, 28 + (settings.reduced ? 0 : Math.sin(phase * 4) * 2), 0, Math.PI * 2); g.stroke(); }
  }
  function ground(g, map, x, y, w, h, simple = false) {
    const desert = map.id === 'DESERT_OUTPOST', urban = map.id === 'URBAN_RUINS';
    g.fillStyle = desert ? '#4b422f' : urban ? '#28302e' : '#25332b'; g.fillRect(x, y, w, h);
    const tile = simple ? 140 : 80;
    for (let py = Math.floor(y / tile) * tile; py <= y + h; py += tile) for (let px = Math.floor(x / tile) * tile; px <= x + w; px += tile) {
      const n = Math.abs(Math.sin(px * 12.9898 + py * 78.233));
      g.fillStyle = n > .6 ? '#c2c5a405' : '#020b0809'; g.fillRect(px + 1, py + 1, tile - 2, tile - 2);
      if (!simple) { g.fillStyle = '#b0b58915'; g.fillRect(px + n * 60, py + n * 30, 3, 1); }
    }
    g.fillStyle = desert ? '#82705133' : '#121f1a66';
    g.fillRect(map.width / 2 - 56, 0, 112, map.height); g.fillRect(0, map.height / 2 - 48, map.width, 96);
    if (!simple) {
      g.strokeStyle = '#c2b17820'; g.lineWidth = 2; g.setLineDash([15, 26]);
      g.beginPath(); g.moveTo(map.width / 2, 0); g.lineTo(map.width / 2, map.height); g.moveTo(0, map.height / 2); g.lineTo(map.width, map.height / 2); g.stroke(); g.setLineDash([]);
    }
    g.strokeStyle = '#adbb7d66'; g.lineWidth = 5; g.strokeRect(3, 3, map.width - 6, map.height - 6);
  }
  function wall(g, v, hp = -1, simple = false, desert = false) {
    const [x, y, w, h, destructible] = v;
    if (destructible && hp === 0) {
      if (!simple) { g.fillStyle = '#736f4b55'; for (let i = 0; i < 5; i++) g.fillRect(x + w * i / 5, y + (i % 2) * h / 2, Math.min(w / 6, 18), Math.min(h / 3, 13)); }
      return;
    }
    g.fillStyle = '#080e0b66'; g.fillRect(x + 7, y + 8, w, h);
    g.fillStyle = destructible ? '#80714d' : desert ? '#75684e' : '#4f5f51'; g.fillRect(x, y, w, h);
    g.fillStyle = destructible ? '#b29d6244' : '#afbea144'; g.fillRect(x, y, w, 4);
    g.fillStyle = '#0d1d1266'; g.fillRect(x, y + h - 5, w, 5); g.fillRect(x + w - 4, y, 4, h);
    if (!simple) {
      g.strokeStyle = '#131e1455'; g.lineWidth = 1;
      if (destructible) {
        for (let i = 10; i < Math.max(w, h); i += 18) { g.beginPath(); if (w > h) { g.moveTo(x + i, y + 4); g.lineTo(x + i, y + h - 5); } else { g.moveTo(x + 4, y + i); g.lineTo(x + w - 4, y + i); } g.stroke(); }
        if (hp > 0 && hp < 60) { g.strokeStyle = '#2d281c'; g.lineWidth = 2; g.beginPath(); g.moveTo(x, y + h * .4); g.lineTo(x + w * .5, y + h * .7); g.lineTo(x + w * .7, y); g.stroke(); }
      } else {
        g.strokeRect(x + 8, y + 8, Math.max(1, w - 16), Math.max(1, h - 16));
        for (let i = 25; i < w; i += 38) { g.beginPath(); g.moveTo(x + i, y + 8); g.lineTo(x + i, y + h - 8); g.stroke(); }
      }
    }
  }
  function drawMapPreview(target, map) {
    const g = target.getContext('2d'); const s = Math.min(target.width / map.width, target.height / map.height) * .88;
    g.fillStyle = '#101b17'; g.fillRect(0, 0, target.width, target.height); g.save();
    g.translate((target.width - map.width * s) / 2, (target.height - map.height * s) / 2); g.scale(s, s);
    ground(g, map, 0, 0, map.width, map.height, true);
    map.walls.forEach(v => wall(g, v, -1, true, map.id === 'DESERT_OUTPOST'));
    for (let i = 0; i < 6; i++) {
      const [x, y] = map.spawns[i];
      g.fillStyle = colors[i]; g.beginPath(); g.arc(x, y, 8 / s, 0, Math.PI * 2); g.fill();
    }
    g.restore();
  }
  function frame(now) {
    const dt = Math.min((now - lastFrame) / 1000, .05); lastFrame = now;
    if (room && state && !$('battle').hidden) {
      const map = room.mapData, local = state.tanks.find(t => t.id === me), focus = local?.hp > 0 ? local : state.tanks.find(t => t.hp > 0) || local;
      const alpha = settings.reduced ? 1 : 1 - Math.exp(-22 * dt);
      for (const t of state.tanks) {
        const p = presented.get(t.id) || { x: t.x, y: t.y, body: t.body, aim: t.aim };
        p.x += (t.x - p.x) * alpha; p.y += (t.y - p.y) * alpha;
        p.body += angleDelta(t.body - p.body) * alpha; p.aim += angleDelta(t.aim - p.aim) * alpha; presented.set(t.id, p);
      }
      const p = focus ? presented.get(focus.id) : { x: 500, y: 310 };
      camera.x = Math.max(0, Math.min(map.width - 1000, p.x - 500)); camera.y = Math.max(0, Math.min(map.height - 620, p.y - 310));
      ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.fillStyle = '#0b1510'; ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.save(); ctx.translate(transform.x, transform.y); ctx.scale(transform.scale, transform.scale);
      ctx.beginPath(); ctx.rect(0, 0, 1000, 620); ctx.clip();
      ctx.save(); ctx.translate(-camera.x + (settings.reduced ? 0 : Math.sin(now) * shake), -camera.y); shake *= Math.exp(-12 * dt);
      ground(ctx, map, camera.x, camera.y, 1000, 620);
      map.walls.forEach((v, i) => { if (v[0] + v[2] >= camera.x && v[0] <= camera.x + 1000 && v[1] + v[3] >= camera.y && v[1] <= camera.y + 620) wall(ctx, v, state.walls[i], settings.quality === 'low', map.id === 'DESERT_OUTPOST'); });
      for (const pickup of state.pickups) {
        ctx.save(); ctx.translate(pickup.x, pickup.y); ctx.fillStyle = '#10251bdd'; ctx.strokeStyle = colors[0]; ctx.lineWidth = 2;
        ctx.beginPath(); ctx.arc(0, 0, 16 + (settings.reduced ? 0 : Math.sin(now / 220)), 0, Math.PI * 2); ctx.fill(); ctx.stroke();
        ctx.fillStyle = colors[0]; ctx.font = 'bold 15px Consolas'; ctx.textAlign = 'center'; ctx.fillText({ REPAIR: '+', SHIELD: 'S', SPEED: '»', DAMAGE: 'D', RAPID_FIRE: 'R' }[pickup.type], 0, 5); ctx.restore();
      }
      for (const t of state.tanks) {
        const p = presented.get(t.id), color = colors[(t.id - 1) % 6];
        if (p.x < camera.x - 80 || p.x > camera.x + 1080 || p.y < camera.y - 80 || p.y > camera.y + 700) continue;
        ctx.save(); ctx.translate(p.x, p.y); drawTank(ctx, { ...t, body: p.body, aim: p.aim }, color, now / 1000);
        if (t.hp > 0) {
          ctx.fillStyle = '#06100caa'; ctx.fillRect(-23, -36, 46, 4); ctx.fillStyle = color; ctx.fillRect(-23, -36, 46 * t.hp / t.maxHp, 4);
          ctx.font = '9px Consolas'; ctx.textAlign = 'center'; ctx.fillStyle = '#e4ebd4'; ctx.fillText(t.id === me ? `${t.name} / YOU` : t.name, 0, -43);
          if (t.id === me) { ctx.strokeStyle = color + '66'; ctx.lineWidth = 1; ctx.beginPath(); ctx.arc(0, 0, 32, .3, 2.5); ctx.stroke(); }
        }
        ctx.restore();
      }
      for (const b of state.bullets) {
        ctx.strokeStyle = colors[(b[0] - 1) % 6] + '99'; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(b[1] - Math.cos(b[3]) * 12, b[2] - Math.sin(b[3]) * 12); ctx.lineTo(b[1], b[2]); ctx.stroke(); ctx.fillStyle = '#f2e4ad'; ctx.beginPath(); ctx.arc(b[1], b[2], 3, 0, Math.PI * 2); ctx.fill();
      }
      for (let i = particles.length - 1; i >= 0; i--) {
        const e = particles[i]; e.life -= dt; if (e.life <= 0) { particles.splice(i, 1); continue; }
        e.x += e.dx * dt; e.y += e.dy * dt; ctx.globalAlpha = Math.min(1, e.life * 3); ctx.fillStyle = e.color; ctx.fillRect(e.x, e.y, 3, 3);
      }
      ctx.globalAlpha = 1; ctx.restore();
      minimap(ctx, map);
      ctx.strokeStyle = '#d4e797'; ctx.lineWidth = 1; const aim = pointer; ctx.beginPath(); ctx.arc(aim.x, aim.y, 7, 0, Math.PI * 2); ctx.moveTo(aim.x - 12, aim.y); ctx.lineTo(aim.x - 4, aim.y); ctx.moveTo(aim.x + 4, aim.y); ctx.lineTo(aim.x + 12, aim.y); ctx.moveTo(aim.x, aim.y - 12); ctx.lineTo(aim.x, aim.y - 4); ctx.moveTo(aim.x, aim.y + 4); ctx.lineTo(aim.x, aim.y + 12); ctx.stroke();
      ctx.restore();
      if (now - hudAt > 100) { updateHud(local); hudAt = now; }
      if (now - lastStateAt > 4000 && socket?.readyState === WebSocket.OPEN) showRecovery('Waiting for the server…');
    }
    requestAnimationFrame(frame);
  }
  function minimap(g, map) {
    const w = 155, h = w * map.height / map.width, x = 830, y = 620 - h - 18, s = w / map.width;
    g.save(); g.translate(x, y); g.fillStyle = '#091710e8'; g.fillRect(-6, -6, w + 12, h + 12); g.strokeStyle = '#9ba87a66'; g.lineWidth = 1; g.strokeRect(-6, -6, w + 12, h + 12);
    g.fillStyle = '#77846a66'; for (let i = 0; i < map.walls.length; i++) { const v = map.walls[i]; if (v[4] && state.walls[i] === 0) continue; g.fillRect(v[0] * s, v[1] * s, Math.max(1, v[2] * s), Math.max(1, v[3] * s)); }
    g.strokeStyle = '#d4e79766'; g.strokeRect(camera.x * s, camera.y * s, Math.min(w, 1000 * s), Math.min(h, 620 * s));
    for (const t of state.tanks) if (t.hp > 0) { g.fillStyle = colors[(t.id - 1) % 6]; g.beginPath(); g.arc(t.x * s, t.y * s, t.id === me ? 3 : 2, 0, Math.PI * 2); g.fill(); }
    g.restore();
  }
  function updateHud(local) {
    if (!local) return;
    $('battle-clock').textContent = timeText(state.elapsed); $('alive').textContent = `${state.tanks.filter(t => t.hp > 0).length} / ${state.tanks.length} ALIVE`;
    $('hud-name').textContent = local.name.toUpperCase(); $('health-text').textContent = `${Math.ceil(local.hp)} / ${local.maxHp}`;
    $('health-bar').style.width = `${100 * local.hp / local.maxHp}%`; $('health-bar').style.backgroundColor = local.hp < local.maxHp * .3 ? '#e49a73' : '#d4e797';
    $('regen').textContent = local.regen ? '↑ TACTICAL REGENERATION' : local.hp <= 0 ? 'TANK DESTROYED · SPECTATING' : 'ARMOR INTEGRITY';
    $('kills').textContent = local.kills; $('damage').textContent = Math.round(local.damage);
    $('weapon').textContent = local.hp <= 0 ? 'OFFLINE' : local.cooldown > .05 ? `${local.cooldown.toFixed(1)}s` : 'READY';
    $('boosts').textContent = local.boosts.map((n, i) => n > 0 ? `${labels[boostNames[i]]} ${Math.ceil(n)}s` : '').filter(Boolean).join(' · ') || '—';
    $('battle-banner').hidden = !room.paused && state.protection <= 0 && local.hp > 0;
    $('battle-banner').textContent = room.paused ? 'PAUSED · ESC TO RESUME' : local.hp <= 0 ? 'ELIMINATED · WATCHING THE FIELD' : `SPAWN PROTECTION · ${state.protection.toFixed(1)}s`;
    $('battle-detail').textContent = room.solo ? `${timeText(Math.max(0, 600 - state.elapsed))} until operation timeout` : 'Multiplayer continues when this tab is in the background.';
  }
  function angleDelta(v) { return Math.atan2(Math.sin(v), Math.cos(v)); }
  function timeText(seconds) { const s = Math.floor(seconds); return `${Math.floor(s / 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}`; }

  document.querySelectorAll('[data-mode]').forEach(b => b.addEventListener('click', () => chooseMode(b.dataset.mode)));
  $('bots').addEventListener('change', () => chooseMode(mode)); $('map').addEventListener('change', preview);
  $('deploy').addEventListener('click', deploy);
  $('ready').addEventListener('click', () => send('ready', { ready: !room.players.find(p => p.id === me)?.ready }));
  $('lobby-tank').addEventListener('change', () => send('select', { tank: $('lobby-tank').value }));
  $('lobby-map').addEventListener('change', () => send('map', { map: $('lobby-map').value }));
  $('start').addEventListener('click', () => { unlockAudio(); send('start'); });
  $('new-invite').addEventListener('click', () => send('invite'));
  $('copy-invite').addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(invite); toast('Invitation copied. Send it to your squad.'); }
    catch { $('invite-link').focus(); $('invite-link').select(); toast('Select and copy the invitation below.'); }
  });
  for (const id of ['leave-lobby', 'result-menu', 'leave-game']) $(id).addEventListener('click', leave);
  $('brand').addEventListener('click', () => { if (!room) { view('menu'); window.scrollTo(0, 0); } else openSettings(); });
  $('replay').addEventListener('click', () => { unlockAudio(); send('replay'); });
  $('settings').addEventListener('click', openSettings); $('options').addEventListener('click', openSettings);
  $('settings-dialog').addEventListener('close', () => { if (resumeAfterSettings && room?.phase === 'PLAYING') send('pause', { paused: false }); resumeAfterSettings = false; if (room?.phase === 'PLAYING') canvas.focus({ preventScroll: true }); });
  $('sound').checked = settings.sound; $('volume').value = settings.volume; $('quality').value = settings.quality; $('reduced-motion').checked = settings.reduced;
  for (const id of ['sound', 'volume', 'quality', 'reduced-motion']) $(id).addEventListener('change', () => {
    settings.sound = $('sound').checked; settings.volume = Number($('volume').value); settings.quality = $('quality').value; settings.reduced = $('reduced-motion').checked;
    try { localStorage.setItem('tankarena-settings', JSON.stringify(settings)); } catch { /* Settings still apply for this page. */ }
    if (settings.sound) unlockAudio(); resize();
  });
  window.addEventListener('keydown', e => {
    if (e.code === 'Escape' && room?.phase === 'PLAYING' && !$('settings-dialog').open) { e.preventDefault(); openSettings(); return; }
    if (!room || room.phase !== 'PLAYING' || $('settings-dialog').open || /INPUT|SELECT|TEXTAREA/.test(document.activeElement?.tagName)) return;
    if (['KeyW', 'KeyA', 'KeyS', 'KeyD', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Space'].includes(e.code)) { e.preventDefault(); keys.add(e.code); }
  });
  window.addEventListener('keyup', e => keys.delete(e.code));
  canvas.addEventListener('pointermove', e => { const rect = canvas.getBoundingClientRect(); pointer.x = ((e.clientX - rect.left) * canvas.width / rect.width - transform.x) / transform.scale; pointer.y = ((e.clientY - rect.top) * canvas.height / rect.height - transform.y) / transform.scale; });
  canvas.addEventListener('pointerdown', e => { if (e.button === 0) { firing = true; canvas.focus({ preventScroll: true }); unlockAudio(); } });
  window.addEventListener('pointerup', () => { firing = false; });
  canvas.addEventListener('contextmenu', e => e.preventDefault());
  window.addEventListener('blur', releaseInput);
  document.addEventListener('visibilitychange', () => {
    releaseInput();
    if (document.hidden && room?.solo && room.phase === 'PLAYING' && !room.paused) { resumeAfterSettings = false; send('pause', { paused: true }); }
  });
  window.addEventListener('resize', resize);
  new ResizeObserver(resize).observe($('battle-stage'));
  setInterval(() => {
    if (!room || !state || room.phase !== 'PLAYING') return;
    const enabled = !room.paused && !$('settings-dialog').open && !document.hidden && document.hasFocus();
    const held = (...codes) => enabled && codes.some(code => keys.has(code));
    const bits = (held('KeyW', 'ArrowUp') ? 1 : 0) | (held('KeyS', 'ArrowDown') ? 2 : 0) | (held('KeyA', 'ArrowLeft') ? 4 : 0) | (held('KeyD', 'ArrowRight') ? 8 : 0) | (enabled && (firing || keys.has('Space')) ? 16 : 0);
    send('input', { epoch: room.epoch, keys: bits, x: Math.round(pointer.x + camera.x), y: Math.round(pointer.y + camera.y) });
  }, 34);
  setInterval(() => { if (socket?.readyState === WebSocket.OPEN) send('ping'); if (room?.phase === 'LOBBY') renderInvite(); }, 5000);
  requestAnimationFrame(frame);
  async function boot() {
    try {
      const response = await fetch('/api/catalog', { credentials: 'same-origin', cache: 'no-store' });
      if (!response.ok) throw new Error(); catalog = await response.json(); populate(); status('SERVER READY', true);
      const incoming = new URLSearchParams(location.hash.slice(1)).get('invite');
      if (incoming) {
        history.replaceState(null, '', location.pathname);
        if (/^[\w-]{32}$/.test(incoming)) { $('invitation').value = incoming; chooseMode('join'); }
        else toast('This invitation is malformed. Ask the host for a new link.');
      }
      if (recovery?.resume) { me = recovery.playerId; await connect(); send('resume', { token: recovery.resume }); }
    } catch { status('SERVER UNAVAILABLE'); toast('Unable to load Tank Arena. Refresh when the game server is available.'); }
  }
  boot();
})();
