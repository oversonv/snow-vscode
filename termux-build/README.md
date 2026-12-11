# termux-build

Builds the bionic aarch64 userland for prefix `/data/data/com.vscodroid.bionic/files/usr`
(see `prefix.env`), from the pinned termux-packages checkout named in MIGRATION/SOURCES.md.
Changes to Termux sources exist only as patches in `patches/`, applied by `apply-patches.sh`.

## Commands

- Dependency closure: `python3 termux-build/compute-closure.py <termux-packages-dir> termux-build/packages-seed.txt`
  Output is the sorted closure in `packages.txt` (97 packages at the pinned commit).
- Build the closure (Docker): `bash termux-build/build-packages.sh`
- Build one extra package into the repo: `bash termux-build/add-package.sh <package>`
- Generate the bootstrap zip: `bash termux-build/generate-bootstrap.sh`
- Build and sign the apt repository: `bash termux-build/build-repo.sh`

Node version: VS Code 1.141.2 pins remote/.npmrc target major 24
(scripts/build-native-addons.sh NODE_VERSION=24.18.0), so the seed uses
`nodejs-lts` (24.x at the pinned termux-packages commit), not `nodejs` (26.x).

Static repository layout produced by build-repo.sh:
`dists/vscodroid/Release`, `InRelease`, `Release.gpg`,
`dists/vscodroid/main/binary-aarch64/Packages(.gz)`, `pool/main/*.deb`.
Publish that tree to any static host; the bootstrap sources.list points at it.
