import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
ARCH = REPO / "MIGRATION" / "ARCH_CURRENT.md"


def tracked():
    out = subprocess.run(
        ["git", "ls-files"], cwd=REPO, capture_output=True, text=True, check=True
    )
    return [line for line in out.stdout.splitlines() if line]


def main():
    if not ARCH.exists():
        print("MIGRATION/ARCH_CURRENT.md does not exist")
        return 1
    text = ARCH.read_text(encoding="utf-8")
    targets = [
        p
        for p in tracked()
        if p.startswith("scripts/") or (
            p.startswith("android/") and p.endswith((".kt", ".java"))
        )
    ]
    missing = [p for p in targets if p not in text]
    print(f"targets: {len(targets)}")
    print(f"mentioned in ARCH_CURRENT.md: {len(targets) - len(missing)}")
    print(f"missing: {len(missing)}")
    for p in missing[:60]:
        print(f"  MISSING {p}")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
