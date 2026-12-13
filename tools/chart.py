"""Render a standalone SVG. No browser, network or third-party packages required."""
import argparse
import csv
from datetime import datetime, timezone
from pathlib import Path

from board import ROOT, EXAMPLES, rate, read


def load(path):
    if path is None:
        rows = read(EXAMPLES / "history.json")
    else:
        with path.open(encoding="utf-8-sig", newline="") as stream:
            data = csv.reader(stream)
            if next(data, []) != ["checked_at", "pass_rate_percent", "status"]:
                raise ValueError("Expected Watchboard CSV header")
            rows = list(data)
    points = []
    for stamp, value, state in rows:
        dt = datetime.fromisoformat(stamp)
        if not dt.tzinfo:
            raise ValueError("Missing time zone")
        if state == "error" and value in (None, ""):
            value = None
        elif state == "ok":
            value = rate(float(value))
        else:
            raise ValueError("Invalid status/value pair")
        points.append((dt.timestamp(), value))
    if not any(v is not None for _, v in points):
        raise ValueError("No valid samples")
    return sorted(points, key=lambda p: p[0])


def svg(points, demo):
    start, end = points[0][0], points[-1][0]
    values = [v for _, v in points if v is not None]
    lo, hi = max(0, min(values)-2), min(100, max(values)+2)
    title = "Synthetic example" if demo else "Local history"
    out = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 960 340" role="img">',
           f'<title>{title} | Rate over time, UTC</title>',
           '<rect width="960" height="340" fill="#0e1825" rx="18"/>',
           '<g font-family="system-ui,sans-serif" font-size="14" fill="#a9bfd4">',
           f'<text x="34" y="42" font-size="20" fill="white">Watchboard   /   {title}</text>',
           f'<text x="926" y="42" text-anchor="end">{len(values)} valid   ·   {len(points)-len(values)} errors   ·   UTC</text>']
    for i in range(5):
        y = 80 + i*49
        label = hi - (hi-lo)*i/4
        out += [f'<path stroke="#28384b" d="M92 {y}H917"/>',
                f'<text x="78" y="{y+5}" text-anchor="end">{label:.1f}%</text>']
    for i in range(5):
        stamp = datetime.fromtimestamp(start+(end-start)*i/4, timezone.utc)
        x = 92 + 825*i/4
        anchor = "start" if i == 0 else "end" if i == 4 else "middle"
        out.append(f'<text x="{x}" y="313" text-anchor="{anchor}">{stamp:%m-%d %H:%M}</text>')
    segment = []

    def flush():
        if len(segment) == 1:
            x, y = segment[0].split(",")
            out.append(f'<circle cx="{x}" cy="{y}" r="3" fill="#56e3c1"/>')
        elif segment:
            out.append('<polyline stroke="#56e3c1" stroke-width="3" fill="none" points="'
                       + " ".join(segment) + '"/>')
        segment.clear()

    for ts, value in points:
        x = 92 + 825*(ts-start)/(end-start or 1)
        if value is None:
            flush()
            out.append(f'<path stroke="#ffb560" stroke-width="3" d="M{x:.2f} 80V276"/>')
        else:
            segment.append(f"{x:.2f},{80+196*(hi-value)/(hi-lo):.2f}")
    flush()
    return "\n".join(out + ["</g>", "</svg>", ""])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", nargs="?", type=Path)
    args = parser.parse_args()
    target = ROOT / "build" / ("history.svg" if args.csv else "demo.svg")
    target.parent.mkdir(exist_ok=True)
    target.write_text(svg(load(args.csv), args.csv is None), encoding="utf-8")
    print(target.name)
