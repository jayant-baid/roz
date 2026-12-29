// Pure rules: no screen, no storage. A "day" runs 4:00 AM to 3:59 AM, like Taskra.
(function (root) {
  const RESET_HOUR = 4, COMEBACK_GAP = 3;
  const pad = n => String(n).padStart(2, '0');
  const fmt = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
  const parse = k => { const [y, m, d] = k.split('-').map(Number); return new Date(y, m - 1, d, 12); };
  const addDays = (k, n) => { const d = parse(k); d.setDate(d.getDate() + n); return fmt(d); };
  const diff = (a, b) => Math.round((parse(b) - parse(a)) / 864e5);
  const dayKey = (now = new Date()) => { const d = fmt(now); return now.getHours() < RESET_HOUR ? addDays(d, -1) : d; };
  // Today and yesterday can be edited. Everything older is locked.
  const editable = (k, today) => k === today || k === addDays(today, -1);
  const uid = () => Math.random().toString(36).slice(2, 10);

  const target = it => it.type === 'check' ? 1 : Math.max(1, it.target || 1);
  const rec = (day, id) => (day && day.done[id]) || { n: 0 };
  const isDone = (day, it) => { const r = rec(day, it.id); return !!r.tiny || r.n >= target(it); };
  const frac = (day, it) => { const r = rec(day, it.id), f = Math.min(1, r.n / target(it)); return r.tiny ? Math.max(.5, f) : f; };
  const showedUp = day => !!day && (!!day.aff || day.items.some(it => isDone(day, it)));
  const doneKeys = (s, id) => Object.keys(s.days).filter(k => s.days[k].items.some(it => it.id === id && isDone(s.days[k], it)));

  function scheduled(s, t, k) {
    if (k < t.start || (t.end && k >= t.end)) return false;
    if (t.once) { const d = doneKeys(s, t.id); return !d.length || d.includes(k); }
    return !t.days || !t.days.length || t.days.includes(parse(k).getDay());
  }
  // A rotating task moves on only after it is done, so a missed day never skips a topic.
  function topic(s, t, k) {
    if (!t.topics || !t.topics.length) return null;
    const i = doneKeys(s, t.id).filter(x => x < k).length + (t.shift || 0);
    return { now: t.topics[i % t.topics.length], next: t.topics[(i + 1) % t.topics.length] };
  }
  // After the topics are edited, stay on the same topic. Without this the count above points somewhere else.
  function keepTopic(s, t, topics, k) {
    const was = topic(s, t, k), n = topics.length;
    if (!n) return 0;
    const old = was ? t.topics.indexOf(was.now) : 0, at = was && topics.includes(was.now) ? topics.indexOf(was.now) : Math.min(old, n - 1);
    return (((at - doneKeys(s, t.id).filter(x => x < k).length) % n) + n) % n;
  }
  // Remembers when a task was finished today, for quiet times that open early.
  function mark(day, it, now) {
    if (isDone(day, it)) { day.at = day.at || {}; day.at[it.id] = day.at[it.id] || now; } else if (day.at) delete day.at[it.id];
  }
  function snapshot(s, k) {
    return s.tasks.filter(t => scheduled(s, t, k)).map(t => {
      const tp = topic(s, t, k);
      return { id: t.id, name: tp ? tp.now : t.name, group: tp ? t.name : '', next: tp ? tp.next : '', color: t.color, icon: t.icon, type: t.type, target: t.target, unit: t.unit, tiny: t.tiny, once: !!t.once };
    });
  }
  // Today's list always follows the current tasks, but keeps what is already done today.
  // Yesterday's is made once, then kept as it was.
  function sync(s, today) {
    const y = addDays(today, -1);
    if (!s.days[y] && y >= s.created) s.days[y] = { items: snapshot(s, y), done: {} };
    if (!s.days[today]) s.days[today] = { items: [], done: {} };
    const d = s.days[today], now = snapshot(s, today);
    d.items = now.concat(d.items.filter(o => !now.some(n => n.id === o.id) && isDone(d, o)));
  }
  // The three that make a good day: the first three tasks that aren't counters or marked extra.
  function core(s, items) {
    const t = new Map(s.tasks.map(x => [x.id, x]));
    return items.filter(it => { const x = t.get(it.id); return x && (x.extra === undefined ? it.type !== 'count' : !x.extra); }).slice(0, 3).map(it => it.id);
  }
  // Yesterday was on the list but nothing got done, and nothing is done yet today.
  const missedYesterday = (s, today) => { const y = s.days[addDays(today, -1)]; return !!y && y.items.length > 0 && !showedUp(y) && !showedUp(s.days[today]); };
  // Begin counting on day k. Empty days before it are dropped, so a break never shows up as missed days.
  function startOn(s, k) {
    for (const d of Object.keys(s.days)) if (d < k && !showedUp(s.days[d])) delete s.days[d];
    s.created = k;
    s.tasks.forEach(t => { if (!t.end) t.start = k; });
  }
  const shownKeys = s => Object.keys(s.days).filter(k => showedUp(s.days[k])).sort();
  function gap(s, today) {
    const last = shownKeys(s).filter(k => k < today).pop();
    return last ? diff(last, today) - 1 : 0;
  }
  const needsComeback = (s, today) => s.created <= today && gap(s, today) >= COMEBACK_GAP && !showedUp(s.days[today]) && !(s.days[today] && s.days[today].back);
  function stats(s, today) {
    const keys = shownKeys(s), win = Math.max(1, Math.min(30, diff(s.created, today) + 1)), from = addDays(today, -win + 1);
    let comebacks = 0;
    keys.forEach((k, i) => { if (i && diff(keys[i - 1], k) - 1 >= COMEBACK_GAP) comebacks++; });
    return { win, recent: keys.filter(k => k >= from && k <= today).length, total: keys.length, comebacks, minutes: Object.values(s.days).reduce((a, d) => a + Object.values(d.focus || {}).reduce((x, y) => x + y, 0), 0) };
  }
  function habit(s, t, today) {
    const from = addDays(today, -29); let of = 0;
    for (let k = t.start > from ? t.start : from; k <= today; k = addDays(k, 1)) if (!t.days || !t.days.length || t.days.includes(parse(k).getDay())) of++;
    const d = doneKeys(s, t.id);
    return { of, hit: d.filter(k => k >= from && k <= today).length, total: d.length };
  }
  // Timer minutes in the seven days ending on day k, in all and for each task, and the day with the most.
  function week(s, k) {
    const by = {}; let total = 0, best = '', most = 0;
    for (let i = 6; i >= 0; i--) {
      const d = addDays(k, -i); let n = 0;
      for (const [id, m] of Object.entries((s.days[d] && s.days[d].focus) || {})) { by[id] = (by[id] || 0) + m; n += m; }
      total += n; if (n > most) { most = n; best = d; }
    }
    return { by, total, best };
  }
  // Everything written under "What went well", newest first.
  const wells = s => Object.keys(s.days).filter(k => s.days[k].well).sort().reverse().map(k => ({ day: k, text: s.days[k].well }));
  // Strength, 0 to 100, like Loop: each day done lifts it, each miss lowers it a little. It never drops to zero at once.
  function score(s, t, today) {
    const hits = new Set(doneKeys(s, t.id)), keep = Math.pow(.5, 1 / 13); let v = 0;
    for (let k = t.start; k <= today; k = addDays(k, 1)) {
      if ((t.days && t.days.length && !t.days.includes(parse(k).getDay())) || (k === today && !hits.has(k))) continue;
      v = v * keep + (hits.has(k) ? 1 - keep : 0);
    }
    return Math.round(v * 100);
  }
  function fresh(today) {
    const T = (name, color, x) => Object.assign({ id: uid(), name, color, type: 'check', target: 1, unit: '', days: [], tiny: '', topics: [], once: false, start: today }, x);
    return {
      v: 1, created: today, days: {}, focus: null, block: null, blockOn: true,
      tasks: [
        T('Gym', 0, { icon: 'barbell', tiny: '10 pushups at home' }),
        T('Drink water', 1, { icon: 'drop', type: 'count', target: 8, unit: 'glasses', tiny: 'One full glass, right now' }),
        T('DSA', 2, { icon: 'code', type: 'time', target: 30, tiny: 'Read one problem' }),
        T('YouTube', 3, { icon: 'youtube-logo', type: 'time', target: 60, tiny: 'Write one video idea' }),
        T('Learn a skill', 4, { icon: 'graduation-cap', type: 'time', target: 30, tiny: 'Watch 2 minutes of a lesson', topics: ['Web development', 'Certification', 'Communication'] })
      ],
      affirmations: ['I show up every day, even when it is small.', 'I create before I scroll.', 'My body gets stronger every time I train.', 'I solve hard problems one step at a time.', 'I speak clearly, and people listen.', 'When I fall off, I come back. Today.'],
      settings: { morning: { on: false, time: '07:30' }, evening: { on: false, time: '20:30' } }
    };
  }
  // Accepts only a well-formed backup; returns null otherwise.
  function valid(o) {
    const key = k => /^\d{4}-\d\d-\d\d$/.test(k), obj = x => x && typeof x === 'object' && !Array.isArray(x), num = x => x === undefined || Number.isFinite(x);
    const item = t => obj(t) && typeof t.id === 'string' && typeof t.name === 'string' && num(t.color) && num(t.target) && num(t.aim) && num(t.shift) && (t.at === undefined || /^\d\d:\d\d$/.test(t.at)) && ['check', 'count', 'time'].includes(t.type);
    const time = r => obj(r) && typeof r.on === 'boolean' && /^\d\d:\d\d$/.test(r.time);
    if (!obj(o) || o.v !== 1 || !key(o.created) || !obj(o.days) || !Array.isArray(o.tasks) || !Array.isArray(o.affirmations)) return null;
    if (!o.tasks.every(t => item(t) && key(t.start)) || !o.affirmations.every(a => typeof a === 'string')) return null;
    if (!Object.entries(o.days).every(([k, d]) => key(k) && obj(d) && Array.isArray(d.items) && d.items.every(item) && obj(d.done) && Object.values(d.done).every(r => obj(r) && Number.isFinite(r.n)))) return null;
    if (o.block != null && !(Array.isArray(o.block) && o.block.every(p => typeof p === 'string'))) return null;
    const quiet = a => Array.isArray(a) && a.length === 2 && a.every(q => obj(q) && typeof q.on === 'boolean' && [q.from, q.to].every(x => /^\d\d:\d\d$/.test(x)) && (q.unlock == null || typeof q.unlock === 'string'));
    if ((o.quiet != null && !quiet(o.quiet)) || (o.quietNext != null && !(obj(o.quietNext) && key(o.quietNext.day) && quiet(o.quietNext.q)))) return null;
    if (o.notes != null && !(Array.isArray(o.notes) && o.notes.every(n => obj(n) && typeof n.id === 'string' && typeof n.text === 'string'))) return null;
    return obj(o.settings) && time(o.settings.morning) && time(o.settings.evening) ? o : null;
  }
  // Saved form. Most days share the same task list, so each list is written once and a finished day becomes
  // a few numbers: [list, [done per task], affirmations said, focus minutes, what went well]. Today and yesterday stay in full,
  // because the widget and reminders read them.
  function pack(s, today) {
    const lists = [], seen = new Map(), log = {}, days = {}, y = addDays(today, -1);
    for (const k of Object.keys(s.days)) {
      const d = s.days[k];
      if (k >= y) { days[k] = d; continue; }
      const key = JSON.stringify(d.items);
      if (!seen.has(key)) { seen.set(key, lists.length); lists.push(d.items); }
      const e = [seen.get(key), d.items.map(it => { const r = rec(d, it.id); return r.n * 2 + (r.tiny ? 1 : 0); }), d.aff ? 1 : 0, d.focus || 0, d.well || 0];
      while (e.length > 1 && (e[e.length - 1] === 0 || (Array.isArray(e[e.length - 1]) && e[e.length - 1].every(v => !v)))) e.pop();
      log[k] = e;
    }
    return Object.assign({}, s, { days, lists, log, last: shownKeys(s).pop() || '', big: core(s, (s.days[today] || { items: [] }).items) });
  }
  function unpack(o) {
    if (!o || typeof o !== 'object' || !o.log) return o;
    const s = Object.assign({}, o, { days: {} }); delete s.lists; delete s.log; delete s.last; delete s.big;
    for (const [k, e] of Object.entries(o.log)) {
      const items = Array.isArray(e) && Array.isArray(o.lists) ? o.lists[e[0]] : null;
      if (!items) return null;
      const d = { items, done: {} };
      items.forEach((it, i) => { const v = (e[1] || [])[i] || 0; if (v) d.done[it.id] = v % 2 ? { n: (v - 1) / 2, tiny: true } : { n: v / 2 }; });
      if (e[2]) d.aff = true;
      if (e[3]) d.focus = e[3];
      if (e[4]) d.well = e[4];
      s.days[k] = d;
    }
    Object.assign(s.days, o.days);
    return s;
  }
  const load = o => { try { return valid(unpack(o)); } catch (e) { return null; } };
  const api = { fmt, parse, addDays, diff, dayKey, editable, uid, target, rec, isDone, frac, showedUp, doneKeys, scheduled, topic, keepTopic, mark, sync, gap, needsComeback, stats, habit, week, wells, score, fresh, valid, pack, unpack, load, core, missedYesterday, startOn };
  if (typeof module !== 'undefined') module.exports = api; else root.E = api;
})(this);
