# SOURCES

All repositories are shallow clones (depth 1) of the default branch, pinned by commit SHA.
Workspace root: /data/data/com.termux/files/home/migration

## Target repository

| item | value |
| --- | --- |
| path | /data/data/com.termux/files/home/migration/vscodroid |
| url | https://github.com/rmyndharis/VSCodroid.git |
| branch | main |
| commit | 57a87b907f0c5e17b8611c7335a42009356f1a8f |
| commit date | 2026-12-08 15:52:18 +0700 |
| commit subject | ci: record the device run with the patched bash (#795) |
| fork used for push/CI | https://github.com/oversonv/VSCodroid.git (remote name `fork`) |
| tracked files | 1166 |

## Reference repositories

| repository | path | branch | commit | commit date |
| --- | --- | --- | --- | --- |
| termux/termux-packages | /data/data/com.termux/files/home/migration/ref/termux-packages | master | e85c143e1d1ab8cb34012f9d3ef717461af00fee | 2026-12-10 04:45:27 +0800 |
| termux/termux-app | /data/data/com.termux/files/home/migration/ref/termux-app | master | 8629e632fcb95da272221be327db653fb24befe9 | 2026-09-26 10:11:43 +0500 |
| termux/termux-exec-package | /data/data/com.termux/files/home/migration/ref/termux-exec-package | master | 5c0c53a8c6c7e308e2f0bb4891c5b5221d887e0c | 2026-12-06 15:24:26 +0500 |

## Tool versions

| tool | version |
| --- | --- |
| git | 2.56.1 |
| gh | 2.106.1 (github.com, account oversonv, scopes: gist read:org repo workflow) |
| curl | present at /data/data/com.termux/files/usr/bin/curl |
| python | 3.14.10 (PyYAML 6.0.4 installed with `python -m pip install --user pyyaml`) |
| uv | 0.13.13 (aarch64-linux-android) |
| bash | GNU bash 5.3.20(1)-release (aarch64-unknown-linux-android) |
| go | go1.27.4 android/arm64 |
| clang / g++ / make | present at /data/data/com.termux/files/usr/bin |
| tar, gzip, xz, zstd, bzip2, sha256sum | present |
| dpkg, apt, pkg | present (this environment is itself a Termux prefix) |

## Environment capabilities

| capability | status |
| --- | --- |
| platform | Linux 4.19.157-perf+ aarch64, Android 13, device model V2205 |
| prefix | /data/data/com.termux/files/usr (Termux) |
| CPUs | 8 |
| RAM | 3658 MB total, 700 MB available at session start, 2047 MB swap |
| free disk on /data | 9.1 GB of 45 GB |
| docker | MISSING (bionic package builds must run in GitHub Actions) |
| java / Android SDK / gradle | MISSING locally (APK builds must run in GitHub Actions) |
| node / npm | MISSING locally |
| ruby, cmake, jq | MISSING locally |
| shellcheck | MISSING locally |
| actionlint | MISSING locally (installable with `go install github.com/rhysd/actionlint/cmd/actionlint@latest`) |
| network | outbound HTTPS works (git clone and gh API verified in this session) |
| gh auth | verified with `gh auth status` in this session |

## Environment verification commands run in this session

```
git --version                 -> git version 2.56.1
gh --version                  -> gh version 2.106.1
python --version              -> Python 3.14.10
uv --version                  -> uv 0.13.13 (aarch64-linux-android)
bash --version | head -1      -> GNU bash, version 5.3.20(1)-release
go version                    -> go version 1.27.4 android/arm64
gh auth status                -> Logged in to github.com account oversonv
docker --version              -> command not found
java -version                 -> command not found
```
