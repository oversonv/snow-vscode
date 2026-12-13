import re
import sys
from pathlib import Path

BUILDSH = re.compile(r"^TERMUX_PKG_DEPENDS=\s*\"([^\"]*)\"", re.M)


def dependencies(recipe: Path):
    out = []
    for match in BUILDSH.finditer(recipe.read_text(encoding="utf-8", errors="replace")):
        for item in match.group(1).split(","):
            name = item.strip().split("(")[0].strip().strip("'\"")
            if name and "$" not in name:
                out.append(name)
    return out


def subpackages(recipe_dir: Path):
    names = []
    for sub in sorted(recipe_dir.glob("*.subpackage.sh")):
        if not sub.name.endswith("-static.subpackage.sh"):
            names.append(sub.stem.removesuffix(".subpackage"))
    return names


def main():
    if len(sys.argv) < 3:
        print("usage: compute-closure.py <termux-packages-dir> <seed-list> [build-list-out]", file=sys.stderr)
        return 2
    root = Path(sys.argv[1]).resolve()
    seeds = [line.strip() for line in Path(sys.argv[2]).read_text().splitlines() if line.strip()]
    packages_root = root / "packages"

    def recipe_for(name):
        direct = packages_root / name
        if (direct / "build.sh").is_file():
            return direct
        for candidate in sorted(packages_root.iterdir()):
            if (candidate / "build.sh").is_file() and name in subpackages(candidate):
                return candidate
        return None

    seen = []
    parents = []
    queue = list(seeds)
    enqueued = set(queue)
    while queue:
        name = queue.pop(0)
        recipe_dir = recipe_for(name)
        if recipe_dir is None:
            print(f"ERROR: no recipe for package {name}", file=sys.stderr)
            return 1
        if name not in seen:
            seen.append(name)
        if recipe_dir.name not in parents:
            parents.append(recipe_dir.name)
        for dep in dependencies(recipe_dir / "build.sh"):
            if dep not in enqueued:
                enqueued.add(dep)
                queue.append(dep)
    print("\n".join(sorted(seen)))
    print(f"# closure size: {len(seen)}", file=sys.stderr)
    if len(sys.argv) > 3:
        Path(sys.argv[3]).write_text("\n".join(sorted(parents)) + "\n", encoding="utf-8")
        print(f"# build list (parent recipes): {len(parents)}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
