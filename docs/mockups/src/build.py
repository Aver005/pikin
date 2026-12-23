"""Собирает gallery.html: python build.py <папка с jpg> <папка шрифтов Geist>"""
import base64, io, json, os, sys
from PIL import Image
pics, fonts = sys.argv[1], sys.argv[2]
here = os.path.dirname(os.path.abspath(__file__))
read = lambda n: open(os.path.join(here, n), encoding='utf-8').read()
b64 = lambda b: base64.b64encode(b).decode()

ORDER = [237,431,'chat',10,133,63,30,  42,49,102,'chart',164,274,84,225,16,  29,200,28,582,15,514,'note',211,57,152,292,76,  488,40,58,250,312,106,111,  257,326,175,238,429,20,122,24]
COUNTS = [7, 9, 12, 7, 8]
DAYS = [dict(name='Сегодня',num='23',short='сегодня'),dict(name='Вчера',num='22',short='вчера'),dict(name='20 декабря',num='20',short='дек'),dict(name='14 декабря',num='14',short='дек'),dict(name='3 декабря',num='3',short='дек')]
TRAVEL = {10,133,49,164,274,84,16,29,28,15,211,57,58,257,238,122}
TG = {102,152,292,40,111,326,429,582,175}
VIDEO = {63:('0:09',38),84:('0:42',164),200:('1:15',290),15:('0:18',71),257:('2:04',486)}
bar = lambda x,y,w,h,c,r=6: f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{c}"/>'
SHOTS = {
 'chat': bar(0,0,260,260,'#17212b',0)+bar(16,30,150,40,'#22303d',14)+bar(28,44,110,7,'#7d93a6')+bar(94,84,150,54,'#2b5278',14)+bar(108,99,118,7,'#cfe3f5')+bar(108,115,84,7,'#cfe3f5')+bar(16,152,120,36,'#22303d',14)+bar(28,166,82,7,'#7d93a6')+bar(0,216,260,44,'#1e2a36',0)+bar(18,233,150,9,'#4a5e70'),
 'chart': bar(0,0,260,260,'#f6f7f9',0)+bar(22,26,96,12,'#1c2430')+bar(22,48,60,7,'#9aa3af')+''.join(bar(24+i*37,210-h,24,h,c,5) for i,(h,c) in enumerate([(52,'#c9d3e0'),(84,'#c9d3e0'),(70,'#c9d3e0'),(118,'#3b6fe0'),(96,'#c9d3e0'),(134,'#c9d3e0')]))+bar(22,220,216,2,'#d5dae1'),
 'note': bar(0,0,260,260,'#fffdf5',0)+bar(26,30,120,14,'#2a2a2a')+''.join(bar(26,66+i*26,14,14,'#e5b84a',4)+bar(52,69+i*26,w,8,'#8b877c') for i,w in enumerate([150,118,168,92,134,110])),
}
def src(k):
    if k in SHOTS:
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 260 260">{SHOTS[k]}</svg>'
        return 'data:image/svg+xml;base64,' + b64(svg.encode())
    out = io.BytesIO()
    Image.open(os.path.join(pics, f'{k}.jpg')).convert('RGB').save(out, 'WEBP', quality=52, method=6)
    return 'data:image/webp;base64,' + b64(out.getvalue())
photos, day = [], [d for d,n in enumerate(COUNTS) for _ in range(n)]
assert len(day) == len(ORDER), (len(day), len(ORDER))
for i, k in enumerate(ORDER):
    album = 'Скриншоты' if k in SHOTS else 'Поездки' if k in TRAVEL else 'Telegram' if k in TG else 'Камера'
    p = dict(id=i, img=i, day=day[i], album=album, mb=1.1 if k in SHOTS else round(3.4 + (i * 37 % 53) / 10, 1))
    if k in VIDEO: p.update(dur=VIDEO[k][0], mb=VIDEO[k][1])
    photos.append(p)
js = lambda v: json.dumps(v, ensure_ascii=False)
data = f"const IMG={js([src(k) for k in ORDER])};const PHOTOS={js(photos)};const DAYS={js(DAYS)};const ALBUMS={js(['Камера','Скриншоты','Telegram','Поездки'])};"
face = lambda n, r: '@font-face{font-family:Geist;font-weight:100 900;src:url(data:font/woff2;base64,'+b64(open(os.path.join(fonts,f'geist-{n}-wght-normal.woff2'),'rb').read())+') format("woff2");unicode-range:'+r+'}'
html = read('page.html').replace('/*FONTS*/', face('cyrillic','U+0301,U+0400-045F,U+0490-0491,U+04B0-04B1,U+2116')+face('latin','U+0000-00FF,U+2000-206F'))
html = html.replace('/*CSS*/', read('page.css')).replace('/*DATA*/', data).replace('/*JS*/', read('page.js'))
open(os.path.join(here, '..', 'gallery.html'), 'w', encoding='utf-8', newline='\n').write(html)
print(len(html.encode()) // 1024, 'KB')
