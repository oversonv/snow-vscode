import csv
import fnmatch
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
LEDGER = REPO / "MIGRATION" / "LEDGER.csv"


def repo_files():
    out = subprocess.run(
        ["git", "ls-files"], cwd=REPO, capture_output=True, text=True, check=True
    )
    return [
        line
        for line in out.stdout.splitlines()
        if line and not line.startswith("MIGRATION/")
    ]


def main():
    with LEDGER.open(encoding="utf-8", newline="") as fh:
        rows = list(csv.DictReader(fh))

    exact = set()
    globs = []
    for row in rows:
        path = row["path"].strip()
        if not path:
            continue
        if any(ch in path for ch in "*?["):
            globs.append(path)
        else:
            exact.add(path)

    files = repo_files()
    uncovered = [
        f
        for f in files
        if f not in exact
        and not any(fnmatch.fnmatch(f, g) for g in globs)
    ]
    stale = sorted(
        p for p in exact if subprocess.run(
            ["git", "ls-files", "--error-unmatch", p],
            cwd=REPO, capture_output=True,
        ).returncode != 0
    )

    print(f"ledger rows: {len(rows)}")
    print(f"repository files: {len(files)}")
    print(f"uncovered files: {len(uncovered)}")
    for f in uncovered[:40]:
        print(f"  UNCOVERED {f}")
    print(f"stale rows (not in git index): {len(stale)}")
    for p in stale[:40]:
        print(f"  STALE {p}")
    return 1 if uncovered or stale else 0


if __name__ == "__main__":
    sys.exit(main())
