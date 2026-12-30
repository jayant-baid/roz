(() => {
'use strict';
const N = window.RozNative || null, $ = q => document.querySelector(q);
const COL = ['#f4623a', '#2f8fef', '#8b6cf0', '#e5484d', '#2ba471', '#d99a1c', '#dd5a9e', '#1aa3a8'];
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const col = i => COL[(Math.abs(Math.trunc(+i)) || 0) % COL.length];
const ic = n => `<svg class="i" viewBox="0 0 256 256" aria-hidden="true"><path d="${ICONS[n] || ICONS['h:target']}"/></svg>`;
const hic = n => ic('h:' + (HABIT_ICONS.includes(n) ? n : 'target'));
const tile = t => `<span class="tile" style="--c:${col(t.color)}">${hic(t.icon)}</span>`;
const fmtD = (k, o) => esc(E.parse(k).toLocaleDateString('en-IN', o));
const ring = (f, w = 7) => `<svg class="rg" viewBox="0 0 100 100" aria-hidden="true"><circle cx="50" cy="50" r="${50 - w / 2}" stroke-width="${w}"/><circle cx="50" cy="50" r="${50 - w / 2}" stroke-width="${w}" pathLength="100" stroke-dasharray="${Math.min(1, f) * 100} 200" ${f <= 0 ? 'style="opacity:0"' : ''}/></svg>`;
const plural = (n, a) => `${n} ${a}${n === 1 ? '' : 's'}`;
const hm = m => m < 60 ? `${m}m` : `${Math.floor(m / 60)}h${m % 60 ? ' ' + m % 60 + 'm' : ''}`;

let today = E.dayKey(), tab = 'today', viewKey = today, page = null, month = today.slice(0, 7), draft = null, picks = [], fMin = 25, fTask = null, apps = null, S;
(() => {
  const raw = N ? N.load() : localStorage.getItem('roz');
  if (raw) {
    try { S = E.load(JSON.parse(raw)); } catch (e) { /* unreadable: kept aside below */ }
    if (!S) { if (N) N.keepBad(); else localStorage.setItem('roz-bad', raw); }
  }
  if (!S) S = E.fresh(today);
})();
const waiting = () => S.created > today;
const save = () => { if (S.quietNext && S.quietNext.day <= today) { S.quiet = S.quietNext.q; delete S.quietNext; } E.sync(S, today); const j = JSON.stringify(E.pack(S, today)); if (!N) localStorage.setItem('roz', j); else if (N.save(j) === false) window.rozReload(); };
const task = id => S.tasks.find(t => t.id === id);
// Still in use: not removed, and not a one-time task that is finished.
const current = t => !t.end && !(t.once && E.doneKeys(S, t.id).length);
const at12 = x => new Date(`2000-01-01T${x}`).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });
const buzz = ms => N && N.buzz(ms);
let tt;
const toast = m => { const t = $('#toast'); t.textContent = m; t.classList.add('on'); clearTimeout(tt); tt = setTimeout(() => t.classList.remove('on'), 2600); };
window.rozToast = toast;

/* ---------- Today ---------- */
const dayFrac = d => d && d.items.length ? d.items.filter(i => E.isDone(d, i)).length / d.items.length : 0;
const aimOf = id => { const t = task(id); return t && t.type === 'time' && t.aim > t.target ? t.aim : 0; };
// Minutes for the next timer: what is left of the base time, then equal blocks up to the daily goal.
const leftMin = (d, it) => { const n = E.rec(d, it.id).n, g = E.target(it), a = aimOf(it.id); return n < g ? g - n : a > n ? Math.min(g, a - n) : 0; };
function sub(d, it) {
  const r = E.rec(d, it.id), g = E.target(it);
  if (r.tiny && r.n < g) return 'Small version done';
  if (d.low && it.tiny && !E.isDone(d, it) && viewKey === today) return it.name;
  const aim = viewKey === today && aimOf(it.id);
  if (aim && r.n >= g) return `${hm(r.n)} done${r.n < aim ? `, goal ${hm(aim)}` : ''}`;
  const tail = aim ? `, goal ${hm(aim)}` : '';
  const t = task(it.id), cue = viewKey === today && !E.isDone(d, it) && t && t.cue;
  if (cue) return it.type === 'check' ? cue : `${cue}, ${r.n ? `${r.n} of ` : ''}${g} ${it.type === 'time' ? 'min' + tail : it.unit || ''}`;
  if (it.type === 'count') return `${r.n} of ${g} ${it.unit || ''}`;
  if (it.type === 'time') return (r.n && r.n < g ? `${r.n} of ${g} min` : `${g} min`) + tail;
  return it.group || (it.once ? 'Just once' : 'Every day');
}
function vToday() {
  const d = S.days[viewKey], live = E.editable(viewKey, today), now = viewKey === today, a = S.affirmations;
  if (now && waiting()) return `<header class="hd"><h1>Today</h1><button class="ib" data-a="add" aria-label="Add task">${ic('plus')}</button><button class="ib" data-a="settings" aria-label="Settings">${ic('gear-six')}</button></header>
  <div class="box"><h2>Roz starts on ${fmtD(S.created, { weekday: 'long', day: 'numeric', month: 'long' })}</h2><p class="dim" style="margin-top:6px">Nothing is counted or blocked until then. Enjoy your break.</p></div>
  <p class="dim sm sec">Your tasks. Hold one to move it.</p>${S.tasks.filter(t => !t.end).map(t => `<div class="it" data-s="${esc(t.id)}"><button class="main" data-a="open" data-id="${esc(t.id)}">${tile(t)}<span class="tx"><b>${esc(t.name)}</b><small>${esc(t.cue || (aimOf(t.id) ? `${t.target} min, goal ${hm(aimOf(t.id))}` : 'Tap to edit'))}</small></span></button></div>`).join('')}
  <button class="link" data-a="lowSee">${ic('battery-low')}<span>See your low energy version</span></button><button class="link" data-a="hard">${ic('h:heart')}<span>Hard moment</span></button>`;
  const strip = Array.from({ length: 7 }, (_, i) => E.addDays(today, i - 6)).map(k => `<button data-a="day" data-k="${k}" aria-pressed="${k === viewKey}" class="${S.days[k] ? '' : 'none'}" aria-label="${fmtD(k, { weekday: 'long', day: 'numeric', month: 'long' })}">${fmtD(k, { weekday: 'short' })}<span class="dc">${S.days[k] ? ring(dayFrac(S.days[k])) : ''}<span>${E.parse(k).getDate()}</span></span></button>`).join('');
  const list = d ? (now && d.pick ? d.items.filter(i => d.pick.includes(i.id)) : d.items) : [], rest = d ? d.items.length - list.length : 0, big = now && !d.pick ? E.core(S, list) : [], split = big.length > 0 && big.length < list.length, top = split ? list.filter(i => big.includes(i.id)) : list, n = top.filter(i => E.isDone(d, i)).length;
  const title = now ? 'Today' : viewKey === E.addDays(today, -1) ? 'Yesterday' : fmtD(viewKey, { weekday: 'long' });
  const rowOf = it => {
    const ok = E.isDone(d, it), r = E.rec(d, it.id), id = esc(it.id), c = `style="--c:${col(it.color)}"`;
    const mark = ok ? `<span class="ck on" ${c}>${ic('check')}</span>` : it.type === 'count' && r.n ? `<span class="ck rn" ${c}>${ring(E.frac(d, it), 10)}${r.n}</span>` : it.type === 'count' ? `<span class="ck rn" ${c} style="color:var(--t2)">${ring(0, 10)}${ic('plus')}</span>` : `<span class="ck" ${c}></span>`;
    return `<div class="it${ok ? ' ok' : ''}"${now && !ok ? ` data-s="${id}"` : ''}${live && !ok ? ` data-w="${id}" ${c}` : ''}><button class="main" data-a="open" data-id="${id}">${tile(it)}<span class="tx"><b>${esc(now && d.low && it.tiny && !ok ? it.tiny : it.name)}</b><small>${split && big.includes(it.id) ? '<em>Main</em>' : ''}${esc(sub(d, it))}</small></span></button>${it.type === 'time' && now && !(d.low && it.tiny) && (!ok || (aimOf(it.id) && leftMin(d, it))) ? `<button class="ct pl" data-a="focusOn" data-id="${id}" aria-label="Start timer for ${esc(it.name)}">${ic('f:play')}</button>` : ''}<button class="ct" data-a="tap" data-id="${id}" ${live ? '' : 'disabled'} aria-pressed="${ok}" aria-label="${esc(it.name)}, ${ok ? 'done' : it.type === 'count' ? 'add one' : 'mark done'}">${mark}</button></div>`;
  };
  const open = list.filter(i => !E.isDone(d, i)), done = list.filter(i => E.isDone(d, i));
  const part = (label, a, show) => a.length ? (show ? `<p class="dim sm sec">${label}</p>` : '') + a.map(rowOf).join('') : '';
  const rows = part('', open) + part('Done', done, open.length > 0);
  return `<header class="hd"><h1>${title}</h1>${now ? `<button class="ib" data-a="add" aria-label="Add task">${ic('plus')}</button>` : ''}<button class="ib" data-a="settings" aria-label="Settings">${ic('gear-six')}</button></header>
  <div class="wk">${strip}</div>
  ${now && a.length && !d.aff ? `<button class="aff" data-a="read"><span class="tile" style="--c:${COL[5]}">${ic('f:quotes')}</span><span class="tx"><b>Read your affirmations</b><small>${a.length} to say out loud</small></span>${ic('caret-right')}</button>` : ''}
  ${now && E.missedYesterday(S, today) ? '<p class="dim" style="padding:4px 20px 12px">Yesterday is over, nothing to make up. One small task is enough.</p>' : ''}
  ${list.length ? `<div class="pg"><div><span>${n === top.length ? (split ? 'Good day. Anything more is extra' : 'All done') : `${n} of ${top.length} ${split ? 'main tasks ' : ''}done`}</span>${live ? (now ? '' : '<span>Locks at 4 AM</span>') : `<span style="display:flex;gap:6px">${ic('lock-simple')}Locked</span>`}</div><i><b style="--f:${n / top.length}"></b></i></div>${now && list.some(i => i.tiny) ? `<button class="link low" data-a="low" aria-pressed="${!!d.low}">${ic('battery-low')}<span>${d.low ? 'Low energy day. Back to full tasks' : 'Low energy today?'}</span></button>` : ''}${rows}` : `<p class="dim pad" style="padding:12px 20px">${now ? 'No tasks yet. Tap + to add your first one.' : 'Nothing was recorded on this day.'}</p>`}
  ${now && rest > 0 ? `<button class="link" data-a="showall"><span>Show ${rest} more</span></button>` : ''}
  ${now ? `<button class="link" data-a="hard">${ic('h:heart')}<span>Hard moment</span></button><button class="link" data-a="notes">${ic('pencil-simple')}<span>${notes().length ? plural(notes().length, 'note') + ' for later' : 'Note something for later'}</span></button>` : ''}
  ${d && (d.well || (now && (new Date().getHours() >= 19 || new Date().getHours() < 4))) ? `<button class="link" data-a="well" ${live ? '' : 'disabled'}>${ic('h:sun')}<span style="overflow-wrap:anywhere">${d.well ? `Went well: ${esc(d.well)}` : 'What went well today?'}</span></button>` : ''}`;
}
function setN(id, n, tiny) {
  if (!E.editable(viewKey, today)) return;
  const d = S.days[viewKey];
  if (n <= 0 && !tiny) delete d.done[id]; else d.done[id] = tiny ? { n, tiny: true } : { n };
  const it = d.items.find(i => i.id === id); if (it) E.mark(d, it, Date.now());
  save();
  // Say when the apps open, if this is the task a quiet time waits for.
  if (N && it && viewKey === today && E.isDone(d, it) && !S.focus && N.quietUntil() && (S.quiet || []).some(q => q.on && q.unlock === id)) toast(it.type === 'time' && !tiny ? 'Apps open early only after its timer.' : `Your apps open at ${N.quietUntil()}.`);
}
function tap(id) {
  const d = S.days[viewKey], it = d && d.items.find(i => i.id === id);
  if (!it) return;
  const r = E.rec(d, id), g = E.target(it);
  if (d.low && it.tiny && viewKey === today) { if (r.tiny) setN(id, r.n); else if (r.n >= g) setN(id, 0); else setN(id, r.n, true); }
  else if (it.type === 'count') { if (r.n >= g) return toast('Goal reached. Open the task to remove one.'); setN(id, r.n + 1, r.tiny); }
  else setN(id, r.n >= g || r.tiny ? 0 : Math.max(g, (it.type === 'time' && d.focus && d.focus[id]) || 0));
  buzz(20); render();
  const b = [...document.querySelectorAll('[data-a=tap]')].find(x => x.dataset.id === id); if (b) b.focus({ preventScroll: true });
}

/* ---------- Affirmations ---------- */
function vAff() {
  const a = S.affirmations, done = S.days[today].aff;
  return `<header class="hd"><h1>Affirmations</h1><button class="ib" data-a="affAdd" aria-label="Add affirmation">${ic('plus')}</button></header>
  ${a.length ? `<div class="pad"><button class="btn${done ? ' q' : ''}" data-a="read">${done ? 'Read again' : 'Start reading'}</button><p class="dim sm" style="padding:10px 4px 0">${done ? 'You said them today.' : 'Say each one out loud, slowly.'}</p></div>${a.map((x, i) => `<button class="af" data-a="affEdit" data-i="${i}"><span>${esc(x)}</span></button>`).join('')}` : '<p class="dim" style="padding:8px 20px">Write sentences you want to hear yourself say every day.</p><div class="pad"><button class="btn" data-a="affAdd">Add your first one</button></div>'}`;
}
function pRead() {
  const a = S.affirmations, i = page.i, end = i >= a.length;
  return `<div class="rd"><div class="seg2" role="img" aria-label="${Math.min(i, a.length)} of ${a.length}">${a.map((_, j) => `<i class="${j <= i ? 'on' : ''}"></i>`).join('')}</div><div class="top"><span class="sm">${end ? '' : `${i + 1} of ${a.length}`}</span><button class="ib" data-a="back" aria-label="Close">${ic('x')}</button></div>
  <p>${end ? 'Done. Now start one task.' : esc(a[i])}</p><div class="stack">${end ? '<button class="btn" data-a="tab" data-t="today">Go to today</button>' : `<button class="btn" data-a="said">I said it</button><button class="btn n" data-a="unsaid" ${i ? '' : 'style="visibility:hidden"'}>Previous</button>`}</div></div>`;
}

/* ---------- Focus ---------- */
const fMs = f => f.min * 6e4, fLeft = () => Math.max(0, S.focus.paused != null ? S.focus.paused : S.focus.end - Date.now());
const clock = ms => { const s = Math.ceil(ms / 1000), h = Math.floor(s / 3600); return (h ? h + ':' + String(Math.floor(s / 60) % 60).padStart(2, '0') : Math.floor(s / 60)) + ':' + String(s % 60).padStart(2, '0'); };
const notes = () => S.notes || [];
// 5-4-3-2-1 before every timer, so starting needs no more thinking.
let goTimer;
function launch(block) {
  close(); clearInterval(goTimer);
  page = { t: 'go', n: 5, block }; render(); buzz(30);
  goTimer = setInterval(() => {
    if (!page || page.t !== 'go') return clearInterval(goTimer);
    if (--page.n <= 0) return A.goNow();
    $('#go').textContent = page.n; buzz(30);
  }, 1000);
}
function pGo() {
  const it = fTask && S.days[today].items.find(i => i.id === fTask), t = it && task(it.id);
  const hint = t && t.next ? `Start from: ${t.next}` : it && it.tiny ? `Just begin: ${it.tiny}` : '';
  return `<div class="rd go" style="--c:${it ? col(it.color) : 'var(--t)'}"><div><h1>${esc(it ? it.name : 'Focus')}</h1><p id="go" role="timer">${page.n}</p><span class="dim">${esc(hint)}</span></div><div class="stack"><button class="btn" data-a="goNow">Start now</button><button class="btn n" data-a="back">Not yet</button></div></div>`;
}
const nextSmall = () => { const d = S.days[today], ids = E.core(S, d.items); return d.items.find(i => ids.includes(i.id) && !E.isDone(d, i)); };
function pHard() {
  const it = nextSmall(), small = it ? it.tiny || it.name : 'Drink a glass of water';
  return page.slip ? `<div class="rd"><p>Continue from here. Nothing is lost.</p><div class="stack"><p class="dim" style="font-size:17px;letter-spacing:0;font-weight:400;padding-bottom:10px">Next small thing: ${esc(small)}</p><button class="btn" data-a="tab" data-t="today">Okay</button></div></div>`
    : `<div class="rd"><p>Leave the room.</p><div class="stack"><p class="dim" style="font-size:17px;line-height:1.45;letter-spacing:0;font-weight:400;padding-bottom:10px">Put the phone down, drink water and walk for five minutes. It gets weaker if you wait.${page.until ? ` Your apps open again at ${esc(page.until)}.` : ''}</p><button class="btn" data-a="tab" data-t="today">I'm back</button><button class="btn n" data-a="slip">I slipped</button></div></div>`;
}
const minsOn = k => S.days[k] ? Object.values(S.days[k].focus || {}).reduce((a, b) => a + b, 0) : 0;
const perms = () => N ? JSON.parse(N.perms()) : { usage: true, overlay: true };
const blocking = () => S.blockOn && (S.block || []).length > 0;
function vFocus() {
  const f = S.focus, p = f ? fLeft() / fMs(f) : 1, c = f ? col(f.color) : fTask && task(fTask) ? col(task(fTask).color) : 'var(--t)';
  const items = S.days[today].items, opts = [...new Set([15, 25, 45, 60, fMin])].sort((a, b) => a - b), pr = perms(), armed = blocking() && pr.usage && pr.overlay;
  const dial = `<div class="fz"><div class="big" style="--c:${c}">${ring(p, 4)}<div><strong id="clk">${clock(f ? fLeft() : fMin * 6e4)}</strong><div class="dim sm">${esc(f ? f.name : fTask && task(fTask) ? items.find(i => i.id === fTask).name : 'Focus')}</div></div></div></div>`;
  if (f) return `<header class="hd"><h1>Focus</h1></header>${dial}<p class="dim sm" style="text-align:center;padding:0 20px 14px">${f.paused != null ? 'Paused' : f.block && !N ? 'Preview only. Apps get blocked in the phone app' : f.block && armed ? `${plural(S.block.length, 'app')} blocked until you finish` : 'No apps are blocked'}</p><div class="pad stack"><button class="btn" data-a="fpause">${f.paused != null ? 'Continue' : 'Pause'}</button><button class="btn q" data-a="park">Note a thought for later</button><button class="btn n" data-a="fask">End session</button></div>`;
  return `<header class="hd"><h1>Focus</h1><span class="dim sm" style="padding-right:12px">${hm(minsOn(today))} today</span></header>${dial}
  <div class="chips">${opts.map(m => `<button class="chip" data-a="fmin" data-m="${m}" aria-pressed="${m === fMin}">${m} min</button>`).join('')}</div>
  <div class="chips" style="padding-top:8px">${items.map(i => `<button class="chip" data-a="ftask" data-id="${esc(i.id)}" aria-pressed="${fTask === i.id}">${esc(i.name)}</button>`).join('')}</div>
  <div class="box" style="margin-top:16px;padding:6px 16px"><div class="row"><button style="flex:1;min-height:56px" data-a="apps">Block apps<br><span class="dim sm">${!S.block ? 'Choose which ones' : `${plural(S.block.length, 'app')} chosen`}${S.blockOn && !(pr.usage && pr.overlay) ? ', needs permission' : ''}</span></button><button class="sw" role="switch" aria-checked="${!!S.blockOn}" aria-label="Block apps while the timer runs" data-a="blockOn"></button></div></div>
  <div class="pad"><button class="btn" data-a="fstart">Start</button></div>`;
}
function guard() {
  if (!N) return;
  const f = S.focus, run = f && f.paused == null;
  N.awake(!!run); N.focusAlarm(run ? f.end : 0, f ? f.name : '');
  const p = perms();
  if (run && f.block && blocking() && p.usage && p.overlay) N.guardStart(f.end, f.name, JSON.stringify(S.block)); else N.guardStop();
}
function fStart(block = blocking()) {
  close();
  const it = fTask && S.days[today].items.find(i => i.id === fTask);
  S.focus = { id: it ? it.id : 'free', name: it ? it.name : 'Focus', color: it ? it.color : 1, key: today, min: fMin, end: Date.now() + fMin * 6e4, paused: null, block };
  save(); guard(); tab = 'focus'; page = null; render();
}
// True while a timer is waiting for the app list or a permission.
let starting = false;
function tryStart() {
  const p = perms();
  starting = true;
  if (S.blockOn && !S.block) return appSheet();
  if (S.blockOn && !S.block.length) return appSheet();
  if (blocking() && !(p.usage && p.overlay)) permSheet(); else launch();
}
const spent = f => Math.floor((fMs(f) - fLeft()) / 6e4);
// Adds a timer's minutes to the day it began, even when that day is locked: they were really spent.
function bank(f, min) {
  const d = S.days[f.key]; if (!d || min <= 0) return false;
  const it = d.items.find(i => i.id === f.id);
  if (it && it.type === 'time') { const r = E.rec(d, f.id); d.done[f.id] = Object.assign({}, r, { n: r.n + min }); E.mark(d, it, Date.now()); }
  d.focus = d.focus || {}; d.focus[f.id] = (d.focus[f.id] || 0) + min;
  return true;
}
// A paused timer nobody came back to ends with its day.
function endStale() {
  const f = S.focus; if (!f || f.paused == null || f.key >= today) return;
  const min = spent(f), ok = bank(f, min); S.focus = null;
  if (ok) toast(`${min} min of ${f.name} saved from your paused timer.`);
}
function fEnd(done) {
  const f = S.focus, min = done ? f.min : spent(f), d = S.days[f.key], ok = bank(f, min);
  S.focus = null;
  save(); guard(); if (done) buzz(500); render();
  const t = ok && min >= 5 && task(f.id);
  const same = done && t && t.type === 'time' && f.key === today && d.items.find(i => i.id === f.id), left = same ? leftMin(d, same) : 0;
  if (left && $('#sheet').hidden && !page) return sheet(`<h2>${min} min done</h2><p class="dim">You are already sitting. That makes ${hm(E.rec(d, f.id).n)} of ${hm(aimOf(f.id) || E.target(same))} today.</p><button class="btn" data-a="focusOn" data-id="${esc(f.id)}" data-m="${left}">Keep going, ${left} min</button><button class="btn n" data-a="next" data-id="${esc(f.id)}">Stop here</button>`);
  if (t && $('#sheet').hidden && !page) return write(`${min} min saved`, 'Where will you start next time? One line is enough.', t.next, 'nextSave', 'Problem 3, try two pointers', 'Skip', `data-id="${esc(t.id)}"`);
  toast(ok ? `${min} min saved` : 'Ended before one minute, so nothing was saved.');
}
function tick() {
  if (!S.focus || S.focus.paused != null) return;
  const l = fLeft(); if (l <= 0) return fEnd(true);
  const c = $('#clk'); if (!c || tab !== 'focus') return;
  c.textContent = clock(l);
  const r = document.querySelectorAll('.fz .rg circle')[1]; if (r) r.setAttribute('stroke-dasharray', `${l / fMs(S.focus) * 100} 200`);
}
function permSheet() {
  const p = perms(), r = (ok, k, a, b) => `<div class="row" style="min-height:72px"><span>${a}<br><span class="dim sm">${b}</span></span>${ok ? `<span class="ck on" style="flex:none;--c:#2f9b5f">${ic('check')}</span>` : `<button class="chip" style="background:var(--t);color:var(--on)" data-a="grant" data-k="${k}">Allow</button>`}</div>`;
  sheet(`<h2>Allow Roz to block apps</h2><p class="dim sm">Android needs these two switches once. Find Roz in the list that opens.</p>${r(p.usage, 'usage', 'Usage access', 'To see which app is open')}${r(p.overlay, 'overlay', 'Display over other apps', 'To cover a blocked app')}${p.usage && p.overlay ? '<button class="btn" data-a="fstart">Start the timer</button>' : '<button class="btn n" data-a="nostart">Start without blocking</button>'}`, 'perm');
}
function appSheet() {
  if (!apps) { sheet('<h2>Apps to block</h2><p class="dim">Loading your apps</p>', 'apps'); if (N) N.listApps(); else setTimeout(() => window.rozApps(JSON.stringify(['Instagram', 'YouTube', 'LinkedIn', 'Facebook', 'Chrome', 'Snapchat', 'WhatsApp', 'Paytm'].map((l, i) => ({ pkg: 'demo.' + l, label: l, suggest: i < 6, icon: '' })))), 200); return; }
  const on = S.block || [];
  sheet(`<h2>Apps to block</h2><p class="dim sm">These stay closed while the timer runs.</p>${[...apps].sort((a, b) => b.suggest - a.suggest).map(a => `<button class="row pickr" data-a="pickApp" data-p="${esc(a.pkg)}" aria-pressed="${on.includes(a.pkg)}">${/^data:image\/png;base64,[\w+/=]+$/.test(a.icon) ? `<img src="${a.icon}" alt="">` : ''}<span>${esc(a.label)}</span>${on.includes(a.pkg) ? `<span class="ck on" style="flex:none">${ic('check')}</span>` : '<span class="ck" style="flex:none"></span>'}</button>`).join('')}<button class="btn" data-a="${starting ? 'fstart' : 'close'}" style="position:sticky;bottom:0" ${starting && !on.length ? 'disabled' : ''}>${starting ? 'Start timer' : 'Done'}</button>`, 'apps');
}
window.rozApps = j => { apps = JSON.parse(j); if (!S.block) { S.block = apps.filter(a => a.suggest).map(a => a.pkg); S.blockOn = true; save(); render(); } if (starting && S.block.length) return tryStart(); if (sheetName === 'apps') appSheet(); };

/* ---------- Progress ---------- */
function heat(t, weeks) {
  const start = E.addDays(today, -((E.parse(today).getDay() + 6) % 7) - (weeks - 1) * 7); let h = '';
  for (let i = 0; i < weeks * 7; i++) { const k = E.addDays(start, i), d = S.days[k], it = d && d.items.find(x => x.id === t.id); h += `<i class="${k > today ? 'x' : it && E.isDone(d, it) ? (E.rec(d, t.id).tiny ? 'h' : 'y') : it && E.frac(d, it) > 0 ? 'h' : ''}"></i>`; }
  return `<div class="hm" style="--c:${col(t.color)};grid-template-columns:repeat(${weeks},1fr)" aria-hidden="true">${h}</div>`;
}
// Timer minutes this week beside the week before.
function weekBox() {
  const a = E.week(S, today), b = E.week(S, E.addDays(today, -7)); if (!a.total && !b.total) return '';
  const d = a.total - b.total, ids = Object.keys(a.by).filter(id => id === 'free' || task(id)).sort((x, y) => a.by[y] - a.by[x]);
  return `<div class="box"><h2>Focus this week</h2><p class="dim" style="margin:4px 0 8px">${hm(a.total)}${!b.total ? '' : d ? `, ${hm(Math.abs(d))} ${d > 0 ? 'more' : 'less'} than the week before` : ', the same as the week before'}.${a.best ? ` Best day: ${fmtD(a.best, { weekday: 'long' })}.` : ''}</p>${ids.map(id => `<div class="row" style="min-height:40px"><span>${esc(id === 'free' ? 'Focus' : task(id).name)}</span><b style="font-weight:600">${hm(a.by[id])}</b></div>`).join('')}</div>`;
}
function wellBox(all) {
  const w = E.wells(S); if (!w.length) return '';
  const li = x => `<div style="padding:8px 0"><span style="overflow-wrap:anywhere">${esc(x.text)}</span><br><span class="dim sm">${fmtD(x.day, { weekday: 'short', day: 'numeric', month: 'short' })}</span></div>`;
  return all ? w.map(li).join('') : `<div class="box"><h2>What went well</h2>${w.slice(0, 3).map(li).join('')}${w.length > 3 ? `<button class="btn q" style="margin-top:8px" data-a="wells">Show all ${w.length}</button>` : ''}</div>`;
}
function vProg() {
  const x = E.stats(S, today), act = S.tasks.filter(t => !t.once && !t.end), H = act.map(t => E.habit(S, t, today)), hit = H.reduce((a, h) => a + h.hit, 0), of = H.reduce((a, h) => a + h.of, 0), p = of ? hit / of : 0;
  const wk = Array.from({ length: 7 }, (_, i) => E.addDays(today, i - 6));
  return `<header class="hd"><h1>Progress</h1><button class="ib" data-a="settings" aria-label="Settings">${ic('gear-six')}</button></header>
  <div class="box"><div class="hero"><div class="big" style="width:116px;height:116px">${ring(p, 9)}<strong style="font-size:28px">${Math.round(p * 100)}%</strong></div><div class="nums"><div>Days active<b>${x.total}</b></div><div>Tasks done<b>${S.tasks.reduce((a, t) => a + E.doneKeys(S, t.id).length, 0)}</b></div><div>Focus time<b>${hm(x.minutes)}</b></div></div></div><p class="dim sm" style="margin-top:14px">Tasks finished in the last ${x.win === 1 ? 'day' : x.win + ' days'}.${x.comebacks ? ` You came back ${plural(x.comebacks, 'time')} after a break.` : ''}</p></div>
  <div class="box"><h2>Last 7 days</h2><div class="bars">${wk.map(k => { const f = dayFrac(S.days[k]); return `<div class="${f ? 'on' : ''}" aria-label="${fmtD(k, { weekday: 'long' })}, ${Math.round(f * 100)} percent">${f ? Math.round(f * 100) : ''}<i style="--f:${f}"></i>${fmtD(k, { weekday: 'narrow' })}</div>`; }).join('')}</div></div>${weekBox()}${wellBox()}
  ${act.map(t => `<button class="box card" data-a="open" data-id="${esc(t.id)}"><header>${tile(t)}<span class="tx"><b>${esc(t.name)}</b></span><span>${E.score(S, t, today)}%</span></header>${heat(t, 20)}</button>`).join('')}`;
}
function pDetail() {
  const t = task(page.id), d = S.days[viewKey], it = d && d.items.find(i => i.id === page.id), id = esc(t.id), live = it && E.editable(viewKey, today), r = it ? E.rec(d, t.id) : { n: 0 }, h = E.habit(S, t, today);
  const [y, m] = month.split('-').map(Number), lead = (new Date(y, m - 1, 1).getDay() + 6) % 7, len = new Date(y, m, 0).getDate(), off = 'disabled style="opacity:.25"';
  let cells = 'MTWTFSS'.split('').map(c => `<small>${c}</small>`).join('') + '<span></span>'.repeat(lead);
  for (let i = 1; i <= len; i++) { const k = `${month}-${String(i).padStart(2, '0')}`, q = S.days[k], z = q && q.items.find(a => a.id === t.id); cells += `<span class="${z && E.isDone(q, z) ? (E.rec(q, t.id).tiny ? 'h' : 'y') : ''}${k === today ? ' td' : ''}${k > today ? ' out' : ''}">${i}</span>`; }
  const a = [];
  if (live && viewKey === today && it.type === 'time' && leftMin(d, it) && (!E.isDone(d, it) || aimOf(t.id))) { const m = leftMin(d, it); a.push(`<button class="btn" data-a="focusOn" data-id="${id}">Start ${m} min timer</button>`); if (m > 5 && !r.n) a.push(`<button class="btn q" data-a="focusOn" data-id="${id}" data-m="5">Just sit for 5 minutes</button>`); }
  if (live && it.tiny && !E.isDone(d, it)) a.push(`<button class="btn q" data-a="tiny" data-id="${id}">Did the small version</button>`);
  if (live && it.type === 'count' && r.n) a.push(`<button class="btn q" data-a="less" data-id="${id}">Remove one</button>`);
  return `<header class="hd bk"><button class="ib" data-a="back" aria-label="Back">${ic('caret-left')}</button><h1>${esc(t.name)}</h1>${t.end ? '' : `<button class="ib" data-a="edit" data-id="${id}" aria-label="Edit task">${ic('pencil-simple')}</button><button class="ib" data-a="more" data-id="${id}" aria-label="More">${ic('dots-three')}</button>`}</header>
  <div class="scroll" style="--c:${col(t.color)}"><div class="box"><div class="st"><div><b>${E.score(S, t, today)}%</b><span class="dim sm">Strength</span></div><div><b>${h.hit}/${h.of}</b><span class="dim sm">Last 30 days</span></div><div><b>${h.total}</b><span class="dim sm">All time</span></div></div></div>
  ${a.length ? `<div class="pad stack">${a.join('')}</div>` : ''}${t.next ? `<button class="link" data-a="next" data-id="${id}">${ic('pencil-simple')}<span style="overflow-wrap:anywhere">Start from: ${esc(t.next)}</span></button>` : ''}${t.at && !t.end ? `<button class="link" data-a="edit" data-id="${id}">${ic('bell')}<span>Reminds you at ${esc(at12(t.at))}</span></button>` : ''}
  <div class="box"><div style="display:flex;align-items:center"><h2 style="flex:1">${fmtD(month + '-01', { month: 'long', year: 'numeric' })}</h2><button class="ib" data-a="mon" data-n="-1" aria-label="Previous month" ${month <= S.created.slice(0, 7) ? off : ''}>${ic('caret-left')}</button><button class="ib" data-a="mon" data-n="1" aria-label="Next month" ${month >= today.slice(0, 7) ? off : ''}>${ic('caret-right')}</button></div><div class="cal">${cells}</div></div>
  <div class="box"><h2>Last 20 weeks</h2>${heat(t, 20)}</div>${t.topics && t.topics.length ? `<div class="box"><h2 style="margin-bottom:8px">Topics</h2>${t.topics.map(z => `<div style="padding:5px 0" class="${it && it.name === z ? '' : 'dim'}">${esc(z)}${it && it.name === z ? ', now' : ''}</div>`).join('')}</div>` : ''}</div>`;
}

function render() {
  E.sync(S, today);
  if (page && page.t === 'detail' && !task(page.id)) page = null;
  if (fTask && !S.days[today].items.some(i => i.id === fTask)) fTask = null; // chosen earlier, but not for today any more
  $('#nav').innerHTML = [['today', 'Today', 'check-circle'], ['aff', 'Affirm', 'quotes'], ['focus', 'Focus', 'timer'], ['prog', 'Progress', 'chart-bar']].map(([t, l, i]) => `<button data-a="tab" data-t="${t}" ${tab === t ? 'aria-current="page"' : ''}>${ic((tab === t ? 'f:' : 'n:') + i)}${l}</button>`).join('');
  const v = $('#view'), y = v.dataset.t === tab ? v.scrollTop : 0;
  v.innerHTML = { today: vToday, aff: vAff, focus: vFocus, prog: vProg }[tab](); v.dataset.t = tab; v.scrollTop = y;
  const P = $('#page'), sc = P.querySelector('.scroll'), py = sc && P.dataset.t === (page && page.t) ? sc.scrollTop : 0;
  P.hidden = !page; P.innerHTML = page ? { detail: pDetail, read: pRead, go: pGo, hard: pHard }[page.t]() : ''; P.dataset.t = page ? page.t : ''; const s2 = P.querySelector('.scroll'); if (s2) s2.scrollTop = py;
  inert();
}
const inert = () => { $('#page').inert = !$('#sheet').hidden; $('#app').inert = !!page || !$('#sheet').hidden; };

/* ---------- Sheets ---------- */
let sheetName = '', lastFocus;
function sheet(h, name = '') { const s = $('#sheet'), keep = name && name === sheetName, y = s.scrollTop; if (s.hidden) lastFocus = document.activeElement; s.innerHTML = h; s.hidden = $('#shade').hidden = false; if (!keep) { s.style.animation = 'none'; void s.offsetWidth; s.style.animation = ''; } else s.style.animation = 'none'; s.scrollTop = keep ? y : 0; sheetName = name; inert(); }
function close() { $('#sheet').hidden = $('#shade').hidden = true; $('#sheet').innerHTML = ''; const was = sheetName; sheetName = ''; draft = null; starting = false; inert(); if (was === 'apps' || was === 'perm') render(); if (lastFocus && lastFocus.isConnected) lastFocus.focus({ preventScroll: true }); }
const row = (a, i, l, x = '') => `<button class="row" data-a="${a}" ${x}>${ic(i)}<span>${l}</span></button>`;
const ask = (h, p, a, l, x = '', no = 'Cancel') => sheet(`<h2>${h}</h2><p class="dim">${p}</p><button class="btn" data-a="${a}" ${x}>${l}</button><button class="btn n" data-a="close">${no}</button>`);
function form() {
  const t = draft, nm = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
  const opt = (k, o) => o.map(([v, l]) => `<button data-a="set" data-k="${k}" data-v="${v}" aria-pressed="${String(t[k]) === v}">${l}</button>`).join('');
  const open = $('#sheet details') && $('#sheet details').open;
  sheet(`<h2>${t.id ? 'Edit task' : 'New task'}</h2><input class="in" data-f="name" value="${esc(t.name)}" maxlength="60" placeholder="Task name" aria-label="Task name" autocomplete="off">
  <span class="lb">Track by</span><div class="opt">${opt('type', [['check', 'Tick'], ['count', 'Count'], ['time', 'Minutes']])}</div>
  ${t.type === 'count' ? `<div class="two"><label><span class="lb">Goal</span><input class="in" data-f="target" type="number" min="1" max="999" value="${+t.target}"></label><label><span class="lb">Unit</span><input class="in" data-f="unit" maxlength="20" value="${esc(t.unit)}" placeholder="glasses"></label></div>` : t.type === 'time' ? `<div class="two"><label><span class="lb">Base minutes</span><input class="in" data-f="target" type="number" min="1" max="600" value="${+t.target}"></label><label><span class="lb">Goal minutes</span><input class="in" data-f="aim" type="number" min="1" max="600" value="${+t.aim || ''}" placeholder="120"></label></div>` : ''}
  <label><span class="lb">Right after what will you do it?</span><input class="in" data-f="cue" maxlength="60" value="${esc(t.cue)}" placeholder="After my morning tea"></label>
  <label><span class="lb">Remind me at</span><input class="in" data-f="at" type="time" value="${esc(t.at)}"></label>
  <span class="lb">Icon</span><div class="opt ics">${HABIT_ICONS.slice(0, 21).map(n => `<button data-a="set" data-k="icon" data-v="${n}" aria-label="${n.replace(/-/g, ' ')}" aria-pressed="${t.icon === n}">${hic(n)}</button>`).join('')}</div>
  <span class="lb">Colour</span><div class="opt">${COL.map((c, i) => `<button class="cl" style="--c:${c}" data-a="set" data-k="color" data-v="${i}" aria-label="Colour ${i + 1}" aria-pressed="${+t.color === i}">${+t.color === i ? ic('check') : ''}</button>`).join('')}</div>
  <details ${open ? 'open' : ''}><summary>More options</summary><span class="lb">Repeat</span><div class="opt">${opt('once', [['false', 'Repeats'], ['true', 'Just once']])}</div>
  ${t.once ? '' : `<span class="lb">On days (none means every day)</span><div class="opt">${nm.map((l, i) => `<button data-a="wd" data-v="${i}" aria-label="${l}" aria-pressed="${t.days.includes(i)}">${l[0]}</button>`).join('')}</div><label><span class="lb">Rotate topics, one per line</span><textarea class="in" data-f="topics" rows="3" placeholder="Web development&#10;Certification">${esc(t.topics)}</textarea></label>`}
  <label><span class="lb">Small version for low-energy days</span><input class="in" data-f="tiny" maxlength="80" value="${esc(t.tiny)}" placeholder="10 pushups"></label></details>
  <button class="btn" data-a="saveTask">${t.id ? 'Save' : 'Add task'}</button>`, 'form');
}
function affSheet(i) { const has = i >= 0; sheet(`<h2>${has ? 'Edit affirmation' : 'New affirmation'}</h2><textarea class="in" id="aft" rows="4" maxlength="240" placeholder="I show up every day" aria-label="Affirmation">${has ? esc(S.affirmations[i]) : ''}</textarea><button class="btn" data-a="affSave" data-i="${i}">Save</button>${has ? `<button class="btn n" data-a="affDel" data-i="${i}">Remove</button>` : ''}`); $('#aft').focus(); }
function write(h, p, v, a, ph, no = 'Cancel', x = '') { sheet(`<h2>${h}</h2>${p ? `<p class="dim" style="margin-bottom:14px">${p}</p>` : ''}<textarea class="in" id="wr" rows="2" maxlength="140" placeholder="${ph}" aria-label="${h}">${esc(v)}</textarea><button class="btn" data-a="${a}" ${x}>Save</button><button class="btn n" data-a="close">${no}</button>`, 'write'); if (a !== 'nextSave') $('#wr').focus(); }
const wrote = () => $('#wr').value.trim().replace(/\s+/g, ' ');
function noteSheet() {
  sheet(`<h2>Notes for later</h2>${notes().length ? '' : '<p class="dim">Get it out of your head. Turn it into a task when you are ready.</p>'}${notes().map(n => `<div class="row"><span>${esc(n.text)}</span><button class="ib" data-a="noteTask" data-id="${esc(n.id)}" aria-label="Make it a task">${ic('plus')}</button><button class="ib" style="margin-left:-16px" data-a="noteDel" data-id="${esc(n.id)}" aria-label="Remove note">${ic('x')}</button></div>`).join('')}<button class="btn" data-a="park">Add a note</button>`, 'notes');
}
const timesText = () => { const n = S.tasks.filter(t => current(t) && t.at).length; return n ? `${plural(n, 'task')} set` : 'None set yet'; };
/** Every task's reminder on one screen, the main ones first. */
function timesSheet() {
  const big = waiting() ? [] : E.core(S, S.days[today].items), all = S.tasks.filter(current), list = [...all.filter(t => big.includes(t.id)), ...all.filter(t => !big.includes(t.id))];
  sheet(`<h2>Task reminders</h2><p class="dim" style="margin-bottom:8px">At this time Roz shows the task with a button to start it. Begin with one or two.</p>${list.map(t => `<div class="row" style="gap:12px">${tile(t)}<span>${esc(t.name)}</span><input class="in" style="width:124px;min-height:48px;padding:8px 12px;font-size:15px" type="time" data-at="${esc(t.id)}" value="${esc(t.at || '')}" aria-label="Reminder time for ${esc(t.name)}">${t.at ? `<button class="ib" style="margin:0 -12px" data-a="atOff" data-id="${esc(t.id)}" aria-label="Remove the reminder for ${esc(t.name)}">${ic('x')}</button>` : ''}</div>`).join('')}<button class="btn" data-a="close" style="position:sticky;bottom:0">Done</button>`, 'times');
}
function setAt(id, v) {
  const t = task(id); if (!t) return;
  if (v) t.at = v; else delete t.at;
  save(); if (N) { if (v) N.askNotify(); N.reschedule(); }
  render(); timesSheet();
}
function settings() {
  const r = (k, l) => `<div class="row"><span>${l}</span><input class="in" style="width:124px;min-height:44px;padding:8px 12px;font-size:15px" type="time" data-time="${k}" value="${esc(S.settings[k].time)}" aria-label="${l} time"><button class="sw" role="switch" aria-checked="${S.settings[k].on}" aria-label="${l}" data-a="rem" data-k="${k}"></button></div>`;
  sheet(`<h2>Settings</h2>${N && N.missedRestart() === true ? '<button class="row" data-a="appSettings">' + ic('bell') + '<span>Allow Roz to auto-launch<br><span class="dim sm">Your phone did not start Roz after its last restart, so reminders and quiet times came back late. Tap, then turn on auto-launch.</span></span></button>' : ''}${r('morning', 'Morning reminder')}${r('evening', 'Evening reminder')}${S.tasks.some(current) ? row('times', 'bell', `Task reminders<br><span class="dim sm">${timesText()}</span>`) : ''}${waiting() || !E.stats(S, today).total ? row('startDate', 'caret-right', 'Start date') : ''}${row('quiet', 'lock-simple', 'Quiet times')}${N ? row('widget', 'plus', 'Add home screen widgets') : ''}${N ? row('auto', 'arrow-counter-clockwise', `Automatic backup<br><span class="dim sm">${autoText()}</span>`) : ''}${row('backup', 'download-simple', 'Save a backup')}${row('restore', 'upload-simple', 'Restore a backup')}<p class="dim sm" style="margin-top:8px">A new list starts at 4 AM. You can fix yesterday for one day, then it locks.</p>`, 'settings');
}
const auto = () => JSON.parse(N.autoBackup());
const EVERY = [[7, 'Weekly'], [30, 'Monthly'], [90, 'Quarterly']];
function autoText() { const w = auto(); return w.failed ? (w.on ? 'Did not work. Tap to fix' : 'Stopped. Tap to choose a place again') : w.on ? `${EVERY.find(e => e[0] === w.every)[1]}${w.last ? `, last saved ${fmtD(w.last, { day: 'numeric', month: 'long' })}` : ''}` : 'Off'; }
function autoSheet() {
  const w = auto(), last = w.last && fmtD(w.last, { day: 'numeric', month: 'long' }), place = w.place ? ` in ${esc(w.place)}` : '';
  sheet(`<h2>Automatic backup</h2><p class="dim">${w.failed ? (w.on ? `The last try${place} did not work. Roz tries again every day.` : 'Roz could not read its saved data, so it stopped before replacing your backup. Restore that backup first, then choose a place again.') : w.on ? `Kept${place}.${last ? ` Last saved ${last}.` : ''}` : 'Roz keeps everything in one file and replaces it each time. Choose a place in Google Drive, under the account you want, so you still have it if you lose this phone.'}</p>
  <span class="lb">How often</span><div class="opt">${EVERY.map(([d, l]) => `<button data-a="autoEvery" data-n="${d}" aria-pressed="${w.every === d}">${l}</button>`).join('')}</div>
  ${w.on ? '<button class="btn" data-a="autoNow">Save now</button><button class="btn q" data-a="autoChoose">Change place or account</button><button class="btn n" data-a="autoOff">Turn off</button>' : '<button class="btn" data-a="autoChoose">Choose a place</button><button class="btn n" data-a="close">Not now</button>'}`, 'auto');
}
window.rozAuto = m => { toast(m); if (sheetName === 'auto') autoSheet(); };
const quiet = () => (S.quietNext && S.quietNext.q) || S.quiet || [{ on: false, from: '06:30', to: '09:00' }, { on: false, from: '23:00', to: '04:00' }];
function quietSheet() {
  const t = (i, k, v) => `<input class="in" type="time" data-q="${i}" data-k="${k}" value="${esc(v)}" aria-label="${i ? 'Night' : 'Morning'} ${k}">`;
  sheet(`<h2>Quiet times</h2><p class="dim">Your blocked apps stay closed at these times, every day. If you really need one, you can open it for 10 minutes, twice.${S.quietNext ? ' Your changes start at 4 AM.' : ''}</p>${quiet().map((q, i) => `<div class="row"><span>${i ? 'Night' : 'Morning'}</span><button class="sw" role="switch" aria-checked="${q.on}" aria-label="${i ? 'Night' : 'Morning'} quiet time" data-a="quietOn" data-i="${i}"></button></div><div class="two">${t(i, 'from', q.from)}${t(i, 'to', q.to)}</div>${i ? '' : `<label><span class="lb">Open early after</span><select class="in" data-q="0" data-k="unlock"><option value="">Nothing, wait for the end time</option>${S.tasks.filter(x => !x.end && !x.once).map(x => `<option value="${esc(x.id)}" ${q.unlock === x.id ? 'selected' : ''}>${esc(x.name)}</option>`).join('')}</select></label><p class="dim sm" style="padding-top:8px">A task with minutes needs its timer. Any other task opens your apps 10 minutes after you finish it.</p>`}`).join('')}<button class="btn" data-a="close">Done</button>`, 'quiet');
}
const setQuiet = (i, o) => {
  const next = quiet().map((q, x) => x === i ? Object.assign({}, q, o) : q);
  if (!waiting() && S.quiet && S.quiet[i].on) S.quietNext = { day: E.addDays(today, 1), q: next };
  else if (S.quietNext) { S.quiet = S.quiet.map((q, x) => x === i ? next[i] : q); S.quietNext.q = next; }
  else S.quiet = next;
  if (S.quietNext && JSON.stringify(S.quietNext.q) === JSON.stringify(S.quiet)) delete S.quietNext;
  save(); if (N) N.reschedule();
  if (S.quietNext) toast('This change starts at 4 AM.');
};
function comeback() {
  const x = E.stats(S, today), d = S.days[today];
  sheet(`<h2>Welcome back</h2><p class="dim">Your ${plural(x.total, 'active day')} ${x.total === 1 ? 'is' : 'are'} still here. Pick one task for today, three at most.</p>${d.items.map(t => `<button class="row" data-a="pick" data-id="${esc(t.id)}" aria-pressed="${picks.includes(t.id)}" style="--c:${col(t.color)};min-height:64px">${tile(t)}<span>${esc(t.name)}</span>${picks.includes(t.id) ? `<span class="ck on" style="flex:none">${ic('check')}</span>` : '<span class="ck" style="flex:none"></span>'}</button>`).join('')}<button class="btn" data-a="backGo" ${picks.length ? '' : 'disabled'}>Start small</button><button class="btn n" data-a="backAll">Show everything</button>`, 'comeback');
}
const greet = () => { if (E.needsComeback(S, today) && !S.focus) { page = null; tab = 'today'; render(); comeback(); } };

let incoming = null;
// A widget or a finished timer changed the saved state while these screens were in the background.
window.rozReload = () => {
  let s = null; try { s = E.load(JSON.parse(N.load())); } catch (e) { /* keep what is here */ }
  if (!s) return;
  S = s; today = E.dayKey(); if (!E.editable(viewKey, today)) viewKey = today;
  if (page && page.t === 'go') page = null;
  N.awake(!!S.focus && S.focus.paused == null); render();
};
// A widget asked to open one place.
window.rozOpen = () => {
  const at = N ? N.openAt() : ''; if (!at) return;
  if (!$('#sheet').hidden) close();
  if (at === '#timer') A.tab({ t: 'focus' }); else if (at === '#apps') { A.tab({ t: 'focus' }); if (blocking()) permSheet(); else appSheet(); } else if (task(at)) { page = null; tab = 'today'; viewKey = today; A.open({ id: at }); }
};
window.rozImport = text => {
  try { incoming = E.load(JSON.parse(text)); } catch (e) { incoming = null; }
  if (!incoming) return toast('That file is not a Roz backup. Nothing changed.');
  ask('Replace everything?', `The backup has ${plural(Object.keys(incoming.days).length, 'day')} and ${plural(incoming.tasks.length, 'task')}. What is in the app now will be gone.`, 'doRestore', 'Replace');
};
window.rozBack = () => {
  if (!$('#sheet').hidden) { if (sheetName === 'comeback') A.backAll(); else close(); return true; }
  if (page) { page = null; render(); return true; }
  if (tab === 'today' && viewKey === today) return false;
  tab = 'today'; viewKey = today; render(); return true;
};

const A = {
  tab: e => { tab = e.t; page = null; if (tab === 'today') viewKey = today; render(); }, back: () => { page = null; render(); }, close, settings,
  day: e => { viewKey = e.k; render(); }, tap: e => tap(e.id), open: e => { if (!task(e.id)) return; page = { t: 'detail', id: e.id }; month = today.slice(0, 7); if (tab !== 'today') viewKey = today; render(); },
  lowSee: () => sheet(`<h2>Low energy day</h2><p class="dim">Not feeling well? Tap Low energy on Today and do only these. Each one counts.</p>${S.tasks.filter(t => current(t) && t.tiny).map(t => `<div class="row">${tile(t)}<span class="tx"><b>${esc(t.tiny)}</b><small>${esc(t.name)}</small></span></div>`).join('')}`),
  low: () => { const d = S.days[today]; d.low = !d.low; save(); render(); if (d.low) toast('Small versions count today.'); }, showall: () => { S.days[today].pick = null; save(); render(); },
  read: () => { page = { t: 'read', i: 0 }; render(); }, said: () => { page.i++; buzz(15); if (page.i >= S.affirmations.length) { S.days[today].aff = true; save(); } render(); }, unsaid: () => { page.i--; render(); },
  affAdd: () => affSheet(-1), affEdit: e => affSheet(+e.i), affDel: e => { S.affirmations.splice(+e.i, 1); save(); close(); render(); },
  affSave: e => { const v = $('#aft').value.trim().replace(/\s+/g, ' '); if (!v) return toast('Write something first.'); if (+e.i >= 0) S.affirmations[+e.i] = v; else S.affirmations.push(v); save(); close(); render(); },
  add: () => { const n = S.tasks.filter(t => !t.end).length; draft = { name: '', icon: 'target', color: n % COL.length, type: 'check', target: 1, unit: '', tiny: '', cue: '', at: '', days: [], topics: '', once: false }; form(); $('[data-f=name]').focus(); },
  edit: e => { const t = task(e.id); draft = Object.assign({}, t, { tiny: t.tiny || '', cue: t.cue || '', at: t.at || '', unit: t.unit || '', icon: t.icon || 'target', once: !!t.once, days: [...(t.days || [])], topics: (t.topics || []).join('\n') }); form(); },
  set: e => { if (e.k === 'type' && e.v !== draft.type) draft.target = { check: 1, count: 8, time: 30 }[e.v]; draft[e.k] = e.k === 'color' ? +e.v : e.k === 'once' ? e.v === 'true' : e.v; form(); },
  wd: e => { const v = +e.v, d = draft.days; draft.days = d.includes(v) ? d.filter(x => x !== v) : [...d, v]; form(); },
  saveTask: () => {
    const t = draft, name = t.name.trim(); if (!name) { toast('Give the task a name.'); $('[data-f=name]').focus(); return; }
    const o = Object.assign({}, t, { name, tiny: t.tiny.trim(), cue: t.cue.trim(), at: /^\d\d:\d\d$/.test(t.at) ? t.at : undefined, unit: t.unit.trim(), target: Math.min(999, Math.max(1, Math.round(+t.target) || 1)), aim: t.type === 'time' && Math.round(+t.aim) > +t.target ? Math.min(600, Math.round(+t.aim)) : undefined, topics: t.once ? [] : t.topics.split('\n').map(x => x.trim()).filter(Boolean), days: t.once ? [] : t.days });
    if (o.note) { S.notes = notes().filter(n => n.id !== o.note); delete o.note; }
    if (t.id) {
      const x = task(t.id), listed = () => S.days[today].items.some(i => i.id === t.id), was = listed(), day = S.days[today], open = !was || E.isDone(day, day.items.find(i => i.id === t.id));
      const easier = o.type !== x.type || o.target < x.target;
      if (JSON.stringify(x.topics || []) !== JSON.stringify(o.topics)) o.shift = E.keepTopic(S, x, o.topics, today);
      Object.assign(x, o); E.sync(S, today);
      // Making the task easier or moving it doesn't open the apps sooner today.
      if (!open && (easier || !listed()) && (S.quiet || []).some(q => q.on && q.unlock === t.id)) { S.hold = { day: today, id: t.id }; toast('For opening apps early, this counts from tomorrow.'); }
    } else { o.id = E.uid(); o.start = waiting() ? S.created : today; S.tasks.push(o); if (S.days[today].pick) S.days[today].pick.push(o.id); }
    save(); close(); render(); if (N) { if (o.at) N.askNotify(); N.reschedule(); }
  },
  more: e => { const x = `data-id="${esc(e.id)}"`, d = S.days[viewKey], r = d && E.rec(d, e.id); const it = d && d.items.find(i => i.id === e.id); sheet(`<h2>${esc(task(e.id).name)}</h2>${it && E.editable(viewKey, today) && E.rec(d, e.id).n < E.target(it) ? row('complete', 'check', 'Mark as completed', x) : ''}${r && (r.n || r.tiny) && E.editable(viewKey, today) ? row('clear', 'arrow-counter-clockwise', 'Mark as not done', x) : ''}${waiting() ? '' : E.core(S, S.days[today].items).includes(e.id) ? row('extra', 'minus', 'Remove from main three', x + ' data-n="1"') : row('extra', 'h:target', 'Make it one of the main three', x)}${N ? row('pin', 'plus', 'Add to home screen', x) : ''}${row('askDel', 'trash', 'Remove task', x)}`); },
  extra: e => { const t = task(e.id); if (e.n) t.extra = true; else { t.extra = false; const items = S.days[today].items, big = E.core(S, items); items.filter(i => !big.includes(i.id) || (big[2] === i.id && i.id !== e.id && !big.includes(e.id))).forEach(i => { if (i.id !== e.id) task(i.id).extra = true; }); } save(); close(); render(); toast(e.n ? 'Removed from main three' : 'Now one of the main three'); },
  tiny: e => { setN(e.id, E.rec(S.days[viewKey], e.id).n, true); buzz(20); render(); }, less: e => { const r = E.rec(S.days[viewKey], e.id); setN(e.id, r.n - 1, r.tiny); render(); }, complete: e => { const d = S.days[viewKey], it = d && d.items.find(i => i.id === e.id); close(); if (!it) return; toast('Completed'); setN(e.id, Math.max(E.target(it), E.rec(d, e.id).n)); buzz(20); render(); }, clear: e => { close(); setN(e.id, 0); render(); },
  askDel: e => ask('Remove this task?', E.doneKeys(S, e.id).includes(today) ? 'You did it today, so it stays on the list until tomorrow. Every day keeps its record.' : 'It leaves your list from today. Earlier days keep their record.', 'del', 'Remove', `data-id="${esc(e.id)}"`), del: e => { task(e.id).end = today; page = null; if (fTask === e.id) fTask = null; save(); close(); render(); },
  mon: e => { const [y, m] = month.split('-').map(Number); month = E.fmt(new Date(y, m - 1 + +e.n, 1)).slice(0, 7); render(); },
  focusOn: e => { if (S.focus) { tab = 'focus'; page = null; render(); return toast('A timer is already running.'); } const d = S.days[today], it = d.items.find(i => i.id === e.id); S.blockOn = true; fTask = it.id; fMin = +e.m || leftMin(d, it) || 25; tab = 'focus'; page = null; render(); tryStart(); },
  fmin: e => { fMin = +e.m; render(); }, ftask: e => { fTask = fTask === e.id ? null : e.id; const it = fTask && S.days[today].items.find(i => i.id === fTask); if (it && it.type === 'time') { fMin = leftMin(S.days[today], it) || 25; } const c = document.querySelectorAll('.chips')[1], x = c.scrollLeft; render(); document.querySelectorAll('.chips')[1].scrollLeft = x; },
  fstart: () => { close(); tryStart(); }, nostart: () => launch(false), goNow: () => { clearInterval(goTimer); const b = page.block; fStart(b); },
  fpause: () => { const f = S.focus; if (f.paused != null) { f.end = Date.now() + f.paused; f.paused = null; } else f.paused = fLeft(); save(); guard(); render(); },
  fask: () => ask('End this session?', `${clock(fLeft())} left. The minutes so far are saved.`, 'fstop', 'End session', '', 'Keep going'), fstop: () => { close(); if (S.focus) fEnd(false); },
  blockOn: () => { if (!S.block || !S.block.length) return appSheet(); S.blockOn = !S.blockOn; save(); render(); }, apps: appSheet,
  pickApp: e => { const b = S.block || []; if (b.includes(e.p) && N && N.quietUntil()) return toast('You can remove apps after quiet time.'); S.block = b.includes(e.p) ? b.filter(x => x !== e.p) : [...b, e.p]; S.blockOn = S.block.length > 0; save(); appSheet(); }, grant: e => N && N.grant(e.k),
  pick: e => { const has = picks.includes(e.id); if (!has && picks.length >= 3) return toast('Three is enough for today.'); picks = has ? picks.filter(x => x !== e.id) : [...picks, e.id]; comeback(); },
  backGo: () => { const d = S.days[today]; d.pick = picks; d.back = true; picks = []; save(); close(); render(); }, backAll: () => { S.days[today].back = true; picks = []; save(); close(); render(); },
  rem: e => { const r = S.settings[e.k]; r.on = !r.on; save(); if (N) { if (r.on) N.askNotify(); N.reschedule(); } settings(); },
  times: timesSheet, atOff: e => setAt(e.id, ''),
  quiet: quietSheet, quietOn: e => { const q = quiet()[+e.i], p = perms(); if (!q.on && !(S.block && S.block.length && p.usage && p.overlay)) return toast('First start a focus timer once, to choose the apps and allow blocking.'); setQuiet(+e.i, { on: !q.on }); quietSheet(); },
  hard: () => { if (N) N.hardMoment(); buzz(40); page = { t: 'hard', until: N ? N.quietUntil() : '' }; render(); }, slip: () => { page.slip = true; render(); },
  startDate: () => sheet(`<h2>Start date</h2><p class="dim" style="margin-bottom:14px">Roz counts and blocks nothing before this day.</p><input class="in" type="date" id="sd" min="${today}" value="${waiting() ? S.created : today}" aria-label="Start date"><button class="btn" data-a="startSave">Save</button>`),
  startSave: () => { const k = $('#sd').value; if (!/^\d{4}-\d\d-\d\d$/.test(k) || k < today) return toast('Pick today or a later day.'); E.startOn(S, k); viewKey = today; tab = 'today'; page = null; save(); if (N) N.reschedule(); close(); render(); },
  pass: () => { const ok = N.quietPass(); close(); toast(!ok ? 'Both passes are used for now.' :'Blocked apps are open for 10 minutes.'); },
  startOne: () => { close(); A.tab({ t: 'today' }); },
  notes: noteSheet, park: () => write('Note it for later', S.focus ? 'Then go back to what you were doing.' : '', '', 'parkSave', 'Reply to that message'),
  parkSave: () => { const v = wrote(); if (!v) return toast('Write something first.'); S.notes = [...notes(), { id: E.uid(), text: v }]; save(); close(); render(); if (S.focus) toast('Noted. Back to it.'); else noteSheet(); },
  noteDel: e => { S.notes = notes().filter(n => n.id !== e.id); save(); render(); noteSheet(); },
  noteTask: e => { const n = notes().find(x => x.id === e.id); A.add(); Object.assign(draft, { name: n.text.slice(0, 60), once: true, note: n.id }); form(); },
  well: () => write('What went well?', 'One small thing is enough.', S.days[viewKey].well, 'wellSave', 'I opened the DSA sheet'), wellSave: () => { const v = wrote(), d = S.days[viewKey]; if (E.editable(viewKey, today)) { if (v) d.well = v; else delete d.well; } save(); close(); render(); },
  wells: () => sheet(`<h2>What went well</h2>${wellBox(true)}<button class="btn" data-a="close" style="position:sticky;bottom:0">Done</button>`), appSettings: () => N.appSettings(),
  next: e => write('Where will you start next time?', '', task(e.id).next, 'nextSave', 'Problem 3, try two pointers', 'Cancel', `data-id="${esc(e.id)}"`), nextSave: e => { const t = task(e.id); if (t) t.next = wrote(); save(); close(); render(); },
  auto: autoSheet, autoChoose: () => N.autoChoose(), autoNow: () => { toast('Saving'); N.autoNow(); }, autoOff: () => { N.autoOff(); autoSheet(); toast('Automatic backup is off. The file stays where it is.'); }, autoEvery: e => { N.autoEvery(+e.n); autoSheet(); },
  widget: () => sheet(`<h2>Add a widget</h2><p class="dim">Tap a widget to tick a task or start its timer. Roz stays closed.</p>${S.tasks.filter(current).map(t => `<button class="row" data-a="pin" data-id="${esc(t.id)}" style="min-height:64px">${tile(t)}<span>${esc(t.name)}</span>${ic('plus')}</button>`).join('')}<button class="row" data-a="pin" data-id="#hard" style="min-height:64px"><span class="tile" style="--c:${COL[3]}">${ic('h:heart')}</span><span>Hard moment<br><small class="dim sm">Closes your blocked apps for 15 minutes</small></span>${ic('plus')}</button><button class="row" data-a="pin" data-id="" style="min-height:64px"><span class="tile" style="--c:${COL[1]}">${ic('f:check-circle')}</span><span>Today's list</span>${ic('plus')}</button><button class="btn" data-a="close">Done</button>`, 'widget'),
  pin: e => N.pinWidget(e.id),
  backup: () => { const j = JSON.stringify(E.pack(S, today)), n = `roz-backup-${today}.json`; if (N) N.exportFile(n, j); else { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([j], { type: 'application/json' })); a.download = n; a.click(); } },
  restore: () => { if (N) N.importFile(); else { const i = document.createElement('input'); i.type = 'file'; i.onchange = async () => window.rozImport(await i.files[0].text()); i.click(); } },
  doRestore: () => { if (!incoming) return;
    const was = S; S = incoming; S.focus = null; incoming = null;
    // As with any change to quiet times, what the backup says about them starts tomorrow.
    if (was.created <= today && (was.quiet || []).some(q => q.on)) {
      const next = (S.quietNext && S.quietNext.q) || S.quiet || was.quiet.map(q => Object.assign({}, q, { on: false }));
      S.quiet = was.quiet; delete S.quietNext; if (JSON.stringify(next) !== JSON.stringify(S.quiet)) S.quietNext = { day: E.addDays(today, 1), q: next };
      S.block = [...new Set([...(was.block || []), ...(S.block || [])])]; if (was.hold) S.hold = was.hold;
    }
    viewKey = today; page = null; save(); guard(); if (N) N.reschedule(); close(); render(); toast('Backup restored'); greet(); }
};
function rollover() { const k = E.dayKey(); if (k === today) return; today = viewKey = k; picks = []; page = null; close(); endStale(); save(); render(); greet(); }
/* ---------- Hold a task and slide it to a new place ---------- */
let hold = 0, drag = null, swipe = null, from = null, dropped = 0;
const sorts = () => [...document.querySelectorAll('#view .it[data-s]')];
function dragMove(y) {
  const { el, v } = drag, at = drag.top + y - drag.y + v.scrollTop - drag.sc;
  drag.now = y;
  for (;;) {
    const p = el.previousElementSibling, n = el.nextElementSibling;
    const slide = (s, px) => s.animate([{ transform: `translateY(${px}px)` }, { transform: 'none' }], 140);
    if (p && p.dataset.s && at < p.offsetTop + p.offsetHeight / 2) { el.after(p); slide(p, -el.offsetHeight); buzz(8); }
    else if (n && n.dataset.s && at + el.offsetHeight > n.offsetTop + n.offsetHeight / 2) { el.before(n); slide(n, el.offsetHeight); buzz(8); }
    else break;
  }
  el.style.transform = `translateY(${at - el.offsetTop}px)`;
}
function dragScroll() {
  if (!drag) return;
  const r = drag.v.getBoundingClientRect(), y = drag.now, s = y < r.top + 80 ? -8 : y > r.bottom - 80 ? 8 : 0, was = drag.v.scrollTop;
  if (s && drag.moved) { drag.v.scrollTop += s; if (drag.v.scrollTop !== was) dragMove(y); }
  requestAnimationFrame(dragScroll);
}
function holdStart(t, x, y) {
  clearTimeout(hold); from = null;
  const el = !page && !drag && !swipe && t.closest && t.closest('#view .it[data-s], #view .it[data-w]');
  if (!el) return;
  from = { x, y, el };
  if (el.dataset.s) hold = setTimeout(() => { if (!el.isConnected || page || !$('#sheet').hidden) return; const v = $('#view'); drag = { el, v, y, now: y, top: el.offsetTop, sc: v.scrollTop, moved: false }; el.classList.add('drag'); buzz(30); requestAnimationFrame(dragScroll); }, 380);
}
function holdMove(x, y) {
  if (drag) { drag.moved = true; dragMove(y); return true; }
  if (swipe) {
    const dx = Math.max(0, x - swipe.x), go = dx > 96;
    if (go !== swipe.go) { swipe.go = go; swipe.el.classList.toggle('past', go); if (go) buzz(15); }
    swipe.el.style.setProperty('--dx', dx + 'px');
    return true;
  }
  if (from && from.el.dataset.w && x - from.x > 12 && x - from.x > 1.5 * Math.abs(y - from.y)) {
    clearTimeout(hold); swipe = { el: from.el, x: from.x, go: false }; from = null;
    swipe.el.insertAdjacentHTML('afterbegin', `<span class="swk">${ic('check')}</span>`); swipe.el.classList.add('swp');
    return holdMove(x, y);
  }
  if (from && Math.hypot(x - from.x, y - from.y) > 10) { clearTimeout(hold); from = null; }
  return false;
}
function holdEnd(cancelled) {
  clearTimeout(hold); from = null;
  if (swipe) {
    const { el, go } = swipe; swipe = null; dropped = Date.now();
    el.classList.remove('swp', 'past'); const k = el.querySelector('.swk'); if (k) k.remove();
    if (go && !cancelled && el.isConnected) tap(el.dataset.w);
    return true;
  }
  if (!drag) return false;
  const { el } = drag; drag = null; dropped = Date.now();
  el.classList.remove('drag'); el.style.transform = '';
  if (!el.isConnected) return true;
  // The shown tasks trade places among themselves; hidden ones keep theirs.
  const ids = sorts().map(e => e.dataset.s), set = new Set(ids), by = new Map(S.tasks.map(t => [t.id, t]));
  S.tasks = S.tasks.map(t => set.has(t.id) ? by.get(ids.shift()) : t);
  save();
  return true;
}
document.addEventListener('touchstart', ev => { if (ev.touches.length > 1) holdEnd(true); else holdStart(ev.target, ev.touches[0].clientX, ev.touches[0].clientY); }, { passive: true });
document.addEventListener('touchmove', ev => { if (holdMove(ev.touches[0].clientX, ev.touches[0].clientY) && ev.cancelable) ev.preventDefault(); }, { passive: false });
document.addEventListener('touchend', ev => { if (holdEnd() && ev.cancelable) ev.preventDefault(); }, { passive: false });
document.addEventListener('touchcancel', () => holdEnd(true));
document.addEventListener('pointerdown', ev => { if (ev.pointerType === 'mouse' && ev.button === 0) holdStart(ev.target, ev.clientX, ev.clientY); });
document.addEventListener('pointermove', ev => { if (ev.pointerType === 'mouse') holdMove(ev.clientX, ev.clientY); });
document.addEventListener('pointerup', ev => { if (ev.pointerType === 'mouse') holdEnd(); });
document.addEventListener('contextmenu', ev => { if (ev.target.closest('.it[data-s]')) ev.preventDefault(); });

document.addEventListener('click', ev => { if (Date.now() - dropped < 300) return; const b = ev.target.closest('[data-a]'); rollover(); if (b && b.isConnected && !b.disabled) A[b.dataset.a](b.dataset); });
document.addEventListener('input', ev => { const f = ev.target.dataset.f; if (f && draft) draft[f] = ev.target.value; });
document.addEventListener('change', ev => { const q = ev.target.dataset.q; if (q && (ev.target.dataset.k === 'unlock' || /^\d\d:\d\d$/.test(ev.target.value))) { setQuiet(+q, { [ev.target.dataset.k]: ev.target.value }); quietSheet(); } const at = ev.target.dataset.at; if (at && /^(\d\d:\d\d)?$/.test(ev.target.value)) setAt(at, ev.target.value); const k = ev.target.dataset.time; if (k && /^\d\d:\d\d$/.test(ev.target.value)) { S.settings[k].time = ev.target.value; save(); if (N) N.reschedule(); } });
document.addEventListener('keydown', ev => { if (ev.key === 'Escape') window.rozBack(); });
$('#shade').addEventListener('click', () => window.rozBack());
document.addEventListener('visibilitychange', () => { if (document.hidden) return; rollover(); tick(); if (sheetName === 'perm') { const p = perms(); if (starting && p.usage && p.overlay) launch(); else permSheet(); } else if (tab === 'focus' && $('#sheet').hidden) render(); });
// A short wait before a pass. Most urges to open an app are gone by then.
let passTimer;
function waitPass(left) {
  let n = 10; clearInterval(passTimer);
  passTimer = setInterval(() => {
    const b = sheetName === 'blocked' && $('#wait'); if (!b) return clearInterval(passTimer);
    if (--n > 0) { b.textContent = `Wait ${n} second${n === 1 ? '' : 's'}`; return; }
    clearInterval(passTimer); b.disabled = false; b.textContent = `I need it for 10 minutes (${left} left)`;
  }, 1000);
}
// Native calls this when a blocked app was opened.
window.rozBlocked = name => {
  const until = N ? N.quietUntil() : '', left = N && !N.hardOn() ? N.passesLeft() : 0;
  if (until && !S.focus) { page = null; tab = 'today'; viewKey = today; if (!$('#sheet').hidden) close(); render(); sheet(`<h2>${esc(name)} is closed until ${esc(until)}</h2><p class="dim">What did you want to do there? If it was just a habit, do one small thing here first.</p><button class="btn" data-a="startOne">Do one task</button>${left ? `<button class="btn n" data-a="pass" id="wait" disabled>Wait 10 seconds</button>` : ''}`, 'blocked'); if (left) waitPass(left); return; }
  page = null; tab = 'focus'; if (!$('#sheet').hidden) close(); render(); toast(`${name} is blocked. If you need it, note it for later.`); };
setInterval(rollover, 20000); setInterval(tick, 500);
endStale(); save(); if (S.focus) { tab = 'focus'; if (fLeft() > 0) guard(); }
render(); if (S.focus) tick(); greet(); window.rozOpen();
})();
