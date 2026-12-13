import csv
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
LEDGER = REPO / "MIGRATION" / "LEDGER.csv"

SCRIPT_KINDS = [
    ("download-", "script-download"),
    ("build-", "script-build"),
    ("check-", "script-check"),
    ("test-", "script-test"),
    ("patch-", "script-patch"),
    ("verify-", "script-verify"),
    ("package-", "script-package"),
    ("gen-", "script-generator"),
    ("generate-", "script-generator"),
]

KOTLIN_PACKAGES = {
    "MainActivity.kt": "kotlin-activity",
    "MainActivityDialogs.kt": "kotlin-activity",
    "MainActivityHelpers.kt": "kotlin-activity",
    "MainActivityPageScripts.kt": "kotlin-activity",
    "MainActivitySafCoordinator.kt": "kotlin-activity",
    "MainActivityTrustedFolders.kt": "kotlin-activity",
    "MainActivityWorkspaceTrust.kt": "kotlin-activity",
    "SplashActivity.kt": "kotlin-activity",
    "TermuxCommandActivity.kt": "kotlin-activity",
    "ToolchainActivity.kt": "kotlin-activity",
    "VSCodroidApp.kt": "kotlin-application",
}


def script_role(name):
    for prefix, role in SCRIPT_KINDS:
        if name.startswith(prefix):
            return role
    if name.endswith(".sh"):
        return "script-shell"
    if name.endswith(".py"):
        return "script-python"
    if name.endswith(".js"):
        return "script-javascript"
    if name.endswith(".c") or name.endswith(".h"):
        return "native-shim-source"
    if name.endswith((".asc", ".rsa.pub")):
        return "repo-signing-key"
    if name.endswith(".patch"):
        return "external-patch"
    return "script-tool"


def kotlin_role(path):
    parts = path.split("/")
    name = parts[-1]
    if name in KOTLIN_PACKAGES:
        return KOTLIN_PACKAGES[name]
    pkg = parts[-2] if len(parts) >= 2 else ""
    return {
        "bridge": "kotlin-bridge",
        "keyboard": "kotlin-keyboard",
        "service": "kotlin-service",
        "setup": "kotlin-setup",
        "storage": "kotlin-storage",
        "termux": "kotlin-termux",
        "util": "kotlin-util",
        "webview": "kotlin-webview",
    }.get(pkg, "kotlin-class")


def assign(path):
    p = path
    if p.startswith("MIGRATION/"):
        return "migration-artifact"
    if p.startswith(".github/workflows/"):
        return "ci-workflow"
    if p.startswith(".github/"):
        return "github-meta"
    if p.startswith("scripts/lib/"):
        return "script-library"
    if p.startswith("scripts/fixtures/"):
        return "test-fixture"
    if p.startswith("scripts/"):
        return script_role(Path(p).name)
    if p.startswith("patches/"):
        return "patch-metadata" if p.endswith("fingerprints.txt") else "vscode-patch"
    if p.startswith("docker/"):
        return "docker-build"
    if p.startswith("android/toolchain_"):
        return "gradle-toolchain-module"
    if p.startswith("android/app/src/main/kotlin/"):
        return kotlin_role(p)
    if p.startswith("android/app/src/test/"):
        if p.endswith(".kt") or p.endswith(".java"):
            return "test-unit"
        return "test-resource"
    if p.startswith("android/app/src/androidTest/"):
        if p.endswith(".kt") or p.endswith(".java"):
            return "test-instrumented"
        return "test-resource"
    if p.startswith("android/app/src/main/res/"):
        if "/layout/" in p:
            return "android-layout"
        if "/mipmap" in p:
            return "android-icon"
        if "/drawable/" in p:
            return "android-drawable"
        if "/color/" in p:
            return "android-color"
        if "/xml/" in p:
            return "android-xml-config"
        if re.search(r"/values-[^/]+/", p):
            return "android-locale-strings" if p.endswith("strings.xml") else "android-qualifier-values"
        if "/values/" in p:
            return "android-values"
        return "android-resource"
    if p.startswith("android/app/src/main/assets/"):
        if "/l10n/" in p or "package.nls" in p or "/media/" in p:
            return "bundled-extension-locale"
        if "/extensions/" in p:
            if p.endswith("package.json"):
                return "bundled-extension-manifest"
            return "bundled-extension-code"
        return "android-asset"
    if p.startswith("android/"):
        if p.endswith((".kts", ".properties", ".pro", ".toml")) or p.endswith(
            ("lint-baseline.xml", "verification-metadata.xml")
        ):
            return "gradle-build"
        if p.endswith(".jar"):
            return "gradle-wrapper"
        if p in ("android/gradlew", "android/gradlew.bat"):
            return "gradle-wrapper"
        if p.endswith("AndroidManifest.xml"):
            return "android-manifest"
        return "android-build-file"
    if p.startswith("docs/screenshots/"):
        return "docs-screenshot"
    if p.startswith("docs/site/assets/") and (p.endswith(".png") or p.endswith(".webp")):
        return "docs-image"
    if p.startswith("docs/site/"):
        return "docs-site"
    if p.startswith("docs/logo/"):
        return "docs-image"
    if p.startswith("docs/"):
        return "docs"
    if p.startswith("branding/"):
        if p.endswith(".png") or p.endswith(".ico") or p.endswith(".svg"):
            return "branding-image"
        return "branding-config"
    if p.startswith("licenses/"):
        return "license-text"
    if p.startswith("locales/") or p.startswith("locale/"):
        return "locale-resource"
    if p in ("README.md", "CHANGELOG.md", "CONTRIBUTING.md", "CODE_OF_CONDUCT.md", "SECURITY.md", "MILESTONES.md", "NOTICE.md"):
        return "documentation"
    if p == "LICENSE":
        return "license-text"
    if p in ("VSCODE_VERSION", "VSCODE_COMMIT", "VSCODE_LOC_COMMIT", "SERVER_SHA256"):
        return "version-pin"
    if p == "DEVICE_RUN_RECORD":
        return "ci-record"
    if p in ("wheelhouse.json", "requirements-dev.txt", ".gitignore"):
        return "build-config"
    return "repo-root-file"


def main():
    with LEDGER.open(encoding="utf-8", newline="") as fh:
        rows = list(csv.DictReader(fh))
    filled = 0
    empty = 0
    for row in rows:
        row["role"] = assign(row["path"].strip())
        if not row["role"].strip():
            empty += 1
        else:
            filled += 1
    with LEDGER.open("w", encoding="utf-8", newline="") as fh:
        writer = csv.DictWriter(fh, fieldnames=["path", "role", "decision", "new_location", "status"])
        writer.writeheader()
        writer.writerows(rows)
    print(f"roles filled: {filled}")
    print(f"roles still empty: {empty}")
    return 1 if empty else 0


if __name__ == "__main__":
    sys.exit(main())
