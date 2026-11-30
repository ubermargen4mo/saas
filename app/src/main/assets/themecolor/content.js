(function () {
  'use strict';
  if (window.__hripsThemeColor) return;
  window.__hripsThemeColor = true;

  var APP = 'hripsThemeColor';
  var last = null;
  var timer = null;
  var due = 0;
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

  // Vote on broad content surfaces, excluding fixed overlays and small controls.
  // A site's article can have its own background even when body/html is dark.
  function fromContent() {
    var w = window.innerWidth, h = window.innerHeight;
    if (w < 2 || h < 2) return null;
    var points = [[.25, .35], [.75, .35], [.5, .52], [.25, .72], [.75, .72]];
    var votes = [[], []];
    points.forEach(function (p) {
      try {
        var el = document.elementFromPoint(Math.floor(w * p[0]), Math.floor(h * p[1]));
        var color = null;
        while (el && el !== document.body && el !== document.documentElement) {
          var style = getComputedStyle(el);
          if (style.position === 'fixed' || style.position === 'sticky') return;
          if (!color) {
            var rect = el.getBoundingClientRect();
            if (rect.width >= w * .40 && rect.height >= h * .28) color = parse(style.backgroundColor);
          }
          el = el.parentElement;
        }
        if (color) {
          var linear = color.map(function (v) {
            var s = v / 255;
            return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
          });
          votes[.2126 * linear[0] + .7152 * linear[1] + .0722 * linear[2] < .36 ? 0 : 1].push(color);
        }
      } catch (e) {}
    });
    return votes[0].length >= 3 ? votes[0][0] : votes[1].length >= 3 ? votes[1][0] : null;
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

  function send() {
    timer = null;
    if (document.hidden) return;                 // вкладка в фоне: при возврате пришлём заново (visibilitychange)
    lastRun = Date.now();
    var background = fromBackground();
    var c = fromTop() || background || fromMeta();
    // Пока документ грузится, фона ещё может не быть: холст по умолчанию угадываем только после разбора страницы.
    if (!c && document.readyState !== 'loading') c = canvasDefault();
    if (!c) return;
    var value = hex(c);
    // Prefer the visible article over the document canvas and never a lone footer or meta accent.
    var bottom = fromContent() || background || (document.readyState === 'loading' ? null : canvasDefault());
    if (!bottom) return;
    bottom = hex(bottom);
    var signature = location.href + '|' + value + '|' + bottom;
    if (signature === last) return;
    last = signature;
    try { browser.runtime.sendNativeMessage(APP, { url: location.href, color: value, bottom: bottom }).catch(function () { if (last === signature) last = null; }); } catch (e) {}
  }

  function schedule(ms, urgent) {
    var now = Date.now();
    var minimum = urgent ? 65 : (now - born < 5000 ? 65 : MIN_GAP);
    var wait = Math.max(ms, minimum - (now - lastRun));
    // An urgent event can move an existing timer forward, but never postpone it.
    if (timer && (!urgent || now + wait >= due)) return;
    if (timer) clearTimeout(timer);
    due = now + wait;
    timer = setTimeout(send, wait);
  }
  document.addEventListener('visibilitychange', function () { if (!document.hidden) { last = null; schedule(0, true); } });

  // Страница прогружается: смотрим на нескольких этапах, затем следим за изменениями.
  schedule(0);
  document.addEventListener('DOMContentLoaded', function () { schedule(0); });
  window.addEventListener('pageshow', function () { last = null; schedule(0, true); });
  window.addEventListener('popstate', function () { schedule(0, true); });
  window.addEventListener('load', function () { last = null; schedule(0, true); setTimeout(function () { schedule(0); }, 1500); });

  // Прокрутка и поворот экрана: у верхнего края оказывается другой блок страницы.
  window.addEventListener('scroll', function () { schedule(180); }, { passive: true });
  window.addEventListener('resize', function () { schedule(150); });

  // Смена светлой/тёмной темы (например, на YouTube) и правка meta или классов на html/body.
  try {
    window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', function () { schedule(0, true); });
  } catch (e) {}
  try {
    new MutationObserver(function (changes) { schedule(0, changes.some(function (m) { return m.type === 'attributes'; })); }).observe(document.documentElement, {
      childList: true, subtree: false, attributes: true, attributeFilter: ['class', 'style', 'data-theme', 'theme'],
    });
  } catch (e) {}
  var watchHead = function () {
    if (!document.head) return false;
    try {
      new MutationObserver(function (changes) {
        var relevant = changes.some(function (m) {
          return m.type === 'attributes' ? m.target.nodeName === 'META' : m.target === document.head;
        });
        if (relevant) schedule(0, true);
      }).observe(document.head, {
        childList: true, subtree: true, attributes: true, attributeFilter: ['content', 'media', 'name'],
      });
    } catch (e) {}
    return true;
  };
  if (!watchHead()) document.addEventListener('DOMContentLoaded', watchHead);
  document.addEventListener('DOMContentLoaded', function () {
    try {
      new MutationObserver(function () { schedule(0, true); }).observe(document.body, { attributes: true, attributeFilter: ['class', 'style', 'data-theme', 'theme'] });
    } catch (e) {}
  });
})();
