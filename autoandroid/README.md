# AutoAndroid — downstream customization

**Status: experimental, not approved for installation.** The upstream main branch remains untouched. The autoandroid branch is the downstream integration branch; do not release an APK until the checklist passes.

## Upstream sync
Keep upstream module names and Kotlin packages intact where practical. Keep GPL-3.0 license, history and attribution. Use small focused patches, prefer independent AutoAndroid policy/adapter modules and Gradle resource overlays where possible. Do not copy entire upstream classes just to alter one setting. Sync main from gkd-kit/gkd, merge main into autoandroid on a review branch, run build and security regression tests, then merge. Never auto-publish upstream builds or reuse upstream signing keys.

## Current first-pass restrictions
- Separate application ID: tw.idv.christorng.autoandroid.
- English Android UI policy and English launcher label; remaining language picker and Compose localization assets need cleanup.
- Independent persisted rule envelope (AutoAndroid.RuleSet v1) and required backup archive marker (AutoAndroid.Backup/1); reject standard upstream persisted rule files and unmarked archives. Remote subscription add/update and non-local subscription activation are blocked at repository boundaries. The upstream selector parser is preserved for local editing; pasted individual rule snippets are not yet isolated.
- Remove INTERNET permission in merged Android manifest; deny Android automatic backup; make external backup and URI entry activities private.
- Disable declared screenshot, debug HTTP and external snapshot services and their tiles. Internal call sites and menus still need cleanup and testing.
- Make status, debug and exposed snapshot services non-exported. Do not expose new external automation APIs.

## Recovery strategy (2026-12-12)

The `1cdd03e` device build produced repeated `SecurityException: Permission denied (missing INTERNET permission?)` on Android 16. The exact failing call is not confirmed without the complete stack trace. Do not restore INTERNET merely to suppress it. `NetworkState.android.kt` incorrectly reported network availability and `AppMeta.updateEnabled` still enabled upstream updates. Fix these first, but do not treat them as the complete crash fix.

Rebase the development strategy on an offline, standard-accessibility-only baseline. Keep `main` as the upstream mirror and use `autoandroid` for reviewed downstream patches. Preserve the selector, matching engine, local rule editor and action log; prefer one downstream capability policy and narrow adapters instead of a parallel copy of the app or scattered manifest-only disabling. Preserve the application ID, signing certificate and existing local format. Keep the standard Android user consent flow, without privileged permission grants or bypasses.

The upstream Priv Kit dependency declares INTERNET and includes privileged startup paths; `App.initializeRuntimeComponents()` still initializes privilege and prepares a manual shell script. Audit all startup, lifecycle, provider, service, UI, native and transitive paths before removing or replacing the library. Removing its handshake provider alone also removes initialization of its context, so dependent paths must be adapted together. Disable snapshot capture, external automation and remote imports at capability boundaries, not just their UI. Use truthful, independent accessibility-service identifiers and retain license/attribution.

Release gates: build and verify signed APK manifest; test fresh launch, consent, repeated launch after force-stop, offline local rule editing/matching, service enable/disable, upgrade, and denied unsupported actions on Android 16; inspect logcat for fatal errors and permission violations. Keep this recovery branch experimental and do not distribute as a fixed APK until these pass.

## Before release
- Replace upstream branding, icons, URI schemes and any hard-coded component identifiers with independent identifiers; preserve legal attribution. Audit standard accessibility service identity and settings without attempting to hide the service from Android or security tools.
- Remove unsupported snapshot, remote subscription, upload, external start, privileged shell/root and Shizuku paths at the capability boundary as well as UI. Verify internal screenshot callbacks cannot run and no external callers can trigger actions. Keep transient accessibility tree inspection for local rule authoring, without persistent snapshots.
- Verify rule and backup schema isolation at every ingress, including local editor snippets, desktop paths, restore data, and settings; update affected integration tests and UI. Only user-authored, local, explicitly enabled rules; scope rules to selected apps and require explicit user consent.
- Remove or gate upstream update/documentation/feedback links and all remote app and rule loaders, and audit library manifests and native code. Remove privileged permissions and unneeded dependencies after call-site audit.
- Provide independent signing (owner-maintained keys, not committed); verify APK manifest, signing, no network, no exported control interface, local-rule operation, English UI and upgrade isolation. Test on Android 16 with accessibility permissions visibly granted by the owner.
- Audit and disable upstream release/publish workflows for downstream releases. Add dedicated build-only workflow, then owner-signed APK release after tests.

The initial experimental APK was built successfully; device testing is still pending. Android manifest restrictions are defense in depth, not proof all unwanted code is unreachable.

## Build

The dedicated AutoAndroid APK workflow runs on pushes to this branch. Artifacts are experimental until the release checklist passes.

## Permanent private signing

Run `scripts/Initialize-Signing.ps1` once in Windows PowerShell 5.1 with GitHub CLI installed and authenticated. Adapted from My-Note-App with an independent key at `%LOCALAPPDATA%\AutoAndroidSigning\autoandroid.p12`. Back up the encrypted key and password separately. The script uploads the encrypted PKCS12 and password to Actions Secrets, pins the public certificate SHA-256 in an Actions Variable, and dispatches the build. Builds refuse missing or mismatched keys. Do not reuse MyNote's key. The first permanent-signed APK requires a one-time uninstall of the earlier ephemeral-signed APK; export needed data first. Never commit signing keys or passwords.
