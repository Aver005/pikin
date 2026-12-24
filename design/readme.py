"""Рисует живые картинки для README. Запуск: python design/readme.py"""

from photos import symbols
from svg import AMBER, DIM, EDGE, FAINT, INK, ON_AMBER, ON_SKY, RAISED, SIDE, SKY, icon, picture, rect, text, width

W = 1280
EASE = "cubic-bezier(.2,.8,.3,1)"
SPRING = "cubic-bezier(.3,1.6,.5,1)"

MARK = "M4.500 3.500h15a2 2 0 0 1 2 2v9.500a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2v-9.500a2 2 0 0 1 2-2zM8 21h8M12 17v4M12 13.500v-6M9.200 10l2.800-2.800 2.800 2.800"
CHECK = "M5 12.500l4.500 4.500L19 7.500"
FEATHER = "M12.700 19a2 2 0 0 0 1.400-.6l6.200-6.200a6 6 0 0 0-8.500-8.500L5.600 9.900A2 2 0 0 0 5 11.300V18a1 1 0 0 0 1 1zM16 8 2 22M17.500 15H9"
FEED = "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z"
FOLDER = "M3 7.500a2 2 0 0 1 2-2h4l2 2.500h8a2 2 0 0 1 2 2v7.500a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"
STAR = "M12 3.500l2.600 5.400 5.900.8-4.300 4.100 1.050 5.900L12 16.900l-5.250 2.800 1.050-5.900L3.500 9.700l5.900-.8z"
LOCK = "M6.500 11h11a1.500 1.500 0 0 1 1.500 1.500v6a1.500 1.500 0 0 1-1.500 1.500h-11A1.500 1.500 0 0 1 5 18.500v-6A1.500 1.500 0 0 1 6.500 11zM8 11V8a4 4 0 0 1 8 0v3"
PHONE = "M7.500 2.500h9A1.500 1.500 0 0 1 18 4v16a1.500 1.500 0 0 1-1.500 1.500h-9A1.500 1.500 0 0 1 6 20V4a1.500 1.500 0 0 1 1.500-1.500zM11 18.500h2"


class Scene:
    """Копит стили и рисунок. Все движения живут на одном круге."""

    def __init__(self, loop: float) -> None:
        self.loop, self.css, self.body, self.count = loop, [], [], 0

    def move(self, *steps: tuple[float, str], style: str = "") -> str:
        """Ключевые кадры в секундах. Возвращает имя класса."""
        self.count += 1
        name = f"a{self.count}"
        points = [(0.0, steps[0][1]), *steps, (self.loop, steps[-1][1])]
        frames = "".join(f"{at / self.loop * 100:.2f}%{{{css}}}" for at, css in points)
        self.css.append(f"@keyframes {name}{{{frames}}}.{name}{{animation:{name} {self.loop}s linear infinite;{style}}}")
        return name

    def shown(self, since: float, until: float, fade: float = 0.15) -> str:
        return self.move((since, "opacity:0"), (since + fade, "opacity:1"), (until, "opacity:1"), (until + fade, "opacity:0"))

    def pop(self, since: float, until: float, frm: str = "scale(.6)") -> str:
        return self.move(
            (since, f"opacity:0;transform:{frm};animation-timing-function:{SPRING}"), (since + 0.35, "opacity:1;transform:none"),
            (until, "opacity:1;transform:none"), (until + 0.2, "opacity:0;transform:none"), style="transform-box:fill-box;transform-origin:center",
        )

    def add(self, *parts: str) -> None:
        self.body.extend(parts)

    def save(self, name: str, height: int, title: str, defs: str = "") -> None:
        picture(name, W, height, title, "".join(self.css), defs, "".join(self.body))


def photo(name: str, x: float, y: float, size: float, radius: float = 0) -> str:
    """Снимок квадратом, при желании со скруглением."""
    image = f'<use href="#{name}" x="{x:.1f}" y="{y:.1f}" width="{size}" height="{size}"/>'
    return f'<g style="clip-path:inset(0 round {radius}px)">{image}</g>' if radius else image


def tile(scene: Scene, name: str, x: float, y: float, size: float, pick: tuple[float, float] | None) -> str:
    """Снимок в ленте: выделенный сжимается, под ним янтарь, в углу галочка. Как в ShotTile.kt."""
    if pick is None:
        return photo(name, x, y, size)
    since, until = pick
    flat, small = "transform:none;clip-path:inset(0 round 0px)", "transform:scale(.84);clip-path:inset(0 round 9px)"
    squeeze = scene.move((since, flat), (since + 0.18, small), (until, small), (until + 0.18, flat), style="transform-box:fill-box;transform-origin:center")
    lit = scene.shown(since, until, 0.12)
    badge = size * 0.17
    return (
        f'<g class="{lit}">{rect(x, y, size, size, 0, "#5a4124")}</g><g class="{squeeze}">{photo(name, x, y, size)}</g>'
        f'<g class="{lit}"><circle cx="{x + badge + 5:.1f}" cy="{y + badge + 5:.1f}" r="{badge:.1f}" fill="{AMBER}"/>{icon(CHECK, x + 5 + badge * 0.35, y + 5 + badge * 0.35, badge * 1.3, ON_AMBER, 3)}</g>'
    )


def finger(scene: Scene, path: list[tuple[float, float, float]], since: float, until: float, r: float = 17) -> str:
    """Палец: пятно, которое едет по точкам (время, x, y)."""
    way = scene.move(*[(at, f"transform:translate({x:.0f}px,{y:.0f}px);animation-timing-function:ease-in-out") for at, x, y in path])
    seen = scene.shown(since, until)
    return f'<g class="{seen}"><g class="{way}"><circle r="{r}" fill="#fff" fill-opacity=".38"/><circle r="{r}" fill="none" stroke="#fff" stroke-opacity=".85" stroke-width="2"/></g></g>'


def hero() -> None:
    """Ряд снимков летит на доску, потом одиночный попадает в буфер и вставляется в чат."""
    s = Scene(13.0)
    end = 12.3
    s.add(rect(0, 0, W, 740, fill="url(#sun)"))
    s.add(icon(MARK, 56, 58, 132, AMBER, 2.3), text("Пикинь", 206, 170, 138, 700, tracking=-0.045))
    s.add(text("Кинь фото с телефона.", 792, 104, 32, 600, tracking=-0.02), text("Оно уже на рабочем столе.", 792, 146, 32, 600, AMBER, tracking=-0.02))
    s.add(text("По домашней сети, без облака.", 792, 184, 19, 400, DIM))

    # Телефон
    px, py, pw, ph = 84, 246, 256, 458
    s.add(rect(px, py, pw, ph, 38, "#2c2833"), rect(px + 2, py + 2, pw - 4, ph - 4, 36, "#060508"), rect(px + 8, py + 8, pw - 16, ph - 16, 31, "#0e0c12"))
    s.add(f'<clipPath id="glass">{rect(px + 8, py + 8, pw - 16, ph - 16, 31)}</clipPath>')
    s.add(f'<circle cx="{px + pw / 2}" cy="{py + 24}" r="5" fill="#000"/>')
    s.add(text("Домашний комп", px + 24, py + 58, 16, 600), icon("M6 9l6 6 6-6", px + 28 + width("Домашний комп", 16, 600), py + 45, 16, DIM, 2.4))
    cell, gap, gx = 58.5, 2, px + 8
    batch = [(1.2, 3.3), (1.5, 3.3), (1.75, 3.3), (2.0, 3.3)]
    shelves = [
        ("Сегодня", py + 84, [["coffee", "cat", "road", "forest"], ["sunset", "peaks", "night", "flower"]]),
        ("Вчера", py + 236, [["lake", "food", "dunes", "aurora"], ["peaks", "sunset", "cat", "lake"], ["night", "dunes", "coffee", "road"]]),
    ]
    spots: dict[tuple[int, int, int], tuple[float, float]] = {}
    grid = []
    for d, (day, top, rows) in enumerate(shelves):
        grid.append(text(day, px + 24, top, 12.5, 500, DIM))
        for r, names in enumerate(rows):
            for c, name in enumerate(names):
                x, y = gx + c * (cell + gap), top + 9 + r * (cell + gap)
                spots[d, r, c] = (x, y)
                pick = batch[c] if (d, r) == (0, 1) else (6.0, 7.3) if (d, r, c) == (1, 0, 0) else None
                grid.append(tile(s, name, x, y, cell, pick))
    s.add(f'<g clip-path="url(#glass)">{"".join(grid)}{rect(px, py + ph - 120, pw, 120, fill="url(#foot)")}</g>')
    bar = py + ph - 66
    s.add(rect(px + 18, bar, 104, 44, 14, RAISED), rect(px + 22, bar + 4, 32, 36, 10, "#3f3b46"))
    s.add(icon(FEED, px + 29, bar + 13, 18, INK), icon(FOLDER, px + 61, bar + 13, 18, DIM), icon(STAR, px + 93, bar + 13, 18, DIM))
    s.add(rect(px + 128, bar, 44, 44, 14, RAISED), icon(FEATHER, px + 141, bar + 13, 18, DIM))
    s.add(rect(px + 178, bar, 60, 44, 14, RAISED), icon(MARK, px + 198, bar + 12, 20, DIM))
    for since, until, weight in ((1.2, 3.3, "14 МБ"), (6.0, 7.3, "3,8 МБ")):
        s.add(f'<g class="{s.shown(since, until)}">{rect(px + 178, bar, 60, 44, 14, AMBER)}{icon(MARK, px + 199, bar + 6, 18, ON_AMBER)}{text(weight, px + 208, bar + 37, 10.5, 600, ON_AMBER, "middle")}</g>')

    # Монитор
    mx, my, mw, mh = 470, 246, 746, 410
    s.add(f'<path d="M{mx + mw / 2 - 60} {my + mh}h120l12 44h-144z" fill="#201d26"/>', rect(mx + mw / 2 - 118, my + mh + 40, 236, 12, 6, "#2c2833"))
    s.add(rect(mx, my, mw, mh, 20, "#2c2833"), rect(mx + 2, my + 2, mw - 4, mh - 4, 18, "#060508"))
    s.add(f'<clipPath id="screen">{rect(mx + 10, my + 10, mw - 20, mh - 20, 11)}</clipPath><g clip-path="url(#screen)">{rect(mx + 10, my + 10, mw - 20, mh - 20, fill="url(#wall)")}'
          f'<path d="M{mx} {my + 290}q190-110 380-20t380-60v220h-760z" fill="#2c2140"/><path d="M{mx} {my + 350}q230-90 440-20t320-30v130h-760z" fill="#1c1630"/>'
          f'{rect(mx + 10, my + mh - 38, mw - 20, 28, fill="#0b0910", extra="fill-opacity=\".78\"")}{text("21:14", mx + mw - 26, my + mh - 19, 12, 500, INK, "end")}'
          + "".join(rect(mx + mw / 2 - 50 + i * 22, my + mh - 31, 14, 14, 4, c) for i, c in enumerate(("#6b9bd8", "#e0c06a", "#7ac29a", "#b58ad6"))) + "</g>")

    # Чат, куда вставляют
    cx, cy, cw, ch = mx + 34, my + 40, 296, 300
    s.add(rect(cx, cy, cw, ch, 14, "#17141c", f'stroke="{EDGE}"'), f'<circle cx="{cx + 28}" cy="{cy + 27}" r="12" fill="#6f5a9c"/>', text("Чат с командой", cx + 50, cy + 32, 14.5, 600), rect(cx, cy + 52, cw, 1, fill="#fff", extra='fill-opacity=".07"'))
    s.add(rect(cx + 16, cy + 68, 172, 36, 12, RAISED), text("скинь фото с озера", cx + 30, cy + 91, 14, 400))
    single_note, paste = 8.35, 9.6
    s.add(f'<g class="{s.pop(paste, end)}">{rect(cx + cw - 146, cy + 116, 130, 130, 14, AMBER)}{photo("lake", cx + cw - 142, cy + 120, 122, 11)}</g>')
    s.add(rect(cx + 16, cy + ch - 44, cw - 32, 30, 10, "#211e27"), text("Сообщение", cx + 30, cy + ch - 24.5, 13, 400, FAINT))

    # Доска: пустая едва видна, с приходом фото проявляется
    slot, space = 98, 8
    bx, by = mx + 364, my + 40
    bw, bh = slot * 3 + space * 4, slot * 2 + space * 3 + 88
    s.add(rect(bx, by, bw, bh, 16, "none", 'stroke="#fff" stroke-opacity=".28"'), f'<g class="{s.shown(3.7, end, 0.4)}">{rect(bx, by, bw, bh, 16, "#0e0c12")}</g>')
    place = lambda n: (bx + space + n % 3 * (slot + space), by + space + n // 3 * (slot + space))
    flights = [("sunset", spots[0, 1, 0], 3.2), ("peaks", spots[0, 1, 1], 3.38), ("night", spots[0, 1, 2], 3.56), ("flower", spots[0, 1, 3], 3.74), ("lake", spots[1, 0, 0], 7.2)]
    air = []
    for n, (name, (x, y), start) in enumerate(flights):
        tx, ty = place(n)
        dx, dy, took, k = x - tx, y - ty, 1.05, cell / slot
        top = min(y, ty) - 120 - ty
        across = s.move((start, f"transform:translateX({dx:.0f}px);animation-timing-function:cubic-bezier(.35,0,.35,1)"), (start + took, "transform:none"))
        up = s.move((start, f"transform:translateY({dy:.0f}px);animation-timing-function:cubic-bezier(.2,.6,.5,1)"), (start + took * 0.5, f"transform:translateY({top:.0f}px);animation-timing-function:cubic-bezier(.5,0,.6,1)"), (start + took, "transform:none"))
        size = s.move((start, f"transform:scale({k:.2f})"), (start + took * 0.5, "transform:scale(.8) rotate(7deg)"), (start + took, f"transform:scale(1.07);animation-timing-function:{EASE}"), (start + took + 0.25, "transform:none"), style=f"transform-origin:{tx}px {ty}px")
        seen = s.move((start, "opacity:0"), (start + 0.05, "opacity:1"), (end, "opacity:1"), (end + 0.3, "opacity:0"))
        note = ""
        if name == "lake":
            note = f'<g class="{s.shown(single_note, 11.4)}"><g style="clip-path:inset(0 round 8px)">{rect(tx, ty + slot - 46, slot, 46, 0, "url(#shade)")}</g>{text("В буфере,", tx + 9, ty + slot - 23, 12, 600, "#fff")}{text("жми Ctrl+V", tx + 9, ty + slot - 8, 12, 600, "#fff")}</g>'
        air.append(f'<g class="{seen}"><g class="{across}"><g class="{up}"><g class="{size}">{photo(name, tx, ty, slot, 9)}{note}</g></g></g></g>')
    s.add(*air)

    # Клавиши под доской
    press = s.move((paste - 0.25, "transform:none"), (paste - 0.12, "transform:translateY(4px)"), (paste + 0.1, "transform:translateY(4px)"), (paste + 0.25, "transform:none"))
    keys = ""
    for label, x, w in (("Ctrl", bx + bw / 2 - 62, 66), ("V", bx + bw / 2 + 14, 48)):
        y = by + bh - 66
        keys += rect(x, y + 6, w, 44, 11, "#a86c17") + f'<g class="{press}">{rect(x, y, w, 44, 11, AMBER)}{text(label, x + w / 2, y + 28, 17, 700, ON_AMBER, "middle")}</g>'
    s.add(f'<g class="{s.pop(8.75, 11.2, "translateY(14px)")}">{keys}</g>')

    row_y = spots[0, 1, 0][1] + cell / 2
    column = lambda c: spots[0, 1, c][0] + cell / 2
    send = (px + 208, bar + 22)
    lone = spots[1, 0, 0]
    s.add(finger(s, [(0.8, column(0), row_y), (1.2, column(0), row_y), (2.1, column(3), row_y), (2.35, column(3), row_y), (2.85, *send)], 0.8, 3.3))
    s.add(finger(s, [(5.6, lone[0] + 30, lone[1] + 30), (6.2, lone[0] + 30, lone[1] + 30), (6.8, *send)], 5.6, 7.3))
    defs = symbols() + (
        f'<radialGradient id="sun" cx="860" cy="420" r="620" gradientUnits="userSpaceOnUse"><stop stop-color="{AMBER}" stop-opacity=".2"/><stop offset="1" stop-color="{AMBER}" stop-opacity="0"/></radialGradient>'
        '<linearGradient id="wall" x2="0" y2="1"><stop stop-color="#2b2350"/><stop offset=".55" stop-color="#7a3f63"/><stop offset="1" stop-color="#d9824f"/></linearGradient>'
        '<linearGradient id="foot" x2="0" y2="1"><stop stop-color="#0e0c12" stop-opacity="0"/><stop offset=".6" stop-color="#0e0c12"/></linearGradient>'
        '<linearGradient id="shade" x2="0" y2="1"><stop stop-opacity="0"/><stop offset=".6" stop-opacity=".8"/></linearGradient>'
    )
    s.save("hero", 740, "Пикинь: ряд фото с телефона летит на доску рабочего стола, одиночное сразу вставляется через Ctrl+V", defs)


def gestures() -> None:
    """Три жеста выделения."""
    s = Scene(6.0)
    names = ["sunset", "forest", "cat", "peaks", "coffee", "night", "dunes", "flower", "lake", "road", "aurora", "food"]
    cell, gap, until = 78, 3, 5.2
    panels = [
        ("Держи и веди вбок", "выделится ряд", {4: 1.0, 5: 1.3, 6: 1.6, 7: 1.9}, [(0.7, 0, 1), (1.0, 0, 1), (2.0, 3, 1), (2.6, 3, 1)]),
        ("Веди вниз", "ряды берутся целиком", {0: 1.0, 1: 1.3, 2: 1.3, 3: 1.3, 4: 1.3, 5: 1.6, 6: 1.6, 7: 1.6, 8: 1.6, 9: 1.9}, [(0.7, 0, 0), (1.0, 0, 0), (1.8, 0.9, 2), (2.6, 1, 2)]),
        ("Дважды по дате", "и весь день твой", {i: 1.5 for i in range(12)}, []),
    ]
    for n, (title, hint, picks, way) in enumerate(panels):
        x0, y0 = 54 + n * 412, 92
        s.add(rect(x0 - 18, 32, 384, 418, 24, SIDE), text("12 декабря", x0 + 14, 72, 17, 500, INK if n == 2 else DIM))
        for i in range(12):
            name = names[(i + n * 5) % 12]
            x, y = x0 + 13 + i % 4 * (cell + gap), y0 + i // 4 * (cell + gap)
            s.add(tile(s, name, x, y, cell, (picks[i], until) if i in picks else None))
        s.add(text(title, x0 + 14, 386, 25, 600, tracking=-0.01), text(hint, x0 + 14, 418, 18, 400, DIM))
        if way:
            s.add(finger(s, [(at, x0 + 13 + c * (cell + gap) + cell / 2, y0 + r * (cell + gap) + cell / 2) for at, c, r in way], 0.7, 2.6, 21))
        else:
            for at in (1.05, 1.4):
                tap = s.move((at, "opacity:0;transform:scale(1.5)"), (at + 0.08, "opacity:1;transform:none"), (at + 0.18, "opacity:1;transform:none"), (at + 0.26, "opacity:0;transform:scale(1.3)"), style="transform-box:fill-box;transform-origin:center")
                s.add(f'<circle class="{tap}" cx="{x0 + 60}" cy="66" r="21" fill="#fff" fill-opacity=".38" stroke="#fff" stroke-opacity=".85" stroke-width="2"/>')
    s.save("gestures", 482, "Жесты выделения: вбок — ряд, вниз — целые ряды, двойной тап по дате — весь день", symbols())


def route() -> None:
    """Дома посылка идёт прямо, вдали — запечатанной через свой сервер."""
    s = Scene(6.0)
    left, right, high, low = 190, 1090, 158, 372
    for x, sign, label in ((left, PHONE, "Телефон"), (right, MARK, "Компьютер")):
        s.add(rect(x - 74, high - 74, 148, 148, 34, SIDE, f'stroke="{EDGE}"'), icon(sign, x - 38, high - 38, 76, INK, 1.5), text(label, x, high + 108, 20, 600, INK, "middle"))
    near, far = left + 98, right - 98
    s.add(f'<path d="M{near} {high}H{far}" stroke="{AMBER}" stroke-width="3" stroke-dasharray="2 11" stroke-linecap="round"/>')
    s.add(text("Дома: прямо по Wi-Fi", W / 2, high - 70, 26, 600, AMBER, "middle", -0.01), text("без облака и без аккаунта", W / 2, high - 42, 18, 400, DIM, "middle"))
    names = ["sunset", "cat", "peaks"]
    for n, name in enumerate(names):
        start = n * 0.5
        go = s.move((start, "opacity:0;transform:translateX(0);animation-timing-function:cubic-bezier(.5,0,.3,1)"), (start + 0.02, "opacity:1;transform:translateX(0);animation-timing-function:cubic-bezier(.5,0,.3,1)"), (start + 1.3, f"opacity:1;transform:translateX({far - near - 56}px)"), (start + 1.45, f"opacity:0;transform:translateX({far - near - 56}px)"))
        s.add(f'<g class="{go}">{photo(name, near, high - 28, 56, 11)}</g>')

    sx, sw = W / 2, 330
    s.add(f'<path d="M{left} {high + 128}V{low - 16}a28 28 0 0 0 28 28H{right - 28}a28 28 0 0 0 28-28V{high + 128}" fill="none" stroke="{SKY}" stroke-width="3" stroke-dasharray="2 11" stroke-linecap="round" opacity=".8"/>')
    s.add(rect(sx - sw / 2, low - 58, sw, 140, 26, SIDE, f'stroke="{EDGE}"'), text("Свой сервер", sx, low - 14, 24, 600, INK, "middle"), text("видит только размер и время", sx, low + 16, 17, 400, DIM, "middle"), text("посылка ждёт до семи дней", sx, low + 43, 17, 400, DIM, "middle"))
    s.add(text("Вдали от дома", left + 36, low - 56, 22, 600, SKY), text("в закрытом конверте", left + 36, low - 28, 18, 400, DIM))
    y = low + 12
    a, b = left, sx - sw / 2 - 4
    c, d = sx + sw / 2 + 4, right
    pick = "cubic-bezier(.4,0,.4,1)"
    trip = s.move(
        (1.9, f"opacity:0;transform:translate({a}px,{high + 150}px)"), (2.0, f"opacity:1;transform:translate({a}px,{high + 150}px);animation-timing-function:{pick}"),
        (2.4, f"opacity:1;transform:translate({a}px,{y}px);animation-timing-function:{pick}"), (3.2, f"opacity:1;transform:translate({b}px,{y}px)"), (3.3, f"opacity:0;transform:translate({b + 20}px,{y}px)"),
        (4.0, f"opacity:0;transform:translate({c - 20}px,{y}px)"), (4.1, f"opacity:1;transform:translate({c}px,{y}px);animation-timing-function:{pick}"), (4.9, f"opacity:1;transform:translate({d}px,{y}px);animation-timing-function:{pick}"),
        (5.3, f"opacity:1;transform:translate({d}px,{high + 150}px)"), (5.45, f"opacity:0;transform:translate({d}px,{high + 150}px)"),
    )
    s.add(f'<g class="{trip}">{rect(-30, -22, 60, 44, 11, SKY)}{icon(LOCK, -14, -15, 28, ON_SKY, 2)}</g>')
    s.save("route", 490, "Дома файл идёт прямо по Wi-Fi, вдали — зашифрованным через свой сервер", symbols())


def numbers() -> None:
    """Замеры из docs/feasibility.md и решения из docs/decisions.md."""
    cells = [
        ("2 с", "летит видео на 8,4 МБ", "и доходит байт в байт"),
        ("0", "вопросов при отправке:", "нажал, и полетело"),
        ("1 раз", "показать телефону QR,", "дальше находят друг друга"),
        ("24 ч", "фото лежит на доске,", "а в папке сколько скажешь"),
        ("7 дней", "ждёт на сервере, если", "комп выключен"),
        ("4,3 МБ", "весит приложение", "на телефоне"),
    ]
    css, body = ["@keyframes rise{from{transform:translateY(16px)}}"], []
    for n, (big, first, second) in enumerate(cells):
        x, y = 60 + n % 3 * 400, 118 + n // 3 * 206
        css.append(f".c{n}{{animation:rise .7s {EASE} {n * 0.09:.2f}s backwards}}")
        body.append(f'<g class="c{n}">{text(big, x - 3, y, 76, 700, AMBER, tracking=-0.045)}{text(first, x, y + 42, 19, 400, DIM)}{text(second, x, y + 69, 19, 400, DIM)}</g>')
    body.append(rect(60, 218, W - 120, 1, fill="#fff", extra='fill-opacity=".08"'))
    picture("numbers", W, 430, "Видео 8,4 МБ за 2 секунды, ноль вопросов, QR один раз, сутки на доске, неделя на сервере, приложение 4,3 МБ", "".join(css), "", "".join(body))


hero()
gestures()
route()
numbers()
