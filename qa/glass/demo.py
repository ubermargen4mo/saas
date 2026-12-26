#!/usr/bin/env python3
"""Local only. Start on the host, then adb reverse tcp:8767 tcp:8767. Needs Pillow."""
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from io import BytesIO
from math import sin, pi
from PIL import Image, ImageDraw, ImageFont

def font(sz,bold=False): return ImageFont.truetype('DejaVuSans'+('-Bold' if bold else '')+'.ttf',sz)
def art():
    im=Image.new('RGB',(1280,1280)); d=ImageDraw.Draw(im)
    for y in range(1280):
        v=min(1,y/890);d.line((0,y,1280,y),fill=tuple(round(a*(1-v)+b*v) for a,b in zip((24,47,109),(255,150,131))))
    d.ellipse((424,335,1014,925),fill='#ffe4ac')
    for i in range(9):
        d.polygon([(x,640+i*54+int(65*sin(x/160+i*.44)+29*sin(x/72+i*.25))) for x in range(1281)] + [(1280,1280),(0,1280)],fill=['#926493','#665483','#4f5192','#475792','#336294','#277690','#157d92','#155576','#0d3550'][i])
    d.text((82,73),'T I D E',font=font(108,True),fill='white');d.text((89,226),'A  L  B  U  M      /      0  4',font=font(27),fill='white');d.text((87,1165),'AFTER THE SUN    •    20:26',font=font(38,True),fill='white')
    return im
IM=art()
def jpg(sz,label=None):
    im=IM.resize((sz,sz),Image.Resampling.LANCZOS)
    if label: ImageDraw.Draw(im).text((6,sz-23),label,font=font(14,True),fill='white',stroke_width=2,stroke_fill='black')
    f=BytesIO();im.save(f,'JPEG',quality=94);return f.getvalue()
files={'cover.jpg':jpg(1280),'artwork.jpg':jpg(1000),'mid.jpg':jpg(320),'small.jpg':jpg(160,'160'),'tiny.jpg':jpg(56),'mini.jpg':jpg(58),'low.jpg':jpg(86),'missing.jpg':b'not image'}
head='''<!doctype html><html lang="ru"><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Волна • hrips</title><style>*{box-sizing:border-box}body{margin:0;font:16px sans-serif;color:white;background:#111726}h1{font-size:31px;letter-spacing:-1px;margin:14px 0 12px}p{margin:6px 0}a{color:inherit;text-decoration:none}button{font:inherit;border-radius:32px;background:#e4f4ff;color:#162839;border:0;padding:13px 20px}small{font-size:12px;letter-spacing:1.4px;color:#b2eafa}.panel{padding:26px 20px;background:#0c2846ee;border-radius:24px;box-shadow:0 4px 20px #0b204140}main{padding:24px;min-height:135vh;background:linear-gradient(145deg,#401a5e,#1a4669 27%,#0f3451 46%,#115279 54%,#e18778 76%,#232747)}.row{display:flex;align-items:center;gap:15px;padding:12px 0}.row img{display:block;border-radius:14px;min-width:58px;border:1px solid #fff3}.row b{font-size:17px}.row p{color:#dce2fa;font-size:13px}.chip{margin:10px 0;display:inline-block;background:#ffffff14;border-radius:34px;padding:11px 18px}.wave{height:380px;background:repeating-radial-gradient(ellipse 86% 110% at 100% 135%,#fff4 3px,transparent 6px,transparent 22px);margin:0 -24px}</style>'''
checks=head+'''<style>body{background:repeating-linear-gradient(90deg,#0a2149 0 6px,#4ee8ff 6px 12px)}body.next{background:repeating-linear-gradient(90deg,#922140 0 6px,#ffbe8e 6px 12px)}</style><body><section style="height:185vh;padding:24px"><div class="panel"><small>HRIPS   /   ANDROID 12</small><h1>Живой фон</h1><p>Проверка размытия под адресом</p><br><button onclick="document.body.classList.toggle('next')">Сменить фон</button><br><br><a href="/album">Открыть альбом →</a></div></section>'''
album=head+'''<main><small>В О Л Н А    /    М У З Ы К А</small><h1>Сейчас играет</h1><div class="row"><img alt="Обложка TIDE" width="72" height="72" src="/small.jpg" sizes="72px" srcset="/low.jpg 86w, /small.jpg 160w, /cover.jpg 1280w"><div><b>After the Sun</b><p>Tide · 2026</p></div></div><div class="row"><img alt="Только миниатюра" width="58" height="58" src="/tiny.jpg"><div><b>Эскиз</b><p>Только 56 × 56</p></div></div><div class="row"><img alt="Обложка миниплеера" width="58" height="58" src="/mini.jpg" srcset="/mini.jpg 58w, /mid.jpg 320w" sizes="18px"><div><b>Мини-плеер</b><p>Media Session</p></div></div><div class="row"><a href="/missing.jpg"><img alt="Ссылка с ошибкой" src="/low.jpg" width="58" height="58"></a><div><b>Тихий берег</b><p>Оригинал недоступен</p></div></div><a class="chip" href="/">Живой фон →</a><div class="wave"></div><h1>Ещё музыка</h1><div class="wave"></div></main><script>try{navigator.mediaSession.metadata = new MediaMetadata({title:'After the Sun',artwork:[{src:'/mini.jpg',sizes:'58x58'},{src:'/artwork.jpg',sizes:'1000x1000'}]})}catch(e){}</script>'''
motion=head+'''<style>body{background:#0a2149}.bands{position:fixed;inset:0;background:repeating-linear-gradient(90deg,#0a2149 0 6px,#4ee8ff 6px 12px)}.warm{background:repeating-linear-gradient(90deg,#922140 0 6px,#ffbe8e 6px 12px);animation:flip 12s steps(1,end) infinite}@keyframes flip{0%,100%{opacity:0}50%{opacity:1}}</style><body><div class="bands"></div><div class="bands warm"></div><section style="position:relative;padding:24px"><div class="panel"><small>HRIPS   /   ANDROID 12</small><h1>Живой фон</h1><p>Цвет меняется сам, без касаний.</p><br><a href="/album" class="chip">Открыть альбом →</a></div></section></body>'''
class Server(BaseHTTPRequestHandler):
    def do_GET(self):
        key=self.path[1:].split('?')[0];payload=files.get(key)
        if payload is None and key not in ('','album','index.html','motion'): self.send_error(404);return
        self.send_response(200);self.send_header('Content-Type','image/jpeg' if payload else 'text/html; charset=UTF-8');self.send_header('Cache-Control','no-store')
        data=payload or (album if key=='album' else motion if key=='motion' else checks).encode();self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
if __name__=='__main__':ThreadingHTTPServer(('127.0.0.1',8767), Server).serve_forever()
