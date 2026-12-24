"""Нарисованные снимки для картинок README: чужих фото в репозитории нет."""

from math import cos, pi, sin


def sky(name: str, *stops: str) -> str:
    colors = "".join(f'<stop offset="{i / (len(stops) - 1):.2f}" stop-color="{c}"/>' for i, c in enumerate(stops))
    return f'<linearGradient id="{name}" x2="0" y2="1">{colors}</linearGradient><path fill="url(#{name})" d="M0 0h100v100H0z"/>'


def stars(*places: tuple[float, float]) -> str:
    return "".join(f'<circle cx="{x}" cy="{y}" r=".9" fill="#fff" opacity=".8"/>' for x, y in places)


def windows(x: int, y: int, columns: int, rows: int, dark: set[int]) -> str:
    return "".join(
        f'<path fill="#ffd27a" d="M{x + c * 6} {y + r * 8}h3v4h-3z"/>' for r in range(rows) for c in range(columns) if (r * columns + c) not in dark
    )


def petals(count: int, x: float, y: float, reach: float, color: str) -> str:
    return "".join(
        f'<ellipse cx="{x + reach * cos(i * 2 * pi / count):.1f}" cy="{y + reach * sin(i * 2 * pi / count):.1f}" rx="{reach * 0.72:.1f}" ry="{reach * 0.4:.1f}" transform="rotate({i * 360 / count:.0f} {x + reach * cos(i * 2 * pi / count):.1f} {y + reach * sin(i * 2 * pi / count):.1f})" fill="{color}"/>'
        for i in range(count)
    )


PHOTOS = {
    "sunset": sky("g-sunset", "#3a2a5e", "#c8566b", "#ffb35c")
    + '<circle cx="62" cy="58" r="13" fill="#fff0c2"/><path fill="#2b2350" d="M0 62h100v38H0z"/><path stroke="#ffc878" stroke-width="2.200" stroke-linecap="round" d="M50 68h24M55 75h15M46 82h28M58 90h11"/>',
    "peaks": sky("g-peaks", "#8fc7e8", "#dff0f4")
    + '<path fill="#6d8fb0" d="M0 70 26 34l18 24 20-32 36 48v26H0z"/><path fill="#fff" d="m26 34-9 13 7-2 4 5 5-6zM64 26 53 43l8-3 4 7 6-6 6 3z"/><path fill="#2f5d50" d="M0 78q24-14 50-2t50-6v30H0z"/>',
    "night": sky("g-night", "#0c1030", "#2b2a63", "#6b4a86") + stars((12, 14), (30, 8), (44, 22), (58, 10), (88, 30), (20, 34))
    + '<circle cx="76" cy="20" r="8" fill="#fdf3d0"/><circle cx="80" cy="17" r="7" fill="#1c1d49"/><path fill="#0d0e22" d="M0 58h20V40h20v26h12V30h22v24h26v46H0z"/>'
    + windows(23, 45, 3, 5, {1, 5, 9, 12}) + windows(55, 36, 3, 7, {0, 4, 8, 10, 17}) + windows(78, 60, 3, 4, {2, 3, 7}) + windows(3, 64, 3, 4, {1, 6, 8}),
    "forest": sky("g-forest", "#f3dba6", "#c9cf9a")
    + '<circle cx="28" cy="26" r="9" fill="#fff6d8"/><path fill="#8fae7f" d="m0 60 12-24 10 20 12-28 12 26 12-22 12 24 12-28 18 30v42H0z"/><path fill="#2f5b43" d="m0 78 10-22 12 22 14-30 14 28 12-24 14 26 12-22 12 20v24H0z"/><path fill="#1c3b2d" d="M0 86q50-10 100 0v14H0z"/>',
    "dunes": sky("g-dunes", "#5fb7c9", "#f7d9a4")
    + '<circle cx="74" cy="24" r="8" fill="#fff"/><path fill="#e39a4f" d="M0 60q30-20 54-2t46-8v50H0z"/><path fill="#b8662f" d="M0 82q40-26 66-10t34 2v26H0z"/><path fill="#d98443" d="M0 82q40-26 66-10-30 2-40 28H0z"/>',
    "coffee": '<path fill="#c98d5b" d="M0 0h100v100H0z"/><path stroke="#b57a49" stroke-width="2" d="M0 22h100M0 48h100M0 74h100"/><circle cx="52" cy="52" r="33" fill="#f4eee4"/><circle cx="52" cy="52" r="23" fill="#fff"/><circle cx="52" cy="52" r="20" fill="#6b3f22"/><path fill="#e8c9a0" d="M52 65c-16-10-12-22-5-22 3 0 5 3 5 5 0-2 2-5 5-5 7 0 11 12-5 22z"/><path fill="none" stroke="#fff" stroke-width="6" d="M74 44c12-2 14 16 0 17"/>',
    "cat": '<path fill="#e7b3a0" d="M0 0h100v100H0z"/><path fill="#d4937f" d="M0 74h100v26H0z"/><path fill="#2c2733" d="M22 100c-4-26 2-42 10-48l-2-24 14 12q8-2 16 0l14-12-2 24c10 8 14 24 10 48z"/><ellipse cx="42" cy="58" rx="5" ry="6" fill="#f5c542"/><ellipse cx="64" cy="58" rx="5" ry="6" fill="#f5c542"/><path fill="#17141c" d="M41 53h2.200v10H41zM63 53h2.200v10H63z"/><path fill="#e88f8f" d="m50 67 3 3.500 3-3.500z"/>',
    "flower": sky("g-flower", "#1f6f63", "#0f4841") + '<path stroke="#7fc08a" stroke-width="3" fill="none" d="M50 60q-4 20 2 40"/><path fill="#5fa873" d="M51 84q14-14 26-8-10 12-26 8z"/>' + petals(8, 50, 42, 19, "#ffb9c9") + '<circle cx="50" cy="42" r="9" fill="#ffd257"/>',
    "road": sky("g-road", "#f28f6b", "#ffd9a0") + '<path fill="#7a4a63" d="M0 50 24 36l20 12 22-18 34 20v8H0z"/><path fill="#4b6b4a" d="M0 54h100v46H0z"/><path fill="#3a3743" d="M46 54h8l32 46H14z"/><path stroke="#ffe9b0" stroke-width="2.400" d="M50 58v5M50 69v8M50 85v12"/>',
    "lake": sky("g-lake", "#b7d8f2", "#fbe7d3") + '<path fill="#5d7f9e" d="m0 52 22-20 16 14 20-24 42 30z"/><path fill="#7aa7c4" d="M0 52h100v48H0z"/><path fill="#5b86a6" d="m0 52 22 16 16-10 20 18 42-24z" opacity=".7"/><path fill="#b5442f" d="M38 78h30l-6 9H44z"/><path fill="#fff" d="M52 50v26h16z"/>',
    "food": '<path fill="#33506b" d="M0 0h100v100H0z"/><circle cx="50" cy="50" r="38" fill="#f6f1e7"/><circle cx="50" cy="50" r="30" fill="#e8702a"/><path fill="#f6c453" d="M50 50 38 24a29 29 0 0 1 34 7z"/><circle cx="42" cy="58" r="8" fill="#fff"/><circle cx="42" cy="58" r="4" fill="#ffc531"/><circle cx="62" cy="62" r="5" fill="#4d8f4f"/><circle cx="66" cy="50" r="4" fill="#4d8f4f"/><circle cx="36" cy="42" r="4" fill="#b8321e"/>',
    "aurora": sky("g-aurora", "#071a2f", "#0f3c4c") + stars((10, 12), (34, 20), (70, 10), (90, 22), (56, 30)) + '<path fill="none" stroke="#6ff0b2" stroke-width="13" stroke-linecap="round" opacity=".55" d="M4 52q22-34 44-14t50-22"/><path fill="none" stroke="#9f8bff" stroke-width="8" stroke-linecap="round" opacity=".45" d="M10 34q24-20 44-6t42-18"/><path fill="#04101c" d="m0 80 16-14 14 10 20-20 18 18 14-10 18 16v20H0z"/>',
}


def symbols() -> str:
    return "".join(f'<symbol id="{name}" viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice">{art}</symbol>' for name, art in PHOTOS.items())
