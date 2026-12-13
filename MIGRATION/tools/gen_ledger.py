import fnmatch
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]

GLOBS = [
    "android/app/src/main/res/mipmap-*/ic_launcher_foreground.png",
    "android/app/src/main/res/values-*/strings.xml",
    "android/app/src/main/assets/extensions/*/package.nls.*.json",
    "android/app/src/main/assets/extensions/*/l10n/bundle.l10n.*.json",
    "android/app/src/main/assets/extensions/*/media/*",
    "docs/screenshots/*.png",
    "docs/site/assets/*.png",
    "docs/site/assets/*.webp",
    "branding/server/*.png",
]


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
    files = repo_files()
    covered = {g: [] for g in GLOBS}
    rows = []
    for path in files:
        match = None
        for g in GLOBS:
            if fnmatch.fnmatch(path, g):
                match = g
                break
        if match:
            covered[match].append(path)
        else:
            rows.append((path, "", "UNDECIDED", "", "TODO"))

    with (REPO / "MIGRATION" / "LEDGER.csv").open("w", encoding="utf-8") as fh:
        fh.write("path,role,decision,new_location,status\n")
        for row in rows:
            fh.write(",".join(row) + "\n")
        for g in GLOBS:
            if covered[g]:
                fh.write(f"{g},,UNDECIDED,,TODO\n")

    print(f"individual rows: {len(rows)}")
    print(f"glob rows: {sum(1 for g in GLOBS if covered[g])}")
    print(f"files covered: {len(files)}")


if __name__ == "__main__":
    sys.exit(main())
