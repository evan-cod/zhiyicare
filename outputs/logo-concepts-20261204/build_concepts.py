"""Generate review-only vector logo concepts; no application assets are replaced."""
from pathlib import Path
import json

OUT = Path(__file__).resolve().parent
INK = '#101820'
FONT = "'PingFang SC','Arial Unicode MS','Microsoft YaHei',sans-serif"

CONCEPTS = [
    dict(id='A', slug='soft-z', name='柔弧 Z', tag='简洁 · 现代 · 延续识别',
         desc='用圆角和更少的笔画，重新整理字母 Z。',
         color='#2466B3', accent='#84B9DE',
         mark='<path d="M20 23H80L24 79H84" fill="none" stroke="{p}" stroke-width="16" stroke-linecap="round" stroke-linejoin="round"/><path d="M51 52L24 79H84" fill="none" stroke="{s}" stroke-width="16" stroke-linecap="round" stroke-linejoin="round"/>'),
    dict(id='B', slug='cloud-heart', name='云心守护', tag='温暖 · 云端 · 照护',
         desc='把爱心藏进云朵，让「云护」更直观。',
         color='#2771B8', accent='#8CBFE1',
         mark='<path fill="{p}" fill-rule="evenodd" d="M26 78C14 78 7 70 7 59C7 48 14 40 25 39C28 24 39 16 52 17C65 17 75 25 78 37C89 39 95 47 95 58C95 70 86 78 74 78ZM51 66L37 53C31 47 34 39 41 39C46 39 49 42 51 45C53 42 56 39 61 39C68 39 71 47 65 53Z"/>'),
    dict(id='C', slug='care-embrace', name='相伴环抱', tag='亲和 · 陪伴 · 人文关怀',
         desc='两个人物与环抱的弧线，表达有人相伴。',
         color='#235D9D', accent='#81B5D2',
         mark='<circle cx="33" cy="26" r="10" fill="{p}"/><circle cx="67" cy="31" r="8" fill="{s}"/><path d="M31 49C18 46 12 58 19 70C27 84 40 89 53 89" fill="none" stroke="{p}" stroke-width="13" stroke-linecap="round"/><path d="M70 51C81 50 87 61 80 72C73 83 62 89 53 89" fill="none" stroke="{s}" stroke-width="13" stroke-linecap="round"/><path d="M32 49C40 51 42 63 50 66C58 68 66 61 70 51" fill="none" stroke="{p}" stroke-width="11" stroke-linecap="round"/>'),
    dict(id='D', slug='care-window', name='颐居之窗', tag='安定 · 秩序 · 机构气质',
         desc='柔和拱形围合一扇窗，表达安居与守护。',
         color='#245992', accent='#8BB8D7',
         mark='<path d="M12 46V42C12 24 27 11 44 11V46Z" fill="{p}"/><path d="M56 11C73 11 88 24 88 42V46H56Z" fill="{s}"/><path d="M12 58H44V90H24C17 90 12 85 12 78Z" fill="{p}"/><path d="M56 58H88V78C88 85 83 90 76 90H56Z" fill="{p}"/>'),
]

def txt(x, y, text, size=24, weight=400, fill=INK, extra=''):
    return f'<text x="{x}" y="{y}" font-size="{size}" font-weight="{weight}" fill="{fill}" {extra}>{text}</text>'

def mark(c, x, y, size, mono=None):
    body = c['mark'].format(p=mono or c['color'], s=mono or c['accent'])
    return f'<g transform="translate({x} {y}) scale({size/100})">{body}</g>'

def lockup(c, x, y, scale=1, horizontal=False):
    s = f'<g transform="translate({x} {y}) scale({scale})">' + mark(c, 0, 0, 100)
    if horizontal:
        s += txt(126, 65, '智颐云护', 47, 650)
        s += txt(360, 60, 'ZHIYI CARE', 22, 600, extra='letter-spacing="4"')
    else:
        s += txt(131, 49, '智颐云护', 46, 650)
        s += txt(133, 83, 'ZHIYI CARE', 19, 550, extra='letter-spacing="4.8"')
    return s + '</g>'

def wrap(body, w, h):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}"><style>text{{font-family:{FONT}}}</style>{body}</svg>'

def card(c, x, y):
    body = f'<rect x="{x}" y="{y}" width="816" height="550" rx="24" fill="#FFFFFF" stroke="#DCE6EC"/>'
    body += f'<rect x="{x+30}" y="{y+29}" width="44" height="44" rx="13" fill="{c["color"]}"/>'
    body += txt(x+52,y+60,c['id'],25,650,'#FFFFFF','text-anchor="middle"')
    body += txt(x+91,y+61,c['name'],28,600)
    body += txt(x+786,y+58,c['tag'],19,400,'#536A7D','text-anchor="end"')
    body += lockup(c,x+108,y+123,1.5)
    body += txt(x+408,y+320,c['desc'],23,400,'#516574','text-anchor="middle"')
    body += f'<path d="M{x+32} {y+351}H{x+784}" stroke="#E7EDF1"/>'
    body += f'<rect x="{x+32}" y="{y+374}" width="752" height="88" rx="15" fill="#E6F1F7"/>'
    body += lockup(c,x+66,y+389,.56,True)
    body += txt(x+759,y+426,'横向组合',16,400,'#617789','text-anchor="end"')
    body += txt(x+35,y+512,'图标应用',17,400,'#617789')
    body += mark(c,x+158,y+483,37)
    body += mark(c,x+215,y+486,30)
    body += f'<rect x="{x+268}" y="{y+480}" width="44" height="44" rx="11" fill="{c["color"]}"/>'
    body += mark(c,x+274,y+486,32,'#FFFFFF')
    body += mark(c,x+338,y+483,37,INK)
    body += f'<circle cx="{x+730}" cy="{y+503}" r="12" fill="{c["color"]}"/><circle cx="{x+765}" cy="{y+503}" r="12" fill="{c["accent"]}"/>'
    return body

body = '<rect width="1800" height="1428" fill="#F3F6F8"/>'
body += txt(72,65,'ZHIYI CARE  /  BRAND EXPLORATION',16,600,'#526D85','letter-spacing="2.8"')
body += txt(72,126,'智颐云护 · 图标参考方案',45,650)
body += txt(1728,119,'04 CONCEPTS',17,500,'#526D85','text-anchor="end" letter-spacing="2"')
body += txt(72,169,'同一套文字与蓝色基调，比较四种不同的品牌表达。',22,400,'#617383')
for i,c in enumerate(CONCEPTS):
    body += card(c,72+(i%2)*840,207+(i//2)*574)
body += txt(72,1384,'概念参考  ·  2026.12.04',17,400,'#617383')
body += txt(1728,1384,'选择 A / B / C / D，再细化图形、颜色与字距。',18,400,'#617383','text-anchor="end"')
(OUT/'智颐云护-四款图标参考.svg').write_text(wrap(body,1800,1428))

for c in CONCEPTS:
    standalone = '<title>'+c['id']+' '+c['name']+'</title>'+mark(c,0,0,100)
    (OUT/f'{c["id"]}-{c["slug"]}.svg').write_text(wrap(standalone,100,100))
    single = '<rect width="960" height="694" fill="#F3F6F8"/>'
    single += card(c,72,72)
    (OUT/f'{c["id"]}-{c["name"]}-参考.svg').write_text(wrap(single,960,694))

(OUT/'concepts.json').write_text(json.dumps(CONCEPTS,ensure_ascii=False,indent=2))
(OUT/'README.md').write_text('''# 智颐云护图标参考方案

2026-12-04。根据用户提供的现有蓝色 Z 图标与「智颐云护 / ZHIYI CARE」截图绘制，供选择设计方向。尚未替换应用图标。

- `智颐云护-四款图标参考.png` / `.svg`：四款完整对比设计板。
- `A–D` 开头、带「参考」的 PNG / SVG：各款独立设计板。
- `A-soft-z.svg` / `B-cloud-heart.svg` / `C-care-embrace.svg` / `D-care-window.svg`：透明底图标矢量草稿。
- `index.html`：离线查看页，可点选方案并放大查看。
- `concepts.json`：方案名称、文案、颜色与图形路径。
- `build_concepts.py`：生成矢量参考图。
- `render_concepts.cjs`：将参考图渲染为 PNG，生成离线查看页。

四款采用相同中文字标、相同字号与背景，便于比较图形方向；展示横向组合、小图标与单色样式。此次为设计探索，正式采用后再按导航、登录页与浏览器图标分别微调。
''')
print(OUT)
