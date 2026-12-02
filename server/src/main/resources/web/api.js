// Обращение к API сервера совещаний.
export async function api(method, path, body) {
  const res = await fetch('/api/' + path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body ? JSON.stringify(body) : undefined,
  });
  if (res.status === 204) return null;
  const type = res.headers.get('Content-Type') || '';
  const data = type.includes('application/json') ? await res.json() : await res.text();
  if (!res.ok) throw new Error(data && data.error ? data.error : 'ошибка ' + res.status);
  return data;
}

export const AVATARS = [
  { name: 'Синий', color: 0x3d6fd1 }, { name: 'Зелёный', color: 0x2e9e62 },
  { name: 'Оранжевый', color: 0xe07b24 }, { name: 'Фиолетовый', color: 0x8a4fc4 },
  { name: 'Бирюзовый', color: 0x1f9fa8 }, { name: 'Красный', color: 0xc8443d },
];

export function el(tag, attrs = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (v !== undefined && v !== null) e.setAttribute(k, v);
  }
  for (const c of children.flat()) {
    if (c !== null && c !== undefined) e.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return e;
}
