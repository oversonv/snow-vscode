# IDENTITY

Search run in this session: `git grep -il -e 'com\.vscodroid' -e 'vscodroid'` over the whole repository (942 files matched `vscodroid`, 702 matched `com.vscodroid` at baseline). Classification below; CHANGE items were applied in stage 5.

| item | classification | reason / evidence |
| --- | --- | --- |
| applicationId `com.vscodroid` (android/app/build.gradle.kts:158) | CHANGE to `com.vscodroid.bionic` | runtime identity; data dir, provider namespace derive from it |
| app label `VSCodroid` in values/strings.xml:3 and all 13 locale strings.xml | CHANGE to `VSCodroid Bionic` | user-visible label; applied to every locale file |
| URL scheme `vscodroid://callback` (AndroidManifest.xml VIEW filter) | CHANGE to `vscodroidbionic://callback` | would otherwise collide with the original app's callback handler and hijack its sign-in return |
| Intent actions `com.vscodroid.action.STOP_SERVER/HOLD_FOR_SETUP/RELEASE_SETUP_HOLD` (service/NodeService.kt:1434,1453,1461) | CHANGE to `com.vscodroid.bionic.action.*` | exported-service action strings are the interceptable surface |
| Notification channel `vscodroid_server` (VSCodroidApp.kt:57) | CHANGE to `vscodroid_bionic_server` | channel id hygiene; displayed name may still read VSCodroid |
| WebView suffix `vscodroid` (VSCodroidApp.kt:16) | CHANGE to `vscodroid_bionic` | per-app storage namespacing (defense in depth, real dir is per-package) |
| SharedPreferences names `vscodroid`, `vscodroid_saf`, `vscodroid_setup` (MainActivity.kt:4076, ProcessManager.kt:2659, SafStorageManager.kt:1350) | KEEP | stored inside the app sandbox; different applicationId means a different sandbox, no cross-app collision is possible |
| Kotlin/Java package names `com.vscodroid.*` (664 files) | KEEP | compile-time names, not runtime strings; renaming 664 files buys no runtime isolation (applicationId governs identity) and would invalidate every test reference |
| Layout class references `<com.vscodroid.webview.EditorWebView>` (res/layout/activity_main.xml) | KEEP | follows the two rows above |
| ContentProvider/FileProvider authorities | KEEP (none exist) | no provider with an authority string was found in AndroidManifest.xml or Kotlin sources (`grep -rn FileProvider` empty) |
| Microsoft sign-in / loopback redirect | covered by the scheme CHANGE above | same VIEW filter intent |
| `com.termux.permission.RUN_COMMAND` + `<queries> com.termux` (old AndroidManifest.xml) | DELETE | Termux interop layer removed in stage 5; the app now is the Termux-model app |
| Shortcut IDs / toolchain shortcut icon | KEEP for now | shortcut under SplashActivity references the (rewritten, stage 6) toolchain screen; its ID namespace is per-launcher-app |
| VSCODROID_* environment variable names (VSCODROID_PORT, VSCODROID_PACKAGE in util/Environment.kt) | KEEP | process-local environment, not a cross-app surface; values now carry the new package name via context.packageName |
| Database names | KEEP (none found with vscodroid in name) | no explicit database name matched the search |
| Upstream author/MIT/NOTICE attribution | KEEP intact | LICENSE and NOTICE.md unchanged in substance; new Termux-derived components added in stage 7 |

Documentation/script mentions of the old package in README/CONTRIBUTING are rewritten in stage 7; the NOTICE attribution stays.
