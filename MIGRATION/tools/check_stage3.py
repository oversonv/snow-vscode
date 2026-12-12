import csv
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
LEDGER = REPO / "MIGRATION" / "LEDGER.csv"
ARCH_CURRENT = REPO / "MIGRATION" / "ARCH_CURRENT.md"
ARCH_TARGET = REPO / "MIGRATION" / "ARCH_TARGET.md"

VALID = {"KEEP", "REWRITE", "DELETE", "MOVE", "NEW-REPLACES"}


def section(text, heading):
    m = re.search(rf"^##\s+{re.escape(heading)}\s*$", text, re.M)
    if not m:
        return None
    rest = text[m.end():]
    m2 = re.search(r"^##\s+", rest, re.M)
    return rest[: m2.start()] if m2 else rest


def table_first_column(block):
    names = []
    for line in block.splitlines():
        line = line.strip()
        if not line.startswith("|"):
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if not cells or not cells[0]:
            continue
        if all(set(c) <= set("-: ") and c for c in cells):
            continue
        if cells[0].lower() in ("component", "name"):
            continue
        names.append(cells[0])
    return names


def main():
    problems = []
    with LEDGER.open(encoding="utf-8", newline="") as fh:
        rows = list(csv.DictReader(fh))
    undecided = [r["path"] for r in rows if r["decision"].strip() == "UNDECIDED"]
    bad = [
        (r["path"], r["decision"])
        for r in rows
        if r["decision"].strip() not in VALID
    ]
    print(f"ledger rows: {len(rows)}")
    print(f"UNDECIDED rows: {len(undecided)}")
    print(f"invalid decision rows: {len(bad)}")
    for p in undecided[:20]:
        print(f"  UNDECIDED {p}")
    for p, d in bad[:20]:
        print(f"  INVALID {p} -> {d}")
    if undecided or bad:
        problems.append("ledger decisions")

    if not ARCH_CURRENT.exists() or not ARCH_TARGET.exists():
        print("ARCH_CURRENT.md or ARCH_TARGET.md missing")
        return 1
    cur = ARCH_CURRENT.read_text(encoding="utf-8")
    tgt = ARCH_TARGET.read_text(encoding="utf-8")
    comp_block = section(cur, "Components")
    map_block = section(tgt, "Component map")
    if comp_block is None:
        print("ARCH_CURRENT.md has no '## Components' section")
        problems.append("components section")
        comp_names = []
    else:
        comp_names = table_first_column(comp_block)
    if map_block is None:
        print("ARCH_TARGET.md has no '## Component map' section")
        problems.append("component map section")
    mapped = set(table_first_column(map_block)) if map_block else set()
    missing = [c for c in comp_names if c not in mapped]
    print(f"ARCH_CURRENT components: {len(comp_names)}")
    print(f"ARCH_TARGET component map entries: {len(mapped)}")
    print(f"components missing from map: {len(missing)}")
    for c in missing[:30]:
        print(f"  MISSING {c}")
    if missing:
        problems.append("component map coverage")

    if problems:
        print("FAIL: " + ", ".join(problems))
        return 1
    print("PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
