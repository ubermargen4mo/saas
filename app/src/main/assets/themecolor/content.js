(function () {
  'use strict';
  if (window.__hripsThemeColor) return;
  window.__hripsThemeColor = true;

  var APP = 'hripsThemeColor';
  var MAX_SENDS = 60;     // потолок на страницу: сайт с анимацией фона не должен грузить телефон
  var sent = 0;
  var last = null;
  var timer = null;
  var lastRun = 0;
  var MIN_GAP = 500;      // после первых секунд проверка (getComputedStyle, elementFromPoint) не чаще двух раз в секунду
  var born = Date.now();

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
  function opaqueBg(el) {
    while (el && el.nodeType === 1) {
      try {
        var c = parse(getComputedStyle(el).backgroundColor);
        if (c) return c;
      } catch (e) {}
      el = el.parentElement;
    }
    return null;
  }

  // Что реально нарисовано у верхнего края окна: шапка сайта, если она там есть, иначе фон страницы.
  // Ищем по точке посередине, у самого верха: так шапка продолжает страницу без шва.
  function fromTop() {
    try {
      var w = window.innerWidth || document.documentElement.clientWidth || 0;
      return opaqueBg(document.elementFromPoint(Math.max(1, Math.floor(w / 2)), 1));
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
  // Их сдвигаем свойством translate. Панели во всю ширину скругляем. Полосу между ними и краем экрана не трогаем: там видна сама страница.
  var inset = 0;
  var LIFT = 'data-hrips-lift';
  var FLOAT = 'data-hrips-float';
  var moved = new Map();          // элемент -> на сколько поднят нами
  var padded = new Map();         // элемент в потоке -> исходный padding-bottom (style)
  var floated = new Set();
  var liftTimer = null;
  var lastLift = 0;
  var TEXT = 'textarea, input:not([type=hidden]):not([type=checkbox]):not([type=radio]), [contenteditable=""], [contenteditable="true"], [role="textbox"]';

  function css() {
    if (document.getElementById('hrips-lift-style') || !document.documentElement) return;
    var st = document.createElement('style');
    st.id = 'hrips-lift-style';
    st.textContent =
      '[' + FLOAT + ']{clip-path:inset(0 10px round 24px)!important;transition:translate .18s ease-out}' +
      '[' + LIFT + ']{transition:translate .18s ease-out}';
    (document.head || document.documentElement).appendChild(st);
  }

  function release() {
    moved.forEach(function (_, el) { try { el.style.removeProperty('translate'); el.removeAttribute(LIFT); } catch (e) {} });
    moved.clear();
    padded.forEach(function (orig, el) { try { unpad(el, orig); } catch (e) {} });
    padded.clear();
    floated.forEach(function (el) { try { el.removeAttribute(FLOAT); } catch (e) {} });
    floated.clear();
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
    liftTimer = null;
    lastLift = Date.now();
    if (!document.body || inset <= 0 || document.fullscreenElement) { release(); return; }
    css();
    var W = window.innerWidth, H = window.innerHeight;
    var line = H - inset;                         // выше этой линии страницу ничего не закрывает
    var found = new Map();                        // элемент -> 'gecko' | 'move'
    var ys = [H - 4, line + inset * 0.5, line + 2];
    var xs = [0.08, 0.3, 0.5, 0.7, 0.92];
    for (var yi = 0; yi < ys.length; yi++) {
      for (var xi = 0; xi < xs.length; xi++) {
        var hit = document.elementFromPoint(W * xs[xi], ys[yi]);
        if (!hit || hit === document.body || hit === document.documentElement) continue;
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

    // Панель, которую Gecko уже поднял и в разметке: её низ стоит ровно на линии.
    for (var xj = 0; xj < xs.length; xj++) {
      var above = document.elementFromPoint(W * xs[xj], line - 6);
      var ch = above && fixedChain(above);
      if (ch && ch.kind === 'gecko' && !found.has(ch.el)) {
        var rr = ch.el.getBoundingClientRect();
        if (rr.bottom >= line - 3 && rr.width >= W * 0.5 && rr.height <= H * 0.45) found.set(ch.el, 'gecko');
      }
    }

    moved.forEach(function (_, el) {
      if (!found.has(el) || found.get(el) !== 'move') { el.style.removeProperty('translate'); el.removeAttribute(LIFT); moved.delete(el); }
    });
    floated.forEach(function (el) { if (!found.has(el)) { el.removeAttribute(FLOAT); floated.delete(el); } });
    padded.forEach(function (orig, el) { if (found.get(el) !== 'pad') { unpad(el, orig); padded.delete(el); } });

    found.forEach(function (kind, el) {
      var r = el.getBoundingClientRect();
      var prev = moved.get(el) || 0;
      if (kind === 'move') {
        var by = Math.max(0, Math.round(r.bottom + prev - line + 8));
        if (by > 0 && by < H * 0.5) {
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
        return;
      }
      // Панель во всю ширину невысокая: делаем из неё плавающую карточку.
      if (r.width >= W * 0.9 && r.height <= 150) { el.setAttribute(FLOAT, ''); floated.add(el); }
    });

  }

  function scheduleLift(ms) {
    if (liftTimer) return;
    var gap = Math.max(0, 250 - (Date.now() - lastLift));
    liftTimer = setTimeout(liftPass, Math.max(ms, gap));
  }

  try {
    var bar = browser.runtime.connectNative(APP);
    bar.onMessage.addListener(function (m) {
      if (!m || typeof m.inset !== 'number') return;
      var next = Math.max(0, Math.min(400, Math.round(m.inset)));
      if (next === inset) return;
      inset = next;
      scheduleLift(20);
    });
  } catch (e) {}
  window.addEventListener('scroll', function () { if (inset) scheduleLift(120); }, { passive: true });
  window.addEventListener('resize', function () { if (inset) scheduleLift(80); });
  window.addEventListener('load', function () { if (inset) { scheduleLift(50); setTimeout(liftPass, 1500); } });
  document.addEventListener('DOMContentLoaded', function () {
    try {
      new MutationObserver(function () { if (inset) scheduleLift(300); })
        .observe(document.body, { childList: true, subtree: true });
    } catch (e) {}
  });

  function send() {
    timer = null;
    if (sent >= MAX_SENDS) return;
    if (document.hidden) return;                 // вкладка в фоне: при возврате пришлём заново (visibilitychange)
    lastRun = Date.now();
    var c = fromTop() || fromBackground() || fromMeta();
    // Пока документ грузится, фона ещё может не быть: холст по умолчанию угадываем только после разбора страницы.
    if (!c && document.readyState !== 'loading') c = canvasDefault();
    if (!c) return;
    var b = fromBottom() || fromBackground() || c;
    var value = hex(c) + hex(b);
    if (value === last) return;
    last = value;
    sent++;
    try { browser.runtime.sendNativeMessage(APP, { url: location.href, color: hex(c), bottom: hex(b) }); } catch (e) {}
  }

  function schedule(ms) {
    if (timer || sent >= MAX_SENDS) return;      // уже запланировано: первый таймер не сдвигаем, иначе частые события откладывали бы проверку бесконечно
    var gap = Date.now() - born < 5000 ? 0 : Math.max(0, MIN_GAP - (Date.now() - lastRun));
    timer = setTimeout(send, Math.max(ms, gap));
  }
  document.addEventListener('visibilitychange', function () { if (!document.hidden) { last = null; schedule(50); } });

  // Страница прогружается: смотрим на нескольких этапах, затем следим за изменениями.
  schedule(60);
  document.addEventListener('DOMContentLoaded', function () { schedule(30); });
  window.addEventListener('load', function () { schedule(30); setTimeout(send, 1500); setTimeout(send, 4000); });

  // Прокрутка и поворот экрана: у верхнего края оказывается другой блок страницы.
  window.addEventListener('scroll', function () { schedule(180); }, { passive: true });
  window.addEventListener('resize', function () { schedule(150); });

  // Смена светлой/тёмной темы (например, на YouTube) и правка meta или классов на html/body.
  try {
    window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', function () { schedule(50); });
  } catch (e) {}
  try {
    new MutationObserver(function () { schedule(150); }).observe(document.documentElement, {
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
      new MutationObserver(function () { schedule(200); }).observe(document.body, { attributes: true, attributeFilter: ['class', 'style'] });
    } catch (e) {}
  });
})();
