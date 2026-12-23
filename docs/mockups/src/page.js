const I = {
  send: '<rect x="2.5" y="3.5" width="19" height="13.5" rx="2.5"/><path d="M8 21h8M12 17v4M12 13.5V7.5M9.2 10 12 7.2l2.8 2.8"/>',
  feather: '<path d="M12.7 19a2 2 0 0 0 1.4-.6l6.2-6.2a6 6 0 0 0-8.5-8.5L5.6 9.9A2 2 0 0 0 5 11.300V18a1 1 0 0 0 1 1z"/><path d="M16 8 2 22M17.500 15H9"/>',
  check: '<path d="m5 12.500 4.500 4.500L19 7.500"/>',
  feed: '<rect x="3.500" y="3.500" width="7" height="7" rx="1.500"/><rect x="13.500" y="3.500" width="7" height="7" rx="1.500"/><rect x="3.500" y="13.500" width="7" height="7" rx="1.500"/><rect x="13.500" y="13.500" width="7" height="7" rx="1.500"/>',
  folder: '<path d="M3 7.500a2 2 0 0 1 2-2h4l2 2.500h8a2 2 0 0 1 2 2v7.500a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  star: '<path d="m12 3.500 2.600 5.400 5.900.8-4.300 4.100 1.050 5.900L12 16.900l-5.250 2.800 1.050-5.900L3.500 9.700l5.900-.8z"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  pc: '<rect x="2.500" y="3.500" width="19" height="13.500" rx="2.500"/><path d="M8 21h8M12 17v4"/>',
  x: '<path d="M6 6l12 12M18 6 6 18"/>',
  zoom: '<path d="M14.500 4H20v5.500M20 4l-7 7M9.500 20H4v-5.500M4 20l7-7"/>',
  trash: '<path d="M4 7h16M9 7V4.500h6V7M6.500 7l1 13h9l1-13"/>',
  photo: '<rect x="3" y="4" width="18" height="16" rx="2.500"/><circle cx="8.700" cy="9.500" r="1.700"/><path d="m4 18 5.500-5 3.500 3 3-2.500 4.500 4"/>',
};
const icon = (name) => `<svg viewBox="0 0 24 24" aria-hidden="true">${I[name]}</svg>`;

const VARIANTS = {
  A: { name: 'А. Тихий', hint: 'Обычная галерея, всё под большим пальцем', cols: 4 },
  B: { name: 'Б. Док', hint: 'Панель сначала про вкладки, потом про отправку', cols: 3 },
  C: { name: 'В. Карманы', hint: 'Видно, что уйдёт как есть, а что лёгким', cols: 3 },
};
const PALETTES = { amber: 'Янтарь', lime: 'Лайм', tomato: 'Томат', cherry: 'Вишня', ultra: 'Ультрамарин' };
const TABS = { feed: ['Лента', 'feed'], albums: ['Альбомы', 'folder'], fav: ['Избранное', 'star'] };
const DESKS = { home: 'Рабочий стол домашнего компа', work: 'Рабочий стол ноута' };
const PCS = { home: 'Домашний', work: 'Рабочий ноут' };
const HOLD = 380;

const $ = (sel) => document.querySelector(sel);
const stage = $('.stage'), phone = $('.phone'), feed = $('.feed'), dock = $('.dock'), topBar = $('.top');
const pop = $('.pop'), viewer = $('.viewer'), board = $('.board'), chip = $('.chip');

const state = {
  variant: 'A', tab: 'feed', album: null, lite: false, pc: 'home', last: null,
  sel: new Map(), fav: new Set(['Камера', 'Скриншоты']), boards: { home: [], work: [] },
};
if (!getComputedStyle(document.documentElement).getPropertyValue('--background').trim()) document.documentElement.classList.add('solo');

const mode = () => (state.lite ? 'lite' : 'full');
const weight = (p, m) => (m === 'full' ? p.mb : p.dur ? p.mb * 0.12 : Math.min(p.mb, 0.4 + p.mb * 0.06));
const total = () => [...state.sel].reduce((sum, [id, m]) => sum + weight(PHOTOS[id], m), 0);
const num = (v, digits) => v.toFixed(digits).replace('.', ',');
const size = (mb) => (mb >= 1000 ? `${num(mb / 1024, 1)} ГБ` : `${num(mb, mb < 10 ? 1 : 0)} МБ`);

function visible() {
  if (state.album) return PHOTOS.filter((p) => p.album === state.album);
  if (state.tab === 'fav') return PHOTOS.filter((p) => state.fav.has(p.album));
  return PHOTOS;
}

/* Разметка */
const tabs = (label) => Object.entries(TABS)
  .map(([id, [name, ico]]) => `<button data-tab="${id}" aria-label="${name}">${label ? name : icon(ico)}</button>`).join('');
const sendButton = (inner = '') => `<button class="send" aria-label="Отправить"><span class="ico">${icon('send')}</span>${inner}<span class="kg"></span></button>`;
const liteButton = `<button class="lite" aria-label="Сжатие" title="Сжатие">${icon('feather')}</button>`;
const pocket = (m, name, ico) => `<button class="pocket" data-mode="${m}" aria-label="${name}"><span class="name">${icon(ico)}${name}</span><span class="fan"></span></button>`;

const CHROME = {
  A: {
    top: () => `<button class="pc" aria-label="Выбрать комп"><span class="to"></span>${icon('down')}</button>`,
    dock: () => `<div class="tabs">${tabs()}</div>${liteButton}${sendButton()}`,
  },
  B: {
    top: () => '',
    dock: () => `<div class="layer idle tabs">${tabs(true)}</div>
      <div class="layer act"><button class="clear" aria-label="Снять выделение">${icon('x')}</button>${liteButton}${sendButton('<span class="to"></span>')}</div>`,
  },
  C: {
    top: () => `<div class="tabs">${tabs(true)}</div><button class="pc" aria-label="Выбрать комп">${icon('pc')}</button>`,
    dock: () => pocket('full', 'Оригинал', 'photo') + pocket('lite', 'Лёгкие', 'feather') + sendButton(),
  },
};

const tile = (p) => `<button class="tile" data-id="${p.id}" aria-label="${p.dur ? 'Видео' : 'Фото'} ${p.id + 1}"><img src="${IMG[p.img]}" alt="" draggable="false">
  <span class="mark"></span>${p.dur ? `<span class="dur">${p.dur}</span>` : ''}<span class="zoom">${icon('zoom')}</span></button>`;

function renderFeed() {
  if (state.tab === 'albums' && !state.album) {
    feed.innerHTML = `<div class="albums">${ALBUMS.map((name) => {
      const cover = PHOTOS.find((p) => p.album === name);
      return `<div class="album"><button class="cover" data-album="${name}"><img src="${IMG[cover.img]}" alt="" draggable="false">${name}</button>
        <button class="fav" data-fav="${name}" aria-label="В избранное" aria-pressed="${state.fav.has(name)}">${icon('star')}</button></div>`;
    }).join('')}</div>`;
    return;
  }
  const list = visible();
  const days = DAYS.map((d, i) => ({ ...d, i, items: list.filter((p) => p.day === i) })).filter((d) => d.items.length);
  feed.innerHTML = days.length ? days.map((d) => `<section data-day="${d.i}">
    <button class="day" data-day="${d.i}">${state.variant === 'C' ? `<b>${d.num}</b>${d.short}` : d.name}</button>
    <div class="grid">${d.items.map(tile).join('')}</div></section>`).join('')
    : '<p class="nothing">Отметь звездой альбомы, и их фото появятся здесь</p>';
}

function renderChrome() {
  stage.dataset.variant = state.variant;
  topBar.innerHTML = CHROME[state.variant].top();
  dock.innerHTML = CHROME[state.variant].dock();
}

function paintTiles() {
  feed.querySelectorAll('.tile').forEach((el) => {
    const m = state.sel.get(+el.dataset.id);
    if (el.dataset.sel !== m) {
      if (m) { el.dataset.sel = m; el.querySelector('.mark').innerHTML = icon(m === 'lite' ? 'feather' : 'check'); }
      else delete el.dataset.sel;
    }
    el.setAttribute('aria-pressed', Boolean(m));
    el.classList.toggle('last', Boolean(m) && state.last === +el.dataset.id);
  });
}

function paintPockets() {
  dock.querySelectorAll('.pocket').forEach((el) => {
    const ids = [...state.sel].filter(([, m]) => m === el.dataset.mode).map(([id]) => id);
    el.setAttribute('aria-pressed', el.dataset.mode === mode());
    el.classList.toggle('full', ids.length > 0);
    const key = ids.join();
    if (el.dataset.key === key) return;
    el.dataset.key = key;
    el.querySelector('.fan').innerHTML = ids.slice(-3)
      .map((id, i) => `<img src="${IMG[PHOTOS[id].img]}" alt="" style="--r:${(i - 1) * 7}deg">`).join('') + (ids.length > 3 ? `<span>${ids.length}</span>` : '');
  });
}

function paint() {
  const has = state.sel.size > 0;
  paintTiles();
  paintPockets();
  const send = dock.querySelector('.send');
  send.classList.toggle('on', has);
  send.setAttribute('aria-disabled', !has);
  if (has) send.querySelector('.kg').textContent = size(total());
  dock.querySelector('.lite')?.setAttribute('aria-pressed', state.lite);
  dock.querySelector('.idle')?.toggleAttribute('inert', has);
  dock.querySelector('.act')?.toggleAttribute('inert', !has);
  phone.querySelectorAll('.to').forEach((el) => { el.textContent = PCS[state.pc]; });
  phone.querySelectorAll('[data-tab]').forEach((el) => el.setAttribute('aria-pressed', el.dataset.tab === state.tab));
}

function renderBoard() {
  const items = state.boards[state.pc];
  $('.pc-name').textContent = DESKS[state.pc];
  $('.desk').classList.toggle('work', state.pc === 'work');
  board.classList.toggle('full', items.length > 0);
  board.innerHTML = items.length ? `<div class="cells">${items.map((it) => `<button class="cell" data-key="${it.key}" data-note="Скопировано" aria-label="Скопировать"><img src="${IMG[PHOTOS[it.id].img]}" alt=""></button>`).join('')}</div>
    <div class="tools"><button data-tool="folder" aria-label="Открыть папку" title="Открыть папку">${icon('folder')}</button><button data-tool="clear" aria-label="Очистить" title="Очистить">${icon('trash')}</button></div>` : '';
}

function renderPickers() {
  $('.variants').innerHTML = Object.entries(VARIANTS).map(([id, v]) => `<button data-v="${id}" aria-pressed="${id === state.variant}"><b>${v.name}</b><span>${v.hint}</span></button>`).join('');
  $('.palettes').innerHTML = Object.entries(PALETTES).map(([id, name]) => `<button data-p="${id}" aria-pressed="${id === stage.dataset.palette}"><i data-palette="${id}"></i>${name}</button>`).join('');
}

/* Выделение */
function tap(id) {
  if (state.sel.get(id) === mode()) state.sel.delete(id);
  else state.sel.set(id, mode());
  state.last = id;
  paint();
}

function layout() {
  const cols = VARIANTS[state.variant].cols, rows = new Map();
  let row = -1;
  feed.querySelectorAll('.grid').forEach((grid) => [...grid.children].forEach((el, i) => {
    if (i % cols === 0) row += 1;
    rows.set(+el.dataset.id, row);
  }));
  return rows;
}

// В пределах ряда берём от точки до точки, при уходе вниз или вверх — целые ряды.
function range(from, to, rows) {
  const ids = [...rows.keys()], a = rows.get(from), b = rows.get(to);
  if (a === b) {
    const [lo, hi] = [ids.indexOf(from), ids.indexOf(to)].sort((x, y) => x - y);
    return ids.slice(lo, hi + 1);
  }
  return ids.filter((id) => rows.get(id) >= Math.min(a, b) && rows.get(id) <= Math.max(a, b));
}

const dayIds = (day) => visible().filter((p) => p.day === day).map((p) => p.id);
function addDay(day) {
  const ids = dayIds(day), fresh = ids.filter((id) => !state.sel.has(id));
  if (fresh.length) fresh.forEach((id) => state.sel.set(id, mode()));
  else ids.forEach((id) => state.sel.delete(id));
  state.last = null;
  paint();
}
function onlyDay(day) {
  state.sel = new Map(dayIds(day).map((id) => [id, mode()]));
  state.last = null;
  paint();
}

let press = null, muteClick = false, lastDayTap = { day: null, at: 0 };

function startDrag() {
  clearTimeout(press.timer);
  Object.assign(press, { drag: true, base: new Map(state.sel), rows: layout() });
  muteClick = true;
  dragTo(press.id);
  edgeScroll();
}
function dragTo(id) {
  if (press.to === id) return;
  press.to = id;
  state.sel = new Map(press.base);
  range(press.id, id, press.rows).forEach((x) => state.sel.set(x, mode()));
  state.last = null;
  paint();
}
function dragPoint() {
  const el = document.elementFromPoint(press.x, press.y)?.closest('.tile');
  if (el) dragTo(+el.dataset.id);
}
function edgeScroll() {
  if (!press?.drag) return;
  const box = feed.getBoundingClientRect();
  const step = press.y > box.bottom - 120 ? 5 : press.y < box.top + 50 ? -5 : 0;
  if (step) { feed.scrollTop += step; dragPoint(); }
  requestAnimationFrame(edgeScroll);
}

feed.addEventListener('pointerdown', (e) => {
  muteClick = false;
  const t = e.target.closest('.tile'), day = e.target.closest('.day');
  if (e.button || (!t && !day) || e.target.closest('.zoom')) return;
  press = { x: e.clientX, y: e.clientY, x0: e.clientX, y0: e.clientY, id: t && +t.dataset.id, mouse: e.pointerType === 'mouse' };
  press.timer = setTimeout(() => {
    if (t) startDrag();
    else { muteClick = true; onlyDay(+day.dataset.day); }
  }, HOLD);
});
addEventListener('pointermove', (e) => {
  if (!press) return;
  press.x = e.clientX; press.y = e.clientY;
  if (press.drag) return dragPoint();
  if (Math.hypot(press.x - press.x0, press.y - press.y0) < 8) return;
  if (press.mouse && press.id !== null) { startDrag(); dragPoint(); }
  else clearTimeout(press.timer);
});
const endPress = () => { if (press) clearTimeout(press.timer); press = null; };
addEventListener('pointerup', endPress);
addEventListener('pointercancel', endPress);
feed.addEventListener('touchmove', (e) => { if (press?.drag) e.preventDefault(); }, { passive: false });
phone.addEventListener('contextmenu', (e) => e.preventDefault());

feed.addEventListener('click', (e) => {
  if (muteClick) { muteClick = false; return; }
  const zoom = e.target.closest('.zoom'), t = e.target.closest('.tile'), day = e.target.closest('.day');
  const cover = e.target.closest('[data-album]'), fav = e.target.closest('[data-fav]');
  if (zoom) return openViewer(t);
  if (t) return tap(+t.dataset.id);
  if (day) {
    const id = +day.dataset.day, double = lastDayTap.day === id && e.timeStamp - lastDayTap.at < 380;
    lastDayTap = double ? { day: null, at: 0 } : { day: id, at: e.timeStamp };
    if (double) addDay(id);
  }
  if (cover) { state.album = cover.dataset.album; renderFeed(); feed.scrollTop = 0; paint(); }
  if (fav) {
    const name = fav.dataset.fav;
    if (!state.fav.delete(name)) state.fav.add(name);
    fav.setAttribute('aria-pressed', state.fav.has(name));
  }
});

let chipTimer;
feed.addEventListener('scroll', () => {
  const first = [...feed.querySelectorAll('section')].findLast((s) => s.offsetTop <= feed.scrollTop + 60);
  if (!first) return;
  chip.textContent = DAYS[first.dataset.day].name;
  chip.classList.toggle('show', feed.scrollTop > 40);
  clearTimeout(chipTimer);
  chipTimer = setTimeout(() => chip.classList.remove('show'), 800);
}, { passive: true });

/* Просмотр */
function openViewer(t) {
  const from = t.getBoundingClientRect(), box = phone.getBoundingClientRect();
  viewer.innerHTML = `<img src="${t.querySelector('img').src}" alt="Фото крупно">`;
  viewer.hidden = false;
  const dx = from.left + from.width / 2 - (box.left + box.width / 2), dy = from.top + from.height / 2 - (box.top + box.height / 2);
  viewer.animate([{ backgroundColor: 'transparent' }, {}], { duration: 220 });
  viewer.firstChild.animate([{ transform: `translate(${dx}px,${dy}px) scale(${from.width / box.width})` }, {}], { duration: 280, easing: 'cubic-bezier(.2,.8,.3,1)' });
}
viewer.addEventListener('click', () => { viewer.hidden = true; });

/* Подробности и выбор компа */
function openPop(fromTop) {
  const counts = [...state.sel.values()].reduce((c, m) => ({ ...c, [m]: c[m] + 1 }), { full: 0, lite: 0 });
  const detail = [counts.full && `Как есть: ${counts.full}`, counts.lite && `лёгких: ${counts.lite}`].filter(Boolean).join(', ');
  pop.classList.toggle('from-top', fromTop);
  pop.innerHTML = (detail && !fromTop ? `<p>${detail[0].toUpperCase()}${detail.slice(1)}</p>` : '')
    + Object.entries(PCS).map(([id, name]) => `<button data-pc="${id}">${name}${id === state.pc ? icon('check') : ''}</button>`).join('');
  pop.hidden = false;
}
pop.addEventListener('click', (e) => {
  const pc = e.target.closest('[data-pc]');
  if (!pc) return;
  state.pc = pc.dataset.pc;
  pop.hidden = true;
  paint();
  renderBoard();
});
addEventListener('pointerdown', (e) => { if (!e.target.closest('.pop,.pc')) pop.hidden = true; });
addEventListener('keydown', (e) => { if (e.key === 'Escape') { pop.hidden = true; viewer.hidden = true; } });

let sendTimer, held = false;
dock.addEventListener('pointerdown', (e) => {
  held = false;
  if (e.target.closest('.send')) sendTimer = setTimeout(() => { held = true; openPop(false); }, HOLD);
});
['pointerup', 'pointerleave', 'pointercancel'].forEach((name) => dock.addEventListener(name, () => clearTimeout(sendTimer)));

phone.addEventListener('click', (e) => {
  const tab = e.target.closest('[data-tab]'), pk = e.target.closest('.pocket');
  if (tab) {
    Object.assign(state, { tab: tab.dataset.tab, album: null });
    renderFeed(); feed.scrollTop = 0; paint();
  }
  if (e.target.closest('.lite')) { state.lite = !state.lite; paint(); }
  if (pk) { state.lite = pk.dataset.mode === 'lite'; paint(); }
  if (e.target.closest('.clear')) { state.sel.clear(); paint(); }
  if (e.target.closest('.pc')) { if (pop.hidden) openPop(true); else pop.hidden = true; }
  if (e.target.closest('.send') && !held && state.sel.size) sendAll();
  held = false;
});

/* Отправка: фото перелетают на доску */
let key = 0;
function sendAll() {
  const box = feed.getBoundingClientRect();
  const sent = [...state.sel.keys()].map((id) => {
    const from = feed.querySelector(`.tile[data-id="${id}"]`)?.getBoundingClientRect();
    return { id, key: ++key, from: from && from.bottom > box.top && from.top < box.bottom ? from : null };
  });
  state.boards[state.pc].unshift(...sent.map(({ id, key: k }) => ({ id, key: k })));
  Object.assign(state, { lite: false, last: null });
  state.sel.clear();
  paint();
  renderBoard();
  const fallback = dock.querySelector('.send').getBoundingClientRect();
  const deskBox = board.getBoundingClientRect();
  sent.slice(0, 14).forEach((s, i) => fly(s, s.from ?? fallback, deskBox, i));
  if (sent.length === 1) note(sent[0].key, 'В буфере, жми Ctrl+V', 2600, 620);
}
function fly(item, from, deskBox, i) {
  const cell = board.querySelector(`[data-key="${item.key}"]`), to = cell.getBoundingClientRect();
  if (to.top > deskBox.bottom || matchMedia('(prefers-reduced-motion:reduce)').matches) return;
  const img = Object.assign(new Image(), { src: IMG[PHOTOS[item.id].img], className: 'fly', alt: '' });
  Object.assign(img.style, { left: `${to.left}px`, top: `${to.top}px`, width: `${to.width}px`, height: `${to.height}px` });
  cell.style.visibility = 'hidden';
  stage.append(img);
  img.animate(
    [{ transform: `translate(${from.left - to.left}px,${from.top - to.top}px) scale(${from.width / to.width},${from.height / to.height})` }, { transform: 'none' }],
    { duration: 520, delay: i * 35, easing: 'cubic-bezier(.3,.7,.2,1)', fill: 'backwards' },
  ).finished.finally(() => { img.remove(); cell.style.visibility = ''; });
}
function note(k, text, ms, delay = 0) {
  setTimeout(() => {
    const cell = board.querySelector(`[data-key="${k}"]`);
    if (!cell) return;
    cell.dataset.note = text;
    cell.classList.add('note');
    setTimeout(() => cell.classList.remove('note'), ms);
  }, delay);
}
board.addEventListener('click', (e) => {
  const cell = e.target.closest('.cell'), tool = e.target.closest('[data-tool]')?.dataset.tool;
  if (cell) note(cell.dataset.key, 'Скопировано', 1200);
  if (tool === 'clear') { state.boards[state.pc] = []; renderBoard(); }
});

/* Переключатели макета и палитры */
$('.variants').addEventListener('click', (e) => {
  const b = e.target.closest('[data-v]');
  if (!b) return;
  Object.assign(state, { variant: b.dataset.v });
  pop.hidden = true;
  renderChrome(); renderFeed(); paint(); renderPickers();
});
$('.palettes').addEventListener('click', (e) => {
  const b = e.target.closest('[data-p]');
  if (!b) return;
  stage.dataset.palette = b.dataset.p;
  renderPickers();
});

renderPickers(); renderChrome(); renderFeed(); paint(); renderBoard();
