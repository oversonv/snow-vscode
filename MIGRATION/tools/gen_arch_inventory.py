import re
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
OUT = REPO / "MIGRATION" / "parts" / "arch_inventory.md"

DECL = re.compile(
    r"^\s*(?:@\w+\s+)*(?:public\s+|internal\s+|private\s+)?(?:abstract\s+|final\s+|open\s+)?"
    r"(class|interface|object|enum class|fun|val|var)\s+([A-Za-z0-9_]+)"
)


def tracked():
    out = subprocess.run(
        ["git", "ls-files"], cwd=REPO, capture_output=True, text=True, check=True
    )
    return [line for line in out.stdout.splitlines() if line]


def describe(path):
    text = (REPO / path).read_text(encoding="utf-8", errors="replace")
    names = []
    for line in text.splitlines():
        m = DECL.match(line)
        if m:
            kind, name = m.groups()
            if name in ("main", "invoke", "run", "get", "set"):
                continue
            label = {"class": "class", "interface": "interface", "object": "object",
                     "enum class": "enum class", "fun": "fun", "val": "val", "var": "var"}[kind]
            names.append(f"{label} {name}")
        if len(names) >= 4:
            break
    if not names:
        return "no top-level declaration matched"
    return "; ".join(names)


def main():
    files = [
        p
        for p in tracked()
        if p.startswith("scripts/") or (
            p.startswith("android/") and p.endswith((".kt", ".java"))
        )
    ]
    lines = ["## Appendix: file inventory", ""]
    lines.append(
        "Every file under scripts/ and every Kotlin/Java source under android/, "
        "with the top-level declarations found in the file."
    )
    lines.append("")
    current = None
    for path in files:
        group = path.rsplit("/", 1)[0]
        if group != current:
            current = group
            lines.append(f"### {current}")
            lines.append("")
        lines.append(f"- `{path}`: {describe(path)}")
        lines.append("")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"inventory entries: {len(files)}")
    print(f"written: {OUT.relative_to(REPO)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
