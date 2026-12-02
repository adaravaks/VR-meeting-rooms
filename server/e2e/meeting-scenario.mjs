// Сквозная проверка сервера совещаний в нескольких браузерах (Playwright + Chromium).
// Запуск: сервер `java -jar target/meeting-server-1.0.0.jar serve --clock-speed 60`, затем
//   node e2e/meeting-scenario.mjs [адрес сервера] [каталог для снимков экрана]
// Микрофон заменяется тестовым сигналом из e2e/voice-signal.mjs (--use-file-for-fake-audio-capture).
import { chromium } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';
import { writeVoiceWav } from './voice-signal.mjs';

const BASE = process.argv[2] || 'http://localhost:8080';
const OUT = process.argv[3] || 'e2e/out';
const SLIDES = process.env.SLIDES_DIR || path.join(path.dirname(new URL(import.meta.url).pathname), 'slides');
fs.mkdirSync(OUT, { recursive: true });

const results = [];
function check(id, func, conditions, expected, actual, ok) {
  results.push({ id, func, conditions, expected, actual: String(actual), ok: !!ok });
  console.log(`${ok ? 'OK  ' : 'FAIL'} ${id}. ${func}: ${actual}`);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function until(fn, timeout = 15000, step = 200) {
  const t0 = Date.now();
  let v;
  while (Date.now() - t0 < timeout) {
    v = await fn();
    if (v) return v;
    await sleep(step);
  }
  return v;
}

const voiceWav = writeVoiceWav(path.resolve(OUT, 'voice.wav'));
// Имена загружаемых файлов на кириллице Chromium сохраняет только при UTF-8 в настройках языка системы
// (без этого в контейнере Linux файл протокола получал имя «download»)
const browser = await chromium.launch({
  env: { ...process.env, LANG: process.env.LANG || 'C.UTF-8' },
  args: ['--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', `--use-file-for-fake-audio-capture=${voiceWav}`,
    '--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'],
});
const api = async (method, p, body) => {
  const res = await fetch(BASE + '/api/' + p, {
    method, headers: body ? { 'Content-Type': 'application/json' } : {}, body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  return { status: res.status, body: text.startsWith('{') || text.startsWith('[') ? JSON.parse(text) : text };
};

// ---------------------------------------------------------------- 1. создание совещания через интерфейс
const lobbyCtx = await browser.newContext({ viewport: { width: 1280, height: 900 } });
const lobby = await lobbyCtx.newPage();
await lobby.goto(BASE + '/');
await lobby.fill('#topic', 'Планирование выпуска 1.5');
const users = (await api('GET', 'users')).body;
const uid = (name) => users.find((u) => u.fullName === name).id;
const roles = { 'Смирнова А.В.': 'ORGANIZER', 'Козлов Д.С.': 'SECRETARY', 'Петрова Е.Н.': 'PARTICIPANT', 'Иванов П.Р.': 'PARTICIPANT' };
for (const [name, role] of Object.entries(roles)) {
  await lobby.check(`[data-user="${uid(name)}"]`);
  await lobby.selectOption(`[data-role="${uid(name)}"]`, role);
}
await lobby.fill('#agenda .row:nth-child(1) input', 'Итоги спринта 19');
await lobby.selectOption('#agenda .row:nth-child(1) select', String(uid('Иванов П.Р.')));
await lobby.click('#addItem');
await lobby.fill('#agenda .row:nth-child(2) input', 'План выпуска 1.5');
await lobby.selectOption('#agenda .row:nth-child(2) select', String(uid('Петрова Е.Н.')));
await lobby.click('#createBtn');
const code = (await lobby.locator('#createMsg .code').textContent({ timeout: 5000 })).trim();
await lobby.screenshot({ path: path.join(OUT, '01_lobby_created.png') });
check(1, 'Создание совещания', 'тема, 4 участника с ролями, 2 пункта повестки', 'код из 6 символов', code, /^[A-Z2-9]{6}$/.test(code));

// неверные данные при создании
const bad = await api('POST', 'meetings', { topic: 'X', date: '2026-12-10', start: '10:00', end: '11:00',
  participants: [{ userId: uid('Иванов П.Р.'), role: 'PARTICIPANT' }, { userId: uid('Петрова Е.Н.'), role: 'PARTICIPANT' }],
  agenda: [{ title: 'Пункт' }] });
check(2, 'Создание совещания', 'нет организатора', 'отказ 400', `${bad.status}: ${bad.body.error}`, bad.status === 400);
const notFound = await api('GET', 'code/ZZZZZZ');
check(3, 'Вход по коду', 'несуществующий код ZZZZZZ', 'отказ 404', `${notFound.status}: ${notFound.body.error}`, notFound.status === 404);
const stranger = await api('POST', `code/${code}/join`, { userId: uid('Орлов К.М.') });
check(4, 'Вход по коду', 'сотрудник не в списке участников', 'отказ 403', `${stranger.status}: ${stranger.body.error}`, stranger.status === 403);

// ---------------------------------------------------------------- 2. вход четырёх участников
// RECORD_VIDEO=1 — записать видео экранов организатора и участника (каталог out/video)
const VIDEO = process.env.RECORD_VIDEO ? path.join(OUT, 'video') : null;
async function enter(name, avatar) {
  const record = VIDEO && (name === 'Смирнова А.В.' || name === 'Петрова Е.Н.')
    ? { recordVideo: { dir: VIDEO, size: { width: 1280, height: 800 } } } : {};
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, ...record });
  const page = await ctx.newPage();
  page.on('dialog', (d) => d.accept());
  page.on('pageerror', (e) => console.log(`[${name}] ${e.message}`));
  await page.goto(BASE + '/');
  await page.fill('#code', code);
  await page.click('#find');
  await page.selectOption('#who', String(uid(name)));
  await page.click(`#swatches button:nth-child(${avatar + 1})`);
  await page.click('#enter');
  await page.waitForURL(/room\.html/);
  await page.click('#go');
  await page.waitForFunction(() => window.__room && window.__room.state, null, { timeout: 15000 });
  return { name, ctx, page, id: uid(name) };
}
const org = await enter('Смирнова А.В.', 0);
const sec = await enter('Козлов Д.С.', 1);
const pet = await enter('Петрова Е.Н.', 2);
const iva = await enter('Иванов П.Р.', 3);
const all = [org, sec, pet, iva];
const st = (u) => u.page.evaluate(() => window.__room.state);
const person = async (u, who) => (await st(u)).participants.find((p) => p.userId === who.id);

await until(async () => (await st(org)).participants.filter((p) => p.online).length === 4);
const seats = await Promise.all(all.map(async (u) => (await person(org, u)).seat));
check(5, 'Распределение мест при входе', 'вход организатора, секретаря и двух участников',
  'организатор — место 0, остальные — 1, 2, 3', `места: ${seats.join(', ')}`, seats.join() === '0,1,2,3');
const avatarsSeen = await Promise.all(all.map((u) => u.page.evaluate(() => window.__room.avatars.size)));
check(6, 'Переговорная и аватары', 'четыре участника в сети', 'у каждого видны 3 аватара собеседников',
  `аватаров: ${avatarsSeen.join(', ')}`, avatarsSeen.every((n) => n === 3));

// ---------------------------------------------------------------- 3. голосовая связь
const connected = await until(async () => {
  const s = await Promise.all(all.map((u) => u.page.evaluate(() => window.__room.voice.stats())));
  const ok = s.every((list) => list.length === 3 && list.every((p) => p.state === 'connected' && p.spatial));
  return ok ? s : null;
}, 20000);
check(7, 'Голосовая связь WebRTC', '4 браузера, соединения «каждый с каждым»', 'у каждого 3 соединения в состоянии connected',
  connected ? 'все 6 пар соединены, звук подключён к узлу PannerNode' : 'соединения не установлены', !!connected);

await sleep(1500);
const silent = await Promise.all([org, sec, iva].map((u) => u.page.evaluate(() => window.__room.speaking)));
check(8, 'Индикатор говорящего', 'клавиша «говорить» не нажата', 'никто не отмечен говорящим',
  `говорящие: ${JSON.stringify(silent)}`, silent.every((s) => s.length === 0));
await pet.page.keyboard.down('Space');
const heard = await until(async () => {
  const s = await Promise.all([org, sec, iva].map((u) => u.page.evaluate(() => window.__room.speaking)));
  return s.every((ids) => ids.includes(pet.id)) ? s : null;
}, 8000);
const ring = await until(async () => org.page.evaluate((id) => window.__room.avatars.get(id).ring.visible, pet.id), 4000, 50);
check(9, 'Голос и индикатор говорящего', 'Петрова удерживает Пробел (тестовый сигнал микрофона)',
  'трое остальных слышат её, над аватаром кольцо', heard ? `слышат все трое, кольцо: ${ring}` : 'не слышно', !!heard && ring);
await org.page.screenshot({ path: path.join(OUT, '02_organizer_view_speaking.png') });
await pet.page.keyboard.up('Space');
const quiet = await until(async () => {
  const s = await Promise.all([org, sec, iva].map((u) => u.page.evaluate(() => window.__room.speaking)));
  return s.every((ids) => !ids.includes(pet.id));
}, 8000);
check(10, 'Нажать и говорить', 'Петрова отпустила Пробел', 'микрофон выключен, индикатор погас', quiet ? 'тишина' : 'звук идёт', quiet);

// пространственный звук: настройки панорамирования те же, что в voice.js
const spatial = await org.page.evaluate(async () => {
  async function render(x, z) {
    const ctx = new OfflineAudioContext(2, 44100, 44100);
    const osc = new OscillatorNode(ctx, { frequency: 440 });
    const panner = new PannerNode(ctx, { panningModel: 'HRTF', distanceModel: 'inverse', refDistance: 1, maxDistance: 20,
      rolloffFactor: 1.2, positionX: x, positionY: 0, positionZ: z });
    osc.connect(panner).connect(ctx.destination);
    osc.start();
    const buf = await ctx.startRendering();
    const rms = (ch) => Math.sqrt(buf.getChannelData(ch).reduce((s, v) => s + v * v, 0) / buf.length);
    return [rms(0), rms(1)];
  }
  const left = await render(-2, 0);
  const near = await render(0, -1);
  const far = await render(0, -4);
  const db = (a, b) => 20 * Math.log10(a / b);
  return { leftRightDb: db(left[0], left[1]), nearFarDb: db(near[0] + near[1], far[0] + far[1]) };
});
check(11, 'Пространственный звук', 'источник слева от слушателя; источник на 1 м и на 4 м',
  'левый канал громче правого; ближний громче дальнего', `слева +${spatial.leftRightDb.toFixed(1)} дБ, ближе +${spatial.nearFarDb.toFixed(1)} дБ`,
  spatial.leftRightDb > 3 && spatial.nearFarDb > 3);

// поворот головы виден собеседникам
await iva.page.mouse.move(640, 400);
await iva.page.mouse.down();
await iva.page.mouse.move(800, 400, { steps: 5 });
await iva.page.mouse.up();
const turned = await until(async () => {
  const yawSelf = await iva.page.evaluate(() => window.__room.player.rotation.y);
  const yawSeen = await org.page.evaluate((id) => window.__room.avatars.get(id).target.yaw, iva.id);
  return Math.abs(yawSelf - yawSeen) < 0.05 ? [yawSelf, yawSeen] : null;
}, 5000);
check(12, 'Поворот головы аватара', 'Иванов поворачивает обзор мышью', 'организатор видит тот же поворот головы',
  turned ? `угол ${turned[0].toFixed(2)} рад у обоих` : 'не совпадает', !!turned);

// ---------------------------------------------------------------- 4. очередь на выступление
await iva.page.keyboard.press('KeyH');
await sleep(400);
await pet.page.click('#hand');
const queue = await until(async () => { const s = await st(org); return s.queue.length === 2 ? s.queue : null; });
check(13, 'Очередь: поднять руку', 'Иванов (клавиша H), затем Петрова (кнопка)', 'очередь: Иванов, Петрова',
  `очередь: ${JSON.stringify(queue)}`, queue && queue[0] === iva.id && queue[1] === pet.id);
await iva.page.keyboard.press('KeyH');
const lowered = await until(async () => {
  const r = await iva.page.evaluate(() => window.__room.lastResult);
  return r && r.join(' ').includes('опускает руку') ? r : null;
}, 5000);
await iva.page.keyboard.press('KeyH');
const requeued = await until(async () => { const s = await st(org); return s.queue.length === 2 ? s.queue : null; });
check(14, 'Очередь: опустить и снова поднять руку', 'Иванов дважды нажимает H',
  'заявка снята, новая заявка — в конце очереди: Петрова, Иванов',
  `${lowered ? lowered.join(' ').slice(7) : '-'}; очередь: ${JSON.stringify(requeued)}`,
  lowered && lowered.join(' ').includes('опускает руку') && requeued && requeued[0] === pet.id && requeued[1] === iva.id);
const denied = await (async () => { const r = await iva.page.evaluate(async (t) => {
  const res = await fetch('/api/live/action?token=' + t, { method: 'POST', body: JSON.stringify({ type: 'FLOOR' }) });
  return res.json(); }, new URL(iva.page.url()).hash.match(/token=([^&]+)/)[1]); return r.log.join(' '); })();
check(15, 'Права ролей', 'участник пытается предоставить слово (запрос к API в обход интерфейса)',
  'отказ: только организатор', denied, denied.includes('только организатор'));
await org.page.click('#floor');
const speaker = await until(async () => (await st(pet)).speaker);
check(16, 'Предоставление слова', 'организатор нажимает «Предоставить слово»; очередь: Петрова, Иванов',
  'слово получает первая в очереди', `выступает: ${speaker === iva.id ? 'Иванов П.Р.' : speaker === pet.id ? 'Петрова Е.Н.' : speaker}`,
  speaker === pet.id);

// ---------------------------------------------------------------- 5. выбор места щелчком по креслу
// Как пользователь: сначала повернуть обзор мышью так, чтобы кресло оказалось перед глазами, затем щёлкнуть.
async function turnTo(u, seat) {
  const d = await u.page.evaluate((n) => {
    const r = window.__room;
    const chair = r.chairs.find((c) => c.userData.seat === n);
    const target = new r.THREE.Vector3();
    const eye = new r.THREE.Vector3();
    chair.getWorldPosition(target);
    r.camera.getWorldPosition(eye);
    const dx = target.x - eye.x;
    const dz = target.z - eye.z;
    const yaw = Math.atan2(-dx, -dz);
    const pitch = Math.atan2(target.y - eye.y, Math.hypot(dx, dz));
    let dyaw = r.player.rotation.y - yaw;
    dyaw = Math.atan2(Math.sin(dyaw), Math.cos(dyaw));
    return { x: dyaw / 0.004, y: (r.camera.rotation.x - pitch) / 0.004 };
  }, seat);
  await u.page.mouse.move(800, 400);
  await u.page.mouse.down();
  await u.page.mouse.move(800 + d.x, 400 + d.y, { steps: 12 });
  await u.page.mouse.up();
  await sleep(200);
}
async function clickChair(u, seat) {
  await turnTo(u, seat);
  const xy = await u.page.evaluate((n) => {
    const r = window.__room;
    const chair = r.chairs.find((c) => c.userData.seat === n);
    const v = new r.THREE.Vector3();
    chair.getWorldPosition(v);
    v.project(r.camera);
    return { x: (v.x + 1) / 2 * innerWidth, y: (1 - v.y) / 2 * innerHeight, visible: v.z < 1 };
  }, seat);
  await u.page.mouse.click(xy.x, xy.y);
  return xy;
}
await clickChair(pet, 5);
await until(async () => { const r = await pet.page.evaluate(() => window.__room.lastResult); return r && r.join(' ').includes('место 5'); }, 5000);
const petSeat = await until(async () => { const p = await person(org, pet); return p.seat === 5 ? p.seat : null; });
check(17, 'Выбор места (SEAT)', 'Петрова щёлкает по свободному креслу 5', 'Петрова пересаживается на место 5',
  `место: ${petSeat}`, petSeat === 5);
await pet.page.evaluate(() => { window.__room.lastResult = null; });
await clickChair(pet, 0);
const headDenied = await until(async () => {
  const r = await pet.page.evaluate(() => window.__room.lastResult);
  return r && !r.join(' ').includes('-> место 5') ? r : null;
}, 5000);
check(18, 'Выбор места (SEAT)', 'Петрова щёлкает по креслу организатора', 'отказ, место не меняется',
  headDenied ? headDenied.join(' ') : '-', headDenied && headDenied.join(' ').includes('закреплено за организатором'));

// ---------------------------------------------------------------- 6. слайды и указка
const slideFiles = fs.readdirSync(SLIDES).filter((f) => f.endsWith('.png')).map((f) => path.join(SLIDES, f));
await org.page.setInputFiles('#files', slideFiles);
const slides = await until(async () => (await st(pet)).slides.count === slideFiles.length);
await org.page.click('#next');
const index = await until(async () => { const s = await st(pet); return s.slides.index === 1 ? 1 : null; });
check(19, 'Экран слайдов', `организатор загружает ${slideFiles.length} изображения и листает вперёд`,
  'у участников показан слайд 2', `слайдов: ${slideFiles.length}, показан: ${index === 1 ? 2 : '?'}`, slides && index === 1);
const pointerXY = await org.page.evaluate(() => {
  const r = window.__room;
  const v = new r.THREE.Vector3(0.3, 1.9, -4.93).project(r.camera);
  return { x: (v.x + 1) / 2 * innerWidth, y: (1 - v.y) / 2 * innerHeight };
});
await org.page.mouse.move(pointerXY.x, pointerXY.y);
await org.page.mouse.move(pointerXY.x + 4, pointerXY.y + 2);
const pointer = await until(async () => pet.page.evaluate((id) => {
  const d = window.__room.pointers.get(id);
  return d && d.visible ? [d.position.x, d.position.y] : null;
}, org.id), 5000);
check(20, 'Указка на экране', 'организатор наводит курсор на экран', 'у Петровой видна точка указки в том же месте',
  pointer ? `точка в (${pointer[0].toFixed(2)}; ${pointer[1].toFixed(2)}) м` : 'нет', pointer && Math.abs(pointer[0] - 0.3) < 0.15);
await sleep(800);
await pet.page.screenshot({ path: path.join(OUT, '03_participant_view_slide.png') });
await org.page.screenshot({ path: path.join(OUT, '04_organizer_panel.png') });

// ---------------------------------------------------------------- 7. решения
const tokenOf = (u) => new URL(u.page.url()).hash.match(/token=([^&]+)/)[1];
async function decide(u, item, text, resp, deadline) {
  await u.page.selectOption('#dItem', String(item));
  await u.page.fill('#dText', text);
  await u.page.selectOption('#dResp', String(resp));
  await u.page.fill('#dDeadline', deadline);
  await u.page.click('#decisionForm button');
  await sleep(500);
  return u.page.evaluate(() => window.__room.lastResult);
}
const formForOthers = await pet.page.evaluate(() => document.getElementById('decisionForm').hidden);
const d1 = await decide(sec, 1, 'Закрыть спринт 19 с переносом трёх задач', iva.id, '2026-12-09');
const d2 = await decide(sec, 2, 'Выпустить версию 1.5 после регрессионного тестирования', pet.id, '2026-12-22');
const decisions = (await st(org)).decisions.length;
check(21, 'Фиксация решений', 'секретарь заполняет форму по двум пунктам', 'решения видны всем; у участника формы нет',
  `решений: ${decisions}; форма у участника скрыта: ${formForOthers}`, decisions === 2 && formForOthers && d1 && d2);
const badDecision = await api('POST', `live/action?token=${tokenOf(sec)}`, { type: 'DECISION', itemId: 1, text: 'x',
  responsibleUserId: uid('Орлов К.М.'), deadline: '2026-12-09' });
check(22, 'Фиксация решений', 'ответственный не участник совещания (запрос к API)', 'отказ 400, решение не записано',
  `${badDecision.status}: ${badDecision.body.error}`, badDecision.status === 400);

// ---------------------------------------------------------------- 8. разрыв связи и возвращение
await pet.ctx.close();
const left = await until(async () => !(await person(org, pet)).online, 15000);
check(23, 'Разрыв связи', 'Петрова закрыла браузер', 'через 4 с — LEAVE, место 5 освобождено',
  left ? 'Петрова не в сети' : 'всё ещё в сети', !!left);
const pet2 = await enter('Петрова Е.Н.', 2);
const back = await until(async () => { const p = await person(org, pet2); return p.online && p.seat; });
check(24, 'Возврат на прежнее место', 'Петрова снова входит по коду', 'место 5 (выбранное ею)', `место: ${back}`, back === 5);
all[2] = pet2;
const reconnected = await until(async () => {
  const s = await org.page.evaluate(() => window.__room.voice.stats());
  const p = s.find((x) => x.id === pet2.id);
  return p && p.state === 'connected';
}, 20000);
check(25, 'Голосовая связь после переподключения', 'Петрова вернулась', 'соединение с ней восстановлено',
  reconnected ? 'connected' : 'нет соединения', !!reconnected);

// ---------------------------------------------------------------- 9. завершение и протокол
await sleep(2000);
await org.page.click('#end');
const draft = await until(async () => (await st(org)).protocol);
check(26, 'Формирование протокола', 'организатор завершает совещание', 'черновик протокола без ошибок у всех участников',
  draft ? `статус ${draft.status}, ошибок ${draft.errors}` : 'нет протокола', draft && draft.status === 'DRAFT' && draft.errors === 0);
const afterEnd = await api('POST', `live/action?token=${tokenOf(iva)}`, { type: 'RAISE' });
check(27, 'Действия после завершения', 'участник поднимает руку после END', 'событие пропущено',
  afterEnd.body.log.join(' '), afterEnd.body.log.join(' ').includes('встреча уже завершена'));
const secApprove = await api('POST', `live/action?token=${tokenOf(sec)}`, { type: 'APPROVE' });
check(28, 'Утверждение протокола', 'секретарь пытается утвердить', 'отказ: только организатор', secApprove.body.log.join(' '),
  secApprove.body.log.join(' ').includes('только организатор'));
await org.page.click('#approve');
const approved = await until(async () => { const p = (await st(pet2)).protocol; return p && p.status === 'APPROVED'; });
await org.page.screenshot({ path: path.join(OUT, '05_protocol_approved.png') });
check(29, 'Утверждение протокола', 'организатор нажимает «Утвердить»', 'статус «утверждён» у всех', approved ? 'APPROVED' : '-', !!approved);

const meetingId = (await st(org)).meeting.id;
const protocol = (await api('GET', `meetings/${meetingId}/protocol`)).body;
fs.writeFileSync(path.join(OUT, 'protocol.txt'), protocol);
fs.writeFileSync(path.join(OUT, 'journal.txt'), (await api('GET', `meetings/${meetingId}/journal`)).body);
fs.writeFileSync(path.join(OUT, 'history_petrova.txt'), (await api('GET', `meetings/${meetingId}/history/${pet.id}`)).body);
check(30, 'Протокол из базы данных', 'запрос протокола после завершения', 'текст протокола со статусом «утверждён»',
  protocol.split('\n').find((l) => l.startsWith('Статус')), protocol.includes('Статус: утверждён'));

const [download] = await Promise.all([org.page.waitForEvent('download'), org.page.click('#saveProtocol')]);
const saved = fs.readFileSync(await download.path(), 'utf-8');
check(31, 'Сохранение протокола', 'организатор нажимает «Сохранить файл»', 'текстовый файл с тем же протоколом, что в базе',
  download.suggestedFilename(), saved === protocol && /^Протокол .*\.txt$/.test(download.suggestedFilename()));

fs.writeFileSync(path.join(OUT, 'results.json'), JSON.stringify({ meetingId, code, results }, null, 2));
const failed = results.filter((r) => !r.ok).length;
console.log(`\nИтого проверок: ${results.length}, успешно: ${results.length - failed}, с ошибками: ${failed}`);
await Promise.all(browser.contexts().map((c) => c.close()));   // видео дописывается при закрытии контекста
await browser.close();
process.exit(failed ? 1 : 0);
