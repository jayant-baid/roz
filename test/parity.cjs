// Used by RulesTest.kt. "make" prints random saved states with something to do to each; "check" reads what Rules.kt
// made of them and compares it with what the app itself would have saved.
const a = require('node:assert'), fs = require('node:fs'), E = require('../app/src/main/assets/engine.js');
let seed = 7; const rnd = n => { seed = (seed * 1103515245 + 12345) % 2147483648; return Math.floor(seed / 65536) % n; };
const copy = o => JSON.parse(JSON.stringify(o));
const aim = (s, id) => { const t = s.tasks.find(x => x.id === id); return t && t.type === 'time' && t.aim > t.target ? t.aim : 0; };

// The same steps as tap(), fStart() and fEnd() in app.js.
let clock = 5e11;
function set(d, id, n, tiny) { if (n <= 0 && !tiny) delete d.done[id]; else d.done[id] = tiny ? { n, tiny: true } : { n }; E.mark(d, d.items.find(i => i.id === id), clock); }
function tap(s, k, id) {
  const d = s.days[k], it = d.items.find(i => i.id === id); if (!it) return;
  const r = E.rec(d, id), g = E.target(it);
  if (d.low && it.tiny) { if (r.tiny) set(d, id, r.n); else if (r.n >= g) set(d, id, 0); else set(d, id, r.n, true); }
  else if (it.type === 'count') { if (r.n < g) set(d, id, r.n + 1, r.tiny); }
  else set(d, id, r.n >= g || r.tiny ? 0 : Math.max(g, (it.type === 'time' && d.focus && d.focus[id]) || 0));
}
const minutes = (s, d, it) => { const n = E.rec(d, it.id).n, g = E.target(it), m = aim(s, it.id); return n < g ? g - n : m > n ? Math.min(g, m - n) : 0; };
function start(s, k, id, now) {
  const d = s.days[k], it = d.items.find(i => i.id === id), f = s.focus; if (!it || (f && f.paused == null)) return;
  if (f) { if (f.id === id) { f.end = now + f.paused; f.paused = null; return; } if (!save(s, f, Math.floor((f.min * 6e4 - f.paused) / 6e4))) return; }
  if (it.type !== 'time' || !minutes(s, d, it)) return;
  const min = minutes(s, d, it), block = !!(s.block && s.block.length); if (block) s.blockOn = true;
  s.focus = { id, name: it.name, color: it.color, key: k, min, end: now + min * 6e4, paused: null, block };
}
function finish(s, today, now) {
  const f = s.focus; if (!f) return;
  if (f.paused == null) { if (f.end <= now) save(s, f, f.min); } else if (f.key < today) save(s, f, Math.floor((f.min * 6e4 - f.paused) / 6e4));
}
function save(s, f, min) {
  const d = s.days[f.key]; if (!d) return false;
  s.focus = null; if (min <= 0) return true;
  const it = d.items.find(i => i.id === f.id);
  if (it && it.type === 'time') { const r = E.rec(d, f.id); d.done[f.id] = Object.assign({}, r, { n: r.n + min }); E.mark(d, it, clock); }
  d.focus = d.focus || {}; d.focus[f.id] = (d.focus[f.id] || 0) + min;
  return true;
}

function make() {
  const out = [];
  for (let run = 0; run < 60; run++) {
    let k = E.addDays('2026-01-01', rnd(300)); const s = E.fresh(k), id = (t, i) => { t.id = 't' + run + '_' + i; };
    s.tasks.push({ id: 'x', name: 'Pay a/b "bill"', type: 'check', color: 5, once: true, start: k }, { id: 'y', name: 'Walk', type: 'check', color: 6, icon: 'leaf', days: [rnd(7), rnd(7)], tiny: '', topics: [], start: k });
    s.tasks.forEach(id); s.tasks[3].aim = 120; if (rnd(2)) s.block = ['com.a', 'com.b']; if (rnd(3) === 0) s.tasks[rnd(5)].extra = !!rnd(2);
    if (rnd(6) === 0) E.startOn(s, E.addDays(k, 4));
    for (let i = 0, n = 2 + rnd(25); i < n; i++) {
      E.sync(s, k); const d = s.days[k];
      if (rnd(5) === 0) d.low = true; if (rnd(4) === 0) d.aff = true; if (rnd(4) === 0) d.focus = { [s.tasks[2].id]: 45 };
      for (let j = rnd(9); j > 0; j--) tap(s, k, s.tasks[rnd(s.tasks.length)].id);
      if (rnd(15) === 0) s.tasks[rnd(5)].end = k; if (rnd(15) === 0) s.tasks[0].days = [rnd(7)];
      if (rnd(12) === 0) { const t = s.tasks[4], next = [...t.topics, 'Topic ' + i].slice(rnd(2)); t.shift = E.keepTopic(s, t, next, k); t.topics = next; }
      const saved = copy(E.pack(s, k)), today = E.addDays(k, [0, 0, 1, 1, 2, 9][rnd(6)]), t = s.tasks[rnd(s.tasks.length)].id, now = 1e12; clock = now;
      const op = ['sync', 'tap', 'tap', 'start', 'finish'][rnd(5)];
      if (op === 'finish' || (op === 'start' && rnd(2))) { saved.focus = { id: rnd(4) ? t : 'free', name: 'F', color: 1, key: k, min: 25, end: now - rnd(2) * 1000 + 500, paused: rnd(2) ? null : [9000, 1499000, 600000][rnd(3)], block: false }; }
      const want = E.load(copy(saved)); a.ok(want);
      if (op === 'finish') finish(want, today, now);
      E.sync(want, today);
      if (op === 'tap') tap(want, today, t); if (op === 'start') start(want, today, t, now);
      const p = copy(E.pack(want, today));
      out.push({ saved, today, op, id: t, now, want: copy(want), last: p.last, big: p.big });
      k = E.addDays(k, 1 + (rnd(8) === 0 ? rnd(6) : 0));
    }
  }
  return out;
}
if (process.argv[2] === 'make') process.stdout.write(JSON.stringify(make()));
else {
  const got = JSON.parse(fs.readFileSync(0, 'utf8')), all = make(); a.equal(got.length, all.length);
  all.forEach((c, i) => {
    const g = got[i], back = E.load(copy(g)); a.ok(back, 'app refuses case ' + i);
    delete back.last; delete back.big;
    a.deepStrictEqual(copy(back), c.want, `case ${i} ${c.op}`); a.equal(g.last, c.last, `last, case ${i} ${c.op}`); a.deepEqual(g.big, c.big, `big, case ${i}`);
  });
  const n = {}; all.forEach(c => { n[c.op] = (n[c.op] || 0) + 1; }); console.log('same', JSON.stringify(n));
}
