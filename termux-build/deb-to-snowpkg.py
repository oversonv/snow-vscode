#!/usr/bin/env python3
import hashlib
import io
import json
import lzma
import re
import subprocess
import sys
import tempfile
import tarfile
from pathlib import Path


def parse_ar(data):
    if data[:8] != b"!<arch>\n":
        raise ValueError("not an ar archive")
    members = {}
    names_table = b""
    offset = 8
    while offset + 60 <= len(data):
        header = data[offset:offset + 60]
        name_field = header[:16].decode("ascii", "replace").strip()
        size = int(header[48:58].decode("ascii", "replace").strip() or "0")
        body = data[offset + 60:offset + 60 + size]
        if name_field == "//":
            names_table = body
        elif name_field.startswith("/") and name_field[1:].isdigit():
            start = int(name_field[1:])
            end = names_table.find(b"/\n", start)
            if end < 0:
                end = names_table.find(b"\n", start)
            name = names_table[start:end].decode("utf-8", "replace").strip()
            members[name] = body
        elif name_field.startswith("#1/"):
            name_len = int(name_field[3:])
            members[body[:name_len].decode("utf-8", "replace")] = body[name_len:]
        else:
            members[name_field.rstrip("/")] = body
        offset += 60 + size + (size % 2)
    return members


def decompress(name, data):
    if name.endswith(".gz"):
        import gzip
        return gzip.decompress(data)
    if name.endswith(".xz"):
        return lzma.decompress(data)
    if name.endswith(".zst"):
        raise ValueError("zstd members are not supported by this converter")
    return data


def parse_control(text):
    fields = {}
    current = None
    for line in text.splitlines():
        if line.startswith((" ", "\t")) and current:
            fields[current] += "\n" + line
        elif ":" in line:
            key, value = line.split(":", 1)
            current = key.strip().lower()
            fields[current] = value.strip()
    return fields


def strip_prefix(path):
    path = path.lstrip("./")
    marker = "files/usr/"
    idx = path.find(marker)
    if idx >= 0:
        return path[idx + len(marker):]
    if path.startswith("usr/"):
        return path[4:]
    return path


def main():
    if len(sys.argv) < 3 or len(sys.argv) > 5:
        print("usage: deb-to-snowpkg.py <input.deb> <output-dir> [--license <license>]", file=sys.stderr)
        return 2
    src = Path(sys.argv[1])
    out_dir = Path(sys.argv[2])
    license_override = None
    if "--license" in sys.argv:
        license_override = sys.argv[sys.argv.index("--license") + 1]
    LICENSE_MAP_HINT = True
    data = src.read_bytes()
    members = parse_ar(data)
    control_name = next(n for n in members if n.startswith("control.tar"))
    data_name = next(n for n in members if n.startswith("data.tar"))
    control_tar = decompress(control_name, members[control_name])
    scripts = {}
    control_text = ""
    with tarfile.open(fileobj=io.BytesIO(control_tar)) as tf:
        for member in tf.getmembers():
            base = Path(member.name).name
            if base in ("preinst", "postinst", "prerm", "postrm", "config", "triggers") and member.isfile():
                scripts[base] = tf.extractfile(member).read()
            elif base == "control" and member.isfile():
                control_text = tf.extractfile(member).read().decode("utf-8", "replace")
    fields = parse_control(control_text)
    license_value = license_override or fields.get("license", "unknown")
    if license_value.lower() in ("non-free", "proprietary", "unknown"):
        print(f"ERROR: refusing to convert {src.name}: license {license_value!r} is not a free redistribution license", file=sys.stderr)
        return 1
    data_tar = decompress(data_name, members[data_name])
    files = {}
    with tarfile.open(fileobj=io.BytesIO(data_tar)) as tf:
        for member in tf.getmembers():
            rel = strip_prefix(member.name)
            if not rel or rel == ".":
                continue
            if member.isdir():
                files[rel] = ("dir", member.mode, b"")
            elif member.issym():
                files[rel] = ("link", member.mode, member.linkname.encode())
            elif member.islnk():
                files[rel] = ("link", member.mode, member.linkname.encode())
            elif member.isfile():
                files[rel] = ("file", member.mode, tf.extractfile(member).read())
    deps_raw = fields.get("depends", "") + "," + fields.get("pre-depends", "")
    deps = sorted({re.split(r"[\s(]", part.strip())[0] for part in deps_raw.split(",") if part.strip()})
    entrypoints = sorted("payload/" + p for p in files if p.startswith("bin/") and files[p][0] == "file")
    arch_map = {"aarch64": "arm64", "x86_64": "amd64", "all": "all"}
    arch = arch_map.get(fields.get("architecture", "all"), fields.get("architecture", "all"))
    manifest_lines = [
        "[package]",
        f'name = "{fields.get("package", "unknown")}"',
        f'version = "{fields.get("version", "0")}"',
        f'platform = "android"',
        f'architecture = "{arch}"',
        f'license = "{license_value}"',
        "dependencies = [" + ", ".join(f'"{d}"' for d in deps) + "]",
        "entrypoints = [" + ", ".join(f'"{e}"' for e in entrypoints) + "]",
    ]
    if scripts:
        manifest_lines.append("maintainer_scripts = [" + ", ".join(f'"{s}"' for s in sorted(scripts)) + "]")
    manifest = ("\n".join(manifest_lines) + "\n").encode()
    checksum_lines = []
    for path in sorted(files):
        kind, mode, content = files[path]
        if kind == "dir":
            continue
        digest = hashlib.sha256(content).hexdigest()
        checksum_lines.append(f"{digest}  payload/{path}")
    checksums = ("\n".join(checksum_lines) + "\n").encode()
    out_dir.mkdir(parents=True, exist_ok=True)
    out_name = f'{fields.get("package", "unknown")}_{fields.get("version", "0")}_{fields.get("architecture", "all")}.spkg'
    out_path = out_dir / out_name
    tar_buffer = io.BytesIO()
    with tarfile.open(fileobj=tar_buffer, mode="w") as tf:
        for arcname, content, mode in [("format-version", b"SPKG/2\n", 0o644), ("package.toml", manifest, 0o644), ("checksums.sha256", checksums, 0o644)]:
            info = tarfile.TarInfo(arcname)
            info.size = len(content)
            info.mode = mode
            info.mtime = 0
            info.uid = 0
            info.gid = 0
            info.uname = ""
            info.gname = ""
            tf.addfile(info, io.BytesIO(content))
        for name in sorted(scripts):
            content = scripts[name]
            info = tarfile.TarInfo(f"maintainer/{name}")
            info.size = len(content)
            info.mode = 0o755
            info.mtime = 0
            info.uid = 0
            info.gid = 0
            info.uname = ""
            info.gname = ""
            tf.addfile(info, io.BytesIO(content))
        for path in sorted(files):
            kind, mode, content = files[path]
            info = tarfile.TarInfo(f"payload/{path}")
            info.mode = mode if mode else (0o755 if kind == "dir" else 0o644)
            info.mtime = 0
            info.uid = 0
            info.gid = 0
            info.uname = ""
            info.gname = ""
            if kind == "dir":
                info.type = tarfile.DIRTYPE
                tf.addfile(info)
            elif kind == "link":
                info.type = tarfile.SYMTYPE
                info.linkname = content.decode()
                tf.addfile(info)
            else:
                info.size = len(content)
                tf.addfile(info, io.BytesIO(content))
    with tempfile.NamedTemporaryFile(suffix=".tar", delete=False) as tmp:
        tmp.write(tar_buffer.getvalue())
        tmp_path = tmp.name
    try:
        subprocess.run(["zstd", "-19", "--single-thread", "-q", "-f", tmp_path, "-o", str(out_path)], check=True)
    finally:
        Path(tmp_path).unlink(missing_ok=True)
    print(out_path)
    return 0


if __name__ == "__main__":
    sys.exit(main())
