const t = require('node:test'), a = require('node:assert'), E = require('../app/src/main/assets/engine.js');
const at = (...x) => new Date(...x);
t('day changes at 4 AM', () => {
  a.equal(E.dayKey(at(2026, 11, 9, 3, 59)), '2026-12-08'); a.equal(E.dayKey(at(2026, 11, 9, 4, 0)), '2026-12-09'); a.equal(E.dayKey(at(2027, 0, 1, 1)), '2026-12-31');
});
t('only today and yesterday are editable', () => {
  a.ok(E.editable('2026-12-08', '2026-12-08')); a.ok(E.editable('2026-12-07', '2026-12-08')); a.ok(!E.editable('2026-12-06', '2026-12-08')); a.ok(!E.editable('2026-12-09', '2026-12-08'));
});
t('next day starts unticked, old day is kept even after edits', () => {
  const s = E.fresh('2026-12-01'); E.sync(s, '2026-12-01'); const g = s.tasks[0]; s.days['2026-12-01'].done[g.id] = { n: 1 };
  g.name = 'Run'; E.sync(s, '2026-12-02');
  a.equal(s.days['2026-12-01'].items[0].name, 'Gym'); a.ok(E.isDone(s.days['2026-12-01'], s.days['2026-12-01'].items[0]));
  a.equal(s.days['2026-12-02'].items[0].name, 'Run'); a.ok(!E.isDone(s.days['2026-12-02'], s.days['2026-12-02'].items[0]));
});
t('yesterday exists even if the app was not opened', () => { const s = E.fresh('2026-12-01'); E.sync(s, '2026-12-01'); E.sync(s, '2026-12-05'); a.equal(s.days['2026-12-04'].items.length, 5); a.ok(!s.days['2026-12-03']); });
t('topic moves on only when done', () => {
  const s = E.fresh('2026-12-01'), k = s.tasks[4]; E.sync(s, '2026-12-01'); E.sync(s, '2026-12-02'); a.equal(E.topic(s, k, '2026-12-02').now, 'Web development');
  s.days['2026-12-02'].done[k.id] = { n: 30 }; a.equal(E.topic(s, k, '2026-12-02').now, 'Web development'); a.equal(E.topic(s, k, '2026-12-03').now, 'Certification');
});
t('one-time task carries over until done', () => {
  const s = E.fresh('2026-12-01'); const o = { id: 'o', name: 'x', type: 'check', color: 0, once: true, start: '2026-12-01' }; s.tasks.push(o);
  E.sync(s, '2026-12-01'); E.sync(s, '2026-12-02'); a.ok(s.days['2026-12-02'].items.some(i => i.id === 'o')); s.days['2026-12-02'].done.o = { n: 1 }; E.sync(s, '2026-12-03'); a.ok(!s.days['2026-12-03'].items.some(i => i.id === 'o')); a.ok(E.scheduled(s, o, '2026-12-02'));
});
t('tiny version counts; partial water does not', () => {
  const s = E.fresh('2026-12-01'); E.sync(s, '2026-12-01'); const d = s.days['2026-12-01'], w = d.items[1]; d.done[w.id] = { n: 3 }; a.ok(!E.showedUp(d)); a.equal(E.frac(d, w), 3 / 8); d.done[w.id] = { n: 1, tiny: true }; a.ok(E.showedUp(d)); a.equal(E.frac(d, w), .5);
});
t('comeback after 3 missed days, not 2; counted; total never resets', () => {
  const s = E.fresh('2026-12-01'); E.sync(s, '2026-12-01'); a.ok(!E.needsComeback(s, '2026-12-20')); s.days['2026-12-01'].aff = true;
  a.ok(!E.needsComeback(s, '2026-12-04')); a.ok(E.needsComeback(s, '2026-12-05')); E.sync(s, '2026-12-05'); s.days['2026-12-05'].aff = true; const x = E.stats(s, '2026-12-05'); a.deepEqual([x.total, x.comebacks, x.win, x.recent], [2, 1, 5, 2]);
});
t('weekday schedule and removed tasks', () => { const s = E.fresh('2026-12-01'), g = s.tasks[0]; g.days = [1]; a.ok(E.scheduled(s, g, '2026-12-07')); a.ok(!E.scheduled(s, g, '2026-12-08')); g.days = []; g.end = '2026-12-08'; a.ok(!E.scheduled(s, g, '2026-12-08')); });
t('backup check', () => { const s = E.fresh('2026-12-01'); E.sync(s, '2026-12-01'); a.ok(E.valid(JSON.parse(JSON.stringify(s)))); a.equal(E.valid({ v: 1 }), null); a.equal(E.valid(null), null); s.tasks[0].color = 'x"'; a.equal(E.valid(s), null); });
t('strength falls gently after a miss', () => {
  const s = E.fresh('2026-10-01'), g = s.tasks[0]; let k = '2026-10-01';
  for (let i = 0; i < 40; i++, k = E.addDays(k, 1)) { E.sync(s, k); s.days[k].done[g.id] = { n: 1 }; }
  const last = E.addDays(k, -1), high = E.score(s, g, last); a.ok(high > 80); const after = E.score(s, g, E.addDays(last, 3)); a.ok(after < high && after > 70);
});
t('saved form is small and loses nothing', () => {
  const zlib = require('node:zlib'), s = E.fresh('2024-12-09'); let k = '2024-12-09';
  for (let i = 0; i < 731; i++, k = E.addDays(k, 1)) { E.sync(s, k); const d = s.days[k]; d.items.forEach((it, x) => { const r = (i * 31 + x * 17) % 10; if (r < 5) d.done[it.id] = { n: it.target || 1 }; else if (r === 5) d.done[it.id] = { n: 0, tiny: true }; else if (r === 6 && it.type === 'count') d.done[it.id] = { n: 3 }; }); if (i % 2) d.aff = true; if (i % 5 === 0) d.well = 'Solved problem ' + i; if (i % 3) d.focus = { free: 25 }; }
  const today = E.addDays(k, -1), full = JSON.stringify(s), small = JSON.stringify(E.pack(s, today)), back = E.load(JSON.parse(small));
  a.deepEqual(back, JSON.parse(full)); a.deepEqual(E.load(JSON.parse(full)), JSON.parse(full)); a.equal(E.stats(back, today).total, E.stats(s, today).total);
  const gz = zlib.gzipSync(small).length; console.log('2 years: before', full.length, 'packed', small.length, 'on disk', gz); a.ok(gz < 40000);
  a.equal(E.load({ v: 1, log: { '2026-01-01': [5] }, lists: [] }), null);
});
t('main three and the day after a miss', () => {
  const s = E.fresh('2026-01-01'); E.sync(s, '2026-01-01'); E.sync(s, '2026-01-02');
  const names = () => E.core(s, s.days['2026-01-02'].items).map(id => s.tasks.find(x => x.id === id).name);
  a.deepEqual(names(), ['Gym', 'DSA', 'YouTube']); s.tasks[2].extra = true; a.deepEqual(names(), ['Gym', 'YouTube', 'Learn a skill']);
  a.ok(E.missedYesterday(s, '2026-01-02')); s.days['2026-01-02'].done[s.tasks[0].id] = { n: 1 }; a.ok(!E.missedYesterday(s, '2026-01-02'));
  a.ok(!E.missedYesterday(E.fresh('2026-01-02'), '2026-01-02')); a.equal(E.load(JSON.parse(JSON.stringify(E.pack(s, '2026-01-02')))).big, undefined);
  s.quiet = [{ on: true, from: 'x', to: '09:00' }]; a.equal(E.valid(s), null);
});
t('a task done today survives being removed or moved to another day', () => {
  for (const change of [g => { g.end = '2026-12-01'; }, g => { g.days = [0]; }]) {
    const s = E.fresh('2026-12-01'), g = s.tasks[0]; E.sync(s, '2026-12-01'); s.days['2026-12-01'].done[g.id] = { n: 1 }; change(g); E.sync(s, '2026-12-01');
    a.equal(E.doneKeys(s, g.id).length, 1); a.equal(s.days['2026-12-01'].items.length, 5); E.sync(s, '2026-12-02'); a.equal(s.days['2026-12-02'].items.length, 4);
    delete s.days['2026-12-01'].done[g.id]; E.sync(s, '2026-12-01'); a.equal(s.days['2026-12-01'].items.length, 4);
  }
});
t('a week of focus and what went well', () => {
  const s = E.fresh('2026-12-01'); s.days = { '2026-12-07': { items: [], done: {}, focus: { a: 30 }, well: 'one' }, '2026-12-08': { items: [], done: {}, focus: { a: 10, b: 45 } }, '2026-12-14': { items: [], done: {}, focus: { b: 5 }, well: 'two' } };
  a.deepEqual(E.week(s, '2026-12-14'), { by: { a: 10, b: 50 }, total: 60, best: '2026-12-08' }); a.deepEqual(E.week(s, '2026-12-07').total, 30); a.deepEqual(E.week(s, '2026-11-01'), { by: {}, total: 0, best: '' });
  a.deepEqual(E.wells(s).map(x => x.text), ['two', 'one']);
});
t('editing topics stays on the same one', () => {
  const s = E.fresh('2026-12-01'), l = s.tasks[4]; let k = '2026-12-01';
  for (let i = 0; i < 4; i++, k = E.addDays(k, 1)) { E.sync(s, k); s.days[k].done[l.id] = { n: 30 }; }
  const to = x => { l.shift = E.keepTopic(s, l, x, k); l.topics = x; return (E.topic(s, l, k) || {}).now; };
  a.equal(E.topic(s, l, k).now, 'Certification'); a.equal(to([...l.topics, 'Photography']), 'Certification'); a.equal(to(['Photography', 'Certification', 'Web development']), 'Certification');
  a.equal(E.topic(s, l, k).next, 'Web development'); a.equal(to(['Photography', 'Drawing', 'Music']), 'Drawing'); a.equal(to([]), undefined); a.equal(to(['One', 'Two']), 'One');
  l.at = '25x'; a.equal(E.valid(s), null); l.at = '19:00'; a.ok(E.valid(s));
});
t('a later start date counts nothing before it', () => {
  const s = E.fresh('2026-12-08'); for (const k of ['2026-12-08', '2026-12-09']) E.sync(s, k);
  E.startOn(s, '2026-12-14'); E.sync(s, '2026-12-09');
  a.equal(s.days['2026-12-08'], undefined); a.deepEqual(s.days['2026-12-09'].items, []); a.equal(E.stats(s, '2026-12-09').win, 1); a.equal(E.score(s, s.tasks[0], '2026-12-09'), 0);
  for (const k of ['2026-12-10', '2026-12-11', '2026-12-12', '2026-12-13', '2026-12-14']) E.sync(s, k);
  a.equal(s.days['2026-12-14'].items.length, 5); a.ok(!E.missedYesterday(s, '2026-12-14')); a.ok(!E.needsComeback(s, '2026-12-14')); a.equal(E.habit(s, s.tasks[0], '2026-12-14').of, 1);
  a.ok(E.load(JSON.parse(JSON.stringify(E.pack(s, '2026-12-14')))));
  s.quietNext = { day: 'x', q: [] }; a.equal(E.valid(s), null);
});
