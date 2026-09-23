// Mux Data integration for the AVFoundation video_player plugin (vendored fork).
//
// Attaches Mux's AVPlayer Data SDK (Mux-Stats-AVPlayer) to the AVPlayer that
// the plugin creates so that QoE metrics are reported to Mux. This file is the
// only place Mux is referenced; all Mux calls are guarded for iOS, so macOS
// (where the Mux pod is not linked) builds as no-ops.

@import AVFoundation;

#if TARGET_OS_OSX
@import FlutterMacOS;
#else
@import Flutter;
#endif

NS_ASSUME_NONNULL_BEGIN

@interface FVPMuxMonitor : NSObject

/// Registers the `upscrolled/mux_data` method channel used by the Dart side to
/// push the environment key and viewer id. Call once during plugin
/// registration.
- (void)registerWithMessenger:(NSObject<FlutterBinaryMessenger> *)messenger;

/// Attaches a Mux monitor to the given AVPlayer, deriving the Mux `video_id`
/// from the playback URI when it is a Mux HLS URL. Returns a unique player name
/// (to be passed back to `detachPlayerName:` on dispose), or nil when
/// monitoring is not active (e.g. empty environment key, or non-iOS).
- (nullable NSString *)attachToPlayer:(AVPlayer *)player uri:(nullable NSString *)uri;

/// Destroys the Mux monitor previously created via `attachToPlayer:uri:`.
+ (void)detachPlayerName:(nullable NSString *)name;

/// Extracts a playback ID without treating query strings or unrelated hosts as IDs.
- (nullable NSString *)playbackIdFromURI:(nullable NSString *)uri NS_SWIFT_NAME(playbackID(from:));

- (void)unregister;

@end

NS_ASSUME_NONNULL_END
