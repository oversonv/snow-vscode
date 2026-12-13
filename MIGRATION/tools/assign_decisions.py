import csv
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
LEDGER = REPO / "MIGRATION" / "LEDGER.csv"

DELETE_SCRIPT_PREFIXES = (
    "scripts/download-",
    "scripts/build-glibc-shim.sh",
    "scripts/build-exec-trampoline.sh",
    "scripts/build-termux-exec.sh",
    "scripts/build-claude-shim.sh",
    "scripts/build-selfexe-shim.sh",
    "scripts/build-move-noreplace.sh",
    "scripts/build-native-addons.sh",
    "scripts/package-toolchains.sh",
    "scripts/sign-toolchain-manifest.sh",
    "scripts/termux-repo-key.asc",
    "scripts/alpine-devel-616ae350.rsa.pub",
    "scripts/termux-exec.patch",
    "scripts/patch-default-shell.py",
    "scripts/patch-ssh-program.py",
    "scripts/patch-bash-system-rc.py",
    "scripts/patch-sysroot-paths.py",
    "scripts/patch-js-debug-env.py",
    "scripts/patch-language-detection.py",
    "scripts/patch-python-platform.py",
    "scripts/patch-venv-home.py",
    "scripts/build-cffi-wheel.py",
    "scripts/build-wheelhouse.py",
    "scripts/gen-glibc-forwarders.py",
    "scripts/test-exec-trampoline.py",
    "scripts/test-native-shims.py",
    "scripts/test-musl-loader.py",
    "scripts/test-selfexe-shim.py",
    "scripts/test-move-noreplace.py",
    "scripts/test-download-capture.js",
    "scripts/test-download-extensions.py",
    "scripts/test-patch-bash-system-rc.py",
    "scripts/test-patch-sysroot-paths.py",
    "scripts/check-wheelhouse-abi.py",
    "scripts/check-toolchain-claims.py",
    "scripts/deploy.sh",
)

KEEP_SHIM_SOURCES = {
    "scripts/seccomp-shim.c": "termux-build/packages/vscodroid-shims/seccomp-shim.c",
    "scripts/claude-launch.c": "termux-build/packages/vscodroid-shims/claude-launch.c",
    "scripts/selfexe-shim.c": "termux-build/packages/vscodroid-shims/selfexe-shim.c",
    "scripts/move-noreplace.c": "termux-build/packages/vscodroid-shims/move-noreplace.c",
    "scripts/cond-clockwait.c": "termux-build/packages/vscodroid-shims/cond-clockwait.c",
}


def decide(path, role):
    p = path.strip()
    if p in KEEP_SHIM_SOURCES:
        return "MOVE", KEEP_SHIM_SOURCES[p]
    if p in DELETE_SCRIPT_PREFIXES or p.startswith(DELETE_SCRIPT_PREFIXES):
        return "DELETE", ""
    if p.startswith("scripts/glibc-shim.c") or p.startswith("scripts/exec-trampoline.c"):
        return "DELETE", ""
    if p.startswith("scripts/exec-table-row"):
        return "DELETE", ""
    if p.startswith("android/toolchain_"):
        return "DELETE", ""
    if "/termux/" in p and p.endswith((".kt", ".java")) and "src/main" in p:
        return "DELETE", ""
    if p.endswith("ToolchainActivity.kt"):
        return "REWRITE", p
    if "/setup/Toolchain" in p:
        return "REWRITE", p
    if p.endswith("setup/ToolchainManager.kt"):
        return "REWRITE", p
    if p == "scripts/build-aab.sh":
        return "DELETE", ""
    if p in ("scripts/write-build-manifest.py", "scripts/build-docs-site.py"):
        return "KEEP", p
    if p.startswith(".github/workflows/release"):
        return "DELETE", ""
    if p.startswith(".github/workflows/r8"):
        return "DELETE", ""
    if p.startswith(".github/workflows/pages"):
        return "DELETE", ""
    if p.startswith(".github/workflows/device-e2e"):
        return "DELETE", ""
    if p.startswith(".github/workflows/build") or p.startswith(".github/workflows/codeoss"):
        return "REWRITE", p
    if p.startswith(".github/workflows/lint"):
        return "REWRITE", p
    if p.startswith(".github/workflows/patch-drift"):
        return "KEEP", p
    if p.startswith(".github/workflows/self-check"):
        return "DELETE", ""
    if p.startswith("MIGRATION/tools/"):
        return "KEEP", p
    if p.startswith("patches/"):
        return "KEEP", p
    if p.endswith("util/Environment.kt"):
        return "NEW-REPLACES", "android/app/src/main/kotlin/com/vscodroid/util/TermuxEnvironment.kt"
    if p.endswith("service/ProcessManager.kt") or p.endswith("service/NodeService.kt"):
        return "REWRITE", p
    if p.endswith("setup/FirstRunSetup.kt") or p.endswith("setup/FirstRunShellConfig.kt"):
        return "REWRITE", p
    if p.endswith("setup/LegacyShellBlocks.kt"):
        return "DELETE", ""
    if p in ("android/app/build.gradle.kts", "android/settings.gradle.kts"):
        return "REWRITE", p
    if p in ("README.md", "CONTRIBUTING.md", "CHANGELOG.md"):
        return "REWRITE", p
    if p in ("scripts/build-all.sh", "scripts/package-assets.sh", "scripts/build-vscode-oss.sh", "scripts/fetch-vscode-oss.sh"):
        return "REWRITE", p
    if p.startswith("scripts/check-") or p.startswith("scripts/verify-") or p.startswith("scripts/test-"):
        return "KEEP", p
    if "src/androidTest" in p and "/termux/" in p:
        return "DELETE", ""
    return "KEEP", p


def main():
    with LEDGER.open(encoding="utf-8", newline="") as fh:
        rows = list(csv.DictReader(fh))
    for row in rows:
        decision, new_location = decide(row["path"], row["role"])
        row["decision"] = decision
        row["new_location"] = new_location
    with LEDGER.open("w", encoding="utf-8", newline="") as fh:
        writer = csv.DictWriter(
            fh, fieldnames=["path", "role", "decision", "new_location", "status"]
        )
        writer.writeheader()
        writer.writerows(rows)
    counts = {}
    for row in rows:
        counts[row["decision"]] = counts.get(row["decision"], 0) + 1
    print("decisions:", counts)
    print("total:", len(rows))
    return 0


if __name__ == "__main__":
    sys.exit(main())
