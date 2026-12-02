// Тестовый «голос» для подменного микрофона Chromium: гармонический сигнал с плавающей
// основной частотой 120–220 Гц и слоговой огибающей 4 Гц. В отличие от ровного тона,
// шумоподавление WebRTC его не гасит, поэтому по нему можно проверять индикатор говорящего.
import fs from 'node:fs';

export function writeVoiceWav(file, seconds = 4, rate = 48000) {
  const n = seconds * rate;
  const data = Buffer.alloc(n * 2);
  let phase = 0;
  for (let i = 0; i < n; i++) {
    const t = i / rate;
    const f0 = 170 + 50 * Math.sin(2 * Math.PI * 0.7 * t);
    phase += 2 * Math.PI * f0 / rate;
    let v = 0;
    for (let h = 1; h <= 8; h++) v += Math.sin(h * phase) / h;
    const env = 0.55 + 0.45 * Math.sin(2 * Math.PI * 4 * t);
    const s = Math.max(-1, Math.min(1, 0.35 * env * v));
    data.writeInt16LE(Math.round(s * 32767), i * 2);
  }
  const header = Buffer.alloc(44);
  header.write('RIFF', 0); header.writeUInt32LE(36 + data.length, 4); header.write('WAVE', 8);
  header.write('fmt ', 12); header.writeUInt32LE(16, 16); header.writeUInt16LE(1, 20); header.writeUInt16LE(1, 22);
  header.writeUInt32LE(rate, 24); header.writeUInt32LE(rate * 2, 28); header.writeUInt16LE(2, 32); header.writeUInt16LE(16, 34);
  header.write('data', 36); header.writeUInt32LE(data.length, 40);
  fs.writeFileSync(file, Buffer.concat([header, data]));
  return file;
}
