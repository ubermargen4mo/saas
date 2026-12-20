#!/usr/bin/env python3
"""Локальные файлы без данных пользователя. Подключение с эмулятора: adb reverse tcp:8766 tcp:8766"""
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import re
import time
import threading

DATA = bytes(range(256)) * 16384
SMALL = bytes(range(256)) * 4096
ETAG = '"hrips-demo-v1"'
interrupted = set()
lock = threading.Lock()

class Demo(BaseHTTPRequestHandler):
    def do_GET(self):
        filename = self.path.split('?', 1)[0].lstrip('/')
        if filename in ('', 'index.html', 'second.html'):
            is_second = filename == 'second.html'
            title = 'Проверка 02' if is_second else 'Проверка 01'
            other = '/index.html' if is_second else '/second.html'
            color = '#bce8ff' if is_second else '#cef3e2'
            page = f'''<!doctype html><html lang="ru"><meta charset=utf-8>
<meta name="viewport" content="width=device-width,initial-scale=1"><title>HRIPS · {title}</title>
<style>body{{margin:24px;font:19px sans-serif;background:{color};color:#14323a}}a{{display:block;color:#154781;margin:24px 0}}</style>
<h1>HRIPS</h1><p>{title} · Страница загружена</p>
<a href="{other}">Следующая страница</a>
<a href="/sample.bin" download>Обычная загрузка · 1 МиБ</a>
<a href="/interrupt.bin" download>Загрузка с обрывом · 4 МиБ</a>
<a href="/slow.bin" download>Пауза и продолжение · 4 МиБ</a>
<input type=text placeholder="Проверка ввода"><section style="height:130vh"></section>Конец</html>'''.encode()
            self.send_response(200)
            self.send_header('Content-Type','text/html; charset=utf-8')
            self.send_header('Content-Length', str(len(page)))
            self.end_headers()
            self.wfile.write(page)
            return
        if filename not in ('interrupt.bin', 'sample.bin', 'slow.bin', 'full.bin'):
            self.send_error(404)
            return
        blob = SMALL if filename == 'sample.bin' else DATA
        n = len(blob)
        header = self.headers.get('Range', '')
        ifrange = self.headers.get('If-Range', '')
        self.log_message('Range=%r If-Range=%r', header, ifrange)
        match = re.fullmatch(r'bytes=(\d+)-', header)
        start = int(match.group(1)) if match and ifrange in ('', ETAG) else 0
        if start >= n:
            self.send_response(416)
            self.send_header('Content-Range', f'bytes */{n}')
            self.end_headers()
            return
        self.send_response(206 if start else 200)
        self.send_header('Content-Type','application/octet-stream')
        self.send_header('Content-Disposition',f'attachment; filename="{filename}"')
        self.send_header('Cache-Control', 'no-store')
        if filename != 'sample.bin':
            self.send_header('ETag', ETAG)
            self.send_header('Accept-Ranges','bytes')
        self.send_header('Content-Length',str(n-start))
        if start:
            self.send_header('Content-Range',f'bytes {start}-{n-1}/{n}')
        self.end_headers()
        with lock:
            drop = filename == 'interrupt.bin' and start == 0 and self.path not in interrupted
            interrupted.add(self.path)
        try:
            if drop:
                self.wfile.write(blob[:n//4])
                self.wfile.flush()
                time.sleep(2)
                self.close_connection = True
                return
            if filename != 'slow.bin':
                self.wfile.write(blob[start:])
                return
            for i in range(start, n, 16384):
                self.wfile.write(blob[i:i+16384]); self.wfile.flush(); time.sleep(.55)
        except (BrokenPipeError, ConnectionResetError):
            self.log_message('Остановка потока клиентом')

if __name__ == '__main__':
    print('1 MiB:', hashlib.sha256(SMALL).hexdigest())
    print('4 MiB:', hashlib.sha256(DATA).hexdigest())
    print('http://127.0.0.1:8766/index.html', flush=True)
    ThreadingHTTPServer(('127.0.0.1', 8766), Demo).serve_forever()
