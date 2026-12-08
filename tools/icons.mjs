// Builds assets/icons.js from Phosphor Icons (MIT). Run: node tools/icons.mjs
import fs from 'node:fs';
const base = 'https://cdn.jsdelivr.net/npm/@phosphor-icons/core@2.1.1/assets/';
const habit = 'barbell drop code youtube-logo graduation-cap book-open person-simple-run moon sun heart brain microphone pencil-simple laptop music-note camera wallet leaf bed coffee chat-circle target'.split(' ');
const bold = 'check plus play pause stop caret-left caret-right lock-simple trash dots-three arrow-up arrow-down x minus gear-six bell download-simple upload-simple battery-low pencil-simple arrow-counter-clockwise'.split(' ');
const nav = 'check-circle quotes timer chart-bar'.split(' ');
const out = {};
const get = async (weight, n, key) => {
  const r = await fetch(`${base}${weight}/${n}${weight === 'regular' ? '' : '-' + weight}.svg`);
  if (!r.ok) throw Error(`${r.status} ${n}`);
  const d = [...(await r.text()).matchAll(/ d="([^"]+)"/g)].map(m => m[1]);
  if (!d.length || d.some(x => !/^[\dMmLlHhVvCcSsQqTtAaZz.,\s-]+$/.test(x))) throw Error('unexpected svg ' + n);
  out[key] = d.join(' ');
};
await Promise.all([...habit.map(n => get('fill', n, 'h:' + n)), ...bold.map(n => get('bold', n, n)), ...nav.flatMap(n => [get('regular', n, 'n:' + n), get('fill', n, 'f:' + n)]), get('fill', 'play', 'f:play')]);
fs.writeFileSync('D:/Android/roz/app/src/main/assets/icons.js', '// Phosphor Icons, MIT licence, phosphoricons.com\nwindow.ICONS=' + JSON.stringify(out, Object.keys(out).sort(), 0) + ';\nwindow.HABIT_ICONS=' + JSON.stringify(habit) + ';\n');
console.log(Object.keys(out).length, 'icons');
