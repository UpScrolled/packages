# Maintaining the UpScrolled Flutter packages fork

Start here before changing or updating our video player packages. Keep this guide
in the fork so a standalone checkout carries its maintenance context.

## Where the knowledge lives

| File | Purpose |
|---|---|
| [Android fork notes](packages/video_player/video_player_android/FORK_NOTES.md) | Current baseline, why each patch exists, source/test map, channel contracts, limits and previous failures |
| [Android changelog](packages/video_player/video_player_android/CHANGELOG.md) | Package-level behavior changes by version |
| [Android package README](packages/video_player/video_player_android/README.md) | Consumer setup and Mux requirements |
| [Apple package README](packages/video_player/video_player_avfoundation/README.md) | Existing AVPlayer/Mux integration and platform scope |
| [Apple changelog](packages/video_player/video_player_avfoundation/CHANGELOG.md) | Apple package behavior changes by version |

The Android notes are the detailed record for the Media3 work. Do not infer that
Android test results validate the Apple implementation. App scheduling and RAM
admission live in the consuming app, not in this plugin. Private device captures,
credentials and signed URLs do not belong in this repository.

## What every customization record must explain

For each changed behavior, keep a stable ID in the package's customization map
and a walkthrough that answers all of these questions:

1. **What changed?** Before/after behavior and the affected platforms/API surface.
2. **Why?** The observed problem or concrete requirement, plus the design tradeoff.
   Separate a measured failure from a defensive improvement or tuning assumption.
3. **How?** Entry points, source/player ownership, event order, compatibility and
   fallback paths, numeric defaults, and teardown/failure handling.
4. **Where?** Implementation files and the regression tests that protect it.
5. **What proves it?** Dated checks, exact versions, device/build coverage and any
   limits of the evidence. Do not carry old benchmark claims onto a new revision.
6. **What must survive an update?** Non-negotiable behavior, known failure modes,
   remaining gaps and the conditions under which the patch can be removed.

The Android fork notes now include an end-to-end implementation walkthrough,
source/player ownership, buffer tuning rationale, channel/diagnostic semantics,
and a dated snapshot of the consuming app's RAM policy. Keep app-owned behavior
clearly separate from the native implementation. Update both the map and the
walkthrough when a customization changes; a version-only changelog entry is not
a replacement for the rationale.

## Recorded baseline

The inspected checkout baseline is `330115e09448bcb6fb6cbeadc98a4a52fff65dd9`,
with Android package 2.12.2 before the local modifications. Our Android working
version is 2.13.0, using Media3 1.9.2. The current custom changes are uncommitted;
there is no immutable release revision for them yet. A package version number
alone does not identify the fork's source.

Keep these identities separate in every update record:

- Old and new upstream commit SHA.
- Fork commit SHA chosen for the consuming app, recorded after the human commits.
- Package versions, aligned Media3 modules, Mux adapters and tested toolchains.
- Exact consuming-app revision/build and which local or Git overrides were used.

## Updating the fork

1. Read the affected package's fork notes and changelog. Inspect local changes
   before touching the checkout; preserve unrelated work. Humans own commits,
   integration of upstream history, tags and pushes. Agents must not perform them.
2. Choose an explicit upstream commit, not a moving branch. Inspect its changes
   against the recorded baseline, especially player construction, source factories,
   initialization events, surface lifecycle, track selectors and Pigeon messages.
   Use a separate review checkout when needed. Do not run an automatic merge over
   uncommitted customizations.
3. Compare every row of the Android customization map with the candidate upstream
   code. Record each patch as retained, adapted, replaced upstream or removed.
   If upstream fixes the same problem, verify the behavior with our regression
   before removing the patch. A clean textual merge is not correctness evidence.
4. Check all Media3 module versions together and the matching Mux adapter's
   requirements. Review shared-builder overrides and load-control behavior against
   the selected Media3 source. Do not copy examples for a different version.
5. Resolve the consuming app and each test/example root to the intended local
   packages. App overrides do not automatically apply to separate test roots.
   If Pigeon changes, regenerate both sides using the package's pinned generator;
   do not hand-edit generated code. Leave unaffected platform contracts intact.
6. Run the checks below. Record failures and untested scenarios honestly. Include
   normal playback without preload calls as well as managed-source playback.
7. Update the package notes, changelog/version and the dated upgrade record below.
   Keep rationale and tests next to any new customization. Record changed defaults,
   incompatibilities and rollback limitations.
8. Hand the human the exact staging list and proposed commit message. After the
   human commits, use that immutable revision in release checkout/dependency
   resolution and record it in the consuming app's release manifest. Keep the
   previous tested revision available for rollback. Only the human pushes.

## Required verification

Use the selected project's Flutter/JDK toolchain. Do not run an old generic setup
snippet merely because it appears in inherited upstream instructions.

From the Android package directory, after resolving its dependencies:

```sh
flutter test
flutter analyze
```

For native tests and lint, use a configured Android example or consuming app that
actually resolves this fork. From that project's `android/` directory:

```sh
./gradlew :video_player_android:testDebugUnitTest :video_player_android:lintDebug
```

Repository tooling is also available via
`script/tool/bin/flutter_plugin_tools.dart` (`dart-test`, `native-test`,
`analyze`); consult the checked-in command help when updating its invocation.

Cover the regression groups listed in the package notes: exact-source handoff,
misses, custom HTTP/source options, signed identity, exclusive consumption,
rapid reversal, memory admission, initialization/restart, constructor failures,
engine teardown, late surface callbacks, first-frame signaling, Mux identity and
release, and existing playback/track controls. Run the consuming app's scheduler,
preload, telemetry and first-frame tests too.

On physical devices, compare identical clips and comparable network conditions
with and without preloading. Include a constrained Android device, sustained
scrolling/reversals, background/resume, network interruptions, expired media and
memory pressure. Measure visible startup, rebuffering, frame times, memory and
unused downloads. Native first-frame acknowledgment is not optical presentation.
Use the consuming app's DevTools build and `.env.devtools` for authorized QA;
never copy environment values into a report. If Apple code/dependencies change,
run its native/build/device checks separately.

Do not weaken lint baselines or remove regressions to make an upgrade pass.
Historical passing counts are evidence for the recorded checkout only.

## Upgrade and review record

### 2026-09-23 — Android preload implementation and lifecycle review

This was a local customization/review, not a new upstream synchronization.

- Baseline: `330115e09448bcb6fb6cbeadc98a4a52fff65dd9`.
- Working Android version: 2.12.5; immutable fork revision: pending human commit.
- Added shared Media3 source preparation, bounded sample loading and native
  handoff; then hardened creation failure, initialization and texture disposal.
- Verified: 117 native tests, 58 plugin Dart tests, 85 consuming-app media tests;
  Android lint and plugin analysis passed. Flutter 3.47.5 / Dart 3.13.4 /
  JDK 21.0.10, Java target 17.
- Device evidence at that audit: earlier Android dev/profile checks used 2.12.4.
  The 2.12.5 lifecycle changes had not yet had a device run; see the subsequent
  Android validation entry. No low-memory or weak-network acceptance
  is claimed. Apple behavior was not revalidated in this Android audit.
- Open limits: see the package notes, including farther-candidate ordering,
  account/session identity, complete runtime rollback and release pinning.

### 2026-09-23 — Android consumer integration validation

- Fork implementation, customization IDs AND-01 through AND-07, upstream baseline,
  package version 2.12.5 and Media3 1.9.2 are unchanged by this follow-up. The
  fork remains an uncommitted local path override, not an immutable release.
- App changes: preserve visible row/player state when pagination adds its loading
  footer; place the reverse neighbor second in source windows of at least three,
  so it can occupy the existing second prepared-controller slot. Previously it
  could be fourth, receiving source preparation without a prepared controller.
  Controller caps, RAM admission and native channel contracts are unchanged.
- Updated the Android notes' consumer snapshot to distinguish this app ordering
  from the native manager's existing registration-index ranking limitation.
  No package changelog entry or version bump is needed for these app-only changes.
- Verified: 94 targeted app tests, focused app analysis, and no runtime errors
  reported by the Android Dart connection after profile rebuild/restart. The earlier
  117 native and 58 plugin Dart tests were not rerun for these app-only changes.
- Device/build: physical Android handset (8 GB class), Flutter 3.47.5, dev/profile with the
  app's DevTools entrypoint and `.env.devtools`. Final APK SHA-256:
  `d44037d32e4f66c5f99233ed18fc968e229244618775e06822c028c83e03414d`.
  The final build completed 16 arrival/reversal gestures, 12 fast gestures, then
  another 16 arrival/reversal gestures after restarting the same APK.
- Observed: the two final arrival runs had 19 eligible episodes, 17 native
  first-frame acknowledgments, and no cold-classified initialization episodes.
  Worst completed starts were 440.922 and 461.967 ms; preparation still missed
  some arrival deadlines. Presentation timing remained uneven and fast-scroll
  UI p99 did not improve. No uniformly smoother-playback claim is supported.
- Limits: live content/caches were not frozen, and RAM admission differed between
  runs. This does not isolate Media3's benefit or constitute low-memory,
  weak-network, failure-path, or Apple acceptance. Keep raw device captures and
  app-specific benchmark artifacts in the consuming workspace, outside this fork.

### 2026-09-23 — Fork release validation and version consolidation

- Consolidated unpublished Android working versions 2.12.3–2.12.5 into 2.13.0.
  These iterations had no immutable release commits. A single minor increment
  represents the added fork capabilities and satisfies version validation from
  upstream baseline `330115e09448bcb6fb6cbeadc98a4a52fff65dd9`. Native code and
  customization IDs are unchanged. The intermediate rationale remains above and
  in the Android notes; no history was rewritten.
- Removed blank lines splitting changelog bullet lists in both implementations.
  Apple remains 2.12.1. The consumer's local-path lockfile now resolves Android
  2.13.0; its dependency-resolution change is limited to that version entry.
- Fresh verification: 117 Android native tests (zero failures/errors/skips),
  Android lint, 58 Android Dart tests, 32 Apple Dart tests, and both packages'
  Dart analyses passed. The Apple native iOS simulator suite passed 46 cases.
- Apple test host required `IPHONEOS_DEPLOYMENT_TARGET=15.0` as an xcodebuild
  invocation override because its installed SDK rejects the example's historical
  13.0 target. Warnings remained errors; no source deployment target was changed.
  This run validates the Swift Package Manager example, not a new CocoaPods or
  macOS runtime acceptance result.
- Repository package validation and license checks passed. Use the explicit
  `--base-sha=330115e09448bcb6fb6cbeadc98a4a52fff65dd9` when running `validate`
  for `video_player_android,video_player_avfoundation`; the local default `main`
  merge base is older than this fork's actual starting point. No validator rules
  or lint baselines were weakened.
- The working tree is ready for human review, commit and push to the fork.
  Low-memory/weak-network acceptance and immutable consumer release pinning remain
  separate work. Do not describe passing plugin checks as proof of uniformly
  instant feed playback.

Stage the intended fork changes from this repository root:

```sh
git add AGENTS.md README.md FORK_MAINTENANCE.md \
  packages/video_player/video_player_android \
  packages/video_player/video_player_avfoundation
```

Inspect the staged diff before committing. This includes previously untracked
native preload/Mux implementations, their tests and the Android fork notes.
Suggested message: `feat(video): add monitored playback and shared Android preloading`.
Only the human commits and pushes. Stage the consumer's updated lockfile
separately in its own repository.

### Template for the next update

Copy this section with the actual date; do not overwrite earlier records.

- Reason for update:
- Old upstream SHA → new upstream SHA:
- Resulting fork SHA (after human commit):
- Package / Media3 / Mux / Flutter / Dart / JDK versions:
- Customization IDs retained / adapted / replaced upstream / removed, and why:
- What changed / why / how, including defaults, ownership and fallback changes:
- Consumer revision, dependency resolution and build configuration:
- Tests / lint / analysis results:
- Physical devices, scenarios and comparable measurements:
- Not tested, known failures and rollout decision:
- Previous tested revision and rollback procedure:
