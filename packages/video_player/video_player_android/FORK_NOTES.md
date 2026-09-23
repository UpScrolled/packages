# UpScrolled Android player fork

## Baseline and supported surface

- Repository baseline: `330115e09448bcb6fb6cbeadc98a4a52fff65dd9`.
- Android implementation at that baseline: `2.12.2`; local fork: `2.13.0`.
- Media3 modules: `1.9.2`; Mux Media3 adapter: `1.13.0`.
- Validated host: Flutter 3.47.5, Dart 3.13.4, JDK 21.0.10 (Java target 17).
- App resolution uses a local path override. A version string is not a source pin;
  release builds must resolve an immutable, tested fork revision.

The Android extension leaves the public Dart controller and platform-interface
contracts intact. It adds engine-local channels for Mux, first-frame readiness,
collection of preload diagnostics, and a single feed preload window. It is not
a general-purpose multi-session preload API. No generated Pigeon files were
changed for preloading, and no corresponding Media3 feature exists on iOS/web.

## Customization map: what changed and why

Use these IDs in upgrade records. Paths below are relative to this package.
Java implementation files are under
`android/src/main/java/io/flutter/plugins/videoplayer/`; corresponding Java tests
are under `android/src/test/java/io/flutter/plugins/videoplayer/`.

| ID | Change and reason | Integration points | Regression evidence |
|---|---|---|---|
| AND-01 | Attach Mux to native playback so monitoring follows the actual player and source identity. | `VideoPlayerPlugin.java`, `VideoPlayer.java`, `android/src/main/kotlin/io/flutter/plugins/videoplayer/MuxMonitor.kt`, `android/build.gradle.kts` | `MuxMonitorTest.java`; `VideoPlayerTest.disposeReleasesMuxBeforePlayerExactlyOnce` |
| AND-02 | Keep the poster until native first-frame acknowledgment, rather than assuming controller initialization means pixels are ready. | `VideoPlayer.java`, `VideoPlayerPlugin.java` | First-frame waiter/disposal cases in `VideoPlayerTest.java`; consuming-app first-frame widget tests |
| AND-03 | Prepare a wider source window without creating one decoder per candidate; reuse those exact sources during playback. | `FeedPreloadCoordinator.java`, `VideoPlayerOptions.java`, both view factories, plugin and base player | `VideoPlayerTest.preparedSourceIsConsumedOnceAndReleasedAfterPlayer`, `preloadMissStillPreparesOrdinaryMedia`; `FeedPreloadCoordinatorTest.java` |
| AND-04 | Bound speculative sample loading and pause it under pressure without starving active playback. | `FeedPreloadLoadControl.java`, coordinator | `FeedPreloadLoadControlTest.java`; consuming-app adaptive budget tests |
| AND-05 | Preserve custom HTTP, format and back-buffer behavior when the shared factory is incompatible. | `FeedPreloadCoordinator.compatible`, `VideoPlayerPlugin.java` | `VideoPlayerPluginTest.bothViewPathsPreserveIncompatibleOptionsAndUnmanagedPlayback`; default User-Agent and signed-URL cases in coordinator tests |
| AND-06 | Preserve early preload work through first initialization, but release stale state on restart/engine teardown. | `VideoPlayerPlugin.java`, coordinator | First-init/restart, reattach, and engine-release-order cases in `VideoPlayerPluginTest.java` |
| AND-07 | Prevent leaks when construction fails and prevent use of released textures. Install initialization listeners before preparation. | `VideoPlayer.java`, `VideoPlayerPlugin.java`, `texture/TextureVideoPlayer.java` | Source-assignment/preparation failure and immediate-readiness cases in `VideoPlayerTest.java`; surface-failure/repeated-disposal tests in `TextureVideoPlayerTest.java`; plugin creation-failure case |

### Previous failures that must not return

- Flutter sends the default User-Agent `ExoPlayer`. Treating only null as the
  default caused prepared sources never to reach playback. Preserve the matching
  compatibility check and source factory configuration.
- Re-adding an already managed source to change its rank wrapped it again in
  Media3 1.9.2 and caused a stack overflow during traversal. Keep source identity
  stable; the 1,000-reversal regression must pass when ranking changes.
- Lazy first player initialization could clear sources prepared earlier. Preserve
  the distinction between first initialization and a restart.
- Constructor failures occurred before plugin registration, so normal disposal
  could not release their player/source/texture resources. Do not move lease
  registration after the fallible source-assignment call.

### Local change history

- 2.12.3: first-frame signaling and Mux monitoring (unpublished local iteration).
- 2.12.4, reviewed 2026-09-23: shared Media3 preparation and bounded source loading;
  corrected default User-Agent, recursive source wrapping and first-init reset.
- 2.12.5, reviewed 2026-09-23: construction cleanup, event ordering, texture disposal
  and engine-reattachment hardening. See the dated verification in the
  [repository maintenance guide](../../../FORK_MAINTENANCE.md).
- 2.13.0, prepared 2026-09-23: consolidates those three unpublished iterations
  into one minor-version changelog entry for the new fork capabilities. Native
  code is unchanged from the tested 2.12.5 iteration. The repository validator
  requires one valid version increment from the recorded upstream baseline.

Dates above identify local reviews, not publication or commit dates. Do not infer
that these local versions have been published upstream.

## Design rationale and implementation walkthrough

### Why this fork change was needed

Feed videos could still show a loader after a user scrolled to them. Initializing
more full players in advance increased decoder, texture and memory costs. The
Android backend already used Media3; the missing capability was access to
Media3's shared preload manager through the app's playback path. Merely fetching
a URL or preparing a separate source would not ensure the actual playback player
could reuse that preparation.

We therefore added source preparation inside the existing Android implementation.
Flutter continues using `VideoPlayerController`; we did not replace the widget,
controller, rendering system or federated platform interface. The app-specific
MethodChannel keeps this first implementation small, at the cost of coupling the
app to this fork and limiting it to one preload owner. A public session API with
opaque attachments remains a separate design, not an upstream feature we gained.

### AND-03 / AND-05: how a prepared video reaches playback

```text
App selects an ordered, bounded window of candidate URLs
  → NativeFeedPreloader sends update(urls, paused)
  → VideoPlayerPlugin owns an engine-local FeedPreloadCoordinator
  → DefaultPreloadManager prepares registered MediaSources

App creates its usual VideoPlayerController
  → plugin checks URL membership and source-option compatibility
  → texture/platform-view factory uses the shared builder when compatible
  → VideoPlayer acquires the managed source exclusively
  → setMediaSource(exact prepared object), then prepare()
  → existing player events and surface rendering continue
```

The coordinator configures the builder's media-source factory using the existing
`VideoAsset.fromRemoteUrl` implementation for header-free HTTPS and User-Agent
`ExoPlayer`. The placeholder URL used when constructing that factory is not a
preload request. Actual registered `MediaItem` URLs determine what is loaded.
Both view factories call the same coordinator's `buildPlayer`, which delegates
to `DefaultPreloadManager.Builder.buildExoPlayer`. Shared builder components must
remain compatible: source factory, load control, renderer factory, bandwidth
meter and playback looper. Track selectors are created for individual players;
do not replace them with one mutable shared selector.

`acquire` returns a managed source only when it exists and has no current consumer.
It marks the lease before playback takes ownership. `VideoPlayer` records its
release callback before assigning that source, then prepares once. If acquisition
misses, ordinary `setMediaItem` preparation proceeds immediately. On a shared
player this fallback uses the compatible shared HTTP factory. Incompatible
headers, User-Agent, format hints and back buffers never enter that shared path.

This gate deliberately sacrifices preload coverage to preserve source semantics.
Do not broaden it without including all source configuration in preparation,
lookup and regression tests. The full signed URL is kept as identity; refreshed
query credentials are not stripped to make cache hits more likely.

Source registration indices remain stable across window changes. Target durations
are updated separately, and priority is refreshed using the first candidate's
index plus `invalidate`. This avoids re-wrapping sources, but does not provide a
perfect feed-position ranking for every farther candidate; see the limits below.

### AND-04: what the memory and loading limits mean

| Setting in this fork | Current value | Why / tradeoff |
|---|---|---|
| Speculative source window | First six submitted entries at most | Bound source work independently from the app's decoder pool. Claimed/in-use entries may remain outside this window. |
| Target media duration | 2,000 ms for the first two candidates; 750 ms for farther candidates | Give likely arrivals more buffered data while limiting wasted farther-video work. These are tuning choices, not guaranteed startup times. |
| Dynamic sample-loading gate | `min(16, max(1, submittedUrlCount) × 2)` MiB | Stop further speculative sample loading when the preload allocator reaches this budget. Normal app submissions are capped at six URLs, so their gate is at most 12 MiB. |
| Media3 preload target | 16 MiB | Additional delegate target for the preload player ID; do not confuse it with the smaller dynamic gate. |
| Shared playback buffering | 5,000–10,000 ms; target 24 MiB; start 500 ms; rebuffer 1,500 ms | Bound participating-player memory while allowing a quick start. Requires weak-network rebuffer validation. |
| Pause behavior | Block speculative loading; retain buffered samples | Preserve useful preparation during a fling or temporary stress. It is not cancellation of all metadata/network work or a memory-release guarantee. |

`FeedPreloadLoadControl` delegates normal playback behavior to `DefaultLoadControl`.
Its extra byte/pause check applies to `PlayerId.PRELOAD`; it also gates
`shouldContinuePreloading`. Active playback can keep loading while speculative
work is paused. These numbers are sample-buffer targets, not process RAM caps;
segment loading, manifests, decoders, surfaces and app allocations add costs.

The consuming app owns the dynamic policy. As inspected on 2026-09-23:

- `AdaptiveVideoPreloadConfigSource` replaces Firebase's preload-count adapter.
  It samples live available memory every three seconds while foregrounded and
  observed. Remote/user autoplay permission still applies independently.
- It reserves `max(512 MiB, 2 × OS threshold, 12% of total RAM)` and targets
  `floor(max(0, available − reserve) / 256 MiB)`, clamped to 0–6. This is a
  conservative heuristic, not a measured fixed cost per source. Unknown data
  targets one slot; shrink is immediate and growth is one slot per two healthy
  samples. Memory warnings force zero for 30 seconds; backgrounding suspends work.
- The app maintains at most two speculative prepared controllers, or one for
  its low-end/decoder-override path. The wider native source window does not
  allocate a controller, texture and decoder for each source. This is not a cap
  on all foreground players.
- At budgets of at least three, the app orders the nearest forward candidate,
  nearest reverse candidate, then wider forward candidates. Previously the
  reverse candidate followed all forward candidates, missing the two prepared
  controller slots. This ordering gives both neighbors controller priority on
  capable devices without raising the cap; one-controller devices still prepare
  the first forward candidate. Budgets below three retain forward priority.
  Empty reverse windows are filled from the forward side. This is app scheduling,
  not a change to native registration indices or a guarantee of native rank order.
- Rapid-scroll state pauses speculation. In profile/release, a batch of at least
  20 frames with at least 20% taking over twice the refresh budget in either
  build or raster time triggers a three-second pause. This is frame-time feedback,
  not Meta's proprietary CPU/I/O stress detector.
- `NativeFeedPreloader` skips native calls on iOS/web or when `ENABLE_HLS_PROXY`
  is enabled. A missing channel disables this optional path; platform failures
  are contained so speculative work does not block ordinary playback.

These are consumer integration requirements and a dated snapshot. Their source
and tests live in the consuming app, so update this section if that contract
changes; the plugin does not query Firebase or sample device RAM itself.

### AND-01 / AND-02: telemetry and the visible transition

Mux configuration and per-video metadata arrive through `upscrolled/mux_data`.
`MuxMonitor` is owned by the plugin instance. Both rendering paths attach a monitor
to the actual ExoPlayer when the environment key is nonempty. Metadata is consumed
by playback URI, with optional original `sourceUri` for proxy attribution. Playback
ID extraction must preserve signed-URL semantics. Changing environment/viewer
configuration clears pending metadata. Attachment failure returns no monitor
instead of failing playback; release happens before ExoPlayer release. Source-only
preloads do not attach monitors, but speculative initialized controllers are
actual players and may attach one.

First-frame signaling is a separate channel, `upscrolled/video_first_frame`.
`waitForFirstFrame(playerId)` waits for `onRenderedFirstFrame`, succeeds immediately
if already observed, or reports `disposed` for an unavailable/released player.
The base player completes pending waiters once and cancels them on disposal. The
consumer uses this signal to retain its poster during preparation. Do not replace
this with `initialize()` completion or describe the acknowledgment as proof that
Flutter physically presented the frame. It is a first-frame latch for that player,
not a new event for every seek or loop.

### AND-06 / AND-07: ownership and failure cleanup

`claim(url, true)` is a reference-counted reservation while the app awaits controller
handoff. It prevents viewport pruning from discarding a source before the player
acquires it. It is distinct from the exclusive native `inUse` lease. The matching
false claim releases the reservation; it does not dispose a playing source.

An entry outside the window is pruned only when neither claimed nor in use. When
its consuming player releases, the coordinator removes that source; it does not
promise to retain it for an immediate replay. First plugin initialization preserves
preparation that preceded lazy controller startup. Later initialization disposes
players and resets the manager for restart. Engine detach disposes all players
before releasing the manager; reattachment resets first-init state.

Normal disposal proceeds through pending first-frame cancellation, instance API
unregistration, listener cleanup, Mux release, ExoPlayer release, preload lease
release, then texture callback removal and texture release. The texture guard
makes subsequent disposal/late callbacks harmless. Constructor-failure paths
cannot rely on this registry-driven cleanup: the base constructor releases any
created player and acquired source lease, surface-setup failure releases the
player, and the plugin releases an unregistered surface producer. Avoid invoking
a subclass's virtual disposal while its constructor is incomplete.

## Native diagnostics contract

`update` and `stats` return a map; `claim` returns null. An update response means
that the window was accepted, not that buffering completed. Diagnostic maps omit
URLs and account identifiers.

| Field | Meaning and interpretation limit |
|---|---|
| `sources` | Registered sources, including claimed/player-held entries; may exceed six. |
| `ready` | Sources with a recorded completion callback not yet consumed; not a visible-frame count. |
| `inUse` | Exclusive source leases held by players. |
| `handoffs` | Successful managed-source acquisitions, including partially prepared sources and speculative controller creation. |
| `readyHandoffs` | Acquisitions with a recorded prior completion; not a count of distinct visible videos. A changed target duration is not represented as a new version in this counter. |
| `paused` | Coordinator's requested speculative-loading pause. |
| `bufferTargetBytes` | Dynamic preload byte gate, not observed memory usage. |

Handoff counters live for the coordinator's lifetime; `reset` clears entries but
does not zero these counters. Compare deltas and correlate with app eligibility/
first-frame events before attributing startup improvements to native preparation.

## Integration invariants

- `upscrolled/video_preload` accepts `update` (`urls`, `paused`), `claim` (`url`,
  `acquire`), and `stats`. Calls are handled synchronously on the engine's normal
  platform thread; loading itself is asynchronous. A response acknowledges the
  operation, not that video samples or a visible frame are ready.
- Only registered/claimed HTTPS URLs with no custom headers, default User-Agent,
  no explicit format hint, and no custom back buffer use the shared builder.
  Other sources retain their asset-specific factory and original player path.
- Prepared entries use the exact signed URL and allow one consumer. Duplicate
  consumers prepare a separate source. This is not account-scoped identity;
  callers must dispose old feed work on account changes.
- The same Media3 builder constructs the manager and consuming players. The
  exact managed source goes to `setMediaSource`; a miss prepares normally.
- Shared feed players have different buffer targets from ordinary players.
  Header-free cold players with an outstanding claim can also enter this path.
- Leases outlive window eviction until their player releases. Player release
  precedes lease release and texture release. Constructor failure also releases
  acquired resources. Repeated texture disposal and late callbacks are ignored.
- First platform initialization preserves early preparation; hot restart resets
  it. Engine detach disposes players before releasing the shared manager.
- Mux remains attached to playback players, not source-only speculative entries.
  Player controls, track selectors, and rendering remain in the existing paths.

## Limits and rollback

One window of at most six speculative sources is supported. Player-held entries
can exceed that count. Sources retain stable registration indices to avoid
re-wrapping prepared sources. The first candidate is prioritized; ordering among
farther candidates follows distance between registration indices, which is not
necessarily feed order after arbitrary reordering.

An empty update prunes unclaimed speculative entries. Pausing stops speculative
sample loading while preserving existing buffers. Neither operation is a full
native rollback: claimed/in-use entries remain alive, and participating players
retain their shared load control. A dedicated runtime switch that forces all new
players onto the original path is not implemented. To disable the extension
completely in a fresh engine, the application must avoid the preload channel;
retain a previously tested immutable fork revision as the separate build rollback.

The bridge has one owner and relies on FIFO channel delivery. It has no explicit
session generation/window revision protocol. Extend this contract before sharing
it among independent preload owners. Do not silently add headers, DRM, new source
formats, or account-scoped sessions to the URL-only registry.

## Upgrade checks

Recheck source factories, builder overrides, initialization, track selection,
texture lifecycle, Mux compatibility, and all aligned Media3 versions on every
upstream update. Keep generated Pigeon sides together if their contract changes.
Preserve licenses. Do not treat this fork as a published upstream package version.

## Android validation — 23 September 2026

Fresh checks against the current native implementation:

| Check | Result | Coverage |
|---|---|---|
| Android native unit tests | 117 passed, zero failures/errors/skips | Managed-source handoff and fallback, compatibility, repeated reversal, load-control bounds, Mux, first-frame signaling, initialization and resource teardown |
| Android lint | Passed | Native plugin static checks |
| Plugin Dart tests | 58 passed | Existing platform/controller behavior, events and track controls |
| Plugin Dart analysis | Passed | Package Dart sources and tests |
| Consumer regression tests | 94 passed in the integration follow-up | Pagination identity, viewport/autoplay behavior, bounded preloading and ownership |

Run `flutter test --no-pub` and `flutter analyze --no-pub` from this package.
From a configured consumer's Android directory resolving this local fork, run
`./gradlew :video_player_android:testDebugUnitTest :video_player_android:lintDebug`.
Use the recorded Flutter/JDK versions; the shared-source and teardown tests must
remain part of future upgrades. Passing unit tests does not establish real-device
behavior for every codec, network condition, or memory limit.

Physical integration exercised the same native implementation under its earlier
working version 2.12.5 on Android 16/API 36 (Nothing A015, 8 GB class),
using Flutter 3.47.5, dev/profile, the consumer's DevTools entrypoint and
`.env.devtools`. After app-only pagination-state and adjacent-priority fixes,
94 targeted app tests and focused analysis passed. Two arrival/reversal runs
recorded 19 eligible episodes and 17 native first-frame acknowledgments, with
no cold-classified initialization episodes; the slowest completed starts were
440.922 ms and 461.967 ms. In-flight starts and uneven presentation timing remain.
This is live-feed integration evidence, not a controlled preload-off/on result,
low-memory acceptance, optical first-frame timing, or proof of every failure and
teardown path on a device. The subsequent 2.13.0 consolidation changes release
metadata only; it does not transfer these results to different native code.
See the dated entries in the repository maintenance guide.
