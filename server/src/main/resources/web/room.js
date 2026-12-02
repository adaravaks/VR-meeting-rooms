// Переговорная: трёхмерная сцена (Three.js), аватары, места, указка, слайды, VR-режим (WebXR)
// и панель совещания. Состояние совещания приходит с сервера, действия уходят на сервер.
import * as THREE from 'three';
import { VRButton } from './vendor/three/VRButton.js';
import { api, el, AVATARS } from './api.js';
import { Voice } from './voice.js';

const $ = (id) => document.getElementById(id);
const params = new URLSearchParams(location.hash.slice(1));
const token = params.get('token');
const myAvatar = Number(params.get('avatar') || 0);
if (!token) location.href = 'index.html';

const EYE_SEATED = 1.15;
const EYE_STANDING = 1.6;
const ROOM_HALF = 4.6;

let me = null;              // { userId, name, role }
let state = null;           // снимок состояния с сервера
let voice = null;
let events = null;
let mySeat = null;
let handUp = false;

// ---------------------------------------------------------------- сцена
const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
renderer.setSize(innerWidth, innerHeight);
renderer.xr.enabled = true;
$('scene').append(renderer.domElement);

const scene = new THREE.Scene();
scene.background = new THREE.Color(0xdfe3e8);
const camera = new THREE.PerspectiveCamera(70, innerWidth / innerHeight, 0.05, 50);
const player = new THREE.Group();           // «тело» участника: перемещение и поворот
player.add(camera);
camera.position.y = EYE_SEATED;
scene.add(player);

scene.add(new THREE.HemisphereLight(0xffffff, 0x8a8f99, 2.2));
const sun = new THREE.DirectionalLight(0xffffff, 1.4);
sun.position.set(3, 6, 4);
scene.add(sun);

function box(w, h, d, color, x, y, z) {
  const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), new THREE.MeshStandardMaterial({ color }));
  m.position.set(x, y, z);
  scene.add(m);
  return m;
}

// пол, стены, стол
box(10, 0.1, 10, 0xb9b2a5, 0, -0.05, 0);
box(10, 3.2, 0.1, 0xeceff2, 0, 1.6, -5);
box(10, 3.2, 0.1, 0xeceff2, 0, 1.6, 5);
box(0.1, 3.2, 10, 0xe4e7eb, -5, 1.6, 0);
box(0.1, 3.2, 10, 0xe4e7eb, 5, 1.6, 0);
box(1.6, 0.06, 5.4, 0x7a5a3c, 0, 0.74, -0.45);
box(1.3, 0.7, 4.8, 0x5e452e, 0, 0.36, -0.45);

/** Расстановка мест как в RoomLayout: 0 — во главе стола, нечётные — слева, чётные — справа. */
function seatPose(n) {
  if (n === 0) return { x: 0, z: 2.95, yaw: 0 };
  const row = Math.floor((n + 1) / 2);
  const z = -2.45 + (row - 1) * 1.25;
  return n % 2 === 1 ? { x: -1.35, z, yaw: -Math.PI / 2 } : { x: 1.35, z, yaw: Math.PI / 2 };
}

const chairs = [];
for (let n = 0; n < 8; n++) {
  const p = seatPose(n);
  const chair = new THREE.Group();
  const seat = new THREE.Mesh(new THREE.BoxGeometry(0.5, 0.08, 0.5), new THREE.MeshStandardMaterial({ color: n === 0 ? 0x6b2b2b : 0x3a3f47 }));
  seat.position.y = 0.46;
  const back = new THREE.Mesh(new THREE.BoxGeometry(0.5, 0.6, 0.07), seat.material);
  back.position.set(0, 0.8, 0.24);
  chair.add(seat, back);
  chair.position.set(p.x, 0, p.z);
  chair.rotation.y = p.yaw;
  chair.userData.seat = n;
  seat.userData.seat = n;
  back.userData.seat = n;
  scene.add(chair);
  chairs.push(seat, back);
}

// экран для слайдов
const screenCanvas = document.createElement('canvas');
screenCanvas.width = 1024;
screenCanvas.height = 576;
const placeholder = new THREE.CanvasTexture(screenCanvas);
placeholder.colorSpace = THREE.SRGBColorSpace;
function drawPlaceholder(text) {
  const g = screenCanvas.getContext('2d');
  g.fillStyle = '#f7f8fa';
  g.fillRect(0, 0, 1024, 576);
  g.fillStyle = '#5d6470';
  g.font = '40px sans-serif';
  g.textAlign = 'center';
  g.fillText(text, 512, 300);
  placeholder.needsUpdate = true;
}
drawPlaceholder('Слайды не загружены');
const screen = new THREE.Mesh(new THREE.PlaneGeometry(3.2, 1.8), new THREE.MeshBasicMaterial({ map: placeholder }));
screen.position.set(0, 1.75, -4.93);
scene.add(screen);
box(3.36, 1.96, 0.04, 0x22252b, 0, 1.75, -4.97);
let shownSlide = -1;
const loader = new THREE.TextureLoader();

// ---------------------------------------------------------------- аватары
const avatars = new Map();      // userId -> { group, head, hand, ring, label, target }

function label(text, sub) {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 128;
  const g = c.getContext('2d');
  g.fillStyle = 'rgba(255,255,255,0.88)';
  g.fillRect(0, 10, 512, 108);
  g.fillStyle = '#1d2129';
  g.font = 'bold 44px sans-serif';
  g.textAlign = 'center';
  g.fillText(text, 256, 62);
  g.font = '30px sans-serif';
  g.fillStyle = '#5d6470';
  g.fillText(sub, 256, 102);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: tex, depthTest: false }));
  s.scale.set(0.8, 0.2, 1);
  return s;
}

function makeAvatar(p) {
  const color = AVATARS[p.avatar % AVATARS.length].color;
  const group = new THREE.Group();
  const body = new THREE.Mesh(new THREE.CylinderGeometry(0.2, 0.24, 0.62, 16), new THREE.MeshStandardMaterial({ color }));
  body.position.y = 0.72;
  const head = new THREE.Group();
  const skull = new THREE.Mesh(new THREE.SphereGeometry(0.15, 20, 16), new THREE.MeshStandardMaterial({ color: 0xf0c9a5 }));
  const visor = new THREE.Mesh(new THREE.BoxGeometry(0.2, 0.05, 0.06), new THREE.MeshStandardMaterial({ color: 0x1d2129 }));
  visor.position.set(0, 0.02, -0.13);      // «глаза» показывают, куда смотрит участник
  head.add(skull, visor);
  head.position.y = EYE_SEATED;
  const hand = new THREE.Mesh(new THREE.BoxGeometry(0.07, 0.42, 0.07), new THREE.MeshStandardMaterial({ color }));
  hand.position.set(0.22, EYE_SEATED + 0.25, 0);
  hand.visible = false;
  const ring = new THREE.Mesh(new THREE.TorusGeometry(0.2, 0.022, 8, 32),
    new THREE.MeshBasicMaterial({ color: 0x2e9e62 }));
  ring.rotation.x = Math.PI / 2;
  ring.position.y = EYE_SEATED + 0.26;
  ring.visible = false;
  const tag = label(p.name, p.roleTitle);
  tag.position.y = EYE_SEATED + 0.5;
  group.add(body, head, hand, ring, tag);
  scene.add(group);
  return { group, head, visor, hand, ring, tag, body, target: null, vr: false, name: p.name, avatar: p.avatar, roleTitle: p.roleTitle };
}

/** Участник в VR-шлеме: на аватаре «шлем», в подписи — отметка «в VR». */
function setVrLook(a, vr) {
  a.vr = vr;
  a.group.remove(a.tag);
  a.tag.material.map.dispose();
  a.tag = label(a.name, vr ? a.roleTitle + ' · в VR' : a.roleTitle);
  a.tag.position.y = a.head.position.y + 0.5;
  a.group.add(a.tag);
  a.visor.scale.set(vr ? 1.15 : 1, vr ? 2.4 : 1, vr ? 1.6 : 1);
}

function placeAvatarAtSeat(a, seat) {
  const s = seatPose(seat);
  a.target = { x: s.x, y: EYE_SEATED, z: s.z, yaw: s.yaw, pitch: 0 };
}

function applyPose(a) {
  const t = a.target;
  if (!t) return;
  a.group.position.x += (t.x - a.group.position.x) * 0.3;
  a.group.position.z += (t.z - a.group.position.z) * 0.3;
  a.group.rotation.y = t.yaw;
  const eye = THREE.MathUtils.clamp(t.y, 0.9, 1.9);
  a.head.position.y = eye;
  a.head.rotation.x = t.pitch;
  a.body.position.y = eye - 0.43;
  a.hand.position.y = eye + 0.25;
  a.ring.position.y = eye + 0.26;
  a.tag.position.y = eye + 0.5;
}

// ---------------------------------------------------------------- состояние с сервера
function onState(s) {
  const firstState = !state;
  state = s;
  window.__room.state = s;
  const mine = s.participants.find((p) => p.userId === me.userId);
  // аватары остальных участников в сети
  for (const p of s.participants) {
    if (p.userId === me.userId) continue;
    let a = avatars.get(p.userId);
    if (p.online && !a) {
      a = makeAvatar(p);
      avatars.set(p.userId, a);
    }
    if (!p.online && a) {
      scene.remove(a.group);
      avatars.delete(p.userId);
      continue;
    }
    if (!a) continue;
    if (p.avatar !== a.avatar) {
      scene.remove(a.group);
      a = makeAvatar(p);
      avatars.set(p.userId, a);
    }
    if (p.seat !== null && (!a.target || a.seat !== p.seat)) {
      placeAvatarAtSeat(a, p.seat);
      a.group.position.set(a.target.x, 0, a.target.z);
    }
    a.seat = p.seat;
    a.hand.visible = p.queuePosition !== null;
  }
  // своё место: при входе и при смене места — садимся в кресло
  if (mine && mine.seat !== null && mine.seat !== mySeat) {
    mySeat = mine.seat;
    const sp = seatPose(mySeat);
    player.position.set(sp.x, 0, sp.z);
    player.rotation.y = sp.yaw;
    camera.rotation.x = 0;
    camera.position.y = EYE_SEATED;
  }
  handUp = !!(mine && mine.queuePosition !== null);
  $('hand').classList.toggle('on', handUp);
  $('hand').textContent = handUp ? 'Опустить руку (H)' : 'Поднять руку (H)';
  if (voice) voice.sync(s.participants.filter((p) => p.online).map((p) => p.userId));
  if (s.slides.count > 0 && s.slides.index !== shownSlide) {
    shownSlide = s.slides.index;
    loader.load(`/api/live/slide?token=${token}&n=${shownSlide}`, (tex) => {
      tex.colorSpace = THREE.SRGBColorSpace;
      screen.material.map = tex;
      screen.material.needsUpdate = true;
    });
  }
  renderPanels(firstState);
}

function renderPanels() {
  const s = state;
  const meP = s.participants.find((p) => p.userId === me.userId);
  $('title').textContent = s.meeting.topic;
  $('me').textContent = `${me.name} — ${meP ? meP.roleTitle : ''}${mySeat !== null ? ', место ' + mySeat : ''} · код ${s.meeting.inviteCode} · ${s.meeting.statusTitle}`;
  $('people').replaceChildren(...s.participants.map((p) => el('li', { class: p.online ? '' : 'off' },
    el('span', { class: 'dot', style: `background:#${AVATARS[p.avatar % 6].color.toString(16).padStart(6, '0')}` }),
    el('span', {}, p.name + (p.userId === me.userId ? ' (вы)' : '')),
    el('span', { class: 'tag' }, p.roleTitle),
    p.online ? null : el('span', { class: 'tag' }, 'не в сети'),
    p.seat !== null ? el('span', { class: 'tag' }, 'место ' + p.seat) : null,
    p.queuePosition ? el('span', { class: 'tag hand' }, 'рука №' + p.queuePosition) : null,
    p.speaking ? el('span', { class: 'tag speak' }, 'слово') : null)));
  const name = (id) => (s.participants.find((p) => p.userId === id) || {}).name;
  $('speaker').textContent = s.speaker ? 'Выступает: ' + name(s.speaker) : 'Слово никому не предоставлено';
  $('queue').replaceChildren(...s.queue.map((id) => el('li', {}, name(id))));
  const isOrg = me.role === 'ORGANIZER';
  const ended = s.meeting.status === 'ENDED';
  $('floor').hidden = !isOrg || ended;
  $('end').hidden = !isOrg || ended;
  const canRecord = !ended && (me.role === 'SECRETARY' || (isOrg && !s.secretaryOnline));
  $('decisionForm').hidden = !canRecord;
  $('agenda').replaceChildren(...s.agenda.map((a) => el('div', { style: 'margin-bottom:6px' },
    el('b', {}, `${a.id}. ${a.title}`), a.speaker ? el('span', { class: 'muted' }, ` (докладчик: ${a.speaker})`) : null,
    ...s.decisions.filter((d) => d.item === a.id).map((d) => el('div', { style: 'margin-left:14px' },
      `— ${d.text}; ответственный: ${d.responsible}${d.deadline ? '; срок: ' + d.deadline : ''}`)))));
  if ($('dItem').options.length !== s.agenda.length) {
    $('dItem').replaceChildren(...s.agenda.map((a) => el('option', { value: a.id }, `${a.id}. ${a.title}`)));
    $('dResp').replaceChildren(...s.participants.map((p) => el('option', { value: p.userId }, p.name)));
  }
  const speakerIsMe = s.speaker === me.userId;
  $('upload').hidden = !isOrg || ended;
  $('prev').disabled = $('next').disabled = !(isOrg || speakerIsMe) || s.slides.count === 0;
  $('slideNo').textContent = s.slides.count ? `${s.slides.index + 1} из ${s.slides.count}` : 'нет слайдов';
  $('log').textContent = s.log.join('\n');
  $('log').scrollTop = 1e6;
  if (s.protocol) {
    $('protocolText').textContent = s.protocol.text;
    $('approve').hidden = !isOrg || s.protocol.status === 'APPROVED';
    if (!renderPanels.protocolShown || renderPanels.protocolStatus !== s.protocol.status) {
      $('protocol').style.display = 'block';
      renderPanels.protocolShown = true;
      renderPanels.protocolStatus = s.protocol.status;
    }
  }
}

// ---------------------------------------------------------------- действия
function toast(text) {
  $('toast').textContent = text;
  $('toast').style.display = 'block';
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { $('toast').style.display = 'none'; }, 4000);
}

async function act(type, extra = {}) {
  try {
    const res = await api('POST', `live/action?token=${token}`, { type, ...extra });
    if (res.log.length) toast(res.log[res.log.length - 1].slice(7));
    window.__room.lastResult = res.log;
    return res.log;
  } catch (e) {
    toast(e.message);
    return null;
  }
}

function setTalking(on) {
  if (!voice || voice.talking === on) return;
  voice.setTalking(on);
  $('talk').classList.toggle('on', on);
}

$('talk').onpointerdown = () => setTalking(true);
$('talk').onpointerup = $('talk').onpointerleave = () => setTalking(false);
$('hand').onclick = () => act(handUp ? 'LOWER' : 'RAISE');
$('floor').onclick = () => act('FLOOR');
$('end').onclick = () => { if (confirm('Завершить совещание и сформировать протокол?')) act('END'); };
$('approve').onclick = () => act('APPROVE');
$('closeProtocol').onclick = () => { $('protocol').style.display = 'none'; };
// протокол сохраняется у каждого участника текстовым файлом (UTF-8) — для рассылки и архива
$('saveProtocol').onclick = () => {
  const s = window.__room.state;
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([s.protocol.text], { type: 'text/plain;charset=utf-8' }));
  link.download = `Протокол ${s.meeting.date} ${s.meeting.topic}.txt`.replace(/[\\/:*?"<>|]/g, '_');
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 10000);   // сразу отзывать нельзя: браузер потеряет имя файла
};
$('leave').onclick = async () => {
  if (state && state.meeting.status !== 'ENDED') await act('LEAVE');
  if (events) events.close();
  location.href = 'index.html';
};
$('prev').onclick = () => api('POST', `live/slide?token=${token}`, { index: Math.max(0, state.slides.index - 1) }).catch((e) => toast(e.message));
$('next').onclick = () => api('POST', `live/slide?token=${token}`, { index: Math.min(state.slides.count - 1, state.slides.index + 1) }).catch((e) => toast(e.message));
$('files').onchange = async (e) => {
  const files = [...e.target.files].sort((a, b) => a.name.localeCompare(b.name, 'ru', { numeric: true }));
  const images = await Promise.all(files.map((f) => new Promise((ok, fail) => {
    const r = new FileReader();
    r.onload = () => ok(r.result);
    r.onerror = fail;
    r.readAsDataURL(f);
  })));
  try {
    await api('POST', `live/slides?token=${token}`, { images });
    toast(`Загружено слайдов: ${images.length}`);
  } catch (err) {
    toast(err.message);
  }
};
$('decisionForm').onsubmit = async (e) => {
  e.preventDefault();
  const log = await act('DECISION', {
    itemId: Number($('dItem').value), text: $('dText').value,
    responsibleUserId: Number($('dResp').value), deadline: $('dDeadline').value,
  });
  if (log) $('dText').value = '';
};

// ---------------------------------------------------------------- ввод: клавиатура и мышь
const keys = new Set();
addEventListener('keydown', (e) => {
  if (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT') return;
  if (e.code === 'Space') { e.preventDefault(); setTalking(true); }
  if (e.code === 'KeyH' && !e.repeat) act(handUp ? 'LOWER' : 'RAISE');
  keys.add(e.code);
});
addEventListener('keyup', (e) => {
  if (e.code === 'Space') setTalking(false);
  keys.delete(e.code);
});
addEventListener('blur', () => { keys.clear(); setTalking(false); });

const raycaster = new THREE.Raycaster();
const ndc = new THREE.Vector2();
let drag = null;
let lastPointer = 0;
let pointerActive = false;

function rayAt(e) {
  ndc.set((e.clientX / innerWidth) * 2 - 1, -(e.clientY / innerHeight) * 2 + 1);
  raycaster.setFromCamera(ndc, camera);
}

renderer.domElement.addEventListener('pointerdown', (e) => {
  drag = { x: e.clientX, y: e.clientY, moved: 0 };
  renderer.domElement.setPointerCapture(e.pointerId);
});
renderer.domElement.addEventListener('pointermove', (e) => {
  if (drag) {
    const dx = e.movementX || 0;
    const dy = e.movementY || 0;
    drag.moved += Math.abs(dx) + Math.abs(dy);
    player.rotation.y -= dx * 0.004;
    camera.rotation.x = THREE.MathUtils.clamp(camera.rotation.x - dy * 0.004, -1.2, 1.2);
    return;
  }
  rayAt(e);
  updatePointer(raycaster.intersectObject(screen)[0]);
});

/** Указка: точка на экране видна всем; рассылается не чаще ~14 раз в секунду. */
function updatePointer(hit) {
  const now = performance.now();
  if (hit && now - lastPointer > 70) {
    lastPointer = now;
    pointerActive = true;
    showPointer(me.userId, hit.uv.x, hit.uv.y, true);
    api('POST', `live/pointer?token=${token}`, { u: hit.uv.x, v: hit.uv.y, active: true }).catch(() => {});
  } else if (!hit && pointerActive) {
    pointerActive = false;
    showPointer(me.userId, 0, 0, false);
    api('POST', `live/pointer?token=${token}`, { u: 0, v: 0, active: false }).catch(() => {});
  }
}
renderer.domElement.addEventListener('pointerup', (e) => {
  const click = drag && drag.moved < 6;
  drag = null;
  if (!click) return;
  rayAt(e);
  const hit = raycaster.intersectObjects(chairs)[0];
  if (hit) act('SEAT', { seat: hit.object.userData.seat });
});

// указки на экране
const pointers = new Map();
function showPointer(userId, u, v, active) {
  let dot = pointers.get(userId);
  if (!dot) {
    const p = state && state.participants.find((x) => x.userId === userId);
    const color = AVATARS[(p ? p.avatar : myAvatar) % 6].color;
    dot = new THREE.Mesh(new THREE.CircleGeometry(0.035, 20), new THREE.MeshBasicMaterial({ color }));
    scene.add(dot);
    pointers.set(userId, dot);
  }
  dot.visible = active;
  dot.position.set(-1.6 + u * 3.2, 1.75 - 0.9 + v * 1.8, -4.92);
}

// ---------------------------------------------------------------- VR (WebXR)
const vrButton = VRButton.createButton(renderer);
$('controls').prepend(vrButton);
const VR_TEXT = {
  'ENTER VR': 'Войти в VR', 'EXIT VR': 'Выйти из VR', 'VR NOT SUPPORTED': 'VR-шлем не найден',
  'VR NOT ALLOWED': 'VR запрещён браузером', 'WEBXR NEEDS HTTPS': 'Для VR нужен HTTPS', 'WEBXR NOT AVAILABLE': 'WebXR недоступен',
};
new MutationObserver(() => {
  const t = VR_TEXT[vrButton.textContent];
  if (t) vrButton.textContent = t;
}).observe(vrButton, { childList: true, characterData: true, subtree: true });
// Контроллеры VR: луч — указка на экране и выбор кресла; курок по креслу — сесть,
// курок в остальных случаях — говорить (пока удерживается); захват — поднять/опустить руку.
const xrControllers = [];
const ctrlRotation = new THREE.Matrix4();
function controllerRay(c) {
  ctrlRotation.identity().extractRotation(c.matrixWorld);
  raycaster.ray.origin.setFromMatrixPosition(c.matrixWorld);
  raycaster.ray.direction.set(0, 0, -1).applyMatrix4(ctrlRotation);
}
for (let i = 0; i < 2; i++) {
  const c = renderer.xr.getController(i);
  c.addEventListener('selectstart', () => {
    controllerRay(c);
    const chair = raycaster.intersectObjects(chairs)[0];
    if (chair && chair.distance < 8) act('SEAT', { seat: chair.object.userData.seat });
    else setTalking(true);
  });
  c.addEventListener('selectend', () => setTalking(false));
  c.addEventListener('squeezestart', () => act(handUp ? 'LOWER' : 'RAISE'));
  const ray = new THREE.Line(new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(), new THREE.Vector3(0, 0, -1)]),
    new THREE.LineBasicMaterial({ color: 0x2f5fb8 }));
  ray.scale.z = 3;
  c.add(ray);
  c.userData.ray = ray;
  player.add(c);
  xrControllers.push(c);
}

function xrPointer() {
  let hit = null;
  for (const c of xrControllers) {
    controllerRay(c);
    const h = raycaster.intersectObject(screen)[0];
    c.userData.ray.scale.z = h ? h.distance : 3;
    hit = hit || h;
  }
  updatePointer(hit);
}

function xrMove(dt) {
  const session = renderer.xr.getSession();
  if (!session) return;
  for (const src of session.inputSources) {
    const axes = src.gamepad ? src.gamepad.axes : [];
    if (axes.length < 4) continue;
    const [x, y] = [axes[2], axes[3]];
    if (src.handedness === 'right' && Math.abs(x) > 0.6) {
      if (!xrMove.turned) player.rotation.y -= Math.sign(x) * Math.PI / 6;   // поворот рывками
      xrMove.turned = true;
    } else if (src.handedness === 'right') {
      xrMove.turned = false;
    }
    if (src.handedness === 'left' && (Math.abs(x) > 0.15 || Math.abs(y) > 0.15)) {
      const dir = new THREE.Vector3(x, 0, y).applyAxisAngle(new THREE.Vector3(0, 1, 0), headYaw());
      player.position.addScaledVector(dir, 1.4 * dt);
    }
  }
}

// ---------------------------------------------------------------- цикл отрисовки
const timer = new THREE.Timer();
const tmpPos = new THREE.Vector3();
const tmpDir = new THREE.Vector3();
let lastPose = 0;
let lastSent = '';

/**
 * Положение и направление взгляда в координатах переговорной. В VR берётся матрица камеры
 * WebXR, которую Three.js при отрисовке уже умножил на положение игрока (кресла). Вызывать у
 * этой камеры getWorldPosition нельзя: у неё нет родителя в сцене, и метод пересчитывает
 * матрицу без учёта кресла — голова VR-участника оказывалась в центре стола.
 */
function headPose(pos, dir) {
  if (renderer.xr.isPresenting) {
    const m = renderer.xr.getCamera().matrixWorld;
    pos.setFromMatrixPosition(m);
    dir.set(0, 0, -1).transformDirection(m);
  } else {
    camera.getWorldPosition(pos);
    camera.getWorldDirection(dir);
  }
}

function headYaw() {
  headPose(tmpPos, tmpDir);
  return Math.atan2(-tmpDir.x, -tmpDir.z);
}

function walk(dt) {
  const f = (keys.has('KeyW') || keys.has('ArrowUp') ? 1 : 0) - (keys.has('KeyS') || keys.has('ArrowDown') ? 1 : 0);
  const s = (keys.has('KeyD') || keys.has('ArrowRight') ? 1 : 0) - (keys.has('KeyA') || keys.has('ArrowLeft') ? 1 : 0);
  if (!f && !s) return;
  const yaw = player.rotation.y;
  player.position.x += (-Math.sin(yaw) * f + Math.cos(yaw) * s) * 1.6 * dt;
  player.position.z += (-Math.cos(yaw) * f - Math.sin(yaw) * s) * 1.6 * dt;
  camera.position.y = EYE_STANDING;        // пошёл — встал из кресла
}

renderer.setAnimationLoop(() => {
  timer.update();
  const dt = Math.min(timer.getDelta(), 0.1);
  walk(dt);
  xrMove(dt);
  if (renderer.xr.isPresenting) xrPointer();
  player.position.x = THREE.MathUtils.clamp(player.position.x, -ROOM_HALF, ROOM_HALF);
  player.position.z = THREE.MathUtils.clamp(player.position.z, -ROOM_HALF, ROOM_HALF);
  for (const a of avatars.values()) applyPose(a);
  headPose(tmpPos, tmpDir);
  if (voice && voice.ctx) {
    voice.placeListener(tmpPos, tmpDir, new THREE.Vector3(0, 1, 0));
    for (const [id, a] of avatars) {
      voice.placePeer(id, { x: a.group.position.x, y: a.head.position.y, z: a.group.position.z });
    }
    const speaking = voice.speakingIds();
    for (const [id, a] of avatars) a.ring.visible = speaking.includes(id);
    window.__room.speaking = speaking;
    window.__room.selfSpeaking = voice.selfSpeaking();
  }
  const now = performance.now();
  if (events && now - lastPose > 100) {          // положение головы — 10 раз в секунду, если изменилось
    lastPose = now;
    const pose = {
      x: +tmpPos.x.toFixed(2), y: +tmpPos.y.toFixed(2), z: +tmpPos.z.toFixed(2),
      yaw: +headYaw().toFixed(3), pitch: +Math.asin(THREE.MathUtils.clamp(tmpDir.y, -1, 1)).toFixed(3),
      vr: renderer.xr.isPresenting,
    };
    const key = JSON.stringify(pose);
    if (key !== lastSent) {
      lastSent = key;
      api('POST', `live/pose?token=${token}`, pose).catch(() => {});
    }
  }
  renderer.render(scene, camera);
});

addEventListener('resize', () => {
  camera.aspect = innerWidth / innerHeight;
  camera.updateProjectionMatrix();
  renderer.setSize(innerWidth, innerHeight);
});

// ---------------------------------------------------------------- подключение
window.__room = { avatars, pointers, state: null, me: null, lastResult: null, speaking: [], voice: null, camera, player, chairs, screen, THREE, renderer };

function connect() {
  events = new EventSource(`/api/live/events?token=${token}&avatar=${myAvatar}`);
  events.addEventListener('hello', (e) => {
    me = JSON.parse(e.data);
    window.__room.me = me;
    if (!voice) {
      voice = startVoice.voice;
      if (voice) voice.myId = me.userId;
    }
  });
  events.addEventListener('state', (e) => onState(JSON.parse(e.data)));
  events.addEventListener('result', (e) => {
    const log = JSON.parse(e.data).log;
    if (log.length) toast(log[log.length - 1].slice(7));
  });
  events.addEventListener('pose', (e) => {
    const p = JSON.parse(e.data);
    const a = avatars.get(p.userId);
    if (!a) return;
    a.target = { x: p.x, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, vr: !!p.vr };
    if (a.vr !== !!p.vr) setVrLook(a, !!p.vr);
  });
  events.addEventListener('pointer', (e) => {
    const p = JSON.parse(e.data);
    showPointer(p.userId, p.u, p.v, p.active);
  });
  events.addEventListener('signal', (e) => {
    const m = JSON.parse(e.data);
    if (voice) voice.onSignal(m.from, m.data).catch((err) => console.warn('signal', err));
  });
  events.addEventListener('peer-left', (e) => { if (voice) voice.drop(JSON.parse(e.data).userId); });
  // собеседник переподключился: старое соединение больше не годится, новое создаст следующий снимок состояния
  events.addEventListener('peer-joined', (e) => { if (voice) voice.drop(JSON.parse(e.data).userId); });
  events.onerror = () => toast('Связь с сервером прервалась, переподключение…');
}

async function startVoice() {
  const v = new Voice(-1, (to, data) => api('POST', `live/signal?token=${token}`, { to, data }));
  startVoice.voice = v;
  window.__room.voice = v;
  try {
    await v.start();
  } catch (e) {
    $('startMsg').textContent = e.message + '. Вы будете слышать других, но не сможете говорить.';
    await new Promise((r) => setTimeout(r, 1500));
  }
}

$('go').onclick = async () => {
  $('go').disabled = true;
  await startVoice();
  $('start').style.display = 'none';
  connect();
};
