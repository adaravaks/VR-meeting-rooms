// Главная страница: вход по коду, создание совещания, список совещаний и протоколов.
import { api, el, AVATARS } from './api.js';

const $ = (id) => document.getElementById(id);
let users = [];
let avatar = 0;
let found = null;

function message(box, text, error = false) {
  $(box).replaceChildren(el('div', { class: 'msg' + (error ? ' err' : '') }, text));
}

// ---------------------------------------------------------------- вход по коду
async function findMeeting() {
  try {
    found = await api('GET', 'code/' + encodeURIComponent($('code').value.trim().toUpperCase()));
    $('meetingTitle').textContent = `«${found.topic}», ${found.date} ${found.start}–${found.end} (${found.statusTitle})`;
    $('who').replaceChildren(...found.participants.map((p) => el('option', { value: p.userId }, `${p.name} — ${p.roleTitle}`)));
    $('joinForm').hidden = false;
    $('joinMsg').replaceChildren();
  } catch (e) {
    $('joinForm').hidden = true;
    message('joinMsg', e.message, true);
  }
}

async function enter() {
  try {
    const { token } = await api('POST', `code/${found.inviteCode}/join`, { userId: Number($('who').value) });
    location.href = `room.html#token=${token}&avatar=${avatar}`;
  } catch (e) {
    message('joinMsg', e.message, true);
  }
}

function swatches() {
  $('swatches').replaceChildren(...AVATARS.map((a, i) => el('button', {
    class: 'swatch' + (i === avatar ? ' sel' : ''), title: a.name, 'aria-label': a.name,
    style: `background:#${a.color.toString(16).padStart(6, '0')}`,
    onclick: () => { avatar = i; swatches(); },
  })));
}

// ---------------------------------------------------------------- создание совещания
function renderPeople() {
  $('people').replaceChildren(...users.map((u) => el('tr', {},
    el('td', {}, el('label', { style: 'margin:0;color:inherit' },
      el('input', { type: 'checkbox', 'data-user': u.id, style: 'width:auto;margin-right:6px' }), u.fullName)),
    el('td', { style: 'width:160px' }, el('select', { 'data-role': u.id },
      el('option', { value: 'PARTICIPANT' }, 'участник'),
      el('option', { value: 'SECRETARY' }, 'секретарь'),
      el('option', { value: 'ORGANIZER' }, 'организатор'))))));
  document.querySelectorAll('#agenda select').forEach(fillSpeakers);
}

function fillSpeakers(select) {
  const value = select.value;
  select.replaceChildren(el('option', { value: '0' }, '— докладчик —'),
    ...users.map((u) => el('option', { value: u.id }, u.fullName)));
  select.value = value || '0';
}

function addItem() {
  const speaker = el('select', {});
  fillSpeakers(speaker);
  $('agenda').append(el('div', { class: 'row', style: 'margin-bottom:6px' },
    el('input', { placeholder: 'Формулировка пункта', maxlength: 200 }), speaker,
    el('button', { class: 'fit secondary', title: 'Удалить пункт', onclick: (e) => e.target.parentElement.remove() }, '×')));
}

async function addUser() {
  try {
    await api('POST', 'users', { fullName: $('newName').value, email: $('newEmail').value });
    users = await api('GET', 'users');
    $('newName').value = $('newEmail').value = '';
    renderPeople();
  } catch (e) {
    message('createMsg', e.message, true);
  }
}

async function createMeeting() {
  const participants = [...document.querySelectorAll('#people input[type=checkbox]:checked')].map((c) => ({
    userId: Number(c.dataset.user), role: document.querySelector(`[data-role="${c.dataset.user}"]`).value,
  }));
  const agenda = [...$('agenda').children].map((row) => ({
    title: row.querySelector('input').value, speakerUserId: Number(row.querySelector('select').value),
  }));
  try {
    const res = await api('POST', 'meetings', {
      topic: $('topic').value, date: $('date').value, start: $('tStart').value, end: $('tEnd').value, participants, agenda,
    });
    $('createMsg').replaceChildren(el('div', { class: 'msg' }, 'Совещание создано. Код приглашения: ',
      el('span', { class: 'code' }, res.inviteCode),
      el('div', { class: 'muted' }, 'Передайте код участникам; войти можно в поле слева.')));
    $('code').value = res.inviteCode;
    loadList();
  } catch (e) {
    message('createMsg', e.message, true);
  }
}

// ---------------------------------------------------------------- список совещаний
async function show(path) {
  try {
    $('doc').textContent = await api('GET', path);
  } catch (e) {
    $('doc').textContent = e.message;
  }
  $('doc').hidden = false;
}

async function loadList() {
  const list = await api('GET', 'meetings');
  $('list').replaceChildren(...list.map((m) => el('tr', {},
    el('td', {}, m.topic), el('td', {}, m.date), el('td', {}, el('code', {}, m.inviteCode || '')),
    el('td', {}, el('span', { class: 'status ' + m.status }, m.statusTitle)),
    el('td', {}, m.status === 'ENDED'
      ? [el('button', { class: 'secondary', onclick: () => show(`meetings/${m.id}/protocol`) }, 'Протокол'), ' ',
         el('button', { class: 'secondary', onclick: () => show(`meetings/${m.id}/journal`) }, 'Журнал')]
      : el('button', { class: 'secondary', onclick: () => { $('code').value = m.inviteCode; findMeeting(); scrollTo(0, 0); } }, 'Войти')))));
}

$('find').onclick = findMeeting;
$('code').onkeydown = (e) => { if (e.key === 'Enter') findMeeting(); };
$('enter').onclick = enter;
$('addItem').onclick = addItem;
$('addUser').onclick = addUser;
$('createBtn').onclick = createMeeting;
{ const d = new Date(); $('date').value = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`; }
swatches();
users = await api('GET', 'users');
renderPeople();
addItem();
loadList();
