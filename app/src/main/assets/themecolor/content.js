(function () {
  'use strict';
  if (window.__hripsThemeColor) return;
  window.__hripsThemeColor = true;

  var APP = 'hripsThemeColor';
  var MAX_SENDS = 60;     // после стольких смен цвета сообщаем реже: сайт с анимацией фона не должен грузить телефон
  var SLOW_GAP = 2000;
  var sent = 0;
  var last = null;
  var timer = null;
  var lastRun = 0;
  var MIN_GAP = 500;      // после первых секунд проверка (getComputedStyle, elementFromPoint) не чаще двух раз в секунду
  var born = Date.now();

  // Замеры (elementFromPoint, getComputedStyle) заставляют движок досчитать раскладку немедленно. До первой отрисовки
  // это задерживало бы саму страницу, поэтому начинаем после неё, а дальше меряем сразу после кадра: раскладка уже готова.
  var painted = false;
  function afterFrame(fn) { requestAnimationFrame(function () { setTimeout(fn, 0); }); }

  // Любую запись цвета CSS (имя, hsl, hex, rgb) приводим к rgb через canvas: временные элементы в странице
  // запускали бы наш же MutationObserver по кругу.
  var ctx = null;
  function parse(value) {
    if (!value) return null;
    try {
      var m = value.match(/^\s*rgba?\(([^)]+)\)\s*$/i);
      var p;
      if (m) {
        p = m[1].split(/[ ,/]+/).filter(Boolean).map(parseFloat);
      } else {
        if (!ctx) ctx = document.createElement('canvas').getContext('2d');
        ctx.fillStyle = '#000001';
        ctx.fillStyle = String(value).trim();
        var c = ctx.fillStyle;                    // '#rrggbb' или 'rgba(r, g, b, a)'
        if (c === '#000001' && !/^#?000001$/i.test(String(value).trim())) return null;   // запись не распознана
        if (c.charAt(0) === '#') {
          p = [parseInt(c.slice(1, 3), 16), parseInt(c.slice(3, 5), 16), parseInt(c.slice(5, 7), 16), 1];
        } else {
          var q = c.match(/rgba?\(([^)]+)\)/);
          if (!q) return null;
          p = q[1].split(/[ ,/]+/).filter(Boolean).map(parseFloat);
        }
      }
      var a = p.length > 3 ? p[3] : 1;
      if (!(a >= 0.5)) return null;               // прозрачный: цвета нет
      return [Math.round(p[0]), Math.round(p[1]), Math.round(p[2])];
    } catch (e) { return null; }
  }

  function hex(rgb) {
    return '#' + rgb.map(function (v) { return ('0' + Math.max(0, Math.min(255, v)).toString(16)).slice(-2); }).join('');
  }

  // meta theme-color: тег с подходящим media важнее тега без media. Нужен лишь запасным вариантом:
  // шапка должна быть продолжением страницы, а не цветом из meta, который сайты часто выбирают как «акцент».
  function fromMeta() {
    var metas;
    try { metas = document.querySelectorAll('meta[name="theme-color" i]'); } catch (e) { return null; }
    var plain = null;
    for (var i = 0; i < metas.length; i++) {
      var media = metas[i].getAttribute('media');
      var content = metas[i].getAttribute('content');
      if (!content) continue;
      if (!media) { if (!plain) plain = content; continue; }
      try { if (window.matchMedia(media).matches) { var c = parse(content); if (c) return c; } } catch (e) {}
    }
    return plain ? parse(plain) : null;
  }

  // Первый непрозрачный фон от элемента вверх по родителям.
  // seen живёт один замер: у точек внизу экрана почти все родители общие.
  var seen = null;
  function opaqueBg(el) {
    var path = [];
    var found = null;
    while (el && el.nodeType === 1) {
      if (seen && seen.has(el)) { found = seen.get(el); break; }
      path.push(el);
      try {
        found = parse(getComputedStyle(el).backgroundColor);
        if (found) break;
      } catch (e) {}
      el = el.parentElement;
    }
    if (seen) path.forEach(function (p) { seen.set(p, found); });
    return found;
  }

  // Что реально нарисовано у верхнего края окна: шапка сайта, если она там есть, иначе фон страницы.
  // Ищем по точке посередине, у самого верха: так шапка продолжает страницу без шва.
  function fromTop() {
    try {
      var w = window.innerWidth || document.documentElement.clientWidth || 0;
      // Под стеклянной шапкой: в начале страницы смотрим на первый ряд под ней, дальше на то, что за её кнопками.
      var y = head > 0 ? (scrollTop() < head / 2 ? head - scrollTop() + 1 : head / 2) : 1;
      return opaqueBg(document.elementFromPoint(Math.max(1, Math.floor(w / 2)), Math.max(1, Math.floor(y))));
    } catch (e) { return null; }
  }

  // Что под нижней панелью: три точки у нижнего края окна. Берём преобладающую яркость,
  // чтобы стеклянные капсулы были светлыми на светлом сайте и тёмными на тёмном.
  function lum(c) { return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]; }
  function fromBottom() {
    try {
      var w = window.innerWidth || document.documentElement.clientWidth || 0;
      var h = window.innerHeight || document.documentElement.clientHeight || 0;
      if (!w || !h) return null;
      var y = Math.max(1, h - 28);
      var found = [];
      [0.15, 0.5, 0.85].forEach(function (f) {
        var c = opaqueBg(document.elementFromPoint(Math.floor(w * f), y));
        if (c) found.push(c);
      });
      if (!found.length) return null;
      found.sort(function (a, b) { return lum(a) - lum(b); });
      return found[Math.floor(found.length / 2)];
    } catch (e) { return null; }
  }

  function fromBackground() {
    var els = [document.body, document.documentElement];
    for (var i = 0; i < els.length; i++) {
      if (!els[i]) continue;
      try {
        var c = parse(getComputedStyle(els[i]).backgroundColor);
        if (c) return c;
      } catch (e) {}
    }
    return null;
  }

  // Ни у кого нет фона: страница рисуется на стандартном холсте, белом или (при color-scheme: dark) тёмном.
  function canvasDefault() {
    try {
      var scheme = String(getComputedStyle(document.documentElement).colorScheme || '');
      var prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
      if (/dark/.test(scheme) && (!/light/.test(scheme) || prefersDark)) return [28, 27, 34];
    } catch (e) {}
    return [255, 255, 255];
  }


  // ---- Нижние панели сайта над адресной строкой браузера ----
  // Gecko сам поднимает элементы position:fixed с bottom (setVerticalClipping). Не поднимаются: sticky-панели,
  // fixed-блоки, привязанные сверху, и поля ввода внизу полноэкранных приложений (чат ИИ-режима Google, Алиса).
  // Их сдвигаем свойством translate. Вид самой панели (углы, ширину) не меняем. Полосу между ней и краем экрана не трогаем: там видна страница.
  var inset = 0;
  var LIFT = 'data-hrips-lift';
  var moved = new Map();          // элемент -> на сколько поднят нами
  var padded = new Map();         // элемент в потоке -> исходный padding-bottom (style)
  var liftTimer = null;
  var lastLift = 0;
  var liftCost = 0;               // сколько мс занял прошлый проход: на тяжёлой странице повторяем реже
  var TEXT = 'textarea, input:not([type=hidden]):not([type=checkbox]):not([type=radio]), [contenteditable=""], [contenteditable="true"], [role="textbox"]';

  function css() {
    if (document.getElementById('hrips-lift-style') || !document.documentElement) return;
    var st = document.createElement('style');
    st.id = 'hrips-lift-style';
    st.textContent =
      '[' + LIFT + ']{transition:translate .18s ease-out}';
    (document.head || document.documentElement).appendChild(st);
  }

  function release() {
    moved.forEach(function (_, el) { try { el.style.removeProperty('translate'); el.removeAttribute(LIFT); } catch (e) {} });
    moved.clear();
    padded.forEach(function (orig, el) { try { unpad(el, orig); } catch (e) {} });
    padded.clear();
  }

  function unpad(el, orig) {
    if (orig.v) el.style.setProperty('padding-bottom', orig.v, orig.p); else el.style.removeProperty('padding-bottom');
    el.removeAttribute(LIFT);
  }

  function fixedChain(el) {
    // Ближайший предок с position fixed/sticky и его вид.
    for (var a = el, i = 0; a && a.nodeType === 1 && i < 14; a = a.parentElement, i++) {
      var cs = getComputedStyle(a);
      if (cs.position === 'fixed') return { el: a, kind: cs.bottom !== 'auto' ? 'gecko' : 'move' };
      if (cs.position === 'sticky') return { el: a, kind: 'move' };
    }
    return null;
  }

  function liftPass() {
    var t0 = performance.now();
    try { liftNow(); } finally {
      liftTimer = null;
      lastLift = Date.now();
      liftCost = performance.now() - t0;
    }
  }

  function liftNow() {
    if (!document.body || inset <= 0 || document.fullscreenElement) { release(); return; }
    css();
    var W = window.innerWidth, H = window.innerHeight;
    var line = H - inset;                         // выше этой линии страницу ничего не закрывает
    var found = new Map();                        // элемент -> 'gecko' | 'move'
    var ys = [H - 4, line + inset * 0.5, line + 2];
    var xs = [0.08, 0.3, 0.5, 0.7, 0.92];
    var hits = new Set();                         // один и тот же элемент под разными точками разбираем один раз
    for (var yi = 0; yi < ys.length; yi++) {
      for (var xi = 0; xi < xs.length; xi++) {
        var hit = document.elementFromPoint(W * xs[xi], ys[yi]);
        if (!hit || hit === document.body || hit === document.documentElement || hits.has(hit)) continue;
        hits.add(hit);
        // Самый внешний «полосообразный» предок, который заходит под панель браузера.
        var best = null;
        for (var a = hit, i = 0; a && a !== document.body && i < 14; a = a.parentElement, i++) {
          var r = a.getBoundingClientRect();
          var shift = moved.get(a) || 0;
          var bottom = r.bottom + shift;
          if (r.width >= W * 0.5 && r.height <= H * 0.45 && bottom > line + 1 && bottom <= H + 4) best = a;
        }
        if (!best || found.has(best)) continue;
        var chain = fixedChain(best);
        if (chain) {
          if (!found.has(chain.el)) found.set(chain.el, chain.kind);
        } else if (best.matches(TEXT) || best.querySelector(TEXT)) {
          // Поле ввода внизу страницы, которая сама не прокручивается дальше: его иначе не достать.
          var se = document.scrollingElement || document.documentElement;
          if (se.scrollTop + H >= se.scrollHeight - 2) found.set(best, 'pad');
        }
      }
    }

    // Уже поднятая нами панель под точки внизу не попадает. Без этой проверки её опускало и поднимало через раз.
    moved.forEach(function (by, el) {
      if (found.has(el) || !el.isConnected) return;
      var pos = getComputedStyle(el).position;
      if (pos !== 'fixed' && pos !== 'sticky') return;
      var mr = el.getBoundingClientRect();
      var home = mr.bottom + by;                  // где панель стояла бы без нас
      if (mr.width >= W * 0.5 && mr.height > 0 && mr.height <= H * 0.45 && home > line + 1 && home <= H + 4) found.set(el, 'move');
    });

    moved.forEach(function (_, el) {
      if (!found.has(el) || found.get(el) !== 'move') { el.style.removeProperty('translate'); el.removeAttribute(LIFT); moved.delete(el); }
    });
    padded.forEach(function (orig, el) { if (found.get(el) !== 'pad') { unpad(el, orig); padded.delete(el); } });

    found.forEach(function (kind, el) {
      var r = el.getBoundingClientRect();
      var prev = moved.get(el) || 0;
      if (kind === 'move') {
        var by = Math.max(0, Math.round(r.bottom + prev - line));
        if (by > 0 && by < H * 0.5 && Math.abs(by - prev) > 1) {   // уже на месте: стили страницы не трогаем
          el.style.setProperty('translate', '0 ' + (-by) + 'px', 'important');
          el.setAttribute(LIFT, '');
          moved.set(el, by);
        }
      } else if (kind === 'pad') {
        // Поле внизу полноэкранного приложения: растим его отступ, макет сам поджимает остальное.
        var o = padded.get(el);
        if (!o) {
          o = { v: el.style.getPropertyValue('padding-bottom'), p: el.style.getPropertyPriority('padding-bottom'),
                base: parseFloat(getComputedStyle(el).paddingBottom) || 0 };
          padded.set(el, o);
          el.setAttribute(LIFT, '');
        }
        el.style.setProperty('padding-bottom', (o.base + inset) + 'px', 'important');
      }
    });
  }

  function scheduleLift(ms) {
    if (liftTimer || !painted) return;
    // Не больше ~4% времени страницы; пока она грузится, ещё реже.
    var rest = Math.min(3000, Math.max(document.readyState === 'complete' ? 250 : 700, liftCost * 25));
    var gap = Math.max(0, rest - (Date.now() - lastLift));
    liftTimer = setTimeout(function () { afterFrame(liftPass); }, Math.max(ms, gap));
  }

  // За изменениями всей страницы следим, только пока её что-то закрывает снизу (на планшете панели внизу нет).
  var bodyWatch = null;
  function watchBody() {
    if (inset > 0 && !bodyWatch && document.body) {
      try {
        bodyWatch = new MutationObserver(function () { scheduleLift(300); });
        bodyWatch.observe(document.body, { childList: true, subtree: true });
      } catch (e) {}
    } else if (inset <= 0 && bodyWatch) {
      bodyWatch.disconnect();
      bodyWatch = null;
    }
  }

  // ---- Стеклянная шапка планшета ----
  // Страница лежит под шапкой. Чтобы её начало не было закрыто, корень получает сверху прозрачную границу высотой
  // с шапку (цвет верха сайта, поэтому шва нет), а закреплённые сверху панели сайта встают под шапку.
  // Приложениям без прокрутки (чат, карта, почта) размывать нечего, а граница спрятала бы их низ за край экрана:
  // они отвечают «нет», и браузер ставит их под шапку обычным отступом.
  var wantTop = 0;                // высота шапки в dp, 0: стекла нет
  var viewDp = 0;
  var head = 0;                   // сколько наших пикселей сейчас занимает граница
  var under = null;               // последний ответ приложению
  var flips = 0;                  // сколько раз страница меняла режим
  var ROOT = ['border-top-width', 'border-top-style', 'border-top-color', 'scroll-padding-top'];
  var rootWas = null;
  var rootInk = null;
  var pinned = new Map();         // закреплённый элемент -> его прежний top
  var headTimer = null;
  var lastHead = 0;
  var headCost = 0;

  function scrollTop() { return Math.max(0, window.scrollY || 0); }

  function headPx() {
    // Версия для ПК рисуется в другом масштабе: переводим dp экрана в пиксели страницы.
    var k = viewDp > 0 && window.innerWidth > 0 ? window.innerWidth / viewDp : 1;
    return Math.round(Math.min(400, wantTop) * Math.max(0.5, Math.min(4, k)));
  }

  function answer(value) {
    if (under === value) return;
    under = value;
    try { browser.runtime.sendNativeMessage(APP, { under: value }); } catch (e) {}
  }

  function paintRoot() {
    var de = document.documentElement;
    if (!de) return;
    if (!head) {
      if (rootWas) ROOT.forEach(function (p, i) { if (rootWas[i].v) de.style.setProperty(p, rootWas[i].v, rootWas[i].p); else de.style.removeProperty(p); });
      rootWas = null;
      return;
    }
    if (!rootWas) rootWas = ROOT.map(function (p) { return { v: de.style.getPropertyValue(p), p: de.style.getPropertyPriority(p) }; });
    [head + 'px', 'solid', rootInk || 'transparent', head + 'px'].forEach(function (v, i) {
      if (de.style.getPropertyValue(ROOT[i]) !== v || de.style.getPropertyPriority(ROOT[i]) !== 'important') de.style.setProperty(ROOT[i], v, 'important');
    });
  }

  function setHead(px) {
    if (px !== head) {
      if (!px) unpinAll();
      head = px;
    }
    paintRoot();
  }

  function unpin(el, was) {
    if (was.v) el.style.setProperty('top', was.v, was.p); else el.style.removeProperty('top');
  }
  function unpinAll() {
    pinned.forEach(function (was, el) { try { unpin(el, was); } catch (e) {} });
    pinned.clear();
  }

  // Своя высота страницы без нашей границы не больше экрана: прокручивать нечего.
  function isApp() {
    var se = document.scrollingElement || document.documentElement;
    if (!se) return false;
    var own = se.scrollHeight - head;
    // Без границы окно меньше на высоту шапки. Обратно под шапку пускаем с запасом, чтобы режим не мигал.
    return head ? own <= window.innerHeight + 2 : own <= window.innerHeight + headPx() + 8;
  }

  function pinPass() {
    headTimer = null;
    var t0 = performance.now();
    try { pinNow(); } finally { lastHead = Date.now(); headCost = performance.now() - t0; }
  }

  function pinNow() {
    if (wantTop <= 0 || !document.body || document.fullscreenElement) return;
    if (document.readyState === 'complete' && flips < 4) {
      var app = isApp();
      if (app === (head > 0)) { flips++; setHead(app ? 0 : headPx()); answer(!app); schedule(60); }
    }
    if (!head) return;
    paintRoot();
    var W = window.innerWidth, H = window.innerHeight, atStart = scrollTop() < 1;
    var seenEls = new Set();
    [2, head * 0.5, head - 2, head + 8, head + 36].forEach(function (y) {
      [0.04, 0.3, 0.5, 0.7, 0.96].forEach(function (x) {
        for (var a = document.elementFromPoint(W * x, y), i = 0; a && a !== document.body && a !== document.documentElement && i < 24; a = a.parentElement, i++) {
          if (seenEls.has(a)) break;
          seenEls.add(a);
          if (pinned.has(a)) break;
          var cs = getComputedStyle(a), pos = cs.position;
          if (pos !== 'fixed' && pos !== 'sticky' && pos !== 'absolute') continue;
          var top = parseFloat(cs.top);
          if (!(top >= -1 && top < head)) continue;
          var r = a.getBoundingClientRect();
          if (pos === 'absolute') {
            // Шапка, привязанная к самому верху документа, а не к блоку, который уже сдвинут границей.
            if (!atStart || r.top >= head - 1 || r.width < W * 0.5) continue;
          } else if (pos === 'fixed') {
            if (r.top >= head - 1 || r.height >= H * 0.9 && r.width >= W * 0.9) continue;   // окно на весь экран не трогаем
          } else if (!stuckToRoot(a)) continue;
          pinned.set(a, { v: a.style.getPropertyValue('top'), p: a.style.getPropertyPriority('top'), base: top, pos: pos });
          a.style.setProperty('top', (top + head) + 'px', 'important');
          break;
        }
      });
    });
    pinned.forEach(function (was, el) {
      if (!el.isConnected) { pinned.delete(el); return; }
      if (getComputedStyle(el).position !== was.pos) { unpin(el, was); pinned.delete(el); return; }
      var v = (was.base + head) + 'px';
      if (el.style.getPropertyValue('top') !== v) el.style.setProperty('top', v, 'important');
    });
  }

  // sticky внутри своего прокручиваемого блока шапку браузера не касается.
  function stuckToRoot(el) {
    for (var a = el.parentElement; a && a !== document.body && a !== document.documentElement; a = a.parentElement) {
      if (/auto|scroll|hidden|overlay/.test(getComputedStyle(a).overflowY)) return false;
    }
    return true;
  }

  function schedulePin(ms) {
    if (headTimer || wantTop <= 0) return;
    var rest = Math.min(3000, Math.max(document.readyState === 'complete' ? 200 : 350, headCost * 25));
    headTimer = setTimeout(function () { afterFrame(pinPass); }, Math.max(ms, rest - (Date.now() - lastHead)));
  }

  function setTop(dp, view) {
    if (dp === wantTop && view === viewDp) return;
    wantTop = dp;
    viewDp = view;
    if (dp <= 0) { under = null; flips = 0; setHead(0); schedule(30); return; }
    if (under !== false) { setHead(headPx()); answer(true); }
    schedulePin(0);
    schedule(30);
  }

  try {
    var bar = browser.runtime.connectNative(APP);
    bar.onMessage.addListener(function (m) {
      if (m && typeof m.top === 'number') setTop(Math.max(0, m.top), Math.max(0, m.view || 0));
      if (!m || typeof m.inset !== 'number') return;
      var next = Math.max(0, Math.min(400, Math.round(m.inset)));
      if (next === inset) return;
      inset = next;
      watchBody();
      scheduleLift(20);
    });
  } catch (e) {}
  window.addEventListener('scroll', function () { if (inset) scheduleLift(120); schedulePin(60); }, { passive: true });
  window.addEventListener('resize', function () {
    if (inset) scheduleLift(80);
    if (head) setHead(headPx());
    schedulePin(80);
  });
  document.addEventListener('DOMContentLoaded', function () { schedulePin(0); });
  window.addEventListener('load', function () { [80, 900, 2500].forEach(function (ms) { setTimeout(function () { schedulePin(0); }, ms); }); });
  window.addEventListener('load', function () { if (inset) { scheduleLift(50); setTimeout(function () { scheduleLift(0); }, 1500); } });
  document.addEventListener('DOMContentLoaded', watchBody);

  function send() {
    timer = null;
    seen = new Map();
    try { measure(); } finally { seen = null; }
  }

  function measure() {
    if (document.hidden) return;                 // вкладка в фоне: при возврате пришлём заново (visibilitychange)
    lastRun = Date.now();
    var c = fromTop() || fromBackground() || fromMeta();
    // Пока документ грузится, фона ещё может не быть: холст по умолчанию угадываем только после разбора страницы.
    if (!c && document.readyState !== 'loading') c = canvasDefault();
    if (!c) return;
    if (head > 0 && scrollTop() < head) { rootInk = hex(c); paintRoot(); }
    var b = fromBottom() || fromBackground() || c;
    var value = hex(c) + hex(b);
    if (value === last) return;
    last = value;
    sent++;
    try { browser.runtime.sendNativeMessage(APP, { url: location.href, color: hex(c), bottom: hex(b) }); } catch (e) {}
  }

  function schedule(ms) {
    if (timer || !painted) return;      // уже запланировано: первый таймер не сдвигаем, иначе частые события откладывали бы проверку бесконечно
    var pause = sent >= MAX_SENDS ? SLOW_GAP : MIN_GAP;
    var gap = sent < MAX_SENDS && Date.now() - born < 5000 ? 0 : Math.max(0, pause - (Date.now() - lastRun));
    timer = setTimeout(function () { afterFrame(send); }, Math.max(ms, gap));
  }
  document.addEventListener('visibilitychange', function () { if (!document.hidden) { last = null; schedule(50); } });

  // Возврат «Назад» из кэша: скрипт жив и помнит цвет, а приложение его при переходе уже сбросило.
  window.addEventListener('pageshow', function (e) { if (e.persisted) { last = null; under = under === false ? false : null; if (wantTop > 0 && under === null) answer(true); else if (under === false) { under = null; answer(false); } schedule(30); } });

  // Страница прогружается: смотрим на нескольких этапах, затем следим за изменениями.
  function onPainted() {
    if (painted) return;
    painted = true;
    schedule(0);
    if (inset) scheduleLift(20);
  }
  try {
    var paints = new PerformanceObserver(function (list) {
      if (!list.getEntriesByName('first-contentful-paint').length) return;
      paints.disconnect();
      onPainted();
    });
    paints.observe({ type: 'paint', buffered: true });
  } catch (e) {}
  // Страница без текста и картинок отметку о первой отрисовке не даёт: не ждём её дольше разбора документа.
  document.addEventListener('DOMContentLoaded', function () { schedule(30); setTimeout(onPainted, 500); });
  window.addEventListener('load', function () {
    onPainted();
    schedule(30);
    setTimeout(function () { schedule(0); }, 1500);
    setTimeout(function () { schedule(0); }, 4000);
  });

  // Прокрутка и поворот экрана: у верхнего края оказывается другой блок страницы.
  window.addEventListener('scroll', function () { schedule(180); }, { passive: true });
  window.addEventListener('resize', function () { schedule(150); });

  // Смена светлой/тёмной темы (например, на YouTube) и правка meta или классов на html/body.
  try {
    window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', function () { schedule(50); });
  } catch (e) {}
  try {
    new MutationObserver(function () { if (head) paintRoot(); schedule(150); }).observe(document.documentElement, {
      childList: true, subtree: false, attributes: true, attributeFilter: ['class', 'style', 'data-theme', 'theme'],
    });
  } catch (e) {}
  var watchHead = function () {
    if (!document.head) return false;
    try {
      new MutationObserver(function () { schedule(100); }).observe(document.head, {
        childList: true, subtree: false, attributes: true, attributeFilter: ['content', 'media', 'name'],
      });
    } catch (e) {}
    return true;
  };
  if (!watchHead()) document.addEventListener('DOMContentLoaded', watchHead);
  document.addEventListener('DOMContentLoaded', function () {
    try {
      new MutationObserver(function () { schedulePin(120); schedule(200); }).observe(document.body, { attributes: true, attributeFilter: ['class', 'style'] });
    } catch (e) {}
  });
})();
