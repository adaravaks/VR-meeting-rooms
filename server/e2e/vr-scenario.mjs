// Проверка VR-режима без шлема. Среда выполнения WebXR в браузере подменяется эмулятором
// IWER (Immersive Web Emulation Runtime, Meta): шлем Meta Quest 3 и два контроллера, положением и кнопками которых
// управляет сценарий. Второй участник сидит в экранном режиме и видит действия VR-участника.
// Запуск: node e2e/vr-scenario.mjs [адрес сервера] [каталог для результатов]
import { chromium } from 'playwright';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import { writeVoiceWav } from './voice-signal.mjs';

const BASE = process.argv[2] || 'http://localhost:8080';
const OUT = process.argv[3] || 'e2e/out';
fs.mkdirSync(OUT, { recursive: true });
const IWER = createRequire(import.meta.url).resolve('iwer/build/iwer.js');

const results = [];
function check(id, func, conditions, expected, actual, ok) {
  results.push({ id, func, conditions, expected, actual: String(actual), ok: !!ok });
  console.log(`${ok ? 'OK  ' : 'FAIL'} ${id}. ${func}: ${actual}`);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function until(fn, timeout = 10000, step = 150) {
  const t0 = Date.now();
  let v;
  while (Date.now() - t0 < timeout) {
    v = await fn();
    if (v) return v;
    await sleep(step);
  }
  return v;
}
const api = async (method, p, body) => {
  const res = await fetch(BASE + '/api/' + p, {
    method, headers: body ? { 'Content-Type': 'application/json' } : {}, body: body ? JSON.stringify(body) : undefined,
  });
  return res.json();
};

const voiceWav = writeVoiceWav(path.resolve(OUT, 'voice.wav'));
const browser = await chromium.launch({
  args: ['--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', `--use-file-for-fake-audio-capture=${voiceWav}`,
    '--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'],
});

const users = await api('GET', 'users');
const uid = (name) => users.find((u) => u.fullName === name).id;
const today = new Date().toLocaleDateString('sv');      // ГГГГ-ММ-ДД по местному времени
const meeting = await api('POST', 'meetings', {
  topic: 'Обзор макета переговорной в VR', date: today, start: '11:00', end: '11:30',
  participants: [{ userId: uid('Смирнова А.В.'), role: 'ORGANIZER' }, { userId: uid('Иванов П.Р.'), role: 'PARTICIPANT' }],
  agenda: [{ title: 'Обзор макета переговорной' }],
});

async function enter(name, avatar, vr) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log(`[${name}] ${e.message}`));
  if (vr) {
    await page.addInitScript({ path: IWER });
    await page.addInitScript(() => {
      const device = new IWER.XRDevice(IWER.metaQuest3);
      device.installRuntime({ forceInstall: true });
      device.position.set(0, 1.25, 0);            // сидящий человек
      window.__xr = device;
    });
  }
  const { token } = await api('POST', `code/${meeting.inviteCode}/join`, { userId: uid(name) });
  await page.goto(`${BASE}/room.html#token=${token}&avatar=${avatar}`);
  await page.click('#go');
  await page.waitForFunction(() => window.__room && window.__room.state, null, { timeout: 15000 });
  return { name, ctx, page, token, id: uid(name) };
}
const org = await enter('Смирнова А.В.', 0, false);
const vr = await enter('Иванов П.Р.', 3, true);
const st = (u) => u.page.evaluate(() => window.__room.state);
const person = async (u, who) => (await st(u)).participants.find((p) => p.userId === who.id);

// 1. вход в VR
const buttonText = await until(async () => {
  const t = await vr.page.textContent('#VRButton');
  return t === 'Войти в VR' ? t : null;
});
await vr.page.click('#VRButton');
const presenting = await until(async () => vr.page.evaluate(() => window.__room.renderer.xr.isPresenting));
check('V1', 'Вход в VR-режим', 'браузер с WebXR (эмулятор шлема Meta Quest 3), кнопка «Войти в VR»',
  'сеанс immersive-vr начат, сцена выводится в шлем', `кнопка «${buttonText}», сеанс VR: ${presenting ? 'начат' : 'нет'}`, presenting);

// 2. положение головы из шлема видно второму участнику
await vr.page.evaluate(() => {
  window.__xr.position.set(0.25, 1.25, 0.1);
  window.__xr.quaternion.set(0, Math.sin(-0.35), 0, Math.cos(-0.35));   // поворот головы на 40° вправо
});
const seenVr = await until(async () => {
  const mine = await vr.page.evaluate(() => {
    const r = window.__room;
    // матрица камеры WebXR после отрисовки (getWorldPosition у неё пересчитал бы матрицу без кресла)
    const p = new r.THREE.Vector3().setFromMatrixPosition(r.renderer.xr.getCamera().matrixWorld);
    return [p.x, p.z];
  });
  const seen = await org.page.evaluate((id) => {
    const a = window.__room.avatars.get(id);
    return a && a.target ? [a.target.x, a.target.z, a.target.vr, a.vr] : null;
  }, vr.id);
  return seen && seen[2] && Math.abs(seen[0] - mine[0]) < 0.05 && Math.abs(seen[1] - mine[1]) < 0.05 ? seen : null;
});
// независимая проверка: голова должна быть у кресла VR-участника, а не в начале координат шлема
const chairXZ = await vr.page.evaluate(() => [window.__room.player.position.x, window.__room.player.position.z]);
const fromChair = seenVr ? Math.hypot(seenVr[0] - chairXZ[0], seenVr[1] - chairXZ[1]) : 99;
check('V2', 'Голова и шлем', 'VR-участник в кресле наклоняется на 0,27 м и поворачивает голову',
  'организатор видит голову у кресла участника, на аватаре отметка «в VR»',
  seenVr ? `голова в ${fromChair.toFixed(2)} м от кресла, отметка VR: ${seenVr[3]}` : 'не совпадает',
  !!seenVr && seenVr[3] && fromChair < 0.4);

// направить правый контроллер на точку сцены (координаты мира переводятся в систему игрока)
async function aim(hand, world) {
  await vr.page.evaluate(({ hand, world }) => {
    const r = window.__room;
    const T = r.THREE;
    const target = r.player.worldToLocal(new T.Vector3(world.x, world.y, world.z));
    const from = new T.Vector3(hand === 'right' ? 0.2 : -0.2, 1.0, -0.3);
    const q = new T.Quaternion().setFromUnitVectors(new T.Vector3(0, 0, -1), target.sub(from).normalize());
    const c = window.__xr.controllers[hand];
    c.position.set(from.x, from.y, from.z);
    c.quaternion.set(q.x, q.y, q.z, q.w);
  }, { hand, world });
  await sleep(300);
}
async function press(hand, button, ms = 150) {
  await vr.page.evaluate(({ hand, button }) => window.__xr.controllers[hand].updateButtonValue(button, 1), { hand, button });
  await sleep(ms);
  await vr.page.evaluate(({ hand, button }) => window.__xr.controllers[hand].updateButtonValue(button, 0), { hand, button });
  await sleep(200);
}

// 3. указка лучом контроллера
await aim('right', { x: -0.4, y: 2.0, z: -4.93 });
const pointer = await until(async () => org.page.evaluate((id) => {
  const d = window.__room.pointers.get(id);
  return d && d.visible ? [d.position.x, d.position.y] : null;
}, vr.id), 6000);
check('V3', 'Указка в VR', 'луч правого контроллера направлен на экран слайдов',
  'у организатора видна точка указки VR-участника', pointer ? `точка в (${pointer[0].toFixed(2)}; ${pointer[1].toFixed(2)}) м` : 'нет',
  pointer && Math.abs(pointer[0] + 0.4) < 0.15 && Math.abs(pointer[1] - 2.0) < 0.15);

// 4. выбор места: луч на свободное кресло и курок
const free = 6;
const chairWorld = await vr.page.evaluate((n) => {
  const r = window.__room;
  const v = new r.THREE.Vector3();
  r.chairs.find((c) => c.userData.seat === n).getWorldPosition(v);
  return { x: v.x, y: v.y, z: v.z };
}, free);
await aim('right', chairWorld);
await press('right', 'trigger');
const seat = await until(async () => { const p = await person(org, vr); return p.seat === free ? p.seat : null; });
check('V4', 'Выбор места в VR', `луч на свободное кресло ${free}, нажат курок`, `VR-участник пересаживается на место ${free}`,
  `место: ${seat || (await person(org, vr)).seat}`, seat === free);

// 5. поднять руку кнопкой захвата
await press('right', 'squeeze');
const queue = await until(async () => { const s = await st(org); return s.queue.includes(vr.id) ? s.queue : null; });
check('V5', 'Поднять руку в VR', 'нажата кнопка захвата', 'VR-участник в очереди на выступление',
  `очередь: ${JSON.stringify(queue)}`, !!queue);

// 6. говорить, удерживая курок (луч не на кресле)
await aim('right', { x: 0, y: 3.1, z: -1 });             // вверх, в потолок
await vr.page.evaluate(() => window.__xr.controllers.right.updateButtonValue('trigger', 1));
const heard = await until(async () => org.page.evaluate((id) => window.__room.speaking.includes(id), vr.id), 8000, 100);
await vr.page.screenshot({ path: path.join(OUT, '06_vr_view.png') });
await org.page.screenshot({ path: path.join(OUT, '07_organizer_sees_vr.png') });
await vr.page.evaluate(() => window.__xr.controllers.right.updateButtonValue('trigger', 0));
const silent = await until(async () => !(await org.page.evaluate((id) => window.__room.speaking.includes(id), vr.id)), 8000, 100);
check('V6', 'Голос в VR', 'курок удерживается, затем отпущен', 'организатор слышит VR-участника, после отпускания — тишина',
  `${heard ? 'слышно' : 'не слышно'}; после отпускания: ${silent ? 'тишина' : 'звук идёт'}`, heard && silent);

// 7. перемещение левым стиком
const before = await vr.page.evaluate(() => [window.__room.player.position.x, window.__room.player.position.z]);
await vr.page.evaluate(() => window.__xr.controllers.left.updateAxes('thumbstick', 0, -1));
await sleep(900);
await vr.page.evaluate(() => window.__xr.controllers.left.updateAxes('thumbstick', 0, 0));
const after = await vr.page.evaluate(() => [window.__room.player.position.x, window.__room.player.position.z]);
const moved = Math.hypot(after[0] - before[0], after[1] - before[1]);
check('V7', 'Перемещение в VR', 'левый стик вперёд около 1 с', 'участник перемещается по переговорной',
  `смещение ${moved.toFixed(2)} м`, moved > 0.3);

// 8. выход из VR
await vr.page.evaluate(() => window.__room.renderer.xr.getSession().end());
const back = await until(async () => !(await vr.page.evaluate(() => window.__room.renderer.xr.isPresenting)));
const unmarked = await until(async () => org.page.evaluate((id) => !window.__room.avatars.get(id).vr, vr.id), 5000);
check('V8', 'Выход из VR', 'сеанс VR завершён', 'клиент возвращается в экранный режим, отметка «в VR» снята',
  back && unmarked ? 'экранный режим' : 'остался VR', back && unmarked);

// завершить пробную встречу, чтобы она не осталась в базе «идущей»
await api('POST', `live/action?token=${org.token}`, { type: 'END' });
await api('POST', `live/action?token=${org.token}`, { type: 'APPROVE' });

fs.writeFileSync(path.join(OUT, 'vr-results.json'), JSON.stringify({ meetingId: meeting.id, results }, null, 2));
const failed = results.filter((r) => !r.ok).length;
console.log(`\nИтого проверок: ${results.length}, успешно: ${results.length - failed}, с ошибками: ${failed}`);
await browser.close();
process.exit(failed ? 1 : 0);
