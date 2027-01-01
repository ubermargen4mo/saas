// Nothing is fetched here. A trusted image hold may suggest variants to its own GeckoSession.
(() => {
  'use strict';
  if (browser.extension?.inIncognitoContext) return;
  const APP = 'hripsPicture';
  function http(value) {
    if (!value || value.length > 4096) return '';
    try {
      const url = new URL(value, document.baseURI);
      return /^(https?):$/.test(url.protocol) && !url.username && !url.password ? url.href : '';
    } catch (_) { return ''; }
  }

  // Don't split on every comma: commas are legal inside an image URL, e.g. a CDN transform.
  function variants(set) {
    if (!set || set.length > 32768) return [];
    const result = [];
    let i = 0;
    while (i < set.length && result.length < 64) {
      while (i < set.length && /[\s,]/.test(set[i])) i++;
      const start = i;
      while (i < set.length && !/\s/.test(set[i])) i++;
      let url = set.slice(start, i);
      let rank = '1x';
      if (/,$/.test(url)) url = url.replace(/,+$/, '');
      else {
        const d = i;
        while (i < set.length && set[i] !== ',') i++;
        rank = set.slice(d, i++).trim() || rank;
      }
      if (!/^(?:[1-9]\d*w|(?:\d+\.?\d*|\.\d+)x)$/.test(rank)) continue;
      const src = http(url);
      if (src) result.push({src, unit: rank.slice(-1), size: parseFloat(rank)});
    }
    return result;
  }

  const IMAGE_FILE = /\.(avif|bmp|gif|jpe?g|png|webp|heic)(?:$|[?#])/i;
  const PARAMS = ['img_url', 'imgurl', 'mediaurl', 'image_url', 'imgsrc', 'media_url'];
  function linkOriginals(href) {
    const found = [];
    if (!href || href.length > 8192) return found;
    try {
      const url = new URL(href, document.baseURI);
      for (const name of PARAMS) {
        const value = url.searchParams.get(name);
        if (value) found.push(value.startsWith('//') ? 'https:' + value : value);
      }
      if (!found.length && IMAGE_FILE.test(url.pathname)) found.push(url.href);
    } catch (_) {}
    return found;
  }

  const KEYS = /"(?:origUrl|orig_url|img_href|originalUrl|original_url|originalImageUrl|imgUrl|fullUrl|full_url|largeUrl|large_url|hiresUrl|hires_url|src_big|ou)"\s*:\s*"([^"]{8,2048})"/g;
  function dataOriginals(img) {
    const found = [];
    let el = img;
    for (let depth = 0; el && el.nodeType === 1 && depth < 8 && found.length < 4; depth++, el = el.parentElement) {
      for (const attr of Array.from(el.attributes).slice(0, 24)) {
        if (!attr.name.startsWith('data-') || attr.value.length > 65536 || attr.value.indexOf('"') < 0) continue;
        for (const m of attr.value.matchAll(KEYS)) {
          const value = m[1].replace(/\\u002[fF]/g, '/').replace(/\\\//g, '/').replace(/&amp;/g, '&');
          if (/^(?:https?:)?\/\//.test(value)) found.push(value.startsWith('//') ? 'https:' + value : value);
          if (found.length >= 4) break;
        }
      }
    }
    return found;
  }

  const MAX_INLINE = 11 * 1024 * 1024; // base64 adds a third, the app accepts 16M characters
  function dataUrl(blob) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = reject;
      reader.readAsDataURL(blob);
    });
  }

  // A blob: picture (messengers, editors) has no address the app could load, so the page's own copy is read.
  let inlineSrc = '';
  async function inline(img) {
    const current = img.currentSrc;
    if (inlineSrc === current) return; // the hold timer and contextmenu both arrive for one hold
    inlineSrc = current;
    setTimeout(() => { inlineSrc = ''; }, 2000);
    let data = '';
    try {
      const blob = await (await fetch(current)).blob();
      if (blob.size <= MAX_INLINE && blob.type.startsWith('image/')) data = await dataUrl(blob);
    } catch (_) { /* Revoked right after load, a common habit. */ }
    if (!data) {
      try {
        const k = Math.min(1, 2560 / Math.max(img.naturalWidth, img.naturalHeight));
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(img.naturalWidth * k));
        canvas.height = Math.max(1, Math.round(img.naturalHeight * k));
        canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height);
        data = canvas.toDataURL('image/png');
      } catch (_) { return; }
    }
    if (!data.startsWith('data:image/') || data.length >= 16000000 || location.href.length > 8192) return;
    browser.runtime.sendNativeMessage(APP, {
      kind: 'picture', page: location.href, src: current, current, data,
      width: img.naturalWidth, height: img.naturalHeight, options: [],
      link: http(img.closest('a[href]')?.href || ''),
    }).catch(() => {});
  }

  function collect(img) {
    if (!img.isConnected || !img.currentSrc) return;
    if (img.currentSrc.startsWith('blob:')) { inline(img); return; }
    const current = http(img.currentSrc);
    if (!current) return;
    const src = http(img.getAttribute('src'));
    const picks = [];
    const add = value => {
      const u = http(value);
      if (u && u !== current && !picks.includes(u)) picks.push(u);
    };

    // Only use the active picture set, not an alternate crop/art direction from another media query.
    let set = variants(img.srcset);
    if (img.parentElement?.localName === 'picture') {
      for (const source of Array.from(img.parentElement.children).slice(0, 24)) {
        if (source.localName !== 'source' || (source.media && !matchMedia(source.media).matches)) continue;
        const options = variants(source.srcset);
        if (options.some(v => v.src === current)) { set = options; break; }
      }
    }
    const chosen = set.find(v => v.src === current);
    // Rank declared variants together. A 2x thumbnail must not displace 1200 px artwork.
    // Keep at most one head candidate from each responsive set plus a bounded backup.
    const ranked = [];
    const reserve = [];
    const natural = Math.max(1, img.naturalWidth || 0, img.naturalHeight || 0);
    function responsive(items, selected) {
      if (!selected) return;
      const larger = items.filter(v => v.unit === selected.unit && v.size > selected.size && v.src !== current)
        .sort((a,b) => b.size - a.size);
      const best = larger[0];
      if (!best) return;
      ranked.push({src: best.src, size: best.unit === 'w' ? best.size : natural * best.size});
      if (best.unit === 'w' && best.size > 2048) {
        reserve.push(larger.find(v => v.size >= 512 && v.size <= 2048)?.src);
      }
    }
    responsive(set, chosen || (src === current && {size: 1, unit: 'x'}));
    // Deferred galleries occasionally retain a second srcset. Require the held URL in that set.
    const lazy = variants(img.getAttribute('data-srcset'));
    responsive(lazy, lazy.find(v => v.src === current));
    // Never substitute the playing track for an unrelated image elsewhere on the same page.
    try {
      const artwork = Array.from(navigator.mediaSession?.metadata?.artwork || []).slice(0, 24).map(it => ({
        src: http(it.src),
        size: Math.max(0, ...Array.from((it.sizes || '').slice(0, 256).matchAll(/(\d{1,6})x(\d{1,6})/gi), x => Math.max(+x[1], +x[2])))
      }));
      const here = artwork.find(a => a.src === current);
      if (here) {
        const alternatives = artwork.filter(a => a.src && a.src !== current && a.size > here.size).sort((a,b) => b.size - a.size);
        if (alternatives.length) ranked.push(alternatives[0]);
        // MDN: sizes is optional. Let the decoder compare real pixels for unlabelled artwork.
        reserve.push(alternatives[1]?.size >= 512 ? alternatives[1].src : null, ...artwork.filter(a => !a.size && a.src !== current).map(a => a.src));
      }
    } catch (_) { /* Media Session is optional. */ }
    ranked.sort((a,b) => b.size - a.size).forEach(v => add(v.src));
    for (const name of ['data-full-src', 'data-full', 'data-zoom-image', 'data-large-src', 'data-original', 'data-original-src',
      'data-hires', 'data-src-large', 'data-highres', 'data-large', 'data-orig', 'data-orig-file', 'data-large-file', 'data-image', 'data-big']) {
      add(img.getAttribute(name));
    }
    // A link around the picture: a direct file, or a search result that carries the original in its query
    // (Yandex img_url, Google imgurl, Bing mediaurl). Search grids also keep it in the item's JSON data.
    const anchor = img.closest('a[href]');
    linkOriginals(anchor?.href).forEach(add);
    dataOriginals(img).forEach(add);
    reserve.forEach(add);
    if (chosen && src !== current && !set.some(item => item.src === src)) add(src);
    const msg = {
      kind: 'picture', page: location.href, src, current,
      width: img.naturalWidth, height: img.naturalHeight, options: picks.slice(0, 8),
      link: http(img.closest('a[href]')?.href || ''),
    };
    if (msg.page.length <= 8192) browser.runtime.sendNativeMessage(APP, msg).catch(() => {});
  }

  let pending = 0;
  function stop() { clearTimeout(pending); pending = 0; }
  // The held element, or an image under a transparent overlay or link (image search grids, galleries).
  function target(ev) {
    if (!ev.isTrusted) return null;
    const element = ev.composedPath()[0];
    if (element instanceof HTMLImageElement) return element;
    try {
      for (const el of document.elementsFromPoint(ev.clientX, ev.clientY).slice(0, 8)) {
        if (el instanceof HTMLImageElement && el.currentSrc) return el;
        const inner = el.querySelector?.('img');
        if (inner && inner.currentSrc && el.children.length <= 4) {
          const r = inner.getBoundingClientRect();
          if (ev.clientX >= r.left && ev.clientX <= r.right && ev.clientY >= r.top && ev.clientY <= r.bottom) return inner;
        }
      }
    } catch (_) {}
    return null;
  }
  window.addEventListener('pointerdown', ev => {
    stop();
    const img = target(ev);
    if (img && ev.isPrimary) pending = setTimeout(() => collect(img), 280);
  }, {capture: true, passive: true});
  for (const event of ['pointerup', 'pointercancel', 'pagehide']) window.addEventListener(event, stop, true);
  window.addEventListener('contextmenu', ev => {
    stop();
    const img = target(ev);
    if (img) collect(img);
  }, {capture: true, passive: true});
})();
