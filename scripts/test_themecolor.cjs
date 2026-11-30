const test = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { runInNewContext } = require('node:vm');
const script = readFileSync(join(__dirname, '../app/src/main/assets/themecolor/content.js'), 'utf8');

function page({ body = 'transparent', root = 'transparent', scheme = 'normal', dark = true, meta = false, ready = 'complete', content, fixed = false } = {}) {
    let time = 0, seq = 0;
    const timers = new Map(), events = {}, sent = [];
    const node = (backgroundColor, colorScheme) => ({ nodeType: 1, backgroundColor, colorScheme });
    const overlay = node('rgb(20, 20, 20)');
    const article = {...node(content), position: fixed ? 'fixed' : 'static', getBoundingClientRect: () => ({width: 330, height: 650})};
    const document = {
        body: node(body), documentElement: node(root, scheme), hidden: false, readyState: ready,
        elementFromPoint: (_, y) => content && y > 1 ? article : overlay,
        addEventListener: (name, fn) => { (events[name] ||= []).push(fn); },
        querySelectorAll: () => meta ? [{ getAttribute: (k) => k === 'content' ? 'rgb(10, 10, 10)' : null }] : [],
    };
    runInNewContext(script, {
        document, location: { href: 'https://example.org/' }, Date: { now: () => time }, getComputedStyle: (node) => node,
        window: { innerWidth: 360, innerHeight: 800, addEventListener: document.addEventListener,
            matchMedia: () => ({ matches: dark, addEventListener() {} }) },
        setTimeout: (fn) => { timers.set(++seq, fn); return seq; }, clearTimeout: (id) => timers.delete(id),
        browser: { runtime: { sendNativeMessage: (_, value) => { sent.push(value); return Promise.resolve(); } } },
    });
    const flush = () => { for (const [id, fn] of [...timers]) { timers.delete(id); time += 200; fn(); } };
    flush();
    return { sent, document, events: Object.fromEntries(Object.entries(events).map(([key, list]) => [key, () => list.forEach((fn) => fn())])), flush };
}

test('light body wins over dark overlay and dark browser preferences', () => {
    const { sent } = page({ body: 'rgb(255, 255, 255)' });
    assert.equal(sent[0].color, '#141414');
    assert.equal(sent[0].bottom, '#ffffff');
});
test('explicit dark document keeps the panel dark', () => {
    const { sent } = page({ root: 'rgb(16, 16, 16)', dark: false });
    assert.equal(sent[0].bottom, '#101010');
});
test('transparent document canvas is light despite a dark accent', () => {
    assert.equal(page({ meta: true }).sent[0].bottom, '#ffffff');
});
test('dark color scheme on a transparent document uses the dark canvas', () => {
    assert.equal(page({ scheme: 'light dark' }).sent[0].bottom, '#1c1b22');
});
test('waits for document canvas and updates on real appearance changes', () => {
    const p = page({ ready: 'loading' });
    assert.equal(p.sent.length, 0);
    p.document.readyState = 'interactive';
    p.events.DOMContentLoaded();
    p.flush();
    assert.equal(p.sent.at(-1).bottom, '#ffffff');
    p.document.body.backgroundColor = 'rgb(17, 17, 17)';
    p.events.resize();
    p.flush();
    assert.equal(p.sent.at(-1).bottom, '#111111');
    p.document.hidden = true;
    p.events.scroll();
    p.flush();
    assert.equal(p.sent.length, 2);
});

test('light article on dark body controls phone chrome', () => {
    assert.equal(page({body: 'rgb(20, 20, 20)', content: 'rgb(255, 255, 255)'}).sent[0].bottom, '#ffffff');
});
test('fixed light overlay does not recolor a dark article', () => {
    assert.equal(page({body: 'rgb(20, 20, 20)', content: 'rgb(255, 255, 255)', fixed: true}).sent[0].bottom, '#141414');
});
