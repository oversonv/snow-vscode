#!/usr/bin/env python3
import hashlib
import io
import json
import subprocess
import sys
import tarfile
from pathlib import Path


def read_manifest(package_file):
    with tarfile.open(package_file, "r:*") as tf:
        raw = tf.extractfile("package.toml").read().decode()
    fields = {}
    for line in raw.splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            fields[key.strip()] = value.strip().strip('"')
    def arr(key):
        raw_value = fields.get(key, "[]")
        inner = raw_value.strip("[]")
        return [item.strip().strip('"') for item in inner.split(",") if item.strip()]
    return {
        "name": fields.get("name", ""),
        "version": fields.get("version", ""),
        "architecture": fields.get("architecture", "all"),
        "license": fields.get("license", "unknown"),
        "dependencies": arr("dependencies"),
        "entrypoints": arr("entrypoints"),
        "maintainer_scripts": arr("maintainer_scripts"),
    }


def main():
    if len(sys.argv) < 2:
        print("usage: build-index.py <packages-dir> [--sign-key KEYID]", file=sys.stderr)
        return 2
    packages_dir = Path(sys.argv[1])
    sign_key = None
    if "--sign-key" in sys.argv:
        sign_key = sys.argv[sys.argv.index("--sign-key") + 1]
    entries = []
    for package_file in sorted(packages_dir.glob("*.spkg")):
        meta = read_manifest(package_file)
        digest = hashlib.sha256(package_file.read_bytes()).hexdigest()
        entries.append({
            **meta,
            "filename": f"packages/{package_file.name}",
            "sha256": digest,
            "size": package_file.stat().st_size,
        })
    entries.sort(key=lambda e: (e["name"], e["version"]))
    index = {"format": 2, "channel": "snowpkg", "generated_at": __import__("datetime").datetime.now(__import__("datetime").timezone.utc).isoformat(), "packages": entries}
    index_path = packages_dir.parent / "index.json"
    payload = (json.dumps(index, indent=2, sort_keys=True) + "\n").encode()
    index_path.write_bytes(payload)
    if sign_key:
        sig_path = packages_dir.parent / "index.json.sig"
        subprocess.run(
            ["gpg", "--batch", "--yes", "--pinentry-mode", "loopback", "--passphrase", "",
             "--detach-sign", "--armor", "-u", sign_key, "-o", str(sig_path), str(index_path)],
            check=True,
        )
        print(f"signed index: {sig_path}")
    print(f"index: {index_path} ({len(entries)} packages)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
