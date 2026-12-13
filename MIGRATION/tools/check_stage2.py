import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]


def table_rows(path):
    rows = 0
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line.startswith("|"):
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if not cells:
            continue
        if all(set(c) <= set("-: ") and c for c in cells):
            continue
        if cells[0].lower() in ("workaround", "workarounds"):
            continue
        if cells[0].lower() in ("id", "#"):
            continue
        rows += 1
    return rows


def main():
    work = REPO / "MIGRATION" / "WORKAROUNDS.md"
    gap = REPO / "MIGRATION" / "GAP.md"
    for p in (work, gap):
        if not p.exists():
            print(f"{p.relative_to(REPO)} does not exist")
            return 1
    w = table_rows(work)
    g = table_rows(gap)
    print(f"WORKAROUNDS.md table rows: {w}")
    print(f"GAP.md table rows: {g}")
    print(f"match: {w == g}")
    return 0 if w == g and w > 0 else 1


if __name__ == "__main__":
    sys.exit(main())
