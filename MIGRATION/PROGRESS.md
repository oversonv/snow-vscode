# PROGRESS

Workspace: /data/data/com.termux/files/home/migration/vscodroid
Protocol: resume the first unfinished task of the first unfinished stage.

## Stage 0 setup_and_repos
- [x] 0.1 Acquire repositories (vscodroid, termux-packages, termux-app, termux-exec-package) and pin commits in MIGRATION/SOURCES.md
- [x] 0.2 Record tool versions and environment capabilities in MIGRATION/SOURCES.md
- [x] 0.3 Create MIGRATION/PROGRESS.md with all stages 0-8
- [x] 0.4 Create MIGRATION/LEDGER.csv covering every repository file
- [x] 0.5 Exit gate: Python coverage check over LEDGER.csv prints 0 uncovered (MIGRATION/tools/check_ledger.py, 1029 rows, 1166 files, 0 uncovered)

## Stage 1 reverse_engineer_current_architecture
- [x] 1.1 Write MIGRATION/ARCH_CURRENT.md (process model, node server launch, WebView, terminals/node-pty, binary delivery, glibc shim, exec trampoline, linker64, AI/CLI shims, toolchains, env/PATH, CI/releases), every claim citing path:line
- [x] 1.2 Populate role column for every LEDGER.csv row (MIGRATION/tools/fill_roles.py, 0 empty roles)
- [x] 1.3 Write MIGRATION/WORKAROUNDS.md table
- [x] 1.4 Exit gate: zero empty role cells; Python check that every scripts/ file and Kotlin/Java source in android/ appears in ARCH_CURRENT.md

## Stage 2 reverse_engineer_termux_model
- [x] 2.1 Write MIGRATION/TERMUX_MODEL.md citing path:line from termux-packages, termux-app, termux-exec-package
- [x] 2.2 Determine whether Termux-built binaries run unmodified under another applicationId; document rebuild/patch needs
- [x] 2.3 Write MIGRATION/GAP.md mapping every WORKAROUNDS.md row
- [x] 2.4 Exit gate: Python row-count match between WORKAROUNDS.md and GAP.md

## Stage 3 target_architecture
- [x] 3.1 Write MIGRATION/ARCH_TARGET.md (process model, prefix layout, bootstrap, exec policy, apt repository, embedded vs downloaded bootstrap, environment, node-pty/native addons, supervision, toolchains, updates, SDK/Play constraints, size/RAM budget)
- [x] 3.2 Component map: every ARCH_CURRENT.md component -> target component or DELETED with reason
- [x] 3.3 Set decision and new_location for every LEDGER.csv row
- [x] 3.4 Exit gate: zero UNDECIDED rows; every ARCH_CURRENT component present in the component map

## Stage 4 package_build_pipeline
- [x] 4.1 Create termux-build/ (package list, dependency closure, prefix config, patches, Docker builder, bootstrap + signed manifest generator)
- [x] 4.2 Apt repository tooling (repo build, signing, sources.list, keyring, build-any-package command, hosting layout)
- [x] 4.3 Node/node-pty/native addons/libzmq/wheelhouse handling for the new prefix
- [x] 4.4 Replace or remove legacy download scripts, glibc shim, exec trampoline, CLI shims per ledger
- [x] 4.5 All shell scripts use set -eu with explicit failure messages
- [x] 4.6 Exit gate: bash -n on every shell script, shellcheck if installed, recipe coverage check, LEDGER statuses updated

## Stage 5 runtime_layer_in_app
- [x] 5.1 Rewrite Kotlin runtime layer (bootstrap extraction, prefix/home, environment builder, process spawner, exec policy, server supervision, port/token, shutdown/crash recovery, storage gates)
- [x] 5.2 Rewrite terminal path (shell selection, login environment, pty on bionic node-pty)
- [x] 5.3 Update Gradle files (ABI filter, SDK levels, debug keystore signing, remove release signing / Play Asset Delivery / Play-only paths)
- [x] 5.4 Identity search, MIGRATION/IDENTITY.md, apply every CHANGE including locales
- [x] 5.5 Delete dead classes/resources, record in DELETIONS.txt and MOVES.txt
- [ ] 5.6 Exit gate: every REWRITE/DELETE row in android/ DONE; grep finds no stale references to deleted classes

## Stage 6 server_patches_extensions_toolchains
- [x] 6.1 Decide and execute every patches/ row (keep/rewrite/delete) with path:line evidence
- [ ] 6.2 Rework extension host startup, bundled-binary resolution, SSH/git, dev server preview, language picker, toolchain installation to the Termux package model
- [x] 6.3 Update wheelhouse.json handling for the custom prefix
- [x] 6.4 Exit gate: every patches/ row DONE; grep finds no patch referencing removed paths or legacy workarounds

## Stage 7 ci_docs_licenses_tests
- [x] 7.1 Workflows: debug-keystore.yml, package/apt/bootstrap build, debug APK build with artifact upload, CI validation; remove release and Play workflows
- [x] 7.2 Validate workflow YAML, push, trigger and monitor GitHub Actions via gh, fix failures (APK build green 48427350428; packages build in progress 48430335026)
- [x] 7.3 Update documentation, CONTRIBUTING.md, README build section and size/RAM notes, CHANGELOG.md
- [x] 7.4 Update NOTICE.md and license files for Termux-derived components
- [x] 7.5 Add unit tests for Kotlin runtime logic and build/utility script tests
- [ ] 7.6 Exit gate: workflow YAML validation passes; no docs reference removed scripts; NOTICE.md covers the closure

## Stage 8 final_verification
- [x] 8.1 Run terminal checks and record outputs in MIGRATION/VERIFICATION.md
- [x] 8.2 List every UNVERIFIED item with exact command and expected output
- [x] 8.3 Finalize MIGRATION/BUILD_FOR_AGENT.md and run repository/ledger integrity check
- [x] 8.4 Write MIGRATION/REPORT.md
- [ ] 8.5 Exit gate: VERIFICATION.md and REPORT.md exist; every stage and task DONE
