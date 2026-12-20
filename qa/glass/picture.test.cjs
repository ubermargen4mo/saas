// node --test qa/glass/picture.test.cjs; no network and no third-party dependencies.
const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const js = fs.readFileSync(path.resolve(__dirname, '../../app/src/main/assets/picture/content.js'), 'utf8');
const url = 'https://music.example';
function hold({attrs={}, set='', src='/mini.jpg', current='/mini.jpg', artwork=[], sources=[], trusted=true, privateMode=false} = {}) {
  const handlers = {};
  const messages = [];
  const image = new class Image {
    getAttribute(a) { return a === 'src' ? src : attrs[a]; }
  }();
  Object.assign(image, {srcset: set, currentSrc: new URL(current, url).href, naturalWidth: 64, naturalHeight: 64, isConnected: true});
  if (sources.length) image.parentElement = {localName: 'picture', children: sources.map(s => ({localName:'source',...s}))};
  vm.runInNewContext(js, {
    HTMLImageElement: image.constructor, URL, clearTimeout, setTimeout, matchMedia: query => ({matches: query !== 'skip'}),
    navigator: {mediaSession: {metadata: {artwork}}}, document: {baseURI: url+'/'}, location: {href: url+'/track'},
    browser: {extension:{inIncognitoContext:privateMode}, runtime:{sendNativeMessage:async (name,msg)=>{
      assert.equal(name,'hripsPicture'); messages.push(JSON.parse(JSON.stringify(msg)));
    }}},
    window: {addEventListener:(key,fn) => handlers[key]=fn},
  }, {timeout: 500});
  handlers.contextmenu?.({isTrusted: trusted, composedPath:()=>[image]});
  return messages[0]?.options || [];
}
test('srcset: currentSrc, relative paths and width', () => {
  assert.deepEqual(hold({set:'mini.jpg 100w, /medium.jpg 400w, /cover.jpg 1600w'}),[url+'/cover.jpg']);
});
test('density descriptors with commas inside URL', () => {
  assert.deepEqual(hold({set:'mini.jpg 1x, /dim/300,300/photo 1.5x, /dim/800,800/photo 3x'}),[url+'/dim/800,800/photo']);
});
test('art direction: an unrelated picture source is not the held picture', () => {
  assert.deepEqual(hold({sources:[{media:'skip',srcset:'mini.jpg 1x, /wrong.jpg 2x'}, {srcset:'/x.jpg 1x, /z.jpg 2x'},
    {srcset:'mini.jpg 1x, /correct.jpg 3x'}]}),[url+'/correct.jpg']);
});
test('album art requires an exact match',()=> {
  const art = [{src:'/track.jpg',sizes:'100x100'}, {src:'/cover.jpg',sizes:'300x300 1400x1400'}];
  assert.deepEqual(hold({artwork:art}),[]);
  assert.deepEqual(hold({artwork:[...art,{src:'/mini.jpg',sizes:'64x64'}]}),[url+'/cover.jpg']);
});
test('prefer the declared large source, no made-up addresses', () => {
  assert.deepEqual(hold({attrs:{'data-full':'file:///missing', 'data-zoom-image':'/full', 'data-original':'/full'}}),[url+'/full']);
  assert.deepEqual(hold(),[]);
});
test('no change when display version is the largest, or source is a data URI', () => {
  assert.deepEqual(hold({set:'small.jpg 1x, mini.jpg 2x'}),[]);
  assert.deepEqual(hold({current:'data:image/png;base64,R0lG', set:'mini.jpg 1x, cover.jpg 2x'}),[]);
});
test('private pages and synthetic events send no message', () => {
  const set = 'mini.jpg 1x, cover.jpg 4x';
  assert.deepEqual(hold({set, trusted:false}),[]);
  assert.deepEqual(hold({set, privateMode:true}),[]);
});
test('prefer a supplied full-size image but keep a backup for oversized originals',()=>{
  assert.deepEqual(hold({set:'mini.jpg 100w, /natural.jpg 1600w, /original.jpg 6000w'}), [url+'/original.jpg',url+'/natural.jpg']);
});
test('a 1280px matching track beats the 320px responsive thumbnail', () => {
  const artwork = [{src:'mini.jpg',sizes:'64x64'}, {src:'album.jpg',sizes:'1280x1280'}];
  assert.deepEqual(hold({artwork, set:'mini.jpg 64w, medium.jpg 320w'}), [url+'/album.jpg',url+'/medium.jpg']);
});
test('sizes are optional but a matching track is still required', () => {
  const covers = [{src:'/cover.jpg'}, {src:'/fallback.jpg'}];
  assert.deepEqual(hold({artwork: covers}),[]);
  assert.deepEqual(hold({artwork: [{src:'/mini.jpg'},...covers]}), [url+'/cover.jpg', url+'/fallback.jpg']);
});
test('lazy set must include the same active image', () => {
  assert.deepEqual(hold({attrs:{'data-srcset':'x.jpg 60w, /wrong.jpg 800w'}}),[]);
  assert.deepEqual(hold({attrs:{'data-srcset':'mini.jpg 60w, /large.jpg 800w'}}),[url+'/large.jpg']);
});
test('an alternate cover survives failure of the largest declared file',()=>{
  const artwork = [{src:'mini.jpg', sizes:'64x64'}, {src:'broken.png',sizes:'1500x1500'}, {src:'other.png',sizes:'880x880'}];
  assert.deepEqual(hold({artwork}),[url+'/broken.png',url+'/other.png']);
});
