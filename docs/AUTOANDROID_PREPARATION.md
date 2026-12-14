# AutoAndroid Next — independent development baseline

This is an experimental Android automation project derived from [NexFlow](https://github.com/ADSFAaron/NexFlow), distributed under Apache-2.0. Original copyright, LICENSE and NOTICE are retained. The previous GKD-based [AutoAndroid](https://github.com/ChrisTorng/AutoAndroid) is preserved unchanged.

## Goals

- Local-first structured UI snapshots and manual operation recordings; optional explicit local diagnostic export.
- Independent screen-condition rules and stateful cross-app workflows; intermediate steps must never start a workflow.
- Preserve the existing interpreter, recorder, locator, OCR, permissions, diagnostics, cancellation and test fixtures.
- No public snapshot or flow publication; no automatic external upload. Explicit user-selected export remains available.
- Preserve useful functionality pending review rather than delete unrelated platform code.

## Preparation status

This branch hides public flow store and submission entry points and unregisters their normal navigation routes. Store implementation, dependencies and tests remain until a build-tested removal is possible. The debug recorder no longer logs raw accessibility text/events. The app label, project name, application ID and About links are changed for separate installation; internal namespaces and file-format compatibility remain unchanged.

Not yet verified: Android build, package-ID-sensitive tests, full network call inventory, all translations, public-store removal, AI opt-in, recording of System UI, continuous foreground selector triggers, independent documentation site and release signing. Do not distribute a release from this branch before completing these checks.

Reference: upstream technical documentation is preserved under docs/; its historical test claims describe upstream, not independently verified results for this fork.
